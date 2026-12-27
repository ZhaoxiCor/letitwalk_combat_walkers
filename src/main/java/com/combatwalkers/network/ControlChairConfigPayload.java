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
 * Client -> server: the Control Chair config screen changed whether piloting
 * unlocks fire control (walker hands follow the mouse crosshair).
 */
public record ControlChairConfigPayload(BlockPos chairPos, boolean fireControlUnlocked) implements CustomPacketPayload {
    public static final Type<ControlChairConfigPayload> TYPE =
            new Type<>(ModRegistry.id("control_chair_config"));

    public static final StreamCodec<ByteBuf, ControlChairConfigPayload> STREAM_CODEC =
            StreamCodec.composite(
                    BlockPos.STREAM_CODEC, ControlChairConfigPayload::chairPos,
                    ByteBufCodecs.BOOL, ControlChairConfigPayload::fireControlUnlocked,
                    ControlChairConfigPayload::new);

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        registrar.playToServer(TYPE, STREAM_CODEC, ControlChairConfigPayload::handle);
    }

    public static void handle(ControlChairConfigPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) {
                PilotAuthority.applyChairConfig(player, payload.chairPos(), payload.fireControlUnlocked());
            }
        });
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
