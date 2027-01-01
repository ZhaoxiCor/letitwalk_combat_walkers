package com.combatwalkers.gametest;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.armament.contract.ActivationMode;
import com.combatwalkers.armament.contract.ArmamentReadout;
import com.combatwalkers.armament.contract.StationReadout;
import com.combatwalkers.armament.contract.TriggerGroup;
import com.combatwalkers.content.CombatWalkerAccess;
import com.combatwalkers.content.WalkerLavaStorage;
import com.combatwalkers.content.WalkerWeaponState;
import com.combatwalkers.network.CombatWalkerArmamentHudPayload;
import com.combatwalkers.network.CombatWalkerArmamentHudPayload.HandAmmo;
import com.combatwalkers.network.CombatWalkerArmamentHudPayload.HandAmmoState;
import com.combatwalkers.network.CombatWalkerPilotHudPayload;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * S4 focused tests for the pilot HUD armament snapshot (PLAN 5.3 / 7.2 / 11.1):
 * hand ammo kind state machine (empty slot / not required / no mark / ammo
 * item, buffer before mark), payload round-trip with empty, capped and
 * malformed inputs, follower filtering/order/truncation, snapshot against a
 * controlled coordinator readout, readout name localisation with material
 * fallback, and a regression round-trip of the legacy HUD payload wire format.
 * No GL/client code is touched.
 */
@GameTestHolder(ModRegistry.MOD_ID)
@PrefixGameTestTemplate(false)
public final class CannonHudReadoutGameTests {
    private static final String HUD = "hud.letitwalk_combat_walkers.";
    private static final String CBC = "createbigcannons";

    private CannonHudReadoutGameTests() {
    }

    private static class TestWalkerCore extends WalkerCoreBlockEntity {
        private TestWalkerCore(BlockPos pos) {
            super(dev.letitwalk.ModContent.WALKER_CORE_BE.get(), pos,
                    dev.letitwalk.ModContent.WALKER_CORE.get().defaultBlockState());
        }
    }

    // ------------------------------------------------------------------
    // Hand ammo kind state machine
    // ------------------------------------------------------------------

