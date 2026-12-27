package com.combatwalkers.network;

import com.combatwalkers.ModRegistry;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * Client -> server: the Control Chair pilot toggled direct aim (fire control 1)
 * versus crosshair-assisted aim (fire control 2).
 */
public record ControlChairAimModePayload(BlockPos chairPos, boolean aimAssistEnabled)
        implements CustomPacketPayload {
    public static final Type<ControlChairAimModePayload> TYPE =
            new Type<>(ModRegistry.id("control_chair_aim_mode"));

    public static final StreamCodec<ByteBuf, ControlChairAimModePayload> STREAM_CODEC =
            StreamCodec.composite(
                    BlockPos.STREAM_CODEC, ControlChairAimModePayload::chairPos,
                    ByteBufCodecs.BOOL, ControlChairAimModePayload::aimAssistEnabled,
                    ControlChairAimModePayload::new);

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        registrar.playToServer(TYPE, STREAM_CODEC, ControlChairAimModePayload::handle);
    }

    private static void handle(ControlChairAimModePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) {
                PilotAuthority.applyChairAimMode(player, payload.chairPos(), payload.aimAssistEnabled());
            }
        });
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
