package com.combatwalkers.gametest;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.armament.runtime.ArmamentCoordinator;
import com.combatwalkers.content.CombatWalkerAccess;
import com.combatwalkers.content.CombatWalkerEquipmentBlock;
import com.combatwalkers.content.CombatWalkerEquipmentBlockItem;
import com.combatwalkers.content.WalkerEquipmentRules;
import com.combatwalkers.content.WalkerEquipmentSlot;
import com.combatwalkers.content.WalkerEquipmentState;
import dev.letitwalk.content.SimpleFacingBlock;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import dev.letitwalk.demo.DemoWalkers;
import dev.letitwalk.walker.WalkerAssembler;
import dev.letitwalk.walker.WalkerTracker;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.companion.math.BoundingBox3d;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;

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

    @GameTest(template = "chair_test", batch = "walker_equipment")
    public static void controllerBlocksBindCostsPersistAndValidate(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos corePos = h.absolutePos(new BlockPos(4, 2, 4));
        TestWalkerCore core = new TestWalkerCore(corePos);
        core.setLevel(level);
        CombatWalkerAccess access = (CombatWalkerAccess) (Object) core;
        if (!access.convertToCombatWalker()) {
            h.fail("could not convert equipment test core");
            return;
        }
        if (!WalkerEquipmentRules.resolve(core).isEmpty() || WalkerEquipmentRules.hasRadar(core)
                || WalkerEquipmentRules.hasAuxiliaryLock(core)
                || WalkerEquipmentRules.load(core).cpu() != 0.0D
                || WalkerEquipmentRules.load(core).powerGrid() != 0.0D) {
            h.fail("combat walker must start with no controller blocks, no capabilities and zero load");
            return;
        }

        if (!WalkerEquipmentTestSupport.install(level, core, access, WalkerEquipmentSlot.RADAR_CONTROLLER)
                || !WalkerEquipmentTestSupport.install(level, core, access,
                WalkerEquipmentSlot.AUXILIARY_LOCK_CONTROLLER)) {
            h.fail("could not place controller blocks for equipment test");
            return;
        }
        WalkerEquipmentState equipment = access.getEquipmentState();
        if (equipment == null) {
            h.fail("controller block placement did not create cached positions on the core");
            return;
        }
        BlockPos radarPos = equipment.position(WalkerEquipmentSlot.RADAR_CONTROLLER);
        BlockPos auxiliaryPos = equipment.position(WalkerEquipmentSlot.AUXILIARY_LOCK_CONTROLLER);
        if (radarPos == null || auxiliaryPos == null
                || !level.getBlockState(radarPos).is(ModRegistry.COMBAT_WALKER_RADAR_CONTROLLER.get())
                || !level.getBlockState(auxiliaryPos)
                .is(ModRegistry.COMBAT_WALKER_AUXILIARY_LOCK_CONTROLLER.get())) {
            h.fail("controller blocks were not placed/bound as physical blocks: radar=" + radarPos
                    + " auxiliary=" + auxiliaryPos);
            return;
        }
        var radarLoad = WalkerEquipmentSlot.RADAR_CONTROLLER.loadRequirement();
        var auxiliaryLoad = WalkerEquipmentSlot.AUXILIARY_LOCK_CONTROLLER.loadRequirement();
        WalkerEquipmentRules.Snapshot snapshot = WalkerEquipmentRules.resolve(core);
        if (radarLoad.cpu() != 5.0D || radarLoad.powerGrid() != 2.0D
                || auxiliaryLoad.cpu() != 5.0D || auxiliaryLoad.powerGrid() != 2.0D
                || !snapshot.hasRadar() || !snapshot.hasAuxiliaryLock()
                || snapshot.load().cpu() != 10.0D || snapshot.load().powerGrid() != 4.0D) {
            h.fail("controller block loads or capability gates mismatch: " + snapshot.load());
            return;
        }

        // Controller block items are blocks with the dedicated facing property
        // and matching block-item wrappers, registered under stable block ids.
        for (WalkerEquipmentSlot slot : WalkerEquipmentSlot.values()) {
            var blockStack = new ItemStack(WalkerEquipmentTestSupport.blockFor(slot));
            if (!(WalkerEquipmentTestSupport.blockFor(slot) instanceof CombatWalkerEquipmentBlock block)
                    || block.slot() != slot
                    || !(blockStack.getItem() instanceof CombatWalkerEquipmentBlockItem item)
                    || item.slot() != slot
                    || !block.defaultBlockState().hasProperty(CombatWalkerEquipmentBlock.FACING)) {
                h.fail("controller block/item registration mismatch for " + slot);
                return;
            }
        }

        // A block item cannot be placed on a plain ground block / non-walker.
        BlockPos groundPos = h.absolutePos(new BlockPos(1, 1, 1));
        level.setBlockAndUpdate(groundPos, Blocks.STONE.defaultBlockState());
        Player player = h.makeMockPlayer(GameType.SURVIVAL);
        ItemStack radarItem = new ItemStack(ModRegistry.COMBAT_WALKER_RADAR_CONTROLLER_ITEM.get());
        InteractionResult offWalker = ModRegistry.COMBAT_WALKER_RADAR_CONTROLLER_ITEM.get().useOn(
                new UseOnContext(level, player, InteractionHand.MAIN_HAND, radarItem,
                        new BlockHitResult(Vec3.atCenterOf(groundPos), Direction.UP, groundPos, false)));
        if (offWalker != InteractionResult.FAIL
                || !level.getBlockState(groundPos.above()).isAir()) {
            h.fail("controller block item was placeable off a combat walker: result=" + offWalker);
            return;
        }

        // Duplicate controller blocks never stack their load or steal the
        // already-valid slot.
        BlockPos duplicatePos = corePos.offset(0, 0, -2);
        level.setBlockAndUpdate(duplicatePos, WalkerEquipmentTestSupport.stateFor(
                WalkerEquipmentSlot.RADAR_CONTROLLER));
        WalkerEquipmentRules.bindPlaced(core, duplicatePos, WalkerEquipmentSlot.RADAR_CONTROLLER);
        if (!radarPos.equals(equipment.position(WalkerEquipmentSlot.RADAR_CONTROLLER))
                || WalkerEquipmentRules.load(core).cpu() != 10.0D
                || WalkerEquipmentRules.load(core).powerGrid() != 4.0D) {
            h.fail("a second radar controller block replaced the bound slot or stacked its load");
            return;
        }
        level.setBlockAndUpdate(duplicatePos, Blocks.AIR.defaultBlockState());

        // NBT round trip through the core keeps the two physical block
        // positions and restores capability + load after reload.
        CompoundTag coreTag = new CompoundTag();
        core.write(coreTag, level.registryAccess(), false);
        TestWalkerCore restored = new TestWalkerCore(corePos);
        restored.setLevel(level);
        restored.read(coreTag, level.registryAccess(), false);
        CombatWalkerAccess restoredAccess = (CombatWalkerAccess) (Object) restored;
        WalkerEquipmentRules.Snapshot restoredSnapshot = WalkerEquipmentRules.resolve(restored);
        if (!restoredSnapshot.hasRadar() || !restoredSnapshot.hasAuxiliaryLock()
                || !radarPos.equals(restoredAccess.getEquipmentState()
                .position(WalkerEquipmentSlot.RADAR_CONTROLLER))
                || restoredSnapshot.load().cpu() != 10.0D
                || restoredSnapshot.load().powerGrid() != 4.0D) {
            h.fail("controller block bindings were not restored from core NBT");
            return;
        }

        // Old 0.0.53 item-slot equipment data is ignored: only physical blocks count.
        CompoundTag legacyEquipment = new CompoundTag();
        ListTag legacyItems = new ListTag();
        CompoundTag legacyEntry = new CompoundTag();
        legacyEntry.putString("Slot", "radar_controller");
        legacyItems.add(legacyEntry);
        legacyEquipment.put("Items", legacyItems);
        if (!WalkerEquipmentState.load(legacyEquipment, level.registryAccess()).isEmpty()) {
            h.fail("legacy item-slot equipment NBT must not restore block controllers");
            return;
        }

        // Wrong block type at a cached slot is rejected and clears the binding.
        equipment.setPosition(WalkerEquipmentSlot.RADAR_CONTROLLER, auxiliaryPos);
        WalkerEquipmentRules.Snapshot wrongType = WalkerEquipmentRules.resolve(core);
        if (wrongType.hasRadar() || !wrongType.hasAuxiliaryLock()
                || wrongType.load().cpu() != 5.0D || wrongType.load().powerGrid() != 2.0D
                || equipment.position(WalkerEquipmentSlot.RADAR_CONTROLLER) != null) {
            h.fail("a controller block at a mismatched cached slot was accepted: " + wrongType);
            return;
        }
        equipment.setPosition(WalkerEquipmentSlot.RADAR_CONTROLLER, radarPos);

        // Breaking/removing the physical blocks disables each capability and
        // releases its reservation independently.
        WalkerEquipmentTestSupport.remove(level, core, access, WalkerEquipmentSlot.RADAR_CONTROLLER);
        WalkerEquipmentRules.Snapshot afterRadar = WalkerEquipmentRules.resolve(core);
        if (afterRadar.hasRadar() || !afterRadar.hasAuxiliaryLock()
                || afterRadar.load().cpu() != 5.0D || afterRadar.load().powerGrid() != 2.0D) {
            h.fail("removing the radar controller block did not disable radar and release 5/2: "
                    + afterRadar.load());
            return;
        }
        WalkerEquipmentTestSupport.remove(level, core, access, WalkerEquipmentSlot.AUXILIARY_LOCK_CONTROLLER);
        WalkerEquipmentRules.Snapshot afterBoth = WalkerEquipmentRules.resolve(core);
        if (!afterBoth.isEmpty() || afterBoth.load().cpu() != 0.0D
                || afterBoth.load().powerGrid() != 0.0D) {
            h.fail("removing both controller blocks did not release all load: " + afterBoth.load());
            return;
        }
        h.succeed();
    }

    @GameTest(template = "chair_test", batch = "walker_equipment")
    public static void missileRadarControllerIsSeparateFiveTwoEquipmentSlot(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos corePos = h.absolutePos(new BlockPos(4, 2, 4));
        TestWalkerCore core = new TestWalkerCore(corePos);
        core.setLevel(level);
        CombatWalkerAccess access = (CombatWalkerAccess) (Object) core;
        if (!access.convertToCombatWalker() || access.getOrCreateWeaponState() == null
                || access.getCombatWalkerState() == null) {
            h.fail("could not prepare combat walker core for missile radar test");
            return;
        }
        var load = WalkerEquipmentSlot.MISSILE_RADAR_CONTROLLER.loadRequirement();
        ItemStack missileRadarStack = new ItemStack(
                WalkerEquipmentTestSupport.blockFor(WalkerEquipmentSlot.MISSILE_RADAR_CONTROLLER));
        if (load.cpu() != 5.0D || load.powerGrid() != 2.0D
                || !ModRegistry.COMBAT_WALKER_MISSILE_RADAR_CONTROLLER.get()
                .defaultBlockState().hasProperty(CombatWalkerEquipmentBlock.FACING)
                || !(missileRadarStack.getItem() instanceof CombatWalkerEquipmentBlockItem item)
                || item.slot() != WalkerEquipmentSlot.MISSILE_RADAR_CONTROLLER) {
            h.fail("missile radar controller block/item registration or 5 CPU / 2 PG load mismatch");
            return;
        }
        if (!WalkerEquipmentTestSupport.install(level, core, access,
                WalkerEquipmentSlot.MISSILE_RADAR_CONTROLLER)) {
            h.fail("could not install missile radar controller block");
            return;
        }
        WalkerEquipmentRules.Snapshot snapshot = WalkerEquipmentRules.resolve(core);
        if (!snapshot.hasMissileRadar() || snapshot.hasRadar() || snapshot.load().cpu() != 5.0D
                || snapshot.load().powerGrid() != 2.0D) {
            h.fail("missile radar must be its own 5/2 slot and must not enable the optical radar: " + snapshot);
            return;
        }
        CompoundTag tag = new CompoundTag();
        core.write(tag, level.registryAccess(), false);
        CompoundTag equipmentTag = tag.getCompound("cbwEquipmentState");
        if (!equipmentTag.contains("MissileRadarControllerPos", 4)) {
            h.fail("missile radar installation was not persisted on the core: " + equipmentTag);
            return;
        }
        TestWalkerCore restored = new TestWalkerCore(corePos);
        restored.setLevel(level);
        restored.read(tag, level.registryAccess(), false);
        WalkerEquipmentRules.Snapshot restoredSnapshot = WalkerEquipmentRules.resolve(restored);
        if (!restoredSnapshot.hasMissileRadar() || restoredSnapshot.hasRadar()
                || restoredSnapshot.load().cpu() != 5.0D || restoredSnapshot.load().powerGrid() != 2.0D) {
            h.fail("missile radar binding was not restored from core NBT: " + restoredSnapshot);
            return;
        }
        WalkerEquipmentTestSupport.remove(level, core, access, WalkerEquipmentSlot.MISSILE_RADAR_CONTROLLER);
        WalkerEquipmentRules.Snapshot after = WalkerEquipmentRules.resolve(core);
        if (!after.isEmpty() || after.hasMissileRadar() || after.hasRadar()
                || after.load().cpu() != 0.0D || after.load().powerGrid() != 0.0D) {
            h.fail("removing the missile radar block must release its 5/2 load: " + after.load());
            return;
        }
        h.succeed();
    }

    @GameTest(template = "walker_arena", timeoutTicks = 400, batch = "walker_equipment")
    public static void controllerBlocksOnRealWalkerHullBindBreakAndReleaseLoad(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos pad = giantPad(level, 89);
        BlockPos placedCore = DemoWalkers.place(level, pad.above(), Direction.SOUTH,
                DemoWalkers.Type.BUILT_GIANT, pad.getY() + 1);
        Component assembled = WalkerAssembler.assemble(level, placedCore);
        if (assembled == null || assembled.getString().toLowerCase(Locale.ROOT).contains("could not")
                || assembled.getString().toLowerCase(Locale.ROOT).contains("need")) {
            h.fail("walker assembly for controller block test failed: " + assembled);
            return;
        }
        h.startSequence().thenExecuteFor(80, () -> {
        }).thenExecute(() -> {
            SubLevel hull = findWalker(h, pad);
            WalkerCoreBlockEntity core = hull == null ? null : coreAt(level, hull);
            if (hull == null || core == null || !(core instanceof CombatWalkerAccess access)) {
                h.fail("assembled Sable walker/core missing for controller block test");
                return;
            }
            if (!access.isCombatWalker() && !access.convertToCombatWalker()) {
                h.fail("could not convert assembled walker for controller block test");
                return;
            }
            if (!WalkerEquipmentRules.resolve(core).isEmpty()) {
                h.fail("freshly converted walker reported controller blocks without any placed");
                return;
            }
            if (!WalkerEquipmentTestSupport.installOnHull(level, hull, core, access,
                    WalkerEquipmentSlot.RADAR_CONTROLLER)) {
                h.fail("radar controller block placement on real hull did not bind through onPlace");
                return;
            }
            WalkerEquipmentState equipment = access.getEquipmentState();
            BlockPos radarPos = equipment == null ? null
                    : equipment.position(WalkerEquipmentSlot.RADAR_CONTROLLER);
            if (radarPos == null
                    || !level.getBlockState(radarPos).is(ModRegistry.COMBAT_WALKER_RADAR_CONTROLLER.get())
                    || !WalkerEquipmentRules.hasRadar(core)
                    || WalkerEquipmentRules.load(core).cpu() != 5.0D
                    || WalkerEquipmentRules.load(core).powerGrid() != 2.0D) {
                h.fail("radar controller block on real hull did not bind as installed: pos=" + radarPos);
                return;
            }
            ArmamentCoordinator.tick(core);
            if (access.getWeaponState() == null
                    || access.getCombatWalkerState().cpu() != 5.0D
                    || access.getCombatWalkerState().powerGrid() != 2.0D) {
                h.fail("coordinator did not create empty weapon state and reserve 5 CPU / 2 PG "
                        + "for the real hull radar controller block: cpu="
                        + access.getCombatWalkerState().cpu() + " pg="
                        + access.getCombatWalkerState().powerGrid());
                return;
            }
            if (!WalkerEquipmentTestSupport.installOnHull(level, hull, core, access,
                    WalkerEquipmentSlot.AUXILIARY_LOCK_CONTROLLER)) {
                h.fail("auxiliary lock controller block placement on real hull did not bind through onPlace");
                return;
            }
            ArmamentCoordinator.tick(core);
            if (!WalkerEquipmentRules.hasAuxiliaryLock(core)
                    || access.getCombatWalkerState().cpu() != 10.0D
                    || access.getCombatWalkerState().powerGrid() != 4.0D) {
                h.fail("two real hull controller blocks must reserve 10 CPU / 4 PG: cpu="
                        + access.getCombatWalkerState().cpu() + " pg="
                        + access.getCombatWalkerState().powerGrid());
                return;
            }
            BlockPos auxiliaryPos = equipment.position(WalkerEquipmentSlot.AUXILIARY_LOCK_CONTROLLER);
            level.setBlockAndUpdate(radarPos, Blocks.AIR.defaultBlockState());
            ArmamentCoordinator.tick(core);
            if (WalkerEquipmentRules.hasRadar(core) || !WalkerEquipmentRules.hasAuxiliaryLock(core)
                    || equipment.position(WalkerEquipmentSlot.RADAR_CONTROLLER) != null
                    || access.getCombatWalkerState().cpu() != 5.0D
                    || access.getCombatWalkerState().powerGrid() != 2.0D) {
                h.fail("breaking the real hull radar controller block did not clear its binding or release 5/2");
                return;
            }
            if (auxiliaryPos == null) {
                h.fail("auxiliary lock controller block position missing on real hull");
                return;
            }
            level.setBlockAndUpdate(auxiliaryPos, Blocks.AIR.defaultBlockState());
            ArmamentCoordinator.tick(core);
            if (!WalkerEquipmentRules.resolve(core).isEmpty()
                    || access.getCombatWalkerState().cpu() != 0.0D
                    || access.getCombatWalkerState().powerGrid() != 0.0D) {
                h.fail("breaking the real hull auxiliary controller block did not release all load");
                return;
            }
            if (!WalkerEquipmentTestSupport.installOnHull(level, hull, core, access,
                    WalkerEquipmentSlot.SMALL_SHIELD_RECHARGER)) {
                h.fail("small shield recharger block placement on real hull did not bind through onPlace");
                return;
            }
            BlockPos rechargerPos = equipment.position(WalkerEquipmentSlot.SMALL_SHIELD_RECHARGER);
            ArmamentCoordinator.tick(core);
            if (rechargerPos == null
                    || !level.getBlockState(rechargerPos).is(ModRegistry.COMBAT_WALKER_SMALL_SHIELD_RECHARGER.get())
                    || !WalkerEquipmentRules.has(core, WalkerEquipmentSlot.SMALL_SHIELD_RECHARGER)
                    || access.getCombatWalkerState().cpu() != 5.0D
                    || access.getCombatWalkerState().powerGrid() != 2.0D) {
                h.fail("real hull small shield recharger did not bind or reserve 5 CPU / 2 PG: pos="
                        + rechargerPos + " cpu=" + access.getCombatWalkerState().cpu()
                        + " pg=" + access.getCombatWalkerState().powerGrid());
                return;
            }
            level.setBlockAndUpdate(rechargerPos, Blocks.AIR.defaultBlockState());
            ArmamentCoordinator.tick(core);
            if (WalkerEquipmentRules.has(core, WalkerEquipmentSlot.SMALL_SHIELD_RECHARGER)
                    || equipment.position(WalkerEquipmentSlot.SMALL_SHIELD_RECHARGER) != null
                    || !WalkerEquipmentRules.resolve(core).isEmpty()
                    || access.getCombatWalkerState().cpu() != 0.0D
                    || access.getCombatWalkerState().powerGrid() != 0.0D) {
                h.fail("breaking the real hull small shield recharger did not clear its binding and 5/2 load");
                return;
            }
            ArmamentCoordinator.release(core);
            h.succeed();
        });
    }

    private static BlockPos giantPad(ServerLevel level, int slot) {
        BlockPos pad = new BlockPos(slot * 96, 100, 0);
        for (int cx = pad.getX() - 40 >> 4; cx <= pad.getX() + 40 >> 4; cx++) {
            for (int cz = pad.getZ() - 40 >> 4; cz <= pad.getZ() + 130 >> 4; cz++) {
                level.setChunkForced(cx, cz, true);
            }
        }
        for (int x = -20; x < 20; x++) {
            for (int z = -20; z < 160; z++) {
                level.setBlock(pad.offset(x, 0, z), Blocks.STONE.defaultBlockState(), 3);
                for (int y = 1; y < 42; y++) {
                    level.setBlock(pad.offset(x, y, z), Blocks.AIR.defaultBlockState(), 3);
                }
            }
        }
        return pad;
    }

    @Nullable
    private static SubLevel findWalker(GameTestHelper h, BlockPos pad) {
        BoundingBox3d box = new BoundingBox3d(pad.getX() - 30, pad.getY() - 4, pad.getZ() - 30,
                pad.getX() + 30, pad.getY() + 40, pad.getZ() + 140);
        for (SubLevel sub : Sable.HELPER.getAllIntersecting(h.getLevel(), box)) {
            if (WalkerTracker.coreOf(sub) != null) {
                return sub;
            }
        }
        return null;
    }

    @Nullable
    private static WalkerCoreBlockEntity coreAt(ServerLevel level, SubLevel sub) {
        BlockPos pos = WalkerTracker.coreOf(sub);
        return pos != null ? WalkerCoreBlockEntity.at(level, pos) : null;
    }
}
