package com.combatwalkers.gametest;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.armament.compat.createbigcannons.CbcCannonHeadClassifier;
import com.combatwalkers.armament.compat.createbigcannons.CbcCannonMountStation;
import com.combatwalkers.armament.compat.createbigcannons.CbcFireControlMount;
import com.combatwalkers.armament.compat.createbigcannons.CbcMountProxyBlockEntity;
import com.combatwalkers.armament.compat.createbigcannons.CbcOrdnanceSupply;
import com.combatwalkers.armament.compat.createbigcannons.CbcShellRecovery;
import com.combatwalkers.armament.contract.StationId;
import com.combatwalkers.armament.contract.TriggerGroup;
import com.combatwalkers.armament.runtime.ArmamentCoordinator;
import com.combatwalkers.content.CombatWalkerAccess;
import com.combatwalkers.content.CombatWalkerWeaponProxyBlockEntity;
import com.combatwalkers.content.FireAssignment;
import com.combatwalkers.content.WalkerWeaponState;
import com.combatwalkers.content.WalkerWeaponSystem;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import dev.letitwalk.demo.DemoWalkers;
import dev.letitwalk.walker.WalkerAssembler;
import dev.letitwalk.walker.WalkerTracker;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.companion.math.BoundingBox3d;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import rbasamoyai.createbigcannons.cannon_control.cannon_mount.CannonMountBlock;
import rbasamoyai.createbigcannons.cannon_control.cannon_mount.CannonMountBlockEntity;
import rbasamoyai.createbigcannons.cannon_control.contraption.MountedAutocannonContraption;
import rbasamoyai.createbigcannons.cannon_control.contraption.PitchOrientedContraptionEntity;
import rbasamoyai.createbigcannons.cannons.autocannon.AutocannonBarrelBlock;
import rbasamoyai.createbigcannons.cannons.autocannon.AutocannonBlock;
import rbasamoyai.createbigcannons.cannons.autocannon.breech.AbstractAutocannonBreechBlockEntity;
import rbasamoyai.createbigcannons.cannons.autocannon.breech.AutocannonBreechBlock;
import rbasamoyai.createbigcannons.munitions.autocannon.AutocannonAmmoItem;
import rbasamoyai.createbigcannons.munitions.autocannon.AutocannonCartridgeItem;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * S5 ordnance tests against a real assembled Sable walker hull, a real CBC
 * cast-iron autocannon on a real cannon mount, a real weapon proxy block and
 * real adjacent chests. The walker is driven through the production
 * {@link ArmamentCoordinator} and the station tick; the mount tick and the
 * contraption entity tick are stepped synchronously per simulated tick (as in
 * MountedCannonSableGameTests) so Let It Walk's deferred hull rescan cannot
 * relocate the freshly installed test rig between natural ticks.
 *
 * <p>The two tests cover the S5 acceptance accounting: native queue supply and
 * consumption from adjacent containers, per-tick cap, filter/component rules,
 * full-queue and occupied-magazine refusal without deducting the source,
 * real-shot shell recovery into containers (roomy, partially full, full, no
 * containers, no proxy) with chest gain + dropped casings equal to fired
 * rounds, and sink cleanup on station detach with the native CBC drop intact.</p>
 */
@GameTestHolder(ModRegistry.MOD_ID)
@PrefixGameTestTemplate(false)
public final class CbcCannonOrdnanceGameTests {
    private static final String CBC = "createbigcannons";

    private CbcCannonOrdnanceGameTests() {
    }

    /** Everything discovered/installed inside one real walker hull for an ordnance scenario. */
    private record OrdnanceRig(SubLevel hull, WalkerCoreBlockEntity core, CombatWalkerAccess access,
                               WalkerWeaponState weapon, CannonMountBlockEntity mount, CbcFireControlMount control,
                               MountedAutocannonContraption auto, AbstractAutocannonBreechBlockEntity breech,
                               CbcCannonHeadClassifier.Head head, BlockPos mountPos, BlockPos proxyPos,
                               List<BlockPos> chestPositions, Vec3 target) {
        @Nullable
        ChestBlockEntity chest(ServerLevel level, int index) {
            if (index < 0 || index >= chestPositions.size()) {
                return null;
            }
            return level.getBlockEntity(chestPositions.get(index)) instanceof ChestBlockEntity chest ? chest : null;
        }
    }

    // ------------------------------------------------------------------
    // Test 1: supply, filters and native target refusals
    // ------------------------------------------------------------------

    @GameTest(template = "walker_arena", timeoutTicks = 700, batch = "cbc_ordnance")
    public static void realAutocannonFeedsOnlyWhenAuthorizedAlignedAndFilterMatches(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos pad = giantPad(level, 99);
        BlockPos placedCore = DemoWalkers.place(level, pad.above(), Direction.SOUTH,
                DemoWalkers.Type.BUILT_GIANT, pad.getY() + 1);
        Component assembled = WalkerAssembler.assemble(level, placedCore);
        if (assembled == null || assembled.getString().toLowerCase(Locale.ROOT).contains("could not")
                || assembled.getString().toLowerCase(Locale.ROOT).contains("need")) {
            h.fail("walker assembly for CBC ordnance supply test failed: " + assembled);
            return;
        }
        h.startSequence().thenExecuteFor(80, () -> {
        }).thenExecute(() -> runSupplyScenario(h, level, pad));
    }

