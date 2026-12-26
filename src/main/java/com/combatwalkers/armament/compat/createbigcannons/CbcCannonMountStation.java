package com.combatwalkers.armament.compat.createbigcannons;

import com.combatwalkers.armament.contract.AimIntent;
import com.combatwalkers.armament.contract.ExecutionReason;
import com.combatwalkers.armament.contract.ExecutionResult;
import com.combatwalkers.armament.contract.LoadRequirement;
import com.combatwalkers.armament.contract.StationDescriptor;
import com.combatwalkers.armament.contract.StationId;
import com.combatwalkers.armament.contract.StationReadout;
import com.combatwalkers.armament.contract.StationTickContext;
import com.combatwalkers.armament.contract.TriggerGroup;
import com.combatwalkers.armament.contract.TriggerIntent;
import com.combatwalkers.armament.contract.WeaponStation;
import com.combatwalkers.content.CannonMountInfo;
import com.combatwalkers.content.FireAssignment;
import com.combatwalkers.content.WalkerWeaponState;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import rbasamoyai.createbigcannons.cannon_control.cannon_mount.CannonMountBlockEntity;
import rbasamoyai.createbigcannons.cannon_control.contraption.AbstractMountedCannonContraption;
import rbasamoyai.createbigcannons.cannon_control.contraption.PitchOrientedContraptionEntity;

import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Walkers-powered exclusive controller for one native CBC cannon mount.
 * Native redstone/player entry points are ignored while takeover is active;
 * ammunition, cadence, failures and recoil remain owned by CBC.
 *
 * <p>The station is driven by its {@link FireAssignment}: the descriptor's
 * trigger group and activation mode come from the assignment (follow-left /
 * follow-right are HOLD on PRIMARY / SECONDARY, autonomous groups are TOGGLE,
 * fire groups are HOLD), never from the classifier's legacy mode field.
 * Crosshair-assist locks are accepted: autocannons apply first-order lead from
 * their muzzle speed while big cannons aim at the locked point without lead
 * ({@link CbcAimLead}). The aim point stays a logical world coordinate; the
 * mount bridge performs the Sable plot-frame conversion for both aiming and
 * the alignment check.</p>
 */
public final class CbcCannonMountStation implements WeaponStation {
    public static final ResourceLocation DRIVER_ID = ResourceLocation.fromNamespaceAndPath("letitwalk_combat_walkers",
            "cbc_cannon_mount");
    /** Powered actuator slew limit; intentionally independent of CBC shaft speed. */
    public static final float MAX_YAW_DEGREES_PER_TICK = 4.0F;
    public static final float MAX_PITCH_DEGREES_PER_TICK = 3.0F;
    public static final float FIRE_ALIGNMENT_DEGREES = 2.0F;
    public static final int MAX_AUTOCANNON_POWER = 15;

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
    private final BlockPos mountPos;
    private final CbcCannonHeadClassifier.Head head;
    private final StationDescriptor descriptor;
    private final StationReadout readout;

