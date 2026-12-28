package com.combatwalkers.gametest;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.content.CombatWalkerAccess;
import com.combatwalkers.content.CombatWalkerControllerMenu;
import com.combatwalkers.content.WalkerEquipmentRules;
import com.combatwalkers.content.WalkerEquipmentSlot;
import com.combatwalkers.content.WalkerEquipmentState;
import dev.letitwalk.content.SimpleFacingBlock;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(ModRegistry.MOD_ID)
@PrefixGameTestTemplate(false)
public final class WalkerEquipmentGameTests {
    private WalkerEquipmentGameTests() {
    }

    private static final class TestWalkerCore extends WalkerCoreBlockEntity {
        private TestWalkerCore(BlockPos pos) {
            super(dev.letitwalk.ModContent.WALKER_CORE_BE.get(), pos,
                    dev.letitwalk.ModContent.WALKER_CORE.get().defaultBlockState()
                            .setValue(SimpleFacingBlock.FACING, Direction.SOUTH));
        }
    }

    private static TestWalkerCore combatCore(GameTestHelper h) {
        TestWalkerCore core = new TestWalkerCore(h.absolutePos(new BlockPos(1, 1, 1)));
        core.setLevel(h.getLevel());
        return core;
    }

    @GameTest(template = "chair_test", batch = "walker_equipment")
    public static void equipmentItemsEnforceSlotsCostsAndPersistOnCore(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        TestWalkerCore core = combatCore(h);
        CombatWalkerAccess access = (CombatWalkerAccess) (Object) core;
        if (!access.convertToCombatWalker()) {
            h.fail("could not convert equipment test core");
            return;
        }
        if (access.getEquipmentState() != null || WalkerEquipmentRules.hasRadar(access)
                || WalkerEquipmentRules.hasAuxiliaryLock(access)
                || WalkerEquipmentRules.load(access).cpu() != 0.0D
                || WalkerEquipmentRules.load(access).powerGrid() != 0.0D) {
            h.fail("combat walker must start with no equipment, no capabilities and zero equipment load");
            return;
        }

        WalkerEquipmentState equipment = access.getOrCreateEquipmentState();
        ItemStack radar = new ItemStack(ModRegistry.RADAR_CONTROLLER.get());
        ItemStack auxiliary = new ItemStack(ModRegistry.AUXILIARY_LOCK_CONTROLLER.get());
        if (equipment == null
                || equipment.set(WalkerEquipmentSlot.RADAR_CONTROLLER, auxiliary)
                || equipment.set(WalkerEquipmentSlot.AUXILIARY_LOCK_CONTROLLER, radar)
                || !equipment.set(WalkerEquipmentSlot.RADAR_CONTROLLER, radar)
                || equipment.set(WalkerEquipmentSlot.RADAR_CONTROLLER, radar)
                || !equipment.set(WalkerEquipmentSlot.AUXILIARY_LOCK_CONTROLLER, auxiliary)) {
            h.fail("equipment slots did not enforce the matching controller item / single change semantics");
            return;
        }
        var radarLoad = WalkerEquipmentSlot.RADAR_CONTROLLER.loadRequirement();
        var auxiliaryLoad = WalkerEquipmentSlot.AUXILIARY_LOCK_CONTROLLER.loadRequirement();
        if (radarLoad.cpu() != 5.0D || radarLoad.powerGrid() != 2.0D
                || auxiliaryLoad.cpu() != 5.0D || auxiliaryLoad.powerGrid() != 2.0D
                || equipment.loadRequirement().cpu() != 10.0D
                || equipment.loadRequirement().powerGrid() != 4.0D
                || !WalkerEquipmentRules.hasRadar(access)
                || !WalkerEquipmentRules.hasAuxiliaryLock(access)) {
            h.fail("controller loads or capability gates mismatch: " + equipment.loadRequirement());
            return;
        }

        WalkerEquipmentState reloaded = WalkerEquipmentState.load(
                equipment.save(level.registryAccess()), level.registryAccess());
        if (!reloaded.isInstalled(WalkerEquipmentSlot.RADAR_CONTROLLER)
                || !reloaded.isInstalled(WalkerEquipmentSlot.AUXILIARY_LOCK_CONTROLLER)
                || !reloaded.get(WalkerEquipmentSlot.RADAR_CONTROLLER).is(ModRegistry.RADAR_CONTROLLER.get())
                || !reloaded.get(WalkerEquipmentSlot.AUXILIARY_LOCK_CONTROLLER)
                .is(ModRegistry.AUXILIARY_LOCK_CONTROLLER.get())) {
            h.fail("equipment state NBT round trip lost an installed controller");
            return;
        }

        // A malformed save cannot install a controller into the wrong slot or
        // leave a second copy in the same slot.
        CompoundTag malformed = new CompoundTag();
        CompoundTag radarItem = (CompoundTag) radar.save(level.registryAccess());
        CompoundTag auxiliaryItem = (CompoundTag) auxiliary.save(level.registryAccess());
        CompoundTag wrongSlot = new CompoundTag();
        wrongSlot.putString("Slot", "radar_controller");
        wrongSlot.put("Item", auxiliaryItem);
        CompoundTag duplicate = new CompoundTag();
        duplicate.putString("Slot", "radar_controller");
        duplicate.put("Item", radarItem);
        var list = new net.minecraft.nbt.ListTag();
        list.add(wrongSlot);
        list.add(duplicate);
        list.add(duplicate);
        malformed.put("Items", list);
        WalkerEquipmentState sanitized = WalkerEquipmentState.load(malformed, level.registryAccess());
        if (!sanitized.isInstalled(WalkerEquipmentSlot.RADAR_CONTROLLER)
                || sanitized.isInstalled(WalkerEquipmentSlot.AUXILIARY_LOCK_CONTROLLER)
                || !sanitized.get(WalkerEquipmentSlot.RADAR_CONTROLLER).is(ModRegistry.RADAR_CONTROLLER.get())) {
            h.fail("malformed equipment NBT installed an item into the wrong slot or duplicated it");
            return;
        }

        // Persisting through the core block entity keeps both controllers and
        // re-enables the capability gates after a re-read.
        CompoundTag coreTag = new CompoundTag();
        core.write(coreTag, level.registryAccess(), false);
        TestWalkerCore restored = new TestWalkerCore(h.absolutePos(new BlockPos(1, 1, 1)));
        restored.setLevel(level);
        restored.read(coreTag, level.registryAccess(), false);
        CombatWalkerAccess restoredAccess = (CombatWalkerAccess) (Object) restored;
        if (restoredAccess.getEquipmentState() == null
                || !WalkerEquipmentRules.hasRadar(restoredAccess)
                || !WalkerEquipmentRules.hasAuxiliaryLock(restoredAccess)
                || restoredAccess.getEquipmentState().loadRequirement().cpu() != 10.0D
                || restoredAccess.getEquipmentState().loadRequirement().powerGrid() != 4.0D) {
            h.fail("installed controllers were not restored from core NBT");
            return;
        }
        restoredAccess.getEquipmentState().set(WalkerEquipmentSlot.RADAR_CONTROLLER, ItemStack.EMPTY);
        if (WalkerEquipmentRules.hasRadar(restoredAccess)
                || !WalkerEquipmentRules.hasAuxiliaryLock(restoredAccess)
                || restoredAccess.getEquipmentState().loadRequirement().cpu() != 5.0D
                || restoredAccess.getEquipmentState().loadRequirement().powerGrid() != 2.0D) {
            h.fail("removing the radar controller did not release its load or disable radar only");
            return;
        }
        h.succeed();
    }

