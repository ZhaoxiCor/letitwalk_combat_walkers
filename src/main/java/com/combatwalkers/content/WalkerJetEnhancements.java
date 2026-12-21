package com.combatwalkers.content;

import dev.letitwalk.WalkersConfig;
import dev.letitwalk.content.JetMountBlockEntity;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import dev.letitwalk.walker.LegRuntime;
import dev.letitwalk.walker.WalkerFlight;
import dev.letitwalk.walker.WalkerFuel;
import dev.ryanhcode.sable.api.block.BlockEntitySubLevelActor;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;

/**
 * Enhances the stock let_it_walk gait/flight when at least half of the walking
 * legs have jet feet:
 *
 * <ul>
 *   <li>Gallop becomes a low-altitude flight around 1 block above the ground,
 *       using the same preconditions as the stock flight toggle and keeping the
 *       stock 1.7x gallop speed.</li>
 *   <li>A successful walking dash briefly lifts the walker off the ground with
 *       its leg jets and lands it again when the dash ends.</li>
 *   <li>JetMount blocks with JET attachments are pulsed during gallop flight and
 *       normal flight. Their bonus is the actual thrust component along the
 *       desired travel direction, so engines aimed forward or obliquely add a
 *       partial bonus while backwards/perpendicular engines add none.</li>
 * </ul>
 */
public final class WalkerJetEnhancements {
    public static final double LOW_FLIGHT_HOVER = 1.0D;
    /**
     * WalkerBrain's commandVel already contains the stock 1.7x gallop factor,
     * so a 1.0 command multiplier keeps the original 1.7x gallop speed.
     */
    public static final double GALLOP_FLIGHT_SPEED_MULTIPLIER = 1.0D;
    public static final double DASH_LIFT_SPEED_MULTIPLIER = 1.0D;

    private static final double FLIGHT_TICK_BASE_MULTIPLIER = 2.5D;
    private static final int RAMP_TICKS = 4;
    private static final int ENGINE_SCAN_INTERVAL = 20;
    private static final int ENGINE_PULSE_INTERVAL = 5;
    private static final long ENGINE_PULSE_DURATION = 7L;
    private static final double ENGINE_FUEL_PER_TICK = 0.08D;
    private static final double ENGINE_BONUS_PER_COMPONENT = 0.10D;
    private static final double ENGINE_BONUS_MAX = 0.60D;
    private static final double ENGINE_MIN_COMPONENT = 0.05D;

    private static final int MODE_NONE = 0;
    private static final int MODE_GALLOP = 1;
    private static final int MODE_DASH_LIFT = 2;

    private static final Map<WalkerCoreBlockEntity, State> STATES = new WeakHashMap<>();

    private WalkerJetEnhancements() {
    }

    private record EngineRef(JetMountBlockEntity mount, SubLevel body) {
    }

    private static final class State {
        private boolean active;
        private int mode = MODE_NONE;
        private int activeTicks;
        private long nextEngineScan;
        private long nextEnginePulse;
        private List<EngineRef> engines = List.of();
    }

    /**
     * Called once per WalkerBrain.plan tick after input/dash handling and before
     * the stock flight/walking branch is selected.
     */
    public static void updatePrePlan(WalkerCoreBlockEntity be) {
        if (be.getLevel() == null || be.parked || be.legs.isEmpty()) {
            deactivate(be);
            return;
        }
        List<LegRuntime> walking = be.walking();
        if (walking.isEmpty()) {
            deactivate(be);
            return;
        }

        int keys = be.isPowered() ? be.input : be.input & -256;
        int drive = be.jumpCharging ? keys & -144 : keys;
        boolean gallop = (drive & 128) != 0 && (drive & 3) != 0;
        boolean canStartFlight = !be.flying
                && be.isPowered()
                && !be.parked
                && be.upright()
                && WalkersConfig.jetFlight()
                && WalkerFlight.canFly(walking)
                && !WalkerFlight.flooded(be, walking)
                && WalkerFuel.hasLava(be);

        int mode = MODE_NONE;
        if (canStartFlight && gallop) {
            mode = MODE_GALLOP;
        } else if (canStartFlight && be.dashCarry > 0) {
            mode = MODE_DASH_LIFT;
        }

        if (mode == MODE_NONE) {
            deactivate(be);
            return;
        }

        State state = STATES.get(be);
        if (state == null) {
            state = new State();
            STATES.put(be, state);
        }
        if (!state.active) {
            activate(be, walking);
            state.active = true;
            state.activeTicks = 0;
            state.nextEngineScan = 0L;
            state.nextEnginePulse = 0L;
        }
        state.mode = mode;
        state.activeTicks++;
    }

