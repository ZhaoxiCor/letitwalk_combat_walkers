package com.combatwalkers.gametest;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.content.CombatWalkerEnergyProxyBlock;
import com.combatwalkers.content.CombatWalkerEnergyProxyBlockEntity;
import com.combatwalkers.content.CombatWalkerEnergyProxyItem;
import com.combatwalkers.content.CombatWalkerState;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.fluids.capability.templates.FluidTank;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;

@GameTestHolder(ModRegistry.MOD_ID)
@PrefixGameTestTemplate(false)
public final class CombatWalkerEnergyProxyGameTests {
    private static final double EPS = 1.0E-6D;

    private CombatWalkerEnergyProxyGameTests() {
    }

    @GameTest(template = "chair_test", batch = "energy_proxy")
    public static void energyProxyRegistersAndPlaces(GameTestHelper h) {
        if (!(ModRegistry.COMBAT_WALKER_ENERGY_PROXY.get() instanceof CombatWalkerEnergyProxyBlock)) {
            h.fail("energy proxy block type mismatch");
            return;
        }
        if (!(ModRegistry.COMBAT_WALKER_ENERGY_PROXY_ITEM.get() instanceof CombatWalkerEnergyProxyItem)) {
            h.fail("energy proxy item type mismatch");
            return;
        }
        if (ModRegistry.COMBAT_WALKER_ENERGY_PROXY_BE.get() == null) {
            h.fail("energy proxy block entity type missing");
            return;
        }
        ServerLevel level = h.getLevel();
        BlockPos pos = h.absolutePos(new BlockPos(1, 1, 1));
        level.setBlockAndUpdate(pos, ModRegistry.COMBAT_WALKER_ENERGY_PROXY.get().defaultBlockState());
        if (!(level.getBlockEntity(pos) instanceof CombatWalkerEnergyProxyBlockEntity)) {
            h.fail("energy proxy block entity missing after placement");
            return;
        }
        h.succeed();
    }

    @GameTest(template = "chair_test", batch = "energy_proxy")
    public static void energyProxyIdleConsumesNoFluid(GameTestHelper h) {
        CombatWalkerState state = new CombatWalkerState();
        FluidTank lavaTank = tank(Fluids.LAVA, 1000);
        FluidTank waterTank = tank(Fluids.WATER, 1000);
        List<IFluidHandler> handlers = List.of(lavaTank, waterTank);

        // Fresh walker: capacitor full and no heat, so neither fluid may be drawn.
        for (long t = 0; t < 20; t++) {
            CombatWalkerEnergyProxyBlockEntity.supplyFromFluidHandlers(state, handlers, t);
            if (state.hasPendingLavaBoost(t) || state.hasPendingWaterBoost(t)) {
                h.fail("fresh walker must not receive any boost offer at tick " + t);
                return;
            }
        }
        if (lavaTank.getFluidAmount() != 1000 || waterTank.getFluidAmount() != 1000) {
            h.fail("idle proxy consumed fluid: lava=" + lavaTank.getFluidAmount()
                    + " water=" + waterTank.getFluidAmount());
            return;
        }
        if (state.needsCapacitorCharge() || state.hasHeatToDissipate()) {
            h.fail("fresh walker should report full capacitor and zero heat");
            return;
        }
        h.succeed();
    }

    @GameTest(template = "chair_test", batch = "energy_proxy")
    public static void energyProxyLavaBoostsCapacitorRecharge(GameTestHelper h) {
        CombatWalkerState state = new CombatWalkerState();
        state.addCapacitance(-5.0D);
        checkStat(h, "drained capacitance", state.capacitance(), 5.0D);
        FluidTank lavaTank = tank(Fluids.LAVA, 1000);
        FluidTank waterTank = tank(Fluids.WATER, 1000);
        List<IFluidHandler> handlers = List.of(lavaTank, waterTank);

        // One full second of boosted ticks: 20 mB of lava, +1.0 capacitance.
        for (long t = 0; t < CombatWalkerState.TICKS_PER_SECOND; t++) {
            CombatWalkerEnergyProxyBlockEntity.supplyFromFluidHandlers(state, handlers, t);
            boolean lavaSupplied = state.consumeLavaBoost(t);
            if (!lavaSupplied) {
                h.fail("lava boost offer missing at tick " + t);
                return;
            }
            state.tickCapacitorRecharge(lavaSupplied);
        }
        checkStat(h, "capacitance after 1s lava boost", state.capacitance(), 6.0D);
        if (lavaTank.getFluidAmount() != 980) {
            h.fail("expected 20 mB lava consumed, left " + lavaTank.getFluidAmount());
            return;
        }
        if (waterTank.getFluidAmount() != 1000) {
            h.fail("water must stay untouched without heat, left " + waterTank.getFluidAmount());
            return;
        }

        // One full second without supply: default recharge is only +0.1.
        for (int i = 0; i < CombatWalkerState.TICKS_PER_SECOND; i++) {
            boolean lavaSupplied = state.consumeLavaBoost(1000L + i);
            if (lavaSupplied) {
                h.fail("unexpected stale lava boost");
                return;
            }
            state.tickCapacitorRecharge(lavaSupplied);
        }
        checkStat(h, "capacitance after 1s base recharge", state.capacitance(), 6.1D);

        // With no lava available the proxy falls back to the base rate.
        FluidTank waterOnly = tank(Fluids.WATER, 1000);
        List<IFluidHandler> noLava = List.of(waterOnly);
        CombatWalkerEnergyProxyBlockEntity.supplyFromFluidHandlers(state, noLava, 2000L);
        if (state.hasPendingLavaBoost(2000L)) {
            h.fail("lava boost offered without any lava");
            return;
        }
        state.tickCapacitorRecharge(state.consumeLavaBoost(2000L));
        checkStat(h, "base recharge without lava", state.capacitance(), 6.105D);
        if (waterOnly.getFluidAmount() != 1000) {
            h.fail("water-only tank must not be drained for capacitor recharge");
            return;
        }
        h.succeed();
    }

