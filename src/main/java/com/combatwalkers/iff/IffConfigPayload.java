package com.combatwalkers.iff;

import com.combatwalkers.ModRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

public record IffConfigPayload(BlockPos pos, String channel, String whitelist, String blacklist, String displayName,
                               int[] learned, boolean clearLearned)
        implements CustomPacketPayload {
    private static final Type<IffConfigPayload> TYPE = new Type<>(ModRegistry.id("iff_config"));
    private static final StreamCodec<FriendlyByteBuf, IffConfigPayload> CODEC = StreamCodec.of(
            (buf, payload) -> {
                buf.writeBlockPos(payload.pos);
                buf.writeUtf(payload.channel, 5);
                buf.writeUtf(payload.whitelist, IffChannels.MAX_TEXT);
                buf.writeUtf(payload.blacklist, IffChannels.MAX_TEXT);
                buf.writeUtf(payload.displayName, IffService.MAX_NAME_LENGTH);
                buf.writeVarIntArray(payload.learned);
                buf.writeBoolean(payload.clearLearned);
            },
            buf -> new IffConfigPayload(buf.readBlockPos(), buf.readUtf(5),
                    buf.readUtf(IffChannels.MAX_TEXT), buf.readUtf(IffChannels.MAX_TEXT),
                    buf.readUtf(IffService.MAX_NAME_LENGTH), buf.readVarIntArray(IffControllerBlockEntity.MAX_LEARNED),
                    buf.readBoolean()));

    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("3").playBidirectional(TYPE, CODEC, (payload, context) -> context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) {
                var level = player.serverLevel();
                if (!level.hasChunkAt(payload.pos) ||
                        !(level.getBlockEntity(payload.pos) instanceof IffControllerBlockEntity controller)) return;
                IffChannels next = IffChannels.parse(payload.channel, payload.whitelist, payload.blacklist, payload.displayName);
                if (next != null) controller.saveEdit(player, next, payload.clearLearned);
            } else if (FMLEnvironment.dist.isClient()) {
                IffConfigScreen.open(payload);
            }
        }));
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
