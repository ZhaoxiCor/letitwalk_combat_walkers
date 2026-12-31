package com.combatwalkers.iff;

import com.combatwalkers.ModRegistry;
import dev.ryanhcode.sable.Sable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.UUID;

public final class IffControllerBlockEntity extends BlockEntity {
    private IffChannels channels = IffChannels.DEFAULT;
    private UUID editingPlayer;

    public IffControllerBlockEntity(BlockPos pos, BlockState state) {
        super(ModRegistry.IFF_CONTROLLER_BE.get(), pos, state);
    }

    IffChannels channels() {
        return channels;
    }

    @Override
    public void setLevel(Level level) {
        if (this.level instanceof ServerLevel previous && this.level != level) {
            IffService.unregister(previous, worldPosition);
        }
        super.setLevel(level);
        if (level instanceof ServerLevel server) IffService.register(server, worldPosition);
    }

    @Override
    public void clearRemoved() {
        super.clearRemoved();
        if (level instanceof ServerLevel server) IffService.register(server, worldPosition);
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level instanceof ServerLevel server) IffService.register(server, worldPosition);
    }

    @Override
    public void setRemoved() {
        if (level instanceof ServerLevel server) IffService.unregister(server, worldPosition);
        super.setRemoved();
    }

    @Override
    public void onChunkUnloaded() {
        if (level instanceof ServerLevel server) IffService.unregister(server, worldPosition);
        super.onChunkUnloaded();
    }

    private boolean canEdit(ServerPlayer player) {
        if (isRemoved() || level != player.level() || player.isSpectator() || !player.mayBuild()
                || !level.mayInteract(player, worldPosition)) return false;
        Vec3 center = Vec3.atCenterOf(worldPosition);
        var sub = Sable.HELPER.getContaining(level, worldPosition);
        if (sub != null) center = sub.logicalPose().transformPosition(center);
        double range = player.blockInteractionRange() + 1.0;
        return player.getEyePosition().distanceToSqr(center) <= range * range;
    }

    void open(ServerPlayer player) {
        if (!canEdit(player)) return;
        editingPlayer = player.getUUID();
        PacketDistributor.sendToPlayer(player, new IffConfigPayload(worldPosition,
                Integer.toString(channels.channel()), IffChannels.format(channels.friends()),
                IffChannels.format(channels.enemies())));
    }

    void saveEdit(ServerPlayer player, IffChannels next) {
        if (!player.getUUID().equals(editingPlayer) || !canEdit(player)) return;
        editingPlayer = null;
        if (channels.equals(next)) return;
        channels = next;
        setChanged();
        IffService.invalidate(player.serverLevel());
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putInt("Channel", channels.channel());
        tag.putString("Whitelist", IffChannels.format(channels.friends()));
        tag.putString("Blacklist", IffChannels.format(channels.enemies()));
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        IffChannels parsed = IffChannels.parse(Integer.toString(tag.getInt("Channel")),
                tag.getString("Whitelist"), tag.getString("Blacklist"));
        channels = parsed == null ? IffChannels.DEFAULT : parsed;
        editingPlayer = null;
        if (level instanceof ServerLevel server) IffService.invalidate(server);
    }
}
