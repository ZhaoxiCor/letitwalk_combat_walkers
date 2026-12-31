package com.combatwalkers.armament.compat.createbigcannons;

import com.combatwalkers.armament.contract.BallisticDiagnostic;
import com.combatwalkers.armament.contract.BallisticResolution;
import com.combatwalkers.armament.contract.AimIntent;
import com.combatwalkers.armament.contract.ExecutionReason;
import com.combatwalkers.armament.contract.ExecutionResult;
import com.combatwalkers.armament.contract.FireReason;
import com.combatwalkers.armament.contract.FireReceiptSink;
import com.combatwalkers.armament.contract.LoadRequirement;
import com.combatwalkers.armament.contract.StationDescriptor;
import com.combatwalkers.armament.contract.StationId;
import com.combatwalkers.armament.contract.StationReadout;
import com.combatwalkers.armament.contract.StationTickContext;
import com.combatwalkers.armament.contract.TriggerGroup;
import com.combatwalkers.armament.contract.TriggerIntent;
import com.combatwalkers.armament.contract.WeaponStation;
import com.combatwalkers.autonomy.AutonomousFireControl;
import com.combatwalkers.content.CannonMountInfo;
import com.combatwalkers.content.AimSource;
import com.combatwalkers.content.FireAssignment;
import com.combatwalkers.content.CombatWalkerShotOwnership;
import com.combatwalkers.content.WalkerBodyFilter;
import com.combatwalkers.content.WalkerWeaponState;
import com.combatwalkers.firecontrol.ballistics.BallisticSolver;
import com.combatwalkers.firecontrol.model.AssistTargetKey;
import com.combatwalkers.firecontrol.policy.AutonomousStation;
import com.combatwalkers.firecontrol.policy.EngagementScore;
import com.combatwalkers.firecontrol.track.SharedTrackTable;
import com.combatwalkers.missile.MissileGuidance;
import com.mojang.logging.LogUtils;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import rbasamoyai.createbigcannons.cannon_control.contraption.AbstractMountedCannonContraption;
import rbasamoyai.createbigcannons.cannon_control.contraption.MountedBigCannonContraption;
import rbasamoyai.createbigcannons.cannon_control.contraption.PitchOrientedContraptionEntity;
import rbasamoyai.createbigcannons.cannons.autocannon.material.AutocannonMaterial;
import rbasamoyai.createbigcannons.cannons.autocannon.material.AutocannonMaterialProperties;

import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Walkers-powered exclusive controller for one native CBC cannon mount.
 * Native redstone/player entry points are ignored while takeover is active;
 * ammunition, cadence, failures and recoil remain owned by CBC.
 *
 * <p>The station is driven by its {@link FireAssignment}: the descriptor's
 * trigger group and activation mode come from the assignment (follow-left /
 * follow-right are HOLD on PRIMARY / SECONDARY, autonomous groups are TOGGLE,
 * fire groups are HOLD), never from the classifier's legacy mode field.
 * Fixed mounts skip rotation and alignment and fire along their native axis.
 * On movable mounts assisted autocannons apply first-order lead from
 * their muzzle speed while big cannons aim at the locked point without lead
 * ({@link CbcAimLead}). The aim point stays a logical world coordinate; the
 * mount bridge performs the Sable plot-frame conversion for both aiming and
 * the alignment check.</p>
 */
public final class CbcCannonMountStation implements WeaponStation, AutonomousStation {
    private static final Logger LOGGER = LogUtils.getLogger();
    /** Minimum ticks between warning lines for changed ballistic failure states on one station. */
    static final long BALLISTIC_LOG_INTERVAL_TICKS = 100L;
    public static final ResourceLocation DRIVER_ID = ResourceLocation.fromNamespaceAndPath("letitwalk_combat_walkers",
            "cbc_cannon_mount");
    /** Powered actuator slew limit; intentionally independent of CBC shaft speed. */
    public static final float MAX_YAW_DEGREES_PER_TICK = 4.0F;
    public static final float MAX_PITCH_DEGREES_PER_TICK = 3.0F;
    public static final float FIRE_ALIGNMENT_DEGREES = 2.0F;
    public static final int MAX_AUTOCANNON_POWER = 15;
    /** Base autonomous rate coefficient: 1/4 of the 300 rds/min manual rate (§14.8). */
    public static final double BASE_AUTONOMOUS_FIRE_RATE_FACTOR = 0.25D;
    /** Native rounds per tick at CBC gear 15 (4 tick cooldown = 300 rds/min). */
    public static final double NATIVE_ROUNDS_PER_TICK = 0.25D;
    public static final double AUTONOMOUS_CREDIT_CAP = 1.0D;
    public static final int ALIGNMENT_STABLE_TICKS = 3;
    /** How often the cheap tracking pass refreshes its full ballistic aim point. */
    public static final int TRACKING_SOLUTION_REFRESH_TICKS = 4;
    public static final double MIN_ENGAGEMENT_RANGE = 2.0D;
    /**
     * Hard upper bound for autonomous CBC autocannon acquisition and fire
     * range, measured from the live muzzle reference to the track centre.
     */
    public static final double MAX_AUTONOMOUS_ENGAGEMENT_RANGE = 64.0D;

    /** Translation key prefix of autocannon display names (HUD / proxy localise on the client). */
    public static final String AUTOCANNON_NAME_PREFIX = "hud.letitwalk_combat_walkers.cannon.autocannon.";
    /** Translation key prefix of big cannon display names. */
    public static final String BIG_CANNON_NAME_PREFIX = "hud.letitwalk_combat_walkers.cannon.cannon.";
    /** Suffix used when the material has no bundled translation. */
    public static final String OTHER_MATERIAL_SUFFIX = "other";
    private static final Set<String> KNOWN_AUTOCANNON_MATERIALS = Set.of("cast_iron", "bronze", "steel");
    private static final Set<String> KNOWN_BIG_CANNON_MATERIALS =
            Set.of("log", "wrought_iron", "cast_iron", "bronze", "steel", "nethersteel");

