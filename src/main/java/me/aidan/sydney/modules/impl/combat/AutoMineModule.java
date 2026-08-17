package me.aidan.sydney.modules.impl.combat;

import net.minecraft.client.MinecraftClient;
import net.minecraft.network.packet.c2s.play.PlayerActionC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerActionC2SPacket.Action;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

/**
 * AutoMineModule
 *
 * Integrated helper placed in sydney's module package. This class preserves the
 * exact vanilla block-breaking math and provides a small BreakSession helper that
 * sends START_DESTROY_BLOCK immediately and STOP_DESTROY_BLOCK after the exact
 * number of client ticks computed by vanilla mechanics.
 *
 * NOTE: This is a utility-style class placed under modules for discoverability.
 * It intentionally does not perform any automation loops — callers must tick
 * the BreakSession once per client tick from the project's tick handler.
 */
public final class AutoMineModule {
    private AutoMineModule() { /* utility */ }

    private static MinecraftClient mc() { return MinecraftClient.getInstance(); }

    public static double miningFatigueMultiplier(int miningFatigueAmplifier) {
        if (miningFatigueAmplifier < 0) return 1.0;
        return Math.pow(0.3, miningFatigueAmplifier + 1);
    }

    public static double hasteMultiplier(int hasteAmplifier) {
        if (hasteAmplifier < 0) return 1.0;
        return 1.0 + 0.2 * (hasteAmplifier + 1);
    }

    public static double effectiveMiningSpeed(double toolBaseSpeed, int efficiencyLevel,
                                              int hasteAmplifier, int miningFatigueAmplifier,
                                              boolean correctTool) {
        double base = correctTool ? toolBaseSpeed : 1.0;
        if (efficiencyLevel > 0) {
            base += (efficiencyLevel * efficiencyLevel + 1);
        }
        base *= hasteMultiplier(hasteAmplifier);
        base *= miningFatigueMultiplier(miningFatigueAmplifier);
        return base;
    }

    public static double progressPerTick(double blockHardness, double toolBaseSpeed, int efficiencyLevel,
                                         int hasteAmplifier, int miningFatigueAmplifier, boolean correctTool) {
        if (blockHardness <= 0.0) return Double.POSITIVE_INFINITY;
        double effSpeed = effectiveMiningSpeed(toolBaseSpeed, efficiencyLevel,
                hasteAmplifier, miningFatigueAmplifier, correctTool);
        double denom = correctTool ? 30.0 : 100.0;
        return effSpeed / blockHardness / denom;
    }

    public static int ticksToBreak(double blockHardness, double toolBaseSpeed, int efficiencyLevel,
                                   int hasteAmplifier, int miningFatigueAmplifier, boolean correctTool) {
        double ppt = progressPerTick(blockHardness, toolBaseSpeed, efficiencyLevel,
                hasteAmplifier, miningFatigueAmplifier, correctTool);
        if (ppt == Double.POSITIVE_INFINITY) return 0;
        if (ppt <= 0.0) return Integer.MAX_VALUE;
        return (int) Math.ceil(1.0 / ppt);
    }

    public static BreakSession startBreaking(BlockPos pos, double blockHardness,
                                            double toolBaseSpeed, int efficiencyLevel,
                                            int hasteAmplifier, int miningFatigueAmplifier,
                                            boolean correctTool) {
        return startBreaking(mc(), pos, blockHardness, toolBaseSpeed, efficiencyLevel,
                hasteAmplifier, miningFatigueAmplifier, correctTool);
    }

    public static BreakSession startBreaking(MinecraftClient mc, BlockPos pos, double blockHardness,
                                            double toolBaseSpeed, int efficiencyLevel,
                                            int hasteAmplifier, int miningFatigueAmplifier,
                                            boolean correctTool) {
        int ticksNeeded = ticksToBreak(blockHardness, toolBaseSpeed, efficiencyLevel,
                hasteAmplifier, miningFatigueAmplifier, correctTool);

        if (mc.player != null && mc.player.networkHandler != null) {
            mc.player.networkHandler.sendPacket(
                    new PlayerActionC2SPacket(Action.START_DESTROY_BLOCK, pos, Direction.UP));
        }

        if (ticksNeeded == 0) {
            if (mc.player != null && mc.player.networkHandler != null) {
                mc.player.networkHandler.sendPacket(
                        new PlayerActionC2SPacket(Action.STOP_DESTROY_BLOCK, pos, Direction.UP));
            }
            return BreakSession.completed(pos);
        }

        if (ticksNeeded == Integer.MAX_VALUE) {
            return BreakSession.infinite(pos);
        }

        return BreakSession.active(pos, ticksNeeded);
    }

    public static final class BreakSession {
        private final BlockPos pos;
        private int remainingTicks;
        private boolean completed;
        private final boolean infinite;

        private BreakSession(BlockPos pos, int remainingTicks, boolean completed, boolean infinite) {
            this.pos = pos;
            this.remainingTicks = remainingTicks;
            this.completed = completed;
            this.infinite = infinite;
        }

        private static BreakSession active(BlockPos pos, int ticks) { return new BreakSession(pos, ticks, false, false); }
        private static BreakSession completed(BlockPos pos) { return new BreakSession(pos, 0, true, false); }
        private static BreakSession infinite(BlockPos pos) { return new BreakSession(pos, Integer.MAX_VALUE, false, true); }

        public boolean tick() { return tick(mc()); }

        public boolean tick(MinecraftClient mc) {
            if (completed || infinite) return completed;
            remainingTicks--;
            if (remainingTicks <= 0) {
                if (mc.player != null && mc.player.networkHandler != null) {
                    mc.player.networkHandler.sendPacket(
                            new PlayerActionC2SPacket(Action.STOP_DESTROY_BLOCK, pos, Direction.UP));
                }
                completed = true;
                return true;
            }
            return false;
        }

        public void abort() { abort(mc()); }
        public void abort(MinecraftClient mc) {
            if (completed) return;
            if (mc.player != null && mc.player.networkHandler != null) {
                mc.player.networkHandler.sendPacket(
                        new PlayerActionC2SPacket(Action.STOP_DESTROY_BLOCK, pos, Direction.UP));
            }
            completed = true;
        }

        public boolean isCompleted() { return completed; }
        public boolean isInfinite() { return infinite; }
        public BlockPos getPos() { return pos; }
        public int getRemainingTicks() { return remainingTicks; }
    }
}
