package com.combatwalkers.client;

import com.combatwalkers.ModRegistry;
import com.simibubi.create.foundation.block.connected.AllCTTypes;
import com.simibubi.create.foundation.block.connected.CTModel;
import com.simibubi.create.foundation.block.connected.CTSpriteShiftEntry;
import com.simibubi.create.foundation.block.connected.CTSpriteShifter;
import com.simibubi.create.foundation.block.connected.SimpleCTBehaviour;
import com.simibubi.create.foundation.model.ModelSwapper;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;
import net.neoforged.neoforge.common.NeoForge;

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

    private static void connectCasingTextures(ModelEvent.ModifyBakingResult event) {
        ModelSwapper.swapModels(event.getModels(),
                ModelSwapper.getAllBlockStateModelLocations(ModRegistry.COMBAT_WALKER_CASING.get()),
                model -> new CTModel(model, new SimpleCTBehaviour(WALKER_CASING)));
    }

    private static void registerScreens(RegisterMenuScreensEvent event) {
        event.register(ModRegistry.CONTROL_CHAIR_MENU.get(), ControlChairScreen::new);
        event.register(ModRegistry.COMBAT_WALKER_CONTROLLER_MENU.get(), CombatWalkerControllerScreen::new);
        event.register(ModRegistry.COMBAT_WALKER_WEAPON_PROXY_MENU.get(), CombatWalkerWeaponProxyScreen::new);
    }
}
