package me.aidan.sydney.modules.impl.combat;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import lombok.AllArgsConstructor;
import lombok.Getter;
import me.aidan.sydney.Sydney;
import me.aidan.sydney.events.SubscribeEvent;
import me.aidan.sydney.events.impl.*;
import me.aidan.sydney.modules.Module;
import me.aidan.sydney.modules.RegisterModule;
import me.aidan.sydney.modules.impl.player.SpeedMineModule;
import me.aidan.sydney.modules.impl.player.ThrowXPModule;
import me.aidan.sydney.settings.impl.*;
import me.aidan.sydney.utils.color.ColorUtils;
import me.aidan.sydney.utils.minecraft.DamageUtils;
import me.aidan.sydney.utils.minecraft.InventoryUtils;
import me.aidan.sydney.utils.minecraft.PositionUtils;
import me.aidan.sydney.utils.minecraft.WorldUtils;
import me.aidan.sydney.utils.rotations.RotationUtils;
import me.aidan.sydney.utils.system.Counter;
import me.aidan.sydney.utils.system.Timer;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.block.Blocks;
import net.minecraft.entity.Entity;
import net.minecraft.entity.ExperienceOrbEntity;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.decoration.EndCrystalEntity;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ArmorItem;
import net.minecraft.item.ExperienceBottleItem;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.packet.c2s.play.HandSwingC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerInteractBlockC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerInteractEntityC2SPacket;
import net.minecraft.network.packet.s2c.play.EntitySpawnS2CPacket;
import net.minecraft.network.packet.s2c.play.ExperienceOrbSpawnS2CPacket;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.*;

import java.lang.reflect.Field;
import java.text.DecimalFormat;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

@RegisterModule(name = "AutoCrystal", description = "Automatically places and attacks crystals to annihilate your opponents.", category = Module.Category.COMBAT)
public class AutoCrystalModule extends Module {
    public CategorySetting attackCategory = new CategorySetting("Attack", "The category for settings related to attacking crystals.");
    public BooleanSetting attack = new BooleanSetting("Attack", "Enabled", "Automatically attacks crystals that are deemed safe.", new CategorySetting.Visibility(attackCategory), true);
    public NumberSetting attackSpeed = new NumberSetting("AttackSpeed", "Speed", "The speed at which crystals will be attacked.", new CategorySetting.Visibility(attackCategory), 20.0f, 0.1f, 20.0f);
    public NumberSetting attackRange = new NumberSetting("AttackRange", "Range", "The maximum distance at which crystals will be attacked.", new CategorySetting.Visibility(attackCategory), 4.5, 0.0, 8.0);
    public NumberSetting attackWallsRange = new NumberSetting("AttackWallsRange", "WallsRange", "The maximum distance at which crystals will be attacked through walls.", new CategorySetting.Visibility(attackCategory), 4.5, 0.0, 8.0);
    public ModeSetting antiWeakness = new ModeSetting("AntiWeakness", "Allows you to attack crystals when weaknessed.", new CategorySetting.Visibility(attackCategory), "None", new String[]{"None", "Normal", "Silent"});
    public BooleanSetting instant = new BooleanSetting("Instant", "Instantly attacks crystals once they spawn.", new CategorySetting.Visibility(attackCategory), true);
    public BooleanSetting inhibit = new BooleanSetting("Inhibit", "Prevents excessive attacks on crystals by blacklisting crystals when attacking them.", new CategorySetting.Visibility(attackCategory), true);

    public CategorySetting placeCategory = new CategorySetting("Place", "The category for settings related to placing crystals.");
    public BooleanSetting place = new BooleanSetting("Place", "Enabled", "Automatically places crystals on positions that are deemed safe and lethal enough.", new CategorySetting.Visibility(placeCategory), true);
    public NumberSetting placeSpeed = new NumberSetting("PlaceSpeed", "Speed", "The speed at which crystals will be placed.", new CategorySetting.Visibility(placeCategory), 20.0f, 0.1f, 20.0f);
    public NumberSetting placeRange = new NumberSetting("PlaceRange", "Range", "The maximum distance at which positions will be placed on.", new CategorySetting.Visibility(placeCategory), 4.5, 0.0, 8.0);
    public NumberSetting placeWallsRange = new NumberSetting("PlaceWallsRange", "WallsRange", "The maximum distance at which positions will be placed on through walls.", new CategorySetting.Visibility(placeCategory), 4.5, 0.0, 8.0);
    public ModeSetting placements = new ModeSetting("Placements", "The version of the game that will be used for crystal placement calculations.", new CategorySetting.Visibility(placeCategory), "Native", new String[]{"Native", "Protocol"});
    public BooleanSetting blockDestruction = new BooleanSetting("BlockDestruction", "Places crystals on top of mined blocks in order to damage opponents.", new CategorySetting.Visibility(placeCategory), true);
    public ModeSetting autoSwitch = new ModeSetting("Switch", "Automatically switches to a crystal if you aren't currently holding one.", new CategorySetting.Visibility(placeCategory), "None", new String[]{"None", "Normal", "Silent", "AltSwap"});

    public CategorySetting miscellaneousCategory = new CategorySetting("Miscellaneous", "The category for all miscellaneous settings.");
    public ModeSetting sequential = new ModeSetting("Sequential", "The sequence that the module's processes will be run in.", new CategorySetting.Visibility(miscellaneousCategory), "Strong", new String[]{"None", "Strict", "Strong"});
    public ModeSetting rotate = new ModeSetting("Rotate", "Automatically rotates to the crystal whenever attacking or placing.", new CategorySetting.Visibility(miscellaneousCategory), "Normal", new String[]{"None", "Normal", "Packet"});
    public ModeSetting swing = new ModeSetting("Swing", "The hand that will be used for swinging.", new CategorySetting.Visibility(miscellaneousCategory), "Default", new String[]{"Default", "None", "Packet", "Mainhand", "Offhand", "Both"});
    public BooleanSetting yawStep = new BooleanSetting("YawStep", "Performs your rotations over multiple ticks.", new CategorySetting.Visibility(miscellaneousCategory), false);
    public NumberSetting yawStepThreshold = new NumberSetting("YawStepThreshold", "Threshold", "The threshold in order for yaw to be modified.", new BooleanSetting.Visibility(yawStep, true), 75, 1, 180);
    public BooleanSetting raytrace = new BooleanSetting("Raytrace", "Avoids attacking or placing any crystals through walls.", new CategorySetting.Visibility(miscellaneousCategory), false);
    public NumberSetting extrapolation = new NumberSetting("Extrapolation", "Extrapolates the target's position to calculate positions ahead of time.", new CategorySetting.Visibility(miscellaneousCategory), 0, 0, 20);
    public NumberSetting enemyRange = new NumberSetting("EnemyRange", "The maximum distance at which enemies can be at.", new CategorySetting.Visibility(miscellaneousCategory), 10.0, 0.0, 24.0);
    public BooleanSetting chestBreak = new BooleanSetting("ChestBreak", "Prevents other players from getting obsidian from ender chests by destroying the dropped items.", new CategorySetting.Visibility(miscellaneousCategory), false);
    public BooleanSetting asynchronous = new BooleanSetting("Asynchronous", "Performs calculations on separate threads.", new CategorySetting.Visibility(miscellaneousCategory), true);
    public BooleanSetting gameLoop = new BooleanSetting("GameLoop", "Runs the module on loop instead of ticks.", new CategorySetting.Visibility(miscellaneousCategory), false);
    public NumberSetting loopDelay = new NumberSetting("LoopDelay", "The delay that has to be waited out before running the module again.", new BooleanSetting.Visibility(gameLoop, true), 50, 0, 1000);
    public ModeSetting whileEating = new ModeSetting("WhileEating", "Places and attacks crystal while eating or using items.", new CategorySetting.Visibility(miscellaneousCategory), "Both", new String[]{"None", "Attack", "Place", "Both"});

