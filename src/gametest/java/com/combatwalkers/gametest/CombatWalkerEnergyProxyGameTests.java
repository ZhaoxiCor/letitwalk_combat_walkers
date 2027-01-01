package com.combatwalkers.gametest;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.content.CombatWalkerEnergyProxyBlock;
import com.combatwalkers.content.CombatWalkerEnergyProxyBlockEntity;
import com.combatwalkers.content.CombatWalkerEnergyProxyItem;
import com.combatwalkers.content.CombatWalkerState;
import com.combatwalkers.content.WalkerLavaStorage;
import com.simibubi.create.content.fluids.tank.CreativeFluidTankBlockEntity.CreativeSmartFluidTank;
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
import java.util.Set;

@GameTestHolder(ModRegistry.MOD_ID)
@PrefixGameTestTemplate(false)
public final class CombatWalkerEnergyProxyGameTests {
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
        if (CombatWalkerEnergyProxyBlockEntity.CHECK_INTERVAL_TICKS != 5) {
            h.fail("energy proxy schedule interval mismatch");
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
        FluidTank lava = tank(Fluids.LAVA, 1000);
        FluidTank water = tank(Fluids.WATER, 1000);
        List<IFluidHandler> sources = List.of(lava, water);
        CombatWalkerEnergyProxyBlockEntity.distribute(sources, List.of(), 0);
        CombatWalkerEnergyProxyBlockEntity.distribute(sources, List.of(tank(Fluids.WATER, 1000)), 0);
        if (lava.getFluidAmount() != 1000 || water.getFluidAmount() != 1000) {
            h.fail("missing or full receivers must not consume fluid");
            return;
        }
        h.succeed();
    }

    @GameTest(template = "chair_test", batch = "energy_proxy")
    public static void energyProxyCountsOnlyLavaStorage(GameTestHelper h) {
        FluidTank lava = new FluidTank(4000);
        lava.fill(new FluidStack(Fluids.LAVA, 1500), IFluidHandler.FluidAction.EXECUTE);
        CreativeSmartFluidTank creative = new CreativeSmartFluidTank(8000, ignored -> {});
        Set<IFluidHandler> tanks = Set.of(lava, new FluidTank(2000), tank(Fluids.WATER, 1000),
                new FluidTank(3000, stack -> stack.is(Fluids.WATER)), creative);
        WalkerLavaStorage expected = new WalkerLavaStorage(1500, 6000, false);
        if (!WalkerLavaStorage.measure(tanks).equals(expected)) {
            h.fail("only lava and empty lava-compatible tanks should contribute capacity");
            return;
        }
        creative.setContainedFluid(new FluidStack(Fluids.LAVA, 1000));
        if (!WalkerLavaStorage.measure(tanks).infinite()) {
            h.fail("a creative lava tank should make both readings infinite");
            return;
        }
        creative.setContainedFluid(new FluidStack(Fluids.WATER, 1000));
        if (!WalkerLavaStorage.measure(tanks).equals(expected) || lava.getFluidAmount() != 1500) {
            h.fail("changing creative fluid must restore the finite reading without draining lava");
            return;
        }
        h.succeed();
    }

    @GameTest(template = "chair_test", batch = "energy_proxy")
    public static void energyProxyRespectsReceiverFiltersAndCapacity(GameTestHelper h) {
        FluidTank lava = tank(Fluids.LAVA, 1000);
        FluidTank small = tank(Fluids.LAVA, 60);
        FluidTank water = tank(Fluids.WATER, 1000);
        FluidTank waterOnly = new FluidTank(200, stack -> stack.is(Fluids.WATER));
        FluidTank receiver = new FluidTank(125);
        CombatWalkerEnergyProxyBlockEntity.distribute(List.of(water, small, lava), List.of(waterOnly, receiver), 0);
        if (!waterOnly.isEmpty() || !receiver.getFluid().is(Fluids.LAVA) || receiver.getFluidAmount() != 125
                || lava.getFluidAmount() != 935 || small.getFluidAmount() != 0 || water.getFluidAmount() != 1000) {
            h.fail("proxy must send only lava, combining sources up to the available receiver capacity");
            return;
        }
        h.succeed();
    }

    @GameTest(template = "chair_test", batch = "energy_proxy")
    public static void energyProxyRotatesBranches(GameTestHelper h) {
        FluidTank source = tank(Fluids.LAVA, 3000);
        FluidTank left = new FluidTank(3000);
        FluidTank right = new FluidTank(3000);
        List<IFluidHandler> outputs = List.of(left, right);
        int next = CombatWalkerEnergyProxyBlockEntity.distribute(List.of(source), outputs, 0);
        CombatWalkerEnergyProxyBlockEntity.distribute(List.of(source), outputs, next);
        if (left.getFluidAmount() != 1000 || right.getFluidAmount() != 1000 || source.getFluidAmount() != 1000) {
            h.fail("one bucket per round must be shared fairly across branches");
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
        h.succeed();
    }

    private static FluidTank tank(Fluid fluid, int amount) {
        FluidTank tank = new FluidTank(amount);
        tank.fill(new FluidStack(fluid, amount), IFluidHandler.FluidAction.EXECUTE);
        return tank;
    }
}
