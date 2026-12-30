package com.combatwalkers.content;

import com.combatwalkers.config.CombatWalkersConfig;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.function.Supplier;

/**
 * Generic block-change fallback for live combat walkers.
 *
 * <p>Features that damage structures by editing blocks (fragments, terrain
 * burst, area spells, ...) never call an entity damage method, so no damage
 * channel can see them. This guard sits on the vanilla block mutation
 * entry points ({@code Level.setBlock} and {@code Level.destroyBlock}) that
 * Sable's plot accessor and all Level-level mod code funnel through. When an
 * external feature tries to replace a block owned by a live combat walker
 * whose construction mode is OFF, the change is denied and the walker settles
 * one fallback hit through {@link CombatWalkerDamage}.</p>
 *
 * <p>Rules:</p>
 * <ul>
 *   <li>Only the Sable plot grid is considered, so the guard costs one bounds
 *   check per {@code setBlock} in normal world positions.</li>
 *   <li>State changes of the same block (property flips such as a walker hand
 *   opening) are allowed; only replacing the block itself is denied.</li>
 *   <li>Construction mode ON, destroyed walkers and non-combat cores allow
 *   the edit without damage.</li>
 *   <li>Fallback damage is a configurable amount per walker per tick
 *   ({@code blockChanges.fallbackDamage}, 0 disables the damage while block
 *   protection stays on). Hits are coalesced per tick by
 *   {@link CombatWalkerHitDedup} under {@link CombatWalkerHitType#BLOCK}, and
 *   skipped when an explosion already settled in the same tick.</li>
 *   <li>A player manually breaking a walker block ({@code destroyBlock} with a
 *   player actor) is denied without fallback damage: that is editing, not an
 *   attack channel.</li>
 *   <li>Internal structure edits run inside {@link #exempt(Runnable)} so they
 *   bypass the guard entirely.</li>
 * </ul>
 */
public final class CombatWalkerBlockGuard {
    private static final ThreadLocal<Integer> EXEMPT_DEPTH = ThreadLocal.withInitial(() -> 0);
    private static final ThreadLocal<Integer> EXPLOSION_DEPTH = ThreadLocal.withInitial(() -> 0);

    private CombatWalkerBlockGuard() {
    }

    /**
     * Runs {@code action} without block-change interception. Use for internal
     * structure edits (destruction, upgrades, relocation) that are allowed to
     * change walker blocks while the walker is live.
     */
    public static void exempt(Runnable action) {
        EXEMPT_DEPTH.set(EXEMPT_DEPTH.get() + 1);
        try {
            action.run();
        } finally {
            EXEMPT_DEPTH.set(EXEMPT_DEPTH.get() - 1);
        }
    }

    /** {@link #exempt(Runnable)} variant returning a value. */
    public static <T> T exempt(Supplier<T> action) {
        EXEMPT_DEPTH.set(EXEMPT_DEPTH.get() + 1);
        try {
            return action.get();
        } finally {
            EXEMPT_DEPTH.set(EXEMPT_DEPTH.get() - 1);
        }
    }

    /** True while the current thread is inside an internal exempt edit. */
    public static boolean isExempt() {
        return EXEMPT_DEPTH.get() > 0;
    }

    /**
     * Called by the explosion mixin around {@code Explosion.finalizeExplosion}.
     * Blocks destroyed inside a vanilla/modded explosion already have the
     * explosion damage channel, so their blocked mutations must not add a
     * second fallback hit.
     */
    public static void enterExplosionContext() {
        EXPLOSION_DEPTH.set(EXPLOSION_DEPTH.get() + 1);
    }

    /** Pairs with {@link #enterExplosionContext()}. */
    public static void exitExplosionContext() {
        int next = EXPLOSION_DEPTH.get() - 1;
        EXPLOSION_DEPTH.set(Math.max(0, next));
    }

    private static boolean inExplosionContext() {
        return EXPLOSION_DEPTH.get() > 0;
    }

    /**
     * Called at the head of {@code Level.setBlock(BlockPos, BlockState, int, int)}.
     *
     * @return true when the mutation must be denied (the state must not change)
     */
    public static boolean denySetBlock(ServerLevel level, BlockPos pos, BlockState newState) {
        if (level == null || pos == null || newState == null || isExempt()) {
            return false;
        }
        return deny(level, pos, newState.getBlock(), true);
    }

    /**
     * Called at the head of {@code Level.destroyBlock(BlockPos, boolean, Entity, int)}.
     *
     * @return true when the mutation must be denied (the block must not be destroyed)
     */
    public static boolean denyDestroyBlock(ServerLevel level, BlockPos pos, @Nullable Entity actor) {
        if (level == null || pos == null || isExempt()) {
            return false;
        }
        // Manual player mining is an edit attempt, not an attack channel: deny
        // the break but do not convert it into walker damage.
        boolean fallbackDamage = !(actor instanceof Player);
        return deny(level, pos, null, fallbackDamage);
    }

    /**
     * Called at the head of {@code BlockBehaviour.onExplosionHit}. Explosions
     * drop block loot before calling {@code onBlockExploded}, so the guard has
     * to deny the hit before that happens; the explosion damage channel
     * already settles the walker's damage, hence no fallback here.
     */
    public static boolean denyExplosionBlock(ServerLevel level, BlockPos pos) {
        if (level == null || pos == null || isExempt()) {
            return false;
        }
        return deny(level, pos, null, false);
    }

    private static boolean deny(ServerLevel level, BlockPos pos, @Nullable Block newBlock, boolean fallbackDamage) {
        BlockState current = level.getBlockState(pos);
        if (current.isAir()) {
            return false;
        }
        if (newBlock != null && current.is(newBlock)) {
            // Same block with different properties (walker hand open/closed,
            // fluid level, ...): a state update, not a block replacement.
            return false;
        }
        if (!Sable.HELPER.isInPlotGrid(level, pos)) {
            return false;
        }
        SubLevel owner = Sable.HELPER.getContaining(level, pos);
        WalkerCoreBlockEntity core = owner != null
                ? CombatWalkerControllerBlock.findWalkerCoreInSubLevel(level, owner)
                : CombatWalkerControllerBlock.findWalkerCore(level, pos);
        if (!(core instanceof CombatWalkerAccess access)) {
            return false;
        }
        CombatWalkerState state = access.getCombatWalkerState();
        if (state == null || state.isDestroyed() || state.isConstructionMode()) {
            return false;
        }
        if (fallbackDamage && !inExplosionContext()) {
            settleFallback(level, core, owner, pos);
        }
        return true;
    }

    private static void settleFallback(ServerLevel level, WalkerCoreBlockEntity core, @Nullable SubLevel owner,
                                       BlockPos pos) {
        float amount = ((Number) CombatWalkersConfig.BLOCK_CHANGE_FALLBACK_DAMAGE.get()).floatValue();
        if (!Float.isFinite(amount) || amount <= 0.0F) {
            return;
        }
        Vec3 contact = Vec3.atCenterOf(pos);
        if (owner != null) {
            try {
                contact = owner.logicalPose().transformPosition(contact);
            } catch (RuntimeException ignored) {
                // Keep the block position as contact point when the pose is
                // momentarily unavailable.
            }
        }
        final Vec3 hitPosition = contact;
        // Settling damage can destroy the walker, which removes its sub-levels
        // and may touch plot blocks: keep that work outside the guard.
        exempt(() -> CombatWalkerDamage.hurt(core, amount, level.damageSources().generic(),
                CombatWalkerHit.blockChange(hitPosition, pos.immutable())));
    }
}
