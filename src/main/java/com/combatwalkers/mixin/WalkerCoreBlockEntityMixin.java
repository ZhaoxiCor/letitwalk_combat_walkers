package com.combatwalkers.mixin;

import com.combatwalkers.armament.contract.ArmamentReadout;
import com.combatwalkers.armament.contract.TriggerGroup;
import com.combatwalkers.armament.runtime.ArmamentCoordinator;
import com.combatwalkers.content.CombatWalkerAccess;
import com.combatwalkers.content.CombatWalkerCoreItem;
import com.combatwalkers.content.CombatWalkerEnergyProxyBlockEntity;
import com.combatwalkers.content.CombatWalkerGear;
import com.combatwalkers.content.CombatWalkerHitboxManager;
import com.combatwalkers.content.CombatWalkerProtection;
import com.combatwalkers.content.CombatWalkerState;
import com.combatwalkers.content.ChairInputAccess;
import com.combatwalkers.content.JetAssistFlags;
import com.combatwalkers.content.WalkerDamageReduction;
import com.combatwalkers.content.WalkerPoseAccess;
import com.combatwalkers.content.WalkerEquipmentState;
import com.combatwalkers.content.WalkerHealthEquipmentRuntime;
import com.combatwalkers.content.WalkerMinerRuntime;
import com.combatwalkers.content.WalkerWeaponState;
import com.combatwalkers.firecontrol.model.AssistAimState;
import com.combatwalkers.firecontrol.model.PilotAimInput;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import dev.letitwalk.walker.LegRuntime;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Allows the control chair's direct pilot input (WalkerControlPayload -> receiveInput)
 * to coexist with analog input from redstone blocks such as walker_redstone_proxy
 * (receiveAnalog -> receiveInput). Both sources keep separate short-lived overlays;
 * effective keys/drive/turn are merged instead of last-writer-wins.
 */
@Mixin(WalkerCoreBlockEntity.class)
public abstract class WalkerCoreBlockEntityMixin implements WalkerPoseAccess, CombatWalkerAccess, ChairInputAccess {
    @Unique
    private static final String CBW_TORSO_HEIGHT_STABILIZED_TAG = "cbwTorsoHeightStabilized";
    @Unique
    private static final String CBW_REMEMBER_WALK_KEYS_TAG = "cbwRememberWalkKeys";
    @Unique
    private static final String CBW_COMBAT_STATE_TAG = "cbwCombatState";
    @Unique
    private static final String CBW_WEAPON_STATE_TAG = "cbwWeaponState";
    @Unique
    private static final String CBW_INSTALLED_CORE_TAG = "cbwInstalledCore";
    @Unique
    private static final String CBW_EQUIPMENT_STATE_TAG = "cbwEquipmentState";
    @Unique
    private CombatWalkerState cbw$combatState;
    @Unique
    private WalkerWeaponState cbw$weaponState;
    @Unique
    private ItemStack cbw$installedCore = ItemStack.EMPTY;
    @Unique
    private WalkerEquipmentState cbw$equipmentState;
    @Unique
    private int cbw$combatSyncTicks;
    @Unique
    @Nullable
    private Vec3 cbw$aimTarget;
    @Unique
    private long cbw$aimTime = Long.MIN_VALUE;
    // Transient unified pilot trigger input (PLAN 4.4): 10-bit mask, receive
    // time, explicit-reset revision and armament display snapshot. None of
    // these are persisted; a read resets them so a saved game never restores
    // an auto-fire latch.
    @Unique
    private int cbw$pilotTriggerMask;
    @Unique
    private long cbw$pilotTriggerTime = Long.MIN_VALUE;
    @Unique
    private int cbw$triggerResetRevision;
    @Unique
    @Nullable
    private ArmamentReadout cbw$armamentReadout;
    @Unique
    private boolean cbw$fireControlArmed;
    @Unique
    private boolean cbw$assistAimEnabled;
    @Unique
    @Nullable
    private Vec3 cbw$pilotAimOrigin;
    @Unique
    @Nullable
    private Vec3 cbw$pilotAimDirection;
    @Unique
    @Nullable
    private UUID cbw$pilotAimPlayer;
    @Unique
    private long cbw$pilotAimTime = Long.MIN_VALUE;
    @Unique
    @Nullable
    private AssistAimState cbw$assistAimState;
    @Unique
    @Nullable
    private Player cbw$authenticatedPilot;
    @Unique
    private long cbw$authenticatedPilotTime = Long.MIN_VALUE;
    @Unique
    private boolean cbw$torsoHeightStabilized = true;
    @Unique
    private boolean cbw$rememberWalkKeys;
    @Unique
    private boolean cbw$rememberedChairWalk;
    @Unique
    private boolean cbw$prevDashKeyHeld;
    @Unique
    private double cbw$prevDashCharge;
    @Unique
    private long cbw$prevDashReadyAt;
    @Unique
    private double cbw$armWaveBlendPos = 0.0;
    @Unique
    private double cbw$armWaveBlendNeg = 0.0;
    @Unique
    private double cbw$armWavePos = 0.0;
    @Unique
    private double cbw$armWaveNeg = 0.0;
    @Unique
    private static final int CBW_GEAR_BITS = 7 << 8;
    @Unique
    private static final int CBW_LATCH_BIT = 524288;
    // Left/right changes from steering to drive only in crab mode.
    @Unique
    private static final int CBW_DRIVE_KEYS = 0x03;
    @Unique
    private static final int CBW_TURN_KEYS = 0x0C;
    @Unique
    private static final int CBW_CRAB_BIT = 1 << 18;
    @Unique
    private static final int CBW_LATCH_MASK = 263951;
    @Unique
    private static final long CBW_TIMEOUT = 10L;

