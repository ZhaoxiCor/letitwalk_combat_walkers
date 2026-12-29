package com.combatwalkers.gametest;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.armament.contract.TriggerGroup;
import com.combatwalkers.content.CombatWalkerAccess;
import com.combatwalkers.content.AimSource;
import com.combatwalkers.content.CombatWalkerState;
import com.combatwalkers.content.CombatWalkerWeaponProxyBlockEntity;
import com.combatwalkers.content.CombatWalkerWeaponProxyItem;
import com.combatwalkers.content.CombatWalkerWeaponProxyMenu;
import com.combatwalkers.content.CannonDisplayText;
import com.combatwalkers.content.CannonMountInfo;
import com.combatwalkers.content.FireAssignment;
import com.combatwalkers.content.WalkerHandBlock;
import com.combatwalkers.content.WalkerHandBlockEntity;
import com.combatwalkers.content.WalkerFirearm;
import com.combatwalkers.content.WalkerWeaponCombat;
import com.combatwalkers.content.WalkerWeaponRules;
import com.combatwalkers.content.WalkerWeaponState;
import com.combatwalkers.content.WalkerWeaponSystem;
import com.combatwalkers.network.CannonProxyLayoutPayload;
import com.combatwalkers.network.WeaponProxyLayoutPayload;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import rbasamoyai.createbigcannons.munitions.big_cannon.propellant.BigCartridgeBlockItem;

import java.util.ArrayList;
import java.util.List;

@GameTestHolder(ModRegistry.MOD_ID)
@PrefixGameTestTemplate(false)
public final class WalkerWeaponProxyGameTests {
    private WalkerWeaponProxyGameTests() {
    }

    private static class TestWalkerCore extends WalkerCoreBlockEntity {
        private TestWalkerCore(BlockPos pos) {
            super(dev.letitwalk.ModContent.WALKER_CORE_BE.get(), pos,
                    dev.letitwalk.ModContent.WALKER_CORE.get().defaultBlockState());
        }
    }

    @GameTest(template = "chair_test", batch = "weapon_proxy")
    public static void weaponProxyRulesStateAndMenu(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        ItemStack sword = new ItemStack(Items.IRON_SWORD);
        ItemStack arrows = new ItemStack(Items.ARROW, 16);
        ItemStack dirt = new ItemStack(Items.DIRT, 16);

        if (!WalkerWeaponRules.isFirearm(sword) || WalkerWeaponRules.isFirearm(dirt)
                || WalkerWeaponRules.isFirearm(ItemStack.EMPTY)) {
            h.fail("firearm item rule mismatch");
            return;
        }
        if (WalkerWeaponRules.muzzleOffset(ItemStack.EMPTY) != 0.0D
                || WalkerWeaponRules.muzzleOffset(sword) != WalkerWeaponRules.DEFAULT_MUZZLE_OFFSET) {
            h.fail("muzzle offset default mismatch");
            return;
        }
        if (WalkerWeaponRules.isCompatibleAmmo(ItemStack.EMPTY, arrows)
                || !WalkerWeaponRules.isCompatibleAmmo(sword, arrows)) {
            h.fail("weapon ammo compatibility mismatch");
            return;
        }
        if (WalkerWeaponRules.acceptsAmmo(sword, ItemStack.EMPTY, arrows)
                || WalkerWeaponRules.acceptsAmmo(sword, arrows, dirt)
                || !WalkerWeaponRules.acceptsAmmo(sword, arrows, arrows)) {
            h.fail("hand ammo mark rule mismatch");
            return;
        }
        if (WalkerWeaponRules.acceptsMountedAmmo(ItemStack.EMPTY, arrows)
                || !WalkerWeaponRules.acceptsMountedAmmo(arrows, new ItemStack(Items.ARROW))) {
            h.fail("mounted ammo mark rule mismatch");
            return;
        }

        BlockPos proxyPos = h.absolutePos(new BlockPos(1, 1, 1));
        level.setBlockAndUpdate(proxyPos, ModRegistry.COMBAT_WALKER_WEAPON_PROXY.get().defaultBlockState());
        if (!(level.getBlockEntity(proxyPos) instanceof CombatWalkerWeaponProxyBlockEntity)) {
            h.fail("weapon proxy block entity missing");
            return;
        }
        if (!(ModRegistry.COMBAT_WALKER_WEAPON_PROXY_ITEM.get() instanceof CombatWalkerWeaponProxyItem)) {
            h.fail("weapon proxy item type mismatch");
            return;
        }
        if (ModRegistry.COMBAT_WALKER_WEAPON_PROXY_MENU.get() == null) {
            h.fail("weapon proxy menu type missing");
            return;
        }

        BlockPos handLeft = h.absolutePos(new BlockPos(2, 1, 1));
        BlockPos handRight = h.absolutePos(new BlockPos(3, 1, 1));
        level.setBlockAndUpdate(handLeft, ModRegistry.WALKER_HAND.get().defaultBlockState()
                .setValue(WalkerHandBlock.FACING, Direction.DOWN)
                .setValue(WalkerHandBlock.OUTWARD, Direction.WEST)
                .setValue(WalkerHandBlock.OPEN, true));
        level.setBlockAndUpdate(handRight, ModRegistry.WALKER_HAND.get().defaultBlockState()
                .setValue(WalkerHandBlock.FACING, Direction.DOWN)
                .setValue(WalkerHandBlock.OUTWARD, Direction.EAST)
                .setValue(WalkerHandBlock.OPEN, true));

        TestWalkerCore core = new TestWalkerCore(proxyPos);
        core.setLevel(level);
        CombatWalkerAccess access = (CombatWalkerAccess) core;
        access.convertToCombatWalker();
        WalkerWeaponState state = access.getOrCreateWeaponState();
        if (state == null) {
            h.fail("weapon state was not created on the walker");
            return;
        }

        // Mech left/right follows the walker facing: north => right = east.
        Direction facing = core.facing();
        Direction right = facing != null && facing.getAxis().isHorizontal()
                ? facing.getClockWise() : Direction.EAST;
        level.setBlockAndUpdate(handRight, level.getBlockState(handRight)
                .setValue(WalkerHandBlock.OUTWARD, right));
        level.setBlockAndUpdate(handLeft, level.getBlockState(handLeft)
                .setValue(WalkerHandBlock.OUTWARD, right.getOpposite()));
        if (WalkerWeaponSystem.handSlotIndex(core, handLeft) != WalkerWeaponSystem.HAND_LEFT
                || WalkerWeaponSystem.handSlotIndex(core, handRight) != WalkerWeaponSystem.HAND_RIGHT) {
            h.fail("hand side classification mismatch: left="
                    + WalkerWeaponSystem.handSlotIndex(core, handLeft) + " right="
                    + WalkerWeaponSystem.handSlotIndex(core, handRight));
            return;
        }

        // Gripping a weapon closes the fingers and exposes it on the hand BE.
        WalkerWeaponSystem.onWeaponChanged(level, core, handLeft, sword);
        if (level.getBlockState(handLeft).getValue(WalkerHandBlock.OPEN)) {
            h.fail("hand did not close around a gripped weapon");
            return;
        }
        if (!(level.getBlockEntity(handLeft) instanceof WalkerHandBlockEntity handBe)
                || !handBe.heldWeapon().is(Items.IRON_SWORD)) {
            h.fail("hand block entity did not receive the held weapon");
            return;
        }
        WalkerWeaponSystem.onWeaponChanged(level, core, handLeft, ItemStack.EMPTY);
        if (!level.getBlockState(handLeft).getValue(WalkerHandBlock.OPEN)
                || !((WalkerHandBlockEntity) level.getBlockEntity(handLeft)).heldWeapon().isEmpty()) {
            h.fail("hand did not release its weapon");
            return;
        }

        BlockPos mountedPos = h.absolutePos(new BlockPos(2, 2, 1));

        // Two hand rows (mech left/right), each with weapon + ammo mark slots;
        // mounted weapons each have one ammo mark slot.
        Player player = h.makeMockPlayer(GameType.SURVIVAL);
        CombatWalkerWeaponProxyMenu menu = new CombatWalkerWeaponProxyMenu(1, player.getInventory(),
                proxyPos, handLeft, handRight, List.of(mountedPos), core, state);
        if (menu.handCount() != 2 || !handLeft.equals(menu.handAt(0))
                || !handRight.equals(menu.handAt(1)) || !menu.isActiveHand(0) || !menu.isActiveHand(1)
                || menu.mountedCount() != 1 || !mountedPos.equals(menu.mountedAt(0))
                || menu.slots.size() != CombatWalkerWeaponProxyMenu.TOTAL_SLOTS) {
            h.fail("weapon proxy menu layout mismatch: slots=" + menu.slots.size()
                    + " hands=" + menu.handCount() + " mounted=" + menu.mountedCount());
            return;
        }
        Slot leftWeaponSlot = menu.slots.get(0);
        Slot leftAmmoSlot = menu.slots.get(1);
        if (!leftWeaponSlot.mayPlace(new ItemStack(Items.IRON_SWORD))
                || leftWeaponSlot.mayPlace(new ItemStack(Items.DIRT))
                || leftAmmoSlot.mayPlace(new ItemStack(Items.ARROW))) {
            h.fail("weapon/ammo slot placement rule mismatch");
            return;
        }
        if (leftAmmoSlot.isActive()) {
            h.fail("hand ammo mark slot is active without an equipped weapon");
            return;
        }
        if (menu.slots.get(CombatWalkerWeaponProxyMenu.MOUNTED_SLOT_START + 1).isActive()) {
            h.fail("empty mounted weapon slot is still active");
            return;
        }

        // Ammo mark cannot be set while the hand has no weapon.
        menu.setCarried(new ItemStack(Items.ARROW));
        menu.clicked(1, 0, ClickType.PICKUP, player);
        if (!state.ammoFilter(handLeft).isEmpty()) {
            h.fail("ammo mark was accepted without an equipped weapon");
            return;
        }

        // Placing a weapon via the slot equips it and grips it.
        leftWeaponSlot.setByPlayer(new ItemStack(Items.IRON_SWORD));
        if (!state.weapon(handLeft).is(Items.IRON_SWORD)
                || level.getBlockState(handLeft).getValue(WalkerHandBlock.OPEN)) {
            h.fail("weapon slot did not equip and grip the hand weapon");
            return;
        }
        menu.setCarried(new ItemStack(Items.ARROW));
        menu.clicked(1, 0, ClickType.PICKUP, player);
        if (!state.ammoFilter(handLeft).is(Items.ARROW)) {
            h.fail("ghost ammo mark slot click did not set the mark");
            return;
        }
        menu.clicked(1, 1, ClickType.PICKUP, player);
        if (!state.ammoFilter(handLeft).isEmpty()) {
            h.fail("right-click did not clear the ghost ammo mark");
            return;
        }
        // Mark is cleared automatically when the weapon is removed.
        state.setAmmoFilter(handLeft, new ItemStack(Items.ARROW));
        leftWeaponSlot.setByPlayer(ItemStack.EMPTY);
        if (!state.weapon(handLeft).isEmpty() || !state.ammoFilter(handLeft).isEmpty()) {
            h.fail("removing the weapon did not clear its ammo mark");
            return;
        }

        // Mounted weapon ammo mark slot.
        Slot mountedMarkSlot = menu.slots.get(CombatWalkerWeaponProxyMenu.MOUNTED_SLOT_START);
        menu.setCarried(new ItemStack(Items.ARROW));
        menu.clicked(CombatWalkerWeaponProxyMenu.MOUNTED_SLOT_START, 0, ClickType.PICKUP, player);
        if (!state.mountedAmmoFilter(mountedPos).is(Items.ARROW)
                || mountedMarkSlot.mayPlace(new ItemStack(Items.ARROW))) {
            h.fail("mounted weapon ammo mark slot did not set the mark");
            return;
        }
        menu.clicked(CombatWalkerWeaponProxyMenu.MOUNTED_SLOT_START, 1, ClickType.PICKUP, player);
        if (!state.mountedAmmoFilter(mountedPos).isEmpty()) {
            h.fail("right-click did not clear the mounted ammo mark");
            return;
        }

        // State persistence through both the helper state and the walker core NBT.
        state.setWeapon(handLeft, sword);
        if (!state.setAmmoFilter(handLeft, arrows)
                || !state.setAmmoBuffer(handLeft, new ItemStack(Items.ARROW, 12))
                || !state.setMountedAmmoFilter(mountedPos, arrows)
                || !state.setMountedAmmoBuffer(mountedPos, new ItemStack(Items.ARROW, 7))) {
            h.fail("weapon state setters did not report changes");
            return;
        }
        ItemStack leaked = state.weapon(handLeft);
        leaked.setCount(0);
        if (state.weapon(handLeft).isEmpty()) {
            h.fail("weapon state exposed its mutable stack");
            return;
        }
        CompoundTag stateTag = state.save(level.registryAccess());
        WalkerWeaponState loadedState = WalkerWeaponState.load(stateTag, level.registryAccess());
        if (!loadedState.weapon(handLeft).is(Items.IRON_SWORD)
                || !loadedState.ammoFilter(handLeft).is(Items.ARROW)
                || loadedState.ammoBuffer(handLeft).getCount() != 12
                || !loadedState.mountedAmmoFilter(mountedPos).is(Items.ARROW)
                || loadedState.mountedAmmoBuffer(mountedPos).getCount() != 7) {
            h.fail("weapon state NBT round-trip failed");
            return;
        }
        CompoundTag coreTag = new CompoundTag();
        core.write(coreTag, level.registryAccess(), false);
        TestWalkerCore loadedCore = new TestWalkerCore(proxyPos);
        loadedCore.read(coreTag, level.registryAccess(), false);
        CombatWalkerAccess loadedAccess = (CombatWalkerAccess) loadedCore;
        if (!loadedAccess.isCombatWalker() || loadedAccess.getWeaponState() == null
                || !loadedAccess.getWeaponState().weapon(handLeft).is(Items.IRON_SWORD)
                || !loadedAccess.getWeaponState().mountedAmmoFilter(mountedPos).is(Items.ARROW)) {
            h.fail("weapon state did not persist on the walker core");
            return;
        }
        h.succeed();
    }

