package com.combatwalkers.mixin;

import com.combatwalkers.armament.compat.createbigcannons.CbcCannonMountRegistry;
import com.combatwalkers.content.WalkerWeaponConfigCleanup;
import com.combatwalkers.armament.compat.createbigcannons.CbcBreechState;
import com.combatwalkers.armament.compat.createbigcannons.CbcRoundBallistics;
import com.combatwalkers.armament.compat.createbigcannons.CbcFireControlMount;
import com.combatwalkers.armament.compat.createbigcannons.CbcMuzzlePose;
import com.combatwalkers.armament.compat.createbigcannons.CbcMuzzleSampler;
import com.combatwalkers.armament.compat.createbigcannons.CbcShellRecovery;
import com.combatwalkers.armament.compat.createbigcannons.CbcMountProxyRegistry;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import rbasamoyai.createbigcannons.cannon_control.cannon_mount.CannonMountBlockEntity;
import rbasamoyai.createbigcannons.cannon_control.cannon_mount.CannonMountInterfaceBlockEntity;
import rbasamoyai.createbigcannons.cannon_control.contraption.AbstractMountedCannonContraption;
import rbasamoyai.createbigcannons.cannon_control.contraption.MountedAutocannonContraption;
import rbasamoyai.createbigcannons.cannon_control.contraption.PitchOrientedContraptionEntity;
import rbasamoyai.createbigcannons.cannons.autocannon.breech.AbstractAutocannonBreechBlockEntity;

import java.util.Deque;

/**
 * Version-pinned CBC 5.11.7 bridge. The walker takes exclusive control by
 * zeroing native shaft input, refusing redstone, and writing rate-limited
 * targets through CBC's own rotation application. Native recoil/ammo stay intact.
 */
@Mixin(CannonMountBlockEntity.class)
public abstract class CannonMountBlockEntityMixin implements CbcFireControlMount {
    @Shadow
    protected PitchOrientedContraptionEntity mountedContraption;
    @Shadow
    private boolean running;
    @Shadow
    protected float cannonYaw;
    @Shadow
    protected float cannonPitch;

    @Shadow
    protected abstract void applyRotation();

    @Unique
    private boolean combatwalkers$takeover;
    /**
     * Graceful release in progress: the mount is still in takeover, slewing
     * back toward its assembly default pose, and clears takeover itself once
     * it arrives. Native control resumes only after that.
     */
    @Unique
    private boolean combatwalkers$returningToDefault;
    @Unique
    private float combatwalkers$targetYaw;
    @Unique
    private float combatwalkers$targetPitchEntity;
    @Unique
    private float combatwalkers$maxYawStep = 4.0F;
    @Unique
    private float combatwalkers$maxPitchStep = 3.0F;
    /**
     * Transient shell-recovery sink for CBC's autocannon {@code getSpentItem}
     * redirect. Armed only around one station-controlled shot and cleared in
     * {@code finally}; never written to NBT and never sent to clients.
     */
    @Unique
    @Nullable
    private CbcShellRecovery.CbcShellSink combatwalkers$shellSink;

    @Override
    public boolean cbw$isRunning() {
        return running;
    }

    @Override
    public void cbw$setFireControlTakeover(boolean active) {
        CannonMountBlockEntity self = (CannonMountBlockEntity) (Object) this;
        if (active) {
            // Re-acquiring during a graceful return cancels the return and
            // keeps the same takeover; aim targets are re-seeded from the
            // current pose if takeover was not active.
            boolean wasReturning = combatwalkers$returningToDefault;
            combatwalkers$returningToDefault = false;
            if (combatwalkers$takeover && !wasReturning) {
                return;
            }
            if (!combatwalkers$takeover) {
                combatwalkers$takeover = true;
                combatwalkers$targetYaw = cannonYaw;
                combatwalkers$targetPitchEntity = cannonPitch * combatwalkers$nativePitchSign();
            }
            self.sendData();
            return;
        }
        // A graceful return owns the end of takeover; destructive paths that
        // force an immediate release (mount removed/disassembled/read) reset
        // the returning flag themselves.
        if (combatwalkers$returningToDefault) {
            return;
        }
        // Releasing control must never leave a shell sink armed.
        combatwalkers$shellSink = null;
        if (!combatwalkers$takeover) {
            return;
        }
        combatwalkers$takeover = false;
        self.sendData();
    }

