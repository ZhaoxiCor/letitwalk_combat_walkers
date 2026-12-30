package com.combatwalkers.firecontrol.policy;

import com.combatwalkers.config.CombatWalkersConfig;
import com.combatwalkers.content.CombatWalkerHitbox;
import com.combatwalkers.entity.ControlChairSeatEntity;
import com.combatwalkers.firecontrol.compat.sablelife.SableLifeTargetSource;
import com.combatwalkers.firecontrol.model.AssistTargetKey;
import com.combatwalkers.firecontrol.model.AssistTargetKind;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;
import java.util.UUID;

/**
 * Neutral identification-friend-or-foe policy for autonomous engagement
 * (§14.6). It never knows a weapon: it only answers whether a tracked target
 * may be engaged at all.
 *
 * <ul>
 *     <li>Never: the walker itself, its pilot, anyone riding a control chair,
 *     SableLife internal hitbox proxies, armor stands and spectators.</li>
 *     <li>SableLife: a living, operational creature core is engageable by
 *     default; the scan source only emits such cores.</li>
 *     <li>Other players: not engaged by default. Only when the server has PvP
 *     enabled and a policy explicitly allows players.</li>
 *     <li>Neutral living mobs are engaged by default; friendly/passive mobs
 *     are not. The targeting switches in {@link CombatWalkersConfig}
 *     independently allow players, neutral mobs, friendly/passive mobs and
 *     other combat walkers for crosshair aim assist and autonomous turrets.</li>
 *     <li>Other combat walkers: not engaged by default (the sensor already
 *     excludes this walker's own id and sub-levels). They require the explicit
 *     {@code lockCombatWalkers} switch. Once allowed, autonomous engagement
 *     additionally excludes a walker whose current seated pilot shares the
 *     firing pilot's scoreboard team; an uncrewed or unteamed-pilot walker
 *     remains engageable. Crosshair aim assist applies the switch but not the
 *     autonomous-only team rule.</li>
 *     <li>Never: entities on the pilot's own scoreboard team.</li>
 * </ul>
 */
public final class EngagementPolicy {
    /** Code defaults: neutral mobs allowed; players, friendly mobs and other combat walkers denied. */
    public static final EngagementPolicy DEFAULT = new EngagementPolicy(false, true, false, false);

    private final boolean allowPlayers;
    private final boolean allowNeutral;
    private final boolean allowFriendly;
    private final boolean allowCombatWalkers;

    public EngagementPolicy(boolean allowPlayers) {
        this(allowPlayers, true, false, false);
    }

    public EngagementPolicy(boolean allowPlayers, boolean allowNeutral, boolean allowFriendly) {
        this(allowPlayers, allowNeutral, allowFriendly, false);
    }

    public EngagementPolicy(boolean allowPlayers, boolean allowNeutral, boolean allowFriendly,
                            boolean allowCombatWalkers) {
        this.allowPlayers = allowPlayers;
        this.allowNeutral = allowNeutral;
        this.allowFriendly = allowFriendly;
        this.allowCombatWalkers = allowCombatWalkers;
    }

    /** Reads the live COMMON config; changes take effect on the next server tick. */
    public static EngagementPolicy fromConfig() {
        return new EngagementPolicy(CombatWalkersConfig.LOCK_PLAYERS.get(),
                CombatWalkersConfig.LOCK_NEUTRAL_MOBS.get(),
                CombatWalkersConfig.LOCK_FRIENDLY_MOBS.get(),
                CombatWalkersConfig.LOCK_COMBAT_WALKERS.get());
    }

    public boolean allowsPlayers() {
        return allowPlayers;
    }

    public boolean allowsNeutral() {
        return allowNeutral;
    }

    public boolean allowsFriendly() {
        return allowFriendly;
    }

    public boolean allowsCombatWalkers() {
        return allowCombatWalkers;
    }

    /** Convenience overload that resolves the pilot's own scoreboard team. */
    public boolean isEngageable(ServerLevel level, WalkerCoreBlockEntity selfCore, @Nullable UUID pilotId,
                                AssistTargetKey key) {
        return isEngageable(level, selfCore, pilotId, pilotTeam(level, pilotId), key);
    }

    @Nullable
    public static String pilotTeam(ServerLevel level, @Nullable UUID pilotId) {
        if (pilotId == null || level.getServer() == null) return null;
        var pilot = level.getServer().getPlayerList().getPlayer(pilotId);
        return pilot == null ? null : teamOf(level, pilot);
    }

    /**
     * Whether {@code key} may be engaged right now on {@code level}.
     *
     * @param pilotId  UUID of the pilot to never engage (may be null)
     * @param ownTeam  scoreboard team of the pilot, or null when unteamed
     */
    public boolean isEngageable(ServerLevel level, WalkerCoreBlockEntity selfCore, @Nullable UUID pilotId,
                                @Nullable String ownTeam, AssistTargetKey key) {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(selfCore, "selfCore");
        Objects.requireNonNull(key, "key");
        if (pilotId != null && key.id().equals(pilotId)) {
            return false;
        }
        AssistTargetKind kind = key.kind();
        if (kind == AssistTargetKind.SABLELIFE) {
            // The SableLife source only emits operational, living creature
            // cores; internal EntityHitbox proxies never reach the track table.
            return SableLifeTargetSource.isAvailable();
        }
        if (kind == AssistTargetKind.COMBAT_WALKER) {
            // Other combat walkers are opt-in. The sensor excludes this
            // walker's id and sub-levels; autonomous engagement additionally
            // applies the seated-pilot team rule below.
            return allowCombatWalkers;
        }
        Entity entity = level.getEntity(key.id());
        if (!(entity instanceof LivingEntity living) || entity instanceof CombatWalkerHitbox) {
            // The server-only hitbox proxy is an internal damage receiver for a
            // walker, never a target of its own or any other fire-control system.
            return false;
        }
        return allowsLivingTarget(level, living, pilotId, ownTeam);
    }

