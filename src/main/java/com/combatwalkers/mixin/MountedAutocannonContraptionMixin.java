package com.combatwalkers.mixin;

import com.combatwalkers.armament.compat.createbigcannons.CbcFireControlMount;
import com.combatwalkers.armament.compat.createbigcannons.CbcShellRecovery;
import com.simibubi.create.content.contraptions.Contraption;
import com.simibubi.create.content.contraptions.AbstractContraptionEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;
import rbasamoyai.createbigcannons.cannon_control.contraption.MountedAutocannonContraption;
import rbasamoyai.createbigcannons.cannon_control.contraption.PitchOrientedContraptionEntity;
import rbasamoyai.createbigcannons.munitions.autocannon.AutocannonAmmoItem;

/** While taken over, only the armament station may call native autocannon fire. */
@Mixin(MountedAutocannonContraption.class)
public abstract class MountedAutocannonContraptionMixin {
    // Create declares {@code public AbstractContraptionEntity entity} on the
    // superclass {@link Contraption}; Mixin @Shadow only resolves fields
    // declared on the target class itself, so the live entity is read through
    // a cast to Contraption in the handlers below.
    @Unique
    private AbstractContraptionEntity combatwalkers$contraptionEntity() {
        return ((Contraption) (Object) this).entity;
    }

    @Redirect(method = "tick", at = @At(value = "INVOKE",
            target = "Lrbasamoyai/createbigcannons/cannon_control/contraption/MountedAutocannonContraption;fireShot(Lnet/minecraft/server/level/ServerLevel;Lrbasamoyai/createbigcannons/cannon_control/contraption/PitchOrientedContraptionEntity;)V"))
    private void combatwalkers$gateNativeAutomaticFire(MountedAutocannonContraption self, ServerLevel level,
                                                       PitchOrientedContraptionEntity entity) {
        if (entity.getController() instanceof CbcFireControlMount mount && mount.cbw$isFireControlTakeover()) {
            return;
        }
        self.fireShot(level, entity);
    }

    /**
     * PLAN 6.4 shell recovery. CBC 5.11.7 {@code fireShot} obtains the spent
     * casing only from {@code AutocannonAmmoItem#getSpentItem(ItemStack)}.
     * This redirect calls the original method exactly once, then asks the
     * sink armed by our station for this single shot to store as much of the
     * spent stack as possible in the containers adjacent to the current
     * supply proxy. Only a non-null sink on the controller mount may divert
     * the stack; player/native/redstone firing has no armed sink and returns
     * the original stack untouched. Any remainder is returned to CBC, which
     * then spawns its native {@code ItemEntity} at the original eject
     * position with the original velocity and pickup delay.
     */
    @Redirect(method = "fireShot", at = @At(value = "INVOKE",
            target = "Lrbasamoyai/createbigcannons/munitions/autocannon/AutocannonAmmoItem;getSpentItem(Lnet/minecraft/world/item/ItemStack;)Lnet/minecraft/world/item/ItemStack;"))
    private ItemStack combatwalkers$recoverSpentShell(AutocannonAmmoItem round, ItemStack projectile) {
        // The original call runs exactly once for every shot, sink or not.
        ItemStack spent = round.getSpentItem(projectile);
        if (spent == null || spent.isEmpty()) {
            return spent == null ? ItemStack.EMPTY : spent;
        }
        AbstractContraptionEntity currentEntity = combatwalkers$contraptionEntity();
        if (currentEntity instanceof PitchOrientedContraptionEntity poce
                && poce.getController() instanceof CbcFireControlMount mount) {
            CbcShellRecovery.CbcShellSink sink = mount.cbw$shellSink();
            if (sink != null) {
                ItemStack remainder;
                try {
                    remainder = sink.deposit(spent);
                } catch (RuntimeException ex) {
                    // A failing sink must never swallow the spent casing.
                    remainder = spent.copy();
                }
                // EMPTY => everything stored, CBC skips the ItemEntity.
                // Non-empty => CBC drops exactly the unstored remainder.
                return remainder == null ? spent : remainder;
            }
        }
        return spent;
    }
}
