package com.combatwalkers.entity;

import com.combatwalkers.content.ControlChairBlock;
import com.combatwalkers.network.PilotAuthority;
import com.combatwalkers.network.PilotQueue;
import com.simibubi.create.content.contraptions.actors.seat.SeatEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.Optional;

/**
 * Seat entity for the Control Chair, implemented like Create: Interiors'
 * BigSeatEntity (used by interiors:kelp_chair): a Create SeatEntity with the
 * 0.34 riding offset for the taller kelp chair model. The chair BlockPos is
 * synched so the client can start let_it_walk's PilotInput for the exact block
 * position (also works for blocks inside Sable sub-levels).
 */
public class ControlChairSeatEntity extends SeatEntity {
    public static final double SEAT_Y_OFFSET = 0.34;

    private static final EntityDataAccessor<Optional<BlockPos>> DATA_CHAIR_POS =
            SynchedEntityData.defineId(ControlChairSeatEntity.class, EntityDataSerializers.OPTIONAL_BLOCK_POS);
    private static final EntityDataAccessor<Integer> DATA_PILOT_POSITION =
            SynchedEntityData.defineId(ControlChairSeatEntity.class, EntityDataSerializers.INT);

    public ControlChairSeatEntity(EntityType<?> type, Level level) {
        super(type, level);
        this.noPhysics = true;
        this.setNoGravity(true);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(DATA_CHAIR_POS, Optional.empty());
        builder.define(DATA_PILOT_POSITION, 0);
    }

    /** Zero for an unlinked chair, one for the driver, higher numbers for waiting riders. */
    public int pilotPosition() {
        return entityData.get(DATA_PILOT_POSITION);
    }

    public void setPilotPosition(int position) {
        entityData.set(DATA_PILOT_POSITION, position);
    }

    @Nullable
    public BlockPos chairPos() {
        return this.entityData.get(DATA_CHAIR_POS).orElse(null);
    }

    public void setChairPos(BlockPos pos) {
        this.entityData.set(DATA_CHAIR_POS, Optional.of(pos.immutable()));
    }

    @Override
    public void tick() {
        if (!this.level().isClientSide) {
            BlockPos chair = chairPos();
            boolean blockPresent = chair != null
                    && this.level().getBlockState(chair).getBlock() instanceof ControlChairBlock;
            if (!this.isVehicle() || !blockPresent) {
                this.ejectPassengers();
                this.discard();
            }
        }
    }

    @Override
    protected void addPassenger(Entity passenger) {
        super.addPassenger(passenger);
        if (passenger instanceof ServerPlayer player && level() instanceof ServerLevel server && chairPos() != null) {
            PilotQueue.mounted(player, this, server, chairPos());
        }
    }

    @Override
    protected void removePassenger(Entity passenger) {
        if (!this.level().isClientSide && passenger instanceof ServerPlayer player
                && this.level() instanceof ServerLevel level && chairPos() != null) {
            PilotAuthority.onSeatDismount(player, level, chairPos(), getUUID());
        }
        super.removePassenger(passenger);
    }

    @Override
    public boolean isPickable() {
        return false;
    }

    @Override
    public boolean isAttackable() {
        return false;
    }

    @Override
    protected void positionRider(Entity passenger, Entity.MoveFunction moveFunction) {
        super.positionRider(passenger,
                (entity, x, y, z) -> moveFunction.accept(entity, x, y + SEAT_Y_OFFSET, z));
    }

    @Override
    public Vec3 getDismountLocationForPassenger(LivingEntity passenger) {
        return super.getDismountLocationForPassenger(passenger).add(0.0, SEAT_Y_OFFSET, 0.0);
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        if (tag.contains("ChairPos")) {
            this.setChairPos(BlockPos.of(tag.getLong("ChairPos")));
        }
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        BlockPos chair = chairPos();
        if (chair != null) {
            tag.putLong("ChairPos", chair.asLong());
        }
    }
}