    private static void runSupplyScenario(GameTestHelper h, ServerLevel level, BlockPos pad) {
        OrdnanceRig rig = prepareRig(h, level, pad);
        if (rig == null) {
            return;
        }
        WalkerCoreBlockEntity core = rig.core();
        CombatWalkerAccess access = rig.access();
        WalkerWeaponState weapon = rig.weapon();
        CannonMountBlockEntity mount = rig.mount();
        CbcFireControlMount control = rig.control();
        MountedAutocannonContraption auto = rig.auto();
        AbstractAutocannonBreechBlockEntity breech = rig.breech();
        BlockPos mountPos = rig.mountPos();
        BlockPos proxyPos = rig.proxyPos();
        Vec3 target = rig.target();
        Item cartridgeItem = cbcItem("autocannon_cartridge");
        Item spentItem = cbcItem("empty_autocannon_cartridge");
        ChestBlockEntity chestA = rig.chest(level, 0);
        ChestBlockEntity chestB = rig.chest(level, 1);
        if (chestA == null) {
            h.fail("adjacent chest A missing for the supply scenario");
            return;
        }
        int heldMask = TriggerGroup.PRIMARY.bit();

        // ---- resolveSupplyProxy: an off-walker preferred proxy is rejected and the hull proxy is written back.
        BlockPos outsideProxyPos = pad.offset(0, 1, 130);
        level.setBlock(outsideProxyPos, ModRegistry.COMBAT_WALKER_WEAPON_PROXY.get().defaultBlockState(), 3);
        if (hullContains(level, rig.hull(), outsideProxyPos)
                || !(level.getBlockEntity(outsideProxyPos) instanceof CombatWalkerWeaponProxyBlockEntity)) {
            h.fail("outside proxy probe was not a live off-walker proxy at " + outsideProxyPos);
            return;
        }
        weapon.setProxyPos(outsideProxyPos);
        CbcOrdnanceSupply.invalidate(weapon);
        BlockPos resolved = WalkerWeaponSystem.resolveSupplyProxy(level, core, weapon);
        if (!proxyPos.equals(resolved) || !proxyPos.equals(weapon.proxyPos())) {
            h.fail("resolveSupplyProxy must reject an off-walker preferred proxy and write the hull fallback back:"
                    + " resolved=" + resolved + " pointer=" + weapon.proxyPos() + " expected=" + proxyPos);
            return;
        }
        if (!proxyPos.equals(CbcOrdnanceSupply.supplyProxy(level, core, weapon))) {
            h.fail("cached supply proxy does not match the resolved hull proxy");
            return;
        }

        // ---- Phase 0: aiming without a held trigger neither feeds nor fires.
        clearChest(chestA);
        if (chestB != null) {
            clearChest(chestB);
        }
        chestA.setItem(0, cartridges(12));
        chestA.setChanged();
        weapon.setCannonAmmoFilter(mountPos, ItemStack.EMPTY);
        for (int i = 0; i < 6; i++) {
            tickOnce(level, core, access, mount, target, 0);
        }
        if (queued(auto) != 0 || countItem(chestA, cartridgeItem) != 12
                || spentDrops(level, mountPos, spentItem) != 0 || control.cbw$shellSink() != null) {
            h.fail("aiming without a held trigger must not feed or fire: queue=" + queued(auto)
                    + " chest=" + countItem(chestA, cartridgeItem) + " sink=" + control.cbw$shellSink());
            return;
        }

        // ---- Phase 1: held trigger feeds the native queue from the adjacent chest and every casing is stored.
        clearChest(chestA);
        chestA.setItem(0, cartridges(16));
        chestA.setItem(7, cartridges(16));
        chestA.setChanged();
        discardSpentDrops(level, mountPos, spentItem);
        int startRounds = 32;
        for (int i = 0; i < 30; i++) {
            tickOnce(level, core, access, mount, target, heldMask);
        }
        int queuedAfterFeed = queued(auto);
        int chestRoundsAfter = countItem(chestA, cartridgeItem)
                + (chestB == null ? 0 : countItem(chestB, cartridgeItem));
        int consumed = startRounds - chestRoundsAfter - queuedAfterFeed;
        int storedShells = countItem(chestA, spentItem) + (chestB == null ? 0 : countItem(chestB, spentItem));
        int droppedShells = spentDrops(level, mountPos, spentItem);
        if (consumed < 3 || queuedAfterFeed < 1
                || queuedAfterFeed > CbcOrdnanceSupply.MAX_AUTOCANNON_ROUNDS_PER_TICK) {
            h.fail("real hull autocannon did not feed from the adjacent chest and fire: consumed=" + consumed
                    + " queued=" + queuedAfterFeed + " chestRounds=" + chestRoundsAfter);
            return;
        }
        if (!control.cbw$isFireControlTakeover() || control.cbw$shellSink() != null) {
            h.fail("station must keep takeover and clear its shell sink after firing: takeover="
                    + control.cbw$isFireControlTakeover() + " sink=" + control.cbw$shellSink());
            return;
        }
        if (storedShells != consumed || droppedShells != 0 || countItem(chestA, spentItem) != consumed) {
            h.fail("the roomy adjacent chest must receive every spent casing: consumed=" + consumed
                    + " stored=" + storedShells + " chestA=" + countItem(chestA, spentItem)
                    + " dropped=" + droppedShells);
            return;
        }
        if (chestB != null && countItem(chestB, spentItem) != 0) {
            h.fail("the first container in direction order must be filled before later ones: chestB received "
                    + countItem(chestB, spentItem));
            return;
        }

        // ---- Release: no feeding/firing; CBC's already loaded queue is kept as native state.
        int queuedBeforeRelease = queued(auto);
        int roundsBeforeRelease = countItem(chestA, cartridgeItem)
                + (chestB == null ? 0 : countItem(chestB, cartridgeItem));
        int shellsBeforeRelease = countItem(chestA, spentItem) + (chestB == null ? 0 : countItem(chestB, spentItem));
        for (int i = 0; i < 10; i++) {
            tickOnce(level, core, access, mount, target, 0);
        }
        if (queued(auto) != queuedBeforeRelease || queuedBeforeRelease < 1
                || countItem(chestA, cartridgeItem)
                + (chestB == null ? 0 : countItem(chestB, cartridgeItem)) != roundsBeforeRelease
                || countItem(chestA, spentItem)
                + (chestB == null ? 0 : countItem(chestB, spentItem)) != shellsBeforeRelease
                || spentDrops(level, mountPos, spentItem) != 0 || control.cbw$shellSink() != null) {
            h.fail("releasing the trigger must stop logistics while retaining CBC's loaded rounds: queue "
                    + queuedBeforeRelease + " -> " + queued(auto) + " chestRounds="
                    + countItem(chestA, cartridgeItem) + " shells=" + countItem(chestA, spentItem));
            return;
        }

        // ---- Phase 2a: empty filter accepts only autocannon ammo; wrong items are never deducted.
        clearChest(chestA);
        if (chestB != null) {
            clearChest(chestB);
        }
        discardSpentDrops(level, mountPos, spentItem);
        breech.getInputBuffer().clear();
        breech.setMagazine(ItemStack.EMPTY);
        weapon.setCannonAmmoFilter(mountPos, ItemStack.EMPTY);
        for (int i = 0; i < 8; i++) {
            tickOnce(level, core, access, mount, target, 0); // drain the native firing cooldown
        }
        Item bigCartridge = cbcItem("big_cartridge");
        Item apRound = cbcItem("ap_autocannon_round");
        chestA.setItem(0, new ItemStack(bigCartridge, 8));
        chestA.setItem(1, new ItemStack(Items.STICK, 8));
        chestA.setItem(2, new ItemStack(apRound, 8));
        chestA.setItem(3, new ItemStack(spentItem, 8));
        chestA.setChanged();
        for (int i = 0; i < 12; i++) {
            tickOnce(level, core, access, mount, target, heldMask);
        }
        if (queued(auto) != 0 || countItem(chestA, bigCartridge) != 8 || countItem(chestA, Items.STICK) != 8
                || countItem(chestA, apRound) != 8 || countItem(chestA, spentItem) != 8
                || spentDrops(level, mountPos, spentItem) != 0 || control.cbw$shellSink() != null) {
            h.fail("the empty filter must reject non-ammunition items without deducting them: queue=" + queued(auto)
                    + " bigCartridge=" + countItem(chestA, bigCartridge)
                    + " sticks=" + countItem(chestA, Items.STICK) + " apRounds=" + countItem(chestA, apRound)
                    + " shells=" + countItem(chestA, spentItem)
                    + " drops=" + spentDrops(level, mountPos, spentItem));
            return;
        }

        // ---- Phase 2b: a non-empty filter naming another ammunition item rejects autocannon cartridges.
        clearChest(chestA);
        chestA.setItem(0, cartridges(8));
        chestA.setChanged();
        weapon.setCannonAmmoFilter(mountPos, new ItemStack(cbcItem("machine_gun_round"), 1));
        for (int i = 0; i < 12; i++) {
            tickOnce(level, core, access, mount, target, heldMask);
        }
        if (queued(auto) != 0 || countItem(chestA, cartridgeItem) != 8
                || !weapon.cannonAmmoFilter(mountPos).is(cbcItem("machine_gun_round"))) {
            h.fail("a machine-gun-round filter must not accept autocannon cartridges: queue=" + queued(auto)
                    + " chest=" + countItem(chestA, cartridgeItem));
            return;
        }

        // ---- Phase 2c: a tracer-component cartridge filter differs from plain cartridges.
        ItemStack tracer = tracerCartridge();
        if (!(tracer.getItem() instanceof AutocannonAmmoItem tracerRound) || !tracerRound.isTracer(tracer)) {
            h.fail("tracer cartridge fixture was not built with tracer components");
            return;
        }
        clearChest(chestA);
        chestA.setItem(0, cartridges(8));
        chestA.setChanged();
        weapon.setCannonAmmoFilter(mountPos, tracer);
        for (int i = 0; i < 12; i++) {
            tickOnce(level, core, access, mount, target, heldMask);
        }
        if (queued(auto) != 0 || countItem(chestA, cartridgeItem) != 8
                || spentDrops(level, mountPos, spentItem) != 0) {
            h.fail("a tracer-component filter must not accept plain cartridges: queue=" + queued(auto)
                    + " chest=" + countItem(chestA, cartridgeItem));
            return;
        }

        // ---- Phase 2d: matching tracer rounds are supplied and fired; plain cartridges stay untouched.
        chestA.setItem(5, tracer.copyWithCount(4));
        chestA.setChanged();
        for (int i = 0; i < 16; i++) {
            tickOnce(level, core, access, mount, target, heldMask);
        }
        int tracerLeft = countMatching(chestA, tracer);
        int queuedTracer = 0;
        boolean onlyTracerQueued = true;
        for (ItemStack stack : breech.getInputBuffer()) {
            if (stack.getItem() instanceof AutocannonAmmoItem round && round.isTracer(stack)) {
                queuedTracer += stack.getCount();
            } else {
                onlyTracerQueued = false;
            }
        }
        int consumedTracer = 4 - tracerLeft - queuedTracer;
        int storedFromTracer = countItem(chestA, spentItem);
        int droppedFromTracer = spentDrops(level, mountPos, spentItem);
        if (countItem(chestA, cartridgeItem) != 8 || !onlyTracerQueued || consumedTracer < 3
                || tracerLeft + queuedTracer + consumedTracer != 4
                || storedFromTracer + droppedFromTracer != consumedTracer || droppedFromTracer != 0) {
            h.fail("exact-component tracer filter feeding mismatch: plain=" + countItem(chestA, cartridgeItem)
                    + " tracerLeft=" + tracerLeft + " queuedTracer=" + queuedTracer
                    + " consumed=" + consumedTracer + " stored=" + storedFromTracer
                    + " dropped=" + droppedFromTracer + " onlyTracerQueued=" + onlyTracerQueued);
            return;
        }

        // ---- Phase 3: native target limits. Direct supply calls against a full queue and an occupied magazine.
        clearChest(chestA);
        if (chestB != null) {
            clearChest(chestB);
        }
        discardSpentDrops(level, mountPos, spentItem);
        breech.getInputBuffer().clear();
        breech.setMagazine(ItemStack.EMPTY);
        weapon.setCannonAmmoFilter(mountPos, ItemStack.EMPTY);
        for (int i = 0; i < 8; i++) {
            tickOnce(level, core, access, mount, target, 0);
        }

        // 3a: at most five rounds are delivered per call/tick, and exactly those are deducted.
        chestA.setItem(0, cartridges(20));
        chestA.setChanged();
        int supplied = CbcOrdnanceSupply.ensureForShot(level, core, weapon, mountPos, auto, rig.head());
        if (supplied != CbcOrdnanceSupply.MAX_AUTOCANNON_ROUNDS_PER_TICK || queued(auto) != 5
                || countItem(chestA, cartridgeItem) != 15) {
            h.fail("one ensureForShot call must deliver at most five rounds into the native queue: supplied="
                    + supplied + " queued=" + queued(auto) + " chest=" + countItem(chestA, cartridgeItem));
            return;
        }

        // 3b: a full native queue refuses supply without deducting the source.
        chestA.setItem(0, cartridges(8));
        chestA.setChanged();
        int suppliedFull = CbcOrdnanceSupply.ensureForShot(level, core, weapon, mountPos, auto, rig.head());
        if (suppliedFull != 0 || queued(auto) != 5 || countItem(chestA, cartridgeItem) != 8) {
            h.fail("a full native autocannon queue must reject supply without deducting the chest: supplied="
                    + suppliedFull + " queued=" + queued(auto) + " chest=" + countItem(chestA, cartridgeItem));
            return;
        }

        // 3c: an installed magazine blocks native queue insertion; the source stays untouched.
        breech.getInputBuffer().clear();
        breech.setMagazine(cartridges(1));
        int suppliedMagazine = CbcOrdnanceSupply.ensureForShot(level, core, weapon, mountPos, auto, rig.head());
        int queuedWithMagazine = queued(auto);
        breech.setMagazine(ItemStack.EMPTY);
        if (suppliedMagazine != 0 || queuedWithMagazine != 0 || countItem(chestA, cartridgeItem) != 8) {
            h.fail("an occupied CBC magazine must reject native queue supply without deducting the chest: supplied="
                    + suppliedMagazine + " queued=" + queuedWithMagazine + " chest="
                    + countItem(chestA, cartridgeItem));
            return;
        }
        breech.getInputBuffer().clear();
        if (!control.cbw$isFireControlTakeover() || control.cbw$shellSink() != null) {
            h.fail("supply checks must not disturb station takeover or leave a shell sink armed");
            return;
        }
        h.succeed();
    }

