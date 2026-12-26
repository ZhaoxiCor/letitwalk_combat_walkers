package com.combatwalkers.armament.own;

import com.combatwalkers.armament.contract.WeaponStation;
import com.combatwalkers.armament.station.HandStationDiscoveryContext;
import com.combatwalkers.armament.station.HandStationFactory;
import com.combatwalkers.content.WalkerFirearm;
import org.jetbrains.annotations.Nullable;

/**
 * Recognizes self-made item firearms carried by a walker hand. It intentionally
 * tests the firearm contract, not concrete SMG/autocannon classes.
 */
public final class TrainingFirearmStationFactory implements HandStationFactory {
    @Override
    @Nullable
    public WeaponStation create(HandStationDiscoveryContext context) {
        if (!(context.weaponState().weapon(context.handPos()).getItem() instanceof WalkerFirearm)) {
            return null;
        }
        return new TrainingFirearmStation(context.handSide(), context.handPos(), context.weaponState());
    }
}
