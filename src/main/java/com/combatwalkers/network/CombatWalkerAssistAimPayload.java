package com.combatwalkers.network;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.client.CombatWalkerPilotHud;
import com.combatwalkers.content.CombatWalkerAccess;
import com.combatwalkers.content.ControlChairBlockEntity;
import com.combatwalkers.content.WalkerEquipmentRules;
import com.combatwalkers.firecontrol.model.AssistAimState;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Server -> client: crosshair-assist mode and current locked target box.
 * Sent only while a player is seated on a control chair and only on change.
 */
public record CombatWalkerAssistAimPayload(boolean enabled, boolean hasTarget,
                                           double minX, double minY, double minZ,
                                           double maxX, double maxY, double maxZ)
        implements CustomPacketPayload {
    public static final Type<CombatWalkerAssistAimPayload> TYPE =
            new Type<>(ModRegistry.id("combat_walker_assist_aim"));

    public static final CombatWalkerAssistAimPayload INACTIVE =
            new CombatWalkerAssistAimPayload(false, false, 0.0D, 0.0D, 0.0D, 0.0D, 0.0D, 0.0D);

    public static final StreamCodec<ByteBuf, CombatWalkerAssistAimPayload> STREAM_CODEC =
            StreamCodec.of(CombatWalkerAssistAimPayload::encode, CombatWalkerAssistAimPayload::decode);

    private record Sent(long epoch, CombatWalkerAssistAimPayload payload) {
    }

    private static final Map<UUID, Sent> LAST_SENT = new HashMap<>();

    private static void encode(ByteBuf buf, CombatWalkerAssistAimPayload payload) {
        buf.writeBoolean(payload.enabled());
        buf.writeBoolean(payload.hasTarget());
        buf.writeDouble(payload.minX());
        buf.writeDouble(payload.minY());
        buf.writeDouble(payload.minZ());
        buf.writeDouble(payload.maxX());
        buf.writeDouble(payload.maxY());
        buf.writeDouble(payload.maxZ());
    }

    private static CombatWalkerAssistAimPayload decode(ByteBuf buf) {
        return new CombatWalkerAssistAimPayload(
                buf.readBoolean(), buf.readBoolean(),
                buf.readDouble(), buf.readDouble(), buf.readDouble(),
                buf.readDouble(), buf.readDouble(), buf.readDouble());
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        registrar.playToClient(TYPE, STREAM_CODEC, CombatWalkerAssistAimPayload::handle);
    }

    public static void handle(CombatWalkerAssistAimPayload payload, IPayloadContext context) {
        if (!FMLEnvironment.dist.isClient()) {
            return;
        }
        context.enqueueWork(() -> CombatWalkerPilotHud.applyAssistAim(
                payload.enabled(), payload.hasTarget(),
                payload.minX(), payload.minY(), payload.minZ(),
                payload.maxX(), payload.maxY(), payload.maxZ()));
    }

    public static void tick(ServerTickEvent.Post event) {
        for (ServerPlayer player : event.getServer().getPlayerList().getPlayers()) {
            long epoch = PilotHudSession.activeEpoch(player);
            if (epoch == 0L) {
                LAST_SENT.remove(player.getUUID());
                continue;
            }
            Entity vehicle = player.getVehicle();
            if (!(vehicle instanceof com.combatwalkers.entity.ControlChairSeatEntity seat)
                    || seat.chairPos() == null) {
                LAST_SENT.remove(player.getUUID());
                continue;
            }
            disableAimAssistWithoutController(player.serverLevel(), seat.chairPos());
            CombatWalkerAssistAimPayload payload = forChair(player.serverLevel(), seat.chairPos());
            if (shouldSend(player.getUUID(), epoch, payload)) {
                PacketDistributor.sendToPlayer(player, payload);
            }
        }
    }

    /**
     * Removing the auxiliary lock controller disables an already-enabled chair
     * assist setting for the current pilot, so reinstalling the controller
     * later does not silently resume assisted aiming.
     */
    private static void disableAimAssistWithoutController(ServerLevel level, BlockPos chairPos) {
        if (!(level.getBlockEntity(chairPos) instanceof ControlChairBlockEntity chair)
                || !chair.isAimAssistEnabled()) {
            return;
        }
        WalkerCoreBlockEntity core = CombatWalkerAimPayload.resolveChairWalker(level, chair);
        CombatWalkerAccess access = core instanceof CombatWalkerAccess combatAccess
                && combatAccess.isCombatWalker() ? combatAccess : null;
        if (WalkerEquipmentRules.hasAuxiliaryLock(access)) {
            return;
        }
        chair.setAimAssistEnabled(false);
        if (access != null) {
            access.setAssistAimEnabled(false);
            access.clearAssistAim();
        }
    }

    /** Package-private send gate; a new session epoch is always a full resend. */
    static boolean shouldSend(UUID playerId, long epoch, CombatWalkerAssistAimPayload payload) {
        Sent previous = LAST_SENT.get(playerId);
        if (previous != null && previous.epoch == epoch && previous.payload.equals(payload)) {
            return false;
        }
        LAST_SENT.put(playerId, new Sent(epoch, payload));
        return true;
    }

    static long cachedEpoch(UUID playerId) {
        Sent sent = LAST_SENT.get(playerId);
        return sent == null ? 0L : sent.epoch;
    }

    public static CombatWalkerAssistAimPayload forChair(ServerLevel level, BlockPos chairPos) {
        if (!(level.getBlockEntity(chairPos) instanceof ControlChairBlockEntity chair)) {
            return INACTIVE;
        }
        WalkerCoreBlockEntity core = CombatWalkerAimPayload.resolveChairWalker(level, chair);
        CombatWalkerAccess access = core instanceof CombatWalkerAccess combatAccess
                && combatAccess.isCombatWalker() ? combatAccess : null;
        if (!chair.isAimAssistEnabled() || !WalkerEquipmentRules.hasAuxiliaryLock(access)) {
            return INACTIVE;
        }
        if (!chair.isFireControlUnlocked()) {
            return new CombatWalkerAssistAimPayload(true, false, 0.0D, 0.0D, 0.0D, 0.0D, 0.0D, 0.0D);
        }
        if (access != null && access.isAssistAimEnabled()) {
            AssistAimState state = access.getAssistAimState(level.getGameTime());
            if (state != null) {
                AABB bounds = state.bounds();
                return new CombatWalkerAssistAimPayload(true, true,
                        bounds.minX, bounds.minY, bounds.minZ,
                        bounds.maxX, bounds.maxY, bounds.maxZ);
            }
        }
        return new CombatWalkerAssistAimPayload(true, false, 0.0D, 0.0D, 0.0D, 0.0D, 0.0D, 0.0D);
    }

    public static void clearPlayer(UUID playerId) {
        LAST_SENT.remove(playerId);
    }

    public static void clearAll() {
        LAST_SENT.clear();
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
