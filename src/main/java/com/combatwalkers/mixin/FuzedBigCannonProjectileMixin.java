package com.combatwalkers.mixin;

import com.combatwalkers.missile.GuidanceFuzeAccessor;
import com.combatwalkers.missile.GuidanceFuzeItem;
import com.combatwalkers.missile.MissileGuidance;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import rbasamoyai.createbigcannons.munitions.big_cannon.FuzedBigCannonProjectile;
import rbasamoyai.createbigcannons.munitions.big_cannon.he_shell.HEShellProjectile;

/** Accesses CBC 5.11.7's fuze so only the intended guided munition is bound. */
@Mixin(FuzedBigCannonProjectile.class)
public abstract class FuzedBigCannonProjectileMixin implements GuidanceFuzeAccessor {
    @Override
    @Accessor("fuze")
    public abstract ItemStack cbw$getFuze();

    // Cancel the entire CBC tick before either the impact sweep or the fuze can detonate.
    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void cbw$expireMissile(CallbackInfo ci) {
        if ((Object) this instanceof HEShellProjectile shell && shell.level() instanceof ServerLevel level
                && cbw$getFuze().getItem() instanceof GuidanceFuzeItem && MissileGuidance.expired(shell, level)) {
            shell.discard();
            ci.cancel();
        }
    }
}
