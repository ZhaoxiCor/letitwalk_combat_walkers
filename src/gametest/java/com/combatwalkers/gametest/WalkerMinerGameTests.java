package com.combatwalkers.gametest;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.armament.runtime.ArmamentCoordinator;
import com.combatwalkers.content.CombatWalkerAccess;
import com.combatwalkers.content.CombatWalkerEquipmentBlock;
import com.combatwalkers.content.CombatWalkerEquipmentBlockItem;
import com.combatwalkers.content.CombatWalkerState;
import com.combatwalkers.content.CombatWalkerWeaponProxyMenu;
import com.combatwalkers.content.MinerProxyInfo;
import com.combatwalkers.content.WalkerEquipmentRules;
import com.combatwalkers.content.WalkerEquipmentSlot;
import com.combatwalkers.content.WalkerEquipmentState;
import com.combatwalkers.content.WalkerMinerRules;
import com.combatwalkers.content.WalkerMinerRuntime;
import com.combatwalkers.content.WalkerWeaponState;
import com.combatwalkers.network.CannonProxyLayoutPayload;
import com.combatwalkers.network.CombatWalkerMinerLaserPayload;
import com.combatwalkers.network.MinerProxyLayoutPayload;
import com.combatwalkers.network.WeaponProxyLayoutPayload;
import dev.letitwalk.demo.DemoWalkers;
import dev.letitwalk.content.SimpleFacingBlock;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import dev.letitwalk.walker.LegRuntime;
import dev.letitwalk.walker.WalkerAssembler;
import dev.letitwalk.walker.WalkerTracker;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.BoundingBox3d;
import dev.ryanhcode.sable.sublevel.SubLevel;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.Container;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

@GameTestHolder(ModRegistry.MOD_ID)
@PrefixGameTestTemplate(false)
public final class WalkerMinerGameTests {
    private static final double EPS = 1.0E-6D;
    private static final WalkerEquipmentSlot LASER = WalkerEquipmentSlot.MINING_LASER;
    private static final WalkerEquipmentSlot SURFACE = WalkerEquipmentSlot.SURFACE_MINER;

    private WalkerMinerGameTests() {
    }

    private static final class TestWalkerCore extends WalkerCoreBlockEntity {
        private TestWalkerCore(BlockPos pos) {
            super(dev.letitwalk.ModContent.WALKER_CORE_BE.get(), pos,
                    dev.letitwalk.ModContent.WALKER_CORE.get().defaultBlockState()
                            .setValue(SimpleFacingBlock.FACING, Direction.SOUTH));
        }
    }

    private static TestWalkerCore newCore(ServerLevel level, BlockPos pos) {
        TestWalkerCore core = new TestWalkerCore(pos);
        core.setLevel(level);
        CombatWalkerAccess access = (CombatWalkerAccess) (Object) core;
        return access.convertToCombatWalker() ? core : null;
    }

    /** Template-local position for the 5x5x5 all-air chair_test structure. */
    private static BlockPos local(GameTestHelper h, int x, int y, int z) {
        return h.absolutePos(new BlockPos(x, y, z));
    }

    /**
     * Shared synthetic fixture: core at template centre (2,2,2), output proxy
     * at (2,4,2) and chest at (3,4,2). Miner install positions are the support
     * defaults: laser (3,2,2), surface miner (1,2,2).
     */
    private static BlockPos[] placeCoreAndOutput(GameTestHelper h, ServerLevel level) {
        BlockPos corePos = local(h, 2, 2, 2);
        BlockPos proxyPos = local(h, 2, 4, 2);
        BlockPos chestPos = local(h, 3, 4, 2);
        level.setBlockAndUpdate(proxyPos, ModRegistry.COMBAT_WALKER_WEAPON_PROXY.get().defaultBlockState());
        level.setBlockAndUpdate(chestPos, Blocks.CHEST.defaultBlockState());
        return new BlockPos[]{corePos, proxyPos, chestPos};
    }

    private static void runMinerTicks(WalkerCoreBlockEntity core, int ticks) {
        for (int i = 0; i < ticks; i++) {
            WalkerMinerRuntime.tick(core);
        }
    }

    private static boolean close(double actual, double expected) {
        return Math.abs(actual - expected) < EPS;
    }

    private static int countItem(ServerLevel level, BlockPos pos, Item item) {
        if (!(level.getBlockEntity(pos) instanceof Container container)) {
            return -1;
        }
        int count = 0;
        for (int i = 0; i < container.getContainerSize(); i++) {
            ItemStack stack = container.getItem(i);
            if (stack.is(item)) {
                count += stack.getCount();
            }
        }
        return count;
    }

    private static void fillContainerWithDirt(ServerLevel level, BlockPos pos) {
        if (level.getBlockEntity(pos) instanceof Container container) {
            for (int i = 0; i < container.getContainerSize(); i++) {
                container.setItem(i, new ItemStack(Blocks.DIRT, 64));
            }
            container.setChanged();
        }
    }

