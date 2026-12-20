package com.combatwalkers.network;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.content.ControlChairBlockEntity;
import dev.ryanhcode.sable.Sable;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * Client -> server: reopen the 104-key keymap screen after finishing face marking.
 */
public record OpenChairMenuPayload(BlockPos pos) implements CustomPacketPayload {
    public static final Type<OpenChairMenuPayload> TYPE =
            new Type<>(ModRegistry.id("open_chair_menu"));

    public static final StreamCodec<ByteBuf, OpenChairMenuPayload> STREAM_CODEC = StreamCodec.of(
            (buf, payload) -> BlockPos.STREAM_CODEC.encode(buf, payload.pos()),
            buf -> new OpenChairMenuPayload(BlockPos.STREAM_CODEC.decode(buf)));

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        registrar.playToServer(TYPE, STREAM_CODEC, OpenChairMenuPayload::handle);
    }

    public static void handle(OpenChairMenuPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)
                    || !(player.level() instanceof ServerLevel level)) {
                return;
            }
            if (level.getBlockEntity(payload.pos()) instanceof ControlChairBlockEntity chair
                    && Sable.HELPER.distanceSquaredWithSubLevels(level, player.position(),
                    Vec3.atCenterOf(payload.pos())) <= 4096.0) {
                player.openMenu(chair, buf -> {
                    buf.writeBlockPos(payload.pos());
                    buf.writeBoolean(chair.isTorsoHeightStabilization());
                });
            }
        });
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