    /**
     * Canonical constructor. The binding must be legal for the head's family;
     * callers that may hold an illegal saved value resolve it first through
     * {@link CbcCannonMountStationFactory#effectiveAssignment}.
     */
    public CbcCannonMountStation(StationId id, FireAssignment assignment, CannonMountBlockEntity mount,
                                 CbcCannonHeadClassifier.Head head) {
        this.id = Objects.requireNonNull(id, "id");
        this.assignment = Objects.requireNonNull(assignment, "assignment");
        this.mountPos = Objects.requireNonNull(mount, "mount").getBlockPos().immutable();
        this.head = Objects.requireNonNull(head, "head");
        CannonMountInfo.Family family = CbcCannonMountStationFactory.infoFamily(head.family());
        if (!assignment.isAllowedFor(family)) {
            throw new IllegalArgumentException("Fire assignment " + assignment.serializedName()
                    + " is not allowed for cannon family " + family);
        }
        this.descriptor = new StationDescriptor(id, DRIVER_ID, assignment.triggerGroup(),
                assignment.activationMode(), true, true);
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
    public CbcCannonMountStation(StationId id, TriggerGroup triggerGroup, CannonMountBlockEntity mount,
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

    /** Effective legal binding driving this station. */
    public FireAssignment assignment() {
        return assignment;
    }

    @Override
    public LoadRequirement loadRequirement() {
        return head.load();
    }

    /**
     * Stable display snapshot for the coordinator's armament readout. The
     * client localises {@code nameKey} with {@code nameArgs}:
     * {@code [barrelCount]} for known CBC materials, or
     * {@code [barrelCount, materialId]} for any other material. Only follow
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
        String barrels = Integer.toString(head.barrelLength());
        List<String> nameArgs = known
                ? List.of(barrels)
                : List.of(barrels, truncateArg(materialId.toString()));
        return new StationReadout(id.value(), nameKey, nameArgs, assignment.triggerGroup(),
                assignment.activationMode(), assignment.isFollow());
    }

    private static String truncateArg(String value) {
        return value.length() <= StationReadout.MAX_NAME_ARG_LENGTH
                ? value : value.substring(0, StationReadout.MAX_NAME_ARG_LENGTH);
    }

    @Nullable
    private CannonMountBlockEntity liveMount(ServerLevel level) {
        BlockEntity be = level.getBlockEntity(mountPos);
        return be instanceof CannonMountBlockEntity mount ? mount : null;
    }

    @Override
    public ExecutionResult tick(StationTickContext context, TriggerIntent trigger) {
        CannonMountBlockEntity mount = liveMount(context.level());
        if (mount == null) {
            return ExecutionResult.idle(ExecutionReason.NO_WEAPON);
        }
        if (!(mount instanceof CbcFireControlMount control)) {
            return ExecutionResult.idle(ExecutionReason.NO_WEAPON);
        }
        boolean changed = false;
        AbstractMountedCannonContraption cannon = liveCannon(mount);
        if (cannon == null) {
            control.cbw$armShellRecovery(null);
            if (control.cbw$isFireControlTakeover()) {
                control.cbw$setFireControlTakeover(false);
                return ExecutionResult.idle(ExecutionReason.NO_WEAPON, true);
            }
            return ExecutionResult.idle(ExecutionReason.NO_WEAPON);
        }
        if (!control.cbw$isFireControlTakeover()) {
            control.cbw$setFireControlTakeover(true);
            changed = true;
        }
        // Native autocannons require a positive breech firing-rate even though
        // our station, not CBC's redstone/tick path, decides the trigger.
        silenceAutocannon(mount, cannon);

        // Safety first: a locked fire control never aims, feeds or fires.
        if (!trigger.authorized()) {
            control.cbw$armShellRecovery(null);
            return ExecutionResult.idle(ExecutionReason.SAFETY_LOCKED, changed);
        }
        // Direct -> crosshair point; Assisted -> lead point (autocannon) or
        // lock point (big cannon); None -> no target. Always logical world space.
        AimIntent aim = context.aimIntent();
        Vec3 target = CbcAimLead.resolve(aim, head);
        if (target == null) {
            control.cbw$armShellRecovery(null);
            return ExecutionResult.idle(ExecutionReason.NO_AIM_TARGET, changed);
        }

        control.cbw$aimControlledCannon(target, MAX_YAW_DEGREES_PER_TICK, MAX_PITCH_DEGREES_PER_TICK);
        boolean wantsFire = trigger.activeFor(descriptor.activationMode());
        if (!wantsFire) {
            // Released HOLD request (or latched-off TOGGLE): no logistics run and
            // CBC's already loaded queue/magazine keeps its native contents.
            control.cbw$armShellRecovery(null);
            return ExecutionResult.active(changed);
        }
        // The alignment gate compares the same logical world target (locked
        // point or predicted point) with the current barrel direction.
        if (control.cbw$controlledAimErrorDegrees(target) > FIRE_ALIGNMENT_DEGREES) {
            control.cbw$armShellRecovery(null);
            return ExecutionResult.blocked(ExecutionReason.NOT_ALIGNED, changed);
        }
        // Ordnance logistics run only after the safety, request and alignment
        // gates. Autocannons top up CBC's native queue from containers adjacent
        // to the walker's current supply proxy; big cannons run at most one
        // CBC-native bigCannonInsert transaction (projectile first, then a
        // positive-propellant cartridge) and are then fired through CBC's own
        // fireShot, whose loading/firing cooldowns gate the next requested tick.
        // The station never stores ammunition itself.
        WalkerWeaponState weaponState = context.access().getWeaponState();
        if (weaponState != null) {
            CbcOrdnanceSupply.ensureForShot(context.level(), context.core(), weaponState, mountPos, cannon, head);
        }
        boolean invoked;
        if (head.family() == CbcCannonHeadClassifier.Family.AUTOCANNON) {
            // onRedstoneUpdate on an autocannon only assigns breech fire rate;
            // our mount mixin blocks external redstone, not this internal call.
            cannon.onRedstoneUpdate(context.level(), mount.getContraption(), true, MAX_AUTOCANNON_POWER, mount);
            // Shell recovery is armed only around this single station-controlled
            // shot. The finally block always clears it, so released, locked,
            // detached or native firing keeps CBC's unmodified ItemEntity drop.
            control.cbw$armShellRecovery(CbcShellRecovery.sink(context.level(), context.core(), weaponState));
            try {
                invoked = control.cbw$fireAuthorizedShot();
            } finally {
                control.cbw$armShellRecovery(null);
            }
        } else {
            control.cbw$armShellRecovery(null);
            invoked = control.cbw$fireAuthorizedShot();
        }
        if (!invoked) {
            return ExecutionResult.blocked(ExecutionReason.NO_AMMUNITION, changed);
        }
        // HOLD requests (follow left/right, fire groups) and latched TOGGLE
        // requests (autonomous groups) both report an active request; CBC's
        // native cadence decides how many shots actually leave the barrel.
        return ExecutionResult.active(changed);
    }

    @Nullable
    private static AbstractMountedCannonContraption liveCannon(CannonMountBlockEntity mount) {
        if (!mount.isRunning()) {
            return null;
        }
        PitchOrientedContraptionEntity entity = mount.getContraption();
        if (entity == null || !entity.isAlive()) {
            return null;
        }
        return entity.getContraption() instanceof AbstractMountedCannonContraption cannon ? cannon : null;
    }

    private void silenceAutocannon(CannonMountBlockEntity mount, AbstractMountedCannonContraption cannon) {
        if (head.family() != CbcCannonHeadClassifier.Family.AUTOCANNON) {
            return;
        }
        if (mount.getContraption() != null && mount.getContraption().level() instanceof ServerLevel server) {
            cannon.onRedstoneUpdate(server, mount.getContraption(), true, 0, mount);
        }
    }

    @Override
    public void onDetached(WalkerCoreBlockEntity core) {
        if (core.getLevel() == null || core.getLevel().isClientSide) {
            return;
        }
        if (core.getLevel().getBlockEntity(mountPos) instanceof CbcFireControlMount control) {
            control.cbw$armShellRecovery(null);
            if (core.getLevel().getBlockEntity(mountPos) instanceof CannonMountBlockEntity mount) {
                AbstractMountedCannonContraption cannon = liveCannon(mount);
                if (cannon != null) {
                    silenceAutocannon(mount, cannon);
                }
            }
            control.cbw$setFireControlTakeover(false);
        }
    }
}
