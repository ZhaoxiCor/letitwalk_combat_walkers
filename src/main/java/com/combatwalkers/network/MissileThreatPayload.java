package com.combatwalkers.network;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.client.MissileThreatHud;
import io.netty.handler.codec.DecoderException;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.util.ArrayList;
import java.util.List;

/** Pilot-only warning. A two-byte world direction covers shells outside entity tracking range. */
public record MissileThreatPayload(int generation, Alert alert, List<Bearing> bearings) implements CustomPacketPayload {
    public enum Alert { CLEAR, TRACKING, LOCKED, MISSILE }
    public static final int MAX_BEARINGS = 4;
    private static final Type<MissileThreatPayload> TYPE = new Type<>(ModRegistry.id("missile_threat"));

    public record Bearing(int entityId, byte azimuth, byte elevation) {
        private static final double STEP = Math.PI / 128;

        public static Bearing from(int id, Vec3 delta) {
            return new Bearing(id, (byte) Math.round(Math.atan2(delta.x, delta.z) / STEP),
                    (byte) Math.round(Math.atan2(delta.y, delta.horizontalDistance()) / STEP));
        }

        public Vec3 direction() {
            double horizontal = Math.cos(elevation * STEP);
            return new Vec3(Math.sin(azimuth * STEP) * horizontal, Math.sin(elevation * STEP),
                    Math.cos(azimuth * STEP) * horizontal);
        }
    }

    private static final StreamCodec<FriendlyByteBuf, MissileThreatPayload> CODEC = StreamCodec.of(
            (buf, payload) -> {
                buf.writeVarInt(payload.generation);
                buf.writeEnum(payload.alert);
                buf.writeByte(payload.bearings.size());
                for (Bearing bearing : payload.bearings) {
                    buf.writeVarInt(bearing.entityId);
                    buf.writeByte(bearing.azimuth);
                    buf.writeByte(bearing.elevation);
                }
            },
            buf -> {
                int generation = buf.readVarInt();
                Alert alert = buf.readEnum(Alert.class);
                int count = buf.readUnsignedByte();
                if (count > MAX_BEARINGS) throw new DecoderException("Too many incoming missiles");
                List<Bearing> bearings = new ArrayList<>(count);
                for (int i = 0; i < count; i++) {
                    bearings.add(new Bearing(buf.readVarInt(), buf.readByte(), buf.readByte()));
                }
                return new MissileThreatPayload(generation, alert, List.copyOf(bearings));
            });

    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToClient(TYPE, CODEC, (payload, context) -> {
            if (FMLEnvironment.dist.isClient()) context.enqueueWork(() -> MissileThreatHud.apply(payload));
        });
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
