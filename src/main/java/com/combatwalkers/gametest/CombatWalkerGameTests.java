package com.combatwalkers.gametest;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.content.CombatWalkerAccess;
import com.combatwalkers.content.CombatWalkerControllerBlock;
import com.combatwalkers.content.CombatWalkerControllerMenu;
import com.combatwalkers.content.CombatWalkerProtection;
import com.combatwalkers.content.CombatWalkerState;
import com.combatwalkers.content.WalkerPoseAccess;
import com.combatwalkers.network.CombatWalkerPilotHudPayload;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import dev.letitwalk.demo.DemoWalkers;
import dev.letitwalk.walker.WalkerTracker;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.BoundingBox3d;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.sublevel.plot.PlotChunkHolder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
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

@GameTestHolder(ModRegistry.MOD_ID)
@PrefixGameTestTemplate(false)
public final class CombatWalkerGameTests {
    private static final double EPS = 1.0E-6D;

    private CombatWalkerGameTests() {
    }

    private static class TestWalkerCore extends WalkerCoreBlockEntity {
        private TestWalkerCore(BlockPos pos) {
            super(dev.letitwalk.ModContent.WALKER_CORE_BE.get(), pos,
                    dev.letitwalk.ModContent.WALKER_CORE.get().defaultBlockState());
        }
    }

