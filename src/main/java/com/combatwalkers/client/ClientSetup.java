package com.combatwalkers.client;

import com.combatwalkers.ModRegistry;
import com.simibubi.create.CreateClient;
import com.simibubi.create.content.decoration.encasing.EncasedCTBehaviour;
import com.simibubi.create.foundation.block.connected.AllCTTypes;
import com.simibubi.create.foundation.block.connected.CTModel;
import com.simibubi.create.foundation.block.connected.CTSpriteShiftEntry;
import com.simibubi.create.foundation.block.connected.CTSpriteShifter;
import com.simibubi.create.foundation.model.ModelSwapper;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.PipeBlock;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;
import net.neoforged.neoforge.common.NeoForge;

import java.util.List;

public final class ClientSetup {
    private static final CTSpriteShiftEntry WALKER_CASING = CTSpriteShifter.getCT(
            AllCTTypes.OMNIDIRECTIONAL,
            ModRegistry.id("block/olive/combat_walker_casing"),
            ModRegistry.id("block/olive/combat_walker_casing_connected"));

    private ClientSetup() {
    }

    public static void init(IEventBus modBus) {
        modBus.addListener(ClientSetup::registerRenderers);
        modBus.addListener(LavaMotorRenderer::registerVisual);
        modBus.addListener(ClientSetup::registerAdditionalModels);
        modBus.addListener(ClientSetup::registerCasingConnectivity);
        modBus.addListener(ClientSetup::connectCasingTextures);
        modBus.addListener(ClientSetup::registerScreens);
        NeoForge.EVENT_BUS.addListener(ChairPilotClient::onScreenOpening);
        NeoForge.EVENT_BUS.addListener(ChairPilotClient::onClientTick);
        NeoForge.EVENT_BUS.addListener(MissileThreatHud::tick);
        NeoForge.EVENT_BUS.addListener(FaceMarkingClient::onScreenOpening);
        NeoForge.EVENT_BUS.addListener(FaceMarkingClient::onClientTick);
        NeoForge.EVENT_BUS.addListener(FaceMarkingClient::onInteraction);
        NeoForge.EVENT_BUS.addListener(FaceMarkingRenderer::onRenderLevel);
        NeoForge.EVENT_BUS.addListener(CombatWalkerMinerRenderer::onRenderLevel);
        NeoForge.EVENT_BUS.addListener(CombatWalkerMinerVisuals::onClientTick);
        NeoForge.EVENT_BUS.addListener(ChairPilotControl::onClientTickPre);
        NeoForge.EVENT_BUS.addListener(ChairPilotControl::onClientTick);
        NeoForge.EVENT_BUS.addListener(ChairPilotControl::onMovementInput);
        NeoForge.EVENT_BUS.addListener(ChairPilotControl::onScroll);
        NeoForge.EVENT_BUS.addListener(ChairPilotControl::onPlayerTurn);
        NeoForge.EVENT_BUS.addListener(ChairPilotControl::onInteraction);
        NeoForge.EVENT_BUS.addListener(ChairPilotControl::onPilotKey);
        NeoForge.EVENT_BUS.addListener(ChairPilotControl::onRenderGuiLayer);
        NeoForge.EVENT_BUS.addListener(CombatWalkerPilotHud::onRenderLevel);
    }

    private static void registerRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(ModRegistry.CONTROL_CHAIR_SEAT.get(), ControlChairSeatRenderer::new);
        event.registerBlockEntityRenderer(ModRegistry.WALKER_HAND_BE.get(), ctx -> new WalkerHandRenderer());
        event.registerBlockEntityRenderer(ModRegistry.LAVA_MOTOR_BLOCK_ENTITY.get(), LavaMotorRenderer::new);
        event.registerEntityRenderer(ModRegistry.TRAINING_MACHINE_GUN_PROJECTILE.get(),
                ctx -> new rbasamoyai.createbigcannons.munitions.autocannon.AutocannonProjectileRenderer<>(ctx));
        event.registerEntityRenderer(ModRegistry.TRAINING_AUTOCANNON_PROJECTILE.get(),
                ctx -> new rbasamoyai.createbigcannons.munitions.autocannon.AutocannonProjectileRenderer<>(ctx));
    }

    private static void registerAdditionalModels(ModelEvent.RegisterAdditional event) {
        for (var model : WalkerHandModels.all()) {
            event.register(model);
        }
    }

    private static void registerCasingConnectivity(FMLClientSetupEvent event) {
        event.enqueueWork(() -> {
            var casings = CreateClient.CASING_CONNECTIVITY;
            casings.makeCasing(ModRegistry.COMBAT_WALKER_CASING.get(), WALKER_CASING);
            casings.make(ModRegistry.ENCASED_WALKER_PIPE.get(), WALKER_CASING,
                    (state, face) -> !state.getValue(PipeBlock.PROPERTY_BY_DIRECTION.get(face)));
        });
    }

    private static void connectCasingTextures(ModelEvent.ModifyBakingResult event) {
        var behaviour = new EncasedCTBehaviour(WALKER_CASING);
        for (Block block : List.of(ModRegistry.COMBAT_WALKER_CASING.get(), ModRegistry.ENCASED_WALKER_PIPE.get())) {
            ModelSwapper.swapModels(event.getModels(), ModelSwapper.getAllBlockStateModelLocations(block),
                    model -> new CTModel(model, behaviour));
        }
    }

    private static void registerScreens(RegisterMenuScreensEvent event) {
        event.register(ModRegistry.CONTROL_CHAIR_MENU.get(), ControlChairScreen::new);
        event.register(ModRegistry.COMBAT_WALKER_CONTROLLER_MENU.get(), CombatWalkerControllerScreen::new);
        event.register(ModRegistry.COMBAT_WALKER_WEAPON_PROXY_MENU.get(), CombatWalkerWeaponProxyScreen::new);
    }
}