    @GameTest(template = "chair_test", batch = "hud_readout")
    public static void handAmmoKindStateMachineCoversAllStatesAndBufferPriority(GameTestHelper h) {
        BlockPos left = new BlockPos(0, 1, 0);
        BlockPos right = new BlockPos(0, 1, 1);
        ItemStack smg = new ItemStack(ModRegistry.TRAINING_SMG.get());
        ItemStack autocannon = new ItemStack(ModRegistry.TRAINING_AUTOCANNON.get());
        ItemStack sword = new ItemStack(Items.IRON_SWORD);
        ItemStack nuggets = new ItemStack(Items.IRON_NUGGET, 16);
        ItemStack ingots = new ItemStack(Items.IRON_INGOT, 5);
        ItemStack arrows = new ItemStack(Items.ARROW, 8);

        // Pure stack-level rule: empty slot, non-firearm, then buffer before mark.
        expectAmmo(h, "classify empty slot", CombatWalkerArmamentHudPayload.classifyHand(ItemStack.EMPTY, arrows, nuggets), HandAmmoState.EMPTY_SLOT, "");
        expectAmmo(h, "classify null slot", CombatWalkerArmamentHudPayload.classifyHand(null, nuggets, ingots), HandAmmoState.EMPTY_SLOT, "");
        expectAmmo(h, "classify sword", CombatWalkerArmamentHudPayload.classifyHand(sword, nuggets, nuggets), HandAmmoState.NOT_REQUIRED, "");
        expectAmmo(h, "classify firearm without mark", CombatWalkerArmamentHudPayload.classifyHand(smg, ItemStack.EMPTY, ItemStack.EMPTY), HandAmmoState.NO_MARK, "");
        expectAmmo(h, "classify firearm with mark only", CombatWalkerArmamentHudPayload.classifyHand(smg, ItemStack.EMPTY, nuggets), HandAmmoState.AMMO_ITEM, "minecraft:iron_nugget");
        expectAmmo(h, "classify firearm with buffer only", CombatWalkerArmamentHudPayload.classifyHand(autocannon, ingots, ItemStack.EMPTY), HandAmmoState.AMMO_ITEM, "minecraft:iron_ingot");
        expectAmmo(h, "classify firearm with buffer and mark (buffer wins)", CombatWalkerArmamentHudPayload.classifyHand(smg, ingots, nuggets), HandAmmoState.AMMO_ITEM, "minecraft:iron_ingot");
        expectAmmo(h, "classify firearm with stack-count buffer", CombatWalkerArmamentHudPayload.classifyHand(autocannon, ingots, nuggets), HandAmmoState.AMMO_ITEM, "minecraft:iron_ingot");

        // WalkerWeaponState-backed classification through the public helper.
        WalkerWeaponState state = new WalkerWeaponState();
        expectAmmo(h, "fresh state hand", CombatWalkerArmamentHudPayload.handAmmo(state, left), HandAmmoState.EMPTY_SLOT, "");
        expectAmmo(h, "null state hand", CombatWalkerArmamentHudPayload.handAmmo(null, left), HandAmmoState.EMPTY_SLOT, "");
        expectAmmo(h, "null hand position", CombatWalkerArmamentHudPayload.handAmmo(state, null), HandAmmoState.EMPTY_SLOT, "");

        // Empty slot.
        if (!state.setWeapon(left, sword)) {
            h.fail("could not place a sword in the test hand");
            return;
        }
        expectAmmo(h, "non-firearm weapon", CombatWalkerArmamentHudPayload.handAmmo(state, left), HandAmmoState.NOT_REQUIRED, "");

        // A non-firearm stays NOT_REQUIRED even if a buffer/mark exists on the entry.
        state.setAmmoBuffer(left, arrows);
        expectAmmo(h, "non-firearm ignores buffer", CombatWalkerArmamentHudPayload.handAmmo(state, left), HandAmmoState.NOT_REQUIRED, "");
        // The legacy 0.0.34 state layer accepts any non-empty mark for a non-empty hand weapon; the HUD rule
        // still reports NOT_REQUIRED for a non-WalkerFirearm, so a stale buffer/mark can never show as ammo.
        WalkerWeaponState.HandMutation staleReturn = state.replaceAmmoFilter(left, nuggets);
        if (!staleReturn.changed() || staleReturn.ejected().size() != 1
                || !staleReturn.ejected().get(0).is(Items.ARROW)
                || staleReturn.ejected().get(0).getCount() != 8) {
            h.fail("changing the mark must return the stale real buffer instead of voiding it: "
                    + staleReturn.ejected());
            return;
        }
        expectAmmo(h, "non-firearm ignores stale mark", CombatWalkerArmamentHudPayload.handAmmo(state, left), HandAmmoState.NOT_REQUIRED, "");
        // (Saving a mark on the legacy state layer also resets the hand buffer, so no stale buffer is left.)
        state.setAmmoBuffer(left, ItemStack.EMPTY);
        state.setAmmoFilter(left, ItemStack.EMPTY);
        if (!state.ammoFilter(left).isEmpty()) {
            h.fail("could not clear the stale ammo mark of the non-firearm test hand");
            return;
        }

        // Firearm without a buffer or mark: NO_MARK.
        if (!state.setWeapon(left, smg)) {
            h.fail("could not place the training SMG in the test hand");
            return;
        }
        expectAmmo(h, "firearm without mark", CombatWalkerArmamentHudPayload.handAmmo(state, left), HandAmmoState.NO_MARK, "");

        // Mark only: AMMO_ITEM naming the mark item.
        if (!state.setAmmoFilter(left, nuggets) || !state.ammoBuffer(left).isEmpty()) {
            h.fail("compatible ammo mark was not accepted for the training SMG");
            return;
        }
        expectAmmo(h, "firearm with mark only", CombatWalkerArmamentHudPayload.handAmmo(state, left), HandAmmoState.AMMO_ITEM, "minecraft:iron_nugget");

        // Buffer present: the buffered item wins over a different ammo mark.
        if (!state.setAmmoBuffer(left, ingots)) {
            h.fail("could not place a round in the hand buffer");
            return;
        }
        expectAmmo(h, "buffer wins over mark", CombatWalkerArmamentHudPayload.handAmmo(state, left), HandAmmoState.AMMO_ITEM, "minecraft:iron_ingot");

        // Reload consumes the buffer but keeps the configured mark: kind still resolves.
        if (!state.setAmmoBuffer(left, ItemStack.EMPTY) || !state.ammoFilter(left).is(Items.IRON_NUGGET)) {
            h.fail("consuming the buffer must leave the ammo mark intact");
            return;
        }
        expectAmmo(h, "after reload mark remains", CombatWalkerArmamentHudPayload.handAmmo(state, left), HandAmmoState.AMMO_ITEM, "minecraft:iron_nugget");

        // Clearing the mark drops back to NO_MARK.
        if (!state.setAmmoFilter(left, ItemStack.EMPTY)) {
            h.fail("clearing the ammo mark should have changed the hand entry");
            return;
        }
        expectAmmo(h, "mark cleared", CombatWalkerArmamentHudPayload.handAmmo(state, left), HandAmmoState.NO_MARK, "");

        // Right hand: autocannon with a buffer but no mark still reports its kind.
        if (!state.setWeapon(right, autocannon) || !state.setAmmoBuffer(right, ingots)) {
            h.fail("could not configure the autocannon hand fixture");
            return;
        }
        expectAmmo(h, "autocannon buffer only", CombatWalkerArmamentHudPayload.handAmmo(state, right), HandAmmoState.AMMO_ITEM, "minecraft:iron_ingot");
        WalkerWeaponState.HandMutation rebind = state.replaceAmmoFilter(right, new ItemStack(Items.IRON_INGOT, 2));
        if (!rebind.changed() || rebind.ejected().size() != 1
                || !rebind.ejected().get(0).is(Items.IRON_INGOT)
                || rebind.ejected().get(0).getCount() != 5) {
            h.fail("iron ingots are the training autocannon ammo mark and the old real buffer must be returned: "
                    + rebind.ejected());
            return;
        }
        // Once returned rounds are loaded again the mark and leftover buffer
        // coexist; the HUD still resolves the item kind from the buffer.
        state.setAmmoBuffer(right, new ItemStack(Items.IRON_INGOT, 3));
        expectAmmo(h, "autocannon buffer and mark", CombatWalkerArmamentHudPayload.handAmmo(state, right), HandAmmoState.AMMO_ITEM, "minecraft:iron_ingot");

        // Emptying the weapon slot returns to EMPTY_SLOT and drops the stale buffer.
        if (!state.setWeapon(left, ItemStack.EMPTY)) {
            h.fail("emptying the test hand should have changed the entry");
            return;
        }
        expectAmmo(h, "emptied hand", CombatWalkerArmamentHudPayload.handAmmo(state, left), HandAmmoState.EMPTY_SLOT, "");
        h.succeed();
    }

    // ------------------------------------------------------------------
    // Payload round-trip, normalisation and malformed inputs
    // ------------------------------------------------------------------

    @GameTest(template = "chair_test", batch = "hud_readout")
    public static void armamentHudPayloadRoundTripsAndRejectsMalformedData(GameTestHelper h) {
        BlockPos chairPos = new BlockPos(12, 34, -56);
        List<StationReadout> left = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            left.add(i == 3
                    ? new StationReadout("cbc_mount:left_" + i, HUD + "cannon.autocannon.other",
                    List.of("2", "addon_guns:plasma"), TriggerGroup.PRIMARY, ActivationMode.HOLD, true)
                    : new StationReadout("cbc_mount:left_" + i,
                    HUD + "cannon.autocannon." + (i % 2 == 0 ? "cast_iron" : "bronze"),
                    List.of(Integer.toString(i + 1)), TriggerGroup.PRIMARY, ActivationMode.HOLD, true));
        }
        List<StationReadout> right = List.of(
                new StationReadout("cbc_mount:right_0", HUD + "cannon.steel", List.of("5"),
                        TriggerGroup.SECONDARY, ActivationMode.HOLD, true),
                new StationReadout("cbc_mount:right_1", HUD + "cannon.other",
                        List.of("7", CBC + ":unobtainium"), TriggerGroup.SECONDARY, ActivationMode.HOLD, true),
                new StationReadout("cbc_mount:right_2", HUD + "cannon.log", List.of("3"),
                        TriggerGroup.SECONDARY, ActivationMode.HOLD, true));
        HandAmmo leftKind = new HandAmmo(CBC + ":autocannon_cartridge", HandAmmoState.AMMO_ITEM);
        CombatWalkerArmamentHudPayload original =
                new CombatWalkerArmamentHudPayload(true, chairPos, leftKind, HandAmmo.NO_MARK, left, right);

