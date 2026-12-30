package com.combatwalkers.firecontrol.ballistics;

import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Pure discrete integration of CBC's linear-drag cannon projectile motion.
 *
 * <p>CBC 5.11.7 computes per tick {@code force = -normalize(v) * dragForce +
 * (0, gravity, 0)}. For a non-quadratic projectile {@code dragForce =
 * dragPerTick * |v|}, so the force simplifies to {@code -v * dragPerTick -
 * (0, gravity, 0)} with gravity positive downward. Its entity tick uses the
 * midpoint position update:</p>
 *
 * <pre>
 *   force = -v * dragPerTick + (0, -gravity, 0)
 *   nextPosition = position + v + force * 0.5
 *   nextVelocity = v + force
 * </pre>
 *
 * <p>Each returned segment is one such discrete step between consecutive
 * projectile positions. This class is side-effect free and contains no
 * world queries; callers clip the segments against their own structure.</p>
 */
public final class BallisticPath {
    public record Segment(Vec3 from, Vec3 to) {
        public Segment {
            Objects.requireNonNull(from, "from");
            Objects.requireNonNull(to, "to");
        }
    }

    private BallisticPath() {
    }

    /**
     * Integrates {@code ticks} CBC-style projectile steps.
     *
     * @param start           projectile position at the beginning of the first tick
     * @param initialVelocity velocity in blocks/tick before the first force application
     * @param gravity         positive downward acceleration in blocks/tick squared
     * @param dragPerTick     linear velocity fraction lost per tick, in [0, 1)
     * @param ticks           number of steps to integrate
     */
    public static List<Segment> simulate(Vec3 start, Vec3 initialVelocity, double gravity,
                                         double dragPerTick, int ticks) {
        Objects.requireNonNull(start, "start");
        Objects.requireNonNull(initialVelocity, "initialVelocity");
        if (!finite(start) || !finite(initialVelocity)) {
            throw new IllegalArgumentException("projectile state must be finite");
        }
        if (!Double.isFinite(gravity) || gravity < 0.0D) {
            throw new IllegalArgumentException("gravity must be finite and non-negative");
        }
        if (!Double.isFinite(dragPerTick) || dragPerTick < 0.0D || dragPerTick >= 1.0D) {
            throw new IllegalArgumentException("dragPerTick must be in [0, 1)");
        }
        if (ticks < 0) {
            throw new IllegalArgumentException("ticks must not be negative");
        }
        List<Segment> path = new ArrayList<>(ticks);
        Vec3 position = start;
        Vec3 velocity = initialVelocity;
        for (int tick = 0; tick < ticks; tick++) {
            Vec3 force = velocity.scale(-dragPerTick).add(0.0D, -gravity, 0.0D);
            Vec3 next = position.add(velocity).add(force.scale(0.5D));
            path.add(new Segment(position, next));
            position = next;
            velocity = velocity.add(force);
        }
        return List.copyOf(path);
    }

    private static boolean finite(Vec3 value) {
        return Double.isFinite(value.x) && Double.isFinite(value.y) && Double.isFinite(value.z);
    }
}