    private final StationId id;
    private final FireAssignment assignment;
    private final AimSource aimSource;
    private final boolean fixedMount;
    private final BlockPos mountPos;
    /**
     * Position of the controlling proxy. Production stations always carry one;
     * {@code null} is the legacy direct-construction harness used by focused
     * tests without a proxy block.
     */
    @Nullable
    private final BlockPos proxyPos;
    private final CbcCannonHeadClassifier.Head head;
    private final StationDescriptor descriptor;
    private final StationReadout readout;
    /** Transient autonomous fire credit in rounds, capped at one; never persisted. */
    private double fireCredit;
    /** Capability snapshot value of the autonomous rate factor (§14.8); base 0.25. */
    private double autonomousFireRateFactor = BASE_AUTONOMOUS_FIRE_RATE_FACTOR;
    @Nullable
    private AssistTargetKey stabilizedTarget;
    private int stableAlignedTicks;
    /** Reused for tracking between firing windows; never trusted at commit. */
    @Nullable
    private BallisticSolver.Solution trackingSolution;
    private long trackingSolutionTick = Long.MIN_VALUE;
    @Nullable
    private AssistTargetKey trackingSolutionTarget;
    /** Latest read-only ballistic explanation; never persisted or used as an authorization. */
    @Nullable
    private BallisticDiagnostic ballisticDiagnostic;
    @Nullable
    private BallisticDiagnostic lastLoggedBallistic;
    private long lastBallisticLogTick = Long.MIN_VALUE;
    /**
     * Finish an initial projectile insertion or reload after a shot. This flag
     * authorizes no firing. Safety and admission still gate every loading step.
     */
    private boolean autoReloadPending;

    /**
     * Canonical constructor. The binding must be legal for the head's family;
     * callers that may hold an illegal saved value resolve it first through
     * {@link CbcCannonMountStationFactory#effectiveAssignment}.
     */
    public CbcCannonMountStation(StationId id, FireAssignment assignment, BlockEntity mount,
                                 CbcCannonHeadClassifier.Head head) {
        this(id, assignment, mount, head, AimSource.FOLLOW_MOUSE);
    }

    /**
     * Canonical constructor for the two-axis configuration (§14.2). Both the
     * trigger binding and the aim source must be legal for the head's family.
     */
    public CbcCannonMountStation(StationId id, FireAssignment assignment, BlockEntity mount,
                                 CbcCannonHeadClassifier.Head head, AimSource aimSource) {
        this(id, assignment, null, mount, head, aimSource);
    }

    /**
     * Production constructor: the station is owned by {@code proxyPos} and may
     * only operate while that proxy still holds the binding to this mount.
     */
    public CbcCannonMountStation(StationId id, FireAssignment assignment, @Nullable BlockPos proxyPos,
                                 BlockEntity mount, CbcCannonHeadClassifier.Head head, AimSource aimSource) {
        this.id = Objects.requireNonNull(id, "id");
        this.assignment = Objects.requireNonNull(assignment, "assignment");
        this.fixedMount = mount instanceof CbcFireControlMount control && control.cbw$isFixed();
        this.aimSource = fixedMount ? AimSource.FOLLOW_MOUSE : Objects.requireNonNull(aimSource, "aimSource");
        this.mountPos = Objects.requireNonNull(mount, "mount").getBlockPos().immutable();
        this.proxyPos = proxyPos == null ? null : proxyPos.immutable();
        this.head = Objects.requireNonNull(head, "head");
        CannonMountInfo.Family family = CbcCannonMountStationFactory.infoFamily(head.family());
        if (!assignment.isAllowedFor(family)) {
            throw new IllegalArgumentException("Fire assignment " + assignment.serializedName()
                    + " is not allowed for cannon family " + family);
        }
        if (!this.aimSource.isAllowedFor(family)) {
            throw new IllegalArgumentException("Aim source " + aimSource.serializedName()
                    + " is not allowed for cannon family " + family);
        }
        this.descriptor = new StationDescriptor(id, DRIVER_ID, assignment.triggerGroup(),
                assignment.activationMode(), true, !fixedMount, this.aimSource);
        this.readout = buildReadout(id, assignment, head);
    }

    /**
     * Legacy constructor kept for source compatibility with older tests and
     * adapters. The binding is derived from the requested trigger group when
     * that group belongs to a binding legal for this cannon family; otherwise
     * the family's first legal binding (follow left) is used. The station's
     * activation mode therefore comes from the resolved {@link FireAssignment}
     * (HOLD or TOGGLE), not from the head's legacy mode.
     */
    public CbcCannonMountStation(StationId id, TriggerGroup triggerGroup, BlockEntity mount,
                                 CbcCannonHeadClassifier.Head head) {
        this(id, legacyAssignment(triggerGroup, Objects.requireNonNull(head, "head").family()), mount, head);
    }

    private static FireAssignment legacyAssignment(TriggerGroup triggerGroup, CbcCannonHeadClassifier.Family family) {
        List<FireAssignment> allowed = FireAssignment.allowedFor(CbcCannonMountStationFactory.infoFamily(family));
        for (FireAssignment candidate : allowed) {
            if (candidate.triggerGroup() == triggerGroup) {
                return candidate;
            }
        }
        return allowed.get(0);
    }

    @Override
    public StationDescriptor descriptor() {
        return descriptor;
    }

    @Nullable
    public BlockPos proxyPos() {
        return proxyPos;
    }

    /** Effective legal binding driving this station. */
    public FireAssignment assignment() {
        return assignment;
    }

    /** Effective legal aim source driving this station. */
    public AimSource aimSource() {
        return aimSource;
    }

    /** Full classified head; part of adapter identity, not just load cost. */
    public CbcCannonHeadClassifier.Head head() {
        return head;
    }

    @Override
    public boolean hasSameAdapterIdentity(WeaponStation other) {
        return other instanceof CbcCannonMountStation candidate
                && descriptor.equals(candidate.descriptor)
                && loadRequirement().equals(candidate.loadRequirement())
                && head.equals(candidate.head)
                && Objects.equals(proxyPos, candidate.proxyPos);
    }

    /** Current autonomous fire-rate coefficient (base 0.25, no boosters this phase). */
    public double autonomousFireRateFactor() {
        return autonomousFireRateFactor;
    }

    /**
     * Autonomous CBC autocannon range: the material projectile envelope capped
     * to {@value #MAX_AUTONOMOUS_ENGAGEMENT_RANGE} blocks. Used both for target
     * feasibility and for the firing range gate so a target can never be
     * acquired outside the range at which the station would actually shoot.
     */
    public static double autonomousEngagementRange(double speed, double projectileLifetime) {
        if (!Double.isFinite(speed) || !Double.isFinite(projectileLifetime)
                || speed <= 0.0D || projectileLifetime <= 0.0D) {
            return 0.0D;
        }
        return Math.min(MAX_AUTONOMOUS_ENGAGEMENT_RANGE, speed * projectileLifetime);
    }

    /** Current transient fire credit in rounds (diagnostics/tests). */
    public double fireCredit() {
        return fireCredit;
    }

    @Override
    @Nullable
    public BallisticDiagnostic ballisticDiagnostic() {
        return ballisticDiagnostic;
    }

