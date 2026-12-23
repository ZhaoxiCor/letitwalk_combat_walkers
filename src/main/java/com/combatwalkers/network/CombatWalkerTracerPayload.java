package com.combatwalkers.network;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.client.CombatWalkerTracerClient;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * Server -> client: spawn a client-only visual tracer line for the training
 * SMG. Damage is resolved instantly by a server-side hitscan; this packet only
 * drives CBC's machine-gun tracer renderer so no physical projectile entity
 * exists on the server.
 */
public record CombatWalkerTracerPayload(double x, double y, double z,
                                        float dx, float dy, float dz,
                                        float speed, float distance) implements CustomPacketPayload {
    public static final Type<CombatWalkerTracerPayload> TYPE =
            new Type<>(ModRegistry.id("combat_walker_tracer"));

    public static final StreamCodec<ByteBuf, CombatWalkerTracerPayload> STREAM_CODEC =
            StreamCodec.of(CombatWalkerTracerPayload::encode, CombatWalkerTracerPayload::decode);

    private static void encode(ByteBuf buf, CombatWalkerTracerPayload payload) {
        buf.writeDouble(payload.x());
        buf.writeDouble(payload.y());
        buf.writeDouble(payload.z());
        buf.writeFloat(payload.dx());
        buf.writeFloat(payload.dy());
        buf.writeFloat(payload.dz());
        buf.writeFloat(payload.speed());
        buf.writeFloat(payload.distance());
    }

    private static CombatWalkerTracerPayload decode(ByteBuf buf) {
        return new CombatWalkerTracerPayload(buf.readDouble(), buf.readDouble(), buf.readDouble(),
                buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readFloat());
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        registrar.playToClient(TYPE, STREAM_CODEC, CombatWalkerTracerPayload::handle);
    }

    private static void handle(CombatWalkerTracerPayload payload, IPayloadContext context) {
        if (!FMLEnvironment.dist.isClient()) {
            return;
        }
        context.enqueueWork(() -> {
            if (context.player() != null) {
                CombatWalkerTracerClient.handle(context.player(), payload);
            }
        });
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