    // ------------------------------------------------------------------
    // Test 2: shell recovery remainder conservation across container states
    // ------------------------------------------------------------------

    @GameTest(template = "walker_arena", timeoutTicks = 700, batch = "cbc_ordnance")
    public static void realAutocannonShellRecoveryConservesRemainderAcrossContainerStates(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos pad = giantPad(level, 100);
        BlockPos placedCore = DemoWalkers.place(level, pad.above(), Direction.SOUTH,
                DemoWalkers.Type.BUILT_GIANT, pad.getY() + 1);
        Component assembled = WalkerAssembler.assemble(level, placedCore);
        if (assembled == null || assembled.getString().toLowerCase(Locale.ROOT).contains("could not")
                || assembled.getString().toLowerCase(Locale.ROOT).contains("need")) {
            h.fail("walker assembly for CBC shell recovery test failed: " + assembled);
            return;
        }
        h.startSequence().thenExecuteFor(80, () -> {
        }).thenExecute(() -> runShellRecoveryScenario(h, level, pad));
    }

    private static void runShellRecoveryScenario(GameTestHelper h, ServerLevel level, BlockPos pad) {
        OrdnanceRig rig = prepareRig(h, level, pad);
        if (rig == null) {
            return;
        }
        WalkerCoreBlockEntity core = rig.core();
        CombatWalkerAccess access = rig.access();
        WalkerWeaponState weapon = rig.weapon();
        CannonMountBlockEntity mount = rig.mount();
        CbcFireControlMount control = rig.control();
        MountedAutocannonContraption auto = rig.auto();
        AbstractAutocannonBreechBlockEntity breech = rig.breech();
        BlockPos mountPos = rig.mountPos();
        BlockPos proxyPos = rig.proxyPos();
        Vec3 target = rig.target();
        Item spentItem = cbcItem("empty_autocannon_cartridge");
        ChestBlockEntity chestA = rig.chest(level, 0);
        ChestBlockEntity chestB = rig.chest(level, 1);
        if (chestA == null) {
            h.fail("adjacent chest A missing for the shell recovery scenario");
            return;
        }
        weapon.setProxyPos(proxyPos);
        weapon.setCannonAmmoFilter(mountPos, ItemStack.EMPTY);
        CbcOrdnanceSupply.invalidate(weapon);
        if (!proxyPos.equals(CbcOrdnanceSupply.supplyProxy(level, core, weapon))) {
            h.fail("hull proxy did not resolve for the shell recovery scenario");
            return;
        }
        int heldMask = TriggerGroup.PRIMARY.bit();

        // ---- Phase A: partially filled container (room for four casings), every other slot full.
        resetForShellPhase(level, core, access, mount, target, breech, spentItem);
        clearChest(chestA);
        if (chestB != null) {
            clearChest(chestB);
        }
        int room = 4;
        chestA.setItem(0, new ItemStack(spentItem, 64 - room));
        for (int slot = 1; slot < chestA.getContainerSize(); slot++) {
            chestA.setItem(slot, new ItemStack(Items.COBBLESTONE, 64));
        }
        chestA.setChanged();
        if (chestB != null) {
            for (int slot = 0; slot < chestB.getContainerSize(); slot++) {
                chestB.setItem(slot, new ItemStack(Items.COBBLESTONE, 64));
            }
            chestB.setChanged();
        }
        // No room for live rounds anywhere, so supply cannot contribute; load CBC's native queue directly.
        ItemStack preloadA = auto.insertItemIntoCannon(cartridges(5), false);
        if (!preloadA.isEmpty() || queued(auto) != 5) {
            h.fail("could not preload the native autocannon queue for the partial-chest phase: remainder="
                    + preloadA + " queued=" + queued(auto));
            return;
        }
        for (int i = 0; i < 26; i++) {
            tickOnce(level, core, access, mount, target, heldMask);
        }
        int leftQueueA = queued(auto);
        int gainedA = countItem(chestA, spentItem) + (chestB == null ? 0 : countItem(chestB, spentItem))
                - (64 - room);
        int droppedA = spentDrops(level, mountPos, spentItem);
        int firedA = 5 - leftQueueA;
        if (leftQueueA != 0 || firedA <= 0 || gainedA + droppedA != firedA || gainedA != room
                || droppedA != firedA - room) {
            h.fail("partially filled adjacent containers must conserve every casing: fired=" + firedA
                    + " queueLeft=" + leftQueueA + " chestGain=" + gainedA + " dropped=" + droppedA
                    + " room=" + room + " chestA=" + countItem(chestA, spentItem));
            return;
        }
        if (control.cbw$shellSink() != null || !control.cbw$isFireControlTakeover()) {
            h.fail("shell recovery phase left the sink armed or lost takeover: sink=" + control.cbw$shellSink()
                    + " takeover=" + control.cbw$isFireControlTakeover());
            return;
        }

        // ---- Phase B: every adjacent slot full -> all casings stay as native CBC ItemEntities.
        resetForShellPhase(level, core, access, mount, target, breech, spentItem);
        fullChest(chestA, Items.COBBLESTONE);
        if (chestB != null) {
            fullChest(chestB, Items.COBBLESTONE);
        }
        ItemStack preloadB = auto.insertItemIntoCannon(cartridges(5), false);
        if (!preloadB.isEmpty() || queued(auto) != 5) {
            h.fail("could not preload the native autocannon queue for the full-chest phase: remainder="
                    + preloadB + " queued=" + queued(auto));
            return;
        }
        for (int i = 0; i < 26; i++) {
            tickOnce(level, core, access, mount, target, heldMask);
        }
        int leftQueueB = queued(auto);
        int gainedB = countItem(chestA, spentItem) + (chestB == null ? 0 : countItem(chestB, spentItem));
        int droppedB = spentDrops(level, mountPos, spentItem);
        int firedB = 5 - leftQueueB;
        if (leftQueueB != 0 || firedB <= 0 || gainedB != 0 || droppedB != firedB || gainedB + droppedB != firedB) {
            h.fail("full adjacent containers must conserve every casing as native drops: fired=" + firedB
                    + " queueLeft=" + leftQueueB + " chestGain=" + gainedB + " dropped=" + droppedB);
            return;
        }

        // ---- Phase C: the proxy has no adjacent containers -> the sink returns everything to CBC.
        resetForShellPhase(level, core, access, mount, target, breech, spentItem);
        for (BlockPos chestPos : rig.chestPositions()) {
            if (!level.removeBlock(chestPos, false) || level.getBlockEntity(chestPos) != null) {
                h.fail("could not remove adjacent chest at " + chestPos + " for the no-container phase");
                return;
            }
        }
        if (CbcShellRecovery.sink(level, core, weapon) == null) {
            h.fail("the proxy is still valid, so a sink without adjacent containers should still be created");
            return;
        }
        ItemStack preloadC = auto.insertItemIntoCannon(cartridges(5), false);
        if (!preloadC.isEmpty() || queued(auto) != 5) {
            h.fail("could not preload the native autocannon queue for the no-container phase: remainder="
                    + preloadC + " queued=" + queued(auto));
            return;
        }
        for (int i = 0; i < 26; i++) {
            tickOnce(level, core, access, mount, target, heldMask);
        }
        int leftQueueC = queued(auto);
        int droppedC = spentDrops(level, mountPos, spentItem);
        int firedC = 5 - leftQueueC;
        if (leftQueueC != 0 || firedC <= 0 || droppedC != firedC) {
            h.fail("a proxy without adjacent containers must conserve every casing as native drops: fired="
                    + firedC + " queueLeft=" + leftQueueC + " dropped=" + droppedC);
            return;
        }

        // ---- Phase D: no proxy at all -> no sink; CBC's native ItemEntity drop still spawns.
        resetForShellPhase(level, core, access, mount, target, breech, spentItem);
        if (!level.removeBlock(proxyPos, false) || level.getBlockEntity(proxyPos) != null) {
            h.fail("could not remove the hull weapon proxy at " + proxyPos + " for the no-proxy phase");
            return;
        }
        CbcOrdnanceSupply.invalidate(weapon);
        if (WalkerWeaponSystem.resolveSupplyProxy(level, core, weapon) != null
                || CbcOrdnanceSupply.supplyProxy(level, core, weapon) != null
                || CbcShellRecovery.sink(level, core, weapon) != null) {
            h.fail("a removed proxy must resolve to null (no supply endpoint and no sink): pointer="
                    + weapon.proxyPos());
            return;
        }
        ItemStack preloadD = auto.insertItemIntoCannon(cartridges(5), false);
        if (!preloadD.isEmpty() || queued(auto) != 5) {
            h.fail("could not preload the native autocannon queue for the no-proxy phase: remainder="
                    + preloadD + " queued=" + queued(auto));
            return;
        }
        for (int i = 0; i < 26; i++) {
            tickOnce(level, core, access, mount, target, heldMask);
        }
        int leftQueueD = queued(auto);
        int droppedD = spentDrops(level, mountPos, spentItem);
        int firedD = 5 - leftQueueD;
        if (leftQueueD != 0 || firedD <= 0 || droppedD != firedD || control.cbw$shellSink() != null) {
            h.fail("without a proxy CBC's native shell ItemEntity drop must still appear: fired=" + firedD
                    + " queueLeft=" + leftQueueD + " dropped=" + droppedD + " sink=" + control.cbw$shellSink());
            return;
        }

        // ---- Phase E: a re-installed proxy has no stale cache; detaching the station clears the sink
        // and a later native shot still produces CBC's unmodified ItemEntity drop.
        level.setBlock(proxyPos, ModRegistry.COMBAT_WALKER_WEAPON_PROXY.get().defaultBlockState(), 3);
        CbcOrdnanceSupply.invalidate(weapon);
        if (!proxyPos.equals(CbcOrdnanceSupply.supplyProxy(level, core, weapon))) {
            h.fail("a freshly re-installed hull proxy did not resolve as the supply proxy");
            return;
        }
        resetForShellPhase(level, core, access, mount, target, breech, spentItem);
        CbcShellRecovery.CbcShellSink marker = spent -> spent.copy();
        control.cbw$armShellRecovery(marker);
        if (control.cbw$shellSink() != marker) {
            h.fail("arming the transient shell sink failed");
            return;
        }
        CompoundTag savedWhileArmed = mount.saveWithFullMetadata(level.registryAccess());
        if (savedWhileArmed.getAllKeys().stream()
                .anyMatch(key -> key.toLowerCase(Locale.ROOT).contains("shell"))) {
            h.fail("the transient shell sink must never be written to NBT: " + savedWhileArmed.getAllKeys());
            return;
        }
        CbcCannonMountStation station = new CbcCannonMountStation(new StationId("cbc_ordnance_detach"),
                FireAssignment.FOLLOW_LEFT, mount, rig.head());
        station.onDetached(core);
        if (control.cbw$shellSink() != null || control.cbw$isFireControlTakeover()) {
            h.fail("detaching the station must clear the shell sink and release takeover: sink="
                    + control.cbw$shellSink() + " takeover=" + control.cbw$isFireControlTakeover());
            return;
        }
        // Native/player-style firing with no station: give the breech its native fire rate again and
        // call the contraption's own fireShot directly. The sink is null, so the casing drops as before.
        auto.onRedstoneUpdate(level, mount.getContraption(), true, CbcCannonMountStation.MAX_AUTOCANNON_POWER, mount);
        ItemStack preloadE = auto.insertItemIntoCannon(cartridges(5), false);
        if (!preloadE.isEmpty() || queued(auto) != 5) {
            h.fail("could not preload the native autocannon queue for the detached native-fire check: remainder="
                    + preloadE + " queued=" + queued(auto));
            return;
        }
        PitchOrientedContraptionEntity entity = mount.getContraption();
        if (entity == null) {
            h.fail("contraption entity missing for the detached native-fire check");
            return;
        }
        auto.fireShot(level, entity);
        int queuedAfterNative = queued(auto);
        int droppedAfterNative = spentDrops(level, mountPos, spentItem);
        if (queuedAfterNative != 4 || droppedAfterNative != 1 || control.cbw$shellSink() != null) {
            h.fail("a detached/native autocannon shot must keep CBC's native casing drop (one ItemEntity):"
                    + " queue=" + queuedAfterNative + " dropped=" + droppedAfterNative
                    + " sink=" + control.cbw$shellSink());
            return;
        }
        h.succeed();
    }