    public CategorySetting predictionCategory = new CategorySetting("Prediction", "The category for settings related to attack prediction.");
    public BooleanSetting godSync = new BooleanSetting("GodSync", "Makes the attacking way faster by predicting entity IDs.", new CategorySetting.Visibility(predictionCategory), false);
    public NumberSetting predictions = new NumberSetting("Predictions", "The amount of predictions that will be done after placing.", new CategorySetting.Visibility(predictionCategory), 10, 1, 20);
    public NumberSetting offset = new NumberSetting("Offset", "The amount that the last entity ID should be offset by.", new CategorySetting.Visibility(predictionCategory), 0, 0, 2);
    public ModeSetting godSwing = new ModeSetting("GodSwing", "Swing", "The swinging that will be done for each predicted attack.", new CategorySetting.Visibility(predictionCategory), "Normal", new String[]{"None", "Normal", "Strict"});
    public BooleanSetting fast = new BooleanSetting("Fast", "Improves the speed of the prediction calculations at the cost of stability.", new CategorySetting.Visibility(predictionCategory), false);
    public BooleanSetting antiKick = new BooleanSetting("AntiKick", "Prevents you from getting kicked by attacking invalid entity IDs.", new CategorySetting.Visibility(predictionCategory), false);
    public NumberSetting kickThreshold = new NumberSetting("KickThreshold", "Threshold", "The tick threshold for the kick prevention.", new BooleanSetting.Visibility(antiKick, true), 5, 1, 10);

    public CategorySetting facePlaceCategory = new CategorySetting("Faceplace", "The category for settings relating to faceplacing.");
    public ModeSetting facePlaceMode = new ModeSetting("FaceplaceMode", "Mode", "The checks that will be done in order to faceplace.", new CategorySetting.Visibility(facePlaceCategory), "Dynamic", new String[]{"None", "Dynamic", "Always"});
    public ModeSetting facePlaceSpeed = new ModeSetting("FaceplaceSpeed", "Speed", "The speed that players will be faceplaced at.", new CategorySetting.Visibility(facePlaceCategory), "Normal", new String[]{"Normal", "Custom"});
    public NumberSetting facePlaceDelay = new NumberSetting("FaceplaceDelay", "Delay", "The ticks that have to be waited for before faceplacing again.", new ModeSetting.Visibility(facePlaceSpeed, "Custom"), 11, 0, 20);
    public BooleanSetting healthPlace = new BooleanSetting("HealthPlace", "Whether or not to faceplace when the target's health is low.", new ModeSetting.Visibility(facePlaceMode, "Dynamic"), true);
    public NumberSetting health = new NumberSetting("Health", "The health that the target needs to be at in order for the module to start faceplacing.", new BooleanSetting.Visibility(healthPlace, true), 8.0f, 0.0f, 36.0f);
    public BooleanSetting armorPlace = new BooleanSetting("ArmorPlace", "Whether or not to faceplace when the target's armor is low on durability.", new ModeSetting.Visibility(facePlaceMode, "Dynamic"), true);
    public NumberSetting percentage = new NumberSetting("Percentage", "The percentage that one of the target's armor pieces need to be at in order to start faceplacing.", new BooleanSetting.Visibility(armorPlace, true), 10, 1, 100);

    public CategorySetting damageCategory = new CategorySetting("Damage", "The category for settings related to damage calculations.");
    public NumberSetting minimumDamage = new NumberSetting("MinimumDamage", "Minimum", "The minimum damage that has to be dealt to enemies.", new CategorySetting.Visibility(damageCategory), 6.0, 0.0, 36.0);
    public NumberSetting maximumSelfDamage = new NumberSetting("MaximumSelfDamage", "MaximumSelf", "The maximum damage that can be dealt to you by crystals.", new CategorySetting.Visibility(damageCategory), 10.0, 0.0, 36.0);
    public NumberSetting lethalMultiplier = new NumberSetting("LethalMultiplier", "The amount of crystals that the target has to be killed by in order to ignore minimum damage.", new CategorySetting.Visibility(damageCategory), 1.5f, 0.0f, 4.0f);
    public BooleanSetting antiSuicide = new BooleanSetting("AntiSuicide", "Prevents crystals from accidentally killing you when you're low on health.", new CategorySetting.Visibility(damageCategory), true);
    public BooleanSetting ignoreTerrain = new BooleanSetting("IgnoreTerrain", "Ignores terrain that can be destroyed when calculating damage.", new CategorySetting.Visibility(damageCategory), true);

