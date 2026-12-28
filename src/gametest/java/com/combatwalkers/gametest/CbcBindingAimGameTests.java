package com.combatwalkers.gametest;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.armament.compat.createbigcannons.CbcAimLead;
import com.combatwalkers.armament.compat.createbigcannons.CbcCannonHeadClassifier;
import com.combatwalkers.armament.compat.createbigcannons.CbcCannonMountStation;
import com.combatwalkers.armament.compat.createbigcannons.CbcCannonMountStationFactory;
import com.combatwalkers.armament.contract.ActivationMode;
import com.combatwalkers.armament.contract.AimIntent;
import com.combatwalkers.armament.contract.StationId;
import com.combatwalkers.armament.contract.StationReadout;
import com.combatwalkers.armament.contract.TriggerGroup;
import com.combatwalkers.armament.station.ArmamentStations;
import com.combatwalkers.content.CannonMountInfo;
import com.combatwalkers.content.FireAssignment;
import com.combatwalkers.content.WalkerWeaponState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import rbasamoyai.createbigcannons.cannon_control.cannon_mount.CannonMountBlockEntity;
import rbasamoyai.createbigcannons.munitions.big_cannon.propellant.BigCartridgeBlockItem;

import java.util.List;

/**
 * S2 focused tests that need no assembled cannon: cannon configuration NBT /
 * sanitisation / revision, the FireAssignment matrix and default/illegal
 * fallback, the pure lead rules of {@link CbcAimLead}, the vendor-neutral
 * catalog bridges and the station readout naming contract.
 */
@GameTestHolder(ModRegistry.MOD_ID)
@PrefixGameTestTemplate(false)
public final class CbcBindingAimGameTests {
    private static final String HUD = "hud.letitwalk_combat_walkers.cannon.";
    private static final String CBC = "createbigcannons";

    private CbcBindingAimGameTests() {
    }

    private static ResourceLocation cbc(String path) {
        return ResourceLocation.fromNamespaceAndPath(CBC, path);
    }

    private static ItemStack cbcItem(String path, int count) {
        return new ItemStack(BuiltInRegistries.ITEM.get(cbc(path)), count);
    }

    // ------------------------------------------------------------------
    // WalkerWeaponState.Cannons persistence
    // ------------------------------------------------------------------