    @Shadow
    public int input;
    @Shadow
    public long lastInputTime;
    @Shadow
    public int latchedInput;
    @Shadow
    public double analogDrive;
    @Shadow
    public double analogTurn;

    @Unique
    private int cbw$directKeys;
    @Unique
    private long cbw$directTime;
    @Unique
    private boolean cbw$directActive;
    @Unique
    private int cbw$analogKeys;
    @Unique
    private long cbw$analogTime;
    @Unique
    private boolean cbw$analogActive;
    @Unique
    private double cbw$analogDrive;
    @Unique
    private double cbw$analogTurn;
    @Unique
    private int cbw$analogLatchedInput;
    @Unique
    private boolean cbw$inAnalogCall;

    @Inject(method = "receiveAnalog", at = @At("HEAD"))
    private void cbw$beforeAnalog(int keys, double drive, double turn, long time, CallbackInfo ci) {
        cbw$inAnalogCall = true;
    }

    @Inject(method = "receiveAnalog", at = @At("RETURN"))
    private void cbw$afterAnalog(int keys, double drive, double turn, long time, CallbackInfo ci) {
        cbw$inAnalogCall = false;
        // At RETURN the upstream implementation has clamped both axes.
        cbw$analogDrive = Double.isFinite(analogDrive) ? analogDrive : 0.0;
        cbw$analogTurn = Double.isFinite(analogTurn) ? analogTurn : 0.0;
        cbw$applyMerged(time);
    }

    @Inject(method = "receiveInput", at = @At("HEAD"), cancellable = true)
    private void cbw$receiveInput(int keys, long time, CallbackInfo ci) {
        boolean latched = (keys & CBW_LATCH_BIT) != 0;
        int effective = cbw$clampRequestedGear(latched ? keys & CBW_LATCH_MASK : keys);
        latchedInput = latched ? effective : 0;
        if (cbw$inAnalogCall) {
            cbw$analogLatchedInput = latched ? effective : 0;
            cbw$analogKeys = effective;
            cbw$analogTime = time;
            cbw$analogActive = true;
        } else {
            cbw$rememberedChairWalk = false;
            cbw$directKeys = effective;
            cbw$directTime = time;
            cbw$directActive = true;
        }
        cbw$applyMerged(time);
        ci.cancel();
    }

