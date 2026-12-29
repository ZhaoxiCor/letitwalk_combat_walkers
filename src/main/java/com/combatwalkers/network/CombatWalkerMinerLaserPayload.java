package com.combatwalkers.network;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.client.CombatWalkerMinerVisuals;
import io.netty.buffer.ByteBuf;
import io.netty.handler.codec.DecoderException;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Server -> client: transient laser beam(s) for one working miner. {@code minerPos}
 * is the plot-local equipment block position (stable visual identity), the
 * origin is its current world-space centre, and {@code targets} are world-space
 * target block positions (at most four). An empty target list clears the beam.
 * The client expires entries that stop refreshing, so chunk unload or a
 * dropped connection can never leave a stale laser behind.
 */
public record CombatWalkerMinerLaserPayload(BlockPos minerPos, boolean blue,
                                            double originX, double originY, double originZ,
                                            List<BlockPos> targets) implements CustomPacketPayload {
    public static final int MAX_TARGETS = 4;
    public static final Type<CombatWalkerMinerLaserPayload> TYPE =
            new Type<>(ModRegistry.id("combat_walker_miner_laser"));

    public static final StreamCodec<ByteBuf, CombatWalkerMinerLaserPayload> STREAM_CODEC =
            StreamCodec.of(CombatWalkerMinerLaserPayload::encode, CombatWalkerMinerLaserPayload::decode);

    public CombatWalkerMinerLaserPayload {
        Objects.requireNonNull(minerPos, "minerPos");
        minerPos = minerPos.immutable();
        List<BlockPos> copy = new ArrayList<>();
        if (targets != null) {
            for (BlockPos target : targets) {
                if (target != null && copy.size() < MAX_TARGETS) {
                    copy.add(target.immutable());
                }
            }
        }
        targets = List.copyOf(copy);
    }

    private static void encode(ByteBuf buf, CombatWalkerMinerLaserPayload payload) {
        BlockPos.STREAM_CODEC.encode(buf, payload.minerPos());
        buf.writeBoolean(payload.blue());
        buf.writeDouble(payload.originX());
        buf.writeDouble(payload.originY());
        buf.writeDouble(payload.originZ());
        buf.writeShort(payload.targets().size());
        for (BlockPos target : payload.targets()) {
            BlockPos.STREAM_CODEC.encode(buf, target);
        }
    }

    private static CombatWalkerMinerLaserPayload decode(ByteBuf buf) {
        BlockPos minerPos = BlockPos.STREAM_CODEC.decode(buf);
        boolean blue = buf.readBoolean();
        double x = buf.readDouble();
        double y = buf.readDouble();
        double z = buf.readDouble();
        int count = buf.readUnsignedShort();
        if (count > MAX_TARGETS) {
            throw new DecoderException("Too many miner laser targets: " + count);
        }
        List<BlockPos> targets = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            targets.add(BlockPos.STREAM_CODEC.decode(buf));
        }
        return new CombatWalkerMinerLaserPayload(minerPos, blue, x, y, z, targets);
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        registrar.playToClient(TYPE, STREAM_CODEC, CombatWalkerMinerLaserPayload::handle);
    }

    private static void handle(CombatWalkerMinerLaserPayload payload, IPayloadContext context) {
        if (!FMLEnvironment.dist.isClient()) {
            return;
        }
        context.enqueueWork(() -> CombatWalkerMinerVisuals.accept(payload));
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
