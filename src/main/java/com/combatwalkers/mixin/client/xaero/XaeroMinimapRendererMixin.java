package com.combatwalkers.mixin.client.xaero;

import com.combatwalkers.client.WalkerPilotHeading;
import net.minecraft.client.Camera;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Optional Xaero's Minimap compat: while piloting a walker, orient the player
 * arrow (and map rotation when not north-locked) to the walker's front yaw.
 */
@Pseudo
@Mixin(targets = "xaero.common.minimap.render.MinimapRenderer")
public abstract class XaeroMinimapRendererMixin {
    @Redirect(method = "getActualAngle", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/Camera;getYRot()F"))
    private float cbw$walkerMapYaw(Camera camera) {
        float fallback = camera.getYRot();
        return WalkerPilotHeading.isActive() ? WalkerPilotHeading.yaw() : fallback;
    }

    @Redirect(method = "renderMinimap", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Entity;getViewYRot(F)F"))
    private float cbw$walkerArrowYaw(Entity entity, float partialTick) {
        float fallback = entity.getViewYRot(partialTick);
        return WalkerPilotHeading.isActive() ? WalkerPilotHeading.yaw() : fallback;
    }
}