        // Every field (including both max-length lists and the "other" name args) survives.
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        CombatWalkerArmamentHudPayload.STREAM_CODEC.encode(buf, original);
        if (buf.readableBytes() <= 0) {
            h.fail("armament HUD payload encoded to an empty buffer");
            return;
        }
        CombatWalkerArmamentHudPayload decoded = CombatWalkerArmamentHudPayload.STREAM_CODEC.decode(buf);
        if (buf.readableBytes() != 0 || !decoded.equals(original) || !decoded.active()
                || !decoded.chairPos().equals(chairPos)
                || decoded.leftAmmoKindState() != HandAmmoState.AMMO_ITEM
                || !decoded.leftAmmoKindId().equals(CBC + ":autocannon_cartridge")
                || decoded.rightAmmoKindState() != HandAmmoState.NO_MARK
                || !decoded.rightAmmoKindId().isEmpty()
                || !decoded.followLeft().equals(left) || decoded.followLeft().size() != 8
                || !decoded.followRight().equals(right) || decoded.followRight().size() != 3) {
            h.fail("armament HUD payload round-trip mismatch: " + decoded);
            return;
        }
        for (int i = 0; i < left.size(); i++) {
            StationReadout want = left.get(i);
            StationReadout got = decoded.followLeft().get(i);
            if (!got.stationKey().equals(want.stationKey()) || !got.nameKey().equals(want.nameKey())
                    || !got.nameArgs().equals(want.nameArgs()) || got.group() != want.group()
                    || got.mode() != want.mode() || got.followsTrigger() != want.followsTrigger()) {
                h.fail("armament HUD payload follower mismatch at " + i + ": want=" + want + " got=" + got);
                return;
            }
        }

        // Empty follower lists and all four hand states round-trip as well.
        CombatWalkerArmamentHudPayload allStates = new CombatWalkerArmamentHudPayload(true, chairPos,
                HandAmmo.EMPTY_SLOT, new HandAmmo("minecraft:iron_nugget", HandAmmoState.AMMO_ITEM),
                List.of(), List.of());
        FriendlyByteBuf allStatesBuf = new FriendlyByteBuf(Unpooled.buffer());
        CombatWalkerArmamentHudPayload.STREAM_CODEC.encode(allStatesBuf, allStates);
        CombatWalkerArmamentHudPayload decodedStates = CombatWalkerArmamentHudPayload.STREAM_CODEC.decode(allStatesBuf);
        if (allStatesBuf.readableBytes() != 0 || !decodedStates.equals(allStates)
                || decodedStates.leftAmmoKindState() != HandAmmoState.EMPTY_SLOT
                || decodedStates.rightAmmoKindState() != HandAmmoState.AMMO_ITEM
                || !decodedStates.followLeft().isEmpty() || !decodedStates.followRight().isEmpty()) {
            h.fail("armament HUD payload with empty lists did not round-trip: " + decodedStates);
            return;
        }

        // Non-active payloads drop every field, on construction and after the wire.
        CombatWalkerArmamentHudPayload inactive = new CombatWalkerArmamentHudPayload(false, chairPos,
                leftKind, HandAmmo.NO_MARK, left, right);
        if (inactive.active() || !inactive.chairPos().equals(BlockPos.ZERO) || !inactive.equals(CombatWalkerArmamentHudPayload.INACTIVE)
                || inactive.leftAmmoKindState() != HandAmmoState.EMPTY_SLOT || !inactive.leftAmmoKindId().isEmpty()
                || inactive.rightAmmoKindState() != HandAmmoState.EMPTY_SLOT || !inactive.rightAmmoKindId().isEmpty()
                || !inactive.followLeft().isEmpty() || !inactive.followRight().isEmpty()) {
            h.fail("a non-active armament payload must clear chair, hands and follower lists: " + inactive);
            return;
        }
        FriendlyByteBuf inactiveBuf = new FriendlyByteBuf(Unpooled.buffer());
        CombatWalkerArmamentHudPayload.STREAM_CODEC.encode(inactiveBuf, inactive);
        CombatWalkerArmamentHudPayload decodedInactive = CombatWalkerArmamentHudPayload.STREAM_CODEC.decode(inactiveBuf);
        if (inactiveBuf.readableBytes() != 0 || !decodedInactive.equals(CombatWalkerArmamentHudPayload.INACTIVE)) {
            h.fail("INACTIVE armament payload did not round-trip: " + decodedInactive);
            return;
        }

        // Constructor filtering: wrong side, followsTrigger=false, auto/fire groups,
        // null entries and duplicates beyond the per-side limit are removed in order.
        List<StationReadout> mixed = new ArrayList<>();
        StationReadout p0 = follow("p0", TriggerGroup.PRIMARY, ActivationMode.HOLD, true);
        StationReadout p1 = follow("p1", TriggerGroup.PRIMARY, ActivationMode.HOLD, true);
        StationReadout s0 = follow("s0", TriggerGroup.SECONDARY, ActivationMode.HOLD, true);
        mixed.add(p0);
        mixed.add(null);
        mixed.add(s0);
        mixed.add(follow("auto", TriggerGroup.AUTONOMOUS_1, ActivationMode.TOGGLE, true));
        mixed.add(follow("fire", TriggerGroup.FIRE_2, ActivationMode.HOLD, true));
        mixed.add(follow("hand", TriggerGroup.PRIMARY, ActivationMode.HOLD, false));
        mixed.add(p1);
        for (int i = 2; i < 12; i++) {
            mixed.add(follow("p" + i, TriggerGroup.PRIMARY, ActivationMode.HOLD, true));
        }
        StationReadout s1 = follow("s1", TriggerGroup.SECONDARY, ActivationMode.HOLD, true);
        mixed.add(s1);
        List<StationReadout> expectedLeft = new ArrayList<>();
        expectedLeft.add(p0);
        expectedLeft.add(p1);
        for (int i = 2; i < 8; i++) {
            expectedLeft.add(follow("p" + i, TriggerGroup.PRIMARY, ActivationMode.HOLD, true));
        }
        CombatWalkerArmamentHudPayload filtered = new CombatWalkerArmamentHudPayload(true, chairPos,
                null, null, mixed, mixed);
        if (filtered.leftAmmoKindState() != HandAmmoState.EMPTY_SLOT || filtered.rightAmmoKindState() != HandAmmoState.EMPTY_SLOT
                || !filtered.followLeft().equals(expectedLeft) || filtered.followLeft().size() != 8
                || !filtered.followRight().equals(List.of(s0, s1))) {
            h.fail("armament payload follower normalisation mismatch: left=" + filtered.followLeft()
                    + " right=" + filtered.followRight());
            return;
        }
        FriendlyByteBuf filteredBuf = new FriendlyByteBuf(Unpooled.buffer());
        CombatWalkerArmamentHudPayload.STREAM_CODEC.encode(filteredBuf, filtered);
        CombatWalkerArmamentHudPayload decodedFiltered = CombatWalkerArmamentHudPayload.STREAM_CODEC.decode(filteredBuf);
        if (filteredBuf.readableBytes() != 0 || !decodedFiltered.equals(filtered)
                || decodedFiltered.followLeft().size() != 8 || decodedFiltered.followRight().size() != 2) {
            h.fail("filtered armament payload did not round-trip: " + decodedFiltered);
            return;
        }