    private static List<ItemEntity> dropsNear(ServerLevel level, BlockPos pos, Item item) {
        return level.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(2.0D),
                entity -> entity.isAlive() && entity.getItem().is(item));
    }

    @GameTest(template = "chair_test", batch = "walker_miners", timeoutTicks = 100)
    public static void minerBlocksBindCostsPersistFiltersAndWeaponProxyMenu(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos corePos = local(h, 2, 2, 2);
        TestWalkerCore core = newCore(level, corePos);
        if (core == null) {
            h.fail("could not convert miner equipment test core");
            return;
        }
        CombatWalkerAccess access = (CombatWalkerAccess) (Object) core;
        CombatWalkerState combat = access.getCombatWalkerState();
        WalkerEquipmentState equipment = access.getOrCreateEquipmentState();
        if (combat == null || equipment == null || !WalkerEquipmentRules.resolve(core).isEmpty()) {
            h.fail("fresh miner test walker must be empty with equipment state available");
            return;
        }
        for (WalkerEquipmentSlot slot : new WalkerEquipmentSlot[]{LASER, SURFACE}) {
            var block = WalkerEquipmentTestSupport.blockFor(slot);
            if (!(block instanceof CombatWalkerEquipmentBlock equipmentBlock)
                    || equipmentBlock.slot() != slot
                    || !(block.asItem() instanceof CombatWalkerEquipmentBlockItem item)
                    || item.slot() != slot
                    || !block.defaultBlockState().hasProperty(CombatWalkerEquipmentBlock.FACING)) {
                h.fail("miner block/item registration mismatch for " + slot);
                return;
            }
            if (!WalkerEquipmentTestSupport.install(level, core, access, slot)) {
                h.fail("could not install miner block for " + slot);
                return;
            }
        }
        WalkerEquipmentRules.Snapshot both = WalkerEquipmentRules.resolve(core);
        if (!both.has(LASER) || !both.has(SURFACE)
                || !close(both.load().cpu(), 7.0D) || !close(both.load().powerGrid(), 14.0D)) {
            h.fail("two miners must reserve 2+5 CPU and 4+10 PG: " + both.load());
            return;
        }
        BlockPos laserPos = equipment.position(LASER);
        BlockPos surfacePos = equipment.position(SURFACE);

        // Duplicate blocks never replace the bound block or stack load.
        BlockPos duplicatePos = corePos.above();
        level.setBlockAndUpdate(duplicatePos,
                WalkerEquipmentTestSupport.stateFor(LASER));
        WalkerEquipmentRules.bindPlaced(core, duplicatePos, LASER);
        WalkerEquipmentRules.Snapshot duplicate = WalkerEquipmentRules.resolve(core);
        if (!laserPos.equals(equipment.position(LASER))
                || !close(duplicate.load().cpu(), 7.0D)
                || !close(duplicate.load().powerGrid(), 14.0D)) {
            h.fail("duplicate miner block stacked its load: " + duplicate.load());
            return;
        }
        level.setBlockAndUpdate(duplicatePos, Blocks.AIR.defaultBlockState());

        // Miners cannot be placed on plain ground.
        BlockPos groundPos = local(h, 0, 2, 0);
        level.setBlockAndUpdate(groundPos, Blocks.STONE.defaultBlockState());
        Player player = h.makeMockPlayer(GameType.SURVIVAL);
        for (WalkerEquipmentSlot slot : new WalkerEquipmentSlot[]{LASER, SURFACE}) {
            ItemStack stack = new ItemStack(WalkerEquipmentTestSupport.blockFor(slot).asItem());
            InteractionResult result = ((CombatWalkerEquipmentBlockItem) stack.getItem()).useOn(
                    new UseOnContext(level, player, InteractionHand.MAIN_HAND, stack,
                            new BlockHitResult(Vec3.atCenterOf(groundPos), Direction.UP, groundPos, false)));
            if (result != InteractionResult.FAIL || !level.getBlockState(groundPos.above()).isAir()) {
                h.fail("miner block item was placeable off a combat walker for " + slot);
                return;
            }
        }
        // Standard core (20 CPU / 20 PG) leaves room for both miners' 7/14.
        access.setInstalledCore(new ItemStack(ModRegistry.COMBAT_WALKER_CORE_STANDARD.get()));
        ArmamentCoordinator.tick(core);
        if (!close(combat.cpu(), 7.0D) || !close(combat.powerGrid(), 14.0D)) {
            h.fail("coordinator did not reserve miner loads 7 CPU / 14 PG: "
                    + combat.cpu() + "/" + combat.powerGrid());
            return;
        }

        WalkerWeaponState state = access.getOrCreateWeaponState();
        if (state == null) {
            h.fail("weapon state missing for miner filter tests");
            return;
        }
        if (state.minerFilters(LASER).size() != 3 || state.minerFilters(SURFACE).size() != 9
                || WalkerMinerRules.hasAnyFilter(state.minerFilters(LASER))
                || WalkerMinerRules.hasAnyFilter(state.minerFilters(SURFACE))) {
            h.fail("fresh miner filters must be padded empty lists of 3 and 9 slots");
            return;
        }

        BlockPos proxyPos = local(h, 2, 4, 2);
        CombatWalkerWeaponProxyMenu menu = new CombatWalkerWeaponProxyMenu(51, player.getInventory(),
                proxyPos, null, null, List.of(), List.of(), core, state);
        if (CombatWalkerWeaponProxyMenu.MINER_FILTER_SLOT_START != 64
                || CombatWalkerWeaponProxyMenu.MINING_LASER_SLOT_START != 64
                || CombatWalkerWeaponProxyMenu.SURFACE_MINER_SLOT_START != 67
                || CombatWalkerWeaponProxyMenu.MINER_FILTER_COUNT != 12
                || CombatWalkerWeaponProxyMenu.TOTAL_SLOTS != 76
                || menu.slots.size() != CombatWalkerWeaponProxyMenu.TOTAL_SLOTS
                || menu.minerCount() != 2
                || menu.minerAt(0) == null || menu.minerAt(0).slot() != LASER
                || menu.minerAt(1) == null || menu.minerAt(1).slot() != SURFACE) {
            h.fail("weapon proxy miner slot layout mismatch: slots=" + menu.slots.size()
                    + " miners=" + menu.minerCount());
            return;
        }
        for (int i = 0; i < 3; i++) {
            if (!menu.slots.get(CombatWalkerWeaponProxyMenu.MINING_LASER_SLOT_START + i).isActive()) {
                h.fail("laser filter slot " + i + " must be active after installing the laser");
                return;
            }
        }
        for (int i = 0; i < 9; i++) {
            if (!menu.slots.get(CombatWalkerWeaponProxyMenu.SURFACE_MINER_SLOT_START + i).isActive()) {
                h.fail("surface miner filter slot " + i + " must be active after installing the miner");
                return;
            }
            Slot slot = menu.slots.get(CombatWalkerWeaponProxyMenu.SURFACE_MINER_SLOT_START + i);
            if (slot.mayPlace(new ItemStack(Items.DIAMOND)) || slot.mayPickup(player)
                    || slot.getMaxStackSize() != 1) {
                h.fail("miner filter ghost slot must reject placement/pickup and stack to 1");
                return;
            }
        }

        // Ghost slot clicks set/clear filters and never consume the cursor.
        ItemStack carriedStone = new ItemStack(Items.STONE, 5);
        menu.setCarried(carriedStone);
        menu.clicked(CombatWalkerWeaponProxyMenu.MINING_LASER_SLOT_START + 1,
                0, ClickType.PICKUP, player);
        if (!state.minerFilter(LASER, 1).is(Items.STONE)
                || state.minerFilter(LASER, 1).getCount() != 1
                || !menu.getCarried().is(Items.STONE) || menu.getCarried().getCount() != 5) {
            h.fail("left-click ghost filter did not store a single copy without consuming the cursor");
            return;
        }
        menu.clicked(CombatWalkerWeaponProxyMenu.MINING_LASER_SLOT_START + 1,
                1, ClickType.PICKUP, player);
        if (!state.minerFilter(LASER, 1).isEmpty() || !menu.getCarried().is(Items.STONE)) {
            h.fail("right-click ghost filter did not clear the slot or consumed the cursor");
            return;
        }
        menu.clicked(CombatWalkerWeaponProxyMenu.SURFACE_MINER_SLOT_START + 8,
                0, ClickType.PICKUP, player);
        if (!state.minerFilter(SURFACE, 8).is(Items.STONE)) {
            h.fail("surface miner 9th filter slot was not writable");
            return;
        }
        menu.setCarried(ItemStack.EMPTY);
        menu.clicked(CombatWalkerWeaponProxyMenu.SURFACE_MINER_SLOT_START + 8,
                0, ClickType.PICKUP, player);
        if (!state.minerFilter(SURFACE, 8).isEmpty()) {
            h.fail("empty-hand click did not clear the miner filter");
            return;
        }

        // Final sparse configuration with non-contiguous indices.
        if (!state.setMinerFilter(LASER, 0, new ItemStack(Items.ANCIENT_DEBRIS))
                || !state.setMinerFilter(LASER, 1, new ItemStack(Items.DIAMOND))
                || !state.setMinerFilter(SURFACE, 0, new ItemStack(Items.ANCIENT_DEBRIS))
                || !state.setMinerFilter(SURFACE, 8, new ItemStack(Items.DEEPSLATE))) {
            h.fail("miner filter setters reported no change");
            return;
        }
        long revision = state.minerConfigRevision();
        if (state.setMinerFilter(LASER, 0, new ItemStack(Items.ANCIENT_DEBRIS, 32))
                || state.minerConfigRevision() != revision
                || state.minerFilters(LASER).get(0).getCount() != 1) {
            h.fail("re-setting the same miner filter must be a no-op and normalize count to one");
            return;
        }

        // Removing a miner hides/deactivates its ghost slots, rejects clicks
        // and drops its saved filters from the core NBT. Other installed
        // miners keep their own filters.
        WalkerEquipmentTestSupport.remove(level, core, access, SURFACE);
        CompoundTag afterRemovalTag = new CompoundTag();
        core.write(afterRemovalTag, level.registryAccess(), false);
        ListTag remainingMinerTags = afterRemovalTag.getCompound("cbwWeaponState")
                .getList("MinerFilters", Tag.TAG_COMPOUND);
        if (remainingMinerTags.size() != 1
                || !LASER.serializedName().equals(remainingMinerTags.getCompound(0).getString("Slot"))
                || WalkerMinerRules.hasAnyFilter(state.minerFilters(SURFACE))
                || !state.minerFilter(LASER, 0).is(Items.ANCIENT_DEBRIS)
                || !state.minerFilter(SURFACE, 0).isEmpty()) {
            h.fail("removing surface miner did not drop only its saved filters: tags="
                    + remainingMinerTags + " laser=" + state.minerFilter(LASER, 0)
                    + " surface=" + state.minerFilter(SURFACE, 0));
            return;
        }
        CombatWalkerWeaponProxyMenu laserOnly = new CombatWalkerWeaponProxyMenu(52, player.getInventory(),
                proxyPos, null, null, List.of(), List.of(), core, state);
        if (laserOnly.minerCount() != 1 || laserOnly.minerAt(0).slot() != LASER
                || laserOnly.slots.get(CombatWalkerWeaponProxyMenu.SURFACE_MINER_SLOT_START).isActive()) {
            h.fail("removed surface miner still exposed active filter slots");
            return;
        }
        laserOnly.setCarried(new ItemStack(Items.GOLD_INGOT, 2));
        laserOnly.clicked(CombatWalkerWeaponProxyMenu.SURFACE_MINER_SLOT_START,
                0, ClickType.PICKUP, player);
        if (!state.minerFilter(SURFACE, 0).isEmpty()
                || !laserOnly.getCarried().is(Items.GOLD_INGOT)
                || laserOnly.getCarried().getCount() != 2) {
            h.fail("inactive miner ghost slot accepted a click or restored removed filters");
            return;
        }
        laserOnly.setCarried(ItemStack.EMPTY);
        if (!WalkerEquipmentTestSupport.install(level, core, access, SURFACE)) {
            h.fail("could not reinstall surface miner after inactive-slot check");
            return;
        }
        if (!surfacePos.equals(equipment.position(SURFACE))
                || !close(WalkerEquipmentRules.resolve(core).load().cpu(), 7.0D)
                || WalkerMinerRules.hasAnyFilter(state.minerFilters(SURFACE))) {
            h.fail("reinstalled surface miner did not restore its position/load or inherited stale filters");
            return;
        }
        // The reinstalled miner starts clean; configure its sparse filters
        // again so the core NBT round trip below keeps covering them.
        if (!state.setMinerFilter(SURFACE, 0, new ItemStack(Items.ANCIENT_DEBRIS))
                || !state.setMinerFilter(SURFACE, 8, new ItemStack(Items.DEEPSLATE))) {
            h.fail("could not configure the reinstalled surface miner for the NBT round trip");
            return;
        }

        // Core NBT round trip keeps both physical positions, total load and all
        // ghost filters (including sparse indices and a trailing 9th slot).
        CompoundTag tag = new CompoundTag();
        core.write(tag, level.registryAccess(), false);
        TestWalkerCore restored = new TestWalkerCore(corePos);
        restored.setLevel(level);
        restored.read(tag, level.registryAccess(), false);
        CombatWalkerAccess restoredAccess = (CombatWalkerAccess) (Object) restored;
        WalkerEquipmentRules.Snapshot restoredSnapshot = WalkerEquipmentRules.resolve(restored);
        WalkerWeaponState restoredState = restoredAccess.getWeaponState();
        if (restoredState == null || restoredSnapshot.positions().size() != 2
                || !laserPos.equals(restoredSnapshot.position(LASER))
                || !surfacePos.equals(restoredSnapshot.position(SURFACE))
                || !close(restoredSnapshot.load().cpu(), 7.0D)
                || !close(restoredSnapshot.load().powerGrid(), 14.0D)
                || !restoredState.minerFilter(LASER, 0).is(Items.ANCIENT_DEBRIS)
                || !restoredState.minerFilter(LASER, 1).is(Items.DIAMOND)
                || !restoredState.minerFilter(SURFACE, 0).is(Items.ANCIENT_DEBRIS)
                || !restoredState.minerFilter(SURFACE, 8).is(Items.DEEPSLATE)
                || !restoredState.minerFilter(LASER, 2).isEmpty()
                || !restoredState.minerFilter(SURFACE, 4).isEmpty()) {
            h.fail("miner positions/load/filters were not restored from core NBT");
            return;
        }

        // Network codecs: miner layout with real ItemStacks + laser beams.
        MinerProxyInfo laserInfo = MinerProxyInfo.fromState(restoredState, LASER);
        MinerProxyInfo surfaceInfo = MinerProxyInfo.fromState(restoredState, SURFACE);
        MinerProxyLayoutPayload layout = new MinerProxyLayoutPayload(proxyPos,
                List.of(laserInfo, surfaceInfo));
        RegistryFriendlyByteBuf layoutBuf = new RegistryFriendlyByteBuf(
                Unpooled.buffer(), level.registryAccess());
        MinerProxyLayoutPayload.STREAM_CODEC.encode(layoutBuf, layout);
        MinerProxyLayoutPayload decodedLayout = MinerProxyLayoutPayload.STREAM_CODEC.decode(layoutBuf);
        if (!layout.equals(decodedLayout) || layoutBuf.readableBytes() != 0
                || !decodedLayout.miners().get(0).equals(laserInfo)
                || !decodedLayout.miners().get(1).equals(surfaceInfo)) {
            h.fail("miner proxy layout payload did not round-trip: expected=" + layout
                    + " decoded=" + decodedLayout + " remaining=" + layoutBuf.readableBytes());
            return;
        }
        RegistryFriendlyByteBuf oversizedLayout = new RegistryFriendlyByteBuf(
                Unpooled.buffer(), level.registryAccess());
        BlockPos.STREAM_CODEC.encode(oversizedLayout, proxyPos);
        oversizedLayout.writeVarInt(MinerProxyLayoutPayload.MAX_MINERS + 1);
        boolean layoutRejected = false;
        try {
            MinerProxyLayoutPayload.STREAM_CODEC.decode(oversizedLayout);
        } catch (RuntimeException ex) {
            layoutRejected = true;
        }
        if (!layoutRejected) {
            h.fail("miner layout decoder accepted more than two miner rows");
            return;
        }
        CombatWalkerMinerLaserPayload laserPayload = new CombatWalkerMinerLaserPayload(
                laserPos, false, 10.5D, 64.0D, -3.25D,
                List.of(local(h, 0, 0, 4), local(h, 0, 0, 0)));
        io.netty.buffer.ByteBuf laserBuf = Unpooled.buffer();
        CombatWalkerMinerLaserPayload.STREAM_CODEC.encode(laserBuf, laserPayload);
        CombatWalkerMinerLaserPayload decodedLaser =
                CombatWalkerMinerLaserPayload.STREAM_CODEC.decode(laserBuf);
        if (!laserPayload.equals(decodedLaser) || laserBuf.readableBytes() != 0) {
            h.fail("miner laser payload did not round-trip");
            return;
        }
        io.netty.buffer.ByteBuf oversizedLaser = Unpooled.buffer();
        BlockPos.STREAM_CODEC.encode(oversizedLaser, laserPos);
        oversizedLaser.writeBoolean(true);
        oversizedLaser.writeDouble(0.0D);
        oversizedLaser.writeDouble(0.0D);
        oversizedLaser.writeDouble(0.0D);
        oversizedLaser.writeShort(CombatWalkerMinerLaserPayload.MAX_TARGETS + 1);
        boolean laserRejected = false;
        try {
            CombatWalkerMinerLaserPayload.STREAM_CODEC.decode(oversizedLaser);
        } catch (RuntimeException ex) {
            laserRejected = true;
        }
        if (!laserRejected) {
            h.fail("miner laser decoder accepted more than four targets");
            return;
        }

        // Open-buffer tail carries the miner directory after the legacy fields
        // and cannon directory, and the client-side menu decodes it completely.
        RegistryFriendlyByteBuf openBuf = new RegistryFriendlyByteBuf(
                Unpooled.buffer(), level.registryAccess());
        openBuf.writeLong(proxyPos.asLong());
        WeaponProxyLayoutPayload.writePos(openBuf, null);
        WeaponProxyLayoutPayload.writePos(openBuf, null);
        openBuf.writeInt(0);
        CannonProxyLayoutPayload.writeCannons(openBuf, List.of());
        MinerProxyLayoutPayload.writeMiners(openBuf, List.of(laserInfo, surfaceInfo));
        CombatWalkerWeaponProxyMenu opened = new CombatWalkerWeaponProxyMenu(
                53, player.getInventory(), openBuf);
        if (openBuf.readableBytes() != 0 || opened.minerCount() != 2
                || !opened.minerAt(0).equals(laserInfo)
                || !opened.minerAt(1).equals(surfaceInfo)
                || !opened.slots.get(CombatWalkerWeaponProxyMenu.MINING_LASER_SLOT_START).isActive()
                || !opened.slots.get(CombatWalkerWeaponProxyMenu.SURFACE_MINER_SLOT_START + 8).isActive()
                || !opened.slots.get(CombatWalkerWeaponProxyMenu.MINING_LASER_SLOT_START)
                .getItem().is(Items.ANCIENT_DEBRIS)
                || !opened.slots.get(CombatWalkerWeaponProxyMenu.SURFACE_MINER_SLOT_START + 8)
                .getItem().is(Items.DEEPSLATE)) {
            h.fail("weapon proxy open buffer miner tail mismatch: remaining="
                    + openBuf.readableBytes() + " miners=" + opened.minerCount());
            return;
        }

        // The layout relocator handles miner ghost slots too while preserving
        // absolute indices and containers.
        int hidden = CombatWalkerWeaponProxyMenu.HIDDEN_SLOT_COORD;
        int[] handWeaponYs = {hidden, hidden};
        int[] handFilterYs = {hidden, hidden};
        int[] mountedYs = new int[CombatWalkerWeaponProxyMenu.MAX_MOUNTED_WEAPONS];
        int[] cannonYs = new int[CombatWalkerWeaponProxyMenu.MAX_CANNONS];
        int[] propellantYs = new int[CombatWalkerWeaponProxyMenu.MAX_CANNONS];
        int[] minerYs = new int[CombatWalkerWeaponProxyMenu.MINER_FILTER_COUNT];
        java.util.Arrays.fill(mountedYs, hidden);
        java.util.Arrays.fill(cannonYs, hidden);
        java.util.Arrays.fill(propellantYs, hidden);
        java.util.Arrays.fill(minerYs, hidden);
        minerYs[0] = 80;
        minerYs[3 + 8] = 124;
        Slot laserBefore = opened.slots.get(CombatWalkerWeaponProxyMenu.MINING_LASER_SLOT_START);
        Slot surfaceBefore = opened.slots.get(CombatWalkerWeaponProxyMenu.SURFACE_MINER_SLOT_START + 8);
        opened.layoutClientSlots(handWeaponYs, handFilterYs, mountedYs, cannonYs, propellantYs, minerYs);
        Slot laserAfter = opened.slots.get(CombatWalkerWeaponProxyMenu.MINING_LASER_SLOT_START);
        Slot surfaceAfter = opened.slots.get(CombatWalkerWeaponProxyMenu.SURFACE_MINER_SLOT_START + 8);
        if (laserAfter == laserBefore || surfaceAfter == surfaceBefore
                || laserAfter.container != laserBefore.container
                || surfaceAfter.container != surfaceBefore.container
                || laserAfter.index != CombatWalkerWeaponProxyMenu.MINING_LASER_SLOT_START
                || surfaceAfter.index != CombatWalkerWeaponProxyMenu.SURFACE_MINER_SLOT_START + 8
                || laserAfter.x != CombatWalkerWeaponProxyMenu.minerFilterX(LASER, 0)
                || laserAfter.y != 80
                || surfaceAfter.x != CombatWalkerWeaponProxyMenu.minerFilterX(SURFACE, 8)
                || surfaceAfter.y != 124) {
            h.fail("miner ghost slot relocation lost index/container/geometry");
            return;
        }
        for (WalkerEquipmentSlot slot : new WalkerEquipmentSlot[]{LASER, SURFACE}) {
            WalkerEquipmentTestSupport.remove(level, core, access, slot);
        }
        CompoundTag cleanedTag = new CompoundTag();
        core.write(cleanedTag, level.registryAccess(), false);
        if (WalkerMinerRules.hasAnyFilter(state.minerFilters(LASER))
                || WalkerMinerRules.hasAnyFilter(state.minerFilters(SURFACE))
                || cleanedTag.getCompound("cbwWeaponState")
                .getList("MinerFilters", Tag.TAG_COMPOUND).size() != 0) {
            h.fail("removing both miners left saved mining filters behind");
            return;
        }
        ArmamentCoordinator.release(core);
        WalkerMinerRuntime.release(core);
        h.succeed();
    }

    @GameTest(template = "chair_test", batch = "walker_miners", timeoutTicks = 200)
    public static void miningLaserRespectsFiltersRedstoneCostsAndAncientDebrisTier(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos[] fixture = placeCoreAndOutput(h, level);
        BlockPos corePos = fixture[0];
        BlockPos proxyPos = fixture[1];
        BlockPos chestPos = fixture[2];
        TestWalkerCore core = newCore(level, corePos);
        if (core == null) {
            h.fail("could not create mining laser test core");
            return;
        }
        CombatWalkerAccess access = (CombatWalkerAccess) (Object) core;
        CombatWalkerState combat = access.getCombatWalkerState();
        WalkerWeaponState state = access.getOrCreateWeaponState();
        if (!WalkerEquipmentTestSupport.install(level, core, access, LASER)) {
            h.fail("could not install mining laser");
            return;
        }
        state.setProxyPos(proxyPos);
        BlockPos minerPos = access.getEquipmentState().position(LASER);
        if (minerPos == null) {
            h.fail("mining laser position missing");
            return;
        }
        BlockPos signalPos = minerPos.above();
        level.setBlockAndUpdate(signalPos, Blocks.REDSTONE_BLOCK.defaultBlockState());
        BlockPos target = local(h, 0, 0, 4);
        BlockPos distractor = local(h, 0, 2, 4);
        level.setBlockAndUpdate(target, Blocks.ANCIENT_DEBRIS.defaultBlockState());
        level.setBlockAndUpdate(distractor, Blocks.STONE.defaultBlockState());
        double startingEnergy = combat.capacitance();
        ArmamentCoordinator.tick(core);

        // An empty filter set means no mining even while powered.
        runMinerTicks(core, 200);
        if (!level.getBlockState(target).is(Blocks.ANCIENT_DEBRIS)
                || !close(combat.capacitance(), startingEnergy)
                || !WalkerMinerRuntime.activeTargets(core, LASER).isEmpty()
                || countItem(level, chestPos, Items.ANCIENT_DEBRIS) != 0) {
            h.fail("empty laser filters mined or spent energy while powered");
            return;
        }

        // Diamonds must not match ordinary stone; ancient debris is nearest.
        state.setMinerFilter(LASER, 0, new ItemStack(Items.ANCIENT_DEBRIS));
        runMinerTicks(core, 112);
        if (!level.getBlockState(target).is(Blocks.ANCIENT_DEBRIS)
                || !close(combat.capacitance(), startingEnergy)
                || !WalkerMinerRuntime.activeTargets(core, LASER).contains(target)
                || countItem(level, chestPos, Items.ANCIENT_DEBRIS) != 0) {
            h.fail("laser broke ancient debris too early or charged before completion: cap="
                    + combat.capacitance() + " active=" + WalkerMinerRuntime.activeTargets(core, LASER));
            return;
        }
        runMinerTicks(core, 1);
        if (!level.getBlockState(target).isAir()
                || !level.getBlockState(distractor).is(Blocks.STONE)
                || !close(combat.capacitance(), startingEnergy - 0.2D)
                || countItem(level, chestPos, Items.ANCIENT_DEBRIS) != 1) {
            h.fail("laser did not finish ancient debris at speed 8 / spend 0.2 / output to chest: state="
                    + level.getBlockState(target) + " cap=" + combat.capacitance()
                    + " chest=" + countItem(level, chestPos, Items.ANCIENT_DEBRIS));
            return;
        }

        // Redstone loss pauses progress and restores it when power returns.
        BlockPos second = local(h, 4, 0, 4);
        level.setBlockAndUpdate(second, Blocks.ANCIENT_DEBRIS.defaultBlockState());
        runMinerTicks(core, 50);
        if (!level.getBlockState(second).is(Blocks.ANCIENT_DEBRIS)
                || !close(combat.capacitance(), startingEnergy - 0.2D)) {
            h.fail("second ancient debris broke before its 112.5-tick progress completed");
            return;
        }
        level.setBlockAndUpdate(signalPos, Blocks.AIR.defaultBlockState());
        runMinerTicks(core, 100);
        if (!level.getBlockState(second).is(Blocks.ANCIENT_DEBRIS)
                || !close(combat.capacitance(), startingEnergy - 0.2D)
                || countItem(level, chestPos, Items.ANCIENT_DEBRIS) != 1) {
            h.fail("unpowered laser continued mining or spent energy");
            return;
        }
        level.setBlockAndUpdate(signalPos, Blocks.REDSTONE_BLOCK.defaultBlockState());
        runMinerTicks(core, 63);
        if (!level.getBlockState(second).isAir()
                || !close(combat.capacitance(), startingEnergy - 0.4D)
                || countItem(level, chestPos, Items.ANCIENT_DEBRIS) != 2) {
            h.fail("laser did not resume partial progress after power returned: state="
                    + level.getBlockState(second) + " cap=" + combat.capacitance());
            return;
        }

        // Whole-cost atomic failure: wait at full progress without charge, then
        // break on the first powered tick once enough energy is available.
        BlockPos third = local(h, 0, 4, 0);
        level.setBlockAndUpdate(third, Blocks.ANCIENT_DEBRIS.defaultBlockState());
        double drain = combat.capacitance() - 0.1D;
        if (!combat.spendCapacitance(drain)) {
            h.fail("could not prepare 0.1 energy for insufficient-power miner test");
            return;
        }
        runMinerTicks(core, 130);
        if (!level.getBlockState(third).is(Blocks.ANCIENT_DEBRIS)
                || !close(combat.capacitance(), 0.1D)
                || countItem(level, chestPos, Items.ANCIENT_DEBRIS) != 2) {
            h.fail("laser broke a block or wasted partial energy without 0.2: cap="
                    + combat.capacitance());
            return;
        }
        combat.addCapacitance(0.1D);
        runMinerTicks(core, 1);
        if (!level.getBlockState(third).isAir()
                || !close(combat.capacitance(), 0.0D)
                || countItem(level, chestPos, Items.ANCIENT_DEBRIS) != 3) {
            h.fail("laser did not retry and complete after energy reached 0.2: state="
                    + level.getBlockState(third) + " cap=" + combat.capacitance());
            return;
        }

        // Filter items also match block drops: a diamond filter mines diamond
        // ore and delivers the resulting diamonds, without requiring the ore
        // block itself to be placed in the ghost slot.
        state.setMinerFilter(LASER, 0, ItemStack.EMPTY);
        state.setMinerFilter(LASER, 1, new ItemStack(Items.DIAMOND));
        combat.addCapacitance(1.0D);
        BlockPos diamondOre = local(h, 2, 0, 4);
        level.setBlockAndUpdate(diamondOre, Blocks.DIAMOND_ORE.defaultBlockState());
        runMinerTicks(core, 11);
        if (!level.getBlockState(diamondOre).is(Blocks.DIAMOND_ORE)
                || countItem(level, chestPos, Items.DIAMOND) != 0
                || !close(combat.capacitance(), 1.0D)) {
            h.fail("diamond filter broke diamond ore too early or charged before completion");
            return;
        }
        runMinerTicks(core, 1);
        if (!level.getBlockState(diamondOre).isAir()
                || countItem(level, chestPos, Items.DIAMOND) != 1
                || countItem(level, chestPos, Items.ANCIENT_DEBRIS) != 3
                || !close(combat.capacitance(), 1.0D - 0.2D)) {
            h.fail("diamond filter did not mine diamond ore into diamonds: state="
                    + level.getBlockState(diamondOre) + " diamonds="
                    + countItem(level, chestPos, Items.DIAMOND) + " cap=" + combat.capacitance());
            return;
        }
        ArmamentCoordinator.release(core);
        WalkerMinerRuntime.release(core);
        h.succeed();
    }

    @GameTest(template = "chair_test", batch = "walker_miners", timeoutTicks = 200)
    public static void surfaceMinerMinesFourAtOnceAtIronSpeedAndDropsOverflowAtOrigin(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos[] fixture = placeCoreAndOutput(h, level);
        BlockPos corePos = fixture[0];
        BlockPos proxyPos = fixture[1];
        BlockPos chestPos = fixture[2];
        TestWalkerCore core = newCore(level, corePos);
        if (core == null) {
            h.fail("could not create surface miner test core");
            return;
        }
        CombatWalkerAccess access = (CombatWalkerAccess) (Object) core;
        CombatWalkerState combat = access.getCombatWalkerState();
        WalkerWeaponState state = access.getOrCreateWeaponState();
        if (!WalkerEquipmentTestSupport.install(level, core, access, SURFACE)) {
            h.fail("could not install surface miner");
            return;
        }
        state.setProxyPos(proxyPos);
        state.setMinerFilter(SURFACE, 0, new ItemStack(Items.ANCIENT_DEBRIS));
        BlockPos minerPos = access.getEquipmentState().position(SURFACE);
        if (minerPos == null) {
            h.fail("surface miner position missing");
            return;
        }
        level.setBlockAndUpdate(minerPos.above(), Blocks.REDSTONE_BLOCK.defaultBlockState());
        BlockPos[] targets = {
                local(h, 0, 0, 0), local(h, 1, 0, 0), local(h, 2, 0, 0),
                local(h, 3, 0, 0), local(h, 4, 0, 0)
        };
        for (BlockPos target : targets) {
            level.setBlockAndUpdate(target, Blocks.ANCIENT_DEBRIS.defaultBlockState());
        }
        double startingEnergy = combat.capacitance();
        ArmamentCoordinator.tick(core);
        runMinerTicks(core, 1);
        if (WalkerMinerRuntime.activeTargets(core, SURFACE).size() != 4) {
            h.fail("surface miner must address at most four blocks at once: "
                    + WalkerMinerRuntime.activeTargets(core, SURFACE));
            return;
        }
        runMinerTicks(core, 149);
        int remaining = 0;
        for (BlockPos target : targets) {
            if (level.getBlockState(target).is(Blocks.ANCIENT_DEBRIS)) {
                remaining++;
            } else if (!level.getBlockState(target).isAir()) {
                h.fail("surface miner left unexpected state after breaking: "
                        + level.getBlockState(target));
                return;
            }
        }
        if (remaining != 1 || !close(combat.capacitance(), startingEnergy - 0.4D)
                || countItem(level, chestPos, Items.ANCIENT_DEBRIS) != 4) {
            h.fail("surface miner did not finish exactly four ancient debris at tick 150: remaining="
                    + remaining + " cap=" + combat.capacitance()
                    + " chest=" + countItem(level, chestPos, Items.ANCIENT_DEBRIS));
            return;
        }
        runMinerTicks(core, 150);
        remaining = 0;
        for (BlockPos target : targets) {
            if (!level.getBlockState(target).isAir()) {
                remaining++;
            }
        }
        if (remaining != 0 || !close(combat.capacitance(), startingEnergy - 0.5D)
                || countItem(level, chestPos, Items.ANCIENT_DEBRIS) != 5) {
            h.fail("surface miner did not continue with the fifth block at speed 6: remaining="
                    + remaining + " cap=" + combat.capacitance()
                    + " chest=" + countItem(level, chestPos, Items.ANCIENT_DEBRIS));
            return;
        }

        // Full adjacent container: leftover drops at the original block.
        fillContainerWithDirt(level, chestPos);
        BlockPos fullTarget = local(h, 0, 0, 2);
        level.setBlockAndUpdate(fullTarget, Blocks.ANCIENT_DEBRIS.defaultBlockState());
        runMinerTicks(core, 150);
        List<ItemEntity> fullDrops = dropsNear(level, fullTarget, Items.ANCIENT_DEBRIS);
        if (!level.getBlockState(fullTarget).isAir()
                || !close(combat.capacitance(), startingEnergy - 0.6D)
                || fullDrops.size() != 1
                || fullDrops.get(0).position().distanceTo(Vec3.atCenterOf(fullTarget)) > 1.5D) {
            h.fail("full container did not leave ancient debris at the original block: state="
                    + level.getBlockState(fullTarget) + " drops=" + fullDrops.size()
                    + " cap=" + combat.capacitance());
            return;
        }

        // Missing container: same original-block drop location.
        level.setBlockAndUpdate(chestPos, Blocks.AIR.defaultBlockState());
        BlockPos noChestTarget = local(h, 4, 0, 2);
        level.setBlockAndUpdate(noChestTarget, Blocks.ANCIENT_DEBRIS.defaultBlockState());
        runMinerTicks(core, 150);
        List<ItemEntity> noChestDrops = dropsNear(level, noChestTarget, Items.ANCIENT_DEBRIS);
        if (!level.getBlockState(noChestTarget).isAir()
                || !close(combat.capacitance(), startingEnergy - 0.7D)
                || noChestDrops.size() != 1
                || noChestDrops.get(0).position().distanceTo(Vec3.atCenterOf(noChestTarget)) > 1.5D) {
            h.fail("missing container did not drop ancient debris at the original block: state="
                    + level.getBlockState(noChestTarget) + " drops=" + noChestDrops.size()
                    + " cap=" + combat.capacitance());
            return;
        }
        ArmamentCoordinator.release(core);
        WalkerMinerRuntime.release(core);
        h.succeed();
    }

    /**
     * Real Sable walker: both miners are placed inside the arm segment plots
     * (where players mount them on the walker's hands), bound through the
     * production onPlace hook, powered by an adjacent redstone block in the
     * same sub-level and pointed at world-space targets by item filter. This
     * exercises the per-sub-level logical pose conversion: using the hull's
     * pose for an arm block scans an unrelated location and never mines.
     */
    @GameTest(template = "walker_arena", batch = "walker_miners_sable", timeoutTicks = 300)
    public static void armMountedMinersMineWorldTargets(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos pad = giantPad(level, 100);
        BlockPos at = pad.above();
        int groundY = pad.getY() + 1;
        BlockPos corePos = DemoWalkers.place(level, at, Direction.SOUTH,
                DemoWalkers.Type.BUILT_GIANT, groundY);
        Component assembled = WalkerAssembler.assemble(level, corePos);
        if (assembled == null || assembled.getString().toLowerCase(Locale.ROOT).contains("could not")
                || assembled.getString().toLowerCase(Locale.ROOT).contains("need")) {
            h.fail("walker assembly for arm-mounted miner test failed: " + assembled);
            return;
        }
        h.startSequence().thenExecuteFor(80, () -> {
        }).thenExecute(() -> {
            SubLevel hull = findWalker(h, pad);
            WalkerCoreBlockEntity core = hull == null ? null : coreAt(level, hull);
            if (core == null || !(core instanceof CombatWalkerAccess access)) {
                h.fail("assembled Sable walker/core missing for arm-mounted miner test");
                return;
            }
            if (!access.isCombatWalker() && !access.convertToCombatWalker()) {
                h.fail("could not convert assembled walker for arm-mounted miner test");
                return;
            }
            access.setInstalledCore(new ItemStack(ModRegistry.COMBAT_WALKER_CORE_STANDARD.get()));
            WalkerWeaponState state = access.getOrCreateWeaponState();
            if (state == null) {
                h.fail("weapon state missing for arm-mounted miner test");
                return;
            }
            SubLevelContainer container = SubLevelContainer.getContainer(level);
            WalkerEquipmentSlot[] slots = {LASER, SURFACE};
            Item[] filterItems = {Items.ANCIENT_DEBRIS, Items.DIAMOND_ORE};
            net.minecraft.world.level.block.Block[] targetBlocks = {
                    Blocks.ANCIENT_DEBRIS, Blocks.DIAMOND_ORE};
            BlockPos[] targets = new BlockPos[2];
            BlockPos[] miners = new BlockPos[2];
            SubLevel[] segments = new SubLevel[2];
            BlockPos[] worldSignals = new BlockPos[2];
            int index = 0;
            for (LegRuntime leg : core.legs) {
                if (index >= slots.length) {
                    break;
                }
                if (leg == null || !leg.arm || leg.built == null || leg.built.segments.isEmpty()) {
                    continue;
                }
                UUID lastId = leg.built.segments.get(leg.built.segments.size() - 1);
                SubLevel segment = container == null ? null : container.getSubLevel(lastId);
                if (segment == null || segment.isRemoved()) {
                    continue;
                }
                BlockPos minerPos = WalkerEquipmentTestSupport.findFreeSegmentCell(level, segment);
                if (minerPos == null) {
                    h.fail("no free arm-segment cell for miner " + slots[index]);
                    return;
                }
                WalkerEquipmentSlot slot = slots[index];
                level.setBlock(minerPos, WalkerEquipmentTestSupport.stateFor(slot), 3);
                if (!level.getBlockState(minerPos).is(WalkerEquipmentTestSupport.blockFor(slot))
                        || !WalkerEquipmentRules.has(core, slot)) {
                    h.fail("miner placed in arm segment was not bound: slot=" + slot
                            + " pos=" + minerPos + " subLevel=" + Sable.HELPER.getContaining(level, minerPos));
                    return;
                }
                if (!state.setMinerFilter(slot, 0, new ItemStack(filterItems[index]))) {
                    h.fail("could not set miner filter for " + slot);
                    return;
                }
                Vec3 origin = segment.logicalPose().transformPosition(Vec3.atCenterOf(minerPos));
                Vec3 hullPoseOrigin = hull.logicalPose().transformPosition(Vec3.atCenterOf(minerPos));
                if (origin.distanceTo(hullPoseOrigin) < 2.0D) {
                    h.fail("arm segment and hull poses should differ for an arm-mounted miner: "
                            + "segmentOrigin=" + origin + " hullOrigin=" + hullPoseOrigin);
                    return;
                }
                // Put a redstone block in the main level adjacent to the
                // miner's visible position. It must NOT trigger the miner:
                // only redstone inside the walker's own sub-level may.
                BlockPos worldSignal = findWorldOnlySignalCell(level, origin);
                if (worldSignal == null) {
                    h.fail("no free main-level cell adjacent to miner " + slot);
                    return;
                }
                level.setBlockAndUpdate(worldSignal, Blocks.REDSTONE_BLOCK.defaultBlockState());
                if (Sable.HELPER.getContaining(level, worldSignal) != null) {
                    h.fail("world-side redstone test cell unexpectedly belongs to a sub-level: " + worldSignal);
                    return;
                }
                if (level.hasNeighborSignal(minerPos)) {
                    h.fail("test setup expected no sub-level redstone power for " + slot);
                    return;
                }
                BlockPos target = BlockPos.containing(origin).offset(0, -2, 2);
                level.setBlockAndUpdate(target, targetBlocks[index].defaultBlockState());
                targets[index] = target;
                miners[index] = minerPos;
                segments[index] = segment;
                worldSignals[index] = worldSignal;
                index++;
            }
            if (index != 2) {
                h.fail("expected two arm segments to receive miners, placed " + index);
                return;
            }
            ArmamentCoordinator.tick(core);
            CombatWalkerState combat = access.getCombatWalkerState();
            if (combat == null || combat.cpu() < 7.0D || combat.powerGrid() < 14.0D) {
                h.fail("standard core did not reserve both miners' 7 CPU / 14 PG load: "
                        + (combat == null ? "null" : combat.cpu() + "/" + combat.powerGrid()));
                return;
            }
            double startEnergy = combat.capacitance();
            // Phase 1: only main-level redstone touching the miner's visible
            // position. Nothing may be mined and no energy may be spent.
            for (int i = 0; i < 60; i++) {
                WalkerMinerRuntime.tick(core);
            }
            for (int i = 0; i < 2; i++) {
                if (level.getBlockState(targets[i]).isAir()) {
                    h.fail("main-level redstone outside the walker sub-level triggered " + slots[i]
                            + " at " + miners[i] + " (world signal " + worldSignals[i] + ")");
                    return;
                }
            }
            if (Math.abs(startEnergy - combat.capacitance()) > 1.0E-6D) {
                h.fail("miner consumed energy from a main-level redstone source: spent "
                        + (startEnergy - combat.capacitance()));
                return;
            }
            // Phase 2: remove the world-side sources and power each miner from
            // a redstone block inside its own arm sub-level.
            for (int i = 0; i < 2; i++) {
                level.setBlockAndUpdate(worldSignals[i], Blocks.AIR.defaultBlockState());
                BlockPos signalPos = WalkerEquipmentTestSupport.freeNeighbor(level, segments[i], miners[i]);
                if (signalPos == null) {
                    h.fail("no adjacent free cell for redstone power next to miner " + slots[i]);
                    return;
                }
                level.setBlock(signalPos, Blocks.REDSTONE_BLOCK.defaultBlockState(), 3);
                if (!level.hasNeighborSignal(miners[i])) {
                    h.fail("adjacent redstone block in the arm segment did not power " + slots[i]);
                    return;
                }
            }
            // Phase 3: place a real block inside each miner's own arm Sable
            // plot on the line to its main-level target. The target itself is
            // still in range and matches the filter, but own-body occlusion
            // must keep both miners from selecting, progressing or spending.
            BlockPos[] occluders = new BlockPos[2];
            for (int i = 0; i < 2; i++) {
                Vec3 origin = segments[i].logicalPose().transformPosition(Vec3.atCenterOf(miners[i]));
                Vec3 targetCenter = Vec3.atCenterOf(targets[i]);
                BlockPos local = findOwnArmRayCell(level, segments[i], origin,
                        targetCenter.subtract(origin).normalize(), origin.distanceTo(targetCenter));
                if (local == null) {
                    h.fail("no free own-arm cell on the miner-to-target ray for " + slots[i]
                            + ": origin=" + origin + " target=" + targetCenter);
                    return;
                }
                level.setBlock(local, Blocks.STONE.defaultBlockState(), 3);
                if (!level.getBlockState(local).is(Blocks.STONE)
                        || !segments[i].equals(Sable.HELPER.getContaining(level, local))) {
                    h.fail("could not place own-arm occluder for " + slots[i] + " at " + local);
                    return;
                }
                occluders[i] = local;
                refreshWalkerBounds(segments[i]);
            }
            for (int i = 0; i < 20; i++) {
                WalkerMinerRuntime.tick(core);
            }
            for (int i = 0; i < 2; i++) {
                if (level.getBlockState(targets[i]).isAir()
                        || !WalkerMinerRuntime.activeTargets(core, slots[i]).isEmpty()) {
                    h.fail(slots[i] + " selected or mined a target occluded by its own Sable arm: target="
                            + targets[i] + " occluder=" + occluders[i]
                            + " active=" + WalkerMinerRuntime.activeTargets(core, slots[i]));
                    return;
                }
            }
            if (Math.abs(startEnergy - combat.capacitance()) > 1.0E-6D) {
                h.fail("occluded miner targets consumed energy: spent "
                        + (startEnergy - combat.capacitance()));
                return;
            }
            for (int i = 0; i < 2; i++) {
                level.setBlock(occluders[i], Blocks.AIR.defaultBlockState(), 3);
                refreshWalkerBounds(segments[i]);
            }
            for (int i = 0; i < 160; i++) {
                WalkerMinerRuntime.tick(core);
            }
            for (int i = 0; i < 2; i++) {
                if (!level.getBlockState(targets[i]).isAir()) {
                    h.fail("arm-mounted " + slots[i] + " did not mine world target " + targets[i]
                            + ": state=" + level.getBlockState(targets[i])
                            + " miner=" + miners[i]
                            + " active=" + WalkerMinerRuntime.activeTargets(core, slots[i]));
                    return;
                }
            }
            double spent = startEnergy - combat.capacitance();
            if (Math.abs(spent - 0.3D) > 1.0E-6D) {
                h.fail("arm-mounted miners spent unexpected energy: expected 0.3, spent " + spent);
                return;
            }
            ArmamentCoordinator.release(core);
            WalkerMinerRuntime.release(core);
            h.succeed();
        });
    }

    /**
     * Finds an air cell of {@code segment}'s own plot on the ray leaving the
     * miner toward its target, starting just outside the miner's cell.
     */
    @org.jetbrains.annotations.Nullable
    private static BlockPos findOwnArmRayCell(ServerLevel level, SubLevel segment, Vec3 origin,
                                              Vec3 direction, double targetDistance) {
        for (double d = 0.9D; d < targetDistance - 0.3D; d += 0.15D) {
            Vec3 localPoint = segment.logicalPose().transformPositionInverse(origin.add(direction.scale(d)));
            BlockPos pos = BlockPos.containing(localPoint);
            if (!level.getBlockState(pos).isAir() || level.getBlockEntity(pos) != null
                    || !segment.equals(Sable.HELPER.getContaining(level, pos))) {
                continue;
            }
            return pos.immutable();
        }
        return null;
    }

    private static void refreshWalkerBounds(SubLevel segment) {
        segment.onPlotBoundsChanged();
        segment.updateBoundingBox();
        segment.forceUpdateGlobalBounds();
    }

    @org.jetbrains.annotations.Nullable
    private static BlockPos findWorldOnlySignalCell(ServerLevel level, Vec3 origin) {
        BlockPos worldPos = BlockPos.containing(origin);
        for (int dx = -2; dx <= 2; dx++) {
            for (int dy = -2; dy <= 2; dy++) {
                for (int dz = -2; dz <= 2; dz++) {
                    if (Math.abs(dx) + Math.abs(dy) + Math.abs(dz) > 2) {
                        continue;
                    }
                    BlockPos candidate = worldPos.offset(dx, dy, dz);
                    if (!level.isLoaded(candidate) || !level.getBlockState(candidate).isAir()
                            || level.getBlockEntity(candidate) != null
                            || Sable.HELPER.getContaining(level, candidate) != null) {
                        continue;
                    }
                    // The reverted world-side check examined this cell and its
                    // six neighbours, so a source at distance 1 or 2 from
                    // worldPos would have powered the miner before 0.0.62.
                    return candidate.immutable();
                }
            }
        }
        return null;
    }

    private static BlockPos giantPad(ServerLevel level, int slot) {
        BlockPos pad = new BlockPos(slot * 96, 100, 0);
        forceChunks(level, pad, true);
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

    private static void forceChunks(ServerLevel level, BlockPos pad, boolean force) {
        for (int cx = pad.getX() - 40 >> 4; cx <= pad.getX() + 40 >> 4; cx++) {
            for (int cz = pad.getZ() - 40 >> 4; cz <= pad.getZ() + 130 >> 4; cz++) {
                level.setChunkForced(cx, cz, force);
            }
        }
    }

    @org.jetbrains.annotations.Nullable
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

    @org.jetbrains.annotations.Nullable
    private static WalkerCoreBlockEntity coreAt(ServerLevel level, SubLevel sub) {
        BlockPos pos = WalkerTracker.coreOf(sub);
        return pos != null ? WalkerCoreBlockEntity.at(level, pos) : null;
    }
}
