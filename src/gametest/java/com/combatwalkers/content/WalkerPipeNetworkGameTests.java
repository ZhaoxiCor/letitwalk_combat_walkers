package com.combatwalkers.content;

import com.combatwalkers.ModRegistry;
import dev.letitwalk.ModContent;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(ModRegistry.MOD_ID)
@PrefixGameTestTemplate(false)
public final class WalkerPipeNetworkGameTests {
    private WalkerPipeNetworkGameTests() {}

    @GameTest(template = "chair_test", batch = "energy_proxy")
    public static void coreAndRemoteTankFeedMotor(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos pipe = h.absolutePos(new BlockPos(2, 1, 2));
        BlockPos proxy = pipe.west();
        BlockPos motorPos = pipe.east();
        WalkerCoreBlockEntity core = new WalkerCoreBlockEntity(ModContent.WALKER_CORE_BE.get(),
                pipe.above(2), ModContent.WALKER_CORE.get().defaultBlockState()) {};
        core.setLevel(level);
        core.lavaTank.fill(new FluidStack(Fluids.LAVA, 1500), IFluidHandler.FluidAction.EXECUTE);
        level.setBlockAndUpdate(proxy, ModRegistry.COMBAT_WALKER_ENERGY_PROXY.get().defaultBlockState());
        level.setBlockAndUpdate(pipe, ModRegistry.WALKER_PIPE.get().defaultBlockState());
        level.setBlockAndUpdate(motorPos, ModRegistry.LAVA_MOTOR.get().defaultBlockState());
        WalkerPipeNetwork network = new WalkerPipeNetwork(level, proxy, core);
        IFluidHandler input = level.getCapability(Capabilities.FluidHandler.BLOCK, motorPos, Direction.WEST);
        if (input == null || !network.outputs.equals(java.util.List.of(input))
                || level.getCapability(Capabilities.FluidHandler.BLOCK, motorPos, Direction.NORTH) != null) {
            h.fail("the motor must expose its side input, not the shaft");
            return;
        }
        CombatWalkerEnergyProxyBlockEntity.distribute(network.sources, network.outputs, 0);
        if (input.getFluidInTank(0).getAmount() != 1000 || core.lavaTank.getFluidAmount() != 500) {
            h.fail("a proxy and pipe must feed the motor from the core without an adjacent tank");
            return;
        }

        BlockPos tankPos = pipe.north();
        level.setBlockAndUpdate(tankPos, BuiltInRegistries.BLOCK.get(
                ResourceLocation.fromNamespaceAndPath("create", "fluid_tank")).defaultBlockState());
        IFluidHandler tank = level.getCapability(Capabilities.FluidHandler.BLOCK, tankPos, Direction.SOUTH);
        if (tank == null || !network.needsScan()) {
            h.fail("adding a remote tank must invalidate the cached pipe layout");
            return;
        }
        network = new WalkerPipeNetwork(level, proxy, core);
        if (!network.sources.contains(tank) || network.outputs.contains(tank)) {
            h.fail("empty storage must never receive pumped lava");
            return;
        }
        tank.fill(new FluidStack(Fluids.LAVA, 1000), IFluidHandler.FluidAction.EXECUTE);
        CombatWalkerEnergyProxyBlockEntity.distribute(network.sources, network.outputs, 0);
        if (input.getFluidInTank(0).getAmount() != 2000 || core.lavaTank.getFluidAmount() != 500
                || !tank.getFluidInTank(0).isEmpty()) {
            h.fail("the remote tank must supply the motor before the core");
            return;
        }
        h.runAfterDelay(40, () -> {
            if (!(level.getBlockEntity(motorPos) instanceof LavaMotorBlockEntity motor)
                    || motor.getGeneratedSpeed() != 0 || motor.getSpeed() != 0
                    || input.getFluidInTank(0).getAmount() != 2000) {
                h.fail("a supplied motor without a seated pilot must stay idle and retain its lava");
                return;
            }
            h.succeed();
        });
    }
}