    // ------------------------------------------------------------------
    // Real-hull fixture
    // ------------------------------------------------------------------

    @Nullable
    private static OrdnanceRig prepareRig(GameTestHelper h, ServerLevel level, BlockPos pad) {
        SubLevel hull = findWalker(h, pad);
        WalkerCoreBlockEntity core = hull == null ? null : coreAt(level, hull);
        if (hull == null || core == null || !(core instanceof CombatWalkerAccess access)) {
            h.fail("assembled Sable walker/core missing for the CBC ordnance test");
            return null;
        }
        BlockPos mountPos = findRigOrigin(level, hull, core.getBlockPos());
        if (mountPos == null) {
            h.fail("no free five-block cannon rig volume in the hull plot around " + core.getBlockPos());
            return null;
        }
        if (!placeNativeAutocannon(level, mountPos)
                || !(level.getBlockEntity(mountPos) instanceof CannonMountBlockEntity mount)
                || !(mount instanceof CbcFireControlMount control)) {
            h.fail("could not place the native CBC rig in the Sable hull at " + mountPos);
            return null;
        }
        mount.onRedstoneUpdate(true, false, false, false, 0);
        if (!mount.isRunning() || mount.getContraption() == null
                || !(mount.getContraption().getContraption() instanceof MountedAutocannonContraption auto)) {
            h.fail("native CBC assembly failed inside the Sable hull: "
                    + (mount.getLastAssemblyException() == null ? "no exception"
                    : mount.getLastAssemblyException().component.getString()));
            return null;
        }
        AbstractAutocannonBreechBlockEntity breech = autocannonBreech(auto);
        CbcCannonHeadClassifier.Head head = CbcCannonHeadClassifier.classify(auto);
        if (breech == null || head == null || head.family() != CbcCannonHeadClassifier.Family.AUTOCANNON) {
            h.fail("real autocannon breech/classification missing for the CBC ordnance test");
            return null;
        }
        // Walker control exists only through a bound CBC mount proxy: place it
        // directly above the mount (kept free by isFreeRigVolume) and bind it.
        BlockPos mountProxyPos = mountPos.above();
        level.setBlock(mountProxyPos, ModRegistry.CBC_MOUNT_PROXY.get().defaultBlockState(), 3);
        if (!(level.getBlockEntity(mountProxyPos) instanceof CbcMountProxyBlockEntity mountProxy)
                || !mountProxy.bindTo(mountPos) || !mountProxy.isBoundTo(mountPos)) {
            h.fail("could not place and bind the CBC mount proxy beside " + mountPos);
            return null;
        }
        BlockPos proxyPos = findProxySite(level, hull, core.getBlockPos());
        if (proxyPos == null) {
            h.fail("no free hull volume for a weapon proxy next to containers around " + core.getBlockPos());
            return null;
        }
        proxyPos = proxyPos.immutable();
        level.setBlock(proxyPos, ModRegistry.COMBAT_WALKER_WEAPON_PROXY.get().defaultBlockState(), 3);
        if (!(level.getBlockEntity(proxyPos) instanceof CombatWalkerWeaponProxyBlockEntity)) {
            h.fail("weapon proxy block entity missing inside the hull at " + proxyPos);
            return null;
        }
        List<BlockPos> chestPositions = new ArrayList<>();
        for (Direction direction : Direction.values()) {
            if (chestPositions.size() >= 2) {
                break;
            }
            BlockPos chestPos = proxyPos.relative(direction);
            if (!isFreeHullCell(level, hull, chestPos)) {
                continue;
            }
            level.setBlock(chestPos, Blocks.CHEST.defaultBlockState(), 3);
            if (level.getBlockEntity(chestPos) instanceof ChestBlockEntity) {
                chestPositions.add(chestPos.immutable());
            }
        }
        if (chestPositions.isEmpty()) {
            h.fail("no adjacent chest could be placed next to the hull weapon proxy at " + proxyPos);
            return null;
        }
        if (!access.isCombatWalker() && !access.convertToCombatWalker()) {
            h.fail("could not convert the assembled walker to a combat walker");
            return null;
        }
        WalkerWeaponState weapon = access.getOrCreateWeaponState();
        if (weapon == null || access.getCombatWalkerState() == null) {
            h.fail("combat walker weapon/combat state missing for the CBC ordnance test");
            return null;
        }
        access.setFireControlArmed(true);
        Vec3 target = mountWorldPivot(mount).add(-8.0D, 1.0D, 1.0D);
        aimWithZeroMask(level, core, access, mount, control, target, 100);
        float error = control.cbw$controlledAimErrorDegrees(target);
        if (error > CbcCannonMountStation.FIRE_ALIGNMENT_DEGREES) {
            h.fail("hull-mounted autocannon did not align before the ordnance phases: error=" + error
                    + " hullOrientation=" + hull.logicalPose().orientation());
            return null;
        }
        return new OrdnanceRig(hull, core, access, weapon, mount, control, auto, breech, head, mountPos.immutable(),
                proxyPos, List.copyOf(chestPositions), target);
    }

