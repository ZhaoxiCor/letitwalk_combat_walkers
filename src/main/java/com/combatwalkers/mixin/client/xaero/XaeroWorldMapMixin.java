package com.combatwalkers.mixin.client.xaero;

import com.combatwalkers.client.WalkerPilotHeading;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Optional Xaero's World Map compat: orient the local player arrow with the
 * piloted walker's front yaw instead of the seated player's yaw.
 */
@Pseudo
@Mixin(targets = "xaero.map.gui.GuiMap")
public abstract class XaeroWorldMapMixin {
    @Redirect(method = "render(Lnet/minecraft/client/gui/GuiGraphics;IIF)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;getYRot()F", ordinal = 0))
    private float cbw$walkerArrowYaw0(Entity entity) {
        return cbw$walkerArrowYaw(entity);
    }

    @Redirect(method = "render(Lnet/minecraft/client/gui/GuiGraphics;IIF)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;getYRot()F", ordinal = 1))
    private float cbw$walkerArrowYaw1(Entity entity) {
        return cbw$walkerArrowYaw(entity);
    }

    @Redirect(method = "render(Lnet/minecraft/client/gui/GuiGraphics;IIF)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;getYRot()F", ordinal = 2))
    private float cbw$walkerArrowYaw2(Entity entity) {
        return cbw$walkerArrowYaw(entity);
    }

    private static float cbw$walkerArrowYaw(Entity entity) {
        float fallback = entity.getYRot();
        return WalkerPilotHeading.isActive() ? WalkerPilotHeading.yaw() : fallback;
    }
}