        // String limits: ids/keys are truncated by UTF-8 byte budget, never by splitting a code point.
        String longId = "a".repeat(200);
        HandAmmo truncatedAscii = new HandAmmo(longId, HandAmmoState.AMMO_ITEM);
        HandAmmo truncatedCjk = new HandAmmo("弹".repeat(100), HandAmmoState.AMMO_ITEM);
        if (!truncatedAscii.ammoKindId().equals("a".repeat(128))
                || !truncatedCjk.ammoKindId().equals("弹".repeat(42))
                || truncatedCjk.ammoKindId().getBytes(StandardCharsets.UTF_8).length > CombatWalkerArmamentHudPayload.MAX_AMMO_KIND_ID_BYTES) {
            h.fail("ammo kind id was not truncated to the UTF-8 byte budget: ascii=" + truncatedAscii.ammoKindId().length()
                    + " cjk=" + truncatedCjk.ammoKindId());
            return;
        }
        StationReadout longKeys = new StationReadout("s".repeat(300), "k".repeat(300), List.of("4"),
                TriggerGroup.PRIMARY, ActivationMode.HOLD, true);
        CombatWalkerArmamentHudPayload bounded = new CombatWalkerArmamentHudPayload(true, chairPos,
                truncatedCjk, null, List.of(longKeys), List.of());
        FriendlyByteBuf boundedBuf = new FriendlyByteBuf(Unpooled.buffer());
        CombatWalkerArmamentHudPayload.STREAM_CODEC.encode(boundedBuf, bounded);
        CombatWalkerArmamentHudPayload decodedBounded = CombatWalkerArmamentHudPayload.STREAM_CODEC.decode(boundedBuf);
        StationReadout boundedStation = decodedBounded.followLeft().get(0);
        if (boundedBuf.readableBytes() != 0
                || boundedStation.stationKey().getBytes(StandardCharsets.UTF_8).length > CombatWalkerArmamentHudPayload.MAX_STATION_KEY_BYTES
                || boundedStation.nameKey().getBytes(StandardCharsets.UTF_8).length > CombatWalkerArmamentHudPayload.MAX_NAME_KEY_BYTES
                || !boundedStation.nameArgs().equals(List.of("4"))
                || !decodedBounded.leftAmmoKindId().equals(truncatedCjk.ammoKindId())) {
            h.fail("bounded string fields did not survive the round-trip: " + boundedStation);
            return;
        }

        // HandAmmo normalisation: ids only belong to AMMO_ITEM; an item-less AMMO_ITEM degrades to NO_MARK.
        if (!new HandAmmo("minecraft:arrow", HandAmmoState.NO_MARK).ammoKindId().isEmpty()
                || new HandAmmo("", HandAmmoState.AMMO_ITEM).ammoKindState() != HandAmmoState.NO_MARK
                || new HandAmmo(null, null).ammoKindState() != HandAmmoState.EMPTY_SLOT) {
            h.fail("HandAmmo normalisation rules changed");
            return;
        }

        // Malformed inputs are rejected by the decoder instead of producing broken state.
        FriendlyByteBuf tooMany = new FriendlyByteBuf(Unpooled.buffer());
        tooMany.writeBoolean(true);
        BlockPos.STREAM_CODEC.encode(tooMany, chairPos);
        writeRawHand(tooMany, "", 0);
        writeRawHand(tooMany, "", 0);
        tooMany.writeVarInt(CombatWalkerArmamentHudPayload.MAX_FOLLOWERS_PER_SIDE + 1);
        expectDecodeFails(h, tooMany, "follower count above the per-side limit");

        FriendlyByteBuf badState = new FriendlyByteBuf(Unpooled.buffer());
        badState.writeBoolean(true);
        BlockPos.STREAM_CODEC.encode(badState, chairPos);
        writeRawHand(badState, "", 9);
        expectDecodeFails(h, badState, "unknown hand ammo kind state");

        FriendlyByteBuf badGroup = new FriendlyByteBuf(Unpooled.buffer());
        badGroup.writeBoolean(true);
        BlockPos.STREAM_CODEC.encode(badGroup, chairPos);
        writeRawHand(badGroup, "", 0);
        writeRawHand(badGroup, "", 0);
        badGroup.writeVarInt(1);
        writeRawString(badGroup, "cbc_mount:1");
        writeRawString(badGroup, HUD + "cannon.autocannon.cast_iron");
        badGroup.writeVarInt(1);
        writeRawString(badGroup, "4");
        badGroup.writeVarInt(99);
        expectDecodeFails(h, badGroup, "unknown trigger group ordinal");

        FriendlyByteBuf badArgs = new FriendlyByteBuf(Unpooled.buffer());
        badArgs.writeBoolean(true);
        BlockPos.STREAM_CODEC.encode(badArgs, chairPos);
        writeRawHand(badArgs, "", 0);
        writeRawHand(badArgs, "", 0);
        badArgs.writeVarInt(1);
        writeRawString(badArgs, "cbc_mount:1");
        writeRawString(badArgs, HUD + "cannon.autocannon.cast_iron");
        badArgs.writeVarInt(5);
        expectDecodeFails(h, badArgs, "station name args above the limit");

