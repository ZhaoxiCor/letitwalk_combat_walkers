package com.combatwalkers.network;

import com.combatwalkers.ModRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * Client -&gt; server: explicit lifetime of the local chair-pilot input/HUD
 * session. {@code generation} is chosen by the client and increases for every
 * start; stop packets carry the same generation so a delayed old stop can
 * never cancel a newer session.
 */
public record PilotSessionPayload(BlockPos chairPos, int generation, boolean active)
        implements CustomPacketPayload {
    public static final Type<PilotSessionPayload> TYPE =
            new Type<>(ModRegistry.id("pilot_session"));

    public static final StreamCodec<net.minecraft.network.FriendlyByteBuf, PilotSessionPayload> STREAM_CODEC =
            StreamCodec.composite(
                    BlockPos.STREAM_CODEC, PilotSessionPayload::chairPos,
                    ByteBufCodecs.VAR_INT, PilotSessionPayload::generation,
                    ByteBufCodecs.BOOL, PilotSessionPayload::active,
                    PilotSessionPayload::new);

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        registrar.playToServer(TYPE, STREAM_CODEC, PilotSessionPayload::handle);
    }

    private static void handle(PilotSessionPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) {
                if (payload.active()) {
                    PilotHudSession.begin(player, payload.chairPos(), payload.generation());
                } else {
                    PilotHudSession.end(player, payload.chairPos(), payload.generation());
                }
            }
        });
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
