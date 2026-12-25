package com.combatwalkers.network;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.client.OffroadMiningVisuals;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

import java.util.ArrayList;
import java.util.List;

/**
 * Server -> client: visual spin state for the cutter wheels of one powered
 * bore mining hand. Purely cosmetic; excavation authority stays on the server.
 * {@code wheelPlots} are the wheels' plot positions in the arm sub-level,
 * matching the positions their block entity renderer receives on the client.
 */
public record CombatWalkerMiningPayload(BlockPos handPos, float rpm, float angle,
                                        List<BlockPos> wheelPlots) implements CustomPacketPayload {
    public static final Type<CombatWalkerMiningPayload> TYPE =
            new Type<>(ModRegistry.id("combat_walker_mining"));

    public static final StreamCodec<ByteBuf, CombatWalkerMiningPayload> STREAM_CODEC =
            StreamCodec.of(CombatWalkerMiningPayload::encode, CombatWalkerMiningPayload::decode);

    private static void encode(ByteBuf buf, CombatWalkerMiningPayload payload) {
        BlockPos.STREAM_CODEC.encode(buf, payload.handPos());
        buf.writeFloat(payload.rpm());
        buf.writeFloat(payload.angle());
        buf.writeShort(payload.wheelPlots().size());
        for (BlockPos pos : payload.wheelPlots()) {
            BlockPos.STREAM_CODEC.encode(buf, pos);
        }
    }

    private static CombatWalkerMiningPayload decode(ByteBuf buf) {
        BlockPos handPos = BlockPos.STREAM_CODEC.decode(buf);
        float rpm = buf.readFloat();
        float angle = buf.readFloat();
        int count = Math.min(buf.readUnsignedShort(), 64);
        List<BlockPos> wheels = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            wheels.add(BlockPos.STREAM_CODEC.decode(buf));
        }
        return new CombatWalkerMiningPayload(handPos, rpm, angle, wheels);
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        registrar.playToClient(TYPE, STREAM_CODEC, CombatWalkerMiningPayload::handle);
    }

    private static void handle(CombatWalkerMiningPayload payload, IPayloadContext context) {
        if (!FMLEnvironment.dist.isClient()) {
            return;
        }
        context.enqueueWork(() -> OffroadMiningVisuals.accept(payload));
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
