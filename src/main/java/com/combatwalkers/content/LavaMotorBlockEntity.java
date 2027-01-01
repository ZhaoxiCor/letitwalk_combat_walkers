package com.combatwalkers.content;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.network.PilotQueue;
import com.simibubi.create.content.kinetics.base.GeneratingKineticBlockEntity;
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlockEntity;
import com.simibubi.create.content.kinetics.motor.KineticScrollValueBehaviour;
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;
import com.simibubi.create.foundation.blockEntity.behaviour.ValueBoxTransform;
import com.simibubi.create.foundation.blockEntity.behaviour.fluid.SmartFluidTankBehaviour;
import com.simibubi.create.foundation.utility.CreateLang;
import net.createmod.catnip.math.VecHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import org.jetbrains.annotations.Nullable;

import java.util.List;

public final class LavaMotorBlockEntity extends GeneratingKineticBlockEntity {
    private static final int CAPACITY_MB = 2000;
    public static final int STRESS_PER_RPM = 8;
    static final int REFERENCE_RPM = 128;
    static final int RPM_TICKS_PER_MB = REFERENCE_RPM * 4;

    private SmartFluidTankBehaviour lava;
    private KineticScrollValueBehaviour speedSetting;
    private int poweredRpm;
    private int usedFraction;

    public LavaMotorBlockEntity(BlockPos pos, BlockState state) {
        super(ModRegistry.LAVA_MOTOR_BLOCK_ENTITY.get(), pos, state);
    }

    @Override
    public void addBehaviours(List<BlockEntityBehaviour> behaviours) {
        super.addBehaviours(behaviours);
        lava = SmartFluidTankBehaviour.single(this, CAPACITY_MB).forbidExtraction();
        lava.getPrimaryHandler().setValidator(stack -> stack.is(Fluids.LAVA));
        behaviours.add(lava);

        speedSetting = new KineticScrollValueBehaviour(
                CreateLang.translateDirect("kinetics.creative_motor.rotation_speed"), this, new RearPanel());
        speedSetting.between(-CreativeMotorBlockEntity.MAX_SPEED, CreativeMotorBlockEntity.MAX_SPEED);
        speedSetting.value = CreativeMotorBlockEntity.DEFAULT_SPEED;
        behaviours.add(speedSetting);
    }

    @Nullable
    public IFluidHandler getFluidInput(@Nullable Direction side) {
        Direction output = getBlockState().getValue(LavaMotorBlock.FACING);
        return side != null && side.getAxis() == output.getClockWise().getAxis() ? lava.getCapability() : null;
    }

    @Override
    public void initialize() {
        // Create restores the saved network total before registering the new per-RPM capacity.
        float savedCapacity = lastCapacityProvided;
        super.initialize();
        if (!level.isClientSide && hasNetwork() && savedCapacity != lastCapacityProvided)
            networkDirty = true;
    }

    @Override
    public void tick() {
        super.tick();
        if (!(level instanceof ServerLevel server) || isRemoved()) return;

        int requested = speedSetting.getValue();
        int nextRpm = canRunAt(Math.abs(requested)) && PilotQueue.hasSeatedPilotAt(server, worldPosition)
                ? requested : 0;
        if (poweredRpm != nextRpm || (!hasSource() && getTheoreticalSpeed() != getGeneratedSpeed())) {
            poweredRpm = nextRpm;
            updateGeneratedRotation();
        }
        if (poweredRpm == 0 || getSpeed() == 0 || isRemoved()) return;

        // Carry fractions across direction changes and chunk reloads, even at 1 RPM.
        usedFraction += Math.abs(poweredRpm);
        int wholeMb = usedFraction / RPM_TICKS_PER_MB;
        usedFraction %= RPM_TICKS_PER_MB;
        if (wholeMb > 0)
            lava.getPrimaryHandler().drain(wholeMb, IFluidHandler.FluidAction.EXECUTE);
        level.blockEntityChanged(worldPosition);
    }

    private boolean canRunAt(int rpm) {
        return lava.getPrimaryHandler().getFluidAmount() * RPM_TICKS_PER_MB >= usedFraction + rpm;
    }

    @Override
    public float getGeneratedSpeed() {
        return convertToDirection(poweredRpm, getBlockState().getValue(LavaMotorBlock.FACING));
    }

    @Override
    protected void write(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.write(tag, registries, clientPacket);
        tag.putInt("PoweredRPM", poweredRpm);
        tag.putInt("LavaFraction", usedFraction);
    }

    @Override
    protected void read(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.read(tag, registries, clientPacket);
        poweredRpm = tag.getInt("PoweredRPM");
        usedFraction = tag.getInt("LavaFraction");
    }

    @Override
    public boolean addToGoggleTooltip(List<Component> tooltip, boolean sneaking) {
        super.addToGoggleTooltip(tooltip, sneaking);
        return containedFluidTooltip(tooltip, sneaking, lava.getCapability());
    }

    private static final class RearPanel extends ValueBoxTransform.Sided {
        @Override
        protected Vec3 getSouthLocation() {
            return VecHelper.voxelSpace(8, 8, 16.5);
        }

        @Override
        protected boolean isSideActive(BlockState state, Direction side) {
            return side == state.getValue(LavaMotorBlock.FACING).getOpposite();
        }
    }
}
