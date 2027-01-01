package com.combatwalkers.content;

import dev.letitwalk.WalkersConfig;
import dev.letitwalk.content.JetMountBlockEntity;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import dev.letitwalk.walker.LegRuntime;
import dev.letitwalk.walker.WalkerBrain;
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
 *   <li>A successful walking dash lifts the walker off the ground with its leg
 *       jets, hovers higher/longer for a longer low-altitude dash glide, and
 *       lands again when the extended dash gesture ends. Direction keys held at
 *       dash release choose the horizontal dash direction in walking, low-altitude
 *       and jet flight states (A+S = left-rear).</li>
 *   <li>With the Jet Assist Boost toggle enabled, JetMount JET attachments add
 *       up to 5% speed each (max 25%) according to their thrust component along
 *       the desired travel direction.</li>
 *   <li>With the Jet Assist Steering toggle enabled, while flying and turning
 *       the two diagonal engines (left-rear + right-front on a left turn,
 *       mirrored on a right turn) are shut off and the remaining jets provide a
 *       turn-agility bonus.</li>
 * </ul>
 */
public final class WalkerJetEnhancements {
    /** Maximum jet-foot flight hoverHeight. */
    public static final double MAX_FLIGHT_HOVER = 128.0D;
    /** Ground probe distance while flying, enough to see the ground at max hover height. */
    public static final double FLIGHT_GROUND_PROBE = 192.0D;
    /** Flight hoverHeight change per tick at gear 1 (index 0). */
    public static final double MIN_FLIGHT_HOVER_STEP = 0.05D;
    /** Additional flight hoverHeight change per tick for each gear above 1. */
    public static final double FLIGHT_HOVER_STEP_PER_GEAR = 0.05D;
    /** Flight hoverHeight change per tick at gear 5 (index 4). */
    public static final double MAX_FLIGHT_HOVER_STEP = 0.25D;
    public static final double LOW_FLIGHT_HOVER = 1.0D;
    /**
     * Dash lift is a little higher than gallop low-flight so extended dash hover
     * keeps the feet clearly off the ground and gives more airtime.
     */
    public static final double DASH_LIFT_HOVER = 2.0D;
    /**
     * Stock WalkerDash keeps dashCarry at 14 ticks. Extending it for jet-foot
     * walkers keeps the low-altitude dash glide alive longer (and therefore
     * covers more distance) before landing.
     */
    public static final int DASH_LIFT_CARRY_TICKS = 24;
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
    private static final double ENGINE_BONUS_PER_COMPONENT = 0.05D;
    private static final double ENGINE_BONUS_MAX = 0.25D;
    private static final double ENGINE_MIN_COMPONENT = 0.05D;
    private static final double TURN_ASSIST_BOOST = 0.30D;
    private static final double TURN_ASSIST_MIN_YAW_RATE = 0.04D;
    private static final double QUADRANT_EPSILON = 0.05D;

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
        private long lastDashReadyAt;
        private long nextEngineScan;
        private long nextEnginePulse;
        private List<EngineRef> engines = List.of();
    }

    /**
     * Called once per WalkerBrain.plan tick after input/dash handling and before
     * the stock flight/walking branch is selected.
     */
    public static void updatePrePlan(WalkerCoreBlockEntity be, ServerSubLevel sub) {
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
        boolean hasJetFlight = WalkerFlight.canFly(walking);
        boolean canStartFlight = !be.flying
                && be.isPowered()
                && !be.parked
                && be.upright()
                && WalkersConfig.jetFlight()
                && hasJetFlight
                && !WalkerFlight.flooded(be, walking)
                && WalkerFuel.hasLava(be);

        State state = STATES.get(be);
        if (hasJetFlight && be.dashCarry > 0) {
            if (state == null) {
                state = new State();
                STATES.put(be, state);
            }
            if (state.lastDashReadyAt != be.dashReadyAt) {
                state.lastDashReadyAt = be.dashReadyAt;
                // Direction keys choose the dash direction in every state, including
                // jet flight and other airborne/low-altitude states; stock nozzle
                // direction remains the fallback when no direction key is held.
                applyDirectionalDash(be, sub, walking);
                if (!be.flying) {
                    // Keep the low-altitude dash lift active longer for a longer glide.
                    be.dashCarry = Math.max(be.dashCarry, DASH_LIFT_CARRY_TICKS);
                }
            }
        }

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

    /**
     * Chooses the dash impulse horizontal direction from the movement keys held
     * when the dash key is released. With no direction keys held, stock dash
     * direction is kept.
     */
    private static void applyDirectionalDash(WalkerCoreBlockEntity be, ServerSubLevel sub,
                                             List<LegRuntime> walking) {
        if (be.dashVelocity == null || !WalkerFlight.canFly(walking) || sub == null) {
            return;
        }
        int input = be.input;
        int forwardInput = ((input & 1) != 0 ? 1 : 0) - ((input & 2) != 0 ? 1 : 0);
        int sideInput = ((input & 8) != 0 ? 1 : 0) - ((input & 4) != 0 ? 1 : 0);
        if (forwardInput == 0 && sideInput == 0) {
            return;
        }
        Vec3 fwd = sub.logicalPose().transformNormal(Vec3.atLowerCornerOf(be.facing().getNormal()));
        fwd = new Vec3(fwd.x, 0.0D, fwd.z);
        if (fwd.lengthSqr() < 1.0E-6D) {
            return;
        }
        fwd = fwd.normalize();
        Vec3 right = new Vec3(-fwd.z, 0.0D, fwd.x);
        Vec3 direction = fwd.scale(forwardInput).add(right.scale(sideInput));
        if (direction.lengthSqr() < 1.0E-6D) {
            return;
        }
        direction = direction.normalize();
        double horizontal = Math.hypot(be.dashVelocity.x, be.dashVelocity.z);
        if (horizontal < 1.0E-3D) {
            horizontal = be.dashVelocity.length();
        }
        if (horizontal < 1.0E-3D) {
            return;
        }
        be.dashVelocity.x = direction.x * horizontal;
        be.dashVelocity.z = direction.z * horizontal;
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
     * Flight altitude adjustment per tick scales by gear: gear 1 = 0.05,
     * gear 2 = 0.10, gear 3 = 0.15, gear 4 = 0.20, gear 5 = 0.25 blocks/tick.
     */
    public static double flightHoverStep(int gear) {
        int last = Math.max(0, WalkerBrain.GEAR_SPEED.length - 1);
        int index = Math.max(0, Math.min(last, gear));
        return Math.min(MAX_FLIGHT_HOVER_STEP,
                MIN_FLIGHT_HOVER_STEP + FLIGHT_HOVER_STEP_PER_GEAR * index);
    }

    /**
     * Replaces hoverHeight only in WalkerFlight.tick's height target calculation.
     */
    public static double hoverHeight(WalkerCoreBlockEntity be, double original) {
        State state = STATES.get(be);
        if (state == null || !state.active) {
            return original;
        }
        return state.mode == MODE_DASH_LIFT ? DASH_LIFT_HOVER : LOW_FLIGHT_HOVER;
    }

    /**
     * Keeps the stock flight tick responsive while in low-altitude modes and
     * applies Space/Alt altitude input in normal jet-foot flight without
     * touching the walking heightOffset.
     */
    public static void beforeFlightTick(WalkerCoreBlockEntity be) {
        if (be.flying && be.getLevel() != null && be.isPowered() && !be.parked) {
            int input = be.input;
            boolean up = (input & FlightControlFlags.JUMP) != 0
                    && (input & FlightControlFlags.SUSPENSION_UP) == 0;
            boolean down = (input & FlightControlFlags.DESCEND) != 0
                    && (input & FlightControlFlags.SUSPENSION_DOWN) == 0;
            double step = flightHoverStep(be.gear);
            if (up) {
                be.hoverHeight = Math.min(MAX_FLIGHT_HOVER, be.hoverHeight + step);
            }
            if (down) {
                be.hoverHeight = Math.max(WalkerFlight.MIN_HOVER, be.hoverHeight - step);
            }
        }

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
            double bonus = 0.0D;
            if (state.mode == MODE_GALLOP) {
                bonus = processEngineAssist(be, sub, time);
            }
            double multiplier = state.mode == MODE_GALLOP
                    ? GALLOP_FLIGHT_SPEED_MULTIPLIER * (1.0D + bonus)
                    : DASH_LIFT_SPEED_MULTIPLIER;
            double scale = multiplier / FLIGHT_TICK_BASE_MULTIPLIER;
            be.targetVelocity.x *= scale;
            be.targetVelocity.z *= scale;
            return;
        }

        if (be.flying && !be.jetsStopping && !be.parked && be.isPowered() && be.jetPower > 0.0D) {
            double bonus = processEngineAssist(be, sub, time);
            if (bonus > 0.0D) {
                be.targetVelocity.x *= 1.0D + bonus;
                be.targetVelocity.z *= 1.0D + bonus;
            }
        }
    }

    /**
     * Handles both toggles: speed/boost assistance and turn-assist engine
     * selection. Returns the speed bonus multiplier component (0..0.25).
     */
    private static double processEngineAssist(WalkerCoreBlockEntity be, ServerSubLevel sub, long time) {
        // A jump can cross the thermal limit during planning, after the input snapshot.
        CombatWalkerState combat = be instanceof CombatWalkerAccess access ? access.getCombatWalkerState() : null;
        if (combat != null && combat.isOverheated()) {
            return 0.0D;
        }
        boolean boostEnabled = (be.input & JetAssistFlags.BOOST) != 0;
        boolean steerEnabled = (be.input & JetAssistFlags.STEER) != 0;
        int turnDir = 0;
        if (steerEnabled && Math.abs(be.yawRate) >= TURN_ASSIST_MIN_YAW_RATE) {
            turnDir = be.yawRate > 0.0D ? 1 : -1; // positive yawRate = left in WalkerBrain input terms
        }
        if (!boostEnabled && turnDir == 0) {
            return 0.0D;
        }
        if (!(be.getLevel() instanceof ServerLevel level) || sub == null) {
            return 0.0D;
        }

        State state = STATES.get(be);
        if (state == null) {
            state = new State();
            STATES.put(be, state);
        }
        List<EngineRef> engines = engines(state, be, sub, level, time);
        if (engines.isEmpty()) {
            return 0.0D;
        }

        Vec3 fwd = sub.logicalPose().transformNormal(Vec3.atLowerCornerOf(be.facing().getNormal()));
        fwd = new Vec3(fwd.x, 0.0D, fwd.z);
        fwd = fwd.lengthSqr() < 1.0E-6D ? new Vec3(0.0D, 0.0D, 1.0D) : fwd.normalize();
        Vec3 right = new Vec3(-fwd.z, 0.0D, fwd.x);
        Vec3 desired = new Vec3(be.targetVelocity.x, 0.0D, be.targetVelocity.z);
        Vec3 direction = desired.lengthSqr() < 1.0E-6D ? fwd : desired.normalize();
        Vec3 coreWorld = sub.logicalPose().transformPosition(Vec3.atCenterOf(be.getBlockPos()));

        double componentSum = 0.0D;
        int useCount = 0;
        for (EngineRef ref : engines) {
            if (!isUsable(ref, level) || !ref.mount().hasEngine()) {
                continue;
            }
            if (disabledForTurn(ref, turnDir, coreWorld, fwd, right)) {
                if (ref.mount().firing()) {
                    ref.mount().fire(time);
                }
                continue;
            }
            double component = thrustComponent(ref, direction);
            if (boostEnabled && component > ENGINE_MIN_COMPONENT) {
                componentSum += component;
            }
            if ((boostEnabled && component > ENGINE_MIN_COMPONENT) || turnDir != 0) {
                useCount++;
            }
        }
        if (useCount == 0) {
            return 0.0D;
        }
        if (!WalkerFuel.burn(be, useCount * ENGINE_FUEL_PER_TICK)) {
            return 0.0D;
        }

        if (time >= state.nextEnginePulse) {
            state.nextEnginePulse = time + ENGINE_PULSE_INTERVAL;
            long until = time + ENGINE_PULSE_DURATION;
            for (EngineRef ref : engines) {
                if (!isUsable(ref, level) || !ref.mount().hasEngine()) {
                    continue;
                }
                if (disabledForTurn(ref, turnDir, coreWorld, fwd, right)) {
                    continue;
                }
                double component = thrustComponent(ref, direction);
                if ((boostEnabled && component > ENGINE_MIN_COMPONENT) || turnDir != 0) {
                    ref.mount().fire(until);
                }
            }
        }

        if (turnDir != 0) {
            double extraYaw = be.yawRate * TURN_ASSIST_BOOST;
            be.yawRate += extraYaw;
            be.desiredYaw += extraYaw * 0.05D;
        }
        return boostEnabled ? Math.min(ENGINE_BONUS_MAX, componentSum * ENGINE_BONUS_PER_COMPONENT) : 0.0D;
    }

    private static boolean disabledForTurn(EngineRef ref, int turnDir, Vec3 coreWorld, Vec3 fwd, Vec3 right) {
        if (turnDir == 0) {
            return false;
        }
        Vec3 pos = ref.body().logicalPose().transformPosition(ref.mount().nozzlePlot());
        double dx = pos.x - coreWorld.x;
        double dz = pos.z - coreWorld.z;
        double longitudinal = dx * fwd.x + dz * fwd.z;
        double lateral = dx * right.x + dz * right.z;
        boolean left = lateral < -QUADRANT_EPSILON;
        boolean rightSide = lateral > QUADRANT_EPSILON;
        boolean front = longitudinal > QUADRANT_EPSILON;
        boolean back = longitudinal < -QUADRANT_EPSILON;
        if (turnDir > 0) {
            // Left turn: shut off left-rear and right-front engines.
            return (left && back) || (rightSide && front);
        }
        // Right turn: shut off right-rear and left-front engines.
        return (rightSide && back) || (left && front);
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
