package com.combatwalkers.armament.compat.offroad;

import com.combatwalkers.armament.contract.WeaponStation;
import com.combatwalkers.armament.station.HandStationDiscoveryContext;
import com.combatwalkers.armament.station.HandStationFactory;
import com.combatwalkers.content.WalkerMiningRules;
import org.jetbrains.annotations.Nullable;

/**
 * Recognizes the existing powered bore mining hand: an Offroad borehead
 * bearing fitted at the arm tip. Rock cutting wheels are counted when the tool
 * ticks, preserving the rule that a bearing without wheels cannot excavate.
 */
public final class OffroadBoreheadStationFactory implements HandStationFactory {
    @Override
    @Nullable
    public WeaponStation create(HandStationDiscoveryContext context) {
        if (!WalkerMiningRules.isBorehead(context.level().getBlockState(context.handPos()))) {
            return null;
        }
        return new OffroadBoreheadStation(context.handSide(), context.handPos());
    }
}