    /**
     * One simulated game tick on the real rig: record fresh pilot aim/trigger
     * input through the production access API, run the production coordinator,
     * then step the mount (powered aim mixin) and CBC's mounted-autocannon
     * contraption tick (native breech cooldown tick and the gated native
     * fireShot entry point) synchronously.
     */
    private static void tickOnce(ServerLevel level, WalkerCoreBlockEntity core, CombatWalkerAccess access,
                                 CannonMountBlockEntity mount, Vec3 target, int mask) {
        long now = level.getGameTime();
        access.setAimTarget(target, now);
        access.setPilotTriggerMask(mask, now);
        ArmamentCoordinator.tick(core);
        mount.tick();
        PitchOrientedContraptionEntity entity = mount.getContraption();
        if (entity != null && entity.isAlive()
                && entity.getContraption() instanceof MountedAutocannonContraption contraption) {
            contraption.tick(level, entity);
        }
    }

    private static void aimWithZeroMask(ServerLevel level, WalkerCoreBlockEntity core, CombatWalkerAccess access,
                                        CannonMountBlockEntity mount, CbcFireControlMount control, Vec3 target,
                                        int maxTicks) {
        for (int i = 0; i < maxTicks; i++) {
            tickOnce(level, core, access, mount, target, 0);
            if (control.cbw$controlledAimErrorDegrees(target) <= CbcCannonMountStation.FIRE_ALIGNMENT_DEGREES) {
                return;
            }
        }
    }

