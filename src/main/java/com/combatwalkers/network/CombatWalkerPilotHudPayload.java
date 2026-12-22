package com.combatwalkers.network;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.client.CombatWalkerPilotHud;
import com.combatwalkers.client.WalkerPilotHeading;
import com.combatwalkers.content.CombatWalkerAccess;
import com.combatwalkers.content.CombatWalkerState;
import com.combatwalkers.content.CombatWalkerTelemetry;
import com.combatwalkers.content.ControlChairBlockEntity;
import com.combatwalkers.entity.ControlChairSeatEntity;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import dev.letitwalk.walker.WalkerTracker;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.SubLevel;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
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
 * Server -> client: live combat walker HUD data and walker front heading for a
 * player seated on a Control Chair. Sent only while seated and only when the
 * payload changes.
 */
public record CombatWalkerPilotHudPayload(boolean active, boolean flying, boolean fireControlUnlocked,
                                          double armor, double maxArmor,
                                          double shield, double maxShield,
                                          double capacitance, double maxCapacitance,
                                          double heat, double maxHeat,
                                          boolean headingActive, float headingYaw,
                                          float altitudeY, float footClearance,
                                          float tiltDeg, float pitchDeg, float rollDeg,
                                          float horizontalSpeed) implements CustomPacketPayload {
    public static final Type<CombatWalkerPilotHudPayload> TYPE =
            new Type<>(ModRegistry.id("combat_walker_pilot_hud"));

    public static final CombatWalkerPilotHudPayload INACTIVE =
            new CombatWalkerPilotHudPayload(false, false, false, 0.0D, 1.0D, 0.0D, 1.0D, 0.0D, 1.0D, 0.0D, 1.0D,
                    false, 0.0F, 0.0F, -1.0F, 0.0F, 0.0F, 0.0F, 0.0F);

    public static final StreamCodec<ByteBuf, CombatWalkerPilotHudPayload> STREAM_CODEC =
            StreamCodec.of(CombatWalkerPilotHudPayload::encode, CombatWalkerPilotHudPayload::decode);

    private static final Map<UUID, CombatWalkerPilotHudPayload> LAST_SENT = new HashMap<>();

    private static void encode(ByteBuf buf, CombatWalkerPilotHudPayload payload) {
        buf.writeBoolean(payload.active());
        buf.writeBoolean(payload.flying());
        buf.writeBoolean(payload.fireControlUnlocked());
        buf.writeDouble(payload.armor());
        buf.writeDouble(payload.maxArmor());
        buf.writeDouble(payload.shield());
        buf.writeDouble(payload.maxShield());
        buf.writeDouble(payload.capacitance());
        buf.writeDouble(payload.maxCapacitance());
        buf.writeDouble(payload.heat());
        buf.writeDouble(payload.maxHeat());
        buf.writeBoolean(payload.headingActive());
        buf.writeFloat(payload.headingYaw());
        buf.writeFloat(payload.altitudeY());
        buf.writeFloat(payload.footClearance());
        buf.writeFloat(payload.tiltDeg());
        buf.writeFloat(payload.pitchDeg());
        buf.writeFloat(payload.rollDeg());
        buf.writeFloat(payload.horizontalSpeed());
    }

    private static CombatWalkerPilotHudPayload decode(ByteBuf buf) {
        return new CombatWalkerPilotHudPayload(buf.readBoolean(), buf.readBoolean(), buf.readBoolean(),
                buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readDouble(),
                buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readDouble(),
                buf.readBoolean(), buf.readFloat(),
                buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readFloat(),
                buf.readFloat());
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        registrar.playToClient(TYPE, STREAM_CODEC, CombatWalkerPilotHudPayload::handle);
    }

    public static void handle(CombatWalkerPilotHudPayload payload, IPayloadContext context) {
        if (!FMLEnvironment.dist.isClient()) {
            return;
        }
        context.enqueueWork(() -> {
            CombatWalkerPilotHud.apply(payload.active(),
                    payload.armor(), payload.maxArmor(), payload.shield(), payload.maxShield(),
                    payload.capacitance(), payload.maxCapacitance(), payload.heat(), payload.maxHeat());
            CombatWalkerPilotHud.applyFlying(payload.flying());
            CombatWalkerPilotHud.applyFireControlUnlocked(payload.fireControlUnlocked());
            CombatWalkerPilotHud.applyTelemetry(payload.altitudeY(), payload.footClearance(),
                    payload.tiltDeg(), payload.pitchDeg(), payload.rollDeg(), payload.horizontalSpeed());
            WalkerPilotHeading.apply(payload.headingActive(), payload.headingYaw());
        });
    }

    public static void tick(ServerTickEvent.Post event) {
        for (ServerPlayer player : event.getServer().getPlayerList().getPlayers()) {
            Entity vehicle = player.getVehicle();
            if (!(vehicle instanceof ControlChairSeatEntity seat)) {
                LAST_SENT.remove(player.getUUID());
                continue;
            }
            BlockPos chairPos = seat.chairPos();
            if (chairPos == null) {
                LAST_SENT.remove(player.getUUID());
                continue;
            }
            CombatWalkerPilotHudPayload payload = forChair(player.serverLevel(), chairPos);
            CombatWalkerPilotHudPayload previous = LAST_SENT.put(player.getUUID(), payload);
            if (!payload.equals(previous)) {
                PacketDistributor.sendToPlayer(player, payload);
            }
        }
    }

    public static void clearPlayer(UUID playerId) {
        LAST_SENT.remove(playerId);
    }

    public static void clearAll() {
        LAST_SENT.clear();
    }

    public static CombatWalkerPilotHudPayload forState(@Nullable CombatWalkerState state) {
        if (state == null || state.isDestroyed()) {
            return INACTIVE;
        }
        return new CombatWalkerPilotHudPayload(true, false, false,
                state.armor(), state.maxArmor(),
                state.shield(), state.maxShield(),
                state.capacitance(), state.maxCapacitance(),
                state.heat(), state.maxHeat(),
                false, 0.0F,
                CombatWalkerTelemetry.IDLE.altitudeY(), CombatWalkerTelemetry.IDLE.footClearance(),
                CombatWalkerTelemetry.IDLE.tiltDeg(), CombatWalkerTelemetry.IDLE.pitchDeg(),
                CombatWalkerTelemetry.IDLE.rollDeg(), CombatWalkerTelemetry.IDLE.horizontalSpeed());
    }

    public static CombatWalkerPilotHudPayload forChair(ServerLevel level, BlockPos chairPos) {
        if (!(level.getBlockEntity(chairPos) instanceof ControlChairBlockEntity chair)) {
            return INACTIVE;
        }
        WalkerCoreBlockEntity core = resolveChairWalker(level, chair);
        boolean headingActive = core != null;
        float headingYaw = headingActive ? walkerHeadingYaw(level, core) : 0.0F;
        CombatWalkerState state = core instanceof CombatWalkerAccess access && access.isCombatWalker()
                ? access.getCombatWalkerState() : null;
        if (state == null || state.isDestroyed()) {
            return new CombatWalkerPilotHudPayload(false, false, chair.isFireControlUnlocked(),
                    0.0D, 1.0D, 0.0D, 1.0D, 0.0D, 1.0D,
                    0.0D, 1.0D, headingActive, headingYaw,
                    CombatWalkerTelemetry.IDLE.altitudeY(), CombatWalkerTelemetry.IDLE.footClearance(),
                    CombatWalkerTelemetry.IDLE.tiltDeg(), CombatWalkerTelemetry.IDLE.pitchDeg(),
                    CombatWalkerTelemetry.IDLE.rollDeg(), CombatWalkerTelemetry.IDLE.horizontalSpeed());
        }
        CombatWalkerTelemetry.Telemetry telemetry = CombatWalkerTelemetry.sample(level, core);
        return new CombatWalkerPilotHudPayload(true, core.flying, chair.isFireControlUnlocked(),
                state.armor(), state.maxArmor(),
                state.shield(), state.maxShield(),
                state.capacitance(), state.maxCapacitance(),
                state.heat(), state.maxHeat(),
                headingActive, headingYaw,
                telemetry.altitudeY(), telemetry.footClearance(),
                telemetry.tiltDeg(), telemetry.pitchDeg(), telemetry.rollDeg(),
                telemetry.horizontalSpeed());
    }

    /**
     * Converts the walker's local core facing through its Sable sub-level pose
     * into a world-space Minecraft yaw (0 = south, 90 = west, 180 = north).
     */
    private static float walkerHeadingYaw(ServerLevel level, WalkerCoreBlockEntity core) {
        Direction facing = core.facing();
        Vec3 local = Vec3.atLowerCornerOf(facing.getNormal());
        SubLevel hull = Sable.HELPER.getContaining(level, core.getBlockPos());
        Vec3 world = hull != null ? hull.logicalPose().transformNormal(local) : local;
        if (world.x * world.x + world.z * world.z < 1.0E-9D) {
            return 0.0F;
        }
        return (float) Math.toDegrees(Math.atan2(-world.x, world.z));
    }

    @Nullable
    private static WalkerCoreBlockEntity resolveChairWalker(ServerLevel level, ControlChairBlockEntity chair) {
        if (chair.linkedWalker != null) {
            WalkerCoreBlockEntity linked = WalkerCoreBlockEntity.linked(level.getServer(), chair.linkedWalker);
            return linked != null && !linked.isRemoved() && linked.isAssembled() ? linked : null;
        }
        SubLevel sub = Sable.HELPER.getContaining(level, chair.getBlockPos());
        BlockPos corePos = sub != null ? WalkerTracker.coreOf(sub) : null;
        WalkerCoreBlockEntity found = corePos != null ? WalkerCoreBlockEntity.at(level, corePos) : null;
        return found != null && !found.isRemoved() && found.isAssembled() ? found : null;
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
