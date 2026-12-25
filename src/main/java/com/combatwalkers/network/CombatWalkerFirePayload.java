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
 * Client -> server: pilot mouse fire buttons. Left fires the mech-left hand
 * weapon, right fires the mech-right hand weapon.
 */
public record CombatWalkerFirePayload(BlockPos chairPos, boolean left, boolean right) implements CustomPacketPayload {
    public static final Type<CombatWalkerFirePayload> TYPE =
            new Type<>(ModRegistry.id("combat_walker_fire"));

    public static final StreamCodec<ByteBuf, CombatWalkerFirePayload> STREAM_CODEC =
            StreamCodec.composite(
                    BlockPos.STREAM_CODEC, CombatWalkerFirePayload::chairPos,
                    ByteBufCodecs.BOOL, CombatWalkerFirePayload::left,
                    ByteBufCodecs.BOOL, CombatWalkerFirePayload::right,
                    CombatWalkerFirePayload::new);

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        registrar.playToServer(TYPE, STREAM_CODEC, CombatWalkerFirePayload::handle);
    }

    private static void handle(CombatWalkerFirePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)
                    || !(player.level() instanceof ServerLevel level)) {
                return;
            }
            if (Sable.HELPER.distanceSquaredWithSubLevels(level, player.position(),
                    Vec3.atCenterOf(payload.chairPos())) > 144.0D) {
                return;
            }
            if (!(level.getBlockEntity(payload.chairPos()) instanceof ControlChairBlockEntity chair)
                    || !chair.canPlayerUse(player)) {
                return;
            }
            WalkerCoreBlockEntity core = CombatWalkerAimPayload.resolveChairWalker(level, chair);
            if (!(core instanceof CombatWalkerAccess access) || !access.isCombatWalker()) {
                return;
            }
            if (!chair.isFireControlUnlocked()) {
                // Fire-control insurance ON: reject fire input for all weapons.
                access.setFireControlArmed(false);
                access.clearFireHeld();
                return;
            }
            access.setFireControlArmed(true);
            access.setFireHeld(payload.left(), payload.right(), level.getGameTime());
        });
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