    @GameTest(template = "chair_test", batch = "combat_walker")
    public static void combatWalkerStateRules(GameTestHelper h) {
        BlockPos pos = h.absolutePos(new BlockPos(1, 1, 1));
        TestWalkerCore core = new TestWalkerCore(pos);
        CombatWalkerAccess access = (CombatWalkerAccess) core;
        if (access.isCombatWalker()) {
            h.fail("fresh walker must not be a combat walker");
            return;
        }
        if (!access.convertToCombatWalker() || !access.isCombatWalker()) {
            h.fail("convertToCombatWalker did not convert the walker");
            return;
        }
        if (access.convertToCombatWalker()) {
            h.fail("convertToCombatWalker must be idempotent");
            return;
        }
        CombatWalkerState state = access.getCombatWalkerState();
        if (state == null) {
            h.fail("combat state missing after conversion");
            return;
        }
        checkStat(h, "armor", state.armor(), 20.0);
        checkStat(h, "maxArmor", state.maxArmor(), 20.0);
        checkStat(h, "shield", state.shield(), 20.0);
        checkStat(h, "maxShield", state.maxShield(), 20.0);
        checkStat(h, "capacitance", state.capacitance(), 20.0);
        checkStat(h, "maxCapacitance", state.maxCapacitance(), 20.0);
        checkStat(h, "cpu", state.cpu(), 0.0);
        checkStat(h, "maxCpu", state.maxCpu(), 20.0);
        checkStat(h, "powerGrid", state.powerGrid(), 0.0);
        checkStat(h, "maxPowerGrid", state.maxPowerGrid(), 20.0);
        checkStat(h, "heat", state.heat(), 0.0);
        checkStat(h, "maxHeat", state.maxHeat(), 20.0);
        if (CombatWalkerPilotHudPayload.forState(null).active()
                || !CombatWalkerPilotHudPayload.forState(state).active()) {
            h.fail("pilot HUD payload active flag mismatch");
            return;
        }
        if (!state.setHeat(5.0D) || !state.addHeat(2.5D) || state.heat() != 7.5D) {
            h.fail("heat add/set did not update");
            return;
        }
        state.addHeat(100.0D);
        checkStat(h, "heat clamped", state.heat(), 20.0);
        state.setHeat(10.0D);
        for (int i = 0; i < CombatWalkerState.TICKS_PER_SECOND; i++) {
            state.tickHeat(false);
        }
        checkStat(h, "heat after 1s cooling", state.heat(), 9.0);
        for (int i = 0; i < CombatWalkerState.TICKS_PER_SECOND; i++) {
            state.tickHeat(true);
        }
        checkStat(h, "heat after 1s gallop", state.heat(), 9.75);
        state.setHeat(10.0D);
        state.addBurstHeat(0.5D);
        checkStat(h, "heat after half-charge burst", state.heat(), 12.0);
        state.setHeat(19.0D);
        state.addBurstHeat(1.0D);
        checkStat(h, "heat after full burst clamped", state.heat(), 20.0);
        state.setHeat(0.0D);
        if (state.isDestroyed()) {
            h.fail("fresh combat walker must not be destroyed");
            return;
        }
        if (!state.isConstructionMode()) {
            h.fail("construction mode must default to ON");
            return;
        }
        if (access.damageCombatWalker(5.0F)) {
            h.fail("construction mode ON must block all damage");
            return;
        }
        checkStat(h, "shield after blocked damage", state.shield(), 20.0);
        checkStat(h, "armor after blocked damage", state.armor(), 20.0);

        access.setConstructionMode(false);
        if (state.isConstructionMode()) {
            h.fail("construction mode toggle did not turn off");
            return;
        }
        // Environmental immunity: suffocation, fall and lava/fire do not hurt the walker.
        var sources = h.getLevel().damageSources();
        for (net.minecraft.world.damagesource.DamageSource immune : new net.minecraft.world.damagesource.DamageSource[]{
                sources.fall(), sources.flyIntoWall(), sources.inWall(), sources.cramming(),
                sources.drown(), sources.lava(), sources.hotFloor(), sources.inFire(), sources.onFire()}) {
            if (!CombatWalkerProtection.isImmuneDamage(immune)) {
                h.fail("damage source should be immune: " + immune.typeHolder().unwrapKey());
                return;
            }
            if (access.damageCombatWalker(5.0F, immune)) {
                h.fail("immune damage was applied: " + immune.typeHolder().unwrapKey());
                return;
            }
        }
        if (CombatWalkerProtection.isImmuneDamage(sources.generic())) {
            h.fail("generic damage must not be immune");
            return;
        }
        checkStat(h, "shield after immune damage", state.shield(), 20.0);
        checkStat(h, "armor after immune damage", state.armor(), 20.0);

        if (!access.damageCombatWalker(5.0F)) {
            h.fail("damage was not applied");
            return;
        }
        checkStat(h, "shield after 5 damage", state.shield(), 15.0);
        checkStat(h, "armor after 5 damage", state.armor(), 20.0);

        // 15 shield absorbed, 3 overflows into armor.
        access.damageCombatWalker(18.0F);
        checkStat(h, "shield after 18 damage", state.shield(), 0.0);
        checkStat(h, "armor after 18 damage", state.armor(), 17.0);

        // Shield regenerates 0.2 per second (20 ticks); armor never regenerates.
        for (int i = 0; i < CombatWalkerState.TICKS_PER_SECOND; i++) {
            state.tickRegen();
        }
        checkStat(h, "shield after 1s regen", state.shield(), 0.2);
        checkStat(h, "armor after 1s regen", state.armor(), 17.0);

        // While shield is present armor is untouched; overflow only applies once shield is gone.
        access.damageCombatWalker(0.1F);
        checkStat(h, "shield after 0.1 damage", state.shield(), 0.1);
        checkStat(h, "armor after 0.1 damage", state.armor(), 17.0);
        access.damageCombatWalker(0.1F);
        checkStat(h, "shield after shield break", state.shield(), 0.0);
        checkStat(h, "armor after shield break", state.armor(), 17.0);

        access.damageCombatWalker(15.0F);
        checkStat(h, "armor before death", state.armor(), 2.0);
        if (state.isDestroyed()) {
            h.fail("walker destroyed while armor remained");
            return;
        }
        for (int i = 0; i < 100; i++) {
            state.tickRegen();
        }
        checkStat(h, "shield after 5s regen", state.shield(), 1.0);
        checkStat(h, "armor stays unhealed", state.armor(), 2.0);

        access.damageCombatWalker(100.0F);
        if (!state.isDestroyed() || state.armor() != 0.0) {
            h.fail("armor reaching zero did not destroy walker: armor=" + state.armor()
                    + " destroyed=" + state.isDestroyed());
            return;
        }
        if (access.damageCombatWalker(1.0F)) {
            h.fail("destroyed walker accepted further damage");
            return;
        }
        state.tickRegen();
        if (state.shield() != 0.0) {
            h.fail("destroyed walker regenerated shield: " + state.shield());
            return;
        }

        // NBT round-trip preserves conversion, all stats, construction mode and destruction.
        TestWalkerCore saved = new TestWalkerCore(pos);
        CombatWalkerAccess savedAccess = (CombatWalkerAccess) saved;
        savedAccess.convertToCombatWalker();
        savedAccess.setConstructionMode(false);
        savedAccess.damageCombatWalker(7.0F);
        savedAccess.getCombatWalkerState().setHeat(7.5D);
        CompoundTag tag = new CompoundTag();
        saved.write(tag, h.getLevel().registryAccess(), false);
        TestWalkerCore loaded = new TestWalkerCore(pos);
        loaded.read(tag, h.getLevel().registryAccess(), false);
        CombatWalkerAccess loadedAccess = (CombatWalkerAccess) loaded;
        if (!loadedAccess.isCombatWalker()) {
            h.fail("combat state did not persist");
            return;
        }
        CombatWalkerState loadedState = loadedAccess.getCombatWalkerState();
        checkStat(h, "loaded shield", loadedState.shield(), 13.0);
        checkStat(h, "loaded armor", loadedState.armor(), 20.0);
        checkStat(h, "loaded maxCpu", loadedState.maxCpu(), 20.0);
        checkStat(h, "loaded maxPowerGrid", loadedState.maxPowerGrid(), 20.0);
        checkStat(h, "loaded cpu load", loadedState.cpu(), 0.0);
        checkStat(h, "loaded powerGrid load", loadedState.powerGrid(), 0.0);
        checkStat(h, "loaded maxCapacitance", loadedState.maxCapacitance(), 20.0);
        checkStat(h, "loaded heat", loadedState.heat(), 7.5);
        checkStat(h, "loaded maxHeat", loadedState.maxHeat(), 20.0);
        if (loadedState.isConstructionMode()) {
            h.fail("construction mode OFF did not persist");
            return;
        }
        if (!CombatWalkerState.load(new CompoundTag()).isConstructionMode()) {
            h.fail("construction mode must default to ON when tag is missing");
            return;
        }
        // Pre-0.0.9 saves stored placeholder loads of 20 for CPU and power grid. Loading
        // them must start the loads at zero while keeping the saved capacities.
        CompoundTag legacyTag = new CompoundTag();
        legacyTag.putDouble("PowerGrid", 20.0D);
        legacyTag.putDouble("Cpu", 20.0D);
        legacyTag.putDouble("MaxPowerGrid", 24.0D);
        legacyTag.putDouble("MaxCpu", 26.0D);
        CombatWalkerState migrated = CombatWalkerState.load(legacyTag);
        checkStat(h, "legacy powerGrid load reset", migrated.powerGrid(), 0.0);
        checkStat(h, "legacy cpu load reset", migrated.cpu(), 0.0);
        checkStat(h, "legacy maxPowerGrid kept", migrated.maxPowerGrid(), 24.0);
        checkStat(h, "legacy maxCpu kept", migrated.maxCpu(), 26.0);
        // Versioned saves keep real load values instead of resetting them again.
        CompoundTag loadedTag = new CompoundTag();
        loadedTag.putInt("StatModelVersion", CombatWalkerState.STAT_MODEL_VERSION);
        loadedTag.putDouble("PowerGrid", 7.5D);
        loadedTag.putDouble("MaxPowerGrid", 24.0D);
        loadedTag.putDouble("Cpu", 3.25D);
        loadedTag.putDouble("MaxCpu", 26.0D);
        CombatWalkerState loadRoundTrip = CombatWalkerState.load(
                CombatWalkerState.load(loadedTag).save(new CompoundTag()));
        checkStat(h, "versioned powerGrid load kept", loadRoundTrip.powerGrid(), 7.5);
        checkStat(h, "versioned cpu load kept", loadRoundTrip.cpu(), 3.25);

        // Controller menu carries the walker's state and toggles.
        Player menuPlayer = h.makeMockPlayer(GameType.SURVIVAL);
        CombatWalkerControllerMenu menu = new CombatWalkerControllerMenu(1, menuPlayer.getInventory(),
                pos, state, false);
        if (!pos.equals(menu.controllerPos()) || menu.constructionMode() || menu.gaitOptimization()) {
            h.fail("controller menu flags mismatch");
            return;
        }

        // Live sync updates the menu shown by the controller screen.
        CombatWalkerState liveState = new CombatWalkerState();
        CombatWalkerControllerMenu liveMenu = new CombatWalkerControllerMenu(2, menuPlayer.getInventory(),
                pos, liveState, true);
        liveState.setConstructionMode(false);
        liveState.setHeat(4.5D);
        liveState.hurt(7.0D);
        liveMenu.applySyncedState(liveState.isConstructionMode(), true,
                liveState.isDestroyed(),
                liveState.armor(), liveState.maxArmor(), liveState.shield(), liveState.maxShield(),
                liveState.capacitance(), liveState.maxCapacitance(), liveState.cpu(), liveState.maxCpu(),
                liveState.powerGrid(), liveState.maxPowerGrid(), liveState.heat(), liveState.maxHeat());
        checkStat(h, "live menu shield", liveMenu.shield(), 13.0);
        checkStat(h, "live menu armor", liveMenu.armor(), 20.0);
        checkStat(h, "live menu heat", liveMenu.heat(), 4.5);
        if (liveMenu.constructionMode() || liveMenu.destroyed() || !liveMenu.gaitOptimization()) {
            h.fail("live menu flags were not updated by sync");
            return;
        }
        if (Double.compare(liveMenu.syncPayload().shield(), 13.0) != 0
                || Double.compare(liveMenu.syncPayload().heat(), 4.5) != 0) {
            h.fail("sync payload did not carry the live shield/heat values");
            return;
        }
        CombatWalkerPilotHudPayload pilotPayload = CombatWalkerPilotHudPayload.forState(liveState);
        if (!pilotPayload.active() || Double.compare(pilotPayload.shield(), 13.0) != 0
                || Double.compare(pilotPayload.heat(), 4.5) != 0 || pilotPayload.fireControlUnlocked()) {
            h.fail("pilot HUD payload did not carry live combat stats or fire control state");
            return;
        }

        // Pose posture setting lives on the walker core and is edited by the controller.
        TestWalkerCore poseCore = new TestWalkerCore(pos);
        if (!WalkerPoseAccess.torsoHeightStabilized(poseCore)) {
            h.fail("walker torso height stabilization must default to on");
            return;
        }
        WalkerPoseAccess.applyTorsoHeightStabilization(poseCore, false);
        if (WalkerPoseAccess.torsoHeightStabilized(poseCore)) {
            h.fail("walker pose flag was not updated");
            return;
        }
        CompoundTag poseTag = new CompoundTag();
        poseCore.write(poseTag, h.getLevel().registryAccess(), true);
        TestWalkerCore poseRestored = new TestWalkerCore(pos);
        poseRestored.read(poseTag, h.getLevel().registryAccess(), true);
        if (WalkerPoseAccess.torsoHeightStabilized(poseRestored)) {
            h.fail("walker pose flag was not persisted in block entity data");
            return;
        }
        WalkerPoseAccess.applyTorsoHeightStabilization(poseRestored, true);
        if (!WalkerPoseAccess.torsoHeightStabilized(poseRestored)) {
            h.fail("walker pose flag could not be restored to on");
            return;
        }

        TestWalkerCore combatAccessCore = new TestWalkerCore(pos);
        CombatWalkerAccess combatAccess = (CombatWalkerAccess) combatAccessCore;
        combatAccess.convertToCombatWalker();
        Vec3 aim = new Vec3(1.5D, 64.0D, -3.25D);
        combatAccess.setAimTarget(aim, 100L);
        if (!aim.equals(combatAccess.getAimTarget(105L))) {
            h.fail("fresh aim target was not returned");
            return;
        }
        if (combatAccess.getAimTarget(111L) != null) {
            h.fail("stale aim target did not expire");
            return;
        }
        combatAccess.clearAimTarget();
        if (combatAccess.getAimTarget(101L) != null) {
            h.fail("cleared aim target was still returned");
            return;
        }

        TestWalkerCore destroyed = new TestWalkerCore(pos);
        CombatWalkerAccess destroyedAccess = (CombatWalkerAccess) destroyed;
        destroyedAccess.convertToCombatWalker();
        destroyedAccess.setConstructionMode(false);
        destroyedAccess.damageCombatWalker(100.0F);
        CompoundTag destroyedTag = new CompoundTag();
        destroyed.write(destroyedTag, h.getLevel().registryAccess(), false);
        TestWalkerCore reloadedDestroyed = new TestWalkerCore(pos);
        reloadedDestroyed.read(destroyedTag, h.getLevel().registryAccess(), false);
        CombatWalkerAccess reloadedAccess = (CombatWalkerAccess) reloadedDestroyed;
        if (!reloadedAccess.isCombatWalker() || !reloadedAccess.getCombatWalkerState().isDestroyed()) {
            h.fail("destroyed state did not persist");
            return;
        }

        TestWalkerCore plain = new TestWalkerCore(pos);
        plain.read(new CompoundTag(), h.getLevel().registryAccess(), false);
        if (((CombatWalkerAccess) plain).isCombatWalker()) {
            h.fail("unconverted walker became combat after reading empty tag");
            return;
        }
        h.succeed();
    }

