package com.combatwalkers;

import com.combatwalkers.armament.runtime.ArmamentCoordinator;
import com.combatwalkers.iff.IffConfigPayload;
import com.combatwalkers.iff.IffService;
import com.combatwalkers.autonomy.AutonomousFireControl;
import com.combatwalkers.autonomy.ComputerPayload;
import com.combatwalkers.armament.compat.createbigcannons.CbcBallisticsCache;
import com.combatwalkers.client.ClientSetup;
import com.combatwalkers.content.ChairFaceSignals;
import com.combatwalkers.content.ChairRedstoneChannels;
import com.combatwalkers.content.CombatWalkerCombatEvents;
import com.combatwalkers.content.CombatWalkerControllerMenu;
import com.combatwalkers.content.CombatWalkerHitbox;
import com.combatwalkers.content.CombatWalkerHitboxManager;
import com.combatwalkers.content.CombatWalkerProjectileSweep;
import com.combatwalkers.content.CombatWalkerShotOwnership;
import com.combatwalkers.content.CombatWalkerWeaponProxyMenu;
import com.combatwalkers.content.WalkerMinerRuntime;
import com.combatwalkers.config.CombatWalkersConfig;
import com.combatwalkers.network.CombatWalkerAimPayload;
import com.combatwalkers.network.CombatWalkerArmamentHudPayload;
import com.combatwalkers.network.CombatWalkerAssistAimPayload;
import com.combatwalkers.network.CombatWalkerControllerConfigPayload;
import com.combatwalkers.network.CombatWalkerControllerSyncPayload;
import com.combatwalkers.network.CombatWalkerFireReceiptPayload;
import com.combatwalkers.network.CombatWalkerPilotHudPayload;
import com.combatwalkers.network.MissileThreatPayload;
import com.combatwalkers.missile.MissileThreats;
import com.combatwalkers.network.CombatWalkerRadarHudPayload;
import com.combatwalkers.network.CombatWalkerTriggerPayload;
import com.combatwalkers.network.CombatWalkerMiningPayload;
import com.combatwalkers.network.CombatWalkerMinerLaserPayload;
import com.combatwalkers.network.CombatWalkerTracerPayload;
import com.combatwalkers.network.CannonProxyLayoutPayload;
import com.combatwalkers.network.ControlChairConfigPayload;
import com.combatwalkers.network.ControlChairAimModePayload;
import com.combatwalkers.network.ControlChairRadarModePayload;
import com.combatwalkers.network.ExitChairPayload;
import com.combatwalkers.network.FaceActivationPayload;
import com.combatwalkers.network.MinerProxyLayoutPayload;
import com.combatwalkers.network.OpenChairMenuPayload;
import com.combatwalkers.network.PilotAuthority;
import com.combatwalkers.network.PilotHudSession;
import com.combatwalkers.network.PilotQueue;
import com.combatwalkers.network.PilotSessionPayload;
import com.combatwalkers.network.RedstoneChannelPayload;
import com.combatwalkers.network.SwitchMissileTargetPayload;
import com.combatwalkers.missile.MissileSettings;
import com.combatwalkers.missile.PhysicalLinks;
import com.combatwalkers.network.WeaponProxyLayoutPayload;
import dev.letitwalk.ModContent;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.AddReloadListenerEvent;

