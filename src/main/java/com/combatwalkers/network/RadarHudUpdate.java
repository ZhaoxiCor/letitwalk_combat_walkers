package com.combatwalkers.network;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.iff.IffRelation;
import com.combatwalkers.iff.IffService;
import com.combatwalkers.firecontrol.model.AssistTargetKind;
import com.combatwalkers.firecontrol.sensor.RadarCapability;
import com.combatwalkers.firecontrol.sensor.RadarHudContact;
import com.combatwalkers.missile.MissileLock;
import com.combatwalkers.missile.MissileTracker;
import com.mojang.logging.LogUtils;
import io.netty.buffer.ByteBuf;
import io.netty.handler.codec.DecoderException;
import net.minecraft.network.VarInt;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;

/** A reset replaces the whole scope. A reset without a config turns it off. */
public record RadarHudUpdate(int generation, int sequence, boolean reset, @Nullable Config config,
                             @Nullable Sweep sweep, boolean primaryChanged, @Nullable Integer primaryId,
                             @Nullable List<MissileLock> locks, List<Change> changes) implements CustomPacketPayload {
    public static final Type<RadarHudUpdate> TYPE = new Type<>(ModRegistry.id("combat_walker_radar_hud"));
    private static final Logger LOGGER = LogUtils.getLogger();
    public static final StreamCodec<ByteBuf, RadarHudUpdate> STREAM_CODEC =
            StreamCodec.of(RadarHudUpdate::encode, RadarHudUpdate::decode);

    private static final int RESET = 1, CONFIG = 2, SWEEP = 4, PRIMARY = 8, HAS_ID = 16,
            LOCKS = 32, CHANGES = 64, FLAGS_KNOWN = RESET | CONFIG | SWEEP | PRIMARY | HAS_ID | LOCKS | CHANGES;
    private static final int CONFIG_ALLOW_FRIENDLY = 1, CONFIG_SCOPE = 2, CONFIG_MISSILE_RADAR = 4,
            CONFIG_KNOWN = CONFIG_ALLOW_FRIENDLY | CONFIG_SCOPE | CONFIG_MISSILE_RADAR;
    private static final int RELATION_MASK = 3, MEMBER = 4, POINT = 8, NAME = 16;
    private static final StreamCodec<ByteBuf, String> NAME_CODEC = ByteBufCodecs.stringUtf8(IffService.MAX_NAME_LENGTH);
    private static final IffRelation[] RELATIONS = IffRelation.values();
    private static final int MAX_CONTACTS = 2 * MissileTracker.MAX_TARGETS;
    private static final int OBSERVED = 128, LOADED = 128;
    private static final AssistTargetKind[] KINDS = AssistTargetKind.values();

    public record Config(double range, float fovDegrees, boolean allowFriendlyTargets, boolean scope,
                         boolean missileRadar) {
        public Config(double range, float fovDegrees, boolean allowFriendlyTargets) {
            this(range, fovDegrees, allowFriendlyTargets, true, false);
        }

        public Config(double range, float fovDegrees, boolean allowFriendlyTargets, boolean scope) {
            this(range, fovDegrees, allowFriendlyTargets, scope, false);
        }

        public Config {
            if (!Double.isFinite(range) || range <= 0 || !(fovDegrees > 0 && fovDegrees <= 360)) {
                throw new IllegalArgumentException("Invalid radar range or field of view");
            }
        }
    }

    public record Sweep(float frameYaw, List<RadarHudContact> contacts) {
        public Sweep {
            if (!Float.isFinite(frameYaw) || contacts.size() > RadarCapability.DEFAULT_MAX_TRACKS) {
                throw new IllegalArgumentException("Invalid radar sweep");
            }
            contacts = List.copyOf(contacts);
        }
    }

    /** A null name retains the current member's label, an empty string clears it. Entity IDs never carry labels. */
    public record Change(int id, IffRelation relation, @Nullable UUID member, @Nullable Vec3 point,
                         @Nullable String displayName) {
        public Change(int id, IffRelation relation, @Nullable UUID member, @Nullable Vec3 point) {
            this(id, relation, member, point, null);
        }

        public Change {
            if (relation == null || (id >= 0 || relation == IffRelation.EXCLUDED)
                    && (member != null || point != null || displayName != null)
                    || displayName != null && displayName.length() > IffService.MAX_NAME_LENGTH
                    || point != null && (!Double.isFinite(point.x) || !Double.isFinite(point.y)
                    || !Double.isFinite(point.z))) {
                throw new IllegalArgumentException("Invalid radar contact change");
            }
        }

        public boolean remove() { return relation == IffRelation.EXCLUDED; }
    }

    public RadarHudUpdate {
        if (sequence <= 0) throw new IllegalArgumentException("Invalid radar sequence");
        if (!primaryChanged && primaryId != null) throw new IllegalArgumentException("Unexpected primary id");
        if (reset && config == null && (sweep != null || primaryChanged || locks != null || !changes.isEmpty())) {
            throw new IllegalArgumentException("Inactive radar has data");
        }
        if (reset && config != null && (sweep == null || !primaryChanged || locks == null)) {
            throw new IllegalArgumentException("Incomplete radar reset");
        }
        if (locks != null) {
            if (locks.size() > MissileTracker.MAX_TARGETS) throw new IllegalArgumentException("Too many locks");
            locks = List.copyOf(locks);
        }
        if (changes.size() > 2 * MAX_CONTACTS) throw new IllegalArgumentException("Too many changes");
        changes = List.copyOf(changes);
        if (!changes.isEmpty()) {
            var ids = new HashSet<Integer>();
            int removed = 0;
            for (Change change : changes) {
                if (!ids.add(change.id()) || reset && (change.remove() || change.id() < 0 && change.member() == null)) {
                    throw new IllegalArgumentException("Duplicate id or missing reset member");
                }
                if (change.remove()) removed++;
            }
            if (removed > MAX_CONTACTS || changes.size() - removed > MAX_CONTACTS) {
                throw new IllegalArgumentException("Too many radar removals or updates");
            }
        }
    }

    static boolean sameDots(List<RadarHudContact> a, List<RadarHudContact> b) {
        if (a == b) return true;
        if (a.size() != b.size()) return false;
        for (int i = 0; i < a.size(); i++) {
            RadarHudContact x = a.get(i), y = b.get(i);
            if (x.kind() != y.kind() || x.observed() != y.observed() || x.relation() != y.relation()
                    || quantize(x.right()) != quantize(y.right())
                    || quantize(x.forward()) != quantize(y.forward())) return false;
        }
        return true;
    }

    private static int quantize(float coordinate) {
        return Math.round(coordinate * 127.0F);
    }

    private static void encode(ByteBuf buf, RadarHudUpdate update) {
        VarInt.write(buf, update.generation);
        VarInt.write(buf, update.sequence);
        Config config = update.config;
        Sweep sweep = update.sweep;
        buf.writeByte((update.reset ? RESET : 0) | (config != null ? CONFIG : 0)
                | (sweep != null ? SWEEP : 0) | (update.primaryChanged ? PRIMARY : 0)
                | (update.primaryId != null ? HAS_ID : 0) | (update.locks != null ? LOCKS : 0)
                | (!update.changes.isEmpty() ? CHANGES : 0));
        if (config != null) {
            buf.writeDouble(config.range).writeFloat(config.fovDegrees);
            buf.writeByte((config.allowFriendlyTargets ? CONFIG_ALLOW_FRIENDLY : 0)
                    | (config.scope ? CONFIG_SCOPE : 0)
                    | (config.missileRadar ? CONFIG_MISSILE_RADAR : 0));
        }
        if (sweep != null) {
            buf.writeFloat(sweep.frameYaw).writeByte(sweep.contacts.size());
            for (RadarHudContact contact : sweep.contacts) {
                buf.writeByte(contact.kind().ordinal() | (contact.relation().ordinal() << 5) | (contact.observed() ? OBSERVED : 0));
                buf.writeByte(quantize(contact.right()));
                buf.writeByte(quantize(contact.forward()));
            }
        }
        if (update.primaryId != null) writeId(buf, update.primaryId);
        if (update.locks != null) {
            VarInt.write(buf, update.locks.size());
            for (MissileLock lock : update.locks) {
                writeId(buf, lock.entityId());
                buf.writeByte(lock.ticks() | (lock.loaded() ? LOADED : 0));
            }
        }
        if (!update.changes.isEmpty()) {
            VarInt.write(buf, update.changes.size());
            for (Change change : update.changes) {
                writeId(buf, change.id);
                buf.writeByte(change.relation().ordinal()
                        | (change.member != null ? MEMBER : 0) | (change.point != null ? POINT : 0)
                        | (change.displayName != null ? NAME : 0));
                if (change.member != null) {
                    buf.writeLong(change.member.getMostSignificantBits()).writeLong(change.member.getLeastSignificantBits());
                }
                if (change.point != null) buf.writeDouble(change.point.x).writeDouble(change.point.y).writeDouble(change.point.z);
                if (change.displayName != null) NAME_CODEC.encode(buf, change.displayName);
            }
        }
    }

    private static RadarHudUpdate decode(ByteBuf buf) {
        int generation = 0, sequence = 0;
        try {
            generation = VarInt.read(buf);
            sequence = VarInt.read(buf);
            int flags = buf.readUnsignedByte();
            if ((flags & ~FLAGS_KNOWN) != 0) {
                throw new DecoderException("Unknown radar HUD flags");
            }
            Config config = null;
            if ((flags & CONFIG) != 0) {
                double range = buf.readDouble();
                float fov = buf.readFloat();
                int configFlags = buf.readUnsignedByte();
                if ((configFlags & ~CONFIG_KNOWN) != 0) {
                    throw new DecoderException("Unknown radar HUD config flags");
                }
                config = new Config(range, fov, (configFlags & CONFIG_ALLOW_FRIENDLY) != 0,
                        (configFlags & CONFIG_SCOPE) != 0, (configFlags & CONFIG_MISSILE_RADAR) != 0);
            }
            Sweep sweep = (flags & SWEEP) == 0 ? null : readSweep(buf);
            Integer primaryId = (flags & HAS_ID) == 0 ? null : readId(buf);
            List<MissileLock> locks = null;
            if ((flags & LOCKS) != 0) {
                int count = readCount(buf, MissileTracker.MAX_TARGETS);
                locks = new ArrayList<>(count);
                for (int i = 0; i < count; i++) {
                    int id = readId(buf), state = buf.readUnsignedByte();
                    locks.add(new MissileLock(id, state & ~LOADED, (state & LOADED) != 0));
                }
            }
            List<Change> changes = List.of();
            if ((flags & CHANGES) != 0) {
                int count = readCount(buf, 2 * MAX_CONTACTS);
                changes = new ArrayList<>(count);
                for (int i = 0; i < count; i++) {
                    int id = readId(buf), mask = buf.readUnsignedByte();
                    if ((mask & ~(RELATION_MASK | MEMBER | POINT | NAME)) != 0) {
                        throw new DecoderException("Unknown radar change flags");
                    }
                    UUID member = (mask & MEMBER) == 0 ? null : new UUID(buf.readLong(), buf.readLong());
                    Vec3 point = (mask & POINT) == 0 ? null : new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble());
                    String name = (mask & NAME) == 0 ? null : NAME_CODEC.decode(buf);
                    changes.add(new Change(id, RELATIONS[mask & RELATION_MASK], member, point, name));
                }
            }
            return new RadarHudUpdate(generation, sequence, (flags & RESET) != 0, config, sweep,
                    (flags & PRIMARY) != 0, primaryId, locks, changes);
        } catch (RuntimeException ex) {
            LOGGER.warn("[SableRadar][decode] gen={} seq={} unreadBytes={} error={}",
                    generation, sequence, buf.readableBytes(), ex.toString());
            if (ex instanceof DecoderException decoder) throw decoder;
            throw new DecoderException("Invalid radar HUD update", ex);
        }
    }

    private static Sweep readSweep(ByteBuf buf) {
        float yaw = buf.readFloat();
        int count = buf.readUnsignedByte();
        if (count > RadarCapability.DEFAULT_MAX_TRACKS) throw new DecoderException("Too many radar contacts");
        var contacts = new ArrayList<RadarHudContact>(count);
        for (int i = 0; i < count; i++) {
            int packed = buf.readUnsignedByte(), kind = packed & 31;
            if (kind >= KINDS.length) throw new DecoderException("Unknown radar target kind");
            contacts.add(new RadarHudContact(KINDS[kind], buf.readByte() / 127.0F,
                    buf.readByte() / 127.0F, (packed & OBSERVED) != 0, RELATIONS[(packed >>> 5) & RELATION_MASK]));
        }
        return new Sweep(yaw, contacts);
    }

    private static int readCount(ByteBuf buf, int max) {
        int count = VarInt.read(buf);
        if (count < 0 || count > max) throw new DecoderException("Invalid radar list size: " + count);
        return count;
    }

    // ZigZag keeps small negative Sable ids as compact as ordinary entity ids.
    private static void writeId(ByteBuf buf, int id) {
        VarInt.write(buf, (id << 1) ^ (id >> 31));
    }

    private static int readId(ByteBuf buf) {
        int encoded = VarInt.read(buf);
        return (encoded >>> 1) ^ -(encoded & 1);
    }

    @Override
    public Type<RadarHudUpdate> type() {
        return TYPE;
    }
}
