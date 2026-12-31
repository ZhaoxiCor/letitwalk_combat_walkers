package com.combatwalkers.iff;

import com.combatwalkers.config.CombatWalkersConfig;
import com.combatwalkers.content.CombatWalkerAccess;
import com.combatwalkers.content.CombatWalkerHitbox;
import com.combatwalkers.entity.ControlChairSeatEntity;
import com.combatwalkers.firecontrol.compat.sablelife.SableLifeTargetSource;
import com.combatwalkers.firecontrol.policy.TargetClassifier;
import com.combatwalkers.missile.SubLevelGroups;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.WeakHashMap;

/** All sensors ask this server-side service for the observer's view of a target. */
public final class IffService {
    private static final Map<ServerLevel, Set<BlockPos>> CONTROLLERS = new WeakHashMap<>();
    private static final Map<ServerLevel, Index> INDICES = new WeakHashMap<>();

    private IffService() {}

    static void register(ServerLevel level, BlockPos pos) {
        if (CONTROLLERS.computeIfAbsent(level, ignored -> new TreeSet<>()).add(pos.immutable())) invalidate(level);
    }

    static void unregister(ServerLevel level, BlockPos pos) {
        var positions = CONTROLLERS.get(level);
        if (positions != null && positions.remove(pos)) invalidate(level);
    }

    static void invalidate(ServerLevel level) {
        INDICES.remove(level);
    }

    public static void clear() {
        CONTROLLERS.clear();
        INDICES.clear();
        SubLevelGroups.clear();
        if (SableLifeTargetSource.isAvailable()) IffLifeBodies.clear();
    }

    private record Host(Set<UUID> members, boolean combatWalker, boolean operational,
                        @Nullable IffChannels channels) {}

    private static final class Index {
        final long tick;
        final Map<UUID, Host> byMember = new HashMap<>();
        final Map<UUID, Host> byWalker = new HashMap<>();
        final Map<UUID, Host> byCreature = new HashMap<>();
        final Map<BlockPos, Host> observers = new HashMap<>();
        final List<Set<UUID>> ordinary = new ArrayList<>();

        Index(ServerLevel level) {
            tick = level.getGameTime();
            var container = SubLevelContainer.getContainer(level);
            if (container == null) return;
            var topology = SubLevelGroups.scan(level, container);
            // The first controller in natural block-position order wins even if a blueprint
            // or a physical merge introduces more than one controller on the same body.
            Map<UUID, IffChannels> channels = new HashMap<>();
            for (BlockPos pos : CONTROLLERS.getOrDefault(level, Set.of())) {
                var member = memberAt(level, pos);
                var group = member == null ? null : topology.byMember().get(member);
                if (group == null || !level.hasChunkAt(pos)) continue;
                if (level.getBlockEntity(pos) instanceof IffControllerBlockEntity controller && !controller.isRemoved()) {
                    channels.putIfAbsent(group.members().iterator().next(), controller.channels());
                }
            }
            for (var group : topology.groups()) {
                boolean combat = false;
                boolean operational = true;
                UUID walkerId = null;
                for (BlockPos corePos : group.cores()) {
                    WalkerCoreBlockEntity core = WalkerCoreBlockEntity.at(level, corePos);
                    if (core == null || core.isRemoved()) {
                        operational = false;
                    } else if (core instanceof CombatWalkerAccess access && access.isCombatWalker()) {
                        combat = true;
                        walkerId = core.walkerId();
                        var state = access.getCombatWalkerState();
                        operational &= state != null && !state.isDestroyed();
                    }
                }
                if (group.creatureId() != null) {
                    operational &= IffLifeBodies.operational(level, group.creatureId());
                }
                var ids = Collections.unmodifiableSet(group.members());
                Host host = new Host(ids, combat, operational, channels.get(ids.iterator().next()));
                for (UUID member : ids) byMember.put(member, host);
                if (walkerId != null) byWalker.put(walkerId, host);
                if (group.creatureId() != null) byCreature.put(group.creatureId(), host);
                else if (!combat && operational && (host.channels() != null
                        || CombatWalkersConfig.IFF_LOCK_UNIDENTIFIED_STRUCTURES.get())) ordinary.add(ids);
            }
        }
    }

    private static Index index(ServerLevel level) {
        Index index = INDICES.get(level);
        if (index == null || index.tick != level.getGameTime()) {
            index = new Index(level);
            INDICES.put(level, index);
        }
        return index;
    }