    @GameTest(template = "chair_test", batch = "energy_proxy")
    public static void energyProxyWaterBoostsHeatDissipation(GameTestHelper h) {
        CombatWalkerState state = new CombatWalkerState();
        state.setHeat(5.0D);
        FluidTank lavaTank = tank(Fluids.LAVA, 1000);
        FluidTank waterTank = tank(Fluids.WATER, 1000);
        List<IFluidHandler> handlers = List.of(lavaTank, waterTank);

        // One full second of boosted ticks: 20 mB of water, -1.0 heat.
        for (long t = 0; t < CombatWalkerState.TICKS_PER_SECOND; t++) {
            CombatWalkerEnergyProxyBlockEntity.supplyFromFluidHandlers(state, handlers, t);
            boolean waterSupplied = state.consumeWaterBoost(t);
            if (!waterSupplied) {
                h.fail("water boost offer missing at tick " + t);
                return;
            }
            state.tickHeat(false, waterSupplied);
        }
        checkStat(h, "heat after 1s water boost", state.heat(), 4.0D);
        if (waterTank.getFluidAmount() != 980) {
            h.fail("expected 20 mB water consumed, left " + waterTank.getFluidAmount());
            return;
        }
        if (lavaTank.getFluidAmount() != 1000) {
            h.fail("lava must stay untouched while capacitor is full, left " + lavaTank.getFluidAmount());
            return;
        }

        // One full second without supply: default dissipation is only -0.1.
        for (int i = 0; i < CombatWalkerState.TICKS_PER_SECOND; i++) {
            boolean waterSupplied = state.consumeWaterBoost(1000L + i);
            if (waterSupplied) {
                h.fail("unexpected stale water boost");
                return;
            }
            state.tickHeat(false, waterSupplied);
        }
        checkStat(h, "heat after 1s base dissipation", state.heat(), 3.9D);

        // Cooling down to zero: once heat reaches zero no further water is drawn.
        state.setHeat(0.02D);
        FluidTank smallWater = tank(Fluids.WATER, 100);
        List<IFluidHandler> waterOnly = List.of(smallWater);
        for (long t = 2000L; t < 2010L; t++) {
            CombatWalkerEnergyProxyBlockEntity.supplyFromFluidHandlers(state, waterOnly, t);
            boolean waterSupplied = state.consumeWaterBoost(t);
            state.tickHeat(false, waterSupplied);
        }
        checkStat(h, "heat cooled to zero", state.heat(), 0.0D);
        if (smallWater.getFluidAmount() != 99) {
            h.fail("water must be drawn only for the single tick with heat, left "
                    + smallWater.getFluidAmount());
            return;
        }
        if (state.hasPendingWaterBoost(2010L)) {
            h.fail("no water boost may be pending once heat is zero");
            return;
        }
        h.succeed();
    }

    @GameTest(template = "chair_test", batch = "energy_proxy")
    public static void energyProxyPendingBoostPreventsDoubleDrain(GameTestHelper h) {
        CombatWalkerState state = new CombatWalkerState();
        state.addCapacitance(-5.0D);
        state.setHeat(5.0D);
        FluidTank lavaTank = tank(Fluids.LAVA, 1000);
        FluidTank waterTank = tank(Fluids.WATER, 1000);
        List<IFluidHandler> handlers = List.of(lavaTank, waterTank);
        long now = 500L;

        CombatWalkerEnergyProxyBlockEntity.supplyFromFluidHandlers(state, handlers, now);
        if (lavaTank.getFluidAmount() != 999 || waterTank.getFluidAmount() != 999) {
            h.fail("first proxy offer should drain 1 mB of each fluid, got lava="
                    + lavaTank.getFluidAmount() + " water=" + waterTank.getFluidAmount());
            return;
        }
        // A second proxy ticking in the same tick must not drain fluid again.
        CombatWalkerEnergyProxyBlockEntity.supplyFromFluidHandlers(state, handlers, now);
        if (lavaTank.getFluidAmount() != 999 || waterTank.getFluidAmount() != 999) {
            h.fail("second proxy in same tick drained extra fluid: lava="
                    + lavaTank.getFluidAmount() + " water=" + waterTank.getFluidAmount());
            return;
        }
        if (!state.consumeLavaBoost(now) || !state.consumeWaterBoost(now)) {
            h.fail("pending boosts were not consumed by the walker tick");
            return;
        }
        if (state.consumeLavaBoost(now) || state.consumeWaterBoost(now)) {
            h.fail("a boost must only be consumed once");
            return;
        }
        // Unconsumed offers expire and cannot boost a later tick for free.
        CombatWalkerEnergyProxyBlockEntity.supplyFromFluidHandlers(state, handlers, now + 1L);
        if (state.consumeLavaBoost(now + 5L) || state.consumeWaterBoost(now + 5L)) {
            h.fail("expired boost offers must not be applied");
        }
        h.succeed();
    }

    private static FluidTank tank(net.minecraft.world.level.material.Fluid fluid, int amount) {
        FluidTank tank = new FluidTank(amount);
        tank.fill(new FluidStack(fluid, amount), IFluidHandler.FluidAction.EXECUTE);
        return tank;
    }

    private static void checkStat(GameTestHelper h, String name, double actual, double expected) {
        if (Math.abs(actual - expected) > EPS) {
            h.fail(name + " mismatch: expected " + expected + " got " + actual);
        }
    }
}
