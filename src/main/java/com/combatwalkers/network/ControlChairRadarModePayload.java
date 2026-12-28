package com.combatwalkers.network;

import com.combatwalkers.ModRegistry;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * Client -> server: the seated chair pilot pressed the bindable scan-range
 * function. The server cycles the walker's persisted radar mode and tells the
 * pilot the new angle and radius; the request itself carries no target mode.
 */
public record ControlChairRadarModePayload(BlockPos chairPos) implements CustomPacketPayload {
    public static final Type<ControlChairRadarModePayload> TYPE =
            new Type<>(ModRegistry.id("control_chair_radar_mode"));
    public static final StreamCodec<ByteBuf, ControlChairRadarModePayload> STREAM_CODEC =
            StreamCodec.composite(BlockPos.STREAM_CODEC, ControlChairRadarModePayload::chairPos,
                    ControlChairRadarModePayload::new);

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        registrar.playToServer(TYPE, STREAM_CODEC, ControlChairRadarModePayload::handle);
    }

    private static void handle(ControlChairRadarModePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) {
                PilotAuthority.cycleRadarMode(player, payload.chairPos());
            }
        });
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
