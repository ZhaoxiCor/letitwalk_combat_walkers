package com.combatwalkers.network;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.entity.ControlChairSeatEntity;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * Client -> server: the rider pressed ESC while seated on a Control Chair.
 * Dismounts the player from the chair seat without opening the pause menu.
 */
public record ExitChairPayload() implements CustomPacketPayload {
    public static final Type<ExitChairPayload> TYPE =
            new Type<>(ModRegistry.id("exit_chair"));

    public static final StreamCodec<ByteBuf, ExitChairPayload> STREAM_CODEC =
            StreamCodec.unit(new ExitChairPayload());

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        registrar.playToServer(TYPE, STREAM_CODEC, ExitChairPayload::handle);
    }

    public static void handle(ExitChairPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player
                    && player.getVehicle() instanceof ControlChairSeatEntity) {
                player.stopRiding();
            }
        });
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
