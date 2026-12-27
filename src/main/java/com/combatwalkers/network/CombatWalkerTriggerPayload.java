package com.combatwalkers.network;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.armament.contract.TriggerGroup;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * Client -> server: unified pilot trigger input for the control chair
 * (PLAN 5.2). {@code heldMask} carries the 10-bit trigger mask
 * (PRIMARY/SECONDARY left/right mouse plus the autonomous and fire groups);
 * {@code releaseAll} explicitly releases every key and latch (chair exit,
 * screen opened, pilot stop). Only bits inside {@link TriggerGroup#ALL_MASK}
 * are honoured.
 *
 * <p>This is the only registered mouse-fire input path; the old separate
 * fire-button payload has been removed.</p>
 */
public record CombatWalkerTriggerPayload(BlockPos chairPos, int heldMask, boolean releaseAll)
        implements CustomPacketPayload {
    public static final Type<CombatWalkerTriggerPayload> TYPE =
            new Type<>(ModRegistry.id("combat_walker_trigger"));

    public static final StreamCodec<ByteBuf, CombatWalkerTriggerPayload> STREAM_CODEC =
            StreamCodec.composite(
                    BlockPos.STREAM_CODEC, CombatWalkerTriggerPayload::chairPos,
                    ByteBufCodecs.VAR_INT, CombatWalkerTriggerPayload::heldMask,
                    ByteBufCodecs.BOOL, CombatWalkerTriggerPayload::releaseAll,
                    CombatWalkerTriggerPayload::new);

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        registrar.playToServer(TYPE, STREAM_CODEC, CombatWalkerTriggerPayload::handle);
    }

    private static void handle(CombatWalkerTriggerPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) {
                PilotAuthority.applyTrigger(player, payload.chairPos(), payload.heldMask(), payload.releaseAll());
            }
        });
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
