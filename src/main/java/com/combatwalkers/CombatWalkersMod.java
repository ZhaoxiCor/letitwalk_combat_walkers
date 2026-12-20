package com.combatwalkers;

import com.combatwalkers.client.ClientSetup;
import com.combatwalkers.network.ExitChairPayload;
import com.combatwalkers.network.OpenRedstoneMenuPayload;
import dev.letitwalk.ModContent;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;

@Mod(ModRegistry.MOD_ID)
public final class CombatWalkersMod {
    public CombatWalkersMod(IEventBus modBus, ModContainer container) {
        ModRegistry.register(modBus);
        modBus.addListener(CombatWalkersMod::addCreative);
        modBus.addListener(ExitChairPayload::register);
        modBus.addListener(OpenRedstoneMenuPayload::register);
        if (FMLEnvironment.dist == Dist.CLIENT) {
            ClientSetup.init(modBus);
        }
    }

    private static void addCreative(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey().equals(ModContent.TAB.getKey())) {
            event.accept(ModRegistry.CONTROL_CHAIR_ITEM.get());
        }
    }
}