    public CategorySetting renderCategory = new CategorySetting("Render", "Contains all of the settings relating to position rendering.");
    public ModeSetting animationMode = new ModeSetting("Animation", "The animation that will be applied to the rendering.", new CategorySetting.Visibility(renderCategory), "Static", new String[]{"Static", "Slide"});
    public ModeSetting mode = new ModeSetting("Mode", "The mode for the auto crystal render.", new CategorySetting.Visibility(renderCategory), "Fade", new String[]{"Fade", "Shrink"});
    public NumberSetting duration = new NumberSetting("Duration", "The duration for the place render.", new CategorySetting.Visibility(renderCategory), 300, 0, 1000);
    public NumberSetting slideSmoothness = new NumberSetting("Smoothness", "The smoothness for the slide while place position is changing.", new CategorySetting.Visibility(renderCategory), 1, 0, 20);
    public ModeSetting renderMode = new ModeSetting("RenderMode", "The rendering that will be applied to the target position.", new CategorySetting.Visibility(renderCategory), "Both", new String[]{"None", "Fill", "Outline", "Both"});
    public ColorSetting fillColorUp = new ColorSetting("FillColorUp", "The color that will be used for the fill gradiant upper part rendering.", new ModeSetting.Visibility(renderMode, "Fill", "Both"), ColorUtils.getDefaultFillColor());
    public ColorSetting fillColorDown = new ColorSetting("FillColorDown", "The color that will be used for the fill gradiant lower part rendering.", new ModeSetting.Visibility(renderMode, "Fill", "Both"), ColorUtils.getDefaultFillColor());
    public ColorSetting outlineColorUp = new ColorSetting("OutlineColorUp", "The color that will be used for the outline gradiant upper part rendering.", new ModeSetting.Visibility(renderMode, "Outline", "Both"), ColorUtils.getDefaultOutlineColor());
    public ColorSetting outlineColorDown = new ColorSetting("OutlineColorDown", "The color that will be used for the outline gradiant lower part rendering.", new ModeSetting.Visibility(renderMode, "Outline", "Both"), ColorUtils.getDefaultOutlineColor());
    public BooleanSetting renderDamage = new BooleanSetting("RenderDamage", "Damage", "Renders the damage that the position will do to the opponent.", new CategorySetting.Visibility(renderCategory), false);
    public BooleanSetting icon = new BooleanSetting("Icon", "Renders a customizable crystal icon on the rendered position.", new CategorySetting.Visibility(renderCategory), false);
    public NumberSetting iconScale = new NumberSetting("IconScale", "The scaling that will be applied to the crystal icon rendering.", new BooleanSetting.Visibility(icon, true), 3, 1, 5);
    public NumberSetting iconRadius = new NumberSetting("IconRadius", "The difference between the outer circle and the inner circle.", new BooleanSetting.Visibility(icon, true), 2.0f, 0.0f, 5.0f);
    public ColorSetting iconColor = new ColorSetting("IconColor", "The color that will be used for the crystal icon rendering.", new BooleanSetting.Visibility(icon, true), ColorUtils.getDefaultColor());

    /**
     * Conservative upper bound (in blocks) on the distance an end crystal explosion can plausibly
     * deal meaningful damage across. Used purely to cheaply cull obviously-irrelevant crystals/
     * positions before running the real (expensive) damage calculation. Deliberately generous so
     * it never discards a candidate that {@link DamageUtils#getCrystalDamage} would have considered.
     */
    private static final double MAX_EFFECTIVE_EXPLOSION_RADIUS = 16.0;
    private static final double MAX_EFFECTIVE_EXPLOSION_RADIUS_SQ = MAX_EFFECTIVE_EXPLOSION_RADIUS * MAX_EFFECTIVE_EXPLOSION_RADIUS;

    // Created in onEnable()/torn down in onDisable() so the module can be safely toggled repeatedly.
    private ExecutorService executor;
    // Dropped instead of queued if a calculation is still in-flight, so the executor's queue can never bloat.
    private final AtomicBoolean isCalculating = new AtomicBoolean(false);

    private Runnable attackRunnable = null;
    private Runnable placeRunnable = null;

    private final ExpiringKeySet<Integer> attackedCrystals = new ExpiringKeySet<>(200L);
    private final ExpiringKeySet<BlockPos> placedCrystals = new ExpiringKeySet<>(200L);
    private final ExpiringKeySet<BlockPos> countedCrystals = new ExpiringKeySet<>(200L);

    private final Timer attackTimer = new Timer();
    private final Timer placeTimer = new Timer();
    private final Timer facePlaceTimer = new Timer();
    private final Timer loopTimer = new Timer();

    private final DecimalFormat decimalFormat = new DecimalFormat("0.00");

    private boolean sequenceAttack = false;
    private boolean sequencePlace = true;

    private boolean attackedSequentially = false;
    private boolean placedSequentially = false;

    // Written by the calculation thread, read by the main client thread - must stay volatile.
    @Getter private volatile PlayerEntity target = null;
    private volatile EndCrystalEntity attackTarget = null;
    private volatile PlaceTarget placeTarget = null;
    private volatile PlaceTarget mineTarget = null;

    private volatile String calculationTime = "0.00ms";
    private volatile int calculationCount = 0;
    @Getter private volatile String calculationDamage = "0.00";

    private final Counter crystalCounter = new Counter();
    private int crystalsPerSecond = 0;

    private int highestID = -100000;
    private int kickTicks = 0;

    @SubscribeEvent
    public void onPlayerUpdate(PlayerUpdateEvent event) {
        if (mc.player == null || mc.world == null) return;

        long ping = Sydney.SERVER_MANAGER.getPing();
        attackedCrystals.setExpiryWindow(ping * 2L);
        placedCrystals.setExpiryWindow(ping * 2L + (long) ((20 - attackSpeed.getValue().floatValue()) * 50L));
        countedCrystals.setExpiryWindow(ping * 2L);

        crystalsPerSecond = crystalCounter.getCount();

        if (asynchronous.getValue()) {
            if (executor != null && isCalculating.compareAndSet(false, true)) {
                try {
                    executor.submit(() -> {
                        try {
                            runCalculationPass();
                        } finally {
                            isCalculating.set(false);
                        }
                    });
                } catch (RejectedExecutionException e) {
                    isCalculating.set(false);
                }
            }
        } else {
            runCalculationPass();
        }

        if (gameLoop.getValue()) return;

        run();
    }

    /** The actual per-pass calculation work; runs either on the executor thread or, if Asynchronous is off, on the main thread. */
    private void runCalculationPass() {
        long startTime = System.nanoTime();

        attackTarget = calculateCrystals();
        placeTarget = calculatePlacements(null);

        calculationTime = decimalFormat.format((System.nanoTime() - startTime) / 1000000.0) + "ms";
        PlaceTarget currentPlaceTarget = placeTarget;
        calculationCount = currentPlaceTarget == null ? 0 : currentPlaceTarget.getCalculations();
        calculationDamage = currentPlaceTarget == null ? "0.00" : decimalFormat.format(currentPlaceTarget.getDamage());

        target = currentPlaceTarget == null ? null : currentPlaceTarget.getPlayer();

        if (blockDestruction.getValue() && asynchronous.getValue()) {
            SpeedMineModule module = Sydney.MODULE_MANAGER.getModule(SpeedMineModule.class);
            BlockPos position = null;

            if (module.getPrimary() != null && module.getPrimary().isMining()) position = module.getPrimary().getPosition();
            if (position != null) mineTarget = calculatePlacements(position);
        }
    }

    @SubscribeEvent
    public void onGameLoop(GameLoopEvent event) {
        if (mc.player == null || mc.world == null) return;
        if (!gameLoop.getValue()) return;
        if (!loopTimer.hasTimeElapsed(loopDelay.getValue().longValue()))
            return;

        loopTimer.reset();
        run();

        if (attackRunnable != null) {
            attackRunnable.run();
            attackRunnable = null;
        }

        if (placeRunnable != null) {
            placeRunnable.run();
            placeRunnable = null;
        }
    }

    private void run() {
        attackRunnable = null;
        placeRunnable = null;

        if (sequential.getValue().equalsIgnoreCase("None")) {
            if (sequenceAttack) {
                sequenceAttack = false;
                sequencePlace = true;

                attackCrystals();
                return;
            }

            if (sequencePlace) {
                sequenceAttack = true;
                sequencePlace = false;

                placeCrystals(false);
            }
        } else {
            if (attack.getValue()) attackCrystals();
            if (place.getValue()) placeCrystals(false);
        }
    }