    private static void activate(WalkerCoreBlockEntity be, List<LegRuntime> walking) {
        for (LegRuntime leg : walking) {
            leg.state = LegRuntime.State.STANCE;
            leg.grounded = false;
            leg.takeoff = null;
            leg.flightSway = Vec3.ZERO;
            leg.flightFoot = null;
        }
        be.jetJump = false;
        be.jetsStopping = false;
        be.jetPower = 0.0D;
        be.airTicks = 0;
        WalkerFlight.light(be, true);
    }

    private static void deactivate(WalkerCoreBlockEntity be) {
        State state = STATES.get(be);
        if (state == null || !state.active) {
            return;
        }
        state.active = false;
        state.mode = MODE_NONE;
        state.activeTicks = 0;
        if (!be.flying) {
            WalkerFlight.stop(be, be.walking());
            be.airTicks = 0;
        }
    }

    public static boolean isActive(WalkerCoreBlockEntity be) {
        State state = STATES.get(be);
        return state != null && state.active;
    }

    /**
     * Used by the physics/plan flight checks: a low-altitude jet gallop or dash
     * lift behaves like flight for friction, gravity and height control.
     */
    public static boolean isFlying(WalkerCoreBlockEntity be) {
        return be.flying || isActive(be);
    }

    /**
     * Replaces hoverHeight only in WalkerFlight.tick's height target calculation.
     */
    public static double hoverHeight(WalkerCoreBlockEntity be, double original) {
        return isActive(be) ? LOW_FLIGHT_HOVER : original;
    }

    /**
     * Keeps the stock flight tick responsive while in low-altitude modes.
     */
    public static void beforeFlightTick(WalkerCoreBlockEntity be) {
        State state = STATES.get(be);
        if (state == null || !state.active) {
            return;
        }
        double ramp = Math.min(1.0D, (double) state.activeTicks / (double) RAMP_TICKS);
        if (be.jetPower < ramp) {
            be.jetPower = ramp;
        }
    }

    /**
     * Called at the end of WalkerFlight.tick to apply our speed profile and
     * JetMount engine assistance.
     */
    public static void afterFlightTick(WalkerCoreBlockEntity be, ServerSubLevel sub, List<LegRuntime> legs, long time) {
        State state = STATES.get(be);
        if (state != null && state.active) {
            if (be.parked || !be.upright() || be.jetPower <= 0.0D || WalkerFlight.flooded(be, legs)) {
                return;
            }
            double multiplier;
            if (state.mode == MODE_GALLOP) {
                double bonus = applyEngineAssist(be, sub, time);
                multiplier = GALLOP_FLIGHT_SPEED_MULTIPLIER * (1.0D + bonus);
            } else {
                multiplier = DASH_LIFT_SPEED_MULTIPLIER;
            }
            double scale = multiplier / FLIGHT_TICK_BASE_MULTIPLIER;
            be.targetVelocity.x *= scale;
            be.targetVelocity.z *= scale;
            return;
        }

        if (be.flying && !be.jetsStopping && !be.parked && be.isPowered() && be.jetPower > 0.0D) {
            double bonus = applyEngineAssist(be, sub, time);
            if (bonus > 0.0D) {
                be.targetVelocity.x *= 1.0D + bonus;
                be.targetVelocity.z *= 1.0D + bonus;
            }
        }
    }