    private static void resetForShellPhase(ServerLevel level, WalkerCoreBlockEntity core, CombatWalkerAccess access,
                                           CannonMountBlockEntity mount, Vec3 target,
                                           AbstractAutocannonBreechBlockEntity breech, Item spentItem) {
        breech.getInputBuffer().clear();
        breech.setMagazine(ItemStack.EMPTY);
        discardSpentDrops(level, mount.getBlockPos(), spentItem);
        for (int i = 0; i < 8; i++) {
            tickOnce(level, core, access, mount, target, 0);
        }
        breech.getInputBuffer().clear();
        discardSpentDrops(level, mount.getBlockPos(), spentItem);
    }

    private static Vec3 mountWorldPivot(CannonMountBlockEntity mount) {
        SubLevel sub = Sable.HELPER.getContaining(mount.getContraption());
        Vec3 local = mount.getContraption().position();
        return sub == null ? local : sub.logicalPose().transformPosition(local);
    }

    private static boolean placeNativeAutocannon(ServerLevel level, BlockPos mountPos) {
        Direction facing = Direction.WEST;
        var barrel = BuiltInRegistries.BLOCK.get(cbc("cast_iron_autocannon_barrel"));
        var spring = BuiltInRegistries.BLOCK.get(cbc("cast_iron_autocannon_recoil_spring"));
        var breech = BuiltInRegistries.BLOCK.get(cbc("cast_iron_autocannon_breech"));
        var mountBlock = BuiltInRegistries.BLOCK.get(cbc("cannon_mount"));
        level.setBlock(mountPos.offset(-2, 2, 0), barrel.defaultBlockState()
                .setValue(AutocannonBarrelBlock.FACING, facing), 3);
        level.setBlock(mountPos.offset(-1, 2, 0), barrel.defaultBlockState()
                .setValue(AutocannonBarrelBlock.FACING, facing), 3);
        level.setBlock(mountPos.offset(0, 2, 0), spring.defaultBlockState()
                .setValue(BlockStateProperties.FACING, facing), 3);
        level.setBlock(mountPos.offset(1, 2, 0), breech.defaultBlockState()
                .setValue(BlockStateProperties.FACING, facing)
                .setValue(AutocannonBreechBlock.HANDLE, false), 3);
        for (int dx = -2; dx <= 1; dx++) {
            AutocannonBlock.onPlace(level, mountPos.offset(dx, 2, 0));
        }
        level.setBlock(mountPos, mountBlock.defaultBlockState()
                .setValue(CannonMountBlock.HORIZONTAL_FACING, facing)
                .setValue(CannonMountBlock.VERTICAL_DIRECTION, Direction.DOWN), 3);
        return level.getBlockEntity(mountPos) instanceof CannonMountBlockEntity;
    }