    @Override
    public LoadRequirement loadRequirement() {
        return head.load();
    }

    /**
     * Stable display snapshot for the coordinator's armament readout. The
     * client localises {@code nameKey} with {@code nameArgs}:
     * {@code [displayLength]} for known CBC materials, or
     * {@code [displayLength, materialId]} for any other material. Only follow
     * bindings are marked as followers so they appear above the hand HUDs.
     */
    @Override
    public StationReadout readout() {
        return readout;
    }

    private static StationReadout buildReadout(StationId id, FireAssignment assignment,
                                               CbcCannonHeadClassifier.Head head) {
        boolean autocannon = head.family() == CbcCannonHeadClassifier.Family.AUTOCANNON;
        ResourceLocation materialId = head.materialId();
        boolean known = CbcCannonHeadClassifier.CBC_NAMESPACE.equals(materialId.getNamespace())
                && (autocannon ? KNOWN_AUTOCANNON_MATERIALS : KNOWN_BIG_CANNON_MATERIALS).contains(materialId.getPath());
        String nameKey = (autocannon ? AUTOCANNON_NAME_PREFIX : BIG_CANNON_NAME_PREFIX)
                + (known ? materialId.getPath() : OTHER_MATERIAL_SUFFIX);
        String displayLength = Integer.toString(head.displayLength());
        List<String> nameArgs = known
                ? List.of(displayLength)
                : List.of(displayLength, truncateArg(materialId.toString()));
        return new StationReadout(id.value(), nameKey, nameArgs, assignment.triggerGroup(),
                assignment.activationMode(), assignment.isFollow());
    }

    private static String truncateArg(String value) {
        return value.length() <= StationReadout.MAX_NAME_ARG_LENGTH
                ? value : value.substring(0, StationReadout.MAX_NAME_ARG_LENGTH);
    }

    @Nullable
    private CbcFireControlMount liveMount(ServerLevel level) {
        BlockEntity be = level.getBlockEntity(mountPos);
        if (!(be instanceof CbcFireControlMount mount) || be.isRemoved()
                || mount.cbw$isFixed() != fixedMount) {
            return null;
        }
        if (proxyPos != null && (AutonomousFireControl.claims(level, proxyPos) || liveProxy(level) == null)) {
            return null;
        }
        return mount;
    }

    /**
     * The controlling proxy, only while it is still bound to this station's
     * mount and accepting walker control. After an unbind or proxy removal
     * this returns null immediately, so the station can no longer aim, feed
     * or fire and ignores the mount while it parks back to its default pose.
     */
    @Nullable
    private CbcMountProxyBlockEntity liveProxy(ServerLevel level) {
        if (proxyPos == null) {
            return null;
        }
        if (!(level.getBlockEntity(proxyPos) instanceof CbcMountProxyBlockEntity proxy)
                || proxy.isRemoved() || proxy.hasComputerLease() || !proxy.isBoundTo(mountPos) || !proxy.isAcceptingControl()) {
            return null;
        }
        return proxy;
    }

    @Override
    public MissileReadiness missileReadiness(ServerLevel level, WalkerWeaponState state) {
        if (head.family() != CbcCannonHeadClassifier.Family.BIG_CANNON) return MissileReadiness.UNSUPPORTED;
        CbcFireControlMount mount = liveMount(level);
        if (mount == null || !(mount.cbw$liveCannon() instanceof MountedBigCannonContraption big) || big.isDropMortar()) {
            return MissileReadiness.UNSUPPORTED;
        }
        return CbcOrdnanceSupply.missileReadiness(big, state.cannonAmmoFilter(mountPos));
    }

