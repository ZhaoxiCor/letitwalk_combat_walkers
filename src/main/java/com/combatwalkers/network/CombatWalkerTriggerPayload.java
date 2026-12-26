package com.combatwalkers.network;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.armament.contract.TriggerGroup;
import com.combatwalkers.content.CombatWalkerAccess;
import com.combatwalkers.content.ControlChairBlockEntity;
import com.combatwalkers.entity.ControlChairSeatEntity;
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
 * Client -> server: unified pilot trigger input for the control chair
 * (PLAN 5.2). {@code heldMask} carries the 10-bit trigger mask
 * (PRIMARY/SECONDARY left/right mouse plus the autonomous and fire groups);
 * {@code releaseAll} explicitly releases every key and latch (chair exit,
 * screen opened, pilot stop). Only bits inside {@link TriggerGroup#ALL_MASK}
 * are honoured.
 *
 * <p>The legacy {@link CombatWalkerFirePayload} stays registered for old
 * paths and tests; the current client only sends this unified payload.</p>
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
            if (!(context.player() instanceof ServerPlayer player)
                    || !(player.level() instanceof ServerLevel level)) {
                return;
            }
            BlockPos chairPos = payload.chairPos();
            if (Sable.HELPER.distanceSquaredWithSubLevels(level, player.position(),
                    Vec3.atCenterOf(chairPos)) > 144.0D) {
                return;
            }
            if (!(level.getBlockEntity(chairPos) instanceof ControlChairBlockEntity chair)
                    || !chair.canPlayerUse(player)) {
                return;
            }
            // Only the pilot actually sitting in this chair's seat may drive its
            // trigger groups, so bystanders cannot switch autonomous groups on.
            if (!(player.getVehicle() instanceof ControlChairSeatEntity seat)
                    || !chairPos.equals(seat.chairPos())) {
                return;
            }
            WalkerCoreBlockEntity core = CombatWalkerAimPayload.resolveChairWalker(level, chair);
            if (!(core instanceof CombatWalkerAccess access) || !access.isCombatWalker()) {
                return;
            }
            if (payload.releaseAll() || !chair.isFireControlUnlocked()) {
                // Explicit release or fire-control insurance ON: never arm, clear
                // every held key and latch on the walker.
                access.setFireControlArmed(false);
                access.clearPilotTriggers();
                return;
            }
            access.setFireControlArmed(true);
            access.setPilotTriggerMask(payload.heldMask() & TriggerGroup.ALL_MASK, level.getGameTime());
        });
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