    @GameTest(template = "chair_test", batch = "walker_equipment")
    public static void controllerMenuUsesDedicatedSlotsAndShiftClickTransfer(GameTestHelper h) {
        BlockPos pos = h.absolutePos(new BlockPos(1, 1, 1));
        TestWalkerCore core = combatCore(h);
        CombatWalkerAccess access = (CombatWalkerAccess) (Object) core;
        if (!access.convertToCombatWalker() || access.getCombatWalkerState() == null) {
            h.fail("could not prepare core for controller equipment menu test");
            return;
        }
        Player player = h.makeMockPlayer(GameType.SURVIVAL);
        CombatWalkerControllerMenu menu = new CombatWalkerControllerMenu(1, player.getInventory(),
                pos, access.getCombatWalkerState(), false, core);
        if (menu.slots.size() != CombatWalkerControllerMenu.TOTAL_SLOTS
                || CombatWalkerControllerMenu.PLAYER_SLOT_START != 3
                || CombatWalkerControllerMenu.TOTAL_SLOTS != 39) {
            h.fail("controller menu slot layout mismatch: slots=" + menu.slots.size());
            return;
        }
        var radarSlot = menu.slots.get(CombatWalkerControllerMenu.RADAR_SLOT);
        var auxiliarySlot = menu.slots.get(CombatWalkerControllerMenu.AUXILIARY_LOCK_SLOT);
        ItemStack radar = new ItemStack(ModRegistry.RADAR_CONTROLLER.get());
        ItemStack auxiliary = new ItemStack(ModRegistry.AUXILIARY_LOCK_CONTROLLER.get());
        ItemStack smg = new ItemStack(ModRegistry.TRAINING_SMG.get());
        if (!radarSlot.mayPlace(radar) || radarSlot.mayPlace(auxiliary) || radarSlot.mayPlace(smg)
                || !auxiliarySlot.mayPlace(auxiliary) || auxiliarySlot.mayPlace(radar)
                || auxiliarySlot.mayPlace(smg)
                || radarSlot.getMaxStackSize() != 1 || auxiliarySlot.getMaxStackSize() != 1) {
            h.fail("equipment slots must accept only their matching controller, one item each");
            return;
        }
        radarSlot.set(radar);
        auxiliarySlot.set(auxiliary);
        if (!WalkerEquipmentRules.hasRadar(access) || !WalkerEquipmentRules.hasAuxiliaryLock(access)
                || !radarSlot.getItem().is(ModRegistry.RADAR_CONTROLLER.get())
                || !auxiliarySlot.getItem().is(ModRegistry.AUXILIARY_LOCK_CONTROLLER.get())) {
            h.fail("server equipment slots did not persist into walker equipment state");
            return;
        }
        // Shift-clicking an equipped controller back to the player clears the
        // walker slot; shift-clicking a matching inventory item fills it again.
        menu.quickMoveStack(player, CombatWalkerControllerMenu.RADAR_SLOT);
        if (WalkerEquipmentRules.hasRadar(access) || !radarSlot.getItem().isEmpty()) {
            h.fail("shift-click from the radar equipment slot did not remove and return it");
            return;
        }
        menu.quickMoveStack(player, CombatWalkerControllerMenu.AUXILIARY_LOCK_SLOT);
        if (WalkerEquipmentRules.hasAuxiliaryLock(access) || !auxiliarySlot.getItem().isEmpty()) {
            h.fail("shift-click from the auxiliary equipment slot did not remove and return it");
            return;
        }
        player.getInventory().setItem(0, new ItemStack(ModRegistry.AUXILIARY_LOCK_CONTROLLER.get()));
        menu.quickMoveStack(player, CombatWalkerControllerMenu.PLAYER_SLOT_START + 27);
        if (!WalkerEquipmentRules.hasAuxiliaryLock(access)
                || !auxiliarySlot.getItem().is(ModRegistry.AUXILIARY_LOCK_CONTROLLER.get())
                || WalkerEquipmentRules.hasRadar(access)) {
            h.fail("quick-move did not route the auxiliary lock controller into its matching slot only");
            return;
        }
        h.succeed();
    }
}