    @Unique
    private void cbw$applyMerged(long now) {
        if (cbw$directActive && now - cbw$directTime > CBW_TIMEOUT) {
            cbw$directActive = false;
            cbw$directKeys = 0;
        }
        if (cbw$analogActive && now - cbw$analogTime > CBW_TIMEOUT) {
            cbw$analogActive = false;
            cbw$analogKeys = 0;
            cbw$analogDrive = 0.0;
            cbw$analogTurn = 0.0;
        }
        if (!cbw$directActive && !cbw$analogActive) {
            input = latchedInput;
            analogDrive = 0.0;
            analogTurn = 0.0;
            return;
        }
        int direct = cbw$directActive ? cbw$directKeys : 0;
        int analog = cbw$analogActive ? cbw$analogKeys : 0;
        int merged = (direct & ~CBW_GEAR_BITS) | (analog & ~CBW_GEAR_BITS);
        int gearBits;
        if ((direct & 0xFF) != 0) {
            gearBits = direct & CBW_GEAR_BITS;
        } else if ((analog & 0xFF) != 0) {
            gearBits = analog & CBW_GEAR_BITS;
        } else if ((direct & CBW_GEAR_BITS) != 0) {
            gearBits = direct & CBW_GEAR_BITS;
        } else {
            gearBits = analog & CBW_GEAR_BITS;
        }
        input = cbw$clampRequestedGear(merged | gearBits);
        boolean crab = (input & CBW_CRAB_BIT) != 0;
        boolean lateral = (direct & CBW_TURN_KEYS) != 0;
        boolean drive = (direct & CBW_DRIVE_KEYS) != 0 || (crab && lateral);
        analogDrive = drive ? 1.0 : cbw$analogActive ? cbw$analogDrive : 0.0;
        analogTurn = !crab && lateral ? 1.0 : cbw$analogActive ? cbw$analogTurn : 0.0;
        lastInputTime = now;
    }

    @Override
    @Unique
    public void onChairDriverLeft(boolean handingOver) {
        // Stock walkers have no combat controller and retain Let It Walk's client preference.
        if (!handingOver && !isCombatWalker()) {
            return;
        }
        if (!handingOver && cbw$rememberWalkKeys && cbw$directActive
                && (latchedInput & (CBW_DRIVE_KEYS | CBW_TURN_KEYS)) != 0 && latchedInput == cbw$directKeys) {
            cbw$rememberedChairWalk = true;
            return;
        }
        cbw$clearChairInput();
    }

    @Unique
    private void cbw$clearChairInput() {
        cbw$rememberedChairWalk = false;
        WalkerCoreBlockEntity self = (WalkerCoreBlockEntity) (Object) this;
        self.receiveLean(0.0D, 0.0D);
        self.receiveLimb(0, 0, 0);
        self.mouseTurn = 0.0D;
        self.mouseTurnRate = 0.0D;
        self.mouseTurnTicks = 0;
        cbw$directActive = false;
        cbw$directKeys = 0;
        cbw$directTime = Long.MIN_VALUE;
        latchedInput = cbw$analogLatchedInput;
        cbw$applyMerged(cbw$currentGameTime());
    }

    @Override
    @Unique
    public boolean isTorsoHeightStabilized() {
        return cbw$torsoHeightStabilized;
    }

    @Override
    @Unique
    public void setTorsoHeightStabilized(boolean value) {
        cbw$torsoHeightStabilized = value;
    }

    @Override
    @Unique
    public boolean isRememberWalkKeysEnabled() {
        return cbw$rememberWalkKeys;
    }

    @Override
    @Unique
    public void setRememberWalkKeys(boolean enabled) {
        cbw$rememberWalkKeys = enabled;
        if (!enabled && cbw$rememberedChairWalk) {
            cbw$clearChairInput();
        }
    }

    @Override
    @Unique
    public double getArmWaveBlend(int side) {
        return side > 0 ? cbw$armWaveBlendPos : cbw$armWaveBlendNeg;
    }

    @Override
    @Unique
    public void setArmWaveBlend(int side, double blend) {
        if (side > 0) {
            cbw$armWaveBlendPos = blend;
        } else {
            cbw$armWaveBlendNeg = blend;
        }
    }

    @Override
    @Unique
    public double getArmWave(int side) {
        return side > 0 ? cbw$armWavePos : cbw$armWaveNeg;
    }

    @Override
    @Unique
    public void setArmWave(int side, double wave) {
        if (side > 0) {
            cbw$armWavePos = wave;
        } else {
            cbw$armWaveNeg = wave;
        }
    }

    @Override
    @Unique
    public boolean isCombatWalker() {
        return cbw$combatState != null;
    }

    @Override
    @Unique
    public CombatWalkerState getCombatWalkerState() {
        return cbw$combatState;
    }

    @Override
    @Unique
    public boolean convertToCombatWalker() {
        if (cbw$combatState != null) {
            return false;
        }
        cbw$combatState = new CombatWalkerState();
        cbw$combatSyncTicks = 0;
        WalkerCoreBlockEntity self = (WalkerCoreBlockEntity) (Object) this;
        cbw$clampStoredGear(self);
        self.syncToClients();
        return true;
    }

    @Unique
    private int cbw$clampRequestedGear(int keys) {
        return cbw$combatState == null
                ? keys
                : CombatWalkerGear.clampRequestedGear(keys, cbw$combatState.maxSpeedGear());
    }