    @GameTest(template = "chair_test", batch = "combat_walker")
    public static void combatWalkerCoreReplacesAttributes(GameTestHelper h) {
        BlockPos pos = h.absolutePos(new BlockPos(1, 1, 1));
        TestWalkerCore core = new TestWalkerCore(pos);
        CombatWalkerAccess access = (CombatWalkerAccess) core;
        access.convertToCombatWalker();
        CombatWalkerState state = access.getCombatWalkerState();
        if (state == null) {
            h.fail("combat state missing after conversion");
            return;
        }
        if (!access.getInstalledCore().isEmpty()) {
            h.fail("fresh combat walker must not have an installed core");
            return;
        }

        // Inserting the heavy core overwrites damaged attributes with the core's values.
        state.hurt(7.0D);
        state.setHeat(5.0D);
        access.setInstalledCore(new ItemStack(ModRegistry.COMBAT_WALKER_CORE_HEAVY.get()));
        if (!access.getInstalledCore().is(ModRegistry.COMBAT_WALKER_CORE_HEAVY.get())) {
            h.fail("heavy core was not stored in the core slot");
            return;
        }
        checkStat(h, "heavy health", state.shield(), 32.0);
        checkStat(h, "heavy maxHealth", state.maxShield(), 32.0);
        checkStat(h, "heavy armor", state.armor(), 40.0);
        checkStat(h, "heavy maxArmor", state.maxArmor(), 40.0);
        checkStat(h, "heavy capacitance", state.capacitance(), 16.0);
        checkStat(h, "heavy maxCapacitance", state.maxCapacitance(), 16.0);
        checkStat(h, "heavy heat", state.heat(), 0.0);
        checkStat(h, "heavy maxHeat", state.maxHeat(), 30.0);
        checkStat(h, "heavy powerGrid load", state.powerGrid(), 0.0);
        checkStat(h, "heavy maxPowerGrid", state.maxPowerGrid(), 24.0);
        checkStat(h, "heavy cpu load", state.cpu(), 0.0);
        checkStat(h, "heavy maxCpu", state.maxCpu(), 14.0);

        // Swapping in another core replaces every attribute again.
        access.setInstalledCore(new ItemStack(ModRegistry.COMBAT_WALKER_CORE_EXPERIMENTAL.get()));
        if (!access.getInstalledCore().is(ModRegistry.COMBAT_WALKER_CORE_EXPERIMENTAL.get())) {
            h.fail("experimental core did not replace the heavy core");
            return;
        }
        checkStat(h, "experimental health", state.shield(), 14.0);
        checkStat(h, "experimental maxHealth", state.maxShield(), 14.0);
        checkStat(h, "experimental armor", state.armor(), 10.0);
        checkStat(h, "experimental maxArmor", state.maxArmor(), 10.0);
        checkStat(h, "experimental capacitance", state.capacitance(), 42.0);
        checkStat(h, "experimental maxCapacitance", state.maxCapacitance(), 42.0);
        checkStat(h, "experimental heat", state.heat(), 0.0);
        checkStat(h, "experimental maxHeat", state.maxHeat(), 36.0);
        checkStat(h, "experimental powerGrid load", state.powerGrid(), 0.0);
        checkStat(h, "experimental maxPowerGrid", state.maxPowerGrid(), 38.0);
        checkStat(h, "experimental cpu load", state.cpu(), 0.0);
        checkStat(h, "experimental maxCpu", state.maxCpu(), 44.0);

        // Removing the core clears the slot but keeps the current attributes.
        state.hurt(5.0D);
        access.setInstalledCore(ItemStack.EMPTY);
        if (!access.getInstalledCore().isEmpty()) {
            h.fail("removing the core did not clear the slot");
            return;
        }
        checkStat(h, "health after core removal", state.shield(), 9.0);
        checkStat(h, "maxHealth after core removal", state.maxShield(), 14.0);

        // The installed core and the damaged attributes both persist on the walker.
        access.setInstalledCore(new ItemStack(ModRegistry.COMBAT_WALKER_CORE_LIGHT.get()));
        state.hurt(3.0D);
        CompoundTag tag = new CompoundTag();
        core.write(tag, h.getLevel().registryAccess(), false);
        TestWalkerCore reloaded = new TestWalkerCore(pos);
        reloaded.read(tag, h.getLevel().registryAccess(), false);
        CombatWalkerAccess reloadedAccess = (CombatWalkerAccess) reloaded;
        if (!reloadedAccess.getInstalledCore().is(ModRegistry.COMBAT_WALKER_CORE_LIGHT.get())) {
            h.fail("installed core did not persist");
            return;
        }
        CombatWalkerState reloadedState = reloadedAccess.getCombatWalkerState();
        if (reloadedState == null) {
            h.fail("combat state missing after reload");
            return;
        }
        checkStat(h, "light health after reload", reloadedState.shield(), 13.0);
        checkStat(h, "light maxHealth after reload", reloadedState.maxShield(), 16.0);
        checkStat(h, "light armor after reload", reloadedState.armor(), 12.0);
        checkStat(h, "light maxArmor after reload", reloadedState.maxArmor(), 12.0);
        checkStat(h, "light maxHeat after reload", reloadedState.maxHeat(), 16.0);
        checkStat(h, "light powerGrid load after reload", reloadedState.powerGrid(), 0.0);
        checkStat(h, "light maxPowerGrid after reload", reloadedState.maxPowerGrid(), 16.0);
        checkStat(h, "light cpu load after reload", reloadedState.cpu(), 0.0);
        checkStat(h, "light maxCpu after reload", reloadedState.maxCpu(), 26.0);
        h.succeed();
    }

