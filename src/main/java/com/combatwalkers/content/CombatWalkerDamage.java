package com.combatwalkers.content;

import dev.letitwalk.content.WalkerCoreBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.neoforged.neoforge.common.NeoForge;
import org.jetbrains.annotations.Nullable;

/**
 * Server-side damage entry point for combat walkers that accepts any vanilla or
 * modded {@link DamageSource}.
 *
 * <p>This is the single settlement path: it resolves the owning walker, rejects
 * hit that target a walker which is not live (construction mode, already
 * destroyed, environmental blacklist), collapses the same attack reported by
 * two channels in one tick ({@link CombatWalkerHitDedup}), posts
 * {@link CombatWalkerDamageEvent.Pre} so other mods can modify or cancel the
 * incoming amount, applies the hit through the walker's equipment and
 * shield/armor pools, then posts {@link CombatWalkerDamageEvent.Post} with the
 * actual pool losses.</p>
 *
 * <p>Damage types are allowed by default. Only the small environmental
 * blacklist in {@link CombatWalkerProtection#isImmuneDamage(DamageSource)}
 * (fall, fire, lava, drowning, suffocation/cramming, ...) is rejected.
 * Construction mode and the destroyed state are still enforced by the walker
 * itself, and the hit is reduced by the installed shield/armor equipment as
 * usual.</p>
 *
 * <p>Use this from integrations that already resolved a hit against a walker
 * structure block, for example a custom spell, beam or area attack. Pass a
 * {@link CombatWalkerHit} whenever the caller knows the hit category, the
 * entities involved or the contact point; the three-argument overloads infer a
 * best-effort context from the {@code DamageSource}. The mod's own melee,
 * projectile and explosion listeners go through the same path.</p>
 */
public final class CombatWalkerDamage {
    private CombatWalkerDamage() {
    }

    /**
     * Applies damage to the combat walker owning the structure block at {@code pos}.
     *
     * @param level  server level containing the struck structure block
     * @param pos    block position from the hit result (world or Sable sub-level plot position)
     * @param amount incoming damage before shield/armor reduction
     * @param source actual damage source, including any custom/modded damage type
     * @return true when the damage was accepted and applied to the walker
     */
    public static boolean hurt(ServerLevel level, BlockPos pos, float amount, @Nullable DamageSource source) {
        return hurt(level, pos, amount, source, null);
    }

    /**
     * Applies damage with an explicit hit context. A null {@code hit} falls back
     * to {@link CombatWalkerHit#of(DamageSource)}.
     */
    public static boolean hurt(ServerLevel level, BlockPos pos, float amount, @Nullable DamageSource source,
                               @Nullable CombatWalkerHit hit) {
        if (level == null || pos == null || source == null) {
            return false;
        }
        CombatWalkerHit resolved = hit != null ? hit : CombatWalkerHit.of(source);
        return hurt(CombatWalkerControllerBlock.findWalkerCore(level, pos), amount, source, resolved);
    }

    /**
     * Applies damage to an already resolved combat walker core.
     */
    public static boolean hurt(@Nullable WalkerCoreBlockEntity core, float amount, @Nullable DamageSource source) {
        return hurt(core, amount, source, null);
    }

    /**
     * Applies damage to an already resolved combat walker core with an explicit
     * hit context. A null {@code hit} falls back to
     * {@link CombatWalkerHit#of(DamageSource)}.
     */
    public static boolean hurt(@Nullable WalkerCoreBlockEntity core, float amount, @Nullable DamageSource source,
                               @Nullable CombatWalkerHit hit) {
        if (core == null || source == null) {
            return false;
        }
        if (!(core instanceof CombatWalkerAccess access) || !access.isCombatWalker()) {
            return false;
        }
        CombatWalkerState state = access.getCombatWalkerState();
        if (state == null || state.isDestroyed() || state.isConstructionMode()) {
            return false;
        }
        if (CombatWalkerProtection.isImmuneDamage(source)) {
            return false;
        }
        if (!Float.isFinite(amount) || amount <= 0.0F) {
            return false;
        }
        CombatWalkerHit resolvedHit = hit != null ? hit : CombatWalkerHit.of(source);
        if (CombatWalkerShotOwnership.isOwnedBy(core.walkerId(), resolvedHit, source)) {
            // A walker's own cannon shells, autocannon rounds, fragment bursts
            // and explosions never settle damage against the firing walker.
            return false;
        }
        long gameTime = core.getLevel() instanceof ServerLevel level ? level.getGameTime() : 0L;
        if (!CombatWalkerHitDedup.shared().accept(core.walkerId(), gameTime, resolvedHit)) {
            return false;
        }
        CombatWalkerDamageEvent.Pre pre = new CombatWalkerDamageEvent.Pre(core, resolvedHit, source, amount);
        NeoForge.EVENT_BUS.post(pre);
        if (pre.isCanceled()) {
            return false;
        }
        float modified = pre.getDamage();
        if (!Float.isFinite(modified) || modified <= 0.0F) {
            return false;
        }
        double shieldBefore = state.shield();
        double armorBefore = state.armor();
        if (!access.damageCombatWalker(modified, source)) {
            return false;
        }
        float shieldDamage = (float) Math.max(0.0D, shieldBefore - state.shield());
        float armorDamage = (float) Math.max(0.0D, armorBefore - state.armor());
        NeoForge.EVENT_BUS.post(new CombatWalkerDamageEvent.Post(core, resolvedHit, source,
                modified, shieldDamage, armorDamage, state.isDestroyed()));
        return true;
    }
}
