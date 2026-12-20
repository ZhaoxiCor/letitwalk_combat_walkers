package com.combatwalkers.network;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.content.ControlChairBlockEntity;
import dev.ryanhcode.sable.Sable;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * Client -> server: the chair's pose configuration page toggled walking torso
 * height stabilization.
 */
public record PoseConfigPayload(BlockPos chairPos, boolean torsoHeightStabilization) implements CustomPacketPayload {
    public static final Type<PoseConfigPayload> TYPE = new Type<>(ModRegistry.id("pose_config"));

    public static final StreamCodec<ByteBuf, PoseConfigPayload> STREAM_CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, PoseConfigPayload::chairPos,
            ByteBufCodecs.BOOL, PoseConfigPayload::torsoHeightStabilization,
            PoseConfigPayload::new);

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        registrar.playToServer(TYPE, STREAM_CODEC, PoseConfigPayload::handle);
    }

    public static void handle(PoseConfigPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)
                    || !(player.level() instanceof ServerLevel level)) {
                return;
            }
            if (!(level.getBlockEntity(payload.chairPos()) instanceof ControlChairBlockEntity chair)) {
                return;
            }
            if (Sable.HELPER.distanceSquaredWithSubLevels(level, player.position(),
                    Vec3.atCenterOf(chair.getBlockPos())) > 4096.0) {
                return;
            }
            chair.setTorsoHeightStabilization(payload.torsoHeightStabilization());
        });
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