    /**
     * Re-applies an installed core's ceilings to already stored input and the
     * current physical gear, so replacing or removing a core takes effect at once.
     */
    @Unique
    private void cbw$clampStoredGear(WalkerCoreBlockEntity self) {
        if (cbw$combatState == null) {
            return;
        }
        int maxSpeedGear = cbw$combatState.maxSpeedGear();
        self.gear = CombatWalkerGear.clampGearIndex(self.gear, maxSpeedGear);
        self.input = CombatWalkerGear.clampRequestedGear(self.input, maxSpeedGear);
        self.latchedInput = CombatWalkerGear.clampRequestedGear(self.latchedInput, maxSpeedGear);
        cbw$directKeys = CombatWalkerGear.clampRequestedGear(cbw$directKeys, maxSpeedGear);
        cbw$analogKeys = CombatWalkerGear.clampRequestedGear(cbw$analogKeys, maxSpeedGear);
    }

    @Override
    @Unique
    public void setConstructionMode(boolean value) {
        if (cbw$combatState == null || cbw$combatState.isConstructionMode() == value) {
            return;
        }
        WalkerCoreBlockEntity self = (WalkerCoreBlockEntity) (Object) this;
        if (!value) CombatWalkerEnergyProxyBlockEntity.finishConstruction(self, cbw$combatState);
        cbw$combatState.setConstructionMode(value);
        self.syncToClients();
    }

    @Override
    @Unique
    public ItemStack getInstalledCore() {
        return cbw$installedCore.isEmpty() ? ItemStack.EMPTY : cbw$installedCore.copy();
    }

    @Override
    @Unique
    public void setInstalledCore(ItemStack stack) {
        ItemStack normalized = stack.isEmpty() ? ItemStack.EMPTY : stack.copyWithCount(1);
        if (ItemStack.matches(cbw$installedCore, normalized)) {
            return;
        }
        cbw$installedCore = normalized;
        WalkerCoreBlockEntity self = (WalkerCoreBlockEntity) (Object) this;
        if (cbw$combatState != null) {
            if (normalized.isEmpty()) {
                cbw$combatState.resetToControllerDefaults();
                cbw$combatSyncTicks = 0;
            } else if (normalized.getItem() instanceof CombatWalkerCoreItem coreItem) {
                cbw$combatState.installCoreProfile(coreItem.profile());
                cbw$combatSyncTicks = 0;
            }
            cbw$clampStoredGear(self);
        }
        self.setChanged();
        self.syncToClients();
    }

    @Override
    @Nullable
    @Unique
    public WalkerEquipmentState getEquipmentState() {
        return cbw$equipmentState;
    }

    @Override
    @Nullable
    @Unique
    public WalkerEquipmentState getOrCreateEquipmentState() {
        if (cbw$equipmentState == null) {
            cbw$equipmentState = new WalkerEquipmentState();
        }
        return cbw$equipmentState;
    }

    @Override
    @Unique
    public void setAimTarget(@Nullable Vec3 target, long gameTime) {
        cbw$aimTarget = target;
        cbw$aimTime = target == null ? Long.MIN_VALUE : gameTime;
    }

    @Override
    @Nullable
    @Unique
    public WalkerWeaponState getWeaponState() {
        return cbw$weaponState;
    }

    @Override
    @Nullable
    @Unique
    public WalkerWeaponState getOrCreateWeaponState() {
        if (cbw$weaponState == null) {
            cbw$weaponState = new WalkerWeaponState();
        }
        return cbw$weaponState;
    }

    @Override
    @Nullable
    @Unique
    public Vec3 getAimTarget(long gameTime) {
        if (cbw$aimTarget == null || cbw$aimTime == Long.MIN_VALUE || gameTime < cbw$aimTime
                || gameTime - cbw$aimTime > CombatWalkerAccess.AIM_TIMEOUT_TICKS) {
            return null;
        }
        return cbw$aimTarget;
    }

    @Override
    @Unique
    public void clearAimTarget() {
        cbw$aimTarget = null;
        cbw$aimTime = Long.MIN_VALUE;
    }

    @Override
    @Unique
    public void setPilotTriggerMask(int mask, long gameTime) {
        cbw$pilotTriggerMask = mask & CombatWalkerAccess.PILOT_TRIGGER_MASK;
        cbw$pilotTriggerTime = gameTime;
    }