    @Override
    public ExecutionResult tick(StationTickContext context, TriggerIntent trigger) {
        CbcFireControlMount control = liveMount(context.level());
        if (control == null) {
            autoReloadPending = false;
            resetEngagement();
            return ExecutionResult.idle(ExecutionReason.NO_WEAPON);
        }
        boolean changed = false;
        AbstractMountedCannonContraption cannon = control.cbw$liveCannon();
        if (cannon == null) {
            autoReloadPending = false;
            control.cbw$armShellRecovery(null);
            if (control.cbw$isFireControlTakeover()) {
                control.cbw$setFireControlTakeover(false);
                return ExecutionResult.idle(ExecutionReason.NO_WEAPON, true);
            }
            return ExecutionResult.idle(ExecutionReason.NO_WEAPON);
        }
        if (!control.cbw$isFireControlTakeover()) {
            if (proxyPos != null) {
                CbcMountProxyBlockEntity proxy = liveProxy(context.level());
                if (proxy == null || !proxy.acquireLease()) {
                    return ExecutionResult.idle(ExecutionReason.NO_WEAPON);
                }
            } else {
                // Legacy direct harness (no proxy block).
                control.cbw$setFireControlTakeover(true);
            }
            changed = true;
        }
        // Native autocannons require a positive breech firing-rate even though
        // our station, not CBC's redstone/tick path, decides the trigger.
        silenceAutocannon(control, cannon);
        if (head.family() != CbcCannonHeadClassifier.Family.BIG_CANNON) {
            autoReloadPending = false;
        }
        WalkerWeaponState weaponState = context.access().getWeaponState();
        MountedBigCannonContraption bigCannon = cannon instanceof MountedBigCannonContraption big ? big : null;
        boolean reloadServiced = false;
        if (bigCannon != null && autoReloadPending) {
            if (CbcOrdnanceSupply.bigCannonRoundLoaded(bigCannon)) {
                autoReloadPending = false;
            } else if (trigger.authorized() && weaponState != null) {
                // Continue across CBC's breech cooldown, including after a short
                // click. At most one item is delivered per station tick.
                CbcOrdnanceSupply.ensureForShot(context.level(), context.core(), weaponState, mountPos, cannon, head);
                reloadServiced = true;
                if (CbcOrdnanceSupply.bigCannonRoundLoaded(bigCannon)) {
                    autoReloadPending = false;
                }
            }
        }

        if (aimSource.isAutonomous()) {
            return tickAutonomous(context, trigger, control, cannon, changed);
        }

        // Safety first: a locked fire control never aims, feeds or fires.
        if (!trigger.authorized()) {
            control.cbw$armShellRecovery(null);
            return ExecutionResult.idle(ExecutionReason.SAFETY_LOCKED, changed);
        }
        // A fixed barrel fires along CBC's configured axis. Guidance receives its
        // target at launch, independently of whether the mount has an actuator.
        boolean wantsFire = trigger.activeFor(descriptor.activationMode());
        CbcMuzzlePose muzzle = control.cbw$muzzleWorldPose();
        Vec3 target = null;
        if (!fixedMount) {
            AimIntent aim = context.aimIntent();
            target = context.missileTarget() != null && bigCannon != null
                    && CbcOrdnanceSupply.hasGuidedShell(bigCannon)
                    ? context.missileTarget().center() : CbcAimLead.resolve(aim, head);
            if (target == null) {
                control.cbw$armShellRecovery(null);
                return ExecutionResult.idle(ExecutionReason.NO_AIM_TARGET, changed);
            }
            // A follow station may slew only along a trajectory that does not
            // enter its own hull/limbs. Check the requested direction before
            // touching the actuator, and freeze the current pose when blocked
            // so an old actuator target cannot keep sweeping through the body.
            if (muzzle != null && followAimHitsOwnBody(context.level(), context.core(), control, head,
                    muzzle, target)) {
                holdCurrentPose(control);
                control.cbw$armShellRecovery(null);
                return ExecutionResult.blocked(ExecutionReason.OWN_BODY_BLOCKED, changed);
            }
            control.cbw$aimControlledCannon(target, MAX_YAW_DEGREES_PER_TICK, MAX_PITCH_DEGREES_PER_TICK);
            if (wantsFire && control.cbw$controlledAimErrorDegrees(target) > FIRE_ALIGNMENT_DEGREES) {
                control.cbw$armShellRecovery(null);
                return ExecutionResult.blocked(ExecutionReason.NOT_ALIGNED, changed);
            }
        }
        if (wantsFire && muzzle != null && followFireHitsOwnBody(context.level(), context.core(), control, head,
                muzzle, target)) {
            if (!fixedMount) {
                holdCurrentPose(control);
            }
            control.cbw$armShellRecovery(null);
            return ExecutionResult.blocked(ExecutionReason.OWN_BODY_BLOCKED, changed);
        }
        if (!wantsFire) {
            // A pending reload can finish above, but releasing never fires it.
            control.cbw$armShellRecovery(null);
            return autoReloadPending ? ExecutionResult.reloading(changed) : ExecutionResult.active(changed);
        }
        // Ordnance logistics run only after the safety, request and alignment
        // gates. Autocannons top up CBC's native queue from containers adjacent
        // to the walker's current supply proxy; big cannons run at most one
        // transaction (projectile first, then a positive propellant matching
        // its own filter) and are then fired through CBC's own
        // fireShot, whose loading/firing cooldowns gate the next requested tick.
        // The station never stores ammunition itself.
        if (!reloadServiced && weaponState != null
                && (bigCannon == null || !CbcOrdnanceSupply.bigCannonRoundLoaded(bigCannon))) {
            CbcOrdnanceSupply.ensureForShot(context.level(), context.core(), weaponState, mountPos, cannon, head);
        }
        boolean bigRoundLoadedBeforeShot = bigCannon != null && CbcOrdnanceSupply.bigCannonRoundLoaded(bigCannon);
        if (bigCannon != null && !bigRoundLoadedBeforeShot) {
            // CBC fireShot processes even an uncharged projectile as a firing
            // attempt (including squib handling). Wait for the second stage.
            if (CbcOrdnanceSupply.awaitingPropellant(bigCannon)) {
                autoReloadPending = true;
                return ExecutionResult.reloading(changed);
            }
            return ExecutionResult.blocked(ExecutionReason.NO_AMMUNITION, changed);
        }
        CbcDispatch dispatch;
        if (head.family() == CbcCannonHeadClassifier.Family.AUTOCANNON) {
            // onRedstoneUpdate on an autocannon only assigns breech fire rate;
            // our mount mixin blocks external redstone, not this internal call.
            cannon.onRedstoneUpdate(context.level(), control.getContraption(), true, MAX_AUTOCANNON_POWER, control);
            // Shell recovery is armed only around this single station-controlled
            // shot. The finally block always clears it, so released, locked,
            // detached or native firing keeps CBC's unmodified ItemEntity drop.
            dispatch = dispatchAuthorizedShot(control,
                    CbcShellRecovery.sink(context.level(), context.core(), weaponState), context.core().walkerId());
        } else {
            dispatch = MissileGuidance.withTarget(context.missileTarget(), context.core().getBlockPos(),
                    () -> dispatchAuthorizedShot(control, null, context.core().walkerId()));
        }
        reportDispatch(context.receipts(), dispatch);
        if (!dispatch.invoked()) {
            return ExecutionResult.blocked(ExecutionReason.NO_AMMUNITION, changed);
        }
        if (bigRoundLoadedBeforeShot && !CbcOrdnanceSupply.bigCannonRoundLoaded(bigCannon)) {
            // CBC really consumed the loaded propellant. Recover a spent big
            // cartridge immediately and finish the following round
            // automatically on subsequent ticks, even if the trigger is released.
            BlockPos proxyPos = weaponState == null ? null
                    : CbcOrdnanceSupply.supplyProxy(context.level(), context.core(), weaponState);
            CbcOrdnanceSupply.recoverSpentBigCartridge(context.level(), proxyPos, bigCannon, control.getContraption());
            autoReloadPending = true;
        }
        // HOLD requests (follow left/right, fire groups) and latched TOGGLE
        // requests (autonomous groups) both report an active request; CBC's
        // native cadence decides how many shots actually leave the barrel.
        return ExecutionResult.active(changed);
    }