    @GameTest(template = "chair_test", batch = "cbc_bindings")
    public static void cannonConfigRoundTripsSanitizesAndBumpsRevision(GameTestHelper h) {
        var registries = h.getLevel().registryAccess();
        BlockPos cannonA = new BlockPos(1, 2, 3);
        BlockPos cannonB = new BlockPos(1, 2, 4);
        BlockPos handPos = new BlockPos(0, 1, 0);
        BlockPos mountedPos = new BlockPos(0, 1, 1);
        BlockPos proxyPos = new BlockPos(0, 1, 2);

        WalkerWeaponState state = new WalkerWeaponState();
        if (!state.isEmpty() || state.cannonConfigRevision() != 0L || state.cannonEntry(cannonA) != null
                || state.cannonAssignment(cannonA) != null || !state.cannonAmmoFilter(cannonA).isEmpty()) {
            h.fail("fresh weapon state must start empty with revision 0 and no cannon entries");
            return;
        }
        if (state.setCannonAssignment(cannonA, null) || state.setCannonAmmoFilter(cannonA, ItemStack.EMPTY)
                || state.cannonConfigRevision() != 0L) {
            h.fail("clearing absent cannon configuration must be a no-op without a revision bump");
            return;
        }

        ItemStack supplied = new ItemStack(Items.ARROW, 5);
        if (!state.setCannonAssignment(cannonA, FireAssignment.AUTONOMOUS_2)
                || state.cannonConfigRevision() != 1L
                || state.setCannonAssignment(cannonA, FireAssignment.AUTONOMOUS_2)
                || state.cannonConfigRevision() != 1L || state.isEmpty()) {
            h.fail("saving an explicit cannon assignment must bump the revision once and make the state non-empty");
            return;
        }
        WalkerWeaponState.CannonEntry entryA = state.cannonEntry(cannonA);
        if (entryA == null || !entryA.pos().equals(cannonA)
                || entryA.assignment() != FireAssignment.AUTONOMOUS_2 || !entryA.ammoFilter().isEmpty()
                || !entryA.propellantFilter().isEmpty()) {
            h.fail("cannon entry must expose its position and saved assignment: " + entryA);
            return;
        }
        if (!state.setCannonAmmoFilter(cannonA, supplied) || state.cannonConfigRevision() != 2L
                || supplied.getCount() != 5) {
            h.fail("saving a cannon filter must bump the revision once and must not mutate the supplied stack");
            return;
        }
        ItemStack filterA = state.cannonAmmoFilter(cannonA);
        if (!filterA.is(Items.ARROW) || filterA.getCount() != 1) {
            h.fail("cannon ammo filter must be stored as a single-item copy: " + filterA);
            return;
        }
        filterA.setCount(9);
        if (state.cannonAmmoFilter(cannonA).getCount() != 1) {
            h.fail("mutating a returned filter copy must not change the stored filter");
            return;
        }
        if (state.setCannonAmmoFilter(cannonA, new ItemStack(Items.ARROW, 1))
                || state.setCannonAmmoFilter(cannonA, new ItemStack(Items.ARROW, 17))
                || state.cannonConfigRevision() != 2L) {
            h.fail("re-saving an equal filter (any count) must be a no-op");
            return;
        }
        ItemStack propellant = BigCartridgeBlockItem.getWithPower(2);
        if (!state.setCannonPropellantFilter(cannonA, propellant.copyWithCount(3))
                || state.cannonConfigRevision() != 3L || propellant.getCount() != 1) {
            h.fail("saving a positive propellant filter must bump the revision once without mutating the supplied stack");
            return;
        }
        ItemStack savedPropellant = state.cannonPropellantFilter(cannonA);
        if (!ItemStack.isSameItemSameComponents(savedPropellant, propellant) || savedPropellant.getCount() != 1) {
            h.fail("propellant filter must preserve item/components as a single-item copy: " + savedPropellant);
            return;
        }
        savedPropellant.setCount(9);
        if (state.cannonPropellantFilter(cannonA).getCount() != 1
                || state.setCannonPropellantFilter(cannonA, propellant.copyWithCount(19))
                || state.cannonConfigRevision() != 3L) {
            h.fail("returned propellant filter copies must be independent and equal filters (any count) are a no-op");
            return;
        }
        if (!state.setCannonAmmoFilter(cannonB, new ItemStack(Items.ARROW, 3))
                || state.cannonConfigRevision() != 4L) {
            h.fail("a filter-only cannon entry must be stored and bump the revision");
            return;
        }
        WalkerWeaponState.CannonEntry entryB = state.cannonEntry(cannonB);
        if (entryB == null || entryB.assignment() != null || !entryB.ammoFilter().is(Items.ARROW)
                || entryB.ammoFilter().getCount() != 1 || !entryB.propellantFilter().isEmpty()) {
            h.fail("filter-only cannon entry must keep a null assignment and a single-item filter: " + entryB);
            return;
        }

        // Existing hand/mounted/proxy configuration must keep saving and loading next to cannons.
        state.setWeapon(handPos, new ItemStack(Items.IRON_SWORD));
        // Legacy mounted/hand ghost marks are normalised to single-item copies by WalkerWeaponState (0.0.34).
        state.setMountedAmmoFilter(mountedPos, new ItemStack(Items.ARROW, 8));
        state.setProxyPos(proxyPos);
        CompoundTag saved = state.save(registries);
        if (!saved.contains("Cannons", Tag.TAG_LIST) || !saved.contains("Hands", Tag.TAG_LIST)
                || !saved.contains("Mounted", Tag.TAG_LIST) || !saved.contains("ProxyPos", Tag.TAG_LONG)
                || saved.getList("Cannons", Tag.TAG_COMPOUND).size() != 2) {
            h.fail("saved state must contain Cannons next to the unchanged Hands/Mounted/ProxyPos keys");
            return;
        }
        CompoundTag savedA = saved.getList("Cannons", Tag.TAG_COMPOUND).getCompound(0);
        if (!savedA.contains("Pos", Tag.TAG_LONG) || !savedA.contains("Assignment", Tag.TAG_STRING)
                || !"autonomous_2".equals(savedA.getString("Assignment"))
                || !savedA.contains("AmmoFilter", Tag.TAG_COMPOUND)
                || !savedA.contains("PropellantFilter", Tag.TAG_COMPOUND)) {
            h.fail("saved cannon entry must use Pos/Assignment/AmmoFilter/PropellantFilter: " + savedA);
            return;
        }
        WalkerWeaponState loaded = WalkerWeaponState.load(saved, registries);
        if (loaded.cannonConfigRevision() != 0L) {
            h.fail("cannonConfigRevision must start at zero after load and never be persisted");
            return;
        }
        if (loaded.cannonAssignment(cannonA) != FireAssignment.AUTONOMOUS_2
                || !loaded.cannonAmmoFilter(cannonA).is(Items.ARROW)
                || loaded.cannonAmmoFilter(cannonA).getCount() != 1
                || !ItemStack.isSameItemSameComponents(loaded.cannonPropellantFilter(cannonA), propellant)
                || loaded.cannonPropellantFilter(cannonA).getCount() != 1
                || loaded.cannonAssignment(cannonB) != null
                || !loaded.cannonAmmoFilter(cannonB).is(Items.ARROW)
                || !loaded.cannonPropellantFilter(cannonB).isEmpty()
                || loaded.cannonEntry(cannonB) == null) {
            h.fail("cannon entries did not round-trip through NBT");
            return;
        }
        if (!loaded.weapon(handPos).is(Items.IRON_SWORD)
                || !loaded.mountedAmmoFilter(mountedPos).is(Items.ARROW)
                || loaded.mountedAmmoFilter(mountedPos).getCount() != 1
                || !proxyPos.equals(loaded.proxyPos())) {
            h.fail("existing hand/mounted/proxy fields were disturbed by adding Cannons");
            return;
        }

        // 0.0.34 saves have no Cannons tag at all: empty map, revision zero, defaults left to the runtime.
        WalkerWeaponState legacy = WalkerWeaponState.load(new CompoundTag(), registries);
        if (!legacy.isEmpty() || legacy.cannonConfigRevision() != 0L || legacy.cannonEntry(cannonA) != null
                || legacy.cannonAssignment(cannonA) != null) {
            h.fail("old NBT without Cannons must load as an empty cannon map with revision 0");
            return;
        }

        // Read-side sanitisation of hand-written / future / corrupted entries.
        BlockPos keepFilterPos = new BlockPos(10, 1, 1);
        BlockPos dropUnknownPos = new BlockPos(10, 1, 2);
        BlockPos fireGroupPos = new BlockPos(10, 1, 3);
        BlockPos wrongTypePos = new BlockPos(10, 1, 4);
        BlockPos brokenFilterPos = new BlockPos(10, 1, 5);
        BlockPos missingPos = new BlockPos(10, 1, 6);
        BlockPos shortPosKey = BlockPos.of(12345L);
        ListTag rawList = new ListTag();
        CompoundTag keepFilterTag = new CompoundTag();
        keepFilterTag.putLong("Pos", keepFilterPos.asLong());
        keepFilterTag.putString("Assignment", "future_group");
        keepFilterTag.put("AmmoFilter", new ItemStack(Items.ARROW, 4).save(registries));
        rawList.add(keepFilterTag);
        CompoundTag dropUnknownTag = new CompoundTag();
        dropUnknownTag.putLong("Pos", dropUnknownPos.asLong());
        dropUnknownTag.putString("Assignment", "future_group");
        rawList.add(dropUnknownTag);
        CompoundTag fireGroupTag = new CompoundTag();
        fireGroupTag.putLong("Pos", fireGroupPos.asLong());
        fireGroupTag.putString("Assignment", "fire_group_2");
        fireGroupTag.put("AmmoFilter", new ItemStack(Items.SPECTRAL_ARROW, 3).save(registries));
        rawList.add(fireGroupTag);
        CompoundTag wrongTypeTag = new CompoundTag();
        wrongTypeTag.putLong("Pos", wrongTypePos.asLong());
        wrongTypeTag.putInt("Assignment", 7);
        rawList.add(wrongTypeTag);
        CompoundTag brokenFilterTag = new CompoundTag();
        brokenFilterTag.putLong("Pos", brokenFilterPos.asLong());
        brokenFilterTag.putString("AmmoFilter", "not-a-stack");
        rawList.add(brokenFilterTag);
        CompoundTag missingPosTag = new CompoundTag();
        missingPosTag.putString("Assignment", "autonomous_1");
        rawList.add(missingPosTag);
        CompoundTag shortPosTag = new CompoundTag();
        shortPosTag.putInt("Pos", 12345);
        shortPosTag.putString("Assignment", "autonomous_1");
        rawList.add(shortPosTag); // a non-long Pos is not a usable entry either
        CompoundTag raw = new CompoundTag();
        raw.put("Cannons", rawList);

        WalkerWeaponState sanitized = WalkerWeaponState.load(raw, registries);
        if (sanitized.cannonConfigRevision() != 0L) {
            h.fail("sanitising malformed entries must not advance the transient revision");
            return;
        }
        WalkerWeaponState.CannonEntry kept = sanitized.cannonEntry(keepFilterPos);
        if (kept == null || kept.assignment() != null || !kept.ammoFilter().is(Items.ARROW)
                || kept.ammoFilter().getCount() != 1) {
            h.fail("unknown assignment name must become null while keeping a sanitized single-item filter: "
                    + kept);
            return;
        }
        if (sanitized.cannonEntry(dropUnknownPos) != null || sanitized.cannonEntry(wrongTypePos) != null
                || sanitized.cannonEntry(brokenFilterPos) != null || sanitized.cannonEntry(missingPos) != null
                || sanitized.cannonEntry(shortPosKey) != null) {
            h.fail("entries without a usable assignment or filter must be dropped on load");
            return;
        }
        WalkerWeaponState.CannonEntry fire = sanitized.cannonEntry(fireGroupPos);
        if (fire == null || fire.assignment() != FireAssignment.FIRE_GROUP_2
                || !fire.ammoFilter().is(Items.SPECTRAL_ARROW) || fire.ammoFilter().getCount() != 1) {
            h.fail("valid assignment plus stacked filter must load with count forced to one: " + fire);
            return;
        }
        if (sanitized.save(registries).getList("Cannons", Tag.TAG_COMPOUND).size() != 2) {
            h.fail("sanitized state must re-save only its two sparse valid entries");
            return;
        }

        // Clearing only the assignment keeps the filter entry; clearing the last value removes it.
        if (!sanitized.setCannonAssignment(keepFilterPos, FireAssignment.AUTONOMOUS_2)
                || sanitized.cannonConfigRevision() != 1L) {
            h.fail("assigning to an existing filter-only entry must succeed and bump the revision");
            return;
        }
        if (!sanitized.setCannonAssignment(keepFilterPos, null) || sanitized.cannonConfigRevision() != 2L
                || sanitized.cannonEntry(keepFilterPos) == null
                || sanitized.cannonAssignment(keepFilterPos) != null
                || !sanitized.cannonAmmoFilter(keepFilterPos).is(Items.ARROW)) {
            h.fail("clearing the assignment of a filtered entry must keep the filter entry");
            return;
        }
        if (!sanitized.setCannonAmmoFilter(keepFilterPos, ItemStack.EMPTY)
                || sanitized.cannonConfigRevision() != 3L || sanitized.cannonEntry(keepFilterPos) != null) {
            h.fail("clearing the last value must remove the entry and bump the revision");
            return;
        }
        if (sanitized.setCannonAssignment(keepFilterPos, null)
                || sanitized.setCannonAmmoFilter(keepFilterPos, ItemStack.EMPTY)
                || sanitized.cannonConfigRevision() != 3L) {
            h.fail("no-op clears must not bump the revision");
            return;
        }
        if (!sanitized.setCannonAssignment(fireGroupPos, null) || sanitized.cannonConfigRevision() != 4L
                || sanitized.cannonEntry(fireGroupPos) == null
                || sanitized.cannonAssignment(fireGroupPos) != null
                || !sanitized.cannonAmmoFilter(fireGroupPos).is(Items.SPECTRAL_ARROW)) {
            h.fail("clearing a valid assignment with a filter must keep the filter-only entry");
            return;
        }
        h.succeed();
    }

