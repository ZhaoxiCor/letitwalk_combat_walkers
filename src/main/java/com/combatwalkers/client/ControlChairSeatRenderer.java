package com.combatwalkers.client;

import com.combatwalkers.entity.ControlChairSeatEntity;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.resources.ResourceLocation;

public class ControlChairSeatRenderer extends EntityRenderer<ControlChairSeatEntity> {
    private static final ResourceLocation PLACEHOLDER =
            ResourceLocation.withDefaultNamespace("textures/entity/experience_orb.png");

    public ControlChairSeatRenderer(EntityRendererProvider.Context context) {
        super(context);
    }

    @Override
    public boolean shouldRender(ControlChairSeatEntity entity, Frustum frustum,
                                double camX, double camY, double camZ) {
        return false;
    }

    @Override
    public ResourceLocation getTextureLocation(ControlChairSeatEntity entity) {
        return PLACEHOLDER;
    }
}
