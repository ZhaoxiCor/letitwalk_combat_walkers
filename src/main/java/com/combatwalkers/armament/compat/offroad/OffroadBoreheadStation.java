package com.combatwalkers.armament.compat.offroad;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.armament.contract.ActivationMode;
import com.combatwalkers.armament.contract.ExecutionResult;
import com.combatwalkers.armament.contract.StationDescriptor;
import com.combatwalkers.armament.contract.StationId;
import com.combatwalkers.armament.contract.StationTickContext;
import com.combatwalkers.armament.contract.TriggerGroup;
import com.combatwalkers.armament.contract.TriggerIntent;
import com.combatwalkers.armament.contract.WeaponStation;
import com.combatwalkers.content.WalkerMiningHand;
import com.combatwalkers.content.WalkerWeaponSystem;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import net.minecraft.core.BlockPos;

/**
 * Hand tool station backed by Offroad's borehead bearing and rock cutting
 * wheels. It shares trigger, aim intent and safety with firearms but consumes
 * no ammunition and runs as a continuous powered tool.
 */
public final class OffroadBoreheadStation implements WeaponStation {
    private final BlockPos handPos;
    private final StationDescriptor descriptor;

    public OffroadBoreheadStation(int handSide, BlockPos handPos) {
        this.handPos = handPos.immutable();
        this.descriptor = new StationDescriptor(
                StationId.hand(handSide),
                ModRegistry.id("offroad_borehead_tool"),
                handSide == WalkerWeaponSystem.HAND_RIGHT ? TriggerGroup.SECONDARY : TriggerGroup.PRIMARY,
                ActivationMode.HOLD,
                false,
                false);
    }

    @Override
    public StationDescriptor descriptor() {
        return descriptor;
    }

    @Override
    public boolean hasSameAdapterIdentity(WeaponStation candidate) {
        return candidate instanceof OffroadBoreheadStation other && handPos.equals(other.handPos)
                && WeaponStation.super.hasSameAdapterIdentity(other);
    }

    @Override
    public ExecutionResult tick(StationTickContext context, TriggerIntent trigger) {
        return WalkerMiningHand.tickHand(context, trigger, handPos);
    }

    @Override
    public void onDetached(WalkerCoreBlockEntity core) {
        WalkerMiningHand.clearRuntime(core, handPos);
    }
}