    @Nullable
    private static BlockPos findRigOrigin(ServerLevel level, SubLevel hull, BlockPos core) {
        for (int dy = 8; dy >= -4; dy--) {
            for (int dx = 8; dx <= 24; dx++) {
                for (int dz = -8; dz <= 8; dz++) {
                    BlockPos mountPos = core.offset(dx, dy, dz);
                    if (isFreeRigVolume(level, hull, mountPos)) {
                        return mountPos;
                    }
                }
            }
        }
        return null;
    }

    private static boolean isFreeRigVolume(ServerLevel level, SubLevel hull, BlockPos mountPos) {
        BlockPos[] rig = {
                mountPos,
                mountPos.above(),
                mountPos.offset(-2, 2, 0), mountPos.offset(-1, 2, 0),
                mountPos.offset(0, 2, 0), mountPos.offset(1, 2, 0)
        };
        for (BlockPos pos : rig) {
            if (!level.getBlockState(pos).isAir() || !hull.equals(Sable.HELPER.getContaining(level, pos))) {
                return false;
            }
        }
        return true;
    }

    /**
     * Finds free hull space for the weapon proxy with at least one (preferably
     * two) free direct neighbours for chests, avoiding the already placed rig.
     */
    @Nullable
    private static BlockPos findProxySite(ServerLevel level, SubLevel hull, BlockPos core) {
        BlockPos fallback = null;
        for (int dy = 10; dy >= -6; dy--) {
            for (int dx = 4; dx <= 32; dx++) {
                for (int dz = -12; dz <= 12; dz++) {
                    BlockPos pos = core.offset(dx, dy, dz);
                    if (!isFreeHullCell(level, hull, pos)) {
                        continue;
                    }
                    int freeNeighbours = 0;
                    for (Direction direction : Direction.values()) {
                        if (isFreeHullCell(level, hull, pos.relative(direction))) {
                            freeNeighbours++;
                        }
                    }
                    if (freeNeighbours >= 2) {
                        return pos;
                    }
                    if (freeNeighbours >= 1 && fallback == null) {
                        fallback = pos;
                    }
                }
            }
        }
        return fallback;
    }