    /**
     * Autonomous engagement branch (§14.3–14.8). Safety off (or admission
     * withdrawn, which clears {@code trigger.authorized()}) parks the barrel at
     * the assembly default pose; trigger inactive holds position and stops
     * accumulating credit; an active station accumulates credit every tick and
     * only requests a CBC shot when every gate passes and a full round of
     * credit is available.
     */
    private ExecutionResult tickAutonomous(StationTickContext context, TriggerIntent trigger,
                                           CbcFireControlMount control,
                                           AbstractMountedCannonContraption cannon, boolean changed) {
        ballisticDiagnostic = null;
        if (!trigger.authorized()) {
            resetEngagement();
            control.cbw$armShellRecovery(null);
            control.cbw$returnToDefaultPose(MAX_YAW_DEGREES_PER_TICK, MAX_PITCH_DEGREES_PER_TICK);
            return ExecutionResult.idle(ExecutionReason.SAFETY_LOCKED, changed);
        }
        if (!trigger.activeFor(descriptor.activationMode())) {
            // Not started: no scan, no supply, no fire, no parking. Freeze the
            // barrel where it is and do not bank credit while the trigger is off.
            fireCredit = 0.0D;
            stableAlignedTicks = 0;
            control.cbw$armShellRecovery(null);
            return ExecutionResult.idle(ExecutionReason.TRIGGER_INACTIVE, changed);
        }
        fireCredit = Math.min(AUTONOMOUS_CREDIT_CAP,
                fireCredit + NATIVE_ROUNDS_PER_TICK * autonomousFireRateFactor);
        long gameTime = context.gameTime();
        SharedTrackTable.TrackView track = context.assignedTrack();
        if (track == null) {
            stableAlignedTicks = 0;
            control.cbw$armShellRecovery(null);
            return ExecutionResult.blocked(ExecutionReason.NO_ENGAGEMENT_TARGET, changed);
        }
        if (stabilizedTarget == null || !stabilizedTarget.equals(track.key())) {
            stabilizedTarget = track.key();
            stableAlignedTicks = 0;
        }
        if (!track.observable(gameTime)) {
            // Predicted track: follow the extrapolated centre, never fire.
            control.cbw$aimControlledCannon(track.center(), MAX_YAW_DEGREES_PER_TICK, MAX_PITCH_DEGREES_PER_TICK);
            stableAlignedTicks = 0;
            control.cbw$armShellRecovery(null);
            return ExecutionResult.blocked(ExecutionReason.TRACK_EXPIRED, changed);
        }
        CbcMuzzlePose muzzle = control.cbw$muzzleWorldPose();
        PitchOrientedContraptionEntity entity = control.getContraption();
        if (muzzle == null || entity == null || head.family() != CbcCannonHeadClassifier.Family.AUTOCANNON) {
            stableAlignedTicks = 0;
            control.cbw$armShellRecovery(null);
            return ExecutionResult.blocked(ExecutionReason.NO_WEAPON, changed);
        }
        // Muzzle speed and lifetime are read live from the cannon material.
        AutocannonMaterial material = AutocannonMaterial.fromNameOrNull(head.materialId());
        AutocannonMaterialProperties properties = material == null ? null : material.properties();
        // Read-only breech inspection: never extractNextInput() for queries.
        CbcBreechState breech = control.cbw$breechState();
        if (properties == null) {
            stableAlignedTicks = 0;
            control.cbw$armShellRecovery(null);
            ballisticDiagnostic = new BallisticDiagnostic(BallisticResolution.MATERIAL_PROPERTIES_UNAVAILABLE,
                    breechRoundId(breech));
            logBallisticUnresolvedIfChanged(context.gameTime());
            return ExecutionResult.blocked(ExecutionReason.BALLISTICS_UNRESOLVED, changed);
        }
        double speed = CbcCannonHeadClassifier.autocannonLeadSpeed(head.autocannonBarrelTravelled(),
                properties.baseSpeed(), properties.speedIncreasePerBarrel(), properties.maxSpeedIncreases());
        int lifetime = properties.projectileLifetime();
        double maxRange = autonomousEngagementRange(speed, lifetime);
        Vec3 center = track.center();
        Vec3 reference = muzzle.referencePoint();
        double distance = reference.distanceTo(center);
        // Live round profile: the chambered stack is probed read-only through
        // CBC's own projectile properties; rounds without a verified linear
        // flight model or with invalid parameters stay UNRESOLVED (track only).
        boolean emptyAtStart = breech == null || !breech.hasRound();
        ResourceLocation roundId = breech == null ? null : breech.roundId();
        // Cartridges and ammo containers share one item id while their
        // projectile component decides the round (AP, flak, blank, addon
        // types). The shared cache is keyed by the exact resolved round and
        // dimension; datapack reloads invalidate it. No 20-tick rebuild.
        ItemStack roundSample = breech == null ? ItemStack.EMPTY : breech.roundSample();
        CbcBallisticsCache.Result ballisticResult = CbcBallisticsCache.resolve(context.level(), roundSample);
        BallisticSolver.Profile profile = ballisticResult.profile();
        ballisticDiagnostic = ballisticResult.diagnostic();
        if (ballisticDiagnostic.resolution() == BallisticResolution.FULL) {
            // A later failure after a successful probe is a new state worth logging.
            lastLoggedBallistic = null;
        }
        // CBC spawns the projectile at muzzle reference - axis * 1.5; the
        // solver models flight from that spawn point along the barrel axis.
        Vec3 launchOrigin = muzzle.spawnPoint();
        boolean firingWindow = fireCredit >= AUTONOMOUS_CREDIT_CAP - 1.0E-9D;
        boolean trackingExpired = trackingSolution == null
                || trackingSolutionTick == Long.MIN_VALUE
                || gameTime < trackingSolutionTick
                || gameTime - trackingSolutionTick >= TRACKING_SOLUTION_REFRESH_TICKS
                || !track.key().equals(trackingSolutionTarget);
        // Outside the firing window a full solve is needed only to keep the
        // barrel tracking. Inside it (or when the cached tracking solution
        // expires) recompute from the live round and geometry.
        if (firingWindow || trackingExpired) {
            trackingSolution = BallisticSolver.solve(
                    new BallisticSolver.Request(launchOrigin, muzzle.axis(), speed, center,
                            track.velocityPerTick(), track.bounds(), lifetime), roundId, profile);
            trackingSolutionTick = gameTime;
            trackingSolutionTarget = track.key();
        }
        BallisticSolver.Solution solution = trackingSolution;
        control.cbw$aimControlledCannon(solution.aimPoint(), MAX_YAW_DEGREES_PER_TICK, MAX_PITCH_DEGREES_PER_TICK);
        if (distance < MIN_ENGAGEMENT_RANGE) {
            stableAlignedTicks = 0;
            control.cbw$armShellRecovery(null);
            return ExecutionResult.blocked(ExecutionReason.TOO_CLOSE, changed);
        }
        if (distance > maxRange) {
            stableAlignedTicks = 0;
            control.cbw$armShellRecovery(null);
            return ExecutionResult.blocked(ExecutionReason.OUT_OF_RANGE, changed);
        }
        // Elevation limits are the mount's own depression/elevation envelope.
        double dx = center.x - reference.x;
        double dy = center.y - reference.y;
        double dz = center.z - reference.z;
        double horizontal = Math.sqrt(dx * dx + dz * dz);
        double requiredUpDegrees = Math.toDegrees(Math.atan2(dy, horizontal));
        double elevationLimit = entity.maximumElevation() + 0.01D;
        double depressionLimit = entity.maximumDepression() + 0.01D;
        if (requiredUpDegrees > elevationLimit || requiredUpDegrees < -depressionLimit) {
            stableAlignedTicks = 0;
            control.cbw$armShellRecovery(null);
            return ExecutionResult.blocked(ExecutionReason.ELEVATION_OUT_OF_RANGE, changed);
        }
        if (!solution.allowsFire() && !emptyAtStart) {
            stableAlignedTicks = 0;
            control.cbw$armShellRecovery(null);
            if (profile != null) {
                ballisticDiagnostic = BallisticDiagnostic.solverNotConverged(ballisticDiagnostic);
            }
            logBallisticUnresolvedIfChanged(gameTime);
            return ExecutionResult.blocked(ExecutionReason.BALLISTICS_UNRESOLVED, changed);
        }
        // Muzzle line of sight is a commit check, not a tracking cost. While
        // the service rate credit is refilling no shot can precede this call,
        // so do not raycast. Once the window opens it is checked every tick
        // against the freshly solved point, and again immediately before the
        // native call below.
        if (firingWindow && !muzzleLineClear(context.level(),
                reference.add(muzzle.axis().scale(1.0D)), solution.aimPoint(), track.bounds())) {
            stableAlignedTicks = 0;
            control.cbw$armShellRecovery(null);
            return ExecutionResult.blocked(ExecutionReason.LINE_OF_SIGHT_BLOCKED, changed);
        }
        // The straight muzzle ray above keeps the existing world/target
        // visibility contract. Autocannon rounds additionally fall and lose
        // speed each tick, so check the calibrated discrete trajectory at the
        // commit window as well: its curved path can enter the walker below a
        // clear straight line. Bounded by the live material lifetime and the
        // solved flight time; never fires when this check fails.
        if (firingWindow && profile != null && CbcSelfOcclusion.curvedTrajectoryHitsOwnBody(
                context.level(), context.core(), muzzle, muzzle.axis(), speed, profile,
                Math.min(lifetime, Math.max(1, (int) Math.ceil(solution.flightTicks()) + 1)),
                Double.POSITIVE_INFINITY)) {
            stableAlignedTicks = 0;
            control.cbw$armShellRecovery(null);
            return ExecutionResult.blocked(ExecutionReason.OWN_BODY_BLOCKED, changed);
        }
        // Alignment against the solved expected barrel direction (virtual point).
        if (control.cbw$controlledAimErrorDegrees(solution.aimPoint()) > FIRE_ALIGNMENT_DEGREES) {
            stableAlignedTicks = 0;
            control.cbw$armShellRecovery(null);
            return ExecutionResult.blocked(ExecutionReason.NOT_ALIGNED, changed);
        }
        stableAlignedTicks++;
        if (stableAlignedTicks < ALIGNMENT_STABLE_TICKS) {
            control.cbw$armShellRecovery(null);
            return ExecutionResult.blocked(ExecutionReason.NOT_ALIGNED, changed);
        }
        // Read-only breech inspection: never extractNextInput() for queries.
        WalkerWeaponState weaponState = context.access().getWeaponState();
        boolean ready = breech != null && breech.hasRound();
        if (!ready && weaponState != null) {
            // Supply logistics may top up CBC's native queue; then re-check.
            CbcOrdnanceSupply.ensureForShot(context.level(), context.core(), weaponState, mountPos, cannon, head);
            breech = control.cbw$breechState();
            ready = breech != null && breech.hasRound();
        }
        if (!ready) {
            control.cbw$armShellRecovery(null);
            return ExecutionResult.blocked(ExecutionReason.NO_AMMUNITION, changed);
        }
        if (emptyAtStart) {
            // Supply loaded a round through this tick, after the empty-breech
            // pass had to aim without a ballistic profile. Never fire with
            // that stale centre-only solution: restart the alignment window so
            // the next tick solves with the newly probeable round.
            stableAlignedTicks = 0;
            control.cbw$armShellRecovery(null);
            ballisticDiagnostic = null;
            return ExecutionResult.blocked(ExecutionReason.NOT_ALIGNED, changed);
        }
        if (fireCredit < AUTONOMOUS_CREDIT_CAP - 1.0E-9D) {
            control.cbw$armShellRecovery(null);
            return ExecutionResult.blocked(ExecutionReason.RATE_LIMITED, changed);
        }
        // Native request setup: CBC's canFire() means "gear > 0 and native
        // firing cooldown elapsed". While silenced the gear is 0, so the gear
        // is raised to 15 first (native onRedstoneUpdate), then canFire() is
        // read again read-only to honour CBC's cooldown before firing.
        cannon.onRedstoneUpdate(context.level(), control.getContraption(), true, MAX_AUTOCANNON_POWER, control);
        CbcBreechState nativeState = control.cbw$breechState();
        if (nativeState == null || !nativeState.canFire()) {
            control.cbw$armShellRecovery(null);
            return ExecutionResult.blocked(ExecutionReason.WAITING_FOR_RELOAD, changed);
        }
        control.cbw$armShellRecovery(CbcShellRecovery.sink(context.level(), context.core(), weaponState));
        CbcDispatch dispatch = dispatchAuthorizedShot(control,
                CbcShellRecovery.sink(context.level(), context.core(), weaponState), context.core().walkerId());
        reportDispatch(context.receipts(), dispatch);
        if (!dispatch.invoked()) {
            return ExecutionResult.blocked(ExecutionReason.NO_AMMUNITION, changed);
        }
        // A submitted shot consumes one round of credit; CBC's native cadence
        // still decides whether the shot actually leaves the barrel.
        fireCredit = Math.max(0.0D, fireCredit - AUTONOMOUS_CREDIT_CAP);
        return ExecutionResult.active(changed);
    }