    @SubscribeEvent
    public void onUpdateMovement$POST(UpdateMovementEvent.Post event) {
        if (mc.player == null || mc.world == null) return;

        if (attackRunnable != null) attackRunnable.run();
        if (placeRunnable != null) placeRunnable.run();
    }

    @SubscribeEvent
    public void onEntitySpawn(EntitySpawnEvent event) {
        if (mc.player == null || mc.world == null) return;

        if (!attack.getValue() || !instant.getValue()) return;
        if (!attackTimer.hasTimeElapsed(1000.0f - attackSpeed.getValue().floatValue() * 50.0f))
            return;

        if (!(event.getEntity() instanceof EndCrystalEntity crystal)) return;
        if (!placedCrystals.contains(crystal.getBlockPos().down())) return;

        double rangeSq = MathHelper.square(attackRange.getValue().doubleValue());
        double wallsRangeSq = MathHelper.square(attackWallsRange.getValue().doubleValue());
        if (!isValidCrystal(crystal, mc.player.getEyePos(), rangeSq, wallsRangeSq)) return;

        if (rotate.getValue().equalsIgnoreCase("Packet")) Sydney.ROTATION_MANAGER.packetRotate(RotationUtils.getRotations(Vec3d.ofCenter(crystal.getBlockPos(), 0)));
        if (rotate.getValue().equalsIgnoreCase("Normal")) Sydney.ROTATION_MANAGER.rotate(calculateRotations(Vec3d.ofCenter(crystal.getBlockPos(), 0)), Sydney.ROTATION_MANAGER.getModulePriority(this));

        attack(crystal);

        attackedSequentially = true;
        if (sequential.getValue().equalsIgnoreCase("Strong")) {
            placeCrystals(true);
        }
    }

    @SubscribeEvent
    public void onDestroyBlock(DestroyBlockEvent event) {
        if (mc.player == null || mc.world == null) return;

        kickTicks = 0;

        if (!blockDestruction.getValue()) return;
        if (!placeTimer.hasTimeElapsed(1000.0f - placeSpeed.getValue().floatValue() * 50.0f)) return;

        BlockPos minedPosition = event.getPosition();
        if (minedPosition == null) return;

        int slot = InventoryUtils.findHotbar(Items.END_CRYSTAL);
        int previousSlot = mc.player.getInventory().selectedSlot;
        boolean holdingCrystal = mc.player.getMainHandStack().getItem() == Items.END_CRYSTAL || mc.player.getOffHandStack().getItem() == Items.END_CRYSTAL;

        if (!autoSwitch.getValue().equalsIgnoreCase("None") && slot == -1 && !holdingCrystal)
            return;

        PlaceTarget currentMineTarget = this.mineTarget;
        if (currentMineTarget == null || (currentMineTarget.getPosition() != null && !minedPosition.equals(currentMineTarget.getException())))
            currentMineTarget = calculatePlacements(minedPosition);

        if (currentMineTarget == null || currentMineTarget.getPosition() == null) {
            Sydney.RENDER_MANAGER.setRenderPosition(null);
            return;
        }

        BlockPos position = currentMineTarget.getPosition();
        Sydney.RENDER_MANAGER.setRenderPosition(position);

        double placeRangeSq = MathHelper.square(placeRange.getValue().doubleValue());
        double placeWallsRangeSq = MathHelper.square(placeWallsRange.getValue().doubleValue());
        double distanceSq = mc.player.getEyePos().squaredDistanceTo(Vec3d.ofCenter(position));

        if (distanceSq > placeRangeSq) return;
        if (!WorldUtils.canSee(position) && (raytrace.getValue() || distanceSq > placeWallsRangeSq)) return;

        if (rotate.getValue().equalsIgnoreCase("Normal")) Sydney.ROTATION_MANAGER.rotate(calculateRotations(Vec3d.ofCenter(position, 1)), this, Sydney.ROTATION_MANAGER.getModulePriority(this) + 1);
        if (!rotate.getValue().equalsIgnoreCase("None")) Sydney.ROTATION_MANAGER.packetRotate(RotationUtils.getRotations(Vec3d.ofCenter(position, 1)));

        for (Entity entity : mc.world.getOtherEntities(null, new Box(position.up()))) {
            if (!(entity instanceof EndCrystalEntity)) continue;

            if (!rotate.getValue().equalsIgnoreCase("None")) Sydney.ROTATION_MANAGER.packetRotate(RotationUtils.getRotations(entity));

            mc.player.networkHandler.sendPacket(PlayerInteractEntityC2SPacket.attack(entity, mc.player.isSneaking()));
            mc.player.networkHandler.sendPacket(new HandSwingC2SPacket(Hand.MAIN_HAND));

            break;
        }

        SpeedMineModule module = Sydney.MODULE_MANAGER.getModule(SpeedMineModule.class);
        boolean useAltSwap = module.switchReset.getValue() && (module.switchMode.getValue().equalsIgnoreCase("Normal") || module.switchMode.getValue().equalsIgnoreCase("AltSwap") || module.switchMode.getValue().equalsIgnoreCase("AltPickup"));
        String switchMode = useAltSwap ? "AltSwap" : autoSwitch.getValue();

        executeWithItem(switchMode, slot, slot, previousSlot, !holdingCrystal, () -> place(position));
    }

    @SubscribeEvent
    public void onPacketReceive(PacketReceiveEvent event) {
        if (mc.player == null || mc.world == null) return;

        if (event.getPacket() instanceof EntitySpawnS2CPacket packet) {
            if (packet.getEntityId() > highestID) highestID = packet.getEntityId();

            BlockPos position = BlockPos.ofFloored(packet.getX(), packet.getY(), packet.getZ()).add(0, -1, 0);
            if (countedCrystals.contains(position)) {
                if (facePlaceTimer.hasTimeElapsed(facePlaceDelay.getValue().longValue() * 50L)) facePlaceTimer.reset();

                countedCrystals.remove(position);

                crystalCounter.increment();
                crystalsPerSecond = crystalCounter.getCount();
            }
        }

        if (event.getPacket() instanceof ExperienceOrbSpawnS2CPacket packet) {
            if (packet.getEntityId() > highestID) {
                highestID = packet.getEntityId();
            }
        }
    }

    @SubscribeEvent
    public void onPlayerDeath(PlayerDeathEvent event) {
        kickTicks = 0;
    }

    @SubscribeEvent
    public void onClientConnect(ClientConnectEvent event) {
        highestID = -100000;
    }