    @GameTest(template = "walker_arena", timeoutTicks = 600, batch = "combat_walker")
    public static void combatWalkerControllerPlacementAndDeath(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos pad = flatPad(level, 63);
        String build = DemoWalkers.build(level, pad.above(), Direction.SOUTH,
                DemoWalkers.Type.BUILT_BIPED, pad.getY() + 1).getString();

        h.startSequence().thenExecuteFor(80, () -> {
        }).thenExecute(() -> {
            SubLevel sub = find(h, pad);
            WalkerCoreBlockEntity core = sub == null ? null : coreAt(level, sub);
            if (sub == null || core == null) {
                h.fail("assembled walker missing: " + build);
                return;
            }
            Direction placeDir = null;
            BlockPos placePos = null;
            for (Direction dir : Direction.values()) {
                BlockPos candidate = core.getBlockPos().relative(dir);
                if (level.getBlockState(candidate).isAir()
                        && Sable.HELPER.getContaining(level, candidate) == sub) {
                    placeDir = dir;
                    placePos = candidate;
                    break;
                }
            }
            if (placeDir == null) {
                h.fail("no free walker block adjacent to core at " + core.getBlockPos());
                return;
            }
            if (core instanceof CombatWalkerAccess access && access.isCombatWalker()) {
                h.fail("walker should not start as combat walker");
                return;
            }

            Player player = h.makeMockPlayer(GameType.SURVIVAL);
            player.setPos(core.getBlockPos().getX() + 0.5, core.getBlockPos().getY() + 0.5,
                    core.getBlockPos().getZ() + 0.5);
            player.setItemInHand(InteractionHand.MAIN_HAND,
                    new ItemStack(ModRegistry.COMBAT_WALKER_CONTROLLER_ITEM.get()));
            UseOnContext context = new UseOnContext(player, InteractionHand.MAIN_HAND,
                    new BlockHitResult(Vec3.atCenterOf(core.getBlockPos()), placeDir,
                            core.getBlockPos(), false));
            InteractionResult result = ModRegistry.COMBAT_WALKER_CONTROLLER_ITEM.get().useOn(context);
            if (!result.consumesAction()) {
                h.fail("controller placement failed: " + result);
                return;
            }
            if (!level.getBlockState(placePos).is(ModRegistry.COMBAT_WALKER_CONTROLLER.get())) {
                h.fail("controller block was not placed at " + placePos);
                return;
            }
            if (!(core instanceof CombatWalkerAccess access) || !access.isCombatWalker()) {
                h.fail("placing controller did not convert the walker into a combat walker");
                return;
            }
            CombatWalkerState state = access.getCombatWalkerState();

            // A control chair inside the walker resolves the combat walker for pilot HUD sync.
            BlockPos chairPos = null;
            for (Direction dir : Direction.values()) {
                BlockPos candidate = core.getBlockPos().relative(dir);
                if (!candidate.equals(placePos)
                        && level.getBlockState(candidate).isAir()
                        && Sable.HELPER.getContaining(level, candidate) == sub) {
                    chairPos = candidate;
                    break;
                }
            }
            if (chairPos == null) {
                h.fail("no free walker block for control chair near " + core.getBlockPos());
                return;
            }
            level.setBlockAndUpdate(chairPos, ModRegistry.CONTROL_CHAIR.get().defaultBlockState());
            CombatWalkerPilotHudPayload hud = CombatWalkerPilotHudPayload.forChair(level, chairPos);
            if (!hud.active() || Double.compare(hud.armor(), 20.0) != 0
                    || Double.compare(hud.shield(), 20.0) != 0
                    || Double.compare(hud.capacitance(), 20.0) != 0
                    || Double.compare(hud.heat(), 0.0) != 0) {
                h.fail("pilot HUD payload for chair did not match combat walker state");
                return;
            }
            checkStat(h, "converted armor", state.armor(), 20.0);
            checkStat(h, "converted shield", state.shield(), 20.0);
            checkStat(h, "converted capacitance", state.capacitance(), 20.0);
        checkStat(h, "converted cpu load", state.cpu(), 0.0);
        checkStat(h, "converted maxCpu", state.maxCpu(), 20.0);
        checkStat(h, "converted powerGrid load", state.powerGrid(), 0.0);
        checkStat(h, "converted maxPowerGrid", state.maxPowerGrid(), 20.0);

            // Construction mode defaults ON: no protection, no armor/shield loss.
            if (!state.isConstructionMode() || CombatWalkerProtection.isProtected(level, core.getBlockPos())) {
                h.fail("construction mode must default ON with blocks unprotected");
                return;
            }
            if (access.damageCombatWalker(10.0F)) {
                h.fail("construction mode ON must not reduce armor/shield");
                return;
            }
            checkStat(h, "shield in construction mode", state.shield(), 20.0);
            checkStat(h, "armor in construction mode", state.armor(), 20.0);

            access.setConstructionMode(false);
            if (state.isConstructionMode() || !CombatWalkerProtection.isProtected(level, core.getBlockPos())) {
                h.fail("construction mode OFF must protect walker blocks");
                return;
            }
            BlockPos protectedPos = core.getBlockPos();
            if (level.destroyBlock(protectedPos, false)) {
                h.fail("protected walker block was destroyed");
                return;
            }
            if (level.getBlockState(protectedPos).isAir()) {
                h.fail("protected walker block disappeared");
                return;
            }
            // Legs are separate Sable sub-levels; the owning walker core must still be found.
            if (!core.legs.isEmpty() && !core.legs.get(0).built.segments.isEmpty()) {
                ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
                SubLevel legSub = container == null ? null
                        : container.getSubLevel(core.legs.get(0).built.segments.get(0));
                BlockPos legPos = legSub == null ? null : findAnyBlockEntityPos(level, legSub);
                if (legPos != null) {
                    if (CombatWalkerControllerBlock.findWalkerCore(level, legPos) != core) {
                        h.fail("walker core not found from leg sub-level " + legSub.getUniqueId());
                        return;
                    }
                    if (!CombatWalkerProtection.isProtected(level, legPos)
                            || level.destroyBlock(legPos, false)) {
                        h.fail("leg block was not protected by construction mode OFF");
                        return;
                    }
                }
            }

            // Shield takes damage first; armor stays intact.
            access.damageCombatWalker(10.0F);
            checkStat(h, "shield after 10 damage", state.shield(), 10.0);
            checkStat(h, "armor after 10 damage", state.armor(), 20.0);
        }).thenExecuteFor(20, () -> {
        }).thenExecute(() -> {
            SubLevel sub = find(h, pad);
            WalkerCoreBlockEntity core = sub == null ? null : coreAt(level, sub);
            if (sub == null || core == null) {
                h.fail("walker disappeared before destruction check");
                return;
            }
            if (!(core instanceof CombatWalkerAccess access) || !access.isCombatWalker()) {
                h.fail("combat state lost on walker");
                return;
            }
            CombatWalkerState state = access.getCombatWalkerState();
            // 20 ticks of regeneration (0.2/s); armor must stay at 20.
            double expectedShield = 10.2;
            if (Math.abs(state.shield() - expectedShield) > 0.06) {
                h.fail("shield regeneration wrong after 1s: expected ~" + expectedShield
                        + " got " + state.shield());
                return;
            }
            checkStat(h, "armor after regen", state.armor(), 20.0);

            // Depleting armor destroys the walker and removes its Sable structure.
            access.damageCombatWalker(1000.0F);
            if (!state.isDestroyed()) {
                h.fail("armor depletion did not destroy combat walker");
                return;
            }
        }).thenIdle(40).thenExecute(() -> {
            SubLevel sub = find(h, pad);
            ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
            if (sub != null && !sub.isRemoved() && container != null
                    && container.getSubLevel(sub.getUniqueId()) != null) {
                h.fail("destroyed combat walker structure was not removed");
                return;
            }
            forceChunks(level, pad, false);
            h.succeed();
        });
    }

    private static void checkStat(GameTestHelper h, String name, double actual, double expected) {
        if (Math.abs(actual - expected) > EPS) {
            h.fail(name + " mismatch: expected " + expected + " got " + actual);
        }
    }

    private static BlockPos flatPad(ServerLevel level, int slot) {
        BlockPos pad = new BlockPos(slot * 96, 100, 0);
        forceChunks(level, pad, true);
        for (int x = -24; x < 24; x++) {
            for (int z = -24; z < 120; z++) {
                level.setBlock(pad.offset(x, 0, z), Blocks.STONE.defaultBlockState(), 3);
                for (int y = 1; y < 24; y++) {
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

    @Nullable
    private static SubLevel find(GameTestHelper h, BlockPos pad) {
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

    @Nullable
    private static BlockPos findAnyBlockEntityPos(ServerLevel level, SubLevel sub) {
        for (PlotChunkHolder holder : sub.getPlot().getLoadedChunks()) {
            for (net.minecraft.world.level.block.entity.BlockEntity be
                    : holder.getChunk().getBlockEntities().values()) {
                if (!level.getBlockState(be.getBlockPos()).isAir()) {
                    return be.getBlockPos();
                }
            }
        }
        return null;
    }
}