    @GameTest(template = "chair_test", batch = "weapon_proxy")
    public static void weaponProxyAmmoSupplyFromAdjacentContainer(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos proxyPos = h.absolutePos(new BlockPos(1, 1, 1));
        BlockPos chestPos = proxyPos.relative(Direction.NORTH);
        level.setBlockAndUpdate(proxyPos, ModRegistry.COMBAT_WALKER_WEAPON_PROXY.get().defaultBlockState());
        level.setBlockAndUpdate(chestPos, Blocks.CHEST.defaultBlockState());
        if (!(level.getBlockEntity(chestPos) instanceof ChestBlockEntity chest)) {
            h.fail("adjacent chest block entity missing");
            return;
        }
        chest.setItem(0, new ItemStack(Items.ARROW, 20));
        chest.setItem(1, new ItemStack(Items.DIRT, 5));

        BlockPos handPos = h.absolutePos(new BlockPos(2, 1, 1));
        WalkerWeaponState state = new WalkerWeaponState();
        state.setWeapon(handPos, new ItemStack(Items.IRON_SWORD));
        state.setAmmoFilter(handPos, new ItemStack(Items.ARROW));

        // Nothing is pulled until a reload actually requests ammo.
        if (!state.ammoBuffer(handPos).isEmpty() || chest.getItem(0).getCount() != 20) {
            h.fail("ammo was pulled before any reload request");
            return;
        }

        // No mark -> reload must not drain anything.
        WalkerWeaponState unmarked = new WalkerWeaponState();
        unmarked.setWeapon(handPos, new ItemStack(Items.IRON_SWORD));
        if (WalkerWeaponSystem.reloadFromAdjacent(level, proxyPos, unmarked, handPos, 10) != 0
                || !unmarked.ammoBuffer(handPos).isEmpty() || chest.getItem(0).getCount() != 20) {
            h.fail("unmarked weapon pulled ammo from an adjacent container");
            return;
        }

        // Reload requests 10 rounds: only 10 are pulled, dirt remains untouched.
        if (WalkerWeaponSystem.reloadFromAdjacent(level, proxyPos, state, handPos, 10) != 10
                || state.ammoBuffer(handPos).getCount() != 10
                || !state.ammoBuffer(handPos).is(Items.ARROW)
                || chest.getItem(0).getCount() != 10
                || chest.getItem(1).getCount() != 5) {
            h.fail("on-demand reload result mismatch: buffer=" + state.ammoBuffer(handPos)
                    + " chest0=" + chest.getItem(0) + " chest1=" + chest.getItem(1));
            return;
        }

        // Buffer already satisfies the request: no additional extraction.
        if (WalkerWeaponSystem.reloadFromAdjacent(level, proxyPos, state, handPos, 10) != 10
                || chest.getItem(0).getCount() != 10) {
            h.fail("reload touched the container even though the buffer was already full enough");
            return;
        }

        // Consuming empties the buffer; the next reload pulls the remaining 10.
        ItemStack consumed = WalkerWeaponSystem.consumeAmmo(state, handPos, 10);
        if (!consumed.is(Items.ARROW) || consumed.getCount() != 10
                || !state.ammoBuffer(handPos).isEmpty()) {
            h.fail("ammo consume result mismatch: " + consumed);
            return;
        }
        if (WalkerWeaponSystem.reloadFromAdjacent(level, proxyPos, state, handPos, 10) != 10
                || chest.getItem(0).getCount() != 0) {
            h.fail("second reload did not pull the remaining ammo");
            return;
        }

        // Mounted weapon mark uses the same lazy adjacent-container search.
        chest.setItem(0, new ItemStack(Items.ARROW, 8));
        BlockPos mountedPos = h.absolutePos(new BlockPos(3, 2, 1));
        WalkerWeaponState mountedState = new WalkerWeaponState();
        if (WalkerWeaponSystem.reloadMountedFromAdjacent(level, proxyPos, mountedState, mountedPos, 5) != 0
                || chest.getItem(0).getCount() != 8) {
            h.fail("unmarked mounted weapon pulled ammo");
            return;
        }
        mountedState.setMountedAmmoFilter(mountedPos, new ItemStack(Items.ARROW));
        if (WalkerWeaponSystem.reloadMountedFromAdjacent(level, proxyPos, mountedState, mountedPos, 5) != 5
                || mountedState.mountedAmmoBuffer(mountedPos).getCount() != 5
                || chest.getItem(0).getCount() != 3) {
            h.fail("mounted weapon reload mismatch: buffer="
                    + mountedState.mountedAmmoBuffer(mountedPos) + " chest=" + chest.getItem(0));
            return;
        }
        ItemStack mountedConsumed = WalkerWeaponSystem.consumeMountedAmmo(mountedState, mountedPos, 5);
        if (!mountedConsumed.is(Items.ARROW) || mountedConsumed.getCount() != 5
                || !mountedState.mountedAmmoBuffer(mountedPos).isEmpty()) {
            h.fail("mounted ammo consume mismatch: " + mountedConsumed);
            return;
        }
        h.succeed();
    }

    @GameTest(template = "chair_test", batch = "weapon_proxy")
    public static void trainingHandWeaponsFireAndReload(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        ItemStack smg = new ItemStack(ModRegistry.TRAINING_SMG.get());
        ItemStack cannon = new ItemStack(ModRegistry.TRAINING_AUTOCANNON.get());
        if (!(smg.getItem() instanceof WalkerFirearm smgFirearm)
                || !(cannon.getItem() instanceof WalkerFirearm cannonFirearm)) {
            h.fail("training weapons are not WalkerFirearm items");
            return;
        }
        if (smgFirearm.magazineSize(smg) != 30 || smgFirearm.fireIntervalTicks(smg) != 3
                || smgFirearm.reloadTicks(smg) != 30 || smgFirearm.damage(smg) != 1.0F
                || smgFirearm.explosionRadius(smg) != 0.0F || smgFirearm.muzzleOffset(smg) != 0.80D) {
            h.fail("training SMG stats mismatch");
            return;
        }
        if (cannonFirearm.magazineSize(cannon) != 10 || cannonFirearm.fireIntervalTicks(cannon) != 10
                || cannonFirearm.reloadTicks(cannon) != 30 || cannonFirearm.damage(cannon) != 3.0F
                || cannonFirearm.explosionRadius(cannon) != 1.0F || cannonFirearm.explosionDamage(cannon) != 2.0F
                || cannonFirearm.muzzleOffset(cannon) != 0.80D) {
            h.fail("training autocannon stats mismatch");
            return;
        }
        var smgMatcher = smgFirearm.ammoMatcher(smg);
        var cannonMatcher = cannonFirearm.ammoMatcher(cannon);
        if (smgMatcher == null || !smgMatcher.test(new ItemStack(Items.IRON_NUGGET))
                || smgMatcher.test(new ItemStack(Items.IRON_INGOT))
                || cannonMatcher == null || !cannonMatcher.test(new ItemStack(Items.IRON_INGOT))
                || cannonMatcher.test(new ItemStack(Items.IRON_NUGGET))) {
            h.fail("training weapon ammo matcher mismatch");
            return;
        }

        BlockPos proxyPos = h.absolutePos(new BlockPos(1, 1, 1));
        BlockPos chestPos = proxyPos.relative(Direction.NORTH);
        BlockPos handPos = h.absolutePos(new BlockPos(2, 1, 1));
        level.setBlockAndUpdate(proxyPos, ModRegistry.COMBAT_WALKER_WEAPON_PROXY.get().defaultBlockState());
        level.setBlockAndUpdate(chestPos, Blocks.CHEST.defaultBlockState());
        if (!(level.getBlockEntity(chestPos) instanceof ChestBlockEntity chest)) {
            h.fail("adjacent chest missing for firing test");
            return;
        }
        chest.setItem(0, new ItemStack(Items.IRON_NUGGET, 64));

        TestWalkerCore core = new TestWalkerCore(proxyPos);
        core.setLevel(level);
        CombatWalkerAccess access = (CombatWalkerAccess) core;
        access.convertToCombatWalker();
        access.setFireControlArmed(true);
        WalkerWeaponState state = access.getOrCreateWeaponState();
        if (state == null) {
            h.fail("weapon state missing");
            return;
        }
        state.setProxyPos(proxyPos);
        state.setWeapon(handPos, smg);
        if (state.setAmmoFilter(handPos, new ItemStack(Items.IRON_INGOT))) {
            h.fail("SMG accepted iron ingot as ammo mark");
            return;
        }
        if (!state.setAmmoFilter(handPos, new ItemStack(Items.IRON_NUGGET))) {
            h.fail("SMG rejected iron nugget ammo mark");
            return;
        }

        // First trigger starts a 30 tick reload, pulling 30 nuggets only when it finishes.
        access.setFireHeld(true, false, 0L);
        WalkerWeaponCombat.tickHand(level, core, access, state,
                WalkerWeaponSystem.HAND_LEFT, handPos, 0L);
        WalkerWeaponState.HandEntry entry = state.handEntry(handPos);
        if (entry == null || entry.reloadTicks() != 30 || entry.magazine() != 0
                || chest.getItem(0).getCount() != 64) {
            h.fail("SMG did not start reload cleanly: reload=" + (entry == null ? -1 : entry.reloadTicks())
                    + " mag=" + (entry == null ? -1 : entry.magazine())
                    + " chest=" + chest.getItem(0).getCount());
            return;
        }
        for (int t = 1; t <= 30; t++) {
            access.setFireHeld(true, false, t);
            WalkerWeaponCombat.tickHand(level, core, access, state,
                    WalkerWeaponSystem.HAND_LEFT, handPos, t);
        }
        if (entry.reloadTicks() != 0 || entry.magazine() != 30 || chest.getItem(0).getCount() != 34) {
            h.fail("SMG reload did not fill 30 rounds from adjacent chest: reload=" + entry.reloadTicks()
                    + " mag=" + entry.magazine() + " chest=" + chest.getItem(0).getCount());
            return;
        }
        // Fire at t=31, cooldown 3 ticks, next shot at t=34.
        access.setFireHeld(true, false, 31L);
        WalkerWeaponCombat.tickHand(level, core, access, state,
                WalkerWeaponSystem.HAND_LEFT, handPos, 31L);
        if (entry.magazine() != 29 || entry.fireCooldown() != 3) {
            h.fail("SMG first shot mismatch: mag=" + entry.magazine()
                    + " cooldown=" + entry.fireCooldown());
            return;
        }
        for (int t = 32; t <= 33; t++) {
            access.setFireHeld(true, false, t);
            WalkerWeaponCombat.tickHand(level, core, access, state,
                    WalkerWeaponSystem.HAND_LEFT, handPos, t);
        }
        if (entry.magazine() != 29) {
            h.fail("SMG fired before its 3 tick interval");
            return;
        }
        access.setFireHeld(true, false, 34L);
        WalkerWeaponCombat.tickHand(level, core, access, state,
                WalkerWeaponSystem.HAND_LEFT, handPos, 34L);
        if (entry.magazine() != 28) {
            h.fail("SMG did not fire at its 3 tick interval: mag=" + entry.magazine());
            return;
        }
        CombatWalkerState combat = access.getCombatWalkerState();
        if (combat == null || Math.abs(combat.capacitance() - 9.85D) > 1.0E-6D
                || Math.abs(combat.heat() - 0.15D) > 1.0E-6D) {
            h.fail("two SMG shots should spend 0.15 energy and add 0.15 heat: cap="
                    + (combat == null ? "null" : combat.capacitance())
                    + " heat=" + (combat == null ? "null" : combat.heat()));
            return;
        }
        h.succeed();
    }