    @Override
    @Unique
    public int pilotTriggerMask(long gameTime) {
        if (!cbw$hasReceivedPilotTrigger() || gameTime < cbw$pilotTriggerTime
                || gameTime - cbw$pilotTriggerTime > CombatWalkerAccess.FIRE_TIMEOUT_TICKS) {
            return 0;
        }
        return cbw$pilotTriggerMask;
    }

    @Override
    @Unique
    public boolean hasFreshPilotTriggerInput(long gameTime) {
        if (!cbw$hasReceivedPilotTrigger()) {
            // Nothing recorded since the last reset/read: neutral zero input.
            return true;
        }
        return gameTime >= cbw$pilotTriggerTime
                && gameTime - cbw$pilotTriggerTime <= CombatWalkerAccess.FIRE_TIMEOUT_TICKS;
    }

    @Unique
    private boolean cbw$hasReceivedPilotTrigger() {
        return cbw$pilotTriggerTime != Long.MIN_VALUE;
    }

    @Unique
    private long cbw$currentGameTime() {
        WalkerCoreBlockEntity self = (WalkerCoreBlockEntity) (Object) this;
        return self.getLevel() != null ? self.getLevel().getGameTime() : Long.MIN_VALUE;
    }

    @Override
    @Unique
    public void clearPilotTriggers() {
        cbw$pilotTriggerMask = 0;
        long now = cbw$currentGameTime();
        // Fresh zero input when the current time is known; otherwise neutral.
        cbw$pilotTriggerTime = now;
        cbw$triggerResetRevision++;
    }

    @Override
    @Unique
    public void resetPilotTriggers() {
        cbw$pilotTriggerMask = 0;
        cbw$pilotTriggerTime = Long.MIN_VALUE;
        cbw$triggerResetRevision++;
    }

    @Override
    @Unique
    public int triggerResetRevision() {
        return cbw$triggerResetRevision;
    }

    @Override
    @Unique
    public void setArmamentReadout(@Nullable ArmamentReadout readout) {
        cbw$armamentReadout = readout;
    }

    @Override
    @Nullable
    @Unique
    public ArmamentReadout getArmamentReadout() {
        return cbw$armamentReadout;
    }

    @Override
    @Unique
    public void clearArmamentReadout() {
        cbw$armamentReadout = null;
    }

    @Override
    @Unique
    public void setFireHeld(boolean left, boolean right, long gameTime) {
        int lowBits = (left ? TriggerGroup.PRIMARY.bit() : 0) | (right ? TriggerGroup.SECONDARY.bit() : 0);
        int keep = ~(TriggerGroup.PRIMARY.bit() | TriggerGroup.SECONDARY.bit());
        cbw$pilotTriggerMask = (cbw$pilotTriggerMask & keep) | lowBits;
        cbw$pilotTriggerTime = gameTime;
    }

    @Override
    @Unique
    public boolean isFireHeld(boolean rightHand, long gameTime) {
        int bit = rightHand ? TriggerGroup.SECONDARY.bit() : TriggerGroup.PRIMARY.bit();
        return (pilotTriggerMask(gameTime) & bit) != 0;
    }

    @Override
    @Unique
    public void clearFireHeld() {
        cbw$pilotTriggerMask = 0;
        cbw$pilotTriggerTime = Long.MIN_VALUE;
        cbw$triggerResetRevision++;
    }

    @Override
    @Unique
    public boolean isFireControlArmed() {
        return cbw$fireControlArmed;
    }

    @Override
    @Unique
    public void setFireControlArmed(boolean armed) {
        cbw$fireControlArmed = armed;
        if (!armed) {
            // Insurance ON: release triggers and drop the crosshair target at once.
            clearFireHeld();
            clearAimTarget();
            clearAssistAim();
            cbw$pilotAimOrigin = null;
            cbw$pilotAimDirection = null;
            cbw$pilotAimPlayer = null;
            cbw$pilotAimTime = Long.MIN_VALUE;
            cbw$authenticatedPilot = null;
            cbw$authenticatedPilotTime = Long.MIN_VALUE;
        }
    }

    @Override
    @Unique
    public boolean isAssistAimEnabled() {
        return cbw$assistAimEnabled;
    }

    @Override
    @Unique
    public void setAssistAimEnabled(boolean enabled) {
        cbw$assistAimEnabled = enabled;
        if (!enabled) {
            clearAssistAim();
        }
    }

