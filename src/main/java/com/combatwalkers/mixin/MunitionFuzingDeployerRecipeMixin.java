package com.combatwalkers.mixin;

import com.combatwalkers.missile.GuidanceFuzeCompatibility;
import com.combatwalkers.missile.GuidanceFuzeItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeInput;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import rbasamoyai.createbigcannons.crafting.munition_assembly.MunitionFuzingDeployerRecipe;

@Mixin(MunitionFuzingDeployerRecipe.class)
public abstract class MunitionFuzingDeployerRecipeMixin {
    @Shadow(remap = false) @Final private ItemStack munition;
    @Shadow(remap = false) @Final private ItemStack fuze;

    @Inject(method = "matches(Lnet/minecraft/world/item/crafting/RecipeInput;Lnet/minecraft/world/level/Level;)Z",
            at = @At("RETURN"), cancellable = true, remap = false)
    private void combatwalkers$restrictGuidanceFuzes(RecipeInput input, Level level,
                                                      CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValue() && fuze.getItem() instanceof GuidanceFuzeItem
                && !GuidanceFuzeCompatibility.isHighExplosiveMunition(munition)) {
            cir.setReturnValue(false);
        }
    }
}
