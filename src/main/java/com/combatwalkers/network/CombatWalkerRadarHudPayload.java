package com.combatwalkers.network;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.armament.runtime.ArmamentCoordinator;
import com.combatwalkers.client.WalkerRadarHud;
import com.combatwalkers.config.CombatWalkersConfig;
import com.combatwalkers.content.ControlChairBlockEntity;
import com.combatwalkers.entity.ControlChairSeatEntity;
import com.combatwalkers.firecontrol.model.AssistTargetKind;
import com.combatwalkers.firecontrol.sensor.RadarCapability;
import com.combatwalkers.firecontrol.sensor.RadarHudContact;
import com.combatwalkers.firecontrol.sensor.RadarHudSnapshot;
import com.combatwalkers.missile.MissileLock;
import com.combatwalkers.missile.MissileTracker;
import com.combatwalkers.missile.SubLevelContact;
import net.minecraft.world.phys.Vec3;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import io.netty.buffer.ByteBuf;
import io.netty.handler.codec.DecoderException;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Server -> client: transient radar display snapshot for the piloted walker.
 * Radar dots use normalized coordinates. Missile contacts use transient ids
 * plus a Sable member UUID and local point for client-side pose interpolation.
 * Sent only while seated when the snapshot changes.
 */
public record CombatWalkerRadarHudPayload(boolean active, double range, float fovDegrees, float frameYaw,
                                          List<RadarHudContact> contacts, @Nullable Integer primaryId,
                                          boolean allowFriendlyTargets, Set<Integer> friendlyIds, List<MissileLock> locks,
                                          List<SubLevelContact> subLevels) implements CustomPacketPayload {
    public CombatWalkerRadarHudPayload(boolean active, double range, float fovDegrees, float frameYaw,
                                       List<RadarHudContact> contacts) {
        this(active, range, fovDegrees, frameYaw, contacts, null, false, Set.of(), List.of(), List.of());
    }
    public static final int MAX_CONTACTS = RadarCapability.DEFAULT_MAX_TRACKS;
    public static final Type<CombatWalkerRadarHudPayload> TYPE =
            new Type<>(ModRegistry.id("combat_walker_radar_hud"));
    public static final CombatWalkerRadarHudPayload INACTIVE =
            new CombatWalkerRadarHudPayload(false, 0.0D, 0.0F, 0.0F, List.of());
    public static final StreamCodec<ByteBuf, CombatWalkerRadarHudPayload> STREAM_CODEC =
            StreamCodec.of(CombatWalkerRadarHudPayload::encode, CombatWalkerRadarHudPayload::decode);

    public CombatWalkerRadarHudPayload {
        if (!active) {
            range = 0.0D;
            fovDegrees = 0.0F;
            frameYaw = 0.0F;
            contacts = List.of();
            primaryId = null;
            allowFriendlyTargets = false;
            friendlyIds = Set.of();
            locks = List.of();
            subLevels = List.of();
        } else {
            if (locks.size() > MissileTracker.MAX_TARGETS || subLevels.size() > MissileTracker.MAX_TARGETS
                    || friendlyIds.size() > subLevels.size()) {
                throw new IllegalArgumentException("Invalid missile HUD snapshot");
            }
            friendlyIds = Set.copyOf(friendlyIds);
            locks = List.copyOf(locks);
            subLevels = List.copyOf(subLevels);
            if (!Double.isFinite(range) || range <= 0.0D) {
                throw new IllegalArgumentException("radar range must be finite and positive: " + range);
            }
            if (!Float.isFinite(fovDegrees) || fovDegrees <= 0.0F || fovDegrees > 360.0F) {
                throw new IllegalArgumentException("radar fov must be in (0, 360]: " + fovDegrees);
            }
            if (!Float.isFinite(frameYaw)) {
                throw new IllegalArgumentException("radar frameYaw must be finite: " + frameYaw);
            }
            if (contacts == null || contacts.size() > MAX_CONTACTS) {
                throw new IllegalArgumentException("invalid radar contact list");
            }
            contacts = List.copyOf(contacts);
        }
    }

    private record Sent(long epoch, CombatWalkerRadarHudPayload payload) {
    }

    private static final Map<UUID, Sent> LAST_SENT = new HashMap<>();

    private static void encode(ByteBuf buf, CombatWalkerRadarHudPayload payload) {
        buf.writeBoolean(payload.active());
        buf.writeDouble(payload.range());
        buf.writeFloat(payload.fovDegrees());
        buf.writeFloat(payload.frameYaw());
        buf.writeInt(payload.contacts().size());
        for (RadarHudContact contact : payload.contacts()) {
            buf.writeInt(contact.kind().ordinal());
            buf.writeBoolean(contact.observed());
            buf.writeFloat(contact.right());
            buf.writeFloat(contact.forward());
        }
        buf.writeBoolean(payload.primaryId() != null);
        if (payload.primaryId() != null) buf.writeInt(payload.primaryId());
        buf.writeBoolean(payload.allowFriendlyTargets());
        buf.writeShort(payload.locks().size());
        for (MissileLock lock : payload.locks()) {
            buf.writeInt(lock.entityId());
            buf.writeByte(lock.ticks());
            buf.writeBoolean(lock.loaded());
        }
        buf.writeShort(payload.subLevels().size());
        for (SubLevelContact sub : payload.subLevels()) {
            buf.writeInt(sub.id());
            buf.writeBoolean(payload.friendlyIds().contains(sub.id()));
            buf.writeLong(sub.member().getMostSignificantBits());
            buf.writeLong(sub.member().getLeastSignificantBits());
            buf.writeDouble(sub.localPoint().x);
            buf.writeDouble(sub.localPoint().y);
            buf.writeDouble(sub.localPoint().z);
        }
    }

    private static CombatWalkerRadarHudPayload decode(ByteBuf buf) {
        boolean active = buf.readBoolean();
        double range = buf.readDouble();
        float fovDegrees = buf.readFloat();
        float frameYaw = buf.readFloat();
        int count = buf.readInt();
        if (count < 0 || count > MAX_CONTACTS) {
            throw new DecoderException("Invalid radar HUD contact count: " + count);
        }
        AssistTargetKind[] kinds = AssistTargetKind.values();
        List<RadarHudContact> contacts = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            int kindOrdinal = buf.readInt();
            if (kindOrdinal < 0 || kindOrdinal >= kinds.length) {
                throw new DecoderException("Unknown radar HUD target kind: " + kindOrdinal);
            }
            boolean observed = buf.readBoolean();
            float right = buf.readFloat();
            float forward = buf.readFloat();
            try {
                contacts.add(new RadarHudContact(kinds[kindOrdinal], right, forward, observed));
            } catch (RuntimeException ex) {
                throw new DecoderException("Invalid radar HUD contact: " + ex.getMessage(), ex);
            }
        }
        try {
            Integer primaryId = buf.readBoolean() ? buf.readInt() : null;
            boolean allowFriendlyTargets = buf.readBoolean();
            int lockCount = buf.readUnsignedShort();
            if (lockCount > MissileTracker.MAX_TARGETS) throw new DecoderException("Too many missile locks");
            List<MissileLock> locks = new ArrayList<>(lockCount);
            for (int i = 0; i < lockCount; i++) {
                locks.add(new MissileLock(buf.readInt(), buf.readUnsignedByte(), buf.readBoolean()));
            }
            int subCount = buf.readUnsignedShort();
            if (subCount > MissileTracker.MAX_TARGETS) throw new DecoderException("Too many sub-level contacts");
            List<SubLevelContact> subs = new ArrayList<>(subCount);
            Set<Integer> friendlyIds = new HashSet<>();
            for (int i = 0; i < subCount; i++) {
                int id = buf.readInt();
                if (buf.readBoolean()) friendlyIds.add(id);
                subs.add(new SubLevelContact(id, new UUID(buf.readLong(), buf.readLong()),
                        new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble())));
            }
            return new CombatWalkerRadarHudPayload(active, range, fovDegrees, frameYaw, contacts,
                    primaryId, allowFriendlyTargets, friendlyIds, locks, subs);
        } catch (RuntimeException ex) {
            throw new DecoderException("Invalid radar HUD payload: " + ex.getMessage(), ex);
        }
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("4");
        registrar.playToClient(TYPE, STREAM_CODEC, CombatWalkerRadarHudPayload::handle);
    }

    public static void handle(CombatWalkerRadarHudPayload payload, IPayloadContext context) {
        if (!FMLEnvironment.dist.isClient()) {
            return;
        }
        context.enqueueWork(() -> WalkerRadarHud.apply(payload));
    }

    /**
     * Sends the radar snapshot to every active pilot when it changes. Leaving
     * the seat removes the cache entry; a vanished chair sends one INACTIVE
     * packet to an already active client.
     */
    public static void tick(ServerTickEvent.Post event) {
        for (ServerPlayer player : event.getServer().getPlayerList().getPlayers()) {
            UUID playerId = player.getUUID();
            long epoch = PilotHudSession.activeEpoch(player);
            if (epoch == 0L) {
                LAST_SENT.remove(playerId);
                continue;
            }
            Entity vehicle = player.getVehicle();
            if (!(vehicle instanceof ControlChairSeatEntity seat)) {
                LAST_SENT.remove(playerId);
                continue;
            }
            BlockPos chairPos = seat.chairPos();
            if (chairPos == null) {
                LAST_SENT.remove(playerId);
                continue;
            }
            ServerLevel level = player.serverLevel();
            if (!(level.getBlockEntity(chairPos) instanceof ControlChairBlockEntity)) {
                Sent previous = LAST_SENT.remove(playerId);
                if (previous != null && previous.epoch == epoch && previous.payload.active()) {
                    PacketDistributor.sendToPlayer(player, INACTIVE);
                }
                continue;
            }
            CombatWalkerRadarHudPayload payload = forChair(level, chairPos);
            if (shouldSend(playerId, epoch, payload)) {
                PacketDistributor.sendToPlayer(player, payload);
            }
        }
    }

    /** Package-private send gate; a new session epoch always resends. */
    static boolean shouldSend(UUID playerId, long epoch, CombatWalkerRadarHudPayload payload) {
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

    static CombatWalkerRadarHudPayload forChair(ServerLevel level, BlockPos chairPos) {
        if (!(level.getBlockEntity(chairPos) instanceof ControlChairBlockEntity chair)) {
            return INACTIVE;
        }
        WalkerCoreBlockEntity core = CombatWalkerPilotHudPayload.resolveChairWalker(level, chair);
        RadarHudSnapshot snapshot = ArmamentCoordinator.radarSnapshot(core);
        if (snapshot == null) return INACTIVE;
        MissileTracker tracker = ArmamentCoordinator.missileTracker(core);
        if (tracker == null) return fromSnapshot(snapshot);
        return new CombatWalkerRadarHudPayload(true, snapshot.range(), snapshot.fovDegrees(),
                snapshot.frameYaw(), snapshot.contacts(), tracker.primaryId(), CombatWalkersConfig.LOCK_FRIENDLY_MOBS.get(),
                tracker.friendlyIds(), tracker.locks(), tracker.subLevels());
    }

    static CombatWalkerRadarHudPayload fromSnapshot(@Nullable RadarHudSnapshot snapshot) {
        if (snapshot == null) {
            return INACTIVE;
        }
        return new CombatWalkerRadarHudPayload(true, snapshot.range(), snapshot.fovDegrees(),
                snapshot.frameYaw(), snapshot.contacts());
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