    @Override
    @Unique
    public void setPilotAimInput(Vec3 origin, Vec3 direction, @Nullable UUID pilotId, long gameTime) {
        cbw$pilotAimOrigin = origin;
        cbw$pilotAimDirection = direction;
        cbw$pilotAimPlayer = pilotId;
        cbw$pilotAimTime = gameTime;
    }

    @Override
    @Nullable
    @Unique
    public PilotAimInput getPilotAimInput(long gameTime) {
        if (cbw$pilotAimOrigin == null || cbw$pilotAimDirection == null
                || cbw$pilotAimTime == Long.MIN_VALUE || gameTime < cbw$pilotAimTime
                || gameTime - cbw$pilotAimTime > CombatWalkerAccess.AIM_TIMEOUT_TICKS) {
            return null;
        }
        return new PilotAimInput(cbw$pilotAimOrigin, cbw$pilotAimDirection,
                cbw$pilotAimPlayer, cbw$pilotAimTime);
    }

    @Override
    @Unique
    public void setAssistAimState(@Nullable AssistAimState state) {
        cbw$assistAimState = state;
    }

    @Override
    @Nullable
    @Unique
    public AssistAimState getAssistAimState(long gameTime) {
        return cbw$assistAimState != null && cbw$assistAimState.isFresh(gameTime)
                ? cbw$assistAimState : null;
    }

    @Override
    @Unique
    public void clearAssistAim() {
        cbw$assistAimState = null;
    }

    @Override
    @Unique
    public void bindAuthenticatedPilot(@Nullable Player pilot, long gameTime) {
        cbw$authenticatedPilot = pilot;
        cbw$authenticatedPilotTime = pilot == null ? Long.MIN_VALUE : gameTime;
    }

    @Override
    @Nullable
    @Unique
    public Player getAuthenticatedPilot(long gameTime) {
        if (cbw$authenticatedPilot == null || cbw$authenticatedPilotTime == Long.MIN_VALUE
                || gameTime < cbw$authenticatedPilotTime
                || gameTime - cbw$authenticatedPilotTime > CombatWalkerAccess.FIRE_TIMEOUT_TICKS) {
            return null;
        }
        Player pilot = cbw$authenticatedPilot;
        WalkerCoreBlockEntity self = (WalkerCoreBlockEntity) (Object) this;
        return pilot.isRemoved() || !pilot.isAlive() || pilot.isSpectator()
                || pilot.level() != self.getLevel() ? null : pilot;
    }

    @Override
    @Unique
    public boolean damageCombatWalker(float amount, @Nullable DamageSource source) {
        if (cbw$combatState == null || cbw$combatState.isDestroyed() || cbw$combatState.isConstructionMode()) {
            return false;
        }
        if (source != null && CombatWalkerProtection.isImmuneDamage(source)) {
            return false;
        }
        WalkerCoreBlockEntity self = (WalkerCoreBlockEntity) (Object) this;
        WalkerDamageReduction.Multipliers reduction = WalkerDamageReduction.multipliers(self);
        if (!cbw$combatState.hurt(amount, reduction.shield(), reduction.armor())) {
            return false;
        }
        if (cbw$combatState.isDestroyed()) {
            cbw$destroyCombatWalker(self);
        } else {
            self.syncToClients();
        }
        return true;
    }

    @Inject(method = "sable$tick", at = @At("HEAD"))
    private void cbw$captureDashState(ServerSubLevel subLevel, CallbackInfo ci) {
        WalkerCoreBlockEntity self = (WalkerCoreBlockEntity) (Object) this;
        if (cbw$combatState != null && cbw$combatState.isOverheated()) {
            // Drop both input overlays so no pre-cooldown toggle survives a later merge.
            int keep = ~(JetAssistFlags.BOOST | JetAssistFlags.STEER);
            input &= keep;
            cbw$directKeys &= keep;
            cbw$analogKeys &= keep;
        }
        cbw$prevDashKeyHeld = self.dashKeyHeld;
        cbw$prevDashCharge = self.dashCharge;
        cbw$prevDashReadyAt = self.dashReadyAt;
    }

    /**
     * Vanilla calls setRemoved() for block removal and during chunk unload
     * (LevelChunk.clearAllBlockEntities). Release armed stations before the
     * core is invalidated so no CBC mount keeps an exclusive lease without a
     * live owner.
     */
    @Inject(method = "setRemoved", at = @At("HEAD"))
    private void cbw$releaseArmamentOnRemoval(CallbackInfo ci) {
        ArmamentCoordinator.release((WalkerCoreBlockEntity) (Object) this);
        WalkerMinerRuntime.release((WalkerCoreBlockEntity) (Object) this);
        CombatWalkerHitboxManager.remove((WalkerCoreBlockEntity) (Object) this);
    }