    // ------------------------------------------------------------------
    // S3: cannon page of the weapon proxy (slots, ghost filter, buttons, layout sync)
    // ------------------------------------------------------------------

    private static final String CBC_NAMESPACE = "createbigcannons";

    private static ResourceLocation cbcId(String path) {
        return ResourceLocation.fromNamespaceAndPath(CBC_NAMESPACE, path);
    }

    private static ItemStack cbcItem(String path, int count) {
        return new ItemStack(BuiltInRegistries.ITEM.get(cbcId(path)), count);
    }

    private static TestWalkerCore newWalkerCore(ServerLevel level, BlockPos pos) {
        TestWalkerCore core = new TestWalkerCore(pos);
        core.setLevel(level);
        ((CombatWalkerAccess) core).convertToCombatWalker();
        return core;
    }

    private static CannonMountInfo syntheticAutocannon(BlockPos pos, FireAssignment assignment) {
        return new CannonMountInfo(pos, CannonMountInfo.Family.AUTOCANNON, cbcId("cast_iron"),
                4, 0, 0, 1, 1, CannonMountInfo.BreechKind.AUTOCANNON, false, assignment, ItemStack.EMPTY);
    }

    private static CannonMountInfo syntheticBigCannon(BlockPos pos, FireAssignment assignment) {
        return new CannonMountInfo(pos, CannonMountInfo.Family.BIG_CANNON, cbcId("bronze"),
                5, 2, 1, 1, 0, CannonMountInfo.BreechKind.QUICKFIRING, true, assignment, ItemStack.EMPTY);
    }