@Mod(ModRegistry.MOD_ID)
public final class CombatWalkersMod {
    public CombatWalkersMod(IEventBus modBus, ModContainer container) {
        ModRegistry.register(modBus);
        modBus.addListener((net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent event) ->
                event.put(ModRegistry.COMBAT_WALKER_HITBOX.get(), CombatWalkerHitbox.createAttributes().build()));
        container.registerConfig(ModConfig.Type.COMMON, CombatWalkersConfig.SPEC);
        modBus.addListener(CombatWalkersMod::addCreative);
        modBus.addListener(ExitChairPayload::register);
        modBus.addListener(IffConfigPayload::register);
        modBus.addListener(ComputerPayload::register);
        modBus.addListener(PilotSessionPayload::register);
        modBus.addListener(CombatWalkerAimPayload::register);
        modBus.addListener(CombatWalkerTriggerPayload::register);
        modBus.addListener(CombatWalkerControllerConfigPayload::register);
        modBus.addListener(CombatWalkerControllerSyncPayload::register);
        modBus.addListener(CombatWalkerPilotHudPayload::register);
        modBus.addListener(MissileThreatPayload::register);
        modBus.addListener(CombatWalkerRadarHudPayload::register);
        modBus.addListener(SwitchMissileTargetPayload::register);
        modBus.addListener(CombatWalkerArmamentHudPayload::register);
        modBus.addListener(CombatWalkerFireReceiptPayload::register);
        modBus.addListener(CombatWalkerTracerPayload::register);
        modBus.addListener(CombatWalkerMiningPayload::register);
        modBus.addListener(CombatWalkerMinerLaserPayload::register);
        modBus.addListener(FaceActivationPayload::register);
        modBus.addListener(RedstoneChannelPayload::register);
        modBus.addListener(OpenChairMenuPayload::register);
        modBus.addListener(ControlChairConfigPayload::register);
        modBus.addListener(ControlChairAimModePayload::register);
        modBus.addListener(ControlChairRadarModePayload::register);
        modBus.addListener(CombatWalkerAssistAimPayload::register);
        modBus.addListener(WeaponProxyLayoutPayload::register);
        modBus.addListener(CannonProxyLayoutPayload::register);
        modBus.addListener(MinerProxyLayoutPayload::register);
        NeoForge.EVENT_BUS.addListener(CombatWalkersMod::onPlayerLoggedOut);
        NeoForge.EVENT_BUS.addListener(MissileSettings::registerCommands);
        NeoForge.EVENT_BUS.addListener(CombatWalkersMod::onServerStopped);
        NeoForge.EVENT_BUS.addListener(CombatWalkersMod::onLevelUnload);
        NeoForge.EVENT_BUS.addListener((LevelEvent.Unload event) -> {
            if (event.getLevel() instanceof net.minecraft.server.level.ServerLevel serverLevel) {
                CombatWalkerHitboxManager.clearLevel(serverLevel);
                CombatWalkerProjectileSweep.clearLevel(serverLevel);
                CombatWalkerShotOwnership.clearAll();
            }
        });
        NeoForge.EVENT_BUS.addListener((ServerStoppedEvent event) -> {
            CombatWalkerHitboxManager.clearAll();
            CombatWalkerProjectileSweep.clearAll();
            CombatWalkerShotOwnership.clearAll();
        });
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.tick.LevelTickEvent.Post event) -> {
            if (event.getLevel() instanceof net.minecraft.server.level.ServerLevel serverLevel) {
                CombatWalkerProjectileSweep.resolveLevel(serverLevel);
                AutonomousFireControl.finishTick(serverLevel);
            }
        });
        NeoForge.EVENT_BUS.addListener((ServerTickEvent.Pre event) -> PilotQueue.tick());
        NeoForge.EVENT_BUS.addListener(CombatWalkersMod::onServerTick);
        NeoForge.EVENT_BUS.addListener(CombatWalkersMod::onReload);
        NeoForge.EVENT_BUS.addListener(CombatWalkerControllerMenu::tickOpenMenus);
        NeoForge.EVENT_BUS.addListener(CombatWalkerWeaponProxyMenu::tickOpenMenus);
        NeoForge.EVENT_BUS.addListener(CombatWalkerPilotHudPayload::tick);
        NeoForge.EVENT_BUS.addListener(MissileThreats::tick);
        NeoForge.EVENT_BUS.addListener(CombatWalkerRadarHudPayload::tick);
        NeoForge.EVENT_BUS.addListener(CombatWalkerArmamentHudPayload::tick);
        NeoForge.EVENT_BUS.addListener(CombatWalkerFireReceiptPayload::tick);
        NeoForge.EVENT_BUS.addListener(CombatWalkerAssistAimPayload::tick);
        NeoForge.EVENT_BUS.addListener(CombatWalkerCombatEvents::onBreak);
        NeoForge.EVENT_BUS.addListener(CombatWalkerCombatEvents::onLeftClickBlock);
        NeoForge.EVENT_BUS.addListener(CombatWalkerCombatEvents::onProjectileImpact);
        NeoForge.EVENT_BUS.addListener(CombatWalkerCombatEvents::onExplosionDetonate);
        NeoForge.EVENT_BUS.addListener(CombatWalkerShotOwnership::onEntityJoin);
        if (FMLEnvironment.dist == Dist.CLIENT) {
            ClientSetup.init(modBus);
        }
    }

    private static void addCreative(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey().equals(ModContent.TAB.getKey())) {
            event.accept(ModRegistry.CONTROL_CHAIR_ITEM.get());
            event.accept(ModRegistry.COMBAT_WALKER_CONTROLLER_ITEM.get());
            event.accept(ModRegistry.COMBAT_WALKER_WEAPON_PROXY_ITEM.get());
            event.accept(ModRegistry.COMBAT_WALKER_ENERGY_PROXY_ITEM.get());
            event.accept(ModRegistry.CBC_MOUNT_PROXY_ITEM.get());
            event.accept(ModRegistry.IFF_CONTROLLER_ITEM.get());
            event.accept(ModRegistry.AUTONOMOUS_COMPUTER_ITEM.get());
            event.accept(ModRegistry.WALKER_HAND_ITEM.get());
            event.accept(ModRegistry.TRAINING_SMG.get());
            event.accept(ModRegistry.TRAINING_AUTOCANNON.get());
            event.accept(ModRegistry.GUIDANCE_PROXIMITY_FUZE.get());
            event.accept(ModRegistry.GUIDANCE_IMPACT_FUZE.get());
            event.accept(ModRegistry.GUIDANCE_HIGH_PERFORMANCE_IMPACT_FUZE.get());
            event.accept(ModRegistry.COMBAT_WALKER_CORE_LIGHT.get());
            event.accept(ModRegistry.COMBAT_WALKER_CORE_STANDARD.get());
            event.accept(ModRegistry.COMBAT_WALKER_CORE_HEAVY.get());
            event.accept(ModRegistry.COMBAT_WALKER_CORE_EXPERIMENTAL.get());
            event.accept(ModRegistry.COMBAT_WALKER_RADAR_CONTROLLER_ITEM.get());
            event.accept(ModRegistry.COMBAT_WALKER_MISSILE_RADAR_CONTROLLER_ITEM.get());
            event.accept(ModRegistry.COMBAT_WALKER_AUXILIARY_LOCK_CONTROLLER_ITEM.get());
            event.accept(ModRegistry.COMBAT_WALKER_SMALL_SHIELD_RECHARGER_ITEM.get());
            event.accept(ModRegistry.COMBAT_WALKER_MEDIUM_SHIELD_RECHARGER_ITEM.get());
            event.accept(ModRegistry.COMBAT_WALKER_LARGE_SHIELD_RECHARGER_ITEM.get());
            event.accept(ModRegistry.COMBAT_WALKER_SMALL_ARMOR_REPAIRER_ITEM.get());
            event.accept(ModRegistry.COMBAT_WALKER_MEDIUM_ARMOR_REPAIRER_ITEM.get());
            event.accept(ModRegistry.COMBAT_WALKER_LARGE_ARMOR_REPAIRER_ITEM.get());
            event.accept(ModRegistry.COMBAT_WALKER_ADAPTIVE_SHIELD_AMPLIFIER_ITEM.get());
            event.accept(ModRegistry.COMBAT_WALKER_REACTIVE_ARMOR_AMPLIFIER_ITEM.get());
            event.accept(ModRegistry.COMBAT_WALKER_SELF_TUNING_SHIELD_MASK_ITEM.get());
            event.accept(ModRegistry.COMBAT_WALKER_VOLTAGE_NANOFILM_ITEM.get());
            event.accept(ModRegistry.COMBAT_WALKER_MINING_LASER_ITEM.get());
            event.accept(ModRegistry.COMBAT_WALKER_SURFACE_MINER_ITEM.get());
        }
    }

    private static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity().level() instanceof ServerLevel level) {
            ChairFaceSignals.clearPlayer(level, event.getEntity().getUUID());
            ChairRedstoneChannels.clearPlayer(level, event.getEntity().getUUID());
        }
        CombatWalkerPilotHudPayload.clearPlayer(event.getEntity().getUUID());
        MissileThreats.clearPlayer(event.getEntity().getUUID());
        CombatWalkerRadarHudPayload.clearPlayer(event.getEntity().getUUID());
        CombatWalkerArmamentHudPayload.clearPlayer(event.getEntity().getUUID());
        CombatWalkerFireReceiptPayload.clearPlayer(event.getEntity().getUUID());
        CombatWalkerAssistAimPayload.clearPlayer(event.getEntity().getUUID());
        PilotAuthority.clearPlayer(event.getEntity().getUUID());
        PilotHudSession.clearPlayer(event.getEntity().getUUID());
    }

    private static void onServerStopped(ServerStoppedEvent event) {
        ChairFaceSignals.clearAll();
        ChairRedstoneChannels.clearAll();
        AutonomousFireControl.clear();
        IffService.clear();
        ArmamentCoordinator.clearAll();
        WalkerMinerRuntime.releaseAll();
        CbcBallisticsCache.invalidateAll();
        CombatWalkerPilotHudPayload.clearAll();
        MissileThreats.clearAll();
        CombatWalkerRadarHudPayload.clearAll();
        CombatWalkerArmamentHudPayload.clearAll();
        CombatWalkerFireReceiptPayload.clearAll();
        CombatWalkerAssistAimPayload.clearAll();
        PilotAuthority.clearAll();
        PilotHudSession.clearAll();
    }

    private static void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) {
            PhysicalLinks.clear(level);
            AutonomousFireControl.unload(level);
            PilotQueue.unload(level);
            ArmamentCoordinator.releaseLevel(level);
            WalkerMinerRuntime.releaseLevel(level);
        }
    }

    private static void onServerTick(ServerTickEvent.Post event) {
        ChairFaceSignals.tick();
        ChairRedstoneChannels.tick();
    }

    private static void onReload(AddReloadListenerEvent event) {
        // Profile values are read from CBC's datapack-driven munition
        // properties. Drop them before the new resources become active.
        CbcBallisticsCache.invalidateAll();
    }
}