    @Inject(method = "invalidate", at = @At("HEAD"))
    private void cbw$releaseArmamentOnInvalidate(CallbackInfo ci) {
        ArmamentCoordinator.release((WalkerCoreBlockEntity) (Object) this);
        WalkerMinerRuntime.release((WalkerCoreBlockEntity) (Object) this);
        CombatWalkerHitboxManager.remove((WalkerCoreBlockEntity) (Object) this);
    }

    @Inject(method = "sable$tick", at = @At("RETURN"))
    private void cbw$tickCombatWalker(ServerSubLevel subLevel, CallbackInfo ci) {
        if (cbw$combatState == null || cbw$combatState.isDestroyed()) {
            CombatWalkerHitboxManager.remove((WalkerCoreBlockEntity) (Object) this);
            return;
        }
        WalkerCoreBlockEntity self = (WalkerCoreBlockEntity) (Object) this;
        double beforeShield = cbw$combatState.shield();
        double beforeArmor = cbw$combatState.armor();
        double beforeHeat = cbw$combatState.heat();
        double beforeCapacitance = cbw$combatState.capacitance();
        cbw$combatState.tickRegen();

        // Gallop = GALLOP key + forward/back while powered and not parked, matching WalkerBrain.
        boolean galloping = false;
        if (!self.parked && !self.legs.isEmpty()) {
            int keys = self.isPowered() ? self.input : self.input & -256;
            int drive = self.jumpCharging ? keys & -144 : keys;
            galloping = (drive & 128) != 0 && (drive & 3) != 0;
        }
        cbw$combatState.tickCapacitorRecharge();
        cbw$combatState.tickHeat(galloping);

        // A successful jet burst updates dashReadyAt during this tick; release uses the
        // charge accumulated before WalkerBrain resets it to zero.
        if (cbw$prevDashKeyHeld && !self.dashKeyHeld && self.dashReadyAt != cbw$prevDashReadyAt) {
            cbw$combatState.addBurstHeat(cbw$prevDashCharge);
        }

        ArmamentCoordinator.tick(self);
        WalkerHealthEquipmentRuntime.tick(self);
        WalkerMinerRuntime.tick(self);

        if (cbw$combatState.shield() != beforeShield || cbw$combatState.armor() != beforeArmor
                || cbw$combatState.heat() != beforeHeat
                || cbw$combatState.capacitance() != beforeCapacitance) {
            self.setChanged();
            if (++cbw$combatSyncTicks >= 20) {
                cbw$combatSyncTicks = 0;
                self.syncToClients();
            }
        }
        CombatWalkerHitboxManager.track(subLevel, self, cbw$combatState);
    }

    @Unique
    private void cbw$destroyCombatWalker(WalkerCoreBlockEntity self) {
        // Destruction removes the physical Sable bodies immediately; release
        // mounted leases before their ticks can disappear with the structure.
        CombatWalkerHitboxManager.remove(self);
        ArmamentCoordinator.release(self);
        WalkerMinerRuntime.release(self);
        self.syncToClients();
        if (self.getLevel() instanceof ServerLevel server) {
            ServerSubLevelContainer container = SubLevelContainer.getContainer(server);
            if (container != null) {
                Set<UUID> bodyIds = new LinkedHashSet<>();
                SubLevel hull = Sable.HELPER.getContaining(server, self.getBlockPos());
                if (hull != null) {
                    bodyIds.add(hull.getUniqueId());
                }
                Iterable<SubLevel> dependencies = self.sable$getLoadingDependencies();
                if (dependencies != null) {
                    for (SubLevel dependency : dependencies) {
                        if (dependency != null) {
                            bodyIds.add(dependency.getUniqueId());
                        }
                    }
                }
                for (LegRuntime leg : self.legs) {
                    if (leg.built != null) {
                        bodyIds.addAll(leg.built.segments);
                    }
                }
                bodyIds.addAll(self.carried.keySet());

                List<ServerSubLevel> bodies = new ArrayList<>();
                for (UUID id : bodyIds) {
                    SubLevel found = container.getSubLevel(id);
                    if (found instanceof ServerSubLevel body && !body.isRemoved()) {
                        bodies.add(body);
                    }
                }
                for (ServerSubLevel body : bodies) {
                    if (container.getSubLevel(body.getUniqueId()) == body && !body.isRemoved()) {
                        container.removeSubLevel(body, SubLevelRemovalReason.REMOVED);
                    }
                }
            }
            server.getServer().getPlayerList().broadcastSystemMessage(
                    Component.translatable("message.letitwalk_combat_walkers.combat_walker_destroyed"), false);
        }
    }