    // ------------------------------------------------------------------
    // FireAssignment matrix, default/illegal fallback and pure lead logic
    // ------------------------------------------------------------------

    @GameTest(template = "chair_test", batch = "cbc_bindings")
    public static void fireAssignmentMatrixDefaultsAndAimLeadPureContract(GameTestHelper h) {
        // FireAssignment contract and binding matrix (wire ids / names are persistent).
        for (FireAssignment assignment : FireAssignment.values()) {
            if (FireAssignment.byWireId(assignment.wireId()) != assignment
                    || FireAssignment.byName(assignment.serializedName()) != assignment) {
                h.fail("FireAssignment wire id / serialized name does not round-trip: " + assignment);
                return;
            }
            int expectedWire;
            TriggerGroup expectedGroup;
            ActivationMode expectedMode;
            boolean autoAllowed;
            boolean bigAllowed;
            switch (assignment) {
                case FOLLOW_LEFT -> {
                    expectedWire = 0; expectedGroup = TriggerGroup.PRIMARY; expectedMode = ActivationMode.HOLD;
                    autoAllowed = true; bigAllowed = true;
                }
                case FOLLOW_RIGHT -> {
                    expectedWire = 1; expectedGroup = TriggerGroup.SECONDARY; expectedMode = ActivationMode.HOLD;
                    autoAllowed = true; bigAllowed = true;
                }
                case AUTONOMOUS_1, AUTONOMOUS_2, AUTONOMOUS_3, AUTONOMOUS_4 -> {
                    int index = assignment.ordinal() - FireAssignment.AUTONOMOUS_1.ordinal();
                    expectedWire = 10 + index;
                    expectedGroup = switch (index) {
                        case 0 -> TriggerGroup.AUTONOMOUS_1;
                        case 1 -> TriggerGroup.AUTONOMOUS_2;
                        case 2 -> TriggerGroup.AUTONOMOUS_3;
                        default -> TriggerGroup.AUTONOMOUS_4;
                    };
                    expectedMode = ActivationMode.TOGGLE;
                    autoAllowed = true; bigAllowed = true;
                }
                case FIRE_GROUP_1, FIRE_GROUP_2, FIRE_GROUP_3, FIRE_GROUP_4 -> {
                    int index = assignment.ordinal() - FireAssignment.FIRE_GROUP_1.ordinal();
                    expectedWire = 20 + index;
                    expectedGroup = switch (index) {
                        case 0 -> TriggerGroup.FIRE_1;
                        case 1 -> TriggerGroup.FIRE_2;
                        case 2 -> TriggerGroup.FIRE_3;
                        default -> TriggerGroup.FIRE_4;
                    };
                    expectedMode = ActivationMode.HOLD;
                    autoAllowed = true; bigAllowed = false;
                }
                default -> throw new IllegalStateException("unhandled assignment " + assignment);
            }
            if (assignment.wireId() != expectedWire || assignment.triggerGroup() != expectedGroup
                    || assignment.activationMode() != expectedMode
                    || assignment.isAllowedFor(CannonMountInfo.Family.AUTOCANNON) != autoAllowed
                    || assignment.isAllowedFor(CannonMountInfo.Family.BIG_CANNON) != bigAllowed
                    || assignment.isAuto() != (expectedGroup.isAutoGroup())
                    || assignment.isFireGroup() != (expectedGroup.isFireGroup())
                    || assignment.isFollow() != (expectedGroup == TriggerGroup.PRIMARY
                    || expectedGroup == TriggerGroup.SECONDARY)) {
                h.fail("FireAssignment matrix mismatch for " + assignment + ": wire=" + assignment.wireId()
                        + " group=" + assignment.triggerGroup() + " mode=" + assignment.activationMode());
                return;
            }
        }
        if (FireAssignment.byName("not_a_binding") != null || FireAssignment.byWireId(-1) != null
                || FireAssignment.byWireId(2) != null
                || FireAssignment.allowedFor(CannonMountInfo.Family.AUTOCANNON).size() != 10
                || FireAssignment.allowedFor(CannonMountInfo.Family.BIG_CANNON).size() != 6
                || TriggerGroup.PRIMARY.ordinal() != 0 || TriggerGroup.SECONDARY.ordinal() != 1
                || TriggerGroup.PRIMARY.bit() != 1 || TriggerGroup.SECONDARY.bit() != 2
                || TriggerGroup.AUTONOMOUS_1.bit() != 4 || TriggerGroup.FIRE_4.bit() != 512) {
            h.fail("FireAssignment lookup or TriggerGroup legacy bit contract changed");
            return;
        }

        // Default alternation: even sorted index follows left, odd follows right.
        if (CbcCannonMountStationFactory.defaultAssignment(0) != FireAssignment.FOLLOW_LEFT
                || CbcCannonMountStationFactory.defaultAssignment(1) != FireAssignment.FOLLOW_RIGHT
                || CbcCannonMountStationFactory.defaultAssignment(2) != FireAssignment.FOLLOW_LEFT
                || CbcCannonMountStationFactory.defaultAssignment(5) != FireAssignment.FOLLOW_RIGHT) {
            h.fail("default fire binding must alternate left/right by sorted mount index");
            return;
        }
        BlockPos pos0 = new BlockPos(3, 0, 0);
        BlockPos pos1 = new BlockPos(3, 0, 1);
        WalkerWeaponState state = new WalkerWeaponState();
        if (CbcCannonMountStationFactory.effectiveAssignment(null, pos0, CannonMountInfo.Family.AUTOCANNON, 0)
                != FireAssignment.FOLLOW_LEFT
                || CbcCannonMountStationFactory.effectiveAssignment(state, pos1,
                CannonMountInfo.Family.BIG_CANNON, 1) != FireAssignment.FOLLOW_RIGHT) {
            h.fail("unconfigured mounts must use the default alternation");
            return;
        }
        state.setCannonAssignment(pos0, FireAssignment.FIRE_GROUP_2);
        state.setCannonAssignment(pos1, FireAssignment.AUTONOMOUS_3);
        if (CbcCannonMountStationFactory.effectiveAssignment(state, pos0, CannonMountInfo.Family.AUTOCANNON, 1)
                != FireAssignment.FIRE_GROUP_2
                || CbcCannonMountStationFactory.effectiveAssignment(state, pos1,
                CannonMountInfo.Family.BIG_CANNON, 0) != FireAssignment.AUTONOMOUS_3) {
            h.fail("a legal explicit binding must override the default alternation");
            return;
        }
        // Illegal saved combinations (e.g. a mount swapped to the other family)
        // fall back to the default of their sorted index and stay untouched in NBT.
        if (CbcCannonMountStationFactory.effectiveAssignment(state, pos0, CannonMountInfo.Family.BIG_CANNON, 0)
                != FireAssignment.FOLLOW_LEFT
                || CbcCannonMountStationFactory.effectiveAssignment(state, pos0,
                CannonMountInfo.Family.BIG_CANNON, 1) != FireAssignment.FOLLOW_RIGHT
                || CbcCannonMountStationFactory.effectiveAssignment(state, pos1,
                CannonMountInfo.Family.AUTOCANNON, 1) != FireAssignment.AUTONOMOUS_3
                || state.cannonAssignment(pos0) != FireAssignment.FIRE_GROUP_2
                || state.cannonAssignment(pos1) != FireAssignment.AUTONOMOUS_3) {
            h.fail("illegal saved binding must fall back to the default for that index without rewriting the raw value");
            return;
        }
        state.setCannonAssignment(pos1, null);
        if (CbcCannonMountStationFactory.effectiveAssignment(state, pos1, CannonMountInfo.Family.AUTOCANNON, 1)
                != FireAssignment.FOLLOW_RIGHT) {
            h.fail("clearing the explicit binding must restore the default alternation");
            return;
        }

        // Pure aim lead: Direct / None / stationary / moving / unavailable speed / big cannon zero lead.
        CbcCannonHeadClassifier.Head autoHead = autoHead(cbc("cast_iron"), 2);
        CbcCannonHeadClassifier.Head bigHead = bigHead(cbc("steel"), 4);
        if (autoHead.autocannonLeadSpeed() != 9.0D || bigHead.autocannonLeadSpeed() != 0.0D) {
            h.fail("synthetic head lead speeds are wrong: auto=" + autoHead.autocannonLeadSpeed()
                    + " big=" + bigHead.autocannonLeadSpeed());
            return;
        }
        CbcCannonHeadClassifier.Head legacyAuto = new CbcCannonHeadClassifier.Head(
                CbcCannonHeadClassifier.Family.AUTOCANNON, cbc("autocannon"), 2, ActivationMode.HOLD,
                CbcCannonHeadClassifier.autocannonLoad(2));
        CbcCannonHeadClassifier.Head legacyBig = new CbcCannonHeadClassifier.Head(
                CbcCannonHeadClassifier.Family.BIG_CANNON, cbc("big_cannon"), 4, ActivationMode.PRESS,
                CbcCannonHeadClassifier.bigCannonLoad(4));
        if (legacyAuto.materialId() != CbcCannonHeadClassifier.UNKNOWN_MATERIAL
                || legacyAuto.chamberCount() != 0 || legacyAuto.muzzleCount() != 0
                || legacyAuto.breechCount() != 0 || legacyAuto.recoilSpringCount() != 0
                || legacyAuto.breechKind() != CannonMountInfo.BreechKind.AUTOCANNON
                || legacyAuto.autoLoadable() || legacyAuto.autocannonLeadSpeed() != 0.0D
                || legacyBig.materialId() != CbcCannonHeadClassifier.UNKNOWN_MATERIAL
                || legacyBig.breechKind() != CannonMountInfo.BreechKind.UNKNOWN
                || legacyBig.autoLoadable() || legacyBig.autocannonLeadSpeed() != 0.0D
                || legacyBig.barrelLength() != 4) {
            h.fail("legacy Head constructor must keep old accessors and neutral descriptive defaults");
            return;
        }
        if (CbcAimLead.resolve(AimIntent.NONE, autoHead) != null
                || CbcAimLead.resolve(AimIntent.NONE, bigHead) != null) {
            h.fail("None aim intent must resolve to no target for both families");
            return;
        }
        Vec3 directPoint = new Vec3(1.25D, 64.5D, -3.75D);
        AimIntent.Direct direct = new AimIntent.Direct(directPoint);
        if (!directPoint.equals(CbcAimLead.resolve(direct, autoHead))
                || !directPoint.equals(CbcAimLead.resolve(direct, bigHead))
                || !directPoint.equals(CbcAimLead.resolve(direct,
                CbcCannonHeadClassifier.Family.BIG_CANNON, 12.0D))) {
            h.fail("Direct aim must pass through unchanged for both families");
            return;
        }
        Vec3 lock = new Vec3(10.0D, 70.0D, -4.0D);
        Vec3 eye = new Vec3(0.0D, 65.0D, 0.0D);
        AimIntent.Assisted stationary = new AimIntent.Assisted(lock, Vec3.ZERO, eye);
        Vec3 vel = new Vec3(0.5D, 0.0D, -0.25D);
        AimIntent.Assisted moving = new AimIntent.Assisted(lock, vel, eye);
        Vec3 expectedAuto = moving.aimPointFor(autoHead.autocannonLeadSpeed());
        Vec3 resolvedAuto = CbcAimLead.resolve(moving, autoHead);
        double expectedLeadTicks = Math.min(20.0D, lock.distanceTo(eye) / autoHead.autocannonLeadSpeed());
        Vec3 manualExpected = lock.add(vel.scale(expectedLeadTicks));
        if (!lock.equals(CbcAimLead.resolve(stationary, autoHead)) || !lock.equals(CbcAimLead.resolve(stationary, bigHead))) {
            h.fail("a stationary Assisted lock must resolve to the locked point");
            return;
        }
        if (resolvedAuto == null || resolvedAuto.distanceTo(expectedAuto) > 1.0E-9D
                || resolvedAuto.distanceTo(manualExpected) > 1.0E-9D
                || resolvedAuto.distanceTo(lock) < 0.5D) {
            h.fail("autocannon Assisted aim must apply first-order lead from its muzzle speed: " + resolvedAuto
                    + " expected=" + expectedAuto);
            return;
        }
        if (!lock.equals(CbcAimLead.resolve(moving, bigHead))
                || !lock.equals(CbcAimLead.resolve(moving, CbcCannonHeadClassifier.Family.BIG_CANNON, 9.0D))) {
            h.fail("big cannon Assisted aim must stay on the locked point in this version (no lead)");
            return;
        }
        if (!lock.equals(CbcAimLead.resolve(moving, CbcCannonHeadClassifier.Family.AUTOCANNON, 0.0D))
                || !lock.equals(CbcAimLead.resolve(moving, CbcCannonHeadClassifier.Family.AUTOCANNON, -3.0D))
                || !lock.equals(CbcAimLead.resolve(moving, CbcCannonHeadClassifier.Family.AUTOCANNON, Double.NaN))
                || !lock.equals(CbcAimLead.resolve(moving, legacyAuto))) {
            h.fail("autocannon without a usable muzzle speed must degrade to the locked point");
            return;
        }
        Vec3 farLock = new Vec3(1000.0D, 0.0D, 0.0D);
        Vec3 farEye = Vec3.ZERO;
        Vec3 capped = CbcAimLead.resolve(new AimIntent.Assisted(farLock, vel, farEye),
                CbcCannonHeadClassifier.Family.AUTOCANNON, 1.0D);
        if (capped == null || capped.distanceTo(farLock.add(vel.scale(20.0D))) > 1.0E-9D) {
            h.fail("autocannon lead must stay capped at 20 ticks: " + capped);
            return;
        }
        if (CbcCannonHeadClassifier.autocannonLeadSpeed(2, 5.0F, 2.0F, 2) != 9.0D
                || CbcCannonHeadClassifier.autocannonLeadSpeed(5, 5.0F, 2.0F, 2) != 9.0D
                || CbcCannonHeadClassifier.autocannonLeadSpeed(1, 5.0F, 2.0F, 2) != 7.0D
                || CbcCannonHeadClassifier.autocannonLeadSpeed(0, 5.0F, 2.0F, 2) != 5.0D
                || CbcCannonHeadClassifier.autocannonLeadSpeed(2, 0.01F, 0.0F, 5) != 0.1D
                || CbcCannonHeadClassifier.autocannonLeadSpeed(2, -1.0F, 0.0F, 5) != 0.0D
                || CbcCannonHeadClassifier.autocannonLeadSpeed(2, Float.NaN, 2.0F, 2) != 0.0D) {
            h.fail("autocannon lead speed formula mismatch");
            return;
        }
        h.succeed();
    }

