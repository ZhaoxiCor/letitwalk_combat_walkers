package com.combatwalkers.content;

import dev.letitwalk.WalkersConfig;
import dev.letitwalk.content.JetMountBlockEntity;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import dev.letitwalk.walker.LegRuntime;
import dev.letitwalk.walker.WalkerDash;
import dev.letitwalk.walker.WalkerFlight;
import dev.letitwalk.walker.WalkerFuel;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Enhances the stock let_it_walk gait/flight when at least half of the walking
 * legs have jet feet:
 *
 * <ul>
 *   <li>Gallop becomes a low-altitude high-speed flight around 1 block above
 *       the ground instead of the boosted ground gait.</li>
 *   <li>A successful walking dash briefly lifts the walker off the ground with
 *       its leg jets and lands it again when the dash ends.</li>
 *   <li>JET attachments on JetMount blocks are pulsed during gallop flight and
 *       normal flight, adding extra speed when they are fueled.</li>
 * </ul>
 */
public final class WalkerJetEnhancements {
    public static final double LOW_FLIGHT_HOVER = 1.0D;
    public static final double GALLOP_FLIGHT_SPEED_MULTIPLIER = 2.0D;
    public static final double DASH_LIFT_SPEED_MULTIPLIER = 1.0D;

    private static final double FLIGHT_TICK_BASE_MULTIPLIER = 2.5D;
    private static final int RAMP_TICKS = 4;
    private static final int ENGINE_SCAN_INTERVAL = 20;
    private static final int ENGINE_PULSE_INTERVAL = 5;
    private static final long ENGINE_PULSE_DURATION = 7L;
    private static final double ENGINE_FUEL_PER_TICK = 0.08D;
    private static final double ENGINE_SPEED_BONUS_PER_ENGINE = 0.12D;
    private static final double ENGINE_SPEED_BONUS_MAX = 0.36D;

    private static final int MODE_NONE = 0;
    private static final int MODE_GALLOP = 1;
    private static final int MODE_DASH_LIFT = 2;

    private static final Map<WalkerCoreBlockEntity, State> STATES = new WeakHashMap<>();

    private WalkerJetEnhancements() {
    }

    private static final class State {
        private boolean active;
        private int mode = MODE_NONE;
        private int activeTicks;
        private long nextEngineScan;
        private long nextEnginePulse;
        private List<JetMountBlockEntity> engines = List.of();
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

        State state = STATES.get(be);
        boolean maintaining = state != null && state.active;

        int keys = be.isPowered() ? be.input : be.input & -256;
        int drive = be.jumpCharging ? keys & -144 : keys;
        boolean gallop = (drive & 128) != 0 && (drive & 3) != 0;
        boolean canFly = WalkerFlight.canFly(walking);
        boolean flooded = canFly && WalkerFlight.flooded(be, walking);
        boolean fuel = canFly && WalkerFuel.hasLava(be);
        int halfLegs = Math.max(1, walking.size() / 2);
        boolean footed = be.airTicks == 0 && be.jumpVelocity == 0.0D && be.stanceCount >= halfLegs;
        boolean canUseJets = !be.flying && !be.parked && be.upright() && canFly
                && WalkersConfig.jetFlight() && !flooded && fuel;
        boolean ready = maintaining || footed;

        int mode = MODE_NONE;
        if (canUseJets && ready && gallop && be.isPowered()) {
            mode = MODE_GALLOP;
        } else if (canUseJets && ready && be.dashCarry > 0 && be.isPowered()) {
            mode = MODE_DASH_LIFT;
        }

        if (mode == MODE_NONE) {
            deactivate(be);
            return;
        }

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
        State state = STATES.get(be);
        if (state == null) {
            state = new State();
            STATES.put(be, state);
        }
        List<JetMountBlockEntity> engines = engines(state, be, sub, level, time);
        if (engines.isEmpty()) {
            return 0.0D;
        }
        if (!WalkerFuel.burn(be, engines.size() * ENGINE_FUEL_PER_TICK)) {
            return 0.0D;
        }
        if (time >= state.nextEnginePulse) {
            state.nextEnginePulse = time + ENGINE_PULSE_INTERVAL;
            long until = time + ENGINE_PULSE_DURATION;
            for (JetMountBlockEntity mount : engines) {
                if (!mount.isRemoved() && mount.hasEngine()) {
                    mount.fire(until);
                }
            }
        }
        return Math.min(ENGINE_SPEED_BONUS_MAX, engines.size() * ENGINE_SPEED_BONUS_PER_ENGINE);
    }

    private static List<JetMountBlockEntity> engines(State state, WalkerCoreBlockEntity be,
                                                     ServerSubLevel sub, ServerLevel level, long time) {
        boolean stale = time >= state.nextEngineScan;
        if (!stale) {
            for (JetMountBlockEntity mount : state.engines) {
                if (mount == null || mount.isRemoved() || mount.getLevel() != level || !mount.hasEngine()) {
                    stale = true;
                    break;
                }
            }
        }
        if (stale) {
            List<JetMountBlockEntity> found = new ArrayList<>();
            for (JetMountBlockEntity mount : WalkerDash.engines(be, sub)) {
                if (mount != null && !mount.isRemoved() && mount.hasEngine() && !found.contains(mount)) {
                    found.add(mount);
                }
            }
            state.engines = found;
            state.nextEngineScan = time + ENGINE_SCAN_INTERVAL;
        }
        return state.engines;
    }
}