    /**
     * Autonomous-engagement IFF. Applies the shared engagement policy and, for
     * an allowed combat walker, excludes it only when that walker has an actual
     * seated control-chair pilot on the firing pilot's scoreboard team.
     * Disabled combat-walker locking always denies. Once enabled, uncrewed
     * walkers and pilots without a team keep the ordinary policy result. Aim
     * assist must keep using
     * {@link #isEngageable(ServerLevel, WalkerCoreBlockEntity, UUID, String, AssistTargetKey)}.
     */
    public boolean isEngageableForAutonomous(ServerLevel level, WalkerCoreBlockEntity selfCore,
                                              @Nullable UUID pilotId, @Nullable String ownTeam,
                                              AssistTargetKey key) {
        if (!isEngageable(level, selfCore, pilotId, ownTeam, key)) {
            return false;
        }
        if (key.kind() != AssistTargetKind.COMBAT_WALKER || ownTeam == null) {
            return true;
        }
        var server = level.getServer();
        return server == null || autonomousTeamAllows(level, ownTeam, key,
                server.getPlayerList().getPlayers());
    }

    /**
     * Deterministic autonomous-IFF variant over explicit player candidates.
     * The candidates are only consulted to find the target walker's seated
     * pilot; ordinary targets still use their normal world/scoreboard lookup.
     */
    public boolean isEngageableForAutonomousAmong(ServerLevel level, WalkerCoreBlockEntity selfCore,
                                                   @Nullable UUID pilotId, @Nullable String ownTeam,
                                                   AssistTargetKey key,
                                                   Iterable<? extends Player> activePilotCandidates) {
        Objects.requireNonNull(activePilotCandidates, "activePilotCandidates");
        if (!isEngageable(level, selfCore, pilotId, ownTeam, key)) {
            return false;
        }
        return autonomousTeamAllows(level, ownTeam, key, activePilotCandidates);
    }

    private static boolean autonomousTeamAllows(ServerLevel level, @Nullable String ownTeam,
                                                 AssistTargetKey key,
                                                 Iterable<? extends Player> activePilotCandidates) {
        if (key.kind() != AssistTargetKind.COMBAT_WALKER || ownTeam == null) {
            return true;
        }
        Player targetPilot = ActiveCombatWalkerPilotResolver.findActivePilot(
                level, key.id(), activePilotCandidates);
        return targetPilot == null || !ownTeam.equals(teamOf(level, targetPilot));
    }

    /**
     * Friendly-fire gate for a directly aimed/projectile weapon. It uses the
     * exact same policy, config switches, PvP check, team check and
     * classifier as targeting. A shot without a server-authenticated pilot is
     * never allowed to damage a living entity.
     */
    public boolean canDamage(ServerLevel level, @Nullable Player pilot, LivingEntity living) {
        Objects.requireNonNull(level, "level");
        if (living == null || pilot == null || pilot.isRemoved() || !pilot.isAlive() || pilot.isSpectator()) {
            return false;
        }
        return allowsLivingTarget(level, living, pilot.getUUID(), teamOf(level, pilot));
    }

    private boolean allowsLivingTarget(ServerLevel level, LivingEntity living, @Nullable UUID pilotId,
                                       @Nullable String ownTeam) {
        if (pilotId != null && living.getUUID().equals(pilotId)) {
            return false;
        }
        if (living.isRemoved() || !living.isAlive() || living.isSpectator() || !living.isPickable()
                || living instanceof ArmorStand) {
            return false;
        }
        if (living.getVehicle() instanceof ControlChairSeatEntity) {
            return false;
        }
        if (SableLifeTargetSource.isAvailable() && SableLifeTargetSource.isInternalEntity(living)) {
            return false;
        }
        if (ownTeam != null && ownTeam.equals(teamOf(level, living))) {
            return false;
        }
        if (living instanceof Player) {
            return allowPlayers && level.getServer() != null && level.getServer().isPvpAllowed();
        }
        return switch (TargetClassifier.classify(living)) {
            case HOSTILE -> true;
            case NEUTRAL -> allowNeutral;
            case FRIENDLY -> allowFriendly;
            case PLAYER -> allowPlayers && level.getServer() != null && level.getServer().isPvpAllowed();
        };
    }

    @Nullable
    private static String teamOf(ServerLevel level, LivingEntity entity) {
        if (level.getScoreboard() == null) {
            return null;
        }
        var team = level.getScoreboard().getPlayersTeam(entity.getScoreboardName());
        return team == null ? null : team.getName();
    }

    /** Threat class used as the primary ranking key. */
    public int threatClass(AssistTargetKind kind) {
        return switch (kind) {
            case COMBAT_WALKER -> EngagementScore.THREAT_ARMED_WALKER;
            case LIVING, SABLELIFE -> EngagementScore.THREAT_HOSTILE_LIVING;
            case PLAYER -> EngagementScore.THREAT_OTHER;
        };
    }
}
