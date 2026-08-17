package net.shoreline.client.util;

import net.minecraft.client.MinecraftClient;
import net.minecraft.network.packet.c2s.play.PlayerActionC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerActionC2SPacket.Action;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

/**
 * VanillaBlockBreaking
 * 
 * Integrated with the Sydney client codebase (package net.shoreline.client.util).
 * Changes made:
 *  - Uses MinecraftClient.getInstance() internally so callers from the client codebase
 *    don't need to pass a MinecraftClient reference around.
 *  - Adds convenience overloads that mirror the original standalone API but fit
 *    the project's coding conventions.
 *
 * This utility remains deliberately small and educational: it computes the exact
 * vanilla tick count required to break a block (based on hardness, tool speed,
 * Efficiency, Haste, and Mining Fatigue) and sends the vanilla START/STOP destroy
 * packets in proper order. The returned BreakSession must be ticked once per
 * client tick from the project's tick handler.
 */
public final class VanillaBlockBreaking
{
    private VanillaBlockBreaking() { /* static utility */ }

    private static MinecraftClient mc()
    {
        return MinecraftClient.getInstance();
    }

    /**
     * Compute the mining fatigue multiplier used by vanilla: each level multiplies speed by 0.3.
     * miningFatigueAmplifier is the effect amplifier (0 = Mining Fatigue I, 1 = II, ...).
     * Pass -1 to indicate no Mining Fatigue.
     */
    public static double miningFatigueMultiplier(int miningFatigueAmplifier)
    {
        if (miningFatigueAmplifier < 0) return 1.0;
        // Amplifier 0 => 0.3^1 = 0.3 (Mining Fatigue I)
        return Math.pow(0.3, miningFatigueAmplifier + 1);
    }

    /**
     * Compute haste multiplier: each level adds +20% speed.
     * hasteAmplifier is the effect amplifier (0 = Haste I, 1 = Haste II, ...).
     * Pass -1 to indicate no Haste.
     */
    public static double hasteMultiplier(int hasteAmplifier)
    {
        if (hasteAmplifier < 0) return 1.0;
        // Amplifier 0 => +20% (Haste I)
        return 1.0 + 0.2 * (hasteAmplifier + 1);
    }

    /**
     * Compute the vanilla "effective mining speed" used in vanilla progress formula.
     *
     * Parameters:
     * - toolBaseSpeed : the tool's base mining speed for that block (e.g., pickaxe speed when correct tool).
     * - efficiencyLevel : Efficiency enchantment level (0 if none).
     * - hasteAmplifier : effect amplifier (0 = Haste I) or -1 if none.
     * - miningFatigueAmplifier : effect amplifier (0 = Mining Fatigue I) or -1 if none.
     * - correctTool : true if the current tool is correct for the block; false otherwise.
     *
     * Notes:
     * - If correctTool is false, vanilla effectively uses base speed = 1.0 (very slow).
     * - Efficiency bonus is (level*level + 1) and is added to the base speed (vanilla).
     */
    public static double effectiveMiningSpeed(double toolBaseSpeed, int efficiencyLevel,
                                              int hasteAmplifier, int miningFatigueAmplifier,
                                              boolean correctTool)
    {
        double base = correctTool ? toolBaseSpeed : 1.0;
        if (efficiencyLevel > 0)
        {
            base += (efficiencyLevel * efficiencyLevel + 1);
        }

        base *= hasteMultiplier(hasteAmplifier);
        base *= miningFatigueMultiplier(miningFatigueAmplifier);

        return base;
    }

    /**
     * Compute vanilla progress per tick (fraction of progress bar filled each tick).
     *
     * Vanilla formula:
     *  progressPerTick = effectiveSpeed / blockHardness / (correctTool ? 30.0 : 100.0)
     *
     * If blockHardness <= 0 (e.g. air or instantly breakable), this returns Double.POSITIVE_INFINITY.
     */
    public static double progressPerTick(double blockHardness, double toolBaseSpeed, int efficiencyLevel,
                                         int hasteAmplifier, int miningFatigueAmplifier, boolean correctTool)
    {
        if (blockHardness <= 0.0) return Double.POSITIVE_INFINITY; // instant or invalid hardness
        double effSpeed = effectiveMiningSpeed(toolBaseSpeed, efficiencyLevel,
                hasteAmplifier, miningFatigueAmplifier, correctTool);

        double denom = correctTool ? 30.0 : 100.0;
        return effSpeed / blockHardness / denom;
    }

    /**
     * Compute the number of whole client ticks required to break the block given the parameters.
     * This uses vanilla's rule: block breaks when cumulative progress >= 1.0 where each tick adds progressPerTick.
     *
     * Returns:
     *  - positive integer: number of ticks to reach >=1.0 progress (>=1).
     *  - Integer.MAX_VALUE if the block is effectively unbreakable with the provided inputs (progressPerTick <= 0).
     *  - 0 if blockHardness <= 0 (instant).
     */
    public static int ticksToBreak(double blockHardness, double toolBaseSpeed, int efficiencyLevel,
                                   int hasteAmplifier, int miningFatigueAmplifier, boolean correctTool)
    {
        double ppt = progressPerTick(blockHardness, toolBaseSpeed, efficiencyLevel,
                hasteAmplifier, miningFatigueAmplifier, correctTool);

        if (ppt == Double.POSITIVE_INFINITY)
        {
            return 0; // instantaneous break
        }
        if (ppt <= 0.0)
        {
            return Integer.MAX_VALUE; // will never break with these parameters
        }

        // number of ticks needed so that ticks * ppt >= 1.0
        return (int) Math.ceil(1.0 / ppt);
    }

