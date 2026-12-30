package com.combatwalkers.armament.compat.createbigcannons;

import com.combatwalkers.content.CombatWalkerHitbox;
import com.combatwalkers.content.CombatWalkerHitboxManager;
import com.combatwalkers.content.CombatWalkerShotOwnership;
import com.combatwalkers.missile.MissileGuidance;
import net.minecraft.world.entity.Entity;
import rbasamoyai.createbigcannons.munitions.AbstractCannonProjectile;
import rbasamoyai.createbigcannons.munitions.autocannon.AbstractAutocannonProjectile;
import rbasamoyai.createbigcannons.munitions.big_cannon.AbstractBigCannonProjectile;

import java.util.UUID;

/**
 * Server-thread evidence counters for CBC's void native {@code fireShot}.
 *
 * <p>The station samples these counters immediately before and after one
 * synchronous native call. Only projectile entities accepted by the level
 * during that call count as confirmed discharges. Plain ejected casings are
 * not projectiles and never count. The counters are process-local transient
 * diagnostics; they are never persisted or sent raw to clients.</p>
 */
public final class CbcNativeFireAttempt {
    private static long acceptedProjectileAdds;
    private static long projectileAddCalls;
    private static long observedAddCalls;

    private CbcNativeFireAttempt() {
    }

    /** Called by the version-pinned CBC wrap operations around addFreshEntity. */
    public static void observeEntityAdd(boolean projectile, boolean accepted) {
        observedAddCalls++;
        if (projectile) {
            projectileAddCalls++;
            if (accepted) {
                acceptedProjectileAdds++;
            }
        }
    }

    /** Entity-aware overload used by the CBC mixin after an accepted add. */
    public static void observeEntityAdd(Entity entity, boolean accepted) {
        boolean projectile = entity instanceof AbstractBigCannonProjectile
                || entity instanceof AbstractAutocannonProjectile;
        observeEntityAdd(projectile, accepted);
        if (!accepted) return;
        MissileGuidance.onAcceptedEntityAdd(entity);
        if (!projectile) return;
        UUID shooter = CombatWalkerShotOwnership.currentContext();
        if (shooter == null) return;
        CombatWalkerShotOwnership.tag(entity, shooter);
        if (entity instanceof AbstractCannonProjectile cannon) {
            CombatWalkerHitbox proxy = CombatWalkerHitboxManager.proxyFor(shooter);
            if (proxy != null) {
                // Keep CBC's own collision predicate away from the firing
                // walker's proxy as well as rejecting damage centrally.
                cannon.addAlwaysUntouchableEntity(proxy);
            }
        }
    }

    public static long acceptedProjectileAdds() {
        return acceptedProjectileAdds;
    }

    public static long projectileAddCalls() {
        return projectileAddCalls;
    }

    public static long observedAddCalls() {
        return observedAddCalls;
    }
}