    @Inject(method = "write", at = @At("TAIL"))
    private void cbw$writePoseConfig(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket, CallbackInfo ci) {
        tag.putBoolean(CBW_TORSO_HEIGHT_STABILIZED_TAG, cbw$torsoHeightStabilized);
        tag.putBoolean(CBW_REMEMBER_WALK_KEYS_TAG, cbw$rememberWalkKeys);
        if (cbw$combatState != null) {
            tag.put(CBW_COMBAT_STATE_TAG, cbw$combatState.save(new CompoundTag()));
        } else {
            tag.remove(CBW_COMBAT_STATE_TAG);
        }
        if (cbw$weaponState != null && !cbw$weaponState.isEmpty()) {
            tag.put(CBW_WEAPON_STATE_TAG, cbw$weaponState.save(registries));
        } else {
            tag.remove(CBW_WEAPON_STATE_TAG);
        }
        if (!cbw$installedCore.isEmpty()) {
            tag.put(CBW_INSTALLED_CORE_TAG, cbw$installedCore.save(registries));
        } else {
            tag.remove(CBW_INSTALLED_CORE_TAG);
        }
        if (cbw$equipmentState != null && !cbw$equipmentState.isEmpty()) {
            tag.put(CBW_EQUIPMENT_STATE_TAG, cbw$equipmentState.save(registries));
        } else {
            tag.remove(CBW_EQUIPMENT_STATE_TAG);
        }
    }

    @Inject(method = "read", at = @At("TAIL"))
    private void cbw$readPoseConfig(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket, CallbackInfo ci) {
        // Transient pilot input / readout: never restored from disk or client sync.
        // Advancing the reset revision guarantees a running coordinator drops its
        // tracker (and therefore every toggle latch) after a re-read.
        cbw$pilotTriggerMask = 0;
        cbw$pilotTriggerTime = Long.MIN_VALUE;
        cbw$triggerResetRevision++;
        cbw$armamentReadout = null;
        cbw$authenticatedPilot = null;
        cbw$authenticatedPilotTime = Long.MIN_VALUE;
        cbw$torsoHeightStabilized = !tag.contains(CBW_TORSO_HEIGHT_STABILIZED_TAG)
                || tag.getBoolean(CBW_TORSO_HEIGHT_STABILIZED_TAG);
        cbw$rememberWalkKeys = tag.getBoolean(CBW_REMEMBER_WALK_KEYS_TAG);
        cbw$rememberedChairWalk = false;
        cbw$combatState = tag.contains(CBW_COMBAT_STATE_TAG, 10)
                ? CombatWalkerState.load(tag.getCompound(CBW_COMBAT_STATE_TAG))
                : null;
        cbw$weaponState = tag.contains(CBW_WEAPON_STATE_TAG, 10)
                ? WalkerWeaponState.load(tag.getCompound(CBW_WEAPON_STATE_TAG), registries)
                : null;
        cbw$installedCore = tag.contains(CBW_INSTALLED_CORE_TAG, 10)
                ? ItemStack.parseOptional(registries, tag.getCompound(CBW_INSTALLED_CORE_TAG))
                : ItemStack.EMPTY;
        cbw$equipmentState = tag.contains(CBW_EQUIPMENT_STATE_TAG, 10)
                ? WalkerEquipmentState.load(tag.getCompound(CBW_EQUIPMENT_STATE_TAG), registries)
                : null;
        if (cbw$combatState != null) {
            // Only pre-v3 saves reset to controller defaults and need the core reapplied.
            boolean legacyState = tag.contains(CBW_COMBAT_STATE_TAG, 10)
                    && tag.getCompound(CBW_COMBAT_STATE_TAG).getInt("StatModelVersion")
                    < CombatWalkerState.CAPACITY_ONLY_CORES_VERSION;
            if (legacyState && !cbw$installedCore.isEmpty()
                    && cbw$installedCore.getItem() instanceof CombatWalkerCoreItem coreItem) {
                cbw$combatState.installCoreProfile(coreItem.profile());
            }
            cbw$clampStoredGear((WalkerCoreBlockEntity) (Object) this);
        }
        cbw$combatSyncTicks = 0;
    }
}
