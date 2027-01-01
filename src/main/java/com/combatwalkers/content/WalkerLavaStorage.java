package com.combatwalkers.content;

import com.simibubi.create.content.fluids.tank.CreativeFluidTankBlockEntity.CreativeSmartFluidTank;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;

import java.util.Set;

/** A single server-side reading in mB. No live capabilities are retained between scans. */
public record WalkerLavaStorage(long amountMb, long capacityMb, boolean infinite) {
    public static final WalkerLavaStorage NONE = new WalkerLavaStorage(0, 0, false);
    public static final WalkerLavaStorage INFINITE = new WalkerLavaStorage(0, 0, true);

    public static WalkerLavaStorage measure(Set<IFluidHandler> tanks) {
        long amount = 0;
        long capacity = 0;
        FluidStack lava = new FluidStack(Fluids.LAVA, 1);
        for (IFluidHandler tank : tanks) {
            for (int i = 0; i < tank.getTanks(); i++) {
                FluidStack stored = tank.getFluidInTank(i);
                if (tank instanceof CreativeSmartFluidTank) {
                    // An unset creative tank can void incoming lava, but cannot store or supply it.
                    if (!stored.isEmpty() && stored.is(Fluids.LAVA)) return INFINITE;
                    continue;
                }
                if (stored.isEmpty()) {
                    if (!tank.isFluidValid(i, lava)) continue;
                } else {
                    if (!stored.is(Fluids.LAVA)) continue;
                    amount += stored.getAmount();
                }
                capacity += tank.getTankCapacity(i);
            }
        }
        return new WalkerLavaStorage(amount, capacity, false);
    }
}
