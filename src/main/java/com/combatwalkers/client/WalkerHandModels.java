package com.combatwalkers.client;

import com.combatwalkers.ModRegistry;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.neoforged.neoforge.client.model.data.ModelData;

import java.util.List;

/**
 * Standalone model parts of the animated walker hand fist.
 */
public final class WalkerHandModels {
    public static final ModelResourceLocation PALM = part("walker_hand_palm");
    public static final ModelResourceLocation FINGER_PROX = part("walker_hand_finger_prox");
    public static final ModelResourceLocation FINGER_DIST = part("walker_hand_finger_dist");
    public static final ModelResourceLocation THUMB_PROX = part("walker_hand_thumb_prox");
    public static final ModelResourceLocation THUMB_DIST = part("walker_hand_thumb_dist");

    private WalkerHandModels() {
    }

    private static ModelResourceLocation part(String name) {
        return ModelResourceLocation.standalone(ModRegistry.id("block/" + name));
    }

    public static List<ModelResourceLocation> all() {
        return List.of(PALM, FINGER_PROX, FINGER_DIST, THUMB_PROX, THUMB_DIST);
    }

    public static void draw(PoseStack poseStack, MultiBufferSource buffers, int light, int overlay,
                            ModelResourceLocation location) {
        Minecraft mc = Minecraft.getInstance();
        BakedModel model = mc.getModelManager().getModel(location);
        RenderType type = Sheets.cutoutBlockSheet();
        mc.getBlockRenderer().getModelRenderer()
                .renderModel(poseStack.last(), buffers.getBuffer(type), null, model,
                        1.0F, 1.0F, 1.0F, light, overlay, ModelData.EMPTY, type);
    }
}
