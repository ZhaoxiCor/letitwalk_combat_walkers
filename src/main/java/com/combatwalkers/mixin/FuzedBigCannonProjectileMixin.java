package com.combatwalkers.mixin;

import com.combatwalkers.missile.GuidanceFuzeAccessor;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import rbasamoyai.createbigcannons.munitions.big_cannon.FuzedBigCannonProjectile;

/** Accesses CBC 5.11.7's fuze so only the intended guided munition is bound. */
@Mixin(FuzedBigCannonProjectile.class)
public abstract class FuzedBigCannonProjectileMixin implements GuidanceFuzeAccessor {
    @Override
    @Accessor("fuze")
    public abstract ItemStack cbw$getFuze();
}