    // ------------------------------------------------------------------
    // ArmamentStations bridges
    // ------------------------------------------------------------------

    @GameTest(template = "chair_test", batch = "cbc_bindings")
    public static void cannonCatalogBridgesCycleLegalBindingsAndValidateAmmo(GameTestHelper h) {
        CannonMountInfo autoInfo = new CannonMountInfo(new BlockPos(1, 2, 3), CannonMountInfo.Family.AUTOCANNON,
                cbc("cast_iron"), 4, 0, 0, 1, 1, CannonMountInfo.BreechKind.AUTOCANNON, false,
                FireAssignment.FOLLOW_LEFT, ItemStack.EMPTY);
        CannonMountInfo bigInfo = new CannonMountInfo(new BlockPos(1, 2, 4), CannonMountInfo.Family.BIG_CANNON,
                cbc("bronze"), 5, 1, 0, 1, 0, CannonMountInfo.BreechKind.QUICKFIRING, true,
                FireAssignment.FOLLOW_LEFT, ItemStack.EMPTY);

        // Cycling stays inside the family's legal bindings and returns to the start after a full loop.
        FireAssignment autoCursor = autoInfo.effectiveAssignment();
        for (int i = 0; i < 10; i++) {
            FireAssignment next = ArmamentStations.cycleCannonAssignment(autoInfo.withAssignment(autoCursor), true);
            if (!next.isAllowedFor(CannonMountInfo.Family.AUTOCANNON) || next == autoCursor) {
                h.fail("autocannon forward cycle produced an illegal or unchanged binding: " + next);
                return;
            }
            autoCursor = next;
        }
        if (autoCursor != FireAssignment.FOLLOW_LEFT) {
            h.fail("ten forward autocannon cycles must return to FOLLOW_LEFT, got " + autoCursor);
            return;
        }
        FireAssignment autoBack = ArmamentStations.cycleCannonAssignment(autoInfo, false);
        if (autoBack != FireAssignment.FIRE_GROUP_4
                || ArmamentStations.cycleCannonAssignment(autoInfo.withAssignment(autoBack), false)
                != FireAssignment.FIRE_GROUP_3
                || ArmamentStations.cycleCannonAssignment(autoInfo.withAssignment(FireAssignment.AUTONOMOUS_4), true)
                != FireAssignment.FIRE_GROUP_1
                || ArmamentStations.cycleCannonAssignment(autoInfo.withAssignment(FireAssignment.FIRE_GROUP_4), true)
                != FireAssignment.FOLLOW_LEFT) {
            h.fail("autocannon backward/wrap cycle mismatch: " + autoBack);
            return;
        }
        FireAssignment bigCursor = bigInfo.effectiveAssignment();
        for (int i = 0; i < 6; i++) {
            FireAssignment next = ArmamentStations.cycleCannonAssignment(bigInfo.withAssignment(bigCursor), true);
            if (!next.isAllowedFor(CannonMountInfo.Family.BIG_CANNON) || next == bigCursor) {
                h.fail("big cannon forward cycle produced an illegal or unchanged binding: " + next);
                return;
            }
            bigCursor = next;
        }
        if (bigCursor != FireAssignment.FOLLOW_LEFT
                || ArmamentStations.cycleCannonAssignment(bigInfo, false) != FireAssignment.AUTONOMOUS_4
                || ArmamentStations.cycleCannonAssignment(bigInfo.withAssignment(FireAssignment.FOLLOW_RIGHT), true)
                != FireAssignment.AUTONOMOUS_1
                || ArmamentStations.cycleCannonAssignment(bigInfo.withAssignment(FireAssignment.AUTONOMOUS_1), false)
                != FireAssignment.FOLLOW_RIGHT) {
            h.fail("big cannon cycle order must be FOLLOW_LEFT, FOLLOW_RIGHT, AUTONOMOUS_1..4");
            return;
        }

        // Filter validation: autocannons take AutocannonAmmoItem, big cannons take ProjectileBlock items.
        ItemStack cartridge = cbcItem("autocannon_cartridge", 1);
        ItemStack machineGun = cbcItem("machine_gun_round", 7);
        ItemStack apShell = cbcItem("ap_shell", 1);
        ItemStack solidShot = cbcItem("solid_shot", 3);
        ItemStack bigCartridge = cbcItem("big_cartridge", 1);
        ItemStack powder = cbcItem("powder_charge", 1);
        ItemStack stick = new ItemStack(Items.STICK);
        ItemStack positiveCartridge = BigCartridgeBlockItem.getWithPower(2);
        ItemStack spentCartridge = BigCartridgeBlockItem.getWithPower(0);
        if (!ArmamentStations.isValidCannonAmmo(autoInfo, cartridge)
                || !ArmamentStations.isValidCannonAmmo(autoInfo, machineGun)
                || ArmamentStations.isValidCannonAmmo(autoInfo, apShell)
                || ArmamentStations.isValidCannonAmmo(autoInfo, stick)
                || ArmamentStations.isValidCannonAmmo(autoInfo, ItemStack.EMPTY)
                || !ArmamentStations.isValidCannonAmmo(bigInfo, apShell)
                || !ArmamentStations.isValidCannonAmmo(bigInfo, solidShot)
                || ArmamentStations.isValidCannonAmmo(bigInfo, cartridge)
                || ArmamentStations.isValidCannonAmmo(bigInfo, bigCartridge)
                || ArmamentStations.isValidCannonAmmo(bigInfo, powder)
                || ArmamentStations.isValidCannonAmmo(bigInfo, stick)
                || ArmamentStations.isValidCannonAmmo(bigInfo, ItemStack.EMPTY)
                || ArmamentStations.isValidCannonAmmo(null, cartridge)) {
            h.fail("cannon filter validation does not match the family ammo rules");
            return;
        }
        if (!ArmamentStations.isValidCannonPropellant(bigInfo, powder)
                || !ArmamentStations.isValidCannonPropellant(bigInfo, positiveCartridge)
                || ArmamentStations.isValidCannonPropellant(bigInfo, bigCartridge)
                || ArmamentStations.isValidCannonPropellant(bigInfo, spentCartridge)
                || ArmamentStations.isValidCannonPropellant(bigInfo, apShell)
                || ArmamentStations.isValidCannonPropellant(bigInfo, cartridge)
                || ArmamentStations.isValidCannonPropellant(bigInfo, stick)
                || ArmamentStations.isValidCannonPropellant(bigInfo, ItemStack.EMPTY)
                || ArmamentStations.isValidCannonPropellant(autoInfo, powder)
                || ArmamentStations.isValidCannonPropellant(autoInfo, positiveCartridge)
                || ArmamentStations.isValidCannonPropellant(null, powder)) {
            h.fail("propellant filter validation must accept only positive propellants for big cannons");
            return;
        }
        // CannonMountInfo normalises filters to single-item copies.
        CannonMountInfo filtered = bigInfo.withFilter(new ItemStack(Items.ARROW, 9));
        if (filtered.ammoFilter().getCount() != 1 || !filtered.withFilter(ItemStack.EMPTY).ammoFilter().isEmpty()) {
            h.fail("CannonMountInfo must normalise filters to one item");
            return;
        }
        CannonMountInfo propellantFiltered = filtered.withPropellantFilter(positiveCartridge.copyWithCount(7));
        if (!ItemStack.isSameItemSameComponents(propellantFiltered.propellantFilter(), positiveCartridge)
                || propellantFiltered.propellantFilter().getCount() != 1
                || !propellantFiltered.ammoFilter().is(Items.ARROW)
                || !propellantFiltered.withPropellantFilter(ItemStack.EMPTY).propellantFilter().isEmpty()
                || !propellantFiltered.withPropellantFilter(ItemStack.EMPTY).ammoFilter().is(Items.ARROW)
                || !propellantFiltered.withFilter(ItemStack.EMPTY).propellantFilter().is(positiveCartridge.getItem())) {
            h.fail("CannonMountInfo must normalise and independently preserve projectile and propellant filters");
            return;
        }
        h.succeed();
    }

