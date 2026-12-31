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

import java.util.LinkedHashSet;
import java.util.UUID;

public final class IffControllerBlockEntity extends BlockEntity {
    static final int MAX_LEARNED = 64;
    private final LinkedHashSet<Integer> learned = new LinkedHashSet<>();
    private IffChannels channels = IffChannels.DEFAULT;
    private UUID editingPlayer;

    public IffControllerBlockEntity(BlockPos pos, BlockState state) {
        super(ModRegistry.IFF_CONTROLLER_BE.get(), pos, state);
    }

    IffChannels channels() {
        return channels;
    }

    boolean learnedEnemy(int channel) {
        return learned.contains(channel);
    }

    boolean learnEnemy(int channel) {
        if (!remember(channel)) return false;
        setChanged();
        return true;
    }

    private boolean remember(int channel) {
        if (channel < 1 || channel > 65535
                || channels.identify(channel, IffRelation.NEUTRAL) != IffRelation.NEUTRAL
                || !learned.add(channel)) return false;
        if (learned.size() > MAX_LEARNED) learned.removeFirst();
        return true;
    }

    private int[] learnedChannels() {
        return learned.stream().mapToInt(Integer::intValue).toArray();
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
                IffChannels.format(channels.enemies()), channels.displayName(), learnedChannels(), false));
    }

    void saveEdit(ServerPlayer player, IffChannels next, boolean clearLearned) {
        if (!player.getUUID().equals(editingPlayer) || !canEdit(player)) return;
        editingPlayer = null;
        if (channels.equals(next) && (!clearLearned || learned.isEmpty())) return;
        // Keep channels learned since the screen opened unless the player explicitly chose to clear them.
        if (clearLearned) learned.clear();
        else learned.removeIf(channel -> next.identify(channel, IffRelation.NEUTRAL) != IffRelation.NEUTRAL);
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
        tag.putString("DisplayName", channels.displayName());
        tag.putIntArray("LearnedEnemies", learnedChannels());
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        IffChannels parsed = IffChannels.parse(Integer.toString(tag.getInt("Channel")),
                tag.getString("Whitelist"), tag.getString("Blacklist"), tag.getString("DisplayName"));
        channels = parsed == null ? IffChannels.DEFAULT : parsed;
        learned.clear();
        for (int channel : tag.getIntArray("LearnedEnemies")) remember(channel);
        editingPlayer = null;
        if (level instanceof ServerLevel server) IffService.invalidate(server);
    }
}