    private void resetEngagement() {
        fireCredit = 0.0D;
        stableAlignedTicks = 0;
        stabilizedTarget = null;
        trackingSolution = null;
        trackingSolutionTick = Long.MIN_VALUE;
        trackingSolutionTarget = null;
        ballisticDiagnostic = null;
        lastLoggedBallistic = null;
        lastBallisticLogTick = Long.MIN_VALUE;
    }

    private static String breechRoundId(@Nullable CbcBreechState breech) {
        return breech == null || breech.roundId() == null ? "" : breech.roundId().toString();
    }

    /**
     * Emit one warning for each changed unresolved state, at most once per
     * {@link #BALLISTIC_LOG_INTERVAL_TICKS} ticks. The HUD remains immediate;
     * logging is only a bounded diagnostic aid and never affects firing.
     */
    private void logBallisticUnresolvedIfChanged(long gameTime) {
        BallisticDiagnostic diagnostic = ballisticDiagnostic;
        if (diagnostic == null || diagnostic.equals(lastLoggedBallistic)) {
            return;
        }
        if (lastBallisticLogTick != Long.MIN_VALUE && gameTime >= lastBallisticLogTick
                && gameTime - lastBallisticLogTick < BALLISTIC_LOG_INTERVAL_TICKS) {
            return;
        }
        LOGGER.warn("[letitwalk_combat_walkers] CBC autocannon {} ballistics unresolved: {} round={} tick={}",
                id.value(), diagnostic.resolution(),
                diagnostic.roundId().isEmpty() ? "<none>" : diagnostic.roundId(), gameTime);
        lastLoggedBallistic = diagnostic;
        lastBallisticLogTick = gameTime;
    }