    @Override
    public void cbw$releaseWithReturnToDefaultPose() {
        CannonMountBlockEntity self = (CannonMountBlockEntity) (Object) this;
        if (!combatwalkers$takeover) {
            return;
        }
        combatwalkers$shellSink = null;
        boolean canSlew = running && mountedContraption != null && mountedContraption.isAlive()
                && mountedContraption.getInitialOrientation().getAxis().isHorizontal();
        if (!canSlew) {
            // No live horizontal actuator to slew: fixed/vertical mounts and
            // mounts without a live cannon have no park pose to reach.
            combatwalkers$returningToDefault = false;
            combatwalkers$takeover = false;
            self.sendData();
            return;
        }
        // Same values CBC's own resetContraptionToOffset() writes.
        combatwalkers$targetYaw = self.getContraptionDirection().toYRot();
        combatwalkers$targetPitchEntity = 0.0F;
        combatwalkers$maxYawStep = 4.0F;
        combatwalkers$maxPitchStep = 3.0F;
        combatwalkers$returningToDefault = true;
        if (cbw$isAtDefaultPose()) {
            combatwalkers$returningToDefault = false;
            combatwalkers$takeover = false;
            self.sendData();
        }
    }

    @Override
    public boolean cbw$isFireControlTakeover() {
        return combatwalkers$takeover;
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
    public void cbw$aimControlledCannon(Vec3 worldTarget, float maxYawStepDegrees, float maxPitchStepDegrees) {
        Vec3 target = combatwalkers$toMountLocal(worldTarget);
        if (mountedContraption == null || target == null) {
            return;
        }
        Vec3 pivot = mountedContraption.position();
        double dx = target.x - pivot.x;
        double dy = target.y - pivot.y;
        double dz = target.z - pivot.z;
        double horizontal = Math.sqrt(dx * dx + dz * dz);
        if (horizontal < 1.0E-5D && Math.abs(dy) < 1.0E-5D) {
            return;
        }
        combatwalkers$targetYaw = Mth.wrapDegrees((float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0D));
        combatwalkers$targetPitchEntity = Mth.clamp(
                (float) -Math.toDegrees(Math.atan2(dy, horizontal)), -90.0F, 90.0F);
        combatwalkers$maxYawStep = Math.max(0.01F, maxYawStepDegrees);
        combatwalkers$maxPitchStep = Math.max(0.01F, maxPitchStepDegrees);
    }

    @Override
    public float cbw$controlledAimErrorDegrees(Vec3 worldTarget) {
        Vec3 target = combatwalkers$toMountLocal(worldTarget);
        if (mountedContraption == null || target == null) {
            return 180.0F;
        }
        Vec3 origin = mountedContraption.position();
        Vec3 desired = target.subtract(origin);
        if (desired.lengthSqr() < 1.0E-8D) {
            return 180.0F;
        }
        float entityYaw = (float) Math.toRadians(cannonYaw);
        float entityPitch = (float) Math.toRadians(cannonPitch * combatwalkers$nativePitchSign());
        Vec3 current = new Vec3(-Mth.sin(entityYaw) * Mth.cos(entityPitch), -Mth.sin(entityPitch),
                Mth.cos(entityYaw) * Mth.cos(entityPitch));
        double dot = Mth.clamp(current.dot(desired.normalize()), -1.0D, 1.0D);
        return (float) Math.toDegrees(Math.acos(dot));
    }

    @Override
    public boolean cbw$fireAuthorizedShot() {
        if (!combatwalkers$takeover || !running || mountedContraption == null || !mountedContraption.isAlive()) {
            return false;
        }
        if (!(mountedContraption.level() instanceof ServerLevel server)) {
            return false;
        }
        if (!(mountedContraption.getContraption() instanceof AbstractMountedCannonContraption cannon)) {
            return false;
        }
        // Calling native fireShot directly deliberately bypasses only the
        // player/native-auto gate installed on those entry points. CBC still
        // checks ammunition, breech state, cooldown and applies recoil/failure.
        cannon.fireShot(server, mountedContraption);
        return true;
    }

    @Override
    public void cbw$returnToDefaultPose(float maxYawStepDegrees, float maxPitchStepDegrees) {
        CannonMountBlockEntity self = (CannonMountBlockEntity) (Object) this;
        // Same values CBC's own resetContraptionToOffset() writes: pitch 0 and
        // yaw equal to the contraption's assembly direction. Plot-local angles.
        combatwalkers$targetYaw = self.getContraptionDirection().toYRot();
        combatwalkers$targetPitchEntity = 0.0F;
        combatwalkers$maxYawStep = Math.max(0.01F, maxYawStepDegrees);
        combatwalkers$maxPitchStep = Math.max(0.01F, maxPitchStepDegrees);
    }

    @Override
    public void cbw$holdCurrentAim() {
        combatwalkers$targetYaw = cannonYaw;
        combatwalkers$targetPitchEntity = cannonPitch * combatwalkers$nativePitchSign();
    }

    @Override
    public boolean cbw$isAtDefaultPose() {
        CannonMountBlockEntity self = (CannonMountBlockEntity) (Object) this;
        float defaultYaw = self.getContraptionDirection().toYRot();
        return Math.abs(Mth.wrapDegrees(cannonYaw - defaultYaw)) < 1.0E-3F
                && Math.abs(cannonPitch) < 1.0E-3F;
    }

    @Override
    @Nullable
    public CbcMuzzlePose cbw$muzzleWorldPose() {
        if (!running || mountedContraption == null || !mountedContraption.isAlive()) {
            return null;
        }
        if (!(mountedContraption.getContraption() instanceof AbstractMountedCannonContraption cannon)) {
            return null;
        }
        return CbcMuzzleSampler.sample(mountedContraption, cannon);
    }

    @Override
    @Nullable
    public CbcBreechState cbw$breechState() {
        if (!running || mountedContraption == null || !mountedContraption.isAlive()) {
            return null;
        }
        if (!(mountedContraption.getContraption() instanceof MountedAutocannonContraption cannon)) {
            return null;
        }
        BlockPos startPos = cannon.getStartPos();
        if (startPos == null) {
            return null;
        }
        if (!(cannon.presentBlockEntities.get(startPos) instanceof AbstractAutocannonBreechBlockEntity breech)) {
            return null;
        }
        // Read-only public getters only; extractNextInput() is never called here.
        Deque<ItemStack> input = breech.getInputBuffer();
        int queued = 0;
        ItemStack firstInput = ItemStack.EMPTY;
        if (input != null) {
            for (ItemStack stack : input) {
                if (stack != null && !stack.isEmpty()) {
                    queued++;
                    if (firstInput.isEmpty()) {
                        firstInput = stack;
                    }
                }
            }
        }
        ItemStack magazine = breech.getMagazine();
        // CBC's extractNextInput() consumes the input queue first and only
        // then polls the magazine container. Mirror that order read-only:
        // an ammo-container magazine is unwrapped on a throwaway copy.
        ItemStack magazineRound = magazine == null || magazine.isEmpty()
                ? ItemStack.EMPTY : CbcRoundBallistics.currentRound(magazine);
        boolean hasMagazineRound = !magazineRound.isEmpty();
        ItemStack chambered = !firstInput.isEmpty() ? firstInput.copyWithCount(1) : magazineRound;
        ResourceLocation roundId = chambered == null || chambered.isEmpty()
                ? null : BuiltInRegistries.ITEM.getKey(chambered.getItem());
        return new CbcBreechState(breech.canFire(), breech.getFireRate(), breech.getActualFireRate(),
                queued, hasMagazineRound, roundId,
                chambered == null || chambered.isEmpty() ? ItemStack.EMPTY : chambered.copyWithCount(1));
    }

    @Inject(method = "onRedstoneUpdate", at = @At("HEAD"), cancellable = true)
    private void combatwalkers$ignoreRedstone(boolean assembly, boolean wasAssembly, boolean fire,
                                              boolean wasFire, int power, CallbackInfo ci) {
        if (combatwalkers$takeover) {
            ci.cancel();
        }
    }

    @Inject(method = "onRedstoneUpdate", at = @At("RETURN"))
    private void combatwalkers$afterRedstoneUpdate(boolean assembly, boolean wasAssembly, boolean fire,
                                                   boolean wasFire, int power, CallbackInfo ci) {
        CbcCannonMountRegistry.refresh((CannonMountBlockEntity) (Object) this);
    }

    @Inject(method = "attach", at = @At("RETURN"))
    private void combatwalkers$afterAttach(PitchOrientedContraptionEntity entity, CallbackInfo ci) {
        CbcCannonMountRegistry.refresh((CannonMountBlockEntity) (Object) this);
    }

    @Inject(method = "disassemble", at = @At("RETURN"))
    private void combatwalkers$afterDisassemble(CallbackInfo ci) {
        combatwalkers$shellSink = null;
        combatwalkers$takeover = false;
        combatwalkers$returningToDefault = false;
        CannonMountBlockEntity self = (CannonMountBlockEntity) (Object) this;
        CbcCannonMountRegistry.refresh(self);
        // Disassembling (wrench or block removal) destroys the mounted cannon;
        // its saved binding and filters must not reappear on a later cannon
        // built at the same mount position.
        combatwalkers$clearCannonConfig(self);
    }

    @Inject(method = "remove", at = @At("RETURN"))
    private void combatwalkers$afterRemove(CallbackInfo ci) {
        combatwalkers$shellSink = null;
        combatwalkers$takeover = false;
        combatwalkers$returningToDefault = false;
        CannonMountBlockEntity self = (CannonMountBlockEntity) (Object) this;
        CbcCannonMountRegistry.refresh(self);
        CbcMountProxyRegistry.onMountRemoved(self);
        combatwalkers$clearCannonConfig(self);
    }

    private static void combatwalkers$clearCannonConfig(CannonMountBlockEntity mount) {
        if (mount.getLevel() != null && !mount.getLevel().isClientSide) {
            WalkerWeaponConfigCleanup.clearCannonAt(mount.getLevel(), mount.getBlockPos());
        }
    }

    @Inject(method = "read", at = @At("RETURN"))
    private void combatwalkers$afterRead(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket,
                                         CallbackInfo ci) {
        // Takeover is a purely runtime lease. Never restore it from a save or
        // a synchronisation packet, including old saves that still contain a
        // legacy CombatWalkersFireControl marker.
        combatwalkers$shellSink = null;
        combatwalkers$takeover = false;
        combatwalkers$returningToDefault = false;
        combatwalkers$targetYaw = cannonYaw;
        combatwalkers$targetPitchEntity = cannonPitch * combatwalkers$nativePitchSign();
        CbcCannonMountRegistry.refresh((CannonMountBlockEntity) (Object) this);
    }

    @Redirect(method = "tick", at = @At(value = "INVOKE",
            target = "Lrbasamoyai/createbigcannons/cannon_control/cannon_mount/CannonMountInterfaceBlockEntity;getSpeed()F"))
    private float combatwalkers$ignoreNativeShaftInput(CannonMountInterfaceBlockEntity iface) {
        return combatwalkers$takeover ? 0.0F : iface.getSpeed();
    }

    @Redirect(method = {"getYawOffset", "getPitchOffset"}, at = @At(value = "INVOKE",
            target = "Lrbasamoyai/createbigcannons/cannon_control/cannon_mount/CannonMountInterfaceBlockEntity;getSpeed()F"))
    private float combatwalkers$ignoreShaftForDisplay(CannonMountInterfaceBlockEntity iface) {
        return combatwalkers$takeover ? 0.0F : iface.getSpeed();
    }

    @Inject(method = "tick", at = @At("TAIL"))
    private void combatwalkers$applyPoweredAim(CallbackInfo ci) {
        CannonMountBlockEntity self = (CannonMountBlockEntity) (Object) this;
        if (running && (mountedContraption == null || !mountedContraption.isAlive())) {
            combatwalkers$takeover = false;
            combatwalkers$returningToDefault = false;
            combatwalkers$shellSink = null;
            CbcCannonMountRegistry.refresh(self);
            return;
        }
        if (!combatwalkers$takeover || self.getLevel() == null || self.getLevel().isClientSide
                || !running || mountedContraption == null || !mountedContraption.isAlive()) {
            return;
        }
        if (!mountedContraption.getInitialOrientation().getAxis().isHorizontal()) {
            return; // first prototype supports horizontal barrel mounts
        }
        float oldYaw = cannonYaw;
        float oldPitch = cannonPitch;
        float yawDelta = Mth.clamp(Mth.wrapDegrees(combatwalkers$targetYaw - cannonYaw),
                -combatwalkers$maxYawStep, combatwalkers$maxYawStep);
        float targetInternalPitch = Mth.clamp(combatwalkers$targetPitchEntity / combatwalkers$nativePitchSign(),
                -mountedContraption.maximumDepression(), mountedContraption.maximumElevation());
        float pitchDelta = Mth.clamp(targetInternalPitch - cannonPitch,
                -combatwalkers$maxPitchStep, combatwalkers$maxPitchStep);
        cannonYaw = Mth.wrapDegrees(cannonYaw + yawDelta);
        cannonPitch = Mth.clamp(cannonPitch + pitchDelta,
                -mountedContraption.maximumDepression(), mountedContraption.maximumElevation());
        applyRotation();
        if (Math.abs(oldYaw - cannonYaw) > 1.0E-5F || Math.abs(oldPitch - cannonPitch) > 1.0E-5F) {
            self.sendData();
        }
        if (combatwalkers$returningToDefault && cbw$isAtDefaultPose()) {
            // Parked at the assembly default pose: hand the mount back to
            // CBC's native controls by clearing takeover.
            combatwalkers$returningToDefault = false;
            combatwalkers$takeover = false;
            combatwalkers$shellSink = null;
            self.sendData();
        }
    }

    @Unique
    private float combatwalkers$nativePitchSign() {
        if (mountedContraption == null) {
            return 1.0F;
        }
        var direction = mountedContraption.getInitialOrientation();
        boolean positive = direction.getAxisDirection() == net.minecraft.core.Direction.AxisDirection.POSITIVE;
        boolean xAxis = direction.getAxis() == net.minecraft.core.Direction.Axis.X;
        return positive == xAxis ? 1.0F : -1.0F;
    }

    /**
     * Pilot crosshair targets are logical world positions while CBC's mounted
     * contraption position and yaw/pitch live in its Sable plot frame. Convert
     * the target into that frame before deriving local aim angles; in a normal
     * level without a sub-level this is the identity transform.
     */
    @Unique
    private Vec3 combatwalkers$toMountLocal(@Nullable Vec3 worldTarget) {
        if (worldTarget == null) {
            return null;
        }
        SubLevel sub = mountedContraption == null ? null : Sable.HELPER.getContaining(mountedContraption);
        if (sub == null || sub.isRemoved()) {
            CannonMountBlockEntity self = (CannonMountBlockEntity) (Object) this;
            sub = Sable.HELPER.getContaining(self);
        }
        if (sub == null || sub.isRemoved()) {
            return worldTarget;
        }
        return sub.logicalPose().transformPositionInverse(worldTarget);
    }
}