    private static boolean isFreeHullCell(ServerLevel level, SubLevel hull, BlockPos pos) {
        return level.getBlockState(pos).isAir() && hull.equals(Sable.HELPER.getContaining(level, pos));
    }

    private static boolean hullContains(ServerLevel level, SubLevel hull, BlockPos pos) {
        return hull.equals(Sable.HELPER.getContaining(level, pos));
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

    // ------------------------------------------------------------------
    // Stacks, containers and drop accounting
    // ------------------------------------------------------------------

    private static ResourceLocation cbc(String path) {
        return ResourceLocation.fromNamespaceAndPath(CBC, path);
    }

    private static Item cbcItem(String path) {
        return BuiltInRegistries.ITEM.get(cbc(path));
    }

    private static ItemStack cartridges(int count) {
        return new ItemStack(cbcItem("autocannon_cartridge"), count);
    }

    /** Tracer-equipped autocannon cartridge: same item as a plain cartridge, different components. */
    private static ItemStack tracerCartridge() {
        ItemStack tracer = new ItemStack(cbcItem("autocannon_cartridge"));
        AutocannonCartridgeItem.writeProjectile(new ItemStack(cbcItem("ap_autocannon_round")), tracer);
        if (tracer.getItem() instanceof AutocannonAmmoItem round) {
            round.setTracer(tracer, true);
        }
        return tracer;
    }

    @Nullable
    private static AbstractAutocannonBreechBlockEntity autocannonBreech(MountedAutocannonContraption auto) {
        return auto.presentBlockEntities.get(auto.getStartPos()) instanceof AbstractAutocannonBreechBlockEntity breech
                ? breech : null;
    }

    /** Native autocannon input queue size read through CBC's public getter. */
    private static int queued(MountedAutocannonContraption auto) {
        AbstractAutocannonBreechBlockEntity breech = autocannonBreech(auto);
        return breech == null ? -1 : breech.getInputBuffer().size();
    }

    private static void clearChest(ChestBlockEntity chest) {
        for (int slot = 0; slot < chest.getContainerSize(); slot++) {
            chest.setItem(slot, ItemStack.EMPTY);
        }
        chest.setChanged();
    }

    private static void fullChest(ChestBlockEntity chest, Item item) {
        for (int slot = 0; slot < chest.getContainerSize(); slot++) {
            chest.setItem(slot, new ItemStack(item, 64));
        }
        chest.setChanged();
    }

    private static int countItem(ChestBlockEntity chest, Item item) {
        int total = 0;
        for (int slot = 0; slot < chest.getContainerSize(); slot++) {
            ItemStack stack = chest.getItem(slot);
            if (!stack.isEmpty() && stack.is(item)) {
                total += stack.getCount();
            }
        }
        return total;
    }

    private static int countMatching(ChestBlockEntity chest, ItemStack sample) {
        int total = 0;
        for (int slot = 0; slot < chest.getContainerSize(); slot++) {
            ItemStack stack = chest.getItem(slot);
            if (!stack.isEmpty() && ItemStack.isSameItemSameComponents(stack, sample)) {
                total += stack.getCount();
            }
        }
        return total;
    }

    private static List<ItemEntity> spentEntities(ServerLevel level, BlockPos around, Item item) {
        AABB search = new AABB(around).inflate(40.0D);
        return level.getEntitiesOfClass(ItemEntity.class, search,
                entity -> entity.isAlive() && !entity.getItem().isEmpty() && entity.getItem().is(item));
    }

    private static int spentDrops(ServerLevel level, BlockPos around, Item item) {
        int total = 0;
        for (ItemEntity entity : spentEntities(level, around, item)) {
            total += entity.getItem().getCount();
        }
        return total;
    }

    private static void discardSpentDrops(ServerLevel level, BlockPos around, Item item) {
        for (ItemEntity entity : spentEntities(level, around, item)) {
            entity.discard();
        }
    }
}
