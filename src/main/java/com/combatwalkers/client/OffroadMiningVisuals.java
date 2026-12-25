package com.combatwalkers.client;

import com.combatwalkers.network.CombatWalkerMiningPayload;
import net.minecraft.core.BlockPos;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Client-side cosmetic spin state for powered bore cutting wheels. Keyed by
 * the wheel block's plot position, which is what Offroad's block entity
 * renderer sees for the wheel on a walker arm sub-level.
 */
public final class OffroadMiningVisuals {
    private record Spin(float previousAngle, float angle) {
    }

    private static final Map<Long, Spin> WHEELS = new ConcurrentHashMap<>();
    private static final Map<Long, List<Long>> BY_HAND = new ConcurrentHashMap<>();

    private OffroadMiningVisuals() {
    }

    public static void accept(CombatWalkerMiningPayload payload) {
        long hand = payload.handPos().asLong();
        List<Long> next = payload.wheelPlots().stream().map(BlockPos::asLong).toList();
        List<Long> old = BY_HAND.put(hand, next);
        if (old != null) {
            for (Long wheel : old) {
                if (!next.contains(wheel)) {
                    WHEELS.remove(wheel);
                }
            }
        }
        if (payload.rpm() <= 0.05F) {
            for (Long wheel : next) {
                WHEELS.remove(wheel);
            }
            return;
        }
        for (Long wheel : next) {
            Spin previous = WHEELS.get(wheel);
            float prev = previous == null ? payload.angle() : previous.angle();
            WHEELS.put(wheel, new Spin(prev, payload.angle()));
        }
    }

    public static boolean isSpinning(BlockPos pos) {
        return pos != null && WHEELS.containsKey(pos.asLong());
    }

    /**
     * @return interpolated wheel angle in degrees, or NaN when this position is
     *         not a powered cutter wheel (leave Offroad's own rendering alone)
     */
    public static float angleDegrees(BlockPos pos, float partialTicks) {
        Spin spin = pos == null ? null : WHEELS.get(pos.asLong());
        if (spin == null) {
            return Float.NaN;
        }
        float delta = (spin.angle() - spin.previousAngle()) % 360.0F;
        if (delta < -180.0F) {
            delta += 360.0F;
        } else if (delta > 180.0F) {
            delta -= 360.0F;
        }
        return spin.previousAngle() + delta * partialTicks;
    }

    public static void clearAll() {
        WHEELS.clear();
        BY_HAND.clear();
    }
}