    private static double applyEngineAssist(WalkerCoreBlockEntity be, ServerSubLevel sub, long time) {
        if (!(be.getLevel() instanceof ServerLevel level) || sub == null) {
            return 0.0D;
        }
        Vec3 desired = new Vec3(be.targetVelocity.x, 0.0D, be.targetVelocity.z);
        if (desired.lengthSqr() < 1.0E-6D) {
            return 0.0D;
        }
        Vec3 direction = desired.normalize();

        State state = STATES.get(be);
        if (state == null) {
            state = new State();
            STATES.put(be, state);
        }
        List<EngineRef> engines = engines(state, be, sub, level, time);
        if (engines.isEmpty()) {
            return 0.0D;
        }

        double componentSum = 0.0D;
        int contributors = 0;
        for (EngineRef ref : engines) {
            if (!isUsable(ref, level) || !ref.mount().hasEngine()) {
                continue;
            }
            double component = thrustComponent(ref, direction);
            if (component > ENGINE_MIN_COMPONENT) {
                componentSum += component;
                contributors++;
            }
        }
        if (contributors == 0) {
            return 0.0D;
        }
        if (!WalkerFuel.burn(be, contributors * ENGINE_FUEL_PER_TICK)) {
            return 0.0D;
        }
        if (time >= state.nextEnginePulse) {
            state.nextEnginePulse = time + ENGINE_PULSE_INTERVAL;
            long until = time + ENGINE_PULSE_DURATION;
            for (EngineRef ref : engines) {
                if (!isUsable(ref, level) || !ref.mount().hasEngine()) {
                    continue;
                }
                if (thrustComponent(ref, direction) > ENGINE_MIN_COMPONENT) {
                    ref.mount().fire(until);
                }
            }
        }
        return Math.min(ENGINE_BONUS_MAX, componentSum * ENGINE_BONUS_PER_COMPONENT);
    }

    private static double thrustComponent(EngineRef ref, Vec3 direction) {
        Vec3 axis = ref.body().logicalPose().transformNormal(ref.mount().nozzleAxis());
        // WalkerDash pushes opposite the exhaust nozzle axis.
        return -(axis.x * direction.x + axis.z * direction.z);
    }

    private static boolean isUsable(EngineRef ref, ServerLevel level) {
        JetMountBlockEntity mount = ref.mount();
        SubLevel body = ref.body();
        return mount != null && !mount.isRemoved() && mount.getLevel() == level
                && body != null && !body.isRemoved() && body.getLevel() == level;
    }

    private static List<EngineRef> engines(State state, WalkerCoreBlockEntity be,
                                           ServerSubLevel sub, ServerLevel level, long time) {
        boolean stale = time >= state.nextEngineScan;
        if (!stale) {
            for (EngineRef ref : state.engines) {
                if (ref == null || ref.mount().isRemoved() || ref.body().isRemoved()
                        || ref.mount().getLevel() != level || ref.body().getLevel() != level) {
                    stale = true;
                    break;
                }
            }
        }
        if (stale) {
            state.engines = collectEngines(be, sub, level);
            state.nextEngineScan = time + ENGINE_SCAN_INTERVAL;
        }
        return state.engines;
    }

    /**
     * Reads the Sable plot actor registry instead of walking the sub-level
     * bounding box. JetMountBlockEntity is registered as a BlockEntitySubLevelActor
     * by our mixin, so all onboard mount boards are listed natively.
     */
    private static List<EngineRef> collectEngines(WalkerCoreBlockEntity be, ServerSubLevel sub, ServerLevel level) {
        List<EngineRef> out = new ArrayList<>();
        SubLevelContainer container = SubLevelContainer.getContainer(level);
        Set<UUID> seenBodies = new HashSet<>();
        if (sub != null) {
            if (sub.getUniqueId() != null) {
                seenBodies.add(sub.getUniqueId());
            }
            addBodyActors(sub, out);
        }
        if (container != null) {
            for (LegRuntime leg : be.legs) {
                for (UUID id : leg.built.bodies()) {
                    if (!seenBodies.add(id)) {
                        continue;
                    }
                    SubLevel body = container.getSubLevel(id);
                    if (body != null) {
                        addBodyActors(body, out);
                    }
                }
            }
        }
        return out;
    }

    private static void addBodyActors(SubLevel body, List<EngineRef> out) {
        if (body == null || body.isRemoved()) {
            return;
        }
        for (BlockEntitySubLevelActor actor : body.getPlot().getBlockEntityActors()) {
            if (actor instanceof JetMountBlockEntity mount && !mount.isRemoved()) {
                boolean exists = false;
                for (EngineRef ref : out) {
                    if (ref.mount() == mount) {
                        exists = true;
                        break;
                    }
                }
                if (!exists) {
                    out.add(new EngineRef(mount, body));
                }
            }
        }
    }
}
