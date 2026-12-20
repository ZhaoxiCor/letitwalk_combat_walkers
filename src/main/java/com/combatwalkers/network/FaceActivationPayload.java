package com.combatwalkers.network;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.content.ChairFaceSignals;
import com.combatwalkers.content.ControlChairBlockEntity;
import com.combatwalkers.content.FaceRef;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.SubLevelHelper;
import dev.ryanhcode.sable.sublevel.SubLevel;
import io.netty.buffer.ByteBuf;
import io.netty.handler.codec.DecoderException;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Client -> server: the currently active (held) face-activation faces for a chair.
 * Sent whenever the active face set changes; an empty list clears the output.
 */
public record FaceActivationPayload(BlockPos chairPos, List<FaceRef> faces) implements CustomPacketPayload {
    public static final int MAX_FACES = 256;

    public static final Type<FaceActivationPayload> TYPE =
            new Type<>(ModRegistry.id("face_activation"));

    public static final StreamCodec<ByteBuf, FaceActivationPayload> STREAM_CODEC = StreamCodec.of(
            (buf, payload) -> {
                BlockPos.STREAM_CODEC.encode(buf, payload.chairPos());
                ByteBufCodecs.VAR_INT.encode(buf, payload.faces().size());
                for (FaceRef face : payload.faces()) {
                    BlockPos.STREAM_CODEC.encode(buf, face.pos());
                    buf.writeByte(face.face().get3DDataValue());
                }
            },
            buf -> {
                BlockPos chairPos = BlockPos.STREAM_CODEC.decode(buf);
                int size = ByteBufCodecs.VAR_INT.decode(buf);
                if (size < 0 || size > MAX_FACES) {
                    throw new DecoderException("Too many marked walker faces: " + size);
                }
                List<FaceRef> faces = new ArrayList<>(size);
                for (int i = 0; i < size; i++) {
                    BlockPos pos = BlockPos.STREAM_CODEC.decode(buf);
                    Direction face = Direction.from3DDataValue(buf.readUnsignedByte());
                    faces.add(new FaceRef(pos, face));
                }
                return new FaceActivationPayload(chairPos, faces);
            });

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        registrar.playToServer(TYPE, STREAM_CODEC, FaceActivationPayload::handle);
    }

    public static void handle(FaceActivationPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)
                    || !(player.level() instanceof ServerLevel level)) {
                return;
            }
            ControlChairBlockEntity chair = level.getBlockEntity(payload.chairPos()) instanceof ControlChairBlockEntity c
                    ? c : null;
            ChairFaceSignals.Owner owner = new ChairFaceSignals.Owner(player.getUUID(), payload.chairPos());
            if (chair == null || !chair.canPlayerUse(player)) {
                ChairFaceSignals.clear(level, owner);
                return;
            }
            Map<ChairFaceSignals.SignalFace, Integer> signals = new HashMap<>();
            for (FaceRef face : payload.faces()) {
                if (signals.size() >= MAX_FACES) {
                    break;
                }
                if (isValidWalkerFace(level, chair, face.pos())) {
                    BlockPos source = face.pos().relative(face.face());
                    signals.put(new ChairFaceSignals.SignalFace(source, face.face().getOpposite()), 15);
                }
            }
            ChairFaceSignals.setActive(level, owner, signals);
        });
    }

    public static boolean isValidWalkerFace(ServerLevel level, ControlChairBlockEntity chair, BlockPos pos) {
        if (level.getBlockState(pos).isAir()) {
            return false;
        }
        SubLevel target = Sable.HELPER.getContaining(level, pos);
        if (target == null || target.isRemoved()) {
            return false;
        }
        SubLevel root = Sable.HELPER.getContaining(level, chair.getBlockPos());
        if (root == null && chair.linkedWalker != null) {
            WalkerCoreBlockEntity core = WalkerCoreBlockEntity.linked(level.getServer(), chair.linkedWalker);
            if (core != null && !core.isRemoved()) {
                root = Sable.HELPER.getContaining(level, core.getBlockPos());
            }
        }
        if (root == null || root.isRemoved()) {
            return false;
        }
        return target == root || SubLevelHelper.getConnectedChain(root).contains(target);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