    /**
     * S3 layout regression: the legacy slots 0..47 keep their indices and
     * coordinates, eight ghost filter slots are appended (48..55, 56 total),
     * page activation hides the other page's slots and blocks remote clicks on
     * them, and the ghost filter accepts only family-legal single items without
     * ever taking or consuming the carried stack.
     */
    @GameTest(template = "chair_test", batch = "weapon_proxy")
    public static void weaponProxyCannonSlotsFiltersAndPageGuards(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos proxyPos = h.absolutePos(new BlockPos(1, 1, 1));
        level.setBlockAndUpdate(proxyPos, ModRegistry.COMBAT_WALKER_WEAPON_PROXY.get().defaultBlockState());
        BlockPos handLeft = h.absolutePos(new BlockPos(2, 1, 1));
        BlockPos handRight = h.absolutePos(new BlockPos(3, 1, 1));
        level.setBlockAndUpdate(handLeft, ModRegistry.WALKER_HAND.get().defaultBlockState()
                .setValue(WalkerHandBlock.FACING, Direction.DOWN)
                .setValue(WalkerHandBlock.OUTWARD, Direction.WEST)
                .setValue(WalkerHandBlock.OPEN, true));
        level.setBlockAndUpdate(handRight, ModRegistry.WALKER_HAND.get().defaultBlockState()
                .setValue(WalkerHandBlock.FACING, Direction.DOWN)
                .setValue(WalkerHandBlock.OUTWARD, Direction.EAST)
                .setValue(WalkerHandBlock.OPEN, true));

        TestWalkerCore core = newWalkerCore(level, proxyPos);
        WalkerWeaponState state = ((CombatWalkerAccess) core).getOrCreateWeaponState();
        Direction facing = core.facing();
        Direction right = facing != null && facing.getAxis().isHorizontal()
                ? facing.getClockWise() : Direction.EAST;
        level.setBlockAndUpdate(handRight, level.getBlockState(handRight)
                .setValue(WalkerHandBlock.OUTWARD, right));
        level.setBlockAndUpdate(handLeft, level.getBlockState(handLeft)
                .setValue(WalkerHandBlock.OUTWARD, right.getOpposite()));
        state.setWeapon(handLeft, new ItemStack(Items.IRON_SWORD));
        state.setAmmoFilter(handLeft, new ItemStack(Items.ARROW));
        BlockPos mountedPos = h.absolutePos(new BlockPos(2, 2, 1));
        BlockPos autoMount = h.absolutePos(new BlockPos(3, 2, 2));
        BlockPos bigMount = h.absolutePos(new BlockPos(2, 2, 2));
        CannonMountInfo autoRow = syntheticAutocannon(autoMount, FireAssignment.FOLLOW_LEFT);
        CannonMountInfo bigRow = syntheticBigCannon(bigMount, FireAssignment.FOLLOW_RIGHT);
        // Display names count every installed component: autocannon =
        // barrels + breech + recoil springs; big cannon = barrels + chambers
        // + tails + breeches. Functional barrel counts stay independent.
        if (autoRow.barrelCount() != 4 || autoRow.breechCount() != 1 || autoRow.recoilSpringCount() != 1
                || autoRow.displayLength() != 6 || bigRow.barrelCount() != 5
                || bigRow.displayLength() != 9) {
            h.fail("cannon display length mismatch: auto=" + autoRow + " big=" + bigRow);
            return;
        }
        // Second row: family-specific component order, counts only, zero-count
        // components omitted. Autocannon: breech, recoil springs, barrels.
        // Big cannon: tail, breech, chamber, barrel.
        String autoDetail = CannonDisplayText.composition(autoRow).getString();
        String bigDetail = CannonDisplayText.composition(bigRow).getString();
        CannonMountInfo autoWithoutSpring = new CannonMountInfo(autoMount, CannonMountInfo.Family.AUTOCANNON,
                cbcId("cast_iron"), 2, 0, 0, 1, 0, CannonMountInfo.BreechKind.AUTOCANNON, false,
                FireAssignment.FOLLOW_LEFT, ItemStack.EMPTY);
        CannonMountInfo bigWithoutTail = new CannonMountInfo(bigMount, CannonMountInfo.Family.BIG_CANNON,
                cbcId("bronze"), 2, 1, 0, 1, 0, CannonMountInfo.BreechKind.QUICKFIRING, true,
                FireAssignment.FOLLOW_RIGHT, ItemStack.EMPTY);
        String autoPartialDetail = CannonDisplayText.composition(autoWithoutSpring).getString();
        String bigPartialDetail = CannonDisplayText.composition(bigWithoutTail).getString();
        if (!autoDetail.equals("Breech 1 · Recoil springs 1 · Barrels 4")
                || !bigDetail.equals("Tail 1 · Breech 1 · Chambers 2 · Barrels 5")
                || !autoPartialDetail.equals("Breech 1 · Barrels 2")
                || !bigPartialDetail.equals("Breech 1 · Chambers 1 · Barrels 2")) {
            h.fail("cannon composition line mismatch: auto='" + autoDetail + "' big='" + bigDetail
                    + "' autoWithoutSpring='" + autoPartialDetail + "' bigWithoutTail='" + bigPartialDetail + "'");
            return;
        }

        Player player = h.makeMockPlayer(GameType.SURVIVAL);
        CombatWalkerWeaponProxyMenu menu = new CombatWalkerWeaponProxyMenu(41, player.getInventory(),
                proxyPos, handLeft, handRight, List.of(mountedPos), List.of(autoRow, bigRow), core, state);

        // Legacy slots 0..47 keep their indices; 8 projectile + 8 propellant
        // + 3 mining-laser + 9 surface-miner ghost slots are appended.
        if (CombatWalkerWeaponProxyMenu.MOUNTED_SLOT_START != 4 || CombatWalkerWeaponProxyMenu.PLAYER_SLOT_START != 12
                || CombatWalkerWeaponProxyMenu.MAX_CANNONS != 8
                || CombatWalkerWeaponProxyMenu.CANNON_SLOT_START != 48
                || CombatWalkerWeaponProxyMenu.CANNON_SLOT_START != CombatWalkerWeaponProxyMenu.PLAYER_SLOT_START + 36
                || CombatWalkerWeaponProxyMenu.CANNON_PROPELLANT_SLOT_START != 56
                || CombatWalkerWeaponProxyMenu.TOTAL_SLOTS != 76
                || menu.slots.size() != CombatWalkerWeaponProxyMenu.TOTAL_SLOTS) {
            h.fail("weapon proxy slot total mismatch: expected 48 legacy + 8 projectile + 8 propellant + 12 miner ghosts = 76, got "
                    + menu.slots.size());
            return;
        }
        int[][] handSlotGeometry = {{16, 46}, {64, 46}, {16, 76}, {64, 76}};
        for (int i = 0; i < handSlotGeometry.length; i++) {
            Slot slot = menu.slots.get(i);
            if (slot.x != handSlotGeometry[i][0] || slot.y != handSlotGeometry[i][1]) {
                h.fail("legacy hand slot " + i + " moved: (" + slot.x + "," + slot.y + ")");
                return;
            }
        }
        for (int i = 0; i < CombatWalkerWeaponProxyMenu.MAX_MOUNTED_WEAPONS; i++) {
            Slot slot = menu.slots.get(CombatWalkerWeaponProxyMenu.MOUNTED_SLOT_START + i);
            if (slot.x != CombatWalkerWeaponProxyMenu.MOUNTED_AMMO_SLOT_X
                    || slot.y != CombatWalkerWeaponProxyMenu.MOUNTED_ROW_START_Y
                    + i * CombatWalkerWeaponProxyMenu.MOUNTED_ROW_HEIGHT
                    + CombatWalkerWeaponProxyMenu.MOUNTED_SLOT_Y_OFFSET) {
                h.fail("legacy mounted slot " + i + " moved: (" + slot.x + "," + slot.y + ")");
                return;
            }
        }
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                Slot slot = menu.slots.get(CombatWalkerWeaponProxyMenu.PLAYER_SLOT_START + row * 9 + col);
                if (slot.x != CombatWalkerWeaponProxyMenu.PLAYER_SLOT_X + col * 18
                        || slot.y != CombatWalkerWeaponProxyMenu.PLAYER_MAIN_Y + row * 18
                        || slot.getContainerSlot() != 9 + row * 9 + col) {
                    h.fail("legacy player slot " + row + "/" + col + " moved or was re-indexed");
                    return;
                }
            }
        }
        for (int col = 0; col < 9; col++) {
            Slot slot = menu.slots.get(CombatWalkerWeaponProxyMenu.PLAYER_SLOT_START + 27 + col);
            if (slot.x != CombatWalkerWeaponProxyMenu.PLAYER_SLOT_X + col * 18
                    || slot.y != CombatWalkerWeaponProxyMenu.PLAYER_HOTBAR_Y || slot.getContainerSlot() != col) {
                h.fail("legacy player hotbar slot " + col + " moved or was re-indexed");
                return;
            }
        }
        for (int i = 0; i < CombatWalkerWeaponProxyMenu.MAX_CANNONS; i++) {
            Slot slot = menu.slots.get(CombatWalkerWeaponProxyMenu.CANNON_SLOT_START + i);
            if (slot.x != CombatWalkerWeaponProxyMenu.CANNON_AMMO_SLOT_X
                    || slot.y != CombatWalkerWeaponProxyMenu.CANNON_ROW_START_Y
                    + i * CombatWalkerWeaponProxyMenu.CANNON_ROW_HEIGHT
                    + CombatWalkerWeaponProxyMenu.CANNON_SLOT_Y_OFFSET
                    || slot.mayPlace(cbcItem("autocannon_cartridge", 1)) || slot.mayPickup(player)
                    || slot.getMaxStackSize() != 1) {
                h.fail("cannon ghost slot " + i + " geometry or ghost rule mismatch");
                return;
            }
            Slot propellantSlot = menu.slots.get(CombatWalkerWeaponProxyMenu.CANNON_PROPELLANT_SLOT_START + i);
            if (propellantSlot.x != CombatWalkerWeaponProxyMenu.CANNON_PROPELLANT_SLOT_X
                    || propellantSlot.y != CombatWalkerWeaponProxyMenu.CANNON_ROW_START_Y
                    + i * CombatWalkerWeaponProxyMenu.CANNON_ROW_HEIGHT
                    + CombatWalkerWeaponProxyMenu.CANNON_SLOT_Y_OFFSET
                    || propellantSlot.mayPlace(cbcItem("powder_charge", 1)) || propellantSlot.mayPickup(player)
                    || propellantSlot.getMaxStackSize() != 1) {
                h.fail("big-cannon propellant ghost slot " + i + " geometry or ghost rule mismatch");
                return;
            }
        }

        // Unified page: every existing slot is active at once; only slots for
        // absent hands/weapons, missing mounted marks or empty cannon rows stay inactive.
        if (menu.cannonCount() != 2 || menu.totalCannonCount() != 2
                || menu.hiddenCannonCount() != 0 || !autoRow.equals(menu.cannonAt(0)) || !bigRow.equals(menu.cannonAt(1))
                || menu.cannonAt(2) != null || !menu.slots.get(0).isActive() || !menu.slots.get(1).isActive()
                || !menu.slots.get(2).isActive() || menu.slots.get(3).isActive() || !menu.slots.get(4).isActive()) {
            h.fail("unified hand/mounted slot state mismatch: cannons=" + menu.cannons());
            return;
        }
        for (int i = 1; i < CombatWalkerWeaponProxyMenu.MAX_MOUNTED_WEAPONS; i++) {
            if (menu.slots.get(CombatWalkerWeaponProxyMenu.MOUNTED_SLOT_START + i).isActive()) {
                h.fail("mounted mark slot " + i + " without a mounted weapon must stay inactive");
                return;
            }
        }
        if (!menu.slots.get(CombatWalkerWeaponProxyMenu.CANNON_SLOT_START).isActive()
                || !menu.slots.get(CombatWalkerWeaponProxyMenu.CANNON_SLOT_START + 1).isActive()) {
            h.fail("cannon filter slots for existing rows must be active on the unified page");
            return;
        }
        if (menu.slots.get(CombatWalkerWeaponProxyMenu.CANNON_PROPELLANT_SLOT_START).isActive()
                || !menu.slots.get(CombatWalkerWeaponProxyMenu.CANNON_PROPELLANT_SLOT_START + 1).isActive()) {
            h.fail("propellant filter must be active only on the big-cannon row");
            return;
        }
        for (int i = 2; i < CombatWalkerWeaponProxyMenu.MAX_CANNONS; i++) {
            if (menu.slots.get(CombatWalkerWeaponProxyMenu.CANNON_SLOT_START + i).isActive()) {
                h.fail("cannon ghost slot " + i + " without a cannon row must stay inactive");
                return;
            }
            if (menu.slots.get(CombatWalkerWeaponProxyMenu.CANNON_PROPELLANT_SLOT_START + i).isActive()) {
                h.fail("propellant ghost slot " + i + " without a big-cannon row must stay inactive");
                return;
            }
        }
        // Missing hand marks, absent mounted marks and empty cannon rows still reject remote clicks.
        menu.setCarried(new ItemStack(Items.ARROW, 3));
        menu.clicked(3, 0, ClickType.PICKUP, player);
        menu.clicked(5, 0, ClickType.PICKUP, player);
        menu.clicked(CombatWalkerWeaponProxyMenu.CANNON_SLOT_START + 2, 0, ClickType.PICKUP, player);
        menu.clicked(CombatWalkerWeaponProxyMenu.CANNON_PROPELLANT_SLOT_START, 0, ClickType.PICKUP, player);
        menu.clicked(CombatWalkerWeaponProxyMenu.CANNON_PROPELLANT_SLOT_START + 2, 0, ClickType.PICKUP, player);
        if (!state.ammoFilter(handRight).isEmpty() || !menu.getCarried().is(Items.ARROW)
                || menu.getCarried().getCount() != 3) {
            h.fail("inactive hand mark, mounted mark or empty cannon row accepted a click");
            return;
        }
        menu.setCarried(ItemStack.EMPTY);

        // Pre-existing legacy marks used below to prove all slot families coexist.
        state.setMountedAmmoFilter(mountedPos, new ItemStack(Items.ARROW));

        // Autocannon filter: accepts AutocannonAmmoItem, rejects everything else, cursor is only read.
        ItemStack cartridgeCarry = cbcItem("autocannon_cartridge", 5);
        menu.setCarried(cartridgeCarry);
        long revision = state.cannonConfigRevision();
        menu.clicked(48, 0, ClickType.PICKUP, player);
        if (!state.cannonAmmoFilter(autoMount).is(cartridgeCarry.getItem())
                || state.cannonAmmoFilter(autoMount).getCount() != 1
                || !menu.cannonAt(0).ammoFilter().is(cartridgeCarry.getItem())
                || menu.cannonAt(0).ammoFilter().getCount() != 1
                || state.cannonConfigRevision() != revision + 1
                || !menu.getCarried().is(cartridgeCarry.getItem()) || menu.getCarried().getCount() != 5
                || !menu.slots.get(48).getItem().is(cartridgeCarry.getItem())
                || menu.slots.get(48).getItem().getCount() != 1) {
            h.fail("autocannon filter ghost click mismatch: state=" + state.cannonAmmoFilter(autoMount)
                    + " carried=" + menu.getCarried() + " row=" + menu.cannonAt(0));
            return;
        }
        List<ItemStack> autoRejected = List.of(new ItemStack(Items.ARROW, 4), cbcItem("ap_shell", 2),
                cbcItem("big_cartridge", 1), cbcItem("powder_charge", 1), new ItemStack(Items.STICK));
        for (ItemStack rejected : autoRejected) {
            menu.setCarried(rejected.copy());
            long before = state.cannonConfigRevision();
            menu.clicked(48, 0, ClickType.PICKUP, player);
            if (!state.cannonAmmoFilter(autoMount).is(cartridgeCarry.getItem())
                    || state.cannonConfigRevision() != before
                    || !ItemStack.isSameItemSameComponents(menu.getCarried(), rejected)) {
                h.fail("autocannon filter accepted or consumed invalid carried item " + rejected + " -> "
                        + state.cannonAmmoFilter(autoMount) + " carried=" + menu.getCarried());
                return;
            }
        }
        ItemStack mgCarry = cbcItem("machine_gun_round", 3);
        menu.setCarried(mgCarry);
        menu.clicked(48, 0, ClickType.PICKUP, player);
        if (!state.cannonAmmoFilter(autoMount).is(mgCarry.getItem()) || state.cannonAmmoFilter(autoMount).getCount() != 1
                || !menu.cannonAt(0).ammoFilter().is(mgCarry.getItem())
                || !menu.getCarried().is(mgCarry.getItem()) || menu.getCarried().getCount() != 3) {
            h.fail("autocannon filter did not switch to the second valid round type");
            return;
        }
        ItemStack carriedForClear = cbcItem("autocannon_cartridge", 2);
        menu.setCarried(carriedForClear);
        menu.clicked(48, 1, ClickType.PICKUP, player);
        if (!state.cannonAmmoFilter(autoMount).isEmpty() || !menu.cannonAt(0).ammoFilter().isEmpty()
                || !menu.getCarried().is(carriedForClear.getItem()) || menu.getCarried().getCount() != 2) {
            h.fail("right-click did not clear the autocannon filter without touching the cursor");
            return;
        }
        menu.setCarried(cbcItem("autocannon_cartridge", 1));
        menu.clicked(48, 0, ClickType.PICKUP, player);
        menu.setCarried(ItemStack.EMPTY);
        menu.clicked(48, 0, ClickType.PICKUP, player);
        if (!state.cannonAmmoFilter(autoMount).isEmpty() || !menu.cannonAt(0).ammoFilter().isEmpty()) {
            h.fail("empty-hand click did not clear the autocannon filter");
            return;
        }

        // Big cannon filter: accepts ProjectileBlock items only (never autocannon rounds or cartridges).
        ItemStack shellCarry = cbcItem("ap_shell", 2);
        menu.setCarried(shellCarry);
        revision = state.cannonConfigRevision();
        menu.clicked(49, 0, ClickType.PICKUP, player);
        if (!state.cannonAmmoFilter(bigMount).is(shellCarry.getItem())
                || state.cannonAmmoFilter(bigMount).getCount() != 1
                || !menu.cannonAt(1).ammoFilter().is(shellCarry.getItem())
                || state.cannonConfigRevision() != revision + 1
                || !menu.getCarried().is(shellCarry.getItem()) || menu.getCarried().getCount() != 2) {
            h.fail("big cannon filter did not accept a projectile item as a single-count ghost: "
                    + state.cannonAmmoFilter(bigMount) + " carried=" + menu.getCarried());
            return;
        }
        List<ItemStack> bigRejected = List.of(cbcItem("autocannon_cartridge", 1), cbcItem("machine_gun_round", 1),
                cbcItem("big_cartridge", 1), cbcItem("powder_charge", 1), new ItemStack(Items.STICK));
        for (ItemStack rejected : bigRejected) {
            menu.setCarried(rejected.copy());
            long before = state.cannonConfigRevision();
            menu.clicked(49, 0, ClickType.PICKUP, player);
            if (!state.cannonAmmoFilter(bigMount).is(shellCarry.getItem())
                    || state.cannonConfigRevision() != before
                    || !ItemStack.isSameItemSameComponents(menu.getCarried(), rejected)) {
                h.fail("big cannon filter accepted or consumed invalid carried item " + rejected + " -> "
                        + state.cannonAmmoFilter(bigMount) + " carried=" + menu.getCarried());
                return;
            }
        }
        // Big-cannon propellant filter: only positive propellant items are accepted,
        // never autocannon rounds, projectiles, empty/spent cartridges or sticks.
        int propellantSlot = CombatWalkerWeaponProxyMenu.CANNON_PROPELLANT_SLOT_START + 1;
        ItemStack powderCarry = cbcItem("powder_charge", 3);
        menu.setCarried(powderCarry);
        revision = state.cannonConfigRevision();
        menu.clicked(propellantSlot, 0, ClickType.PICKUP, player);
        if (!state.cannonPropellantFilter(bigMount).is(powderCarry.getItem())
                || state.cannonPropellantFilter(bigMount).getCount() != 1
                || !menu.cannonAt(1).propellantFilter().is(powderCarry.getItem())
                || state.cannonConfigRevision() != revision + 1
                || !menu.getCarried().is(powderCarry.getItem()) || menu.getCarried().getCount() != 3
                || !menu.slots.get(propellantSlot).getItem().is(powderCarry.getItem())
                || menu.slots.get(propellantSlot).getItem().getCount() != 1) {
            h.fail("propellant filter did not accept a loaded powder charge as a single-count ghost: state="
                    + state.cannonPropellantFilter(bigMount) + " carried=" + menu.getCarried());
            return;
        }
        ItemStack positiveCartridge = BigCartridgeBlockItem.getWithPower(2);
        ItemStack positiveCartridgeCarry = positiveCartridge.copyWithCount(4);
        List<ItemStack> propellantRejected = List.of(new ItemStack(Items.ARROW, 1),
                cbcItem("autocannon_cartridge", 2), cbcItem("ap_shell", 1), cbcItem("solid_shot", 1),
                cbcItem("big_cartridge", 1), BigCartridgeBlockItem.getWithPower(0), new ItemStack(Items.STICK));
        for (ItemStack rejected : propellantRejected) {
            menu.setCarried(rejected.copy());
            long before = state.cannonConfigRevision();
            menu.clicked(propellantSlot, 0, ClickType.PICKUP, player);
            if (!state.cannonPropellantFilter(bigMount).is(powderCarry.getItem())
                    || state.cannonConfigRevision() != before
                    || !ItemStack.isSameItemSameComponents(menu.getCarried(), rejected)) {
                h.fail("propellant filter accepted or consumed invalid carried item " + rejected + " -> "
                        + state.cannonPropellantFilter(bigMount) + " carried=" + menu.getCarried());
                return;
            }
        }
        menu.setCarried(positiveCartridgeCarry);
        revision = state.cannonConfigRevision();
        menu.clicked(propellantSlot, 0, ClickType.PICKUP, player);
        if (!ItemStack.isSameItemSameComponents(state.cannonPropellantFilter(bigMount), positiveCartridge)
                || state.cannonPropellantFilter(bigMount).getCount() != 1
                || !ItemStack.isSameItemSameComponents(menu.cannonAt(1).propellantFilter(), positiveCartridge)
                || state.cannonConfigRevision() != revision + 1
                || !menu.getCarried().is(positiveCartridge.getItem()) || menu.getCarried().getCount() != 4) {
            h.fail("propellant filter did not switch to the positive big-cartridge power level: "
                    + state.cannonPropellantFilter(bigMount) + " carried=" + menu.getCarried());
            return;
        }

        // Ghost invariants: shift-click, other click types and direct slot removal never yield the filter item.
        ItemStack probeCarry = cbcItem("solid_shot", 1);
        menu.setCarried(probeCarry);
        for (int i = 0; i < CombatWalkerWeaponProxyMenu.MAX_CANNONS; i++) {
            int slotIndex = CombatWalkerWeaponProxyMenu.CANNON_SLOT_START + i;
            int propellantIndex = CombatWalkerWeaponProxyMenu.CANNON_PROPELLANT_SLOT_START + i;
            if (!menu.quickMoveStack(player, slotIndex).isEmpty()
                    || !menu.quickMoveStack(player, propellantIndex).isEmpty()
                    || !ItemStack.matches(menu.getCarried(), probeCarry)
                    || !state.cannonAmmoFilter(bigMount).is(shellCarry.getItem())
                    || !ItemStack.isSameItemSameComponents(state.cannonPropellantFilter(bigMount), positiveCartridge)) {
                h.fail("quickMoveStack on cannon ghost slot " + slotIndex + " was not a no-op");
                return;
            }
        }
        for (ClickType type : List.of(ClickType.QUICK_MOVE, ClickType.SWAP, ClickType.THROW, ClickType.CLONE,
                ClickType.PICKUP_ALL, ClickType.QUICK_CRAFT)) {
            menu.clicked(49, 0, type, player);
            if (!ItemStack.matches(menu.getCarried(), probeCarry)
                    || !state.cannonAmmoFilter(bigMount).is(shellCarry.getItem())
                    || !ItemStack.isSameItemSameComponents(state.cannonPropellantFilter(bigMount), positiveCartridge)) {
                h.fail("click type " + type + " changed the ghost cannon filter slot or the cursor");
                return;
            }
        }
        if (!menu.slots.get(49).remove(1).isEmpty()
                || !menu.slots.get(propellantSlot).remove(1).isEmpty()
                || !state.cannonAmmoFilter(bigMount).is(shellCarry.getItem())
                || !ItemStack.isSameItemSameComponents(state.cannonPropellantFilter(bigMount), positiveCartridge)) {
            h.fail("cannon ghost slot handed out the stored filter item");
            return;
        }

        // All slot families stay usable together on the unified page: cannon
        // filters remain set while hand/mounted marks are edited.
        menu.setCarried(new ItemStack(Items.IRON_NUGGET, 3));
        menu.clicked(4, 0, ClickType.PICKUP, player);
        if (!state.mountedAmmoFilter(mountedPos).is(Items.IRON_NUGGET)
                || menu.getCarried().getCount() != 3) {
            h.fail("mounted ammo mark no longer works alongside cannon filters");
            return;
        }
        menu.clicked(4, 1, ClickType.PICKUP, player);
        if (!state.mountedAmmoFilter(mountedPos).isEmpty()) {
            h.fail("right-click did not clear the mounted ammo mark on the unified page");
            return;
        }
        if (!state.cannonAmmoFilter(bigMount).is(shellCarry.getItem())
                || !menu.slots.get(49).getItem().is(shellCarry.getItem())
                || !ItemStack.isSameItemSameComponents(state.cannonPropellantFilter(bigMount), positiveCartridge)
                || !ItemStack.isSameItemSameComponents(menu.slots.get(propellantSlot).getItem(), positiveCartridge)) {
            h.fail("editing legacy marks disturbed an active cannon filter slot");
            return;
        }
        // Shift-clicking inside the player inventory still only targets player slots, never the appended ghosts.
        player.getInventory().setItem(9, new ItemStack(Items.DIRT, 5));
        ItemStack movedDirt = menu.quickMoveStack(player, CombatWalkerWeaponProxyMenu.PLAYER_SLOT_START);
        if (movedDirt.isEmpty() || !movedDirt.is(Items.DIRT) || movedDirt.getCount() != 5
                || !player.getInventory().getItem(0).is(Items.DIRT)
                || player.getInventory().getItem(0).getCount() != 5) {
            h.fail("player shift-click no longer moves stacks inside the player inventory: " + movedDirt);
            return;
        }
        // Ghost slots still mirror only the saved filters; no dirt leaked into them.
        if (!menu.slots.get(CombatWalkerWeaponProxyMenu.CANNON_SLOT_START).getItem().isEmpty()
                || !menu.slots.get(CombatWalkerWeaponProxyMenu.CANNON_SLOT_START + 1).getItem().is(shellCarry.getItem())
                || !menu.slots.get(CombatWalkerWeaponProxyMenu.CANNON_PROPELLANT_SLOT_START).getItem().isEmpty()
                || !ItemStack.isSameItemSameComponents(menu.slots.get(propellantSlot).getItem(), positiveCartridge)
                || menu.slots.get(CombatWalkerWeaponProxyMenu.CANNON_SLOT_START + 1).getItem().is(Items.DIRT)) {
            h.fail("shift-click leaked an item into a cannon ghost slot");
            return;
        }
        for (int i = 2; i < CombatWalkerWeaponProxyMenu.MAX_CANNONS; i++) {
            if (!menu.slots.get(CombatWalkerWeaponProxyMenu.CANNON_SLOT_START + i).getItem().isEmpty()) {
                h.fail("empty cannon ghost slot " + i + " gained an item after a shift-click");
                return;
            }
        }
        // Final clear on the unified page via right-click with a non-empty cursor.
        ItemStack heldShell = cbcItem("ap_shell", 1);
        menu.setCarried(heldShell);
        menu.clicked(49, 1, ClickType.PICKUP, player);
        boolean projectileCleared = state.cannonAmmoFilter(bigMount).isEmpty()
                && menu.cannonAt(1).ammoFilter().isEmpty()
                && menu.getCarried().is(heldShell.getItem()) && menu.getCarried().getCount() == 1;
        ItemStack heldPropellant = positiveCartridgeCarry.copy();
        menu.setCarried(heldPropellant);
        menu.clicked(propellantSlot, 1, ClickType.PICKUP, player);
        if (!projectileCleared || !state.cannonPropellantFilter(bigMount).isEmpty()
                || !menu.cannonAt(1).propellantFilter().isEmpty()
                || !menu.slots.get(propellantSlot).getItem().isEmpty()
                || !ItemStack.matches(menu.getCarried(), heldPropellant)) {
            h.fail("right-click did not clear the big cannon projectile/propellant filters without consuming the cursor");
            return;
        }
        h.succeed();
    }

    /**
     * S3 fire-binding cycle matrix through the server-authoritative menu buttons:
     * page ids 0/1, forward ids 10..17, backward ids 20..27, illegal ids and
     * empty rows, plus the aim-source axis buttons. Autocannons reach all ten
     * trigger bindings; big cannons reach FOLLOW_LEFT/RIGHT and AUTONOMOUS_1..4.
     * Aim sources: autocannons FOLLOW_MOUSE/AUTONOMOUS, big cannons FOLLOW_MOUSE only.
     */
    @GameTest(template = "chair_test", batch = "weapon_proxy")
    public static void weaponProxyCannonButtonsCycleLegalBindings(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos proxyPos = h.absolutePos(new BlockPos(1, 1, 1));
        level.setBlockAndUpdate(proxyPos, ModRegistry.COMBAT_WALKER_WEAPON_PROXY.get().defaultBlockState());
        TestWalkerCore core = newWalkerCore(level, proxyPos);
        WalkerWeaponState state = ((CombatWalkerAccess) core).getOrCreateWeaponState();
        BlockPos autoMount = h.absolutePos(new BlockPos(2, 2, 2));
        BlockPos bigMount = h.absolutePos(new BlockPos(3, 2, 2));
        CannonMountInfo autoRow = syntheticAutocannon(autoMount, FireAssignment.FOLLOW_LEFT);
        CannonMountInfo bigRow = syntheticBigCannon(bigMount, FireAssignment.FOLLOW_RIGHT);
        Player player = h.makeMockPlayer(GameType.SURVIVAL);
        CombatWalkerWeaponProxyMenu menu = new CombatWalkerWeaponProxyMenu(42, player.getInventory(),
                proxyPos, null, null, List.of(), List.of(autoRow, bigRow), core, state);

        // Tabs are gone; ids 0 and 1 are no longer page buttons and must be rejected as unknown.
        for (int invalid : new int[]{-1, 0, 1, 2, 3, 9, 18, 19, 28, 29, 38, 39, 48, 99}) {
            if (menu.clickMenuButton(player, invalid)
                    || !state.cannonAmmoFilter(autoMount).isEmpty() || state.cannonAssignment(autoMount) != null) {
                h.fail("invalid menu button id " + invalid + " must return false without side effects");
                return;
            }
        }
        // Empty rows: only rows 0 and 1 exist.
        long revisionBefore = state.cannonConfigRevision();
        for (int row = 2; row < CombatWalkerWeaponProxyMenu.MAX_CANNONS; row++) {
            if (menu.clickMenuButton(player, CombatWalkerWeaponProxyMenu.BUTTON_CYCLE_FORWARD_BASE + row)
                    || menu.clickMenuButton(player, CombatWalkerWeaponProxyMenu.BUTTON_CYCLE_BACKWARD_BASE + row)
                    || menu.clickMenuButton(player, CombatWalkerWeaponProxyMenu.BUTTON_AIM_FORWARD_BASE + row)
                    || menu.clickMenuButton(player, CombatWalkerWeaponProxyMenu.BUTTON_AIM_BACKWARD_BASE + row)) {
                h.fail("cycle button for empty cannon row " + row + " must return false");
                return;
            }
        }
        if (state.cannonConfigRevision() != revisionBefore) {
            h.fail("empty-row cycle buttons must not touch the cannon configuration");
            return;
        }
        // Autocannon forward: FOLLOW_LEFT -> FOLLOW_RIGHT -> AUTONOMOUS_1..4 -> FIRE_GROUP_1..4 -> FOLLOW_LEFT.
        FireAssignment[] autoForward = {FireAssignment.FOLLOW_RIGHT, FireAssignment.AUTONOMOUS_1,
                FireAssignment.AUTONOMOUS_2, FireAssignment.AUTONOMOUS_3, FireAssignment.AUTONOMOUS_4,
                FireAssignment.FIRE_GROUP_1, FireAssignment.FIRE_GROUP_2, FireAssignment.FIRE_GROUP_3,
                FireAssignment.FIRE_GROUP_4, FireAssignment.FOLLOW_LEFT};
        for (FireAssignment expected : autoForward) {
            long before = state.cannonConfigRevision();
            FireAssignment previous = menu.cannonAt(0).effectiveAssignment();
            if (!menu.clickMenuButton(player, CombatWalkerWeaponProxyMenu.BUTTON_CYCLE_FORWARD_BASE)
                    || state.cannonAssignment(autoMount) != expected
                    || state.cannonConfigRevision() != before + 1
                    || menu.cannonAt(0).effectiveAssignment() != expected
                    || !expected.isAllowedFor(CannonMountInfo.Family.AUTOCANNON)
                    || !menu.cannonAt(0).equals(autoRow.withAssignment(expected))
                    || menu.cannonAt(0).effectiveAssignment() == previous) {
                h.fail("autocannon forward cycle mismatch: expected " + expected + " got saved="
                        + state.cannonAssignment(autoMount) + " effective=" + menu.cannonAt(0).effectiveAssignment());
                return;
            }
            if (expected.isAuto() && expected.triggerGroup() != TriggerGroup.valueOf("AUTONOMOUS_" + groupOf(expected))) {
                h.fail("autonomous binding " + expected + " must map to its AUTONOMOUS_n trigger group");
                return;
            }
        }
        // Big row untouched by autocannon cycles.
        if (state.cannonAssignment(bigMount) != null
                || menu.cannonAt(1).effectiveAssignment() != FireAssignment.FOLLOW_RIGHT) {
            h.fail("cycling the autocannon row changed the big cannon row");
            return;
        }
        // Autocannon backward: FOLLOW_LEFT -> FIRE_GROUP_4 -> ... -> FOLLOW_RIGHT -> FOLLOW_LEFT.
        FireAssignment[] autoBackward = {FireAssignment.FIRE_GROUP_4, FireAssignment.FIRE_GROUP_3,
                FireAssignment.FIRE_GROUP_2, FireAssignment.FIRE_GROUP_1, FireAssignment.AUTONOMOUS_4,
                FireAssignment.AUTONOMOUS_3,
                FireAssignment.AUTONOMOUS_2, FireAssignment.AUTONOMOUS_1, FireAssignment.FOLLOW_RIGHT,
                FireAssignment.FOLLOW_LEFT};
        for (FireAssignment expected : autoBackward) {
            if (!menu.clickMenuButton(player, CombatWalkerWeaponProxyMenu.BUTTON_CYCLE_BACKWARD_BASE)
                    || state.cannonAssignment(autoMount) != expected
                    || menu.cannonAt(0).effectiveAssignment() != expected
                    || !expected.isAllowedFor(CannonMountInfo.Family.AUTOCANNON)) {
                h.fail("autocannon backward cycle mismatch: expected " + expected + " got saved="
                        + state.cannonAssignment(autoMount) + " effective=" + menu.cannonAt(0).effectiveAssignment());
                return;
            }
        }

        // Big cannon forward: FOLLOW_RIGHT -> AUTONOMOUS_1..4 -> FOLLOW_LEFT -> FOLLOW_RIGHT.
        FireAssignment[] bigForward = {FireAssignment.AUTONOMOUS_1, FireAssignment.AUTONOMOUS_2,
                FireAssignment.AUTONOMOUS_3, FireAssignment.AUTONOMOUS_4, FireAssignment.FOLLOW_LEFT,
                FireAssignment.FOLLOW_RIGHT};
        for (FireAssignment expected : bigForward) {
            long before = state.cannonConfigRevision();
            FireAssignment previous = menu.cannonAt(1).effectiveAssignment();
            if (!menu.clickMenuButton(player, CombatWalkerWeaponProxyMenu.BUTTON_CYCLE_FORWARD_BASE + 1)
                    || state.cannonAssignment(bigMount) != expected
                    || state.cannonConfigRevision() != before + 1
                    || menu.cannonAt(1).effectiveAssignment() != expected
                    || !expected.isAllowedFor(CannonMountInfo.Family.BIG_CANNON)
                    || !menu.cannonAt(1).equals(bigRow.withAssignment(expected))
                    || menu.cannonAt(1).effectiveAssignment() == previous) {
                h.fail("big cannon forward cycle mismatch: expected " + expected + " got saved="
                        + state.cannonAssignment(bigMount) + " effective=" + menu.cannonAt(1).effectiveAssignment());
                return;
            }
            if (expected.isFireGroup() && expected.triggerGroup() != TriggerGroup.valueOf("FIRE_" + groupOf(expected))) {
                h.fail("fire group binding " + expected + " must map to its FIRE_n trigger group");
                return;
            }
        }
        // Autocannon row untouched by big cannon cycles.
        if (state.cannonAssignment(autoMount) != FireAssignment.FOLLOW_LEFT
                || menu.cannonAt(0).effectiveAssignment() != FireAssignment.FOLLOW_LEFT) {
            h.fail("cycling the big cannon row changed the autocannon row");
            return;
        }
        // Big cannon backward through [FOLLOW_LEFT, FOLLOW_RIGHT, AUTONOMOUS_1..4]:
        // FOLLOW_RIGHT -> FOLLOW_LEFT -> AUTONOMOUS_4 -> ... -> AUTONOMOUS_1 -> FOLLOW_RIGHT.
        FireAssignment[] bigBackward = {FireAssignment.FOLLOW_LEFT, FireAssignment.AUTONOMOUS_4,
                FireAssignment.AUTONOMOUS_3, FireAssignment.AUTONOMOUS_2, FireAssignment.AUTONOMOUS_1,
                FireAssignment.FOLLOW_RIGHT};
        for (FireAssignment expected : bigBackward) {
            if (!menu.clickMenuButton(player, CombatWalkerWeaponProxyMenu.BUTTON_CYCLE_BACKWARD_BASE + 1)
                    || state.cannonAssignment(bigMount) != expected
                    || menu.cannonAt(1).effectiveAssignment() != expected
                    || !expected.isAllowedFor(CannonMountInfo.Family.BIG_CANNON)) {
                h.fail("big cannon backward cycle mismatch: expected " + expected + " got saved="
                        + state.cannonAssignment(bigMount) + " effective=" + menu.cannonAt(1).effectiveAssignment());
                return;
            }
        }

        // Aim-source axis: autocannon toggles FOLLOW_MOUSE <-> AUTONOMOUS; big cannon is fixed.
        long aimRevisionBefore = state.cannonConfigRevision();
        if (!menu.clickMenuButton(player, CombatWalkerWeaponProxyMenu.BUTTON_AIM_FORWARD_BASE)
                || state.cannonAimSource(autoMount) != AimSource.AUTONOMOUS
                || state.cannonConfigRevision() != aimRevisionBefore + 1
                || menu.cannonAt(0).aimSource() != AimSource.AUTONOMOUS) {
            h.fail("aim forward must save AUTONOMOUS on the autocannon row: " + state.cannonAimSource(autoMount));
            return;
        }
        if (!menu.clickMenuButton(player, CombatWalkerWeaponProxyMenu.BUTTON_AIM_BACKWARD_BASE)
                || state.cannonAimSource(autoMount) != AimSource.FOLLOW_MOUSE
                || menu.cannonAt(0).aimSource() != AimSource.FOLLOW_MOUSE) {
            h.fail("aim backward must cycle AUTONOMOUS back to FOLLOW_MOUSE");
            return;
        }
        if (!menu.clickMenuButton(player, CombatWalkerWeaponProxyMenu.BUTTON_AIM_BACKWARD_BASE)
                || state.cannonAimSource(autoMount) != AimSource.AUTONOMOUS
                || menu.cannonAt(0).aimSource() != AimSource.AUTONOMOUS) {
            h.fail("aim backward from FOLLOW_MOUSE must wrap to AUTONOMOUS");
            return;
        }
        // Autocannon trigger cycling must not disturb the saved aim source.
        if (state.cannonAimSource(autoMount) != AimSource.AUTONOMOUS) {
            h.fail("aim source was disturbed by trigger cycling");
            return;
        }
        long bigAimRevision = state.cannonConfigRevision();
        if (!menu.clickMenuButton(player, CombatWalkerWeaponProxyMenu.BUTTON_AIM_FORWARD_BASE + 1)
                || state.cannonAimSource(bigMount) != null
                || state.cannonConfigRevision() != bigAimRevision
                || menu.cannonAt(1).aimSource() != AimSource.FOLLOW_MOUSE) {
            h.fail("big cannon aim-source button must be a side-effect-free no-op (FOLLOW_MOUSE only)");
            return;
        }
        // An illegal saved value is never a cycle start or result: cycling starts from the effective legal binding.
        state.setCannonAssignment(autoMount, FireAssignment.FIRE_GROUP_2);
        state.setCannonAssignment(bigMount, FireAssignment.FIRE_GROUP_2);
        CombatWalkerWeaponProxyMenu fallbackMenu = new CombatWalkerWeaponProxyMenu(43, player.getInventory(),
                proxyPos, null, null, List.of(),
                List.of(syntheticAutocannon(autoMount, FireAssignment.FOLLOW_LEFT),
                        syntheticBigCannon(bigMount, FireAssignment.FOLLOW_RIGHT)), core, state);
        if (!fallbackMenu.clickMenuButton(player, 10)
                || state.cannonAssignment(autoMount) != FireAssignment.FOLLOW_RIGHT) {
            h.fail("forward cycle from an illegal saved binding must start at the effective legal binding and save "
                    + FireAssignment.FOLLOW_RIGHT + ", got " + state.cannonAssignment(autoMount));
            return;
        }
        state.setCannonAssignment(autoMount, FireAssignment.FIRE_GROUP_2);
        fallbackMenu.applyCannonLayout(List.of(syntheticAutocannon(autoMount, FireAssignment.FOLLOW_LEFT),
                syntheticBigCannon(bigMount, FireAssignment.FOLLOW_RIGHT)));
        if (!fallbackMenu.clickMenuButton(player, 20)
                || state.cannonAssignment(autoMount) != FireAssignment.FIRE_GROUP_4) {
            h.fail("backward cycle from FOLLOW_LEFT must wrap to FIRE_GROUP_4, got "
                    + state.cannonAssignment(autoMount));
            return;
        }
        if (!fallbackMenu.clickMenuButton(player, 11)
                || state.cannonAssignment(bigMount) != FireAssignment.AUTONOMOUS_1
                || state.cannonAssignment(bigMount).isFireGroup()) {
            h.fail("big cannon cycle from an illegal FIRE_GROUP saved binding must start at the effective FOLLOW_RIGHT, got "
                    + state.cannonAssignment(bigMount));
            return;
        }
        h.succeed();
    }

    private static String groupOf(FireAssignment assignment) {
        int wireId = assignment.wireId();
        return Integer.toString(wireId >= 20 ? wireId - 19 : wireId - 9);
    }

    /**
     * S3 network contract: {@link CannonProxyLayoutPayload} round-trips every
     * field (including count-normalised filters with components), caps at eight
     * entries, rejects oversized counts, the open data buffer carries the same
     * appended cannon block and the legacy layout payload is untouched.
     */
    @GameTest(template = "chair_test", batch = "weapon_proxy")
    public static void cannonProxyLayoutPayloadRoundTripsWithOpenBuffer(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos proxyPos = h.absolutePos(new BlockPos(1, 1, 1));
        BlockPos handLeft = h.absolutePos(new BlockPos(2, 1, 1));
        BlockPos mountedPos = h.absolutePos(new BlockPos(2, 2, 1));
        List<CannonMountInfo> rows = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            BlockPos pos = new BlockPos(1 + i, 2, 3);
            if (i % 2 == 0) {
                ItemStack filter = ItemStack.EMPTY;
                if (i == 2) {
                    filter = cbcItem("autocannon_cartridge", 3);
                } else if (i == 4) {
                    filter = cbcItem("machine_gun_round", 5);
                    filter.set(DataComponents.CUSTOM_NAME, Component.literal("named round"));
                } else if (i == 6) {
                    filter = cbcItem("machine_gun_round", 7);
                }
                ResourceLocation material = i == 6 ? ResourceLocation.fromNamespaceAndPath("addon_guns", "plasma")
                        : cbcId(i == 0 ? "cast_iron" : i == 2 ? "bronze" : "steel");
                FireAssignment assignment = i == 0 ? FireAssignment.FOLLOW_LEFT
                        : i == 2 ? FireAssignment.FOLLOW_RIGHT : FireAssignment.byWireId(10 + (i % 4));
                AimSource aimSource = i == 0 || i == 4 ? AimSource.AUTONOMOUS : AimSource.FOLLOW_MOUSE;
                rows.add(new CannonMountInfo(pos, CannonMountInfo.Family.AUTOCANNON, material,
                        1 + i, 0, 0, 1, i, CannonMountInfo.BreechKind.AUTOCANNON, false, assignment, filter,
                        ItemStack.EMPTY, aimSource));
            } else {
                ItemStack filter = ItemStack.EMPTY;
                ItemStack propellantFilter = ItemStack.EMPTY;
                if (i == 3) {
                    filter = cbcItem("ap_shell", 4);
                    propellantFilter = cbcItem("powder_charge", 3);
                } else if (i == 5) {
                    filter = cbcItem("solid_shot", 2);
                    filter.set(DataComponents.CUSTOM_NAME, Component.literal("AP named"));
                    propellantFilter = BigCartridgeBlockItem.getWithPower(2).copyWithCount(4);
                    propellantFilter.set(DataComponents.CUSTOM_NAME, Component.literal("charged cartridge"));
                } else if (i == 7) {
                    filter = cbcItem("solid_shot", 8);
                    propellantFilter = BigCartridgeBlockItem.getWithPower(1).copyWithCount(3);
                }
                ResourceLocation material = cbcId(i == 7 ? "unobtainium" : i == 1 ? "log" : "steel");
                CannonMountInfo.BreechKind kind = i == 1 ? CannonMountInfo.BreechKind.QUICKFIRING
                        : i == 3 ? CannonMountInfo.BreechKind.SLIDING
                        : i == 5 ? CannonMountInfo.BreechKind.SCREW : CannonMountInfo.BreechKind.UNKNOWN;
                FireAssignment assignment = i == 1 ? FireAssignment.FOLLOW_RIGHT : FireAssignment.byWireId(10 + (i % 4));
                rows.add(new CannonMountInfo(pos, CannonMountInfo.Family.BIG_CANNON, material,
                        2 + i, 1 + i, i % 3, 1, 0, kind, i == 1 || i == 3, assignment, filter,
                        propellantFilter, AimSource.FOLLOW_MOUSE));
            }
        }

        // Encode / decode with a real registry-aware buffer: every field must survive.
        RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), level.registryAccess());
        CannonProxyLayoutPayload original = new CannonProxyLayoutPayload(proxyPos, rows);
        CannonProxyLayoutPayload.STREAM_CODEC.encode(buf, original);
        CannonProxyLayoutPayload decoded = CannonProxyLayoutPayload.STREAM_CODEC.decode(buf);
        if (buf.readableBytes() != 0 || !decoded.proxyPos().equals(proxyPos) || decoded.cannons().size() != 8
                || !decoded.cannons().equals(rows) || !decoded.equals(original)) {
            h.fail("cannon layout payload round-trip mismatch: " + decoded);
            return;
        }
        for (int i = 0; i < rows.size(); i++) {
            CannonMountInfo want = rows.get(i);
            CannonMountInfo got = decoded.cannons().get(i);
            if (!got.mountPos().equals(want.mountPos()) || got.family() != want.family()
                    || !got.materialId().equals(want.materialId()) || got.barrelCount() != want.barrelCount()
                    || got.chamberCount() != want.chamberCount() || got.muzzleCount() != want.muzzleCount()
                    || got.breechCount() != want.breechCount() || got.recoilSpringCount() != want.recoilSpringCount()
                    || got.breechKind() != want.breechKind() || got.autoLoadable() != want.autoLoadable()
                    || got.effectiveAssignment() != want.effectiveAssignment()
                    || got.aimSource() != want.aimSource()
                    || !ItemStack.matches(got.ammoFilter(), want.ammoFilter())
                    || got.ammoFilter().getCount() != want.ammoFilter().getCount()
                    || (want.ammoFilter().isEmpty() != got.ammoFilter().isEmpty())
                    || !ItemStack.matches(got.propellantFilter(), want.propellantFilter())
                    || got.propellantFilter().getCount() != want.propellantFilter().getCount()
                    || (want.propellantFilter().isEmpty() != got.propellantFilter().isEmpty())) {
                h.fail("cannon layout payload field mismatch at row " + i + ": want=" + want + " got=" + got);
                return;
            }
            if (want.ammoFilter().has(DataComponents.CUSTOM_NAME)
                    && !want.ammoFilter().get(DataComponents.CUSTOM_NAME)
                    .equals(got.ammoFilter().get(DataComponents.CUSTOM_NAME))) {
                h.fail("cannon layout payload dropped item components at row " + i);
                return;
            }
            if (want.propellantFilter().has(DataComponents.CUSTOM_NAME)
                    && !want.propellantFilter().get(DataComponents.CUSTOM_NAME)
                    .equals(got.propellantFilter().get(DataComponents.CUSTOM_NAME))) {
                h.fail("cannon layout payload dropped propellant-filter components at row " + i);
                return;
            }
        }
        if (rows.get(4).ammoFilter().getCount() != 1 || !rows.get(4).ammoFilter().has(DataComponents.CUSTOM_NAME)
                || rows.get(5).ammoFilter().getCount() != 1 || !rows.get(5).ammoFilter().has(DataComponents.CUSTOM_NAME)
                || !rows.get(0).ammoFilter().isEmpty() || !rows.get(1).ammoFilter().isEmpty()) {
            h.fail("cannon mount fixtures must normalise filters to single-count copies with components intact");
            return;
        }
        if (!rows.get(0).propellantFilter().isEmpty() || !rows.get(1).propellantFilter().isEmpty()
                || !rows.get(2).propellantFilter().isEmpty()
                || !rows.get(3).propellantFilter().is(cbcItem("powder_charge", 1).getItem())
                || rows.get(3).propellantFilter().getCount() != 1
                || !rows.get(4).propellantFilter().isEmpty()
                || rows.get(5).propellantFilter().getCount() != 1
                || !rows.get(5).propellantFilter().has(DataComponents.CUSTOM_NAME)
                || !rows.get(6).propellantFilter().isEmpty()
                || rows.get(7).propellantFilter().getCount() != 1) {
            h.fail("big-cannon propellant filters must be normalised to single-count copies with components intact: "
                    + rows.stream().map(info -> info.propellantFilter().toString()).toList()
                    + " counts=" + rows.stream().map(info -> info.propellantFilter().getCount()).toList()
                    + " powderMatch=" + rows.get(3).propellantFilter().is(cbcItem("powder_charge", 1).getItem())
                    + " named=" + rows.get(5).propellantFilter().has(DataComponents.CUSTOM_NAME)
                    + " name=" + rows.get(5).propellantFilter().get(DataComponents.CUSTOM_NAME));
            return;
        }

        // Empty list round-trips too.
        RegistryFriendlyByteBuf emptyBuf = new RegistryFriendlyByteBuf(Unpooled.buffer(), level.registryAccess());
        CannonProxyLayoutPayload empty = new CannonProxyLayoutPayload(proxyPos, List.of());
        CannonProxyLayoutPayload.STREAM_CODEC.encode(emptyBuf, empty);
        CannonProxyLayoutPayload decodedEmpty = CannonProxyLayoutPayload.STREAM_CODEC.decode(emptyBuf);
        if (emptyBuf.readableBytes() != 0 || !decodedEmpty.equals(empty) || !decodedEmpty.cannons().isEmpty()
                || !decodedEmpty.proxyPos().equals(proxyPos)) {
            h.fail("empty cannon layout payload did not round-trip");
            return;
        }

        // More than eight entries are truncated on construction and on the wire.
        List<CannonMountInfo> ten = new ArrayList<>(rows);
        ten.add(syntheticAutocannon(new BlockPos(21, 2, 3), FireAssignment.FOLLOW_LEFT));
        ten.add(syntheticBigCannon(new BlockPos(22, 2, 3), FireAssignment.FOLLOW_RIGHT));
        RegistryFriendlyByteBuf cappedBuf = new RegistryFriendlyByteBuf(Unpooled.buffer(), level.registryAccess());
        CannonProxyLayoutPayload capped = new CannonProxyLayoutPayload(proxyPos, ten);
        CannonProxyLayoutPayload.STREAM_CODEC.encode(cappedBuf, capped);
        CannonProxyLayoutPayload decodedCapped = CannonProxyLayoutPayload.STREAM_CODEC.decode(cappedBuf);
        if (capped.cannons().size() != 8 || decodedCapped.cannons().size() != 8
                || !decodedCapped.cannons().equals(rows) || cappedBuf.readableBytes() != 0) {
            h.fail("cannon layout payload must cap the list at eight entries");
            return;
        }
        RegistryFriendlyByteBuf oversizedBuf = new RegistryFriendlyByteBuf(Unpooled.buffer(), level.registryAccess());
        BlockPos.STREAM_CODEC.encode(oversizedBuf, proxyPos);
        oversizedBuf.writeVarInt(9);
        boolean oversizedRejected = false;
        try {
            CannonProxyLayoutPayload.STREAM_CODEC.decode(oversizedBuf);
        } catch (RuntimeException ex) {
            oversizedRejected = true;
        }
        if (!oversizedRejected) {
            h.fail("cannon layout payload decoder accepted a count above eight");
            return;
        }

        // Menu open data: legacy fields unchanged, cannon block appended at the end and consumed completely.
        Player bufPlayer = h.makeMockPlayer(GameType.SURVIVAL);
        RegistryFriendlyByteBuf openBuf = new RegistryFriendlyByteBuf(Unpooled.buffer(), level.registryAccess());
        openBuf.writeLong(proxyPos.asLong());
        WeaponProxyLayoutPayload.writePos(openBuf, handLeft);
        WeaponProxyLayoutPayload.writePos(openBuf, null);
        openBuf.writeInt(1);
        openBuf.writeLong(mountedPos.asLong());
        CannonProxyLayoutPayload.writeCannons(openBuf, rows);
        CombatWalkerWeaponProxyMenu opened = new CombatWalkerWeaponProxyMenu(44, bufPlayer.getInventory(), openBuf);
        if (openBuf.readableBytes() != 0 || !opened.proxyPos().equals(proxyPos)
                || !handLeft.equals(opened.handAt(0)) || opened.handAt(1) != null || opened.mountedCount() != 1
                || !mountedPos.equals(opened.mountedAt(0)) || opened.slots.size() != CombatWalkerWeaponProxyMenu.TOTAL_SLOTS
                || opened.cannonCount() != 8 || opened.totalCannonCount() != 8
                || opened.hiddenCannonCount() != 0 || !opened.cannons().equals(rows)) {
            h.fail("weapon proxy open buffer tail mismatch: remaining=" + openBuf.readableBytes()
                    + " cannons=" + opened.cannonCount());
            return;
        }
        for (int i = 0; i < CombatWalkerWeaponProxyMenu.MAX_CANNONS; i++) {
            if (!opened.slots.get(CombatWalkerWeaponProxyMenu.CANNON_SLOT_START + i).isActive()) {
                h.fail("decoded cannon ghost slot " + i + " must be active immediately on the unified page");
                return;
            }
            if (opened.slots.get(CombatWalkerWeaponProxyMenu.CANNON_PROPELLANT_SLOT_START + i).isActive() != (i % 2 == 1)) {
                h.fail("decoded propellant ghost slot " + i + " must be active only for big cannons");
                return;
            }
        }
        // Unified column viewport: hands, mounted filters and cannon filters are
        // all client-relocatable. Visible filters share one right-hand column,
        // hidden rows sit at the sentinel, and every replacement keeps its
        // absolute slot index and original container.
        int hidden = CombatWalkerWeaponProxyMenu.HIDDEN_SLOT_COORD;
        int[] handWeaponYs = {55, hidden};
        int[] handFilterYs = {55, hidden};
        int[] mountedYs = new int[CombatWalkerWeaponProxyMenu.MAX_MOUNTED_WEAPONS];
        int[] cannonYs = new int[CombatWalkerWeaponProxyMenu.MAX_CANNONS];
        int[] cannonPropellantYs = new int[CombatWalkerWeaponProxyMenu.MAX_CANNONS];
        java.util.Arrays.fill(mountedYs, hidden);
        java.util.Arrays.fill(cannonYs, hidden);
        java.util.Arrays.fill(cannonPropellantYs, hidden);
        mountedYs[0] = 88;
        cannonYs[0] = 120;
        cannonYs[1] = 150;
        cannonPropellantYs[1] = 150;
        Slot handWeaponBefore = opened.slots.get(0);
        Slot handFilterBefore = opened.slots.get(1);
        Slot missingHandBefore = opened.slots.get(2);
        Slot mountedBefore = opened.slots.get(CombatWalkerWeaponProxyMenu.MOUNTED_SLOT_START);
        Slot cannonBefore = opened.slots.get(CombatWalkerWeaponProxyMenu.CANNON_SLOT_START);
        Slot propellantBefore = opened.slots.get(CombatWalkerWeaponProxyMenu.CANNON_PROPELLANT_SLOT_START + 1);
        opened.layoutClientSlots(handWeaponYs, handFilterYs, mountedYs, cannonYs, cannonPropellantYs);
        Slot handWeapon = opened.slots.get(0);
        Slot handFilter = opened.slots.get(1);
        Slot missingHand = opened.slots.get(2);
        Slot mounted = opened.slots.get(CombatWalkerWeaponProxyMenu.MOUNTED_SLOT_START);
        Slot cannon = opened.slots.get(CombatWalkerWeaponProxyMenu.CANNON_SLOT_START);
        Slot secondCannon = opened.slots.get(CombatWalkerWeaponProxyMenu.CANNON_SLOT_START + 1);
        Slot hiddenCannon = opened.slots.get(CombatWalkerWeaponProxyMenu.CANNON_SLOT_START + 2);
        Slot autoPropellant = opened.slots.get(CombatWalkerWeaponProxyMenu.CANNON_PROPELLANT_SLOT_START);
        Slot propellant = opened.slots.get(CombatWalkerWeaponProxyMenu.CANNON_PROPELLANT_SLOT_START + 1);
        Slot hiddenPropellant = opened.slots.get(CombatWalkerWeaponProxyMenu.CANNON_PROPELLANT_SLOT_START + 2);
        if (handWeapon == handWeaponBefore || handFilter == handFilterBefore || missingHand == missingHandBefore
                || mounted == mountedBefore || cannon == cannonBefore
                || propellant == propellantBefore
                || handWeapon.index != 0 || handWeapon.container != handWeaponBefore.container
                || handFilter.index != 1 || handFilter.container != handFilterBefore.container
                || missingHand.index != 2 || missingHand.container != missingHandBefore.container
                || mounted.index != CombatWalkerWeaponProxyMenu.MOUNTED_SLOT_START
                || mounted.container != mountedBefore.container
                || cannon.index != CombatWalkerWeaponProxyMenu.CANNON_SLOT_START
                || cannon.container != cannonBefore.container
                || propellant.index != CombatWalkerWeaponProxyMenu.CANNON_PROPELLANT_SLOT_START + 1
                || propellant.container != propellantBefore.container) {
            h.fail("unified column layout replaced a slot with a different index or container");
            return;
        }
        if (handWeapon.x != CombatWalkerWeaponProxyMenu.WEAPON_SLOT_X || handWeapon.y != 55
                || handFilter.x != CombatWalkerWeaponProxyMenu.CANNON_AMMO_SLOT_X || handFilter.y != 55
                || missingHand.x != hidden || missingHand.y != hidden
                || mounted.x != CombatWalkerWeaponProxyMenu.CANNON_AMMO_SLOT_X || mounted.y != 88
                || cannon.x != CombatWalkerWeaponProxyMenu.CANNON_AMMO_SLOT_X || cannon.y != 120
                || secondCannon.x != CombatWalkerWeaponProxyMenu.CANNON_AMMO_SLOT_X || secondCannon.y != 150
                || hiddenCannon.x != hidden || hiddenCannon.y != hidden
                || propellant.x != CombatWalkerWeaponProxyMenu.CANNON_PROPELLANT_SLOT_X || propellant.y != 150
                || autoPropellant.x != hidden || autoPropellant.y != hidden
                || hiddenPropellant.x != hidden || hiddenPropellant.y != hidden
                || !handWeapon.isActive() || !mounted.isActive() || !cannon.isActive() || !secondCannon.isActive()
                || !hiddenCannon.isActive() || !propellant.isActive() || autoPropellant.isActive()
                || hiddenPropellant.isActive()) {
            h.fail("unified column viewport geometry or activity mismatch");
            return;
        }

        // Legacy WeaponProxyLayoutPayload stays byte-compatible.
        WeaponProxyLayoutPayload legacy = new WeaponProxyLayoutPayload(proxyPos, handLeft, null, List.of(mountedPos));
        io.netty.buffer.ByteBuf legacyBuf = Unpooled.buffer();
        WeaponProxyLayoutPayload.STREAM_CODEC.encode(legacyBuf, legacy);
        if (!legacy.equals(WeaponProxyLayoutPayload.STREAM_CODEC.decode(legacyBuf)) || legacyBuf.readableBytes() != 0) {
            h.fail("legacy WeaponProxyLayoutPayload round-trip regressed");
            return;
        }
        h.succeed();
    }

    /**
     * S3 broadcast fan-out: a new cannon layout reaches every viewer whose open
     * menu is bound to the same proxy, updates all their cached lists, and
     * never touches a viewer showing another proxy; the client-side apply
     * accepts only payloads matching the open menu's proxy.
     */
    @GameTest(template = "chair_test", batch = "weapon_proxy")
    public static void cannonProxyLayoutBroadcastsToSameProxyMenus(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos proxyA = h.absolutePos(new BlockPos(1, 1, 1));
        BlockPos proxyB = h.absolutePos(new BlockPos(3, 1, 3));
        level.setBlockAndUpdate(proxyA, ModRegistry.COMBAT_WALKER_WEAPON_PROXY.get().defaultBlockState());
        level.setBlockAndUpdate(proxyB, ModRegistry.COMBAT_WALKER_WEAPON_PROXY.get().defaultBlockState());
        TestWalkerCore coreA = newWalkerCore(level, proxyA);
        TestWalkerCore coreB = newWalkerCore(level, proxyB);
        WalkerWeaponState stateA = ((CombatWalkerAccess) coreA).getOrCreateWeaponState();
        WalkerWeaponState stateB = ((CombatWalkerAccess) coreB).getOrCreateWeaponState();
        BlockPos autoMount = h.absolutePos(new BlockPos(2, 2, 2));
        BlockPos bigMount = h.absolutePos(new BlockPos(2, 2, 3));
        List<CannonMountInfo> initialA = List.of(syntheticAutocannon(autoMount, FireAssignment.FOLLOW_LEFT));
        List<CannonMountInfo> initialB = List.of(syntheticBigCannon(bigMount, FireAssignment.FOLLOW_LEFT));
        Player p1 = h.makeMockPlayer(GameType.SURVIVAL);
        Player p2 = h.makeMockPlayer(GameType.SURVIVAL);
        Player p3 = h.makeMockPlayer(GameType.SURVIVAL);
        CombatWalkerWeaponProxyMenu menuA1 = new CombatWalkerWeaponProxyMenu(51, p1.getInventory(), proxyA,
                null, null, List.of(), initialA, coreA, stateA);
        CombatWalkerWeaponProxyMenu menuA2 = new CombatWalkerWeaponProxyMenu(52, p2.getInventory(), proxyA,
                null, null, List.of(), initialA, coreA, stateA);
        CombatWalkerWeaponProxyMenu menuB = new CombatWalkerWeaponProxyMenu(53, p3.getInventory(), proxyB,
                null, null, List.of(), initialB, coreB, stateB);
        p1.containerMenu = menuA1;
        p2.containerMenu = menuA2;
        p3.containerMenu = menuB;

        // A click on one menu updates its own cache and the walker state even without a network connection.
        if (!menuA1.clickMenuButton(p1, CombatWalkerWeaponProxyMenu.BUTTON_CYCLE_FORWARD_BASE)
                || stateA.cannonAssignment(autoMount) != FireAssignment.FOLLOW_RIGHT
                || menuA1.cannonAt(0).effectiveAssignment() != FireAssignment.FOLLOW_RIGHT
                || stateA.cannonConfigRevision() != 1L || stateB.cannonConfigRevision() != 0L
                || !menuB.cannons().equals(initialB)) {
            h.fail("cannon binding click did not update the origin menu/state cleanly");
            return;
        }

        // Ten discovered mounts: eight are published, the rest only count towards the "more" hint.
        List<CannonMountInfo> many = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            BlockPos pos = h.absolutePos(new BlockPos(i % 3, 2 + i / 3, 2));
            many.add(i % 2 == 0 ? syntheticAutocannon(pos, FireAssignment.FOLLOW_LEFT)
                    : syntheticBigCannon(pos, FireAssignment.FOLLOW_RIGHT));
        }
        List<CannonMountInfo> expectedShown = List.copyOf(many.subList(0, 8));
        List<Player> viewers = List.of(p1, p2, p3);
        List<Player> deliveredTo = new ArrayList<>();
        List<CannonProxyLayoutPayload> delivered = new ArrayList<>();
        CombatWalkerWeaponProxyMenu.broadcastCannonLayout(viewers, stateA, proxyA, many, many.size(), menuA1,
                (viewer, payload) -> {
                    deliveredTo.add(viewer);
                    delivered.add(payload);
                });
        if (deliveredTo.size() != 2 || deliveredTo.get(0) != p1 || deliveredTo.get(1) != p2 || delivered.size() != 2) {
            h.fail("cannon layout fan-out must reach exactly the two viewers of proxy A: " + deliveredTo.size());
            return;
        }
        for (CannonProxyLayoutPayload payload : delivered) {
            if (!payload.proxyPos().equals(proxyA) || payload.cannons().size() != 8
                    || !payload.cannons().equals(expectedShown)
                    || payload.type() != CannonProxyLayoutPayload.TYPE) {
                h.fail("broadcast cannon payload content mismatch: proxy=" + payload.proxyPos()
                        + " rows=" + payload.cannons().size());
                return;
            }
        }
        if (!menuA1.cannons().equals(expectedShown) || !menuA2.cannons().equals(expectedShown)
                || menuA1.totalCannonCount() != 10 || menuA2.totalCannonCount() != 10
                || menuA1.hiddenCannonCount() != 2 || menuA2.hiddenCannonCount() != 2) {
            h.fail("same-proxy menus were not updated by the broadcast: A1 rows=" + menuA1.cannonCount()
                    + " total=" + menuA1.totalCannonCount() + " A2 rows=" + menuA2.cannonCount()
                    + " total=" + menuA2.totalCannonCount());
            return;
        }
        if (!menuB.cannons().equals(initialB) || menuB.totalCannonCount() != 1 || stateB.cannonConfigRevision() != 0L) {
            h.fail("a menu bound to another proxy was modified by the broadcast");
            return;
        }

        // Client apply gating: only the menu showing the payload's proxy accepts the list.
        List<CannonMountInfo> replacement = List.of(syntheticAutocannon(autoMount, FireAssignment.AUTONOMOUS_2),
                syntheticBigCannon(bigMount, FireAssignment.AUTONOMOUS_3));
        if (CombatWalkerWeaponProxyMenu.acceptCannonLayout(p3, proxyA, replacement)
                || !menuB.cannons().equals(initialB)
                || CombatWalkerWeaponProxyMenu.acceptCannonLayout(null, proxyA, replacement)) {
            h.fail("cannon layout payload applied to a menu opened for another proxy");
            return;
        }
        if (!CombatWalkerWeaponProxyMenu.acceptCannonLayout(p2, proxyA, delivered.get(0).cannons())
                || !menuA2.cannons().equals(expectedShown) || menuA2.hiddenCannonCount() != 2) {
            h.fail("cannon layout payload was not applied to the matching open menu");
            return;
        }
        p2.containerMenu = p2.inventoryMenu;
        if (CombatWalkerWeaponProxyMenu.acceptCannonLayout(p2, proxyA, replacement)) {
            h.fail("cannon layout payload applied while a non-proxy menu was open");
            return;
        }
        p2.containerMenu = menuA2;

        // Cycling continues from the published effective binding: row 0 is an autocannon at FOLLOW_LEFT.
        if (!menuA1.clickMenuButton(p1, CombatWalkerWeaponProxyMenu.BUTTON_CYCLE_FORWARD_BASE)
                || stateA.cannonAssignment(expectedShown.get(0).mountPos()) != FireAssignment.FOLLOW_RIGHT
                || menuA1.cannonAt(0).effectiveAssignment() != FireAssignment.FOLLOW_RIGHT
                || menuA1.totalCannonCount() != 10) {
            h.fail("cycling after a broadcast did not start from the published binding");
            return;
        }
        h.succeed();
    }
}