    // ------------------------------------------------------------------
    // Station readout naming contract
    // ------------------------------------------------------------------

    @GameTest(template = "chair_test", batch = "cbc_bindings")
    public static void stationReadoutUsesStableNameKeysAndFollowSemantics(GameTestHelper h) {
        BlockPos mountPos = h.absolutePos(new BlockPos(2, 1, 2));
        h.getLevel().setBlockAndUpdate(mountPos, BuiltInRegistries.BLOCK.get(cbc("cannon_mount")).defaultBlockState());
        if (!(h.getLevel().getBlockEntity(mountPos) instanceof CannonMountBlockEntity mount)) {
            h.fail("cannon mount block entity missing for readout naming test");
            return;
        }
        for (String material : List.of("cast_iron", "bronze", "steel")) {
            CbcCannonMountStation station = new CbcCannonMountStation(new StationId("auto_" + material),
                    FireAssignment.FOLLOW_LEFT, mount, autoHead(cbc(material), 4));
            expectReadout(h, station, HUD + "autocannon." + material, List.of("6"),
                    TriggerGroup.PRIMARY, ActivationMode.HOLD, true);
        }
        for (String material : List.of("log", "wrought_iron", "cast_iron", "bronze", "steel", "nethersteel")) {
            CbcCannonMountStation station = new CbcCannonMountStation(new StationId("big_" + material),
                    FireAssignment.FOLLOW_RIGHT, mount, bigHead(cbc(material), 5));
            expectReadout(h, station, HUD + "cannon." + material, List.of("7"),
                    TriggerGroup.SECONDARY, ActivationMode.HOLD, true);
        }
        ResourceLocation addonMaterial = ResourceLocation.fromNamespaceAndPath("addon_guns", "plasma");
        CbcCannonMountStation unknownAuto = new CbcCannonMountStation(new StationId("auto_other"),
                FireAssignment.AUTONOMOUS_2, mount, autoHead(addonMaterial, 3));
        expectReadout(h, unknownAuto, HUD + "autocannon.other", List.of("5", addonMaterial.toString()),
                TriggerGroup.AUTONOMOUS_2, ActivationMode.TOGGLE, false);
        ResourceLocation unknownCbcMaterial = cbc("unobtainium");
        CbcCannonMountStation unknownBig = new CbcCannonMountStation(new StationId("big_other"),
                FireAssignment.AUTONOMOUS_3, mount, bigHead(unknownCbcMaterial, 7));
        expectReadout(h, unknownBig, HUD + "cannon.other", List.of("9", unknownCbcMaterial.toString()),
                TriggerGroup.AUTONOMOUS_3, ActivationMode.TOGGLE, false);
        if (!unknownAuto.descriptor().supportsAimAssist() || !unknownAuto.descriptor().usesAmmunition()
                || !unknownBig.descriptor().supportsAimAssist() || !unknownBig.descriptor().usesAmmunition()) {
            h.fail("all CBC cannon stations must advertise ammunition use and crosshair-assist support");
            return;
        }
        // Legacy trigger-group constructor still yields the matching legal binding.
        CbcCannonMountStation legacy = new CbcCannonMountStation(new StationId("legacy_auto"),
                TriggerGroup.AUTONOMOUS_4, mount, autoHead(cbc("bronze"), 2));
        expectReadout(h, legacy, HUD + "autocannon.bronze", List.of("4"),
                TriggerGroup.AUTONOMOUS_4, ActivationMode.TOGGLE, false);
        if (legacy.assignment() != FireAssignment.AUTONOMOUS_4) {
            h.fail("legacy AUTONOMOUS_4 constructor must resolve to FireAssignment.AUTONOMOUS_4");
            return;
        }
        // An illegal explicit combination must never construct a station.
        boolean rejected = false;
        try {
            new CbcCannonMountStation(new StationId("illegal_binding"), FireAssignment.FIRE_GROUP_1, mount,
                    bigHead(cbc("steel"), 2));
        } catch (IllegalArgumentException expected) {
            rejected = true;
        }
        if (!rejected) {
            h.fail("an illegal held fire-group binding on a big cannon must be rejected by the station constructor");
            return;
        }
        h.succeed();
    }

