package com.combatwalkers.armament.compat.createbigcannons;

import com.combatwalkers.armament.contract.AimIntent;
import com.combatwalkers.armament.contract.ExecutionReason;
import com.combatwalkers.armament.contract.ExecutionResult;
import com.combatwalkers.armament.contract.LoadRequirement;
import com.combatwalkers.armament.contract.StationDescriptor;
import com.combatwalkers.armament.contract.StationId;
import com.combatwalkers.armament.contract.StationTickContext;
import com.combatwalkers.armament.contract.TriggerGroup;
import com.combatwalkers.armament.contract.TriggerIntent;
import com.combatwalkers.armament.contract.WeaponStation;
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

/**
 * Walkers-powered exclusive controller for one native CBC cannon mount.
 * Native redstone/player entry points are ignored while takeover is active;
 * ammunition, cadence, failures and recoil remain owned by CBC.
 */
public final class CbcCannonMountStation implements WeaponStation {
    public static final ResourceLocation DRIVER_ID = ResourceLocation.fromNamespaceAndPath("letitwalk_combat_walkers",
            "cbc_cannon_mount");
    /** Powered actuator slew limit; intentionally independent of CBC shaft speed. */
    public static final float MAX_YAW_DEGREES_PER_TICK = 4.0F;
    public static final float MAX_PITCH_DEGREES_PER_TICK = 3.0F;
    public static final float FIRE_ALIGNMENT_DEGREES = 2.0F;
    public static final int MAX_AUTOCANNON_POWER = 15;

    private final StationId id;
    private final TriggerGroup triggerGroup;
    private final BlockPos mountPos;
    private final CbcCannonHeadClassifier.Head head;
    private final StationDescriptor descriptor;

    public CbcCannonMountStation(StationId id, TriggerGroup triggerGroup, CannonMountBlockEntity mount,
                                 CbcCannonHeadClassifier.Head head) {
        this.id = id;
        this.triggerGroup = triggerGroup;
        this.mountPos = mount.getBlockPos().immutable();
        this.head = head;
        this.descriptor = new StationDescriptor(id, DRIVER_ID, triggerGroup, head.mode(), true, false);
    }

    @Override
    public StationDescriptor descriptor() {
        return descriptor;
    }

    @Override
    public LoadRequirement loadRequirement() {
        return head.load();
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

        AimIntent aim = context.aimIntent();
        Vec3 target = aim.pointOrNull();
        if (!trigger.authorized()) {
            return ExecutionResult.idle(ExecutionReason.SAFETY_LOCKED, changed);
        }
        if (target == null) {
            return ExecutionResult.idle(ExecutionReason.NO_AIM_TARGET, changed);
        }

        control.cbw$aimControlledCannon(target, MAX_YAW_DEGREES_PER_TICK, MAX_PITCH_DEGREES_PER_TICK);
        boolean wantsFire = trigger.activeFor(descriptor.activationMode());
        if (!wantsFire) {
            return ExecutionResult.active(changed);
        }
        if (control.cbw$controlledAimErrorDegrees(target) > FIRE_ALIGNMENT_DEGREES) {
            return ExecutionResult.blocked(ExecutionReason.NOT_ALIGNED, changed);
        }
        if (head.family() == CbcCannonHeadClassifier.Family.AUTOCANNON) {
            // onRedstoneUpdate on an autocannon only assigns breech fire rate;
            // our mount mixin blocks external redstone, not this internal call.
            cannon.onRedstoneUpdate(context.level(), mount.getContraption(), true, MAX_AUTOCANNON_POWER, mount);
        }
        boolean invoked = control.cbw$fireAuthorizedShot();
        if (!invoked) {
            return ExecutionResult.blocked(ExecutionReason.NO_AMMUNITION, changed);
        }
        return head.mode() == com.combatwalkers.armament.contract.ActivationMode.PRESS
                ? ExecutionResult.fired(changed) : ExecutionResult.active(changed);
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
