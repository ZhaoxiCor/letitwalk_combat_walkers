package com.combatwalkers.firecontrol.policy;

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
 *     <li>Other combat walkers: hostile by default (the sensor already
 *     excludes this walker's own id and sub-levels).</li>
 *     <li>Never: entities on the pilot's own scoreboard team.</li>
 * </ul>
 */
public final class EngagementPolicy {
    /** Default policy: no other players, SableLife creatures allowed. */
    public static final EngagementPolicy DEFAULT = new EngagementPolicy(false);

    private final boolean allowPlayers;

    public EngagementPolicy(boolean allowPlayers) {
        this.allowPlayers = allowPlayers;
    }

    public boolean allowsPlayers() {
        return allowPlayers;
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
            // Other combat walkers are hostile by default; the sensor excludes
            // this walker's id and sub-levels. Walkers have no scoreboard team.
            return true;
        }
        Entity entity = level.getEntity(key.id());
        if (!(entity instanceof LivingEntity living)) {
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
        if (kind == AssistTargetKind.PLAYER || living instanceof Player) {
            return allowPlayers && level.getServer() != null && level.getServer().isPvpAllowed();
        }
        return true;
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
