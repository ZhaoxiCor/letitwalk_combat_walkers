package com.combatwalkers.gametest;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.content.CombatWalkerEnergyProxyBlock;
import com.combatwalkers.content.CombatWalkerEnergyProxyBlockEntity;
import com.combatwalkers.content.CombatWalkerEnergyProxyItem;
import com.combatwalkers.content.CombatWalkerState;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.material.Fluid;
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

    private static class TestWalkerCore extends WalkerCoreBlockEntity {
        private TestWalkerCore(BlockPos pos) {
            super(dev.letitwalk.ModContent.WALKER_CORE_BE.get(), pos,
                    dev.letitwalk.ModContent.WALKER_CORE.get().defaultBlockState());
        }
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
    public static void energyProxyScheduleEveryFiveTicks(GameTestHelper h) {
        if (CombatWalkerEnergyProxyBlockEntity.CHECK_INTERVAL_TICKS != 5
                || CombatWalkerEnergyProxyBlockEntity.FLUID_PER_BOOSTED_TICK != 1
                || CombatWalkerEnergyProxyBlockEntity.FLUID_PER_CHECK != 5) {
            h.fail("energy proxy schedule constants mismatch");
            return;
        }
        for (long t = 0L; t < 25L; t++) {
            boolean expected = t % 5L == 0L;
            if (CombatWalkerEnergyProxyBlockEntity.isCheckTick(t) != expected) {
                h.fail("energy proxy check schedule mismatch at tick " + t);
                return;
            }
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
        for (long t = 0L; t <= 100L; t += CombatWalkerEnergyProxyBlockEntity.CHECK_INTERVAL_TICKS) {
            CombatWalkerEnergyProxyBlockEntity.supplyFromFluidHandlers(state, handlers);
            if (state.hasLavaBoostCredit() || state.hasWaterBoostCredit()) {
                h.fail("fresh walker must not receive any boost credit at tick " + t);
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

        // One evaluation drains a 5 mB batch and prepays 5 boosted ticks.
        CombatWalkerEnergyProxyBlockEntity.supplyFromFluidHandlers(state, handlers);
        if (lavaTank.getFluidAmount() != 995 || state.lavaBoostTicks() != 5 || state.hasWaterBoostCredit()) {
            h.fail("first lava batch mismatch: lava=" + lavaTank.getFluidAmount()
                    + " credits=" + state.lavaBoostTicks());
            return;
        }
        // A second evaluation while credit is still banked must not drain again.
        CombatWalkerEnergyProxyBlockEntity.supplyFromFluidHandlers(state, handlers);
        if (lavaTank.getFluidAmount() != 995 || state.lavaBoostTicks() != 5) {
            h.fail("banked lava credit was drained twice: lava=" + lavaTank.getFluidAmount()
                    + " credits=" + state.lavaBoostTicks());
            return;
        }
        if (waterTank.getFluidAmount() != 1000) {
            h.fail("water must stay untouched without heat, left " + waterTank.getFluidAmount());
            return;
        }

        // One full second of the real 5-tick schedule: 4 batches = 20 mB, +1.0 capacitance.
        for (long t = 0L; t < CombatWalkerState.TICKS_PER_SECOND; t++) {
            if (CombatWalkerEnergyProxyBlockEntity.isCheckTick(t)) {
                CombatWalkerEnergyProxyBlockEntity.supplyFromFluidHandlers(state, handlers);
            }
            boolean lavaSupplied = state.useLavaBoostTick();
            if (!lavaSupplied) {
                h.fail("lava boost credit missing at tick " + t);
                return;
            }
            state.tickCapacitorRecharge(lavaSupplied);
        }
        checkStat(h, "capacitance after 1s lava boost", state.capacitance(), 6.0D);
        if (lavaTank.getFluidAmount() != 980 || state.lavaBoostTicks() != 0) {
            h.fail("lava batch accounting mismatch: lava=" + lavaTank.getFluidAmount()
                    + " credits=" + state.lavaBoostTicks());
            return;
        }
        if (waterTank.getFluidAmount() != 1000) {
            h.fail("water must stay untouched while cooling is not needed, left " + waterTank.getFluidAmount());
            return;
        }

        // One full second without supply: default recharge is only +0.1.
        for (int i = 0; i < CombatWalkerState.TICKS_PER_SECOND; i++) {
            boolean lavaSupplied = state.useLavaBoostTick();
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
        CombatWalkerEnergyProxyBlockEntity.supplyFromFluidHandlers(state, noLava);
        if (state.hasLavaBoostCredit()) {
            h.fail("lava boost granted without any lava");
            return;
        }
        state.tickCapacitorRecharge(state.useLavaBoostTick());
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

        // One full second of the real 5-tick schedule: 4 batches = 20 mB, -1.0 heat.
        for (long t = 0L; t < CombatWalkerState.TICKS_PER_SECOND; t++) {
            if (CombatWalkerEnergyProxyBlockEntity.isCheckTick(t)) {
                CombatWalkerEnergyProxyBlockEntity.supplyFromFluidHandlers(state, handlers);
            }
            boolean waterSupplied = state.useWaterBoostTick();
            if (!waterSupplied) {
                h.fail("water boost credit missing at tick " + t);
                return;
            }
            state.tickHeat(false, waterSupplied);
        }
        checkStat(h, "heat after 1s water boost", state.heat(), 4.0D);
        if (waterTank.getFluidAmount() != 980 || state.waterBoostTicks() != 0) {
            h.fail("water batch accounting mismatch: water=" + waterTank.getFluidAmount()
                    + " credits=" + state.waterBoostTicks());
            return;
        }
        if (lavaTank.getFluidAmount() != 1000) {
            h.fail("lava must stay untouched while capacitor is full, left " + lavaTank.getFluidAmount());
            return;
        }

        // One full second without supply: default dissipation is only -0.1.
        for (int i = 0; i < CombatWalkerState.TICKS_PER_SECOND; i++) {
            boolean waterSupplied = state.useWaterBoostTick();
            if (waterSupplied) {
                h.fail("unexpected stale water boost");
                return;
            }
            state.tickHeat(false, waterSupplied);
        }
        checkStat(h, "heat after 1s base dissipation", state.heat(), 3.9D);

        // Heat near zero: one batch is prepaid only while heat exists. The unused
        // credit stays banked and no extra water is drained once heat reaches zero.
        state.setHeat(0.02D);
        FluidTank smallWater = tank(Fluids.WATER, 100);
        List<IFluidHandler> waterOnly = List.of(smallWater);
        for (long t = 100L; t < 110L; t++) {
            if (CombatWalkerEnergyProxyBlockEntity.isCheckTick(t)) {
                CombatWalkerEnergyProxyBlockEntity.supplyFromFluidHandlers(state, waterOnly);
            }
            boolean waterSupplied = state.useWaterBoostTick();
            state.tickHeat(false, waterSupplied);
        }
        checkStat(h, "heat cooled to zero", state.heat(), 0.0D);
        if (smallWater.getFluidAmount() != 95 || state.waterBoostTicks() != 4) {
            h.fail("zero-heat batch accounting mismatch: water=" + smallWater.getFluidAmount()
                    + " credits=" + state.waterBoostTicks());
            return;
        }
        for (long t = 110L; t < 120L; t++) {
            if (CombatWalkerEnergyProxyBlockEntity.isCheckTick(t)) {
                CombatWalkerEnergyProxyBlockEntity.supplyFromFluidHandlers(state, waterOnly);
            }
            if (state.useWaterBoostTick()) {
                h.fail("water boost used with zero heat at tick " + t);
                return;
            }
            state.tickHeat(false, false);
        }
        checkStat(h, "heat stays zero", state.heat(), 0.0D);
        if (smallWater.getFluidAmount() != 95 || state.waterBoostTicks() != 4) {
            h.fail("water was consumed while heat was zero: water=" + smallWater.getFluidAmount()
                    + " credits=" + state.waterBoostTicks());
            return;
        }
        h.succeed();
    }

    @GameTest(template = "chair_test", batch = "energy_proxy")
    public static void energyProxyPartialAndMultipleHandlers(GameTestHelper h) {
        CombatWalkerState state = new CombatWalkerState();
        state.addCapacitance(-5.0D);
        state.setHeat(5.0D);
        FluidTank smallLava = tank(Fluids.LAVA, 2);
        FluidTank smallWater = tank(Fluids.WATER, 3);
        FluidTank moreLava = tank(Fluids.LAVA, 10);
        List<IFluidHandler> handlers = List.of(smallLava, smallWater, moreLava);

        CombatWalkerEnergyProxyBlockEntity.supplyFromFluidHandlers(state, handlers);
        if (smallLava.getFluidAmount() != 0 || moreLava.getFluidAmount() != 7
                || state.lavaBoostTicks() != 5) {
            h.fail("lava did not fill the batch across handlers: small=" + smallLava.getFluidAmount()
                    + " more=" + moreLava.getFluidAmount() + " credits=" + state.lavaBoostTicks());
            return;
        }
        if (smallWater.getFluidAmount() != 0 || state.waterBoostTicks() != 3) {
            h.fail("partial water supply should prepay only 3 ticks: water=" + smallWater.getFluidAmount()
                    + " credits=" + state.waterBoostTicks());
            return;
        }
        // Ticks prepaid with a partial supply still deliver the full boosted rate.
        state.setHeat(1.0D);
        for (int i = 0; i < 3; i++) {
            boolean supplied = state.useWaterBoostTick();
            if (!supplied) {
                h.fail("partial water credit ended early at tick " + i);
                return;
            }
            state.tickHeat(false, supplied);
        }
        checkStat(h, "heat after 3 prepaid ticks", state.heat(), 0.85D);
        if (state.useWaterBoostTick()) {
            h.fail("water credit exceeded the 3 mB actually supplied");
            return;
        }
        h.succeed();
    }

    @GameTest(template = "chair_test", batch = "energy_proxy")
    public static void energyProxySingleSlotPerWalker(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos firstPos = h.absolutePos(new BlockPos(1, 1, 1));
        BlockPos secondPos = h.absolutePos(new BlockPos(2, 1, 1));
        level.setBlockAndUpdate(firstPos, ModRegistry.COMBAT_WALKER_ENERGY_PROXY.get().defaultBlockState());
        level.setBlockAndUpdate(secondPos, ModRegistry.COMBAT_WALKER_ENERGY_PROXY.get().defaultBlockState());
        TestWalkerCore core = new TestWalkerCore(firstPos);
        core.setLevel(level);
        CombatWalkerState state = new CombatWalkerState();

        if (CombatWalkerEnergyProxyBlockEntity.hasActiveProxy(level, state)) {
            h.fail("fresh walker must not report an active energy proxy");
            return;
        }
        if (!CombatWalkerEnergyProxyBlockEntity.claimProxySlot(level, firstPos, core, state)
                || !firstPos.equals(state.energyProxyPos())) {
            h.fail("first energy proxy did not bind to the walker");
            return;
        }
        if (CombatWalkerEnergyProxyBlockEntity.claimProxySlot(level, secondPos, core, state)) {
            h.fail("second energy proxy was allowed on the same walker");
            return;
        }
        if (!firstPos.equals(state.energyProxyPos()) || !CombatWalkerEnergyProxyBlockEntity.hasActiveProxy(level, state)) {
            h.fail("second proxy displaced the bound proxy");
            return;
        }
        CompoundTag saved = state.save(new CompoundTag());
        CombatWalkerState loaded = CombatWalkerState.load(saved);
        if (!firstPos.equals(loaded.energyProxyPos())) {
            h.fail("energy proxy binding was not persisted: " + loaded.energyProxyPos());
            return;
        }

        // Removing the bound proxy frees the slot for another proxy on the walker.
        level.setBlockAndUpdate(firstPos, Blocks.AIR.defaultBlockState());
        if (CombatWalkerEnergyProxyBlockEntity.hasActiveProxy(level, state)) {
            h.fail("removed proxy is still reported as active");
            return;
        }
        if (!CombatWalkerEnergyProxyBlockEntity.claimProxySlot(level, secondPos, core, state)
                || !secondPos.equals(state.energyProxyPos())) {
            h.fail("replacement proxy could not claim the freed slot");
            return;
        }
        // Prepaid credit is bounded to one 5-tick batch.
        state.grantLavaBoost(3);
        state.grantLavaBoost(4);
        if (state.lavaBoostTicks() != CombatWalkerState.MAX_PREPAID_BOOST_TICKS) {
            h.fail("prepaid boost credit exceeded its cap: " + state.lavaBoostTicks());
            return;
        }
        h.succeed();
    }

    private static FluidTank tank(Fluid fluid, int amount) {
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
