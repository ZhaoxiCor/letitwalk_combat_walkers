package com.combatwalkers.network;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.content.CombatWalkerAccess;
import com.combatwalkers.content.ControlChairBlockEntity;
import dev.letitwalk.content.WalkerCoreBlockEntity;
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
            if (!(context.player() instanceof ServerPlayer player)
                    || !(player.level() instanceof ServerLevel level)) {
                return;
            }
            if (Sable.HELPER.distanceSquaredWithSubLevels(level, player.position(),
                    Vec3.atCenterOf(payload.chairPos())) > 4096.0) {
                return;
            }
            if (level.getBlockEntity(payload.chairPos()) instanceof ControlChairBlockEntity chair
                    && chair.canPlayerUse(player)) {
                chair.setFireControlUnlocked(payload.fireControlUnlocked());
                WalkerCoreBlockEntity core = CombatWalkerAimPayload.resolveChairWalker(level, chair);
                if (core instanceof CombatWalkerAccess access && access.isCombatWalker()) {
                    boolean unlocked = payload.fireControlUnlocked();
                    access.setFireControlArmed(unlocked);
                    if (!unlocked) {
                        access.clearAimTarget();
                        access.clearFireHeld();
                    }
                }
            }
        });
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
