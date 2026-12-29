package com.combatwalkers.network;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.armament.runtime.ArmamentCoordinator;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

public record SwitchMissileTargetPayload(BlockPos chairPos, int entityId) implements CustomPacketPayload {
    private static final Type<SwitchMissileTargetPayload> TYPE = new Type<>(ModRegistry.id("switch_missile_target"));
    private static final StreamCodec<ByteBuf, SwitchMissileTargetPayload> CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, SwitchMissileTargetPayload::chairPos,
            ByteBufCodecs.VAR_INT, SwitchMissileTargetPayload::entityId, SwitchMissileTargetPayload::new);

    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToServer(TYPE, CODEC, (payload, context) -> context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player) || !PilotAuthority.allowRequest(player)) return;
            var pilot = PilotAuthority.requireSeatedPilot(player.serverLevel(), player, payload.chairPos());
            if (pilot != null) ArmamentCoordinator.switchMissileTarget(pilot.core(), player, payload.entityId());
        }));
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
