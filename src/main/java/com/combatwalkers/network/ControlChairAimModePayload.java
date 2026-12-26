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
 * Client -> server: the Control Chair pilot toggled direct aim (fire control 1)
 * versus crosshair-assisted aim (fire control 2).
 */
public record ControlChairAimModePayload(BlockPos chairPos, boolean aimAssistEnabled)
        implements CustomPacketPayload {
    public static final Type<ControlChairAimModePayload> TYPE =
            new Type<>(ModRegistry.id("control_chair_aim_mode"));

    public static final StreamCodec<ByteBuf, ControlChairAimModePayload> STREAM_CODEC =
            StreamCodec.composite(
                    BlockPos.STREAM_CODEC, ControlChairAimModePayload::chairPos,
                    ByteBufCodecs.BOOL, ControlChairAimModePayload::aimAssistEnabled,
                    ControlChairAimModePayload::new);

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        registrar.playToServer(TYPE, STREAM_CODEC, ControlChairAimModePayload::handle);
    }

    private static void handle(ControlChairAimModePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)
                    || !(player.level() instanceof ServerLevel level)) {
                return;
            }
            if (Sable.HELPER.distanceSquaredWithSubLevels(level, player.position(),
                    Vec3.atCenterOf(payload.chairPos())) > 4096.0D) {
                return;
            }
            if (!(level.getBlockEntity(payload.chairPos()) instanceof ControlChairBlockEntity chair)
                    || !chair.canPlayerUse(player)) {
                return;
            }
            chair.setAimAssistEnabled(payload.aimAssistEnabled());
            WalkerCoreBlockEntity core = CombatWalkerAimPayload.resolveChairWalker(level, chair);
            if (core instanceof CombatWalkerAccess access && access.isCombatWalker()) {
                access.setAssistAimEnabled(payload.aimAssistEnabled());
                access.clearAssistAim();
            }
        });
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
