package com.combatwalkers.mixin;

import com.combatwalkers.content.WalkerWeaponConfigCleanup;
import com.combatwalkers.armament.compat.createbigcannons.CbcCannonMountRegistry;
import com.combatwalkers.armament.compat.createbigcannons.CbcFireControlMount;
import com.combatwalkers.armament.compat.createbigcannons.CbcMuzzlePose;
import com.combatwalkers.armament.compat.createbigcannons.CbcMuzzleSampler;
import com.combatwalkers.armament.compat.createbigcannons.CbcBreechState;
import com.combatwalkers.armament.compat.createbigcannons.CbcShellRecovery;
import com.combatwalkers.armament.compat.createbigcannons.CbcMountProxyRegistry;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import rbasamoyai.createbigcannons.cannon_control.ControlPitchContraption;
import rbasamoyai.createbigcannons.cannon_control.contraption.AbstractMountedCannonContraption;
import rbasamoyai.createbigcannons.cannon_control.contraption.PitchOrientedContraptionEntity;
import rbasamoyai.createbigcannons.cannon_control.fixed_cannon_mount.FixedCannonMountBlockEntity;

/** Weapon-station fire bridge for CBC 5.11.7's non-aiming fixed cannon mount. */
@Mixin(FixedCannonMountBlockEntity.class)
public abstract class FixedCannonMountBlockEntityMixin implements CbcFireControlMount {
    @Shadow protected PitchOrientedContraptionEntity mountedContraption;
    @Shadow private boolean running;

    @Unique private boolean combatwalkers$takeover;
    @Unique @Nullable private CbcShellRecovery.CbcShellSink combatwalkers$shellSink;

    @Override
    public boolean cbw$isRunning() {
        return running;
    }

    @Override
    public boolean cbw$isFixed() {
        return true;
    }

    @Override
    public void cbw$setFireControlTakeover(boolean active) {
        if (!active) combatwalkers$shellSink = null;
        if (combatwalkers$takeover == active) return;
        combatwalkers$takeover = active;
        ((FixedCannonMountBlockEntity) (Object) this).sendData();
    }

    @Override
    public boolean cbw$isFireControlTakeover() {
        return combatwalkers$takeover;
    }

    @Override
    public void cbw$releaseWithReturnToDefaultPose() {
        // A fixed mount has no actuator to slew: there is no park pose to
        // reach, so hand back native control immediately.
        cbw$setFireControlTakeover(false);
    }

    @Override
    public void cbw$aimControlledCannon(Vec3 worldTarget, float maxYawStepDegrees, float maxPitchStepDegrees) {
        // Fixed mount yaw/pitch belong to CBC scroll settings and native assembly.
    }

    @Override
    public float cbw$controlledAimErrorDegrees(Vec3 worldTarget) {
        // No actuator. Fixed stations never request alignment.
        return 180.0F;
    }

    @Override
    public boolean cbw$fireAuthorizedShot() {
        if (!combatwalkers$takeover || !running || mountedContraption == null || !mountedContraption.isAlive()) {
            return false;
        }
        if (!(mountedContraption.level() instanceof ServerLevel server)
                || !(mountedContraption.getContraption() instanceof AbstractMountedCannonContraption cannon)) {
            return false;
        }
        cannon.fireShot(server, mountedContraption);
        return true;
    }

    @Override
    public void cbw$armShellRecovery(@Nullable CbcShellRecovery.CbcShellSink sink) {
        combatwalkers$shellSink = sink;
    }

    @Override
    @Nullable
    public CbcShellRecovery.CbcShellSink cbw$shellSink() {
        return combatwalkers$shellSink;
    }

    @Override
    public void cbw$returnToDefaultPose(float maxYawStepDegrees, float maxPitchStepDegrees) {
        // Preserve CBC's fixed mount angle and scroll settings.
    }

    @Override
    public void cbw$holdCurrentAim() {
        // A fixed mount has no powered actuator; its pose is always held.
    }

    @Override
    public boolean cbw$isAtDefaultPose() {
        return true;
    }

    @Override
    @Nullable
    public CbcMuzzlePose cbw$muzzleWorldPose() {
        if (!running || mountedContraption == null || !mountedContraption.isAlive()
                || !(mountedContraption.getContraption() instanceof AbstractMountedCannonContraption cannon)) {
            return null;
        }
        return CbcMuzzleSampler.sample(mountedContraption, cannon);
    }

    @Override
    @Nullable
    public CbcBreechState cbw$breechState() {
        return null;
    }

    /** Preserve CBC assembly/disassembly and fire-state bookkeeping, suppress only its native shot trigger. */
    @Redirect(method = "onRedstoneUpdate", at = @At(value = "INVOKE",
            target = "Lrbasamoyai/createbigcannons/cannon_control/contraption/AbstractMountedCannonContraption;onRedstoneUpdate(Lnet/minecraft/server/level/ServerLevel;Lrbasamoyai/createbigcannons/cannon_control/contraption/PitchOrientedContraptionEntity;ZILrbasamoyai/createbigcannons/cannon_control/ControlPitchContraption;)V"))
    private void combatwalkers$gateNativeRedstoneShot(AbstractMountedCannonContraption cannon, ServerLevel level,
                                                       PitchOrientedContraptionEntity entity, boolean fire,
                                                       int power, ControlPitchContraption controller) {
        if (!combatwalkers$takeover) cannon.onRedstoneUpdate(level, entity, fire, power, controller);
    }

    @Inject(method = "onRedstoneUpdate", at = @At("RETURN"))
    private void combatwalkers$afterRedstoneUpdate(boolean assembly, boolean wasAssembly, boolean fire,
                                                    boolean wasFire, int power, CallbackInfo ci) {
        CbcCannonMountRegistry.refresh((BlockEntity) (Object) this);
    }

    @Inject(method = "attach", at = @At("RETURN"))
    private void combatwalkers$afterAttach(PitchOrientedContraptionEntity entity, CallbackInfo ci) {
        CbcCannonMountRegistry.refresh((BlockEntity) (Object) this);
    }

    @Inject(method = {"disassemble", "remove"}, at = @At("RETURN"))
    private void combatwalkers$afterRemoval(CallbackInfo ci) {
        combatwalkers$shellSink = null;
        combatwalkers$takeover = false;
        BlockEntity mount = (BlockEntity) (Object) this;
        CbcCannonMountRegistry.refresh(mount);
        WalkerWeaponConfigCleanup.clearCannonAt(mount.getLevel(), mount.getBlockPos());
    }

    /** Only block-entity removal drops the proxy binding; a disassembled fixed mount keeps its block. */
    @Inject(method = "remove", at = @At("RETURN"))
    private void combatwalkers$afterRemove(CallbackInfo ci) {
        CbcMountProxyRegistry.onMountRemoved((BlockEntity) (Object) this);
    }

    @Inject(method = "read", at = @At("RETURN"))
    private void combatwalkers$afterRead(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket,
                                          CallbackInfo ci) {
        combatwalkers$shellSink = null;
        combatwalkers$takeover = false;
        CbcCannonMountRegistry.refresh((BlockEntity) (Object) this);
    }

    @Inject(method = "tick", at = @At("TAIL"))
    private void combatwalkers$refreshWhenContraptionDies(CallbackInfo ci) {
        if (running && (mountedContraption == null || !mountedContraption.isAlive())) {
            combatwalkers$shellSink = null;
            combatwalkers$takeover = false;
            CbcCannonMountRegistry.refresh((BlockEntity) (Object) this);
        }
    }
}
