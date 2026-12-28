package com.combatwalkers.network;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.content.CombatWalkerAccess;
import com.combatwalkers.content.ControlChairBlockEntity;
import com.combatwalkers.content.WalkerEquipmentRules;
import dev.letitwalk.content.WalkerCoreBlockEntity;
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
import org.jetbrains.annotations.Nullable;

/**
 * Client -> server: the Control Chair pilot's current mouse crosshair target
 * in world space. Stored transiently on the linked combat walker core only
 * while the chair's fire control unlock is ON.
 */
public record CombatWalkerAimPayload(BlockPos chairPos, boolean hasTarget, Vec3 target) implements CustomPacketPayload {
    public static final Type<CombatWalkerAimPayload> TYPE =
            new Type<>(ModRegistry.id("combat_walker_aim"));

    public static final StreamCodec<ByteBuf, CombatWalkerAimPayload> STREAM_CODEC =
            StreamCodec.of(CombatWalkerAimPayload::encode, CombatWalkerAimPayload::decode);

    private static void encode(ByteBuf buf, CombatWalkerAimPayload payload) {
        BlockPos.STREAM_CODEC.encode(buf, payload.chairPos());
        buf.writeBoolean(payload.hasTarget());
        buf.writeDouble(payload.target().x);
        buf.writeDouble(payload.target().y);
        buf.writeDouble(payload.target().z);
    }

    private static CombatWalkerAimPayload decode(ByteBuf buf) {
        return new CombatWalkerAimPayload(
                BlockPos.STREAM_CODEC.decode(buf),
                buf.readBoolean(),
                new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble()));
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        registrar.playToServer(TYPE, STREAM_CODEC, CombatWalkerAimPayload::handle);
    }

    public static void handle(CombatWalkerAimPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) {
                PilotAuthority.applyAim(player, payload.chairPos(), payload.hasTarget(), payload.target());
            }
        });
    }

    /**
     * Stores or clears the walker aim target, gated by the chair's fire-control
     * unlock setting. While locked, any stored target is cleared so arms keep
     * stock motion.
     */
    public static void applyAim(ControlChairBlockEntity chair, @Nullable WalkerCoreBlockEntity core,
                                CombatWalkerAccess access,
                                boolean hasTarget, Vec3 target, long gameTime) {
        if (access == null) {
            return;
        }
        boolean assistAvailable = WalkerEquipmentRules.hasAuxiliaryLock(core);
        if (chair != null && chair.isAimAssistEnabled() && !assistAvailable) {
            chair.setAimAssistEnabled(false);
        }
        access.setAssistAimEnabled(chair != null && chair.isAimAssistEnabled() && assistAvailable);
        boolean armed = chair != null && chair.isFireControlUnlocked();
        access.setFireControlArmed(armed);
        if (!armed) {
            // Insurance ON: hands do not aim the crosshair and weapons cannot fire.
            access.clearAimTarget();
            access.clearFireHeld();
            return;
        }
        if (hasTarget && Double.isFinite(target.x) && Double.isFinite(target.y)
                && Double.isFinite(target.z)) {
            access.setAimTarget(target, gameTime);
        } else {
            access.clearAimTarget();
        }
    }

    @Nullable
    public static WalkerCoreBlockEntity resolveChairWalker(ServerLevel level, ControlChairBlockEntity chair) {
        return chair == null ? null : chair.resolveWalker(level);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