    /**
     * Start a vanilla-accurate breaking sequence: sends START_DESTROY_BLOCK and returns a BreakSession.
     * The returned BreakSession must be ticked once per client tick from your tick handler: session.tick().
     *
     * Parameters for the math are the same as ticksToBreak(...).
     */
    public static BreakSession startBreaking(BlockPos pos, double blockHardness,
                                             double toolBaseSpeed, int efficiencyLevel,
                                             int hasteAmplifier, int miningFatigueAmplifier,
                                             boolean correctTool)
    {
        return startBreaking(mc(), pos, blockHardness, toolBaseSpeed, efficiencyLevel,
                hasteAmplifier, miningFatigueAmplifier, correctTool);
    }

    /**
     * Backwards-compatible variant that accepts an explicit MinecraftClient instance. Prefer the no-arg overload above
     * when calling from client-side code within the project.
     */
    public static BreakSession startBreaking(MinecraftClient mc, BlockPos pos, double blockHardness,
                                             double toolBaseSpeed, int efficiencyLevel,
                                             int hasteAmplifier, int miningFatigueAmplifier,
                                             boolean correctTool)
    {
        int ticksNeeded = ticksToBreak(blockHardness, toolBaseSpeed, efficiencyLevel,
                hasteAmplifier, miningFatigueAmplifier, correctTool);

        // send START packet immediately (vanilla sequence)
        if (mc.player != null && mc.player.networkHandler != null)
        {
            mc.player.networkHandler.sendPacket(
                    new PlayerActionC2SPacket(Action.START_DESTROY_BLOCK, pos, Direction.UP));
        }

        // If ticksNeeded == 0, immediately send STOP and return a completed session.
        if (ticksNeeded == 0)
        {
            if (mc.player != null && mc.player.networkHandler != null)
            {
                mc.player.networkHandler.sendPacket(
                        new PlayerActionC2SPacket(Action.STOP_DESTROY_BLOCK, pos, Direction.UP));
            }
            return BreakSession.completed(pos);
        }

        if (ticksNeeded == Integer.MAX_VALUE)
        {
            // cannot break with given params; return a session that will not auto-complete.
            return BreakSession.infinite(pos);
        }

        // normal case: return a session that will countdown when ticked.
        return BreakSession.active(pos, ticksNeeded);
    }

    /**
     * Session representing an in-progress breaking operation. The caller must call tick() once per client tick.
     */
    public static final class BreakSession
    {
        private final BlockPos pos;
        private int remainingTicks;
        private boolean completed;
        private final boolean infinite;

        private BreakSession(BlockPos pos, int remainingTicks, boolean completed, boolean infinite)
        {
            this.pos = pos;
            this.remainingTicks = remainingTicks;
            this.completed = completed;
            this.infinite = infinite;
        }

        private static BreakSession active(BlockPos pos, int ticks)
        {
            return new BreakSession(pos, ticks, false, false);
        }

        private static BreakSession completed(BlockPos pos)
        {
            return new BreakSession(pos, 0, true, false);
        }

        private static BreakSession infinite(BlockPos pos)
        {
            return new BreakSession(pos, Integer.MAX_VALUE, false, true);
        }

        /**
         * Call once per client tick from your tick handler. When this method returns true, the STOP_DESTROY_BLOCK
         * packet was sent and the session is complete.
         *
         * If the session was created as "infinite" (cannot break), this method will do nothing and always return false.
         */
        public boolean tick()
        {
            return tick(mc());
        }

        /**
         * Call once per client tick and provide a MinecraftClient instance. This variant is useful if the caller
         * prefers to avoid the static getInstance() call.
         */
        public boolean tick(MinecraftClient mc)
        {
            if (completed || infinite) return completed;

            // decrement on each client tick
            remainingTicks--;
            if (remainingTicks <= 0)
            {
                // send STOP packet exactly when we've elapsed the correct number of ticks
                if (mc.player != null && mc.player.networkHandler != null)
                {
                    mc.player.networkHandler.sendPacket(
                            new PlayerActionC2SPacket(Action.STOP_DESTROY_BLOCK, pos, Direction.UP));
                }
                completed = true;
                return true;
            }
            return false;
        }

        /**
         * Abort the breaking sequence immediately; sends STOP_DESTROY_BLOCK and marks session complete.
         */
        public void abort()
        {
            abort(mc());
        }

        public void abort(MinecraftClient mc)
        {
            if (completed) return;
            if (mc.player != null && mc.player.networkHandler != null)
            {
                mc.player.networkHandler.sendPacket(
                        new PlayerActionC2SPacket(Action.STOP_DESTROY_BLOCK, pos, Direction.UP));
            }
            completed = true;
        }

        public boolean isCompleted()
        {
            return completed;
        }

        public boolean isInfinite()
        {
            return infinite;
        }

        public BlockPos getPos()
        {
            return pos;
        }

        public int getRemainingTicks()
        {
            return remainingTicks;
        }
    }
}