    @Nullable
    private static UUID memberAt(ServerLevel level, BlockPos pos) {
        var body = Sable.HELPER.getContaining(level, pos);
        return body == null || body.isRemoved() ? null : body.getUniqueId();
    }

    @Nullable
    private static Host host(ServerLevel level, BlockPos pos) {
        Index index = index(level);
        return index.observers.computeIfAbsent(pos.immutable(), p -> index.byMember.get(memberAt(level, p)));
    }

    public static Set<UUID> members(ServerLevel level, BlockPos pos) {
        Host host = host(level, pos);
        return host == null ? Set.of() : host.members();
    }

    /** A shared key for assignment, while each member retains its own aim point. */
    public static UUID groupId(ServerLevel level, UUID subLevel) {
        Host host = index(level).byMember.get(subLevel);
        return host == null ? subLevel : host.members().iterator().next();
    }

    /** One sorted set per ordinary structure. Walkers and life forms use their dedicated sensor sources. */
    public static List<Set<UUID>> structures(ServerLevel level) {
        return Collections.unmodifiableList(index(level).ordinary);
    }

    public static boolean isCombatWalker(ServerLevel level, BlockPos pos) {
        Host host = host(level, pos);
        return host != null && host.combatWalker();
    }

    public static boolean operational(ServerLevel level, BlockPos pos) {
        Host host = host(level, pos);
        return host != null && host.operational();
    }

    public static IffRelation relation(ServerLevel level, BlockPos observer, UUID targetSubLevel) {
        return identify(host(level, observer), index(level).byMember.get(targetSubLevel));
    }

    public static IffRelation relationToWalker(ServerLevel level, BlockPos observer, UUID walkerId) {
        return identify(host(level, observer), index(level).byWalker.get(walkerId));
    }

    public static IffRelation relationToLife(ServerLevel level, BlockPos observer, UUID creatureId) {
        return identify(host(level, observer), index(level).byCreature.get(creatureId));
    }

    private static IffRelation identify(@Nullable Host observer, @Nullable Host target) {
        if (target == null || observer == target || !target.operational()) return IffRelation.EXCLUDED;
        if (target.combatWalker()) {
            if (!CombatWalkersConfig.IFF_LOCK_COMBAT_WALKERS.get()) return IffRelation.EXCLUDED;
        } else if (target.channels() == null && !CombatWalkersConfig.IFF_LOCK_UNIDENTIFIED_STRUCTURES.get()) {
            return IffRelation.EXCLUDED;
        }
        return target.channels() == null ? IffRelation.NEUTRAL
                : identify(observer, target.channels().channel(), IffRelation.NEUTRAL);
    }

    private static IffRelation identify(@Nullable Host observer, int channel, IffRelation fallback) {
        return observer == null || observer.channels() == null
                ? fallback : observer.channels().identify(channel, fallback);
    }

    public static IffRelation relation(ServerLevel level, BlockPos observer, Entity target) {
        if (!(target instanceof LivingEntity living) || target.level() != level || !living.isAlive()
                || living.isRemoved() || living.isSpectator() || !living.isPickable()
                || living.getVehicle() instanceof ControlChairSeatEntity || living instanceof ArmorStand
                || living instanceof CombatWalkerHitbox) return IffRelation.EXCLUDED;
        if (living instanceof Player player) {
            if (!CombatWalkersConfig.IFF_LOCK_PLAYERS.get() || player.isCreative()) return IffRelation.EXCLUDED;
            return identify(host(level, observer), CombatWalkersConfig.IFF_PLAYER_CHANNEL.get(), IffRelation.NEUTRAL);
        }
        if (!CombatWalkersConfig.IFF_LOCK_MOBS.get()
                || SableLifeTargetSource.isAvailable() && SableLifeTargetSource.isInternalEntity(living)) {
            return IffRelation.EXCLUDED;
        }
        Host owner = host(level, observer);
        return switch (TargetClassifier.classify(living)) {
            case FRIENDLY -> identify(owner, CombatWalkersConfig.IFF_FRIENDLY_MOB_CHANNEL.get(), IffRelation.FRIENDLY);
            case NEUTRAL -> identify(owner, CombatWalkersConfig.IFF_NEUTRAL_MOB_CHANNEL.get(), IffRelation.NEUTRAL);
            case HOSTILE -> identify(owner, CombatWalkersConfig.IFF_HOSTILE_MOB_CHANNEL.get(), IffRelation.HOSTILE);
            case PLAYER -> IffRelation.EXCLUDED;
        };
    }
}
