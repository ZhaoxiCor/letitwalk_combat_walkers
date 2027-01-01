package com.combatwalkers.gametest;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.content.CombatWalkerAccess;
import com.combatwalkers.content.CombatWalkerControllerBlock;
import com.combatwalkers.content.CombatWalkerControllerMenu;
import com.combatwalkers.content.CombatWalkerCoreItem;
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
        checkStat(h, "armor", state.armor(), 200.0);
        checkStat(h, "maxArmor", state.maxArmor(), 200.0);
        checkStat(h, "shield", state.shield(), 200.0);
        checkStat(h, "maxShield", state.maxShield(), 200.0);
        checkStat(h, "capacitance", state.capacitance(), 10.0);
        checkStat(h, "maxCapacitance", state.maxCapacitance(), 10.0);
        checkStat(h, "cpu", state.cpu(), 0.0);
        checkStat(h, "maxCpu", state.maxCpu(), 10.0);
        checkStat(h, "powerGrid", state.powerGrid(), 0.0);
        checkStat(h, "maxPowerGrid", state.maxPowerGrid(), 10.0);
        checkStat(h, "heat", state.heat(), 0.0);
        checkStat(h, "maxHeat", state.maxHeat(), 10.0);
        if (state.maxSpeedGear() != 1) {
            h.fail("fresh controller max speed gear must be 1, got " + state.maxSpeedGear());
            return;
        }
        if (CombatWalkerPilotHudPayload.forState(null).active()
                || !CombatWalkerPilotHudPayload.forState(state).active()) {
            h.fail("pilot HUD payload active flag mismatch");
            return;
        }
        if (!state.setHeat(5.0D) || !state.addHeat(2.5D) || state.heat() != 7.5D) {
            h.fail("heat add/set did not update");
            return;
        }
        if (state.isOverheated()) {
            h.fail("warming up below full heat must not engage protection");
            return;
        }
        state.addHeat(100.0D);
        checkStat(h, "heat clamped", state.heat(), 10.0);
        if (!CombatWalkerPilotHudPayload.forState(state).overheated()) {
            h.fail("full heat must engage protection and warn the pilot");
            return;
        }
        state.setHeat(10.0D);
        for (int i = 0; i < CombatWalkerState.TICKS_PER_SECOND; i++) {
            state.tickHeat(false);
        }
        checkStat(h, "heat after 1s base dissipation", state.heat(), 9.9);
        CombatWalkerState cooling = CombatWalkerState.load(state.save(new CompoundTag()));
        // Cool from 9.9 to 8.0 at 0.1 per second.
        for (int i = 0; i < 19 * CombatWalkerState.TICKS_PER_SECOND; i++) {
            cooling.tickHeat(false);
        }
        checkStat(h, "cooling to 80% capacity", cooling.heat(), 8.0);
        if (!cooling.isOverheated()) {
            h.fail("protection must survive reload and stay engaged at exactly 80% heat");
            return;
        }
        cooling.tickHeat(false);
        if (CombatWalkerPilotHudPayload.forState(cooling).overheated()) {
            h.fail("protection must release below 80% heat");
            return;
        }
        state.setHeat(5.0D);
        for (int i = 0; i < CombatWalkerState.TICKS_PER_SECOND; i++) {
            state.tickHeat(true);
        }
        checkStat(h, "heat after 1s gallop", state.heat(), 5.65);
        checkStat(h, "capacitance before drain", state.capacitance(), 10.0);
        state.addCapacitance(-5.0D);
        checkStat(h, "capacitance after drain", state.capacitance(), 5.0);
        for (int i = 0; i < CombatWalkerState.TICKS_PER_SECOND; i++) {
            state.tickCapacitorRecharge();
        }
        checkStat(h, "capacitance after 1s base recharge", state.capacitance(), 5.1);
        for (int i = 0; i < 50 * CombatWalkerState.TICKS_PER_SECOND; i++) {
            state.tickCapacitorRecharge();
        }
        checkStat(h, "capacitance after passive recharge clamped", state.capacitance(), 10.0);
        if (state.needsCapacitorCharge()) {
            h.fail("full capacitor must not need a charge");
            return;
        }
        state.setHeat(5.0D);
        state.addBurstHeat(0.5D);
        checkStat(h, "heat after half-charge burst", state.heat(), 6.0);
        state.setHeat(9.0D);
        state.addBurstHeat(1.0D);
        checkStat(h, "heat after full burst clamped", state.heat(), 10.0);
        state.setHeat(0.0D);
        if (state.isDestroyed()) {
            h.fail("fresh combat walker must not be destroyed");
            return;
        }
        if (!state.isConstructionMode()) {
            h.fail("construction mode must default to ON");
            return;
        }
        if (access.damageCombatWalker(100.0F)) {
            h.fail("construction mode ON must block all damage");
            return;
        }
        checkStat(h, "shield after blocked damage", state.shield(), 200.0);
        checkStat(h, "armor after blocked damage", state.armor(), 200.0);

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
            if (access.damageCombatWalker(100.0F, immune)) {
                h.fail("immune damage was applied: " + immune.typeHolder().unwrapKey());
                return;
            }
        }
        if (CombatWalkerProtection.isImmuneDamage(sources.generic())) {
            h.fail("generic damage must not be immune");
            return;
        }
        checkStat(h, "shield after immune damage", state.shield(), 200.0);
        checkStat(h, "armor after immune damage", state.armor(), 200.0);

        if (!access.damageCombatWalker(100.0F)) {
            h.fail("damage was not applied");
            return;
        }
        checkStat(h, "shield after 100 damage", state.shield(), 100.0);
        checkStat(h, "armor after 100 damage", state.armor(), 200.0);

        // 100 shield absorbed, 60 overflows into armor.
        access.damageCombatWalker(160.0F);
        checkStat(h, "shield after 160 damage", state.shield(), 0.0);
        checkStat(h, "armor after 160 damage", state.armor(), 140.0);

        // Shield regenerates 4 points per second (20 ticks). Armor stays unchanged.
        for (int i = 0; i < CombatWalkerState.TICKS_PER_SECOND; i++) {
            state.tickRegen();
        }
        checkStat(h, "shield after 1s regen", state.shield(), 4.0);
        checkStat(h, "armor after 1s regen", state.armor(), 140.0);

        // While shield is present armor is untouched; overflow only applies once shield is gone.
        access.damageCombatWalker(2.0F);
        checkStat(h, "shield after 2 damage", state.shield(), 2.0);
        checkStat(h, "armor after 2 damage", state.armor(), 140.0);
        access.damageCombatWalker(2.0F);
        checkStat(h, "shield after shield break", state.shield(), 0.0);
        checkStat(h, "armor after shield break", state.armor(), 140.0);

        access.damageCombatWalker(100.0F);
        checkStat(h, "armor before death", state.armor(), 40.0);
        if (state.isDestroyed()) {
            h.fail("walker destroyed while armor remained");
            return;
        }
        for (int i = 0; i < 100; i++) {
            state.tickRegen();
        }
        checkStat(h, "shield after 5s regen", state.shield(), 20.0);
        checkStat(h, "armor stays unhealed", state.armor(), 40.0);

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
        savedAccess.damageCombatWalker(140.0F);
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
        checkStat(h, "loaded shield", loadedState.shield(), 60.0);
        checkStat(h, "loaded armor", loadedState.armor(), 200.0);
        checkStat(h, "loaded maxCpu", loadedState.maxCpu(), 10.0);
        checkStat(h, "loaded maxPowerGrid", loadedState.maxPowerGrid(), 10.0);
        checkStat(h, "loaded cpu load", loadedState.cpu(), 0.0);
        checkStat(h, "loaded powerGrid load", loadedState.powerGrid(), 0.0);
        checkStat(h, "loaded maxCapacitance", loadedState.maxCapacitance(), 10.0);
        checkStat(h, "loaded heat", loadedState.heat(), 7.5);
        checkStat(h, "loaded maxHeat", loadedState.maxHeat(), 10.0);
        if (loadedState.maxSpeedGear() != 1) {
            h.fail("controller max speed gear did not persist: " + loadedState.maxSpeedGear());
            return;
        }
        if (loadedState.isConstructionMode()) {
            h.fail("construction mode OFF did not persist");
            return;
        }
        if (!CombatWalkerState.load(new CompoundTag()).isConstructionMode()) {
            h.fail("construction mode must default to ON when tag is missing");
            return;
        }
        // Pre-version-3 saves used the old 20-point baseline and overwrote current
        // values on core install. They migrate to the new controller defaults.
        CompoundTag legacyTag = new CompoundTag();
        legacyTag.putInt("StatModelVersion", 2);
        legacyTag.putDouble("Armor", 17.0D);
        legacyTag.putDouble("MaxArmor", 20.0D);
        legacyTag.putDouble("Shield", 7.5D);
        legacyTag.putDouble("MaxShield", 20.0D);
        legacyTag.putDouble("Capacitance", 20.0D);
        legacyTag.putDouble("MaxCapacitance", 20.0D);
        legacyTag.putDouble("Heat", 11.0D);
        legacyTag.putDouble("MaxHeat", 20.0D);
        legacyTag.putDouble("PowerGrid", 20.0D);
        legacyTag.putDouble("Cpu", 20.0D);
        legacyTag.putDouble("MaxPowerGrid", 24.0D);
        legacyTag.putDouble("MaxCpu", 26.0D);
        legacyTag.putBoolean("ConstructionMode", false);
        CombatWalkerState migrated = CombatWalkerState.load(legacyTag);
        checkStat(h, "legacy armor reset", migrated.armor(), 200.0);
        checkStat(h, "legacy maxArmor reset", migrated.maxArmor(), 200.0);
        checkStat(h, "legacy shield reset", migrated.shield(), 200.0);
        checkStat(h, "legacy heat reset", migrated.heat(), 0.0);
        checkStat(h, "legacy powerGrid load reset", migrated.powerGrid(), 0.0);
        checkStat(h, "legacy cpu load reset", migrated.cpu(), 0.0);
        checkStat(h, "legacy maxPowerGrid reset", migrated.maxPowerGrid(), 10.0);
        checkStat(h, "legacy maxCpu reset", migrated.maxCpu(), 10.0);
        checkStat(h, "legacy maxHeat reset", migrated.maxHeat(), 10.0);
        if (migrated.maxSpeedGear() != 1) {
            h.fail("legacy migration did not restore gear limit 1: " + migrated.maxSpeedGear());
            return;
        }
        if (migrated.isConstructionMode()) {
            h.fail("legacy migration must keep construction mode OFF");
            return;
        }
        // A damaged v3 light walker scales once, retaining loads and gear ceiling.
        CompoundTag loadedTag = new CompoundTag();
        loadedTag.putInt("StatModelVersion", 3);
        loadedTag.putDouble("Armor", 6.0D);
        loadedTag.putDouble("MaxArmor", 12.0D);
        loadedTag.putDouble("Shield", 4.0D);
        loadedTag.putDouble("MaxShield", 16.0D);
        loadedTag.putDouble("PowerGrid", 7.5D);
        loadedTag.putDouble("MaxPowerGrid", 24.0D);
        loadedTag.putDouble("Cpu", 3.25D);
        loadedTag.putDouble("MaxCpu", 26.0D);
        loadedTag.putInt("MaxSpeedGear", 4);
        CombatWalkerState loadRoundTrip = CombatWalkerState.load(
                CombatWalkerState.load(loadedTag).save(new CompoundTag()));
        checkStat(h, "migrated armor", loadRoundTrip.armor(), 120.0);
        checkStat(h, "migrated maxArmor", loadRoundTrip.maxArmor(), 240.0);
        checkStat(h, "migrated shield", loadRoundTrip.shield(), 80.0);
        checkStat(h, "migrated maxShield", loadRoundTrip.maxShield(), 320.0);
        checkStat(h, "versioned powerGrid load kept", loadRoundTrip.powerGrid(), 7.5);
        checkStat(h, "versioned cpu load kept", loadRoundTrip.cpu(), 3.25);
        checkStat(h, "versioned maxPowerGrid kept", loadRoundTrip.maxPowerGrid(), 24.0);
        checkStat(h, "versioned maxCpu kept", loadRoundTrip.maxCpu(), 26.0);
        if (loadRoundTrip.maxSpeedGear() != 4) {
            h.fail("versioned speed gear ceiling was not preserved: " + loadRoundTrip.maxSpeedGear());
            return;
        }

        loadedTag.putDouble("MaxArmor", 35.0D);
        CombatWalkerState custom = CombatWalkerState.load(loadedTag);
        checkStat(h, "custom v3 armor preserved", custom.armor(), 6.0);
        checkStat(h, "custom v3 armor capacity preserved", custom.maxArmor(), 35.0);
        checkStat(h, "custom v3 shield preserved", custom.shield(), 4.0);

        // Controller menu carries the walker's state and toggles.
        Player menuPlayer = h.makeMockPlayer(GameType.SURVIVAL);
        CombatWalkerControllerMenu menu = new CombatWalkerControllerMenu(1, menuPlayer.getInventory(),
                pos, state, false);
        if (!pos.equals(menu.controllerPos()) || menu.constructionMode() || menu.gaitOptimization()
                || menu.rememberWalkKeys()) {
            h.fail("controller menu flags mismatch");
            return;
        }

        // Live sync updates the menu shown by the controller screen.
        CombatWalkerState liveState = new CombatWalkerState();
        CombatWalkerControllerMenu liveMenu = new CombatWalkerControllerMenu(2, menuPlayer.getInventory(),
                pos, liveState, true);
        liveState.setConstructionMode(false);
        liveState.setHeat(4.5D);
        liveState.hurt(140.0D);
        liveMenu.applySyncedState(liveState.isConstructionMode(), true, true,
                liveState.isDestroyed(),
                liveState.armor(), liveState.maxArmor(), liveState.shield(), liveState.maxShield(),
                liveState.capacitance(), liveState.maxCapacitance(), liveState.cpu(), liveState.maxCpu(),
                liveState.powerGrid(), liveState.maxPowerGrid(), liveState.heat(), liveState.maxHeat(),
                liveState.maxSpeedGear());
        checkStat(h, "live menu shield", liveMenu.shield(), 60.0);
        checkStat(h, "live menu armor", liveMenu.armor(), 200.0);
        checkStat(h, "live menu heat", liveMenu.heat(), 4.5);
        if (liveMenu.constructionMode() || liveMenu.destroyed() || !liveMenu.gaitOptimization()
                || !liveMenu.rememberWalkKeys() || !liveMenu.syncPayload().rememberWalkKeys()) {
            h.fail("live menu flags were not updated by sync");
            return;
        }
        if (Double.compare(liveMenu.syncPayload().shield(), 60.0) != 0
                || Double.compare(liveMenu.syncPayload().heat(), 4.5) != 0) {
            h.fail("sync payload did not carry the live shield/heat values");
            return;
        }
        CombatWalkerPilotHudPayload pilotPayload = CombatWalkerPilotHudPayload.forState(liveState);
        if (!pilotPayload.active() || Double.compare(pilotPayload.shield(), 60.0) != 0
                || Double.compare(pilotPayload.heat(), 4.5) != 0 || pilotPayload.fireControlUnlocked()) {
            h.fail("pilot HUD payload did not carry live combat stats or fire control state");
            return;
        }
        if (liveMenu.maxSpeedGear() != liveState.maxSpeedGear()
                || liveMenu.syncPayload().maxSpeedGear() != liveState.maxSpeedGear()
                || pilotPayload.maxSpeedGear() != liveState.maxSpeedGear()) {
            h.fail("speed gear ceiling was not carried by controller/HUD sync");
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
        if (WalkerPoseAccess.rememberWalkKeys(poseCore)) {
            h.fail("enabling gait optimization must not enable remembered walking");
            return;
        }
        WalkerPoseAccess.applyRememberWalkKeys(poseCore, true);
        CompoundTag poseTag = new CompoundTag();
        poseCore.write(poseTag, h.getLevel().registryAccess(), true);
        TestWalkerCore poseRestored = new TestWalkerCore(pos);
        poseRestored.read(poseTag, h.getLevel().registryAccess(), true);
        if (WalkerPoseAccess.torsoHeightStabilized(poseRestored) || !WalkerPoseAccess.rememberWalkKeys(poseRestored)) {
            h.fail("walker gait and walk-key settings were not persisted in block entity data");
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
        destroyedAccess.damageCombatWalker(500.0F);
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
    public static void combatWalkerCoreCapacityRules(GameTestHelper h) {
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

        // No core: only displayed speed gear 1 (stock index 0) may be requested.
        if (core.gear != 0) {
            h.fail("conversion did not clamp stock gear to index 0: " + core.gear);
            return;
        }
        core.receiveInput(1025, 100L); // forward + requested displayed gear 5
        if (core.input != (1 | (0 << 8))) {
            h.fail("no-core input was not capped to gear 1: " + core.input);
            return;
        }

        // Installing the heavy core raises only ceilings: damage, heat and loads stay.
        state.hurt(140.0D);
        state.setHeat(5.0D);
        core.gear = 4; // pretend the walker was physically in gear 5 before installing
        access.setInstalledCore(new ItemStack(ModRegistry.COMBAT_WALKER_CORE_HEAVY.get()));
        if (!access.getInstalledCore().is(ModRegistry.COMBAT_WALKER_CORE_HEAVY.get())) {
            h.fail("heavy core was not stored in the core slot");
            return;
        }
        checkStat(h, "heavy retained damaged shield", state.shield(), 60.0);
        checkStat(h, "heavy maxHealth", state.maxShield(), 640.0);
        checkStat(h, "heavy retained armor", state.armor(), 200.0);
        checkStat(h, "heavy maxArmor", state.maxArmor(), 800.0);
        checkStat(h, "heavy retained capacitance", state.capacitance(), 10.0);
        checkStat(h, "heavy maxCapacitance", state.maxCapacitance(), 16.0);
        checkStat(h, "heavy retained heat", state.heat(), 5.0);
        checkStat(h, "heavy maxHeat", state.maxHeat(), 30.0);
        checkStat(h, "heavy powerGrid load", state.powerGrid(), 0.0);
        checkStat(h, "heavy maxPowerGrid", state.maxPowerGrid(), 24.0);
        checkStat(h, "heavy cpu load", state.cpu(), 0.0);
        checkStat(h, "heavy maxCpu", state.maxCpu(), 14.0);
        if (state.maxSpeedGear() != 2 || core.gear != 1) {
            h.fail("heavy core gear limit/current gear wrong: max=" + state.maxSpeedGear()
                    + " gearIndex=" + core.gear);
            return;
        }
        core.receiveInput(1025, 101L);
        if (core.input != (1 | (1 << 8))) {
            h.fail("heavy core input was not capped to displayed gear 2: " + core.input);
            return;
        }

        // Swapping cores changes ceilings again, never refilling current values.
        access.setInstalledCore(new ItemStack(ModRegistry.COMBAT_WALKER_CORE_EXPERIMENTAL.get()));
        if (!access.getInstalledCore().is(ModRegistry.COMBAT_WALKER_CORE_EXPERIMENTAL.get())) {
            h.fail("experimental core did not replace the heavy core");
            return;
        }
        checkStat(h, "experimental retained shield", state.shield(), 60.0);
        checkStat(h, "experimental maxHealth", state.maxShield(), 280.0);
        checkStat(h, "experimental armor", state.armor(), 200.0);
        checkStat(h, "experimental maxArmor", state.maxArmor(), 200.0);
        checkStat(h, "experimental retained capacitance", state.capacitance(), 10.0);
        checkStat(h, "experimental maxCapacitance", state.maxCapacitance(), 42.0);
        checkStat(h, "experimental retained heat", state.heat(), 5.0);
        checkStat(h, "experimental maxHeat", state.maxHeat(), 36.0);
        checkStat(h, "experimental powerGrid load", state.powerGrid(), 0.0);
        checkStat(h, "experimental maxPowerGrid", state.maxPowerGrid(), 38.0);
        checkStat(h, "experimental cpu load", state.cpu(), 0.0);
        checkStat(h, "experimental maxCpu", state.maxCpu(), 44.0);
        if (state.maxSpeedGear() != 5) {
            h.fail("experimental core must allow gear 5, got " + state.maxSpeedGear());
            return;
        }
        core.gear = 4;
        core.receiveInput(1025, 102L);
        if (core.input != 1025) {
            h.fail("experimental core should allow requested gear 5 bits: " + core.input);
            return;
        }

        // Removing the core restores every numeric value and gear to controller defaults.
        state.hurt(100.0D);
        state.setHeat(9.0D);
        access.setInstalledCore(ItemStack.EMPTY);
        if (!access.getInstalledCore().isEmpty()) {
            h.fail("removing the core did not clear the slot");
            return;
        }
        checkStat(h, "shield after core removal", state.shield(), 200.0);
        checkStat(h, "maxShield after core removal", state.maxShield(), 200.0);
        checkStat(h, "armor after core removal", state.armor(), 200.0);
        checkStat(h, "maxArmor after core removal", state.maxArmor(), 200.0);
        checkStat(h, "capacitance after core removal", state.capacitance(), 10.0);
        checkStat(h, "maxCapacitance after core removal", state.maxCapacitance(), 10.0);
        checkStat(h, "heat after core removal", state.heat(), 0.0);
        checkStat(h, "maxHeat after core removal", state.maxHeat(), 10.0);
        checkStat(h, "powerGrid after core removal", state.powerGrid(), 0.0);
        checkStat(h, "maxPowerGrid after core removal", state.maxPowerGrid(), 10.0);
        checkStat(h, "cpu after core removal", state.cpu(), 0.0);
        checkStat(h, "maxCpu after core removal", state.maxCpu(), 10.0);
        if (state.maxSpeedGear() != 1 || core.gear != 0 || core.input != (1 | (0 << 8))) {
            h.fail("core removal did not reset gear ceilings/input: max=" + state.maxSpeedGear()
                    + " gearIndex=" + core.gear + " input=" + core.input);
            return;
        }
        if (state.isDestroyed()) {
            h.fail("core removal did not restore a live walker");
            return;
        }

        // Installing after removal starts from baseline currents again; the installed
        // core, capped gear ceiling and damaged values all persist on the walker.
        access.setInstalledCore(new ItemStack(ModRegistry.COMBAT_WALKER_CORE_LIGHT.get()));
        state.hurt(60.0D);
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
        checkStat(h, "light health after reload", reloadedState.shield(), 140.0);
        checkStat(h, "light maxHealth after reload", reloadedState.maxShield(), 320.0);
        checkStat(h, "light armor after reload", reloadedState.armor(), 200.0);
        checkStat(h, "light maxArmor after reload", reloadedState.maxArmor(), 240.0);
        checkStat(h, "light capacitance after reload", reloadedState.capacitance(), 10.0);
        checkStat(h, "light maxCapacitance after reload", reloadedState.maxCapacitance(), 24.0);
        checkStat(h, "light maxHeat after reload", reloadedState.maxHeat(), 16.0);
        checkStat(h, "light powerGrid load after reload", reloadedState.powerGrid(), 0.0);
        checkStat(h, "light maxPowerGrid after reload", reloadedState.maxPowerGrid(), 16.0);
        checkStat(h, "light cpu load after reload", reloadedState.cpu(), 0.0);
        checkStat(h, "light maxCpu after reload", reloadedState.maxCpu(), 26.0);
        if (reloadedState.maxSpeedGear() != 4) {
            h.fail("light core gear ceiling did not persist: max=" + reloadedState.maxSpeedGear());
            return;
        }

        // A lower-cap core clamps only values that exceed its new ceilings; all
        // other currents stay exactly as they were.
        CombatWalkerCoreItem heavyItem = (CombatWalkerCoreItem) ModRegistry.COMBAT_WALKER_CORE_HEAVY.get();
        CombatWalkerCoreItem lightItem = (CombatWalkerCoreItem) ModRegistry.COMBAT_WALKER_CORE_LIGHT.get();
        CombatWalkerState high = new CombatWalkerState();
        high.installCoreProfile(heavyItem.profile());
        CompoundTag highTag = high.save(new CompoundTag());
        highTag.putDouble("Shield", 640.0D);
        highTag.putDouble("Armor", 800.0D);
        highTag.putDouble("Capacitance", 16.0D);
        highTag.putDouble("Heat", 25.0D);
        highTag.putDouble("PowerGrid", 24.0D);
        highTag.putDouble("Cpu", 14.0D);
        CombatWalkerState highLoaded = CombatWalkerState.load(highTag);
        highLoaded.installCoreProfile(lightItem.profile());
        checkStat(h, "clamped shield", highLoaded.shield(), 320.0);
        checkStat(h, "clamped armor", highLoaded.armor(), 240.0);
        checkStat(h, "unchanged capacitance", highLoaded.capacitance(), 16.0);
        checkStat(h, "clamped heat", highLoaded.heat(), 16.0);
        checkStat(h, "clamped powerGrid", highLoaded.powerGrid(), 16.0);
        checkStat(h, "unchanged cpu", highLoaded.cpu(), 14.0);
        checkStat(h, "light maxCapacitance", highLoaded.maxCapacitance(), 24.0);
        if (highLoaded.maxSpeedGear() != 4) {
            h.fail("light core capacity profile must allow gear 4, got " + highLoaded.maxSpeedGear());
            return;
        }

        // An upgraded walker that already had a core installed is migrated as if
        // that core had been installed under the new capacity-only rules.
        CompoundTag oldStateTag = new CompoundTag();
        oldStateTag.putInt("StatModelVersion", 2);
        oldStateTag.putDouble("Armor", 40.0D);
        oldStateTag.putDouble("MaxArmor", 40.0D);
        oldStateTag.putDouble("Shield", 32.0D);
        oldStateTag.putDouble("MaxShield", 32.0D);
        oldStateTag.putDouble("Capacitance", 16.0D);
        oldStateTag.putDouble("MaxCapacitance", 16.0D);
        oldStateTag.putDouble("Heat", 12.0D);
        oldStateTag.putDouble("MaxHeat", 30.0D);
        oldStateTag.putDouble("PowerGrid", 8.0D);
        oldStateTag.putDouble("MaxPowerGrid", 24.0D);
        oldStateTag.putDouble("Cpu", 6.0D);
        oldStateTag.putDouble("MaxCpu", 14.0D);
        CompoundTag legacyWalkerTag = new CompoundTag();
        legacyWalkerTag.put("cbwCombatState", oldStateTag);
        legacyWalkerTag.put("cbwInstalledCore",
                new ItemStack(ModRegistry.COMBAT_WALKER_CORE_HEAVY.get()).save(h.getLevel().registryAccess()));
        TestWalkerCore migratedCore = new TestWalkerCore(pos);
        migratedCore.read(legacyWalkerTag, h.getLevel().registryAccess(), false);
        CombatWalkerAccess migratedAccess = (CombatWalkerAccess) migratedCore;
        CombatWalkerState migratedState = migratedAccess.getCombatWalkerState();
        if (migratedState == null || !migratedAccess.getInstalledCore()
                .is(ModRegistry.COMBAT_WALKER_CORE_HEAVY.get())) {
            h.fail("legacy walker with installed core did not migrate its core");
            return;
        }
        checkStat(h, "migrated heavy current shield", migratedState.shield(), 200.0);
        checkStat(h, "migrated heavy current armor", migratedState.armor(), 200.0);
        checkStat(h, "migrated heavy current heat", migratedState.heat(), 0.0);
        checkStat(h, "migrated heavy current powerGrid", migratedState.powerGrid(), 0.0);
        checkStat(h, "migrated heavy current cpu", migratedState.cpu(), 0.0);
        checkStat(h, "migrated heavy maxShield", migratedState.maxShield(), 640.0);
        checkStat(h, "migrated heavy maxArmor", migratedState.maxArmor(), 800.0);
        checkStat(h, "migrated heavy maxCapacitance", migratedState.maxCapacitance(), 16.0);
        checkStat(h, "migrated heavy maxHeat", migratedState.maxHeat(), 30.0);
        checkStat(h, "migrated heavy maxPowerGrid", migratedState.maxPowerGrid(), 24.0);
        checkStat(h, "migrated heavy maxCpu", migratedState.maxCpu(), 14.0);
        if (migratedState.maxSpeedGear() != 2 || migratedCore.gear > 1) {
            h.fail("migrated heavy gear ceiling/physical gear wrong: max=" + migratedState.maxSpeedGear()
                    + " gearIndex=" + migratedCore.gear);
            return;
        }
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
            if (!hud.active() || Double.compare(hud.armor(), 200.0) != 0
                    || Double.compare(hud.shield(), 200.0) != 0
                    || Double.compare(hud.capacitance(), 10.0) != 0
                    || Double.compare(hud.heat(), 0.0) != 0) {
                h.fail("pilot HUD payload for chair did not match combat walker state");
                return;
            }
            checkStat(h, "converted armor", state.armor(), 200.0);
            checkStat(h, "converted shield", state.shield(), 200.0);
            checkStat(h, "converted capacitance", state.capacitance(), 10.0);
        checkStat(h, "converted cpu load", state.cpu(), 0.0);
        checkStat(h, "converted maxCpu", state.maxCpu(), 10.0);
        checkStat(h, "converted powerGrid load", state.powerGrid(), 0.0);
        checkStat(h, "converted maxPowerGrid", state.maxPowerGrid(), 10.0);
        if (state.maxSpeedGear() != 1) {
            h.fail("converted controller max gear must be 1, got " + state.maxSpeedGear());
            return;
        }

            // Construction mode defaults ON: no protection, no armor/shield loss.
            if (!state.isConstructionMode() || CombatWalkerProtection.isProtected(level, core.getBlockPos())) {
                h.fail("construction mode must default ON with blocks unprotected");
                return;
            }
            if (access.damageCombatWalker(200.0F)) {
                h.fail("construction mode ON must not reduce armor/shield");
                return;
            }
            checkStat(h, "shield in construction mode", state.shield(), 200.0);
            checkStat(h, "armor in construction mode", state.armor(), 200.0);

            access.setConstructionMode(false);
            if (state.isConstructionMode() || !CombatWalkerProtection.isProtected(level, core.getBlockPos())) {
                h.fail("construction mode OFF must protect walker blocks");
                return;
            }
            BlockPos protectedPos = core.getBlockPos();
            // Manual player mining: protection denies the break without turning
            // the probe into a damage channel (the block-change fallback only
            // charges non-player attack sources).
            if (level.destroyBlock(protectedPos, false, player, 512)) {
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
                            || level.destroyBlock(legPos, false, player, 512)) {
                        h.fail("leg block was not protected by construction mode OFF");
                        return;
                    }
                }
            }

            // Shield takes damage first; armor stays intact.
            access.damageCombatWalker(200.0F);
            checkStat(h, "shield after 200 damage", state.shield(), 0.0);
            checkStat(h, "armor after 200 damage", state.armor(), 200.0);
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
            // Allow one tick of timing variation on the assembled walker.
            double expectedShield = 4.0;
            if (Math.abs(state.shield() - expectedShield) > expectedShield / CombatWalkerState.TICKS_PER_SECOND + EPS) {
                h.fail("shield regeneration wrong after 1s: expected ~" + expectedShield
                        + " got " + state.shield());
                return;
            }
            checkStat(h, "armor after regen", state.armor(), 200.0);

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