        FriendlyByteBuf longKind = new FriendlyByteBuf(Unpooled.buffer());
        longKind.writeBoolean(true);
        BlockPos.STREAM_CODEC.encode(longKind, chairPos);
        writeRawHand(longKind, "a".repeat(CombatWalkerArmamentHudPayload.MAX_AMMO_KIND_ID_BYTES + 1), 3);
        expectDecodeFails(h, longKind, "oversized ammo kind id");

        FriendlyByteBuf encoded = new FriendlyByteBuf(Unpooled.buffer());
        CombatWalkerArmamentHudPayload.STREAM_CODEC.encode(encoded, original);
        byte[] bytes = new byte[encoded.readableBytes()];
        encoded.getBytes(encoded.readerIndex(), bytes);
        FriendlyByteBuf truncated = new FriendlyByteBuf(Unpooled.wrappedBuffer(bytes, 0, bytes.length - 3));
        expectDecodeFails(h, truncated, "truncated payload");

        // The base HUD carries the server's latched overheat flag separately from current heat.
        CombatWalkerPilotHudPayload legacy = new CombatWalkerPilotHudPayload(true, true, true, 3,
                12.5D, 20.0D, 4.0D, 16.0D, 10.0D, 24.0D, 21.5D, 30.0D, true,
                new WalkerLavaStorage(3_100_000_000L, 5_000_000_000L, false),
                true, 45.5F, 64.0F, 1.25F, 2.5F, -1.5F, 0.75F, 3.0F,
                "letitwalk_combat_walkers:training_smg", 17, 30, 12,
                "letitwalk_combat_walkers:training_autocannon", 4, 10, 0);
        FriendlyByteBuf legacyBuf = new FriendlyByteBuf(Unpooled.buffer());
        CombatWalkerPilotHudPayload.STREAM_CODEC.encode(legacyBuf, legacy);
        CombatWalkerPilotHudPayload decodedLegacy = CombatWalkerPilotHudPayload.STREAM_CODEC.decode(legacyBuf);
        if (!legacy.equals(decodedLegacy) || legacyBuf.readableBytes() != 0
                || !decodedLegacy.equals(legacy)) {
            h.fail("legacy CombatWalkerPilotHudPayload round-trip regressed");
            return;
        }
        FriendlyByteBuf legacyInactiveBuf = new FriendlyByteBuf(Unpooled.buffer());
        CombatWalkerPilotHudPayload.STREAM_CODEC.encode(legacyInactiveBuf, CombatWalkerPilotHudPayload.INACTIVE);
        if (!CombatWalkerPilotHudPayload.INACTIVE.equals(CombatWalkerPilotHudPayload.STREAM_CODEC.decode(legacyInactiveBuf))
                || legacyInactiveBuf.readableBytes() != 0) {
            h.fail("legacy INACTIVE HUD payload round-trip regressed");
            return;
        }
        h.succeed();
    }

    // ------------------------------------------------------------------
    // Follower filtering, order and truncation
    // ------------------------------------------------------------------

    @GameTest(template = "chair_test", batch = "hud_readout")
    public static void snapshotFiltersFollowersBySideKeepsOrderAndTruncates(GameTestHelper h) {
        BlockPos chairPos = new BlockPos(4, 5, 6);
        StationReadout primaryA = follow("a_primary_follow", TriggerGroup.PRIMARY, ActivationMode.HOLD, true);
        StationReadout primaryNoFollow = new StationReadout("b_tool", HUD + "tool", List.of("4"),
                TriggerGroup.PRIMARY, ActivationMode.HOLD, false);
        StationReadout secondaryA = new StationReadout("c_secondary_follow", HUD + "cannon.cannon.bronze",
                List.of("5"), TriggerGroup.SECONDARY, ActivationMode.HOLD, true);
        StationReadout auto = new StationReadout("d_auto", HUD + "cannon.autocannon.steel", List.of("2"),
                TriggerGroup.AUTONOMOUS_2, ActivationMode.TOGGLE, false);
        StationReadout fire = new StationReadout("e_fire", HUD + "cannon.cannon.steel", List.of("3"),
                TriggerGroup.FIRE_3, ActivationMode.HOLD, true);
        StationReadout secondaryNoFollow = new StationReadout("f_secondary_nofollow", HUD + "cannon.cannon.log",
                List.of("1"), TriggerGroup.SECONDARY, ActivationMode.HOLD, false);
        StationReadout autoFollowFlag = new StationReadout("g_auto_follow_flag", HUD + "cannon.autocannon.bronze",
                List.of("6"), TriggerGroup.AUTONOMOUS_1, ActivationMode.TOGGLE, true);
        StationReadout primaryB = follow("h_primary_follow", TriggerGroup.PRIMARY, ActivationMode.HOLD, true);
        StationReadout secondaryB = new StationReadout("i_secondary_follow", HUD + "cannon.cannon.cast_iron",
                List.of("7"), TriggerGroup.SECONDARY, ActivationMode.HOLD, true);
        ArmamentReadout readout = new ArmamentReadout(List.of(primaryA, primaryNoFollow, secondaryA, auto,
                fire, secondaryNoFollow, autoFollowFlag, primaryB, secondaryB));

        WalkerWeaponState weapons = new WalkerWeaponState();
        BlockPos leftHand = new BlockPos(0, 1, 0);
        BlockPos rightHand = new BlockPos(0, 1, 1);
        weapons.setWeapon(leftHand, new ItemStack(ModRegistry.TRAINING_SMG.get()));
        weapons.setAmmoFilter(leftHand, new ItemStack(Items.IRON_NUGGET, 3));
        weapons.setWeapon(rightHand, new ItemStack(ModRegistry.TRAINING_AUTOCANNON.get()));
        weapons.setAmmoBuffer(rightHand, new ItemStack(Items.IRON_INGOT, 2));

        CombatWalkerArmamentHudPayload snap = CombatWalkerArmamentHudPayload.snapshot(chairPos, weapons,
                leftHand, rightHand, readout);
        if (!snap.active() || !snap.chairPos().equals(chairPos)
                || !snap.followLeft().equals(List.of(primaryA, primaryB))
                || !snap.followRight().equals(List.of(secondaryA, secondaryB))
                || snap.leftAmmoKindState() != HandAmmoState.AMMO_ITEM
                || !snap.leftAmmoKindId().equals("minecraft:iron_nugget")
                || snap.rightAmmoKindState() != HandAmmoState.AMMO_ITEM
                || !snap.rightAmmoKindId().equals("minecraft:iron_ingot")) {
            h.fail("snapshot did not filter followers strictly by side/followsTrigger in readout order: left="
                    + snap.followLeft() + " right=" + snap.followRight() + " hands=" + snap.left() + "/" + snap.right());
            return;
        }
        // Coordinator helper semantics the snapshot relies on.
        if (!readout.followers(TriggerGroup.PRIMARY).equals(List.of(primaryA, primaryB))
                || !readout.followers(TriggerGroup.SECONDARY).equals(List.of(secondaryA, secondaryB))
                || !readout.followers(TriggerGroup.AUTONOMOUS_1).isEmpty()
                || !readout.followers(TriggerGroup.FIRE_3).isEmpty()) {
            h.fail("ArmamentReadout.followers contract changed: " + readout);
            return;
        }

        // More than eight followers per side: the first eight in order survive.
        List<StationReadout> many = new ArrayList<>();
        List<StationReadout> expectedLeft = new ArrayList<>();
        List<StationReadout> expectedRight = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            StationReadout leftFollower = follow("many_l_" + i, TriggerGroup.PRIMARY, ActivationMode.HOLD, true);
            StationReadout rightFollower = new StationReadout("many_r_" + i, HUD + "cannon.cannon.steel",
                    List.of("4"), TriggerGroup.SECONDARY, ActivationMode.HOLD, true);
            many.add(leftFollower);
            many.add(follow("many_ignored_" + i, TriggerGroup.AUTONOMOUS_3, ActivationMode.TOGGLE, true));
            many.add(rightFollower);
            if (i < 8) {
                expectedLeft.add(leftFollower);
                expectedRight.add(rightFollower);
            }
        }
        CombatWalkerArmamentHudPayload capped = CombatWalkerArmamentHudPayload.snapshot(chairPos, weapons,
                leftHand, rightHand, new ArmamentReadout(many));
        if (capped.followLeft().size() != 8 || capped.followRight().size() != 8
                || !capped.followLeft().equals(expectedLeft) || !capped.followRight().equals(expectedRight)) {
            h.fail("snapshot must truncate each side to eight followers in stable order: left="
                    + capped.followLeft().size() + " right=" + capped.followRight().size());
            return;
        }

        // No readout / no weapons: still active for a valid chair, but empty hands and lists.
        CombatWalkerArmamentHudPayload empty = CombatWalkerArmamentHudPayload.snapshot(chairPos, null,
                leftHand, rightHand, null);
        if (!empty.active() || !empty.chairPos().equals(chairPos)
                || empty.leftAmmoKindState() != HandAmmoState.EMPTY_SLOT || !empty.leftAmmoKindId().isEmpty()
                || empty.rightAmmoKindState() != HandAmmoState.EMPTY_SLOT || !empty.rightAmmoKindId().isEmpty()
                || !empty.followLeft().isEmpty() || !empty.followRight().isEmpty()) {
            h.fail("snapshot without weapons/readout must stay active with empty hands and no followers: " + empty);
            return;
        }
        CombatWalkerArmamentHudPayload noReadout = CombatWalkerArmamentHudPayload.snapshot(chairPos, weapons,
                leftHand, rightHand, ArmamentReadout.EMPTY);
        if (!noReadout.active() || !noReadout.followLeft().isEmpty() || !noReadout.followRight().isEmpty()
                || noReadout.leftAmmoKindState() != HandAmmoState.AMMO_ITEM) {
            h.fail("an empty armament readout must clear followers while keeping hand kinds: " + noReadout);
            return;
        }
        if (CombatWalkerArmamentHudPayload.snapshot(null, weapons, leftHand, rightHand, readout).active()) {
            h.fail("snapshot without a chair position must be INACTIVE");
            return;
        }
        h.succeed();
    }

    // ------------------------------------------------------------------
    // Snapshot against the walker's coordinator readout / chair resolution
    // ------------------------------------------------------------------

    @GameTest(template = "chair_test", batch = "hud_readout")
    public static void snapshotMatchesControlledReadoutAndChairResolutionFailsSafe(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos corePos = h.absolutePos(new BlockPos(1, 1, 1));
        TestWalkerCore core = new TestWalkerCore(corePos);
        core.setLevel(level);
        CombatWalkerAccess access = (CombatWalkerAccess) core;
        if (!access.convertToCombatWalker()) {
            h.fail("could not convert the test walker core into a combat walker");
            return;
        }
        WalkerWeaponState weapons = access.getOrCreateWeaponState();
        if (weapons == null) {
            h.fail("combat walker did not expose a weapon state");
            return;
        }
        BlockPos leftHand = new BlockPos(0, 1, 0);
        BlockPos rightHand = new BlockPos(0, 1, 1);
        weapons.setWeapon(leftHand, new ItemStack(ModRegistry.TRAINING_SMG.get()));
        weapons.setWeapon(rightHand, new ItemStack(ModRegistry.TRAINING_AUTOCANNON.get()));
        if (!weapons.setAmmoFilter(leftHand, new ItemStack(Items.IRON_NUGGET, 4))
                || !weapons.setAmmoBuffer(rightHand, new ItemStack(Items.IRON_INGOT, 3))) {
            h.fail("could not configure the weapon state used by the controlled readout test");
            return;
        }

        StationReadout leftFollower = new StationReadout("cbc_mount:10", HUD + "cannon.autocannon.cast_iron",
                List.of("4"), TriggerGroup.PRIMARY, ActivationMode.HOLD, true);
        StationReadout rightFollower = new StationReadout("cbc_mount:11", HUD + "cannon.cannon.bronze",
                List.of("5"), TriggerGroup.SECONDARY, ActivationMode.HOLD, true);
        StationReadout autoStation = new StationReadout("cbc_mount:12", HUD + "cannon.autocannon.steel",
                List.of("2"), TriggerGroup.AUTONOMOUS_2, ActivationMode.TOGGLE, false);
        StationReadout handStation = new StationReadout("hand:left", "hud.test.hand", List.of("4"),
                TriggerGroup.PRIMARY, ActivationMode.HOLD, false);
        ArmamentReadout published = new ArmamentReadout(List.of(autoStation, rightFollower, leftFollower, handStation));
        access.setArmamentReadout(published);
        BlockPos chairPos = h.absolutePos(new BlockPos(2, 1, 1));

        CombatWalkerArmamentHudPayload snap = CombatWalkerArmamentHudPayload.forWalker(chairPos, core, access);
        if (!snap.active() || !snap.chairPos().equals(chairPos)
                || !snap.followLeft().equals(published.followers(TriggerGroup.PRIMARY))
                || !snap.followLeft().equals(List.of(leftFollower))
                || !snap.followRight().equals(List.of(rightFollower))
                || snap.leftAmmoKindState() != HandAmmoState.EMPTY_SLOT
                || !snap.leftAmmoKindId().isEmpty()
                || snap.rightAmmoKindState() != HandAmmoState.EMPTY_SLOT
                || !snap.rightAmmoKindId().isEmpty()) {
            h.fail("snapshot from the walker's published readout mismatch: " + snap);
            return;
        }
        // The synthetic core has no live arm blocks, so forWalker reports empty hands;
        // feeding the real hand slots resolves the ammo kinds from the same weapon state.
        CombatWalkerArmamentHudPayload snapWithHands = CombatWalkerArmamentHudPayload.snapshot(chairPos,
                weapons, leftHand, rightHand, access.getArmamentReadout());
        if (!snapWithHands.active()
                || !snapWithHands.followLeft().equals(List.of(leftFollower))
                || !snapWithHands.followRight().equals(List.of(rightFollower))
                || snapWithHands.leftAmmoKindState() != HandAmmoState.AMMO_ITEM
                || !snapWithHands.leftAmmoKindId().equals("minecraft:iron_nugget")
                || snapWithHands.rightAmmoKindState() != HandAmmoState.AMMO_ITEM
                || !snapWithHands.rightAmmoKindId().equals("minecraft:iron_ingot")) {
            h.fail("snapshot with real hand slots over the coordinator readout mismatch: " + snapWithHands);
            return;
        }
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        CombatWalkerArmamentHudPayload.STREAM_CODEC.encode(buf, snapWithHands);
        CombatWalkerArmamentHudPayload decoded = CombatWalkerArmamentHudPayload.STREAM_CODEC.decode(buf);
        if (buf.readableBytes() != 0 || !decoded.equals(snapWithHands)) {
            h.fail("real snapshot did not survive the wire round-trip: " + decoded);
            return;
        }

        // Clearing the published readout removes followers at once but keeps the active snapshot.
        access.clearArmamentReadout();
        CombatWalkerArmamentHudPayload cleared = CombatWalkerArmamentHudPayload.forWalker(chairPos, core, access);
        if (!cleared.active() || !cleared.followLeft().isEmpty() || !cleared.followRight().isEmpty()) {
            h.fail("cleared armament readout must empty the follower lists: " + cleared);
            return;
        }
        CombatWalkerArmamentHudPayload clearedWithHands = CombatWalkerArmamentHudPayload.snapshot(chairPos,
                weapons, leftHand, rightHand, access.getArmamentReadout());
        if (!clearedWithHands.active() || !clearedWithHands.followLeft().isEmpty()
                || !clearedWithHands.followRight().isEmpty()
                || clearedWithHands.leftAmmoKindState() != HandAmmoState.AMMO_ITEM
                || clearedWithHands.rightAmmoKindState() != HandAmmoState.AMMO_ITEM) {
            h.fail("cleared armament readout must empty followers while hand kinds stay: " + clearedWithHands);
            return;
        }

        // A destroyed combat walker yields INACTIVE.
        access.setConstructionMode(false);
        access.damageCombatWalker(1000.0F);
        if (CombatWalkerArmamentHudPayload.forWalker(chairPos, core, access).active()) {
            h.fail("a destroyed combat walker must not publish an active armament HUD snapshot");
            return;
        }
        // A plain (non-combat) walker is inactive too.
        TestWalkerCore plain = new TestWalkerCore(corePos);
        plain.setLevel(level);
        if (CombatWalkerArmamentHudPayload.forWalker(chairPos, plain, (CombatWalkerAccess) plain).active()) {
            h.fail("a non-combat walker must not publish an active armament HUD snapshot");
            return;
        }

        // Real chair resolution mirrors the legacy HUD payload: a missing chair or a
        // chair without a linked/embedded combat walker yields INACTIVE.
        if (CombatWalkerArmamentHudPayload.forChair(level, chairPos).active()) {
            h.fail("armament HUD snapshot for a missing control chair must be INACTIVE");
            return;
        }
        level.setBlockAndUpdate(chairPos, ModRegistry.CONTROL_CHAIR.get().defaultBlockState());
        if (CombatWalkerArmamentHudPayload.forChair(level, chairPos).active()) {
            h.fail("armament HUD snapshot for an unlinked control chair must be INACTIVE");
            return;
        }
        if (CombatWalkerArmamentHudPayload.forChair(level, null).active()
                || CombatWalkerArmamentHudPayload.forWalker(corePos, core, null).active()) {
            h.fail("null chair/access inputs must yield INACTIVE");
            return;
        }
        h.succeed();
    }

    // ------------------------------------------------------------------
    // Readout display-name localisation keys and material fallback
    // ------------------------------------------------------------------

    @GameTest(template = "chair_test", batch = "hud_readout")
    public static void readoutDisplayNameUsesStableKeysAndMaterialFallbacks(GameTestHelper h) {
        StationReadout known = new StationReadout("cbc_mount:1", HUD + "cannon.autocannon.cast_iron",
                List.of("4"), TriggerGroup.PRIMARY, ActivationMode.HOLD, true);
        Component knownName = CombatWalkerArmamentHudPayload.readoutDisplayName(known);
        Object[] knownArgs = translatableArgs(h, knownName, HUD + "cannon.autocannon.cast_iron", 1);
        if (knownArgs == null) {
            return;
        }
        if (!(knownArgs[0] instanceof Component arg0) || !arg0.getString().equals("4")) {
            h.fail("known cannon name arg must be a literal component carrying the barrel count: " + knownName);
            return;
        }
        // Formatting must never throw on the dedicated server even when no translation is loaded.
        if (knownName.getString() == null) {
            h.fail("readout display name could not be formatted");
            return;
        }

        // Unknown CBC material: the big cannon *.other key, second arg falls back to the raw material path.
        StationReadout unknown = new StationReadout("cbc_mount:2", HUD + "cannon.cannon.other",
                List.of("7", CBC + ":unobtainium"), TriggerGroup.SECONDARY, ActivationMode.HOLD, true);
        Object[] unknownArgs = translatableArgs(h, CombatWalkerArmamentHudPayload.readoutDisplayName(unknown),
                HUD + "cannon.cannon.other", 2);
        if (unknownArgs == null) {
            return;
        }
        if (!(unknownArgs[0] instanceof Component barrel) || !barrel.getString().equals("7")
                || !(unknownArgs[1] instanceof Component unknownMat)
                || unknownMat.getContents() instanceof TranslatableContents
                || !unknownMat.getString().equals("unobtainium")) {
            h.fail("unknown CBC material must fall back to its raw path: " + unknown);
            return;
        }

        // Addon namespace: *.other key, second arg is the full material id.
        StationReadout addon = new StationReadout("cbc_mount:3", HUD + "cannon.autocannon.other",
                List.of("3", "addon_guns:plasma"), TriggerGroup.PRIMARY, ActivationMode.HOLD, true);
        Object[] addonArgs = translatableArgs(h, CombatWalkerArmamentHudPayload.readoutDisplayName(addon),
                HUD + "cannon.autocannon.other", 2);
        if (addonArgs == null) {
            return;
        }
        if (!(addonArgs[1] instanceof Component addonMat) || addonMat.getContents() instanceof TranslatableContents
                || !addonMat.getString().equals("addon_guns:plasma")) {
            h.fail("addon material arg must stay the full raw id: " + addon);
            return;
        }

        // A *.other readout carrying a bundled CBC material maps that arg to material.<path>.
        StationReadout mappedOther = new StationReadout("cbc_mount:4", HUD + "cannon.cannon.other",
                List.of("5", CBC + ":wrought_iron"), TriggerGroup.SECONDARY, ActivationMode.HOLD, true);
        Object[] mappedArgs = translatableArgs(h, CombatWalkerArmamentHudPayload.readoutDisplayName(mappedOther),
                HUD + "cannon.cannon.other", 2);
        if (mappedArgs == null) {
            return;
        }
        if (!(mappedArgs[1] instanceof Component mappedMat)
                || !(mappedMat.getContents() instanceof TranslatableContents mappedTemplate)
                || !mappedTemplate.getKey().equals("material.wrought_iron")) {
            h.fail("bundled material arg must resolve through its material.<path> key: " + mappedOther);
            return;
        }

        for (String path : List.of("cast_iron", "bronze", "steel", "log", "wrought_iron", "nethersteel")) {
            Component matComp = CombatWalkerArmamentHudPayload.materialDisplayName(CBC + ":" + path);
            if (!(matComp.getContents() instanceof TranslatableContents matTemplate)
                    || !matTemplate.getKey().equals("material." + path)) {
                h.fail("bundled material " + path + " must map to material." + path + ": " + matComp);
                return;
            }
        }
        Component addonMaterial = CombatWalkerArmamentHudPayload.materialDisplayName("addon_guns:plasma");
        Component malformed = CombatWalkerArmamentHudPayload.materialDisplayName("not a valid id!");
        Component empty = CombatWalkerArmamentHudPayload.materialDisplayName(null);
        if (addonMaterial.getContents() instanceof TranslatableContents
                || !addonMaterial.getString().equals("addon_guns:plasma")
                || malformed.getContents() instanceof TranslatableContents
                || !malformed.getString().equals("not a valid id!")
                || empty.getContents() instanceof TranslatableContents || !empty.getString().isEmpty()) {
            h.fail("material display fallbacks changed: addon=" + addonMaterial.getString()
                    + " malformed=" + malformed.getString() + " empty=" + empty.getString());
            return;
        }
        h.succeed();
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private static void expectAmmo(GameTestHelper h, String label, HandAmmo actual, HandAmmoState state, String id) {
        if (actual == null || actual.ammoKindState() != state || !id.equals(actual.ammoKindId())) {
            h.fail("hand ammo kind mismatch (" + label + "): expected state=" + state + " id='" + id
                    + "' but got " + actual);
        }
    }

    private static StationReadout follow(String id, TriggerGroup group, ActivationMode mode, boolean follows) {
        boolean autocannon = group == TriggerGroup.PRIMARY;
        String key = HUD + (autocannon ? "cannon.autocannon.cast_iron" : "cannon.cannon.bronze");
        return new StationReadout("cbc_mount:" + id, key, List.of(autocannon ? "4" : "5"), group, mode, follows);
    }

    private static Object[] translatableArgs(GameTestHelper h, Component component, String expectedKey,
                                             int expectedArgs) {
        if (!(component.getContents() instanceof TranslatableContents contents)) {
            h.fail("expected a translatable component for " + expectedKey + ", got " + component);
            return null;
        }
        if (!contents.getKey().equals(expectedKey) || contents.getArgs().length != expectedArgs) {
            h.fail("translation key/arg count mismatch: expected " + expectedKey + " with " + expectedArgs
                    + " args, got " + contents.getKey() + " args=" + contents.getArgs().length);
            return null;
        }
        return contents.getArgs();
    }

    private static void writeRawString(FriendlyByteBuf buf, String value) {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        buf.writeVarInt(bytes.length);
        buf.writeBytes(bytes);
    }

    private static void writeRawHand(FriendlyByteBuf buf, String id, int state) {
        writeRawString(buf, id);
        buf.writeByte(state);
    }

    private static void expectDecodeFails(GameTestHelper h, FriendlyByteBuf buf, String label) {
        boolean rejected;
        CombatWalkerArmamentHudPayload decoded = null;
        try {
            decoded = CombatWalkerArmamentHudPayload.STREAM_CODEC.decode(buf);
            rejected = false;
        } catch (RuntimeException expected) {
            rejected = true;
        }
        if (!rejected) {
            h.fail("armament HUD decoder accepted malformed input (" + label + "): " + decoded);
        }
    }
}
