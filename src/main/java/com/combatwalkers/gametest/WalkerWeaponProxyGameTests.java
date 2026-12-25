package com.combatwalkers.gametest;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.content.CombatWalkerAccess;
import com.combatwalkers.content.CombatWalkerState;
import com.combatwalkers.content.CombatWalkerWeaponProxyBlockEntity;
import com.combatwalkers.content.CombatWalkerWeaponProxyItem;
import com.combatwalkers.content.CombatWalkerWeaponProxyMenu;
import com.combatwalkers.content.WalkerHandBlock;
import com.combatwalkers.content.WalkerHandBlockEntity;
import com.combatwalkers.content.WalkerFirearm;
import com.combatwalkers.content.WalkerWeaponCombat;
import com.combatwalkers.content.WalkerWeaponRules;
import com.combatwalkers.content.WalkerWeaponState;
import com.combatwalkers.content.WalkerWeaponSystem;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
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
                || menu.slots.size() != CombatWalkerWeaponProxyMenu.PLAYER_SLOT_START + 36) {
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
}