    private static void expectReadout(GameTestHelper h, CbcCannonMountStation station, String nameKey,
                                      List<String> nameArgs, TriggerGroup group, ActivationMode mode,
                                      boolean follows) {
        StationReadout expected = new StationReadout(station.descriptor().id().value(), nameKey, nameArgs,
                group, mode, follows);
        StationReadout first = station.readout();
        StationReadout second = station.readout();
        if (first == null || !expected.equals(first) || !first.equals(second) || first != second
                || station.descriptor().triggerGroup() != group
                || station.descriptor().activationMode() != mode) {
            h.fail("station readout/descriptor mismatch: expected=" + expected + " actual=" + first
                    + " descriptor=" + station.descriptor());
        }
    }

    private static CbcCannonHeadClassifier.Head autoHead(ResourceLocation material, int barrels) {
        return new CbcCannonHeadClassifier.Head(CbcCannonHeadClassifier.Family.AUTOCANNON, cbc("autocannon"),
                barrels, ActivationMode.HOLD, CbcCannonHeadClassifier.autocannonLoad(barrels + 1), material,
                0, 0, 1, 1, CannonMountInfo.BreechKind.AUTOCANNON, false, 9.0D, barrels + 1);
    }

    private static CbcCannonHeadClassifier.Head bigHead(ResourceLocation material, int barrels) {
        return new CbcCannonHeadClassifier.Head(CbcCannonHeadClassifier.Family.BIG_CANNON, cbc("big_cannon"),
                barrels, ActivationMode.PRESS, CbcCannonHeadClassifier.bigCannonLoad(barrels), material,
                1, 0, 1, 0, CannonMountInfo.BreechKind.QUICKFIRING, true, 0.0D, 0);
    }
}
