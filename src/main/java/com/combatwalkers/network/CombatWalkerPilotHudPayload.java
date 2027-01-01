package com.combatwalkers.network;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.client.CombatWalkerPilotHud;
import com.combatwalkers.client.WalkerPilotHeading;
import com.combatwalkers.content.CombatWalkerAccess;
import com.combatwalkers.content.CombatWalkerState;
import com.combatwalkers.content.CombatWalkerTelemetry;
import com.combatwalkers.content.ControlChairBlockEntity;
import com.combatwalkers.content.WalkerFirearm;
import com.combatwalkers.content.WalkerLavaStorage;
import com.combatwalkers.content.WalkerWeaponState;
import com.combatwalkers.content.WalkerWeaponSystem;
import com.combatwalkers.entity.ControlChairSeatEntity;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.SubLevel;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.VarLong;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import org.jetbrains.annotations.Nullable;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Server -> client: live combat walker HUD data, hand weapon state/ammo and
 * walker front heading for a player seated on a Control Chair. Sent only while
 * seated and only when the payload changes.
 */
public record CombatWalkerPilotHudPayload(boolean active, boolean flying, boolean fireControlUnlocked,
                                          int maxSpeedGear,
                                          double armor, double maxArmor,
                                          double shield, double maxShield,
                                          double capacitance, double maxCapacitance,
                                          double heat, double maxHeat, boolean overheated,
                                          WalkerLavaStorage lava,
                                          boolean headingActive, float headingYaw,
                                          float altitudeY, float footClearance,
                                          float tiltDeg, float pitchDeg, float rollDeg,
                                          float horizontalSpeed,
                                          String leftWeaponId, int leftAmmo, int leftMaxAmmo, int leftReloadTicks,
                                          String rightWeaponId, int rightAmmo, int rightMaxAmmo, int rightReloadTicks)
        implements CustomPacketPayload {
    public static final Type<CombatWalkerPilotHudPayload> TYPE =
            new Type<>(ModRegistry.id("combat_walker_pilot_hud"));

    public static final CombatWalkerPilotHudPayload INACTIVE =
            new CombatWalkerPilotHudPayload(false, false, false, 1, 0.0D, 1.0D, 0.0D, 1.0D, 0.0D, 1.0D, 0.0D, 1.0D,
                    false, WalkerLavaStorage.NONE, false, 0.0F, 0.0F, -1.0F, 0.0F, 0.0F, 0.0F, 0.0F,
                    "", 0, 0, 0, "", 0, 0, 0);

    public static final StreamCodec<ByteBuf, CombatWalkerPilotHudPayload> STREAM_CODEC =
            StreamCodec.of(CombatWalkerPilotHudPayload::encode, CombatWalkerPilotHudPayload::decode);

    private record Sent(long epoch, CombatWalkerPilotHudPayload payload) {
    }

    private static final Map<UUID, Sent> LAST_SENT = new HashMap<>();

    private record HandData(String weaponId, int ammo, int maxAmmo, int reloadTicks) {
        private static final HandData EMPTY = new HandData("", 0, 0, 0);
    }

    private static void encode(ByteBuf buf, CombatWalkerPilotHudPayload payload) {
        buf.writeBoolean(payload.active());
        buf.writeBoolean(payload.flying());
        buf.writeBoolean(payload.fireControlUnlocked());
        buf.writeInt(payload.maxSpeedGear());
        buf.writeDouble(payload.armor());
        buf.writeDouble(payload.maxArmor());
        buf.writeDouble(payload.shield());
        buf.writeDouble(payload.maxShield());
        buf.writeDouble(payload.capacitance());
        buf.writeDouble(payload.maxCapacitance());
        buf.writeDouble(payload.heat());
        buf.writeDouble(payload.maxHeat());
        buf.writeBoolean(payload.overheated());
        VarLong.write(buf, payload.lava().amountMb());
        VarLong.write(buf, payload.lava().capacityMb());
        buf.writeBoolean(payload.lava().infinite());
        buf.writeBoolean(payload.headingActive());
        buf.writeFloat(payload.headingYaw());
        buf.writeFloat(payload.altitudeY());
        buf.writeFloat(payload.footClearance());
        buf.writeFloat(payload.tiltDeg());
        buf.writeFloat(payload.pitchDeg());
        buf.writeFloat(payload.rollDeg());
        buf.writeFloat(payload.horizontalSpeed());
        writeString(buf, payload.leftWeaponId());
        buf.writeInt(payload.leftAmmo());
        buf.writeInt(payload.leftMaxAmmo());
        buf.writeInt(payload.leftReloadTicks());
        writeString(buf, payload.rightWeaponId());
        buf.writeInt(payload.rightAmmo());
        buf.writeInt(payload.rightMaxAmmo());
        buf.writeInt(payload.rightReloadTicks());
    }

    private static void writeString(ByteBuf buf, String value) {
        byte[] bytes = value == null ? new byte[0] : value.getBytes(StandardCharsets.UTF_8);
        buf.writeInt(bytes.length);
        buf.writeBytes(bytes);
    }

    private static String readString(ByteBuf buf) {
        int length = buf.readInt();
        if (length <= 0 || length > 4096) {
            return "";
        }
        byte[] bytes = new byte[length];
        buf.readBytes(bytes);
        return new String(bytes, StandardCharsets.UTF_8);
    }

    private static CombatWalkerPilotHudPayload decode(ByteBuf buf) {
        return new CombatWalkerPilotHudPayload(buf.readBoolean(), buf.readBoolean(), buf.readBoolean(),
                buf.readInt(),
                buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readDouble(),
                buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readDouble(),
                buf.readBoolean(), new WalkerLavaStorage(VarLong.read(buf), VarLong.read(buf), buf.readBoolean()),
                buf.readBoolean(), buf.readFloat(),
                buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readFloat(),
                buf.readFloat(),
                readString(buf), buf.readInt(), buf.readInt(), buf.readInt(),
                readString(buf), buf.readInt(), buf.readInt(), buf.readInt());
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("3");
        registrar.playToClient(TYPE, STREAM_CODEC, CombatWalkerPilotHudPayload::handle);
    }

    public static void handle(CombatWalkerPilotHudPayload payload, IPayloadContext context) {
        if (!FMLEnvironment.dist.isClient()) {
            return;
        }
        context.enqueueWork(() -> {
            CombatWalkerPilotHud.apply(payload.active(),
                    payload.armor(), payload.maxArmor(), payload.shield(), payload.maxShield(),
                    payload.capacitance(), payload.maxCapacitance(), payload.heat(), payload.maxHeat(),
                    payload.overheated(), payload.maxSpeedGear());
            CombatWalkerPilotHud.applyLava(payload.lava().amountMb(), payload.lava().capacityMb(),
                    payload.lava().infinite());
            CombatWalkerPilotHud.applyFlying(payload.flying());
            CombatWalkerPilotHud.applyFireControlUnlocked(payload.fireControlUnlocked());
            CombatWalkerPilotHud.applyTelemetry(payload.altitudeY(), payload.footClearance(),
                    payload.tiltDeg(), payload.pitchDeg(), payload.rollDeg(), payload.horizontalSpeed());
            CombatWalkerPilotHud.applyHandWeapons(
                    payload.leftWeaponId(), payload.leftAmmo(), payload.leftMaxAmmo(), payload.leftReloadTicks(),
                    payload.rightWeaponId(), payload.rightAmmo(), payload.rightMaxAmmo(), payload.rightReloadTicks());
            WalkerPilotHeading.apply(payload.headingActive(), payload.headingYaw());
        });
    }

    public static void tick(ServerTickEvent.Post event) {
        for (ServerPlayer player : event.getServer().getPlayerList().getPlayers()) {
            long epoch = PilotHudSession.activeEpoch(player);
            if (epoch == 0L) {
                LAST_SENT.remove(player.getUUID());
                continue;
            }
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
            if (shouldSend(player.getUUID(), epoch, payload)) {
                PacketDistributor.sendToPlayer(player, payload);
            }
        }
    }

    /** Package-private send gate; a new session epoch is always a full resend. */
    static boolean shouldSend(UUID playerId, long epoch, CombatWalkerPilotHudPayload payload) {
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
        return new CombatWalkerPilotHudPayload(true, false, false, state.maxSpeedGear(),
                state.armor(), state.maxArmor(),
                state.shield(), state.maxShield(),
                state.capacitance(), state.maxCapacitance(),
                state.heat(), state.maxHeat(), state.isOverheated(),
                WalkerLavaStorage.NONE, false, 0.0F,
                CombatWalkerTelemetry.IDLE.altitudeY(), CombatWalkerTelemetry.IDLE.footClearance(),
                CombatWalkerTelemetry.IDLE.tiltDeg(), CombatWalkerTelemetry.IDLE.pitchDeg(),
                CombatWalkerTelemetry.IDLE.rollDeg(), CombatWalkerTelemetry.IDLE.horizontalSpeed(),
                "", 0, 0, 0, "", 0, 0, 0);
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
            return new CombatWalkerPilotHudPayload(false, false, chair.isFireControlUnlocked(), 1,
                    0.0D, 1.0D, 0.0D, 1.0D, 0.0D, 1.0D,
                    0.0D, 1.0D, false, WalkerLavaStorage.NONE, headingActive, headingYaw,
                    CombatWalkerTelemetry.IDLE.altitudeY(), CombatWalkerTelemetry.IDLE.footClearance(),
                    CombatWalkerTelemetry.IDLE.tiltDeg(), CombatWalkerTelemetry.IDLE.pitchDeg(),
                    CombatWalkerTelemetry.IDLE.rollDeg(), CombatWalkerTelemetry.IDLE.horizontalSpeed(),
                    "", 0, 0, 0, "", 0, 0, 0);
        }
        HandData left = HandData.EMPTY;
        HandData right = HandData.EMPTY;
        if (core instanceof CombatWalkerAccess access && access.getWeaponState() != null) {
            WalkerWeaponState weapons = access.getWeaponState();
            WalkerWeaponSystem.HandSlots hands = WalkerWeaponSystem.handSlots(core);
            left = handData(weapons, hands.left());
            right = handData(weapons, hands.right());
        }
        CombatWalkerTelemetry.Telemetry telemetry = CombatWalkerTelemetry.sample(level, core);
        return new CombatWalkerPilotHudPayload(true, core.flying, chair.isFireControlUnlocked(), state.maxSpeedGear(),
                state.armor(), state.maxArmor(),
                state.shield(), state.maxShield(),
                state.capacitance(), state.maxCapacitance(),
                state.heat(), state.maxHeat(), state.isOverheated(),
                state.lavaStorage(level.getGameTime()), headingActive, headingYaw,
                telemetry.altitudeY(), telemetry.footClearance(),
                telemetry.tiltDeg(), telemetry.pitchDeg(), telemetry.rollDeg(),
                telemetry.horizontalSpeed(),
                left.weaponId(), left.ammo(), left.maxAmmo(), left.reloadTicks(),
                right.weaponId(), right.ammo(), right.maxAmmo(), right.reloadTicks());
    }

    private static HandData handData(WalkerWeaponState weapons, @Nullable BlockPos handPos) {
        if (weapons == null || handPos == null) {
            return HandData.EMPTY;
        }
        ItemStack stack = weapons.weapon(handPos);
        if (stack.isEmpty()) {
            return HandData.EMPTY;
        }
        String id = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        int max = 0;
        if (stack.getItem() instanceof WalkerFirearm firearm) {
            max = firearm.magazineSize(stack);
        }
        WalkerWeaponState.HandEntry entry = weapons.handEntry(handPos);
        int ammo = entry == null ? 0 : entry.magazine();
        int reload = entry == null ? 0 : entry.reloadTicks();
        return new HandData(id, ammo, max, reload);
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
    static WalkerCoreBlockEntity resolveChairWalker(ServerLevel level, ControlChairBlockEntity chair) {
        return chair.resolveWalker(level);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
