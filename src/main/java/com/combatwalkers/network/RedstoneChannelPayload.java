package com.combatwalkers.network;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.content.ChairRedstoneChannels;
import com.combatwalkers.content.ControlChairBlockEntity;
import com.combatwalkers.content.RedstoneChannelPair;
import io.netty.handler.codec.DecoderException;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

import java.util.ArrayList;
import java.util.List;

/**
 * Client -> server: currently held REDSTONE_CHANNEL frequency pairs for a chair.
 * Sent when the held channel set changes; the server feeds them into Create's
 * Redstone Link network via LinkedControllerServerHandler.
 */
public record RedstoneChannelPayload(BlockPos chairPos, List<RedstoneChannelPair> channels)
        implements CustomPacketPayload {
    public static final int MAX_CHANNELS = 64;

    public static final Type<RedstoneChannelPayload> TYPE =
            new Type<>(ModRegistry.id("redstone_channels"));

    public static final StreamCodec<RegistryFriendlyByteBuf, RedstoneChannelPayload> STREAM_CODEC =
            StreamCodec.of(
                    (buf, payload) -> {
                        BlockPos.STREAM_CODEC.encode(buf, payload.chairPos());
                        ByteBufCodecs.VAR_INT.encode(buf, payload.channels().size());
                        for (RedstoneChannelPair pair : payload.channels()) {
                            ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, pair.first());
                            ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, pair.second());
                        }
                    },
                    buf -> {
                        BlockPos chairPos = BlockPos.STREAM_CODEC.decode(buf);
                        int size = ByteBufCodecs.VAR_INT.decode(buf);
                        if (size < 0 || size > MAX_CHANNELS) {
                            throw new DecoderException("Too many redstone channels: " + size);
                        }
                        List<RedstoneChannelPair> channels = new ArrayList<>(size);
                        for (int i = 0; i < size; i++) {
                            ItemStack first = ItemStack.OPTIONAL_STREAM_CODEC.decode(buf);
                            ItemStack second = ItemStack.OPTIONAL_STREAM_CODEC.decode(buf);
                            RedstoneChannelPair pair = new RedstoneChannelPair(first, second);
                            if (!pair.isEmpty()) {
                                channels.add(pair);
                            }
                        }
                        return new RedstoneChannelPayload(chairPos, List.copyOf(channels));
                    });

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        registrar.playToServer(TYPE, STREAM_CODEC, RedstoneChannelPayload::handle);
    }

    public static void handle(RedstoneChannelPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)
                    || !(player.level() instanceof ServerLevel level)) {
                return;
            }
            ControlChairBlockEntity chair = level.getBlockEntity(payload.chairPos()) instanceof ControlChairBlockEntity c
                    ? c : null;
            ChairRedstoneChannels.Owner owner = new ChairRedstoneChannels.Owner(player.getUUID(), payload.chairPos());
            if (chair == null || !chair.canPlayerUse(player)) {
                ChairRedstoneChannels.clear(level, owner);
                return;
            }
            ChairRedstoneChannels.setActive(level, owner, payload.channels());
        });
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