    @Override
    public void onEnable() {
        executor = Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, "AutoCrystal-Calculation");
            thread.setDaemon(true);
            return thread;
        });
        isCalculating.set(false);
    }

    @Override
    public void onDisable() {
        attackRunnable = null;
        placeRunnable = null;

        Sydney.RENDER_MANAGER.setRenderPosition(null);

        attackedCrystals.clear();
        placedCrystals.clear();
        countedCrystals.clear();

        attackedSequentially = false;
        placedSequentially = false;

        target = null;
        attackTarget = null;
        placeTarget = null;
        mineTarget = null;

        calculationTime = "0.00ms";
        calculationCount = 0;
        calculationDamage = "0.00";

        crystalCounter.reset();

        highestID = -100000;

        shutdownExecutor();
    }

    private void shutdownExecutor() {
        ExecutorService current = this.executor;
        this.executor = null;
        isCalculating.set(false);

        if (current == null) return;

        current.shutdown();
        try {
            if (!current.awaitTermination(250, TimeUnit.MILLISECONDS)) {
                current.shutdownNow();
            }
        } catch (InterruptedException e) {
            current.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public String getMetaData() {
        return calculationTime + ", " + calculationCount + ", " + calculationDamage + ", " + crystalsPerSecond;
    }

    private void attackCrystals() {
        Vec3d eyePos = mc.player.getEyePos();
        double attackRangeSq = MathHelper.square(attackRange.getValue().doubleValue());
        double attackWallsRangeSq = MathHelper.square(attackWallsRange.getValue().doubleValue());

        EndCrystalEntity overrideCrystal = null;

        PlaceTarget currentPlaceTarget = this.placeTarget;
        boolean hasObstructions = currentPlaceTarget != null && currentPlaceTarget.getObstructions() != null && !currentPlaceTarget.getObstructions().isEmpty();

        for (Entity entity : hasObstructions ? currentPlaceTarget.getObstructions() : mc.world.getEntities()) {
            if (!(entity instanceof EndCrystalEntity crystal)) continue;
            if (!hasObstructions && !placedCrystals.contains(crystal.getBlockPos().down())) continue;
            if (!isValidCrystal(crystal, eyePos, attackRangeSq, attackWallsRangeSq)) continue;

            overrideCrystal = crystal;
            break;
        }

        EndCrystalEntity crystal = overrideCrystal == null ? attackTarget : overrideCrystal;
        if (crystal == null) return;

        if (rotate.getValue().equalsIgnoreCase("Normal")) Sydney.ROTATION_MANAGER.rotate(calculateRotations(Vec3d.ofCenter(crystal.getBlockPos(), 0)), Sydney.ROTATION_MANAGER.getModulePriority(this));

        if (!attackTimer.hasTimeElapsed(1000.0f - attackSpeed.getValue().floatValue() * 50.0f) || attackedSequentially) {
            if (attackedSequentially) attackedSequentially = false;
            return;
        }

        Entity entity = mc.world.getEntityById(crystal.getId());
        if (!(entity instanceof EndCrystalEntity endCrystal)) return;
        if (!isValidCrystal(endCrystal, mc.player.getEyePos(), attackRangeSq, attackWallsRangeSq)) return;

        attackRunnable = () -> {
            if (rotate.getValue().equalsIgnoreCase("Packet")) Sydney.ROTATION_MANAGER.packetRotate(RotationUtils.getRotations(Vec3d.ofCenter(crystal.getBlockPos(), 0)));

            attack(crystal);
        };
    }

    private void placeCrystals(boolean sequentialCall) {
        PlaceTarget currentTarget = this.placeTarget;
        if (currentTarget == null || currentTarget.getPosition() == null) {
            Sydney.RENDER_MANAGER.setRenderPosition(null);
            return;
        }

        int slot = InventoryUtils.findHotbar(Items.END_CRYSTAL);
        int previousSlot = mc.player.getInventory().selectedSlot;
        boolean holdingCrystal = mc.player.getMainHandStack().getItem() == Items.END_CRYSTAL || mc.player.getOffHandStack().getItem() == Items.END_CRYSTAL;

        if (!autoSwitch.getValue().equalsIgnoreCase("None") && slot == -1 && !holdingCrystal)
            return;

        BlockPos position = currentTarget.getPosition();
        Sydney.RENDER_MANAGER.setRenderPosition(position);

        double placeRangeSq = MathHelper.square(placeRange.getValue().doubleValue());
        double placeWallsRangeSq = MathHelper.square(placeWallsRange.getValue().doubleValue());
        double distanceSq = mc.player.getEyePos().squaredDistanceTo(Vec3d.ofCenter(position));

        if (distanceSq > placeRangeSq) return;
        if (!mc.world.getWorldBorder().contains(position)) return;
        if (mc.world.getBlockState(position).getBlock() != Blocks.OBSIDIAN && mc.world.getBlockState(position).getBlock() != Blocks.BEDROCK) return;
        if (!mc.world.getBlockState(position.add(0, 1, 0)).isAir() || (placements.getValue().equalsIgnoreCase("Protocol") && !mc.world.getBlockState(position.add(0, 2, 0)).isAir())) return;
        if (!WorldUtils.canSee(position) && (raytrace.getValue() || distanceSq > placeWallsRangeSq)) return;
        if (mc.world.getOtherEntities(null, new Box(position.add(0, 1, 0))).stream().anyMatch(entity -> entity.isAlive() && !(entity instanceof ExperienceOrbEntity) && !(entity instanceof EndCrystalEntity))) return;

        if (rotate.getValue().equalsIgnoreCase("Normal")) Sydney.ROTATION_MANAGER.rotate(calculateRotations(Vec3d.ofCenter(position, 1)), Sydney.ROTATION_MANAGER.getModulePriority(this));

        if (!placeTimer.hasTimeElapsed(1000.0f - placeSpeed.getValue().floatValue() * 50.0f)) return;
        if (!sequentialCall && placedSequentially) {
            placedSequentially = false;
            return;
        }

        placeRunnable = () -> {
            if (rotate.getValue().equalsIgnoreCase("Packet")) Sydney.ROTATION_MANAGER.packetRotate(RotationUtils.getRotations(Vec3d.ofCenter(position, 1)));

            boolean stillNeedsCrystal = mc.player.getMainHandStack().getItem() != Items.END_CRYSTAL && mc.player.getOffHandStack().getItem() != Items.END_CRYSTAL;
            executeWithItem(autoSwitch.getValue(), slot, slot, previousSlot, stillNeedsCrystal, () -> place(position));

            if (godSync.getValue()) {
                runGodSync();
            }
        };

        if (sequentialCall) {
            placeRunnable.run();
            placeRunnable = null;

            placedSequentially = true;
        }
    }

    /** Predicted, ID-guessed attack packets sent immediately after a real placement - split out of placeCrystals() for readability. */
    private void runGodSync() {
        boolean canPredict = !antiKick.getValue()
                || (!(mc.player.getMainHandStack().getItem() instanceof ExperienceBottleItem)
                    && !(mc.player.getOffHandStack().getItem() instanceof ExperienceBottleItem)
                    && !Sydney.MODULE_MANAGER.getModule(ThrowXPModule.class).isToggled());

        if ((!antiKick.getValue() || kickTicks > kickThreshold.getValue().intValue()) && canPredict) {
            if (!fast.getValue()) {
                for (Entity entity : mc.world.getEntities()) {
                    if (entity.getId() <= highestID) continue;
                    highestID = entity.getId();
                }
            }

            for (int i = 1 - offset.getValue().intValue(); i < predictions.getValue().intValue(); ++i) {
                Entity entity = mc.world.getEntityById(highestID);
                if (entity == null || entity instanceof EndCrystalEntity) {
                    int id = highestID + i;

                    PlayerInteractEntityC2SPacket packet = PlayerInteractEntityC2SPacket.attack(mc.player, mc.player.isSneaking());
                    try {
                        Field field = PlayerInteractEntityC2SPacket.class.getDeclaredField(FabricLoader.getInstance().isDevelopmentEnvironment() ? "entityId" : "field_12870");
                        field.setAccessible(true);
                        field.setInt(packet, id);
                    } catch (Exception ignored) {
                    }

                    mc.getNetworkHandler().sendPacket(packet);
                    if (godSwing.getValue().equals("Strict")) mc.getNetworkHandler().sendPacket(new HandSwingC2SPacket(Hand.MAIN_HAND));

                    attackedCrystals.put(id);
                }
            }

            if (godSwing.getValue().equals("Normal")) mc.getNetworkHandler().sendPacket(new HandSwingC2SPacket(Hand.MAIN_HAND));
        }

        kickTicks++;
    }

    private EndCrystalEntity calculateCrystals() {
        if (!attack.getValue()) return null;
        if (shouldPause("Attack")) return null;

        List<PlayerEntity> players = getPlayers();
        if (players.isEmpty()) return null;

        List<PlayerContext> contexts = buildPlayerContexts(players);
        boolean suicideMode = Sydney.MODULE_MANAGER.getModule(SuicideModule.class).isToggled();

        Vec3d eyePos = mc.player.getEyePos();
        double attackRangeSq = MathHelper.square(attackRange.getValue().doubleValue());
        double attackWallsRangeSq = MathHelper.square(attackWallsRange.getValue().doubleValue());
        float lethalMultiplierValue = lethalMultiplier.getValue().floatValue();

        EndCrystalEntity optimalCrystal = null;
        float optimalDamage = 0.0f;

        for (Entity entity : mc.world.getEntities()) {
            if (!(entity instanceof EndCrystalEntity crystal)) continue;
            if (!isValidCrystal(crystal, eyePos, attackRangeSq, attackWallsRangeSq)) continue;

            if (!suicideMode) {
                float selfDamage = DamageUtils.getCrystalDamage(mc.player, null, crystal, ignoreTerrain.getValue());
                if (selfDamage > maximumSelfDamage.getValue().floatValue()) continue;
                if (antiSuicide.getValue() && selfDamage > mc.player.getHealth() + mc.player.getAbsorptionAmount()) continue;
            }

            boolean override = false;
            for (PlayerContext context : contexts) {
                PlayerEntity player = context.player();

                // Cheap distance cull before the expensive damage calculation.
                if (crystal.getBoundingBox().squaredMagnitude(player.getEyePos()) > MAX_EFFECTIVE_EXPLOSION_RADIUS_SQ) continue;

                float damage = DamageUtils.getCrystalDamage(player, context.extrapolatedBounds(), crystal, ignoreTerrain.getValue());
                float playerEffectiveHealth = player.getHealth() + player.getAbsorptionAmount();

                if (damage < context.minimumDamageThreshold() && damage < playerEffectiveHealth && !(damage * (1.0f + lethalMultiplierValue) >= playerEffectiveHealth))
                    continue;

                if (damage > optimalDamage || damage > playerEffectiveHealth) {
                    optimalCrystal = crystal;
                    optimalDamage = damage;

                    if (damage > playerEffectiveHealth) {
                        override = true;
                        break;
                    }
                }
            }

            if (override) break;
        }

        return optimalCrystal;
    }

    private PlaceTarget calculatePlacements(BlockPos exception) {
        if (!place.getValue()) return null;

        boolean holdingCrystal = mc.player.getMainHandStack().getItem() == Items.END_CRYSTAL || mc.player.getOffHandStack().getItem() == Items.END_CRYSTAL;
        if (shouldPause("Place") || ((autoSwitch.getValue().equalsIgnoreCase("None") || InventoryUtils.findHotbar(Items.END_CRYSTAL) == -1) && !holdingCrystal))
            return null;

        List<PlayerEntity> players = getPlayers();
        if (players.isEmpty()) return null;

        List<PlayerContext> contexts = buildPlayerContexts(players);
        boolean suicideMode = Sydney.MODULE_MANAGER.getModule(SuicideModule.class).isToggled();

        Vec3d eyePos = mc.player.getEyePos();
        double placeRangeSq = MathHelper.square(placeRange.getValue().doubleValue());
        double placeWallsRangeSq = MathHelper.square(placeWallsRange.getValue().doubleValue());
        double reach = Math.max(placeRange.getValue().doubleValue(), placeWallsRange.getValue().doubleValue());
        boolean protocolPlacements = placements.getValue().equalsIgnoreCase("Protocol");
        int obstructionAge = (20 - attackSpeed.getValue().intValue()) + 15;
        float lethalMultiplierValue = lethalMultiplier.getValue().floatValue();

        BlockPos playerPos = mc.player.getBlockPos();

        BlockPos optimalPosition = null;
        PlayerEntity optimalPlayer = null;
        List<Entity> obstructions = new ArrayList<>();
        float optimalDamage = 0.0f;
        int calculations = 0;

        // Loop-invariant: computed once instead of on every iteration of the loop condition below.
        int radius = Sydney.WORLD_MANAGER.getRadius(reach);

        for (int i = 0; i < radius; i++) {
            BlockPos position = playerPos.add(Sydney.WORLD_MANAGER.getOffset(i));

            double distanceSq = eyePos.squaredDistanceTo(Vec3d.ofCenter(position));
            if (distanceSq > placeRangeSq) continue;

            // Cheap sphere-vs-players cull before any world/block-state lookups: approximates
            // "intersect the client's reach with a bounding sphere around valid players".
            if (!isWithinExplosionRangeOfAnyPlayer(position, contexts)) continue;

            if (!mc.world.getWorldBorder().contains(position)) continue;

            var block = mc.world.getBlockState(position).getBlock();
            if (block != Blocks.OBSIDIAN && block != Blocks.BEDROCK) continue;

            BlockPos abovePosition = position.add(0, 1, 0);
            if (!mc.world.getBlockState(abovePosition).isAir()) continue;
            if (protocolPlacements && !mc.world.getBlockState(position.add(0, 2, 0)).isAir()) continue;

            if (!WorldUtils.canSee(position) && (raytrace.getValue() || distanceSq > placeWallsRangeSq)) continue;

            // Single spatial query + single pass instead of two separate queries/streams.
            Box aboveBox = new Box(abovePosition);
            List<Entity> entitiesAbove = mc.world.getOtherEntities(null, aboveBox);

            boolean blockedByLivingEntity = false;
            List<Entity> obstructingCrystals = null;

            for (Entity entity : entitiesAbove) {
                if (entity instanceof EndCrystalEntity crystal) {
                    if (crystal.age >= obstructionAge) {
                        if (obstructingCrystals == null) obstructingCrystals = new ArrayList<>(2);
                        obstructingCrystals.add(crystal);
                    }
                    continue;
                }

                if (entity.isAlive() && !(entity instanceof ExperienceOrbEntity)) {
                    blockedByLivingEntity = true;
                    break;
                }
            }
            if (blockedByLivingEntity) continue;

            if (!suicideMode) {
                float selfDamage = DamageUtils.getCrystalDamage(mc.player, null, position, exception, ignoreTerrain.getValue());
                if (selfDamage > maximumSelfDamage.getValue().floatValue()) continue;
                if (antiSuicide.getValue() && selfDamage > mc.player.getHealth() + mc.player.getAbsorptionAmount()) continue;
            }

            boolean override = false;
            for (PlayerContext context : contexts) {
                PlayerEntity player = context.player();

                // Strict squared-distance pre-check before the expensive damage calculation.
                if (player.squaredDistanceTo(position.getX(), position.getY(), position.getZ()) > MAX_EFFECTIVE_EXPLOSION_RADIUS_SQ)
                    continue;

                calculations++;

                float damage = DamageUtils.getCrystalDamage(player, context.extrapolatedBounds(), position, exception, ignoreTerrain.getValue());
                float playerEffectiveHealth = player.getHealth() + player.getAbsorptionAmount();

                if (damage < context.minimumDamageThreshold() && damage < playerEffectiveHealth && !(damage * (1.0f + lethalMultiplierValue) >= playerEffectiveHealth))
                    continue;

                if (exception == null && obstructingCrystals != null) {
                    obstructions.add(obstructingCrystals.get(0));
                    break;
                }

                if (damage > optimalDamage || damage > playerEffectiveHealth) {
                    optimalPosition = position;
                    optimalPlayer = player;
                    optimalDamage = damage;

                    if (damage > playerEffectiveHealth) {
                        override = true;
                        break;
                    }
                }
            }

            if (override) break;
        }

        if (optimalPosition == null) return new PlaceTarget(null, null, obstructions, null, 0.0f, calculations);
        return new PlaceTarget(optimalPosition, optimalPlayer, obstructions, exception, optimalDamage, calculations);
    }

    /**
     * Pre-computes, once per calculation pass, the values that calculateCrystals()/calculatePlacements()
     * previously recomputed redundantly inside their block/crystal loops (extrapolated position and
     * minimum-damage threshold depend only on the player, never on the candidate block or crystal).
     */
    private List<PlayerContext> buildPlayerContexts(List<PlayerEntity> players) {
        List<PlayerContext> contexts = new ArrayList<>(players.size());
        float baseMinimumDamage = minimumDamage.getValue().floatValue();
        int extrapolationTicks = extrapolation.getValue().intValue();

        for (PlayerEntity player : players) {
            Box extrapolatedBounds = PositionUtils.extrapolate(player, extrapolationTicks);
            float threshold = getMinimumDamage(player, baseMinimumDamage);
            contexts.add(new PlayerContext(player, extrapolatedBounds, threshold));
        }

        return contexts;
    }

    private boolean isWithinExplosionRangeOfAnyPlayer(BlockPos position, List<PlayerContext> contexts) {
        for (PlayerContext context : contexts) {
            PlayerEntity player = context.player();
            if (player.squaredDistanceTo(position.getX(), position.getY(), position.getZ()) <= MAX_EFFECTIVE_EXPLOSION_RADIUS_SQ) {
                return true;
            }
        }
        return false;
    }

    /** Consolidates the alive/inhibited/border/range/visibility checks that were previously duplicated across four call sites. */
    private boolean isValidCrystal(EndCrystalEntity crystal, Vec3d eyePos, double rangeSq, double wallsRangeSq) {
        if (!crystal.isAlive()) return false;
        if (inhibit.getValue() && attackedCrystals.contains(crystal.getId())) return false;

        double distanceSq = crystal.getBoundingBox().squaredMagnitude(eyePos);
        if (distanceSq > rangeSq) return false;
        if (!mc.world.getWorldBorder().contains(crystal.getBlockPos())) return false;
        if (!WorldUtils.canSee(crystal) && (raytrace.getValue() || distanceSq > wallsRangeSq)) return false;

        return true;
    }

    private float[] calculateRotations(Vec3d vec3d) {
        float[] rotations = RotationUtils.getRotations(vec3d);

        if (yawStep.getValue()) {
            float yaw;

            float difference = Sydney.ROTATION_MANAGER.getServerYaw() - rotations[0];
            if (Math.abs(difference) > 180.0f) difference += difference > 0.0f ? -360.0f : 360.0f;

            float deltaYaw = (difference > 0.0f ? -1 : 1) * yawStepThreshold.getValue().floatValue();

            if (Math.abs(difference) > yawStepThreshold.getValue().floatValue()) yaw = Sydney.ROTATION_MANAGER.getServerYaw() + deltaYaw;
            else yaw = rotations[0];

            rotations[0] = yaw;
        }

        return rotations;
    }

    private void attack(EndCrystalEntity crystal) {
        int previousSlot = mc.player.getInventory().selectedSlot;
        boolean needsSwordSwitch = !antiWeakness.getValue().equalsIgnoreCase("None") && mc.player.hasStatusEffect(StatusEffects.WEAKNESS);
        int swordSlot = needsSwordSwitch ? InventoryUtils.findBestSword(InventoryUtils.HOTBAR_START, InventoryUtils.HOTBAR_END) : -1;

        executeWithItem(antiWeakness.getValue(), swordSlot, 0, previousSlot, needsSwordSwitch, () -> {
            mc.getNetworkHandler().sendPacket(PlayerInteractEntityC2SPacket.attack(crystal, mc.player.isSneaking()));
            mc.getNetworkHandler().sendPacket(new HandSwingC2SPacket(Hand.MAIN_HAND));
        });

        attackedCrystals.put(crystal.getId());
        attackTimer.reset();
    }

    private void place(BlockPos position) {
        Hand hand = mc.player.getOffHandStack().getItem() == Items.END_CRYSTAL ? Hand.OFF_HAND : Hand.MAIN_HAND;
        Direction direction = WorldUtils.getClosestDirection(position, true);

        mc.getNetworkHandler().sendPacket(new PlayerInteractBlockC2SPacket(hand, new BlockHitResult(WorldUtils.getHitVector(position, direction), direction, position, false), 0));

        switch (swing.getValue()) {
            case "Default" -> mc.player.swingHand(hand);
            case "Packet" -> mc.getNetworkHandler().sendPacket(new HandSwingC2SPacket(hand));
            case "Mainhand" -> mc.player.swingHand(Hand.MAIN_HAND);
            case "Offhand" -> mc.player.swingHand(Hand.OFF_HAND);
            case "Both" -> {
                mc.player.swingHand(Hand.MAIN_HAND);
                mc.player.swingHand(Hand.OFF_HAND);
            }
        }

        placedCrystals.put(position);
        countedCrystals.put(position);
        placeTimer.reset();
    }

    /**
     * Wraps the repeated "swap to item, run action, silently swap back" pattern used by attack(),
     * placeCrystals(), and onDestroyBlock(). switchToSlot/switchBackSlot are kept separate (rather
     * than a single slot parameter) so each call site can preserve its original swap-back argument
     * exactly as before.
     */
    private void executeWithItem(String mode, int switchToSlot, int switchBackSlot, int previousSlot, boolean shouldSwitch, Runnable action) {
        boolean switched = shouldSwitch && !mode.equalsIgnoreCase("None") && switchToSlot != -1;

        if (switched) InventoryUtils.switchSlot(mode, switchToSlot, previousSlot);
        action.run();
        if (switched) InventoryUtils.switchBack(mode, switchBackSlot, previousSlot);
    }

    private List<PlayerEntity> getPlayers() {
        List<PlayerEntity> players = new ArrayList<>();
        if (Sydney.MODULE_MANAGER.getModule(SuicideModule.class).isToggled()) {
            players.add(mc.player);
            return players;
        }

        for (PlayerEntity player : mc.world.getPlayers()) {
            if (player == mc.player) continue;
            if (!player.isAlive()) continue;
            if (mc.player.squaredDistanceTo(player) > MathHelper.square(enemyRange.getValue().doubleValue())) continue;
            if (Sydney.FRIEND_MANAGER.contains(player.getName().getString())) continue;

            players.add(player);
        }

        return players;
    }

    private boolean shouldPause(String process) {
        boolean eatingFlag = (whileEating.getValue().equalsIgnoreCase("None") || (process.equalsIgnoreCase("Attack") && whileEating.getValue().equalsIgnoreCase("Place")) || (process.equalsIgnoreCase("Place") && whileEating.getValue().equalsIgnoreCase("Attack")));
        return eatingFlag && mc.player.isUsingItem();
    }

    private float getMinimumDamage(PlayerEntity player, float minimumDamage) {
        if (player == null) return minimumDamage;

        if (chestBreak.getValue() && mc.world.getOtherEntities(null, new Box(player.getBlockPos()).expand(1)).stream().anyMatch(entity -> entity instanceof ItemEntity item && item.getStack().getItem() == Items.OBSIDIAN && item.getStack().getCount() >= 8 && item.age <= 2 + Sydney.SERVER_MANAGER.getPingDelay() + (20 - placeSpeed.getValue().intValue())) && !mc.world.getOtherEntities(null, new Box(mc.player.getBlockPos()).expand(1)).stream().anyMatch(entity -> entity instanceof ItemEntity item && item.getStack().getItem() == Items.OBSIDIAN && item.getStack().getCount() >= 8 && item.age <= 2 + Sydney.SERVER_MANAGER.getPingDelay() + (20 - placeSpeed.getValue().intValue()))) return 2.0f;
        if (facePlaceMode.getValue().equalsIgnoreCase("None")) return minimumDamage;

        if (facePlaceSpeed.getValue().equalsIgnoreCase("Normal") || facePlaceTimer.hasTimeElapsed(facePlaceDelay.getValue().longValue() * 50L)) {
            if (facePlaceMode.getValue().equalsIgnoreCase("Always")) return Math.min(minimumDamage, 2.0f);
            if (facePlaceMode.getValue().equalsIgnoreCase("Dynamic") && healthPlace.getValue() && (player.getHealth() + player.getAbsorptionAmount()) <= health.getValue().floatValue()) return Math.min(minimumDamage, 2.0f);
            if (facePlaceMode.getValue().equalsIgnoreCase("Dynamic") && armorPlace.getValue()) {
                for (ItemStack stack : player.getArmorItems()) {
                    if (stack == null || !(stack.getItem() instanceof ArmorItem)) continue;
                    if (Math.round(((stack.getMaxDamage() - stack.getDamage()) * 100.0) / stack.getMaxDamage()) <= percentage.getValue().intValue()) {
                        return Math.min(minimumDamage, 2.0f);
                    }
                }
            }
        }

        return minimumDamage;
    }

    @Getter @AllArgsConstructor
    public static class PlaceTarget {
        private final BlockPos position;
        private final PlayerEntity player;
        private final List<Entity> obstructions;
        private final BlockPos exception;
        private final float damage;
        private final int calculations;

        public PlaceTarget clone() {
            return new PlaceTarget(position, player, obstructions, exception, damage, calculations);
        }
    }

    /** Per-player values that calculateCrystals()/calculatePlacements() need on every candidate, but which don't actually depend on the candidate - computed once per pass instead of once per (candidate x player). */
    private record PlayerContext(PlayerEntity player, Box extrapolatedBounds, float minimumDamageThreshold) {}

    /**
     * A small wrapper around a Guava {@link Cache} that lets the expiry window change at runtime
     * (e.g. as ping fluctuates) without scanning every entry on every tick. Guava purges expired
     * entries lazily on read/write, which replaces the original's full entrySet().removeIf(...)
     * scan every tick with amortized, allocation-light cleanup. Thread-safe: reads/writes always
     * go through the current AtomicReference, and rebuilds only happen when the target window
     * actually changes by a meaningful amount.
     */
    private static final class ExpiringKeySet<K> {
        private final AtomicReference<Cache<K, Boolean>> delegate;
        private volatile long durationMillis;

        ExpiringKeySet(long initialDurationMillis) {
            this.durationMillis = Math.max(initialDurationMillis, 1L);
            this.delegate = new AtomicReference<>(build(this.durationMillis));
        }

        private static <K> Cache<K, Boolean> build(long durationMillis) {
            return CacheBuilder.newBuilder()
                    .expireAfterWrite(durationMillis, TimeUnit.MILLISECONDS)
                    .build();
        }

        void setExpiryWindow(long newDurationMillis) {
            long clamped = Math.max(newDurationMillis, 1L);
            if (Math.abs(clamped - durationMillis) < 25L) return;

            Cache<K, Boolean> fresh = build(clamped);
            fresh.putAll(delegate.get().asMap());

            durationMillis = clamped;
            delegate.set(fresh);
        }

        void put(K key) {
            delegate.get().put(key, Boolean.TRUE);
        }

        boolean contains(K key) {
            return delegate.get().getIfPresent(key) != null;
        }

        void remove(K key) {
            delegate.get().invalidate(key);
        }

        void clear() {
            delegate.get().invalidateAll();
        }
    }
}