    /** Result of one synchronous station-owned call into CBC's native fire path. */
    record CbcDispatch(boolean invoked, int spawnedProjectiles) {
    }

    /**
     * CBC's native fire entry is void. Keep its actual projectile spawn under
     * a scoped observer so normal return is not mistaken for a discharge.
     * Both transient scopes are always disarmed in {@code finally}.
     */
    static CbcDispatch dispatchAuthorizedShot(CbcFireControlMount control,
                                             @Nullable CbcShellRecovery.CbcShellSink shellSink,
                                             @Nullable UUID walkerId) {
        long acceptedBefore = CbcNativeFireAttempt.acceptedProjectileAdds();
        control.cbw$armShellRecovery(shellSink);
        CombatWalkerShotOwnership.pushContext(walkerId);
        try {
            boolean invoked = control.cbw$fireAuthorizedShot();
            long acceptedDelta = CbcNativeFireAttempt.acceptedProjectileAdds() - acceptedBefore;
            if (!invoked || acceptedDelta <= 0L) {
                return new CbcDispatch(invoked, 0);
            }
            return new CbcDispatch(true, (int) Math.min(Integer.MAX_VALUE, acceptedDelta));
        } finally {
            CombatWalkerShotOwnership.popContext();
            control.cbw$armShellRecovery(null);
        }
    }

    private static void reportDispatch(FireReceiptSink receipts, CbcDispatch dispatch) {
        if (!dispatch.invoked()) {
            receipts.notDischarged(FireReason.NATIVE_REJECTED);
        } else if (dispatch.spawnedProjectiles() > 0) {
            receipts.confirmed(dispatch.spawnedProjectiles());
        } else {
            // CBC really was called, but returned without an observable
            // projectile (empty/squib/failure/guard). Do not claim a shot.
            receipts.submittedUnconfirmed();
        }
    }

