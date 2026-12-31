package com.combatwalkers.firecontrol.policy;

import com.combatwalkers.config.CombatWalkersConfig;
import com.combatwalkers.entity.ControlChairSeatEntity;
import com.combatwalkers.firecontrol.compat.sablelife.SableLifeTargetSource;
import com.combatwalkers.firecontrol.model.AssistTargetKey;
import com.combatwalkers.firecontrol.model.AssistTargetKind;
import com.combatwalkers.iff.IffRelation;
import com.combatwalkers.iff.IffService;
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
 * All fire-control sensors use the observer's IFF. The original living-target
 * damage rules remain independent so losing a contact never confers immunity.
 */
public final class EngagementPolicy {
    public static final EngagementPolicy DEFAULT = new EngagementPolicy(false, true, false, true);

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
                CombatWalkersConfig.IFF_LOCK_COMBAT_WALKERS.get());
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

    public IffRelation identify(ServerLevel level, WalkerCoreBlockEntity core, @Nullable UUID pilotId,
                                AssistTargetKey key) {
        return switch (key.kind()) {
            case COMBAT_WALKER -> !allowCombatWalkers || core.walkerId().equals(key.id())
                    ? IffRelation.EXCLUDED : IffService.relationToWalker(level, core.getBlockPos(), key.id());
            case SABLELIFE -> IffService.relationToLife(level, core.getBlockPos(), key.id());
            case SABLE -> IffService.relation(level, core.getBlockPos(), key.id());
            case PLAYER, LIVING -> {
                Entity entity = level.getEntity(key.id());
                yield key.id().equals(pilotId) || !(entity instanceof LivingEntity living)
                        || !living.isAlive() || living.isRemoved() || !living.isPickable() || living.isSpectator()
                        ? IffRelation.EXCLUDED : IffService.relation(level, core.getBlockPos(), entity);
            }
        };
    }

    public boolean isEngageable(ServerLevel level, WalkerCoreBlockEntity selfCore, @Nullable UUID pilotId,
                                AssistTargetKey key) {
        return identify(level, selfCore, pilotId, key).canLock();
    }

    /** Compatibility overloads. Scoreboard membership no longer overrides the observer's IFF. */
    public boolean isEngageable(ServerLevel level, WalkerCoreBlockEntity selfCore, @Nullable UUID pilotId,
                                @Nullable String ownTeam, AssistTargetKey key) {
        return isEngageable(level, selfCore, pilotId, key);
    }

    public boolean isEngageableForAutonomous(ServerLevel level, WalkerCoreBlockEntity selfCore,
                                              @Nullable UUID pilotId, @Nullable String ownTeam, AssistTargetKey key) {
        return isEngageable(level, selfCore, pilotId, key);
    }

    public boolean isEngageableForAutonomousAmong(ServerLevel level, WalkerCoreBlockEntity selfCore,
                                                   @Nullable UUID pilotId, @Nullable String ownTeam,
                                                   AssistTargetKey key, Iterable<? extends Player> activePilotCandidates) {
        return isEngageable(level, selfCore, pilotId, key);
    }

    /** Direct damage keeps its separate team, PvP and creature safety checks. */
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
            case LIVING, SABLELIFE, SABLE -> EngagementScore.THREAT_HOSTILE_LIVING;
            case PLAYER -> EngagementScore.THREAT_OTHER;
        };
    }
}