    static boolean muzzleLineClear(ServerLevel level, Vec3 from, Vec3 to, net.minecraft.world.phys.AABB targetBounds) {
        Vec3 delta = to.subtract(from);
        if (delta.lengthSqr() < 1.0E-8D) {
            return true;
        }
        ClipContext clip = new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE,
                CollisionContext.empty());
        // Sable's clip reports sub-level block hits in plot coordinates;
        // project them back to logical world space before comparing with the
        // target bounds. Own hull / limbs are deliberately not ignored.
        HitResult hit = WalkerBodyFilter.toWorldHit(level, level.clip(clip));
        if (hit.getType() == HitResult.Type.BLOCK && hit instanceof BlockHitResult blockHit) {
            return targetBounds.inflate(0.35D).contains(blockHit.getLocation());
        }
        return true;
    }

    record AutocannonMotion(double speed, int lifetime) {
    }

    @Nullable
    static AutocannonMotion autocannonMotion(CbcCannonHeadClassifier.Head head) {
        if (head.family() != CbcCannonHeadClassifier.Family.AUTOCANNON) {
            return null;
        }
        AutocannonMaterial material = AutocannonMaterial.fromNameOrNull(head.materialId());
        AutocannonMaterialProperties properties = material == null ? null : material.properties();
        if (properties == null) {
            return null;
        }
        double speed = CbcCannonHeadClassifier.autocannonLeadSpeed(head.autocannonBarrelTravelled(),
                properties.baseSpeed(), properties.speedIncreasePerBarrel(), properties.maxSpeedIncreases());
        int lifetime = properties.projectileLifetime();
        if (!(speed > 0.0D) || lifetime <= 0) {
            return null;
        }
        return new AutocannonMotion(speed, lifetime);
    }

    @Nullable
    private static BallisticSolver.Profile liveRoundProfile(ServerLevel level, CbcFireControlMount control) {
        CbcBreechState breech = control.cbw$breechState();
        if (breech == null || !breech.hasRound()) {
            return null;
        }
        return CbcBallisticsCache.resolve(level, breech.roundSample()).profile();
    }

    /**
     * Whether slewing toward {@code target} would send the nominal projectile
     * trajectory into this walker's own Sable body. Verified autocannon rounds
     * use the curved CBC profile; big cannons and unverified rounds fall back
     * to a straight muzzle ray.
     */
    private static boolean followAimHitsOwnBody(ServerLevel level, WalkerCoreBlockEntity core,
                                                 CbcFireControlMount control, CbcCannonHeadClassifier.Head head,
                                                 CbcMuzzlePose muzzle, Vec3 target) {
        Vec3 delta = target.subtract(muzzle.referencePoint());
        double distance = delta.length();
        if (!(distance > 1.0E-8D)) {
            return false;
        }
        Vec3 direction = delta.scale(1.0D / distance);
        AutocannonMotion motion = autocannonMotion(head);
        BallisticSolver.Profile profile = motion == null ? null : liveRoundProfile(level, control);
        if (profile != null) {
            CbcMuzzlePose desiredPose = new CbcMuzzlePose(muzzle.referencePoint(), direction, muzzle.spawnBackoff());
            return CbcSelfOcclusion.curvedTrajectoryHitsOwnBody(level, core, desiredPose, direction,
                    motion.speed(), profile, motion.lifetime(), distance);
        }
        return CbcSelfOcclusion.straightRayHitsOwnBody(level, core, muzzle, direction, distance);
    }

    /**
     * Whether the shot CBC would fire now from the current pose enters this
     * walker's own Sable body before reaching the requested target. Verified
     * autocannon rounds use the curved CBC trajectory; big cannons and
     * unverified rounds use the straight barrel ray.
     */
    private static boolean followFireHitsOwnBody(ServerLevel level, WalkerCoreBlockEntity core,
                                                  CbcFireControlMount control, CbcCannonHeadClassifier.Head head,
                                                  CbcMuzzlePose muzzle, @Nullable Vec3 target) {
        double distance = target == null
                ? MAX_AUTONOMOUS_ENGAGEMENT_RANGE
                : target.distanceTo(muzzle.referencePoint());
        if (!(distance > 1.0E-8D)) {
            return false;
        }
        AutocannonMotion motion = autocannonMotion(head);
        BallisticSolver.Profile profile = motion == null ? null : liveRoundProfile(level, control);
        if (profile != null) {
            return CbcSelfOcclusion.curvedTrajectoryHitsOwnBody(level, core, muzzle, muzzle.axis(),
                    motion.speed(), profile, motion.lifetime(), distance);
        }
        return CbcSelfOcclusion.straightRayHitsOwnBody(level, core, muzzle, muzzle.axis(), distance);
    }

    /**
     * Keeps the actuator target on the barrel's current axis so a blocked
     * follow request cannot leave an older target sweeping the gun through
     * the walker.
     */
    private static void holdCurrentPose(CbcFireControlMount control) {
        control.cbw$holdCurrentAim();
    }

    /**
     * Hard filter + ranking inputs for the neutral allocator (§14.6). Only
     * tracks inside this cannon's live range and elevation envelope are
     * feasible; unresolved geometry and non-autonomous/follow-mouse stations
     * return null. A predicted track stays assigned for extrapolated tracking
     * only (the tick branch refuses to fire with TRACK_EXPIRED) until the
     * shared table expires it, so HUD track state and assignment follow the
     * observed -> predicted -> expired lifecycle.
     */
    @Override
    @Nullable
    public EngagementScore scoreEngagement(ServerLevel level, SharedTrackTable.TrackView track, long gameTime) {
        if (!aimSource.isAutonomous() || head.family() != CbcCannonHeadClassifier.Family.AUTOCANNON) {
            return null;
        }
        CbcFireControlMount control = liveMount(level);
        if (control == null) {
            return null;
        }
        CbcMuzzlePose muzzle = control.cbw$muzzleWorldPose();
        PitchOrientedContraptionEntity entity = control.getContraption();
        if (muzzle == null || entity == null) {
            return null;
        }
        AutocannonMaterial material = AutocannonMaterial.fromNameOrNull(head.materialId());
        AutocannonMaterialProperties properties = material == null ? null : material.properties();
        if (properties == null) {
            return null;
        }
        double speed = CbcCannonHeadClassifier.autocannonLeadSpeed(head.autocannonBarrelTravelled(),
                properties.baseSpeed(), properties.speedIncreasePerBarrel(), properties.maxSpeedIncreases());
        if (!(speed > 0.0D)) {
            return null;
        }
        double maxRange = autonomousEngagementRange(speed, properties.projectileLifetime());
        Vec3 reference = muzzle.referencePoint();
        Vec3 center = track.center();
        double distance = reference.distanceTo(center);
        if (distance < MIN_ENGAGEMENT_RANGE || distance > maxRange) {
            return null;
        }
        double dx = center.x - reference.x;
        double dy = center.y - reference.y;
        double dz = center.z - reference.z;
        double horizontal = Math.sqrt(dx * dx + dz * dz);
        double requiredUpDegrees = Math.toDegrees(Math.atan2(dy, horizontal));
        if (requiredUpDegrees > entity.maximumElevation() + 0.01D
                || requiredUpDegrees < -(entity.maximumDepression() + 0.01D)) {
            return null;
        }
        // Response time estimate: 4 deg/tick yaw, 3 deg/tick pitch, shortest turn.
        Vec3 axis = muzzle.axis();
        double axisHorizontal = Math.sqrt(axis.x * axis.x + axis.z * axis.z);
        double yawError;
        if (horizontal < 1.0E-6D || axisHorizontal < 1.0E-6D) {
            yawError = horizontal < 1.0E-6D && axisHorizontal < 1.0E-6D ? 0.0D : 180.0D;
        } else {
            double desiredYaw = Math.toDegrees(Math.atan2(dz, dx));
            double currentYaw = Math.toDegrees(Math.atan2(axis.z, axis.x));
            yawError = Math.abs(net.minecraft.util.Mth.wrapDegrees((float) (desiredYaw - currentYaw)));
        }
        double currentUpDegrees = Math.toDegrees(Math.atan2(axis.y, axisHorizontal));
        double pitchError = Math.abs(requiredUpDegrees - currentUpDegrees);
        double responseTicks = Math.max(yawError / MAX_YAW_DEGREES_PER_TICK,
                pitchError / MAX_PITCH_DEGREES_PER_TICK);
        double flightTicks = distance / speed;
        int threat = switch (track.kind()) {
            case COMBAT_WALKER -> EngagementScore.THREAT_ARMED_WALKER;
            case LIVING, SABLELIFE, SABLE -> EngagementScore.THREAT_HOSTILE_LIVING;
            case PLAYER -> EngagementScore.THREAT_OTHER;
        };
        return new EngagementScore(threat, responseTicks, flightTicks, 0.0D);
    }

    private void silenceAutocannon(CbcFireControlMount mount, AbstractMountedCannonContraption cannon) {
        if (head.family() != CbcCannonHeadClassifier.Family.AUTOCANNON) {
            return;
        }
        if (mount.getContraption() != null && mount.getContraption().level() instanceof ServerLevel server) {
            cannon.onRedstoneUpdate(server, mount.getContraption(), true, 0, mount);
        }
    }

    @Override
    public void onDetached(WalkerCoreBlockEntity core) {
        autoReloadPending = false;
        if (core.getLevel() == null || core.getLevel().isClientSide) {
            return;
        }
        if (!(core.getLevel() instanceof ServerLevel server)) {
            return;
        }
        if (server.getBlockEntity(mountPos) instanceof CbcFireControlMount control) {
            if (proxyPos != null && server.getBlockEntity(proxyPos) instanceof CbcMountProxyBlockEntity owner
                    && owner.hasComputerLease()) return;
            control.cbw$armShellRecovery(null);
            CbcMountProxyBlockEntity proxy = liveProxy(server);
            if (proxy != null) {
                // The binding is still valid (for example the walker released
                // its core or lost the sub-level): end walker control now. The
                // proxy stays bound, so a later station may acquire again.
                AbstractMountedCannonContraption cannon = control.cbw$liveCannon();
                if (cannon != null) silenceAutocannon(control, cannon);
                proxy.releaseLease(false);
            } else if (proxyPos == null) {
                AbstractMountedCannonContraption cannon = control.cbw$liveCannon();
                if (cannon != null) silenceAutocannon(control, cannon);
                control.cbw$setFireControlTakeover(false);
            }
            // proxyPos != null and no live proxy: an unbind/proxy removal or a
            // mount removal already ended or parked the lease. The mount's own
            // return-to-default tick clears takeover; never cut that short.
        }
    }
}
