package com.combatwalkers.gametest;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.content.CombatWalkerAccess;
import com.combatwalkers.content.ControlChairBlock;
import com.combatwalkers.content.ControlChairBlockEntity;
import com.combatwalkers.content.ControlChairMenu;
import com.combatwalkers.entity.ControlChairSeatEntity;
import com.combatwalkers.network.CombatWalkerAimPayload;
import dev.letitwalk.network.WalkerControlPayload;
import dev.ryanhcode.sable.index.SableTags;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.UUID;

@GameTestHolder(ModRegistry.MOD_ID)
@PrefixGameTestTemplate(false)
public final class ChairGameTests {
    private ChairGameTests() {
    }

    @GameTest(template = "chair_test")
    public static void chairRegistrationPersistenceAndPilotStation(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos pos = h.absolutePos(new BlockPos(1, 1, 1));
        BlockState state = ModRegistry.CONTROL_CHAIR.get().defaultBlockState()
                .setValue(ControlChairBlock.FACING, Direction.NORTH);
        level.setBlockAndUpdate(pos, state);

        if (!(level.getBlockEntity(pos) instanceof ControlChairBlockEntity chair)) {
            h.fail("control chair block entity missing or wrong type");
            return;
        }
        if (chair.getType() != ModRegistry.CONTROL_CHAIR_BE.get()) {
            h.fail("control chair block entity returned wrong type: " + chair.getType());
            return;
        }

        UUID walker = UUID.randomUUID();
        chair.linkedWalker = walker;
        if (chair.isFireControlUnlocked()) {
            h.fail("control chair fire control must default to locked");
            return;
        }
        if (!chair.setFireControlUnlocked(true) || !chair.isFireControlUnlocked()
                || chair.setFireControlUnlocked(true)) {
            h.fail("control chair fire control toggle did not persist in BE state");
            return;
        }
        CompoundTag saved = chair.saveWithFullMetadata(level.registryAccess());
        BlockEntity loaded = BlockEntity.loadStatic(pos, state, saved, level.registryAccess());
        if (!(loaded instanceof ControlChairBlockEntity loadedChair)) {
            h.fail("control chair block entity did not reload: " + loaded);
            return;
        }
        if (loadedChair.getType() != ModRegistry.CONTROL_CHAIR_BE.get()) {
            h.fail("reloaded block entity has wrong type: " + loadedChair.getType());
            return;
        }
        if (!walker.equals(loadedChair.linkedWalker)) {
            h.fail("linkedWalker was not preserved: " + loadedChair.linkedWalker);
            return;
        }
        if (!loadedChair.isFireControlUnlocked()) {
            h.fail("control chair fire control unlock was not preserved");
            return;
        }

        ItemStack stack = new ItemStack(ModRegistry.CONTROL_CHAIR_ITEM.get());
        ModRegistry.CONTROL_CHAIR_ITEM.get().link(stack, walker);
        if (!walker.equals(ModRegistry.CONTROL_CHAIR_ITEM.get().linked(stack))) {
            h.fail("item link was not stored");
            return;
        }
        BlockPos placed = h.absolutePos(new BlockPos(3, 1, 1));
        level.setBlockAndUpdate(placed, state);
        BlockItem.updateCustomBlockEntityTag(level, null, placed, stack);
        if (!(level.getBlockEntity(placed) instanceof ControlChairBlockEntity placedChair)
                || !walker.equals(placedChair.linkedWalker)) {
            h.fail("item linkedWalker was not applied to placed chair");
            return;
        }

        Player menuPlayer = h.makeMockPlayer(GameType.SURVIVAL);
        var menu = placedChair.createMenu(1, menuPlayer.getInventory(), menuPlayer);
        if (!(menu instanceof ControlChairMenu chairMenu)) {
            h.fail("control chair did not create ControlChairMenu: " + menu);
            return;
        }
        if (chairMenu.getType() != ModRegistry.CONTROL_CHAIR_MENU.get()) {
            h.fail("ControlChairMenu has wrong menu type: " + chairMenu.getType());
            return;
        }
        if (!placed.equals(chairMenu.chairPos())) {
            h.fail("ControlChairMenu chairPos mismatch: " + chairMenu.chairPos());
            return;
        }
        if (chairMenu.fireControlUnlocked()) {
            h.fail("new control chair menu must report fire control locked");
            return;
        }
        placedChair.setFireControlUnlocked(true);
        if (!chairMenu.fireControlUnlocked()) {
            h.fail("ControlChairMenu did not reflect chair fire control unlock");
            return;
        }
        TestWalkerCore aimCore = new TestWalkerCore(pos);
        CombatWalkerAccess aimAccess = (CombatWalkerAccess) aimCore;
        aimAccess.convertToCombatWalker();
        Vec3 aimTarget = new Vec3(4.5D, 70.0D, -2.25D);
        placedChair.setFireControlUnlocked(false);
        aimAccess.setFireControlArmed(true);
        aimAccess.setFireHeld(true, true, 100L);
        CombatWalkerAimPayload.applyAim(placedChair, aimCore, aimAccess, true, aimTarget, 100L);
        if (aimAccess.getAimTarget(100L) != null || aimAccess.isFireControlArmed()
                || aimAccess.isFireHeld(true, 100L) || aimAccess.isFireHeld(false, 100L)) {
            h.fail("locked chair accepted an aim target or kept fire control armed");
            return;
        }
        placedChair.setFireControlUnlocked(true);
        CombatWalkerAimPayload.applyAim(placedChair, aimCore, aimAccess, true, aimTarget, 100L);
        if (!aimTarget.equals(aimAccess.getAimTarget(105L)) || !aimAccess.isFireControlArmed()) {
            h.fail("unlocked chair did not store the aim target or arm fire control");
            return;
        }
        placedChair.setFireControlUnlocked(false);
        CombatWalkerAimPayload.applyAim(placedChair, aimCore, aimAccess, true, aimTarget, 101L);
        if (aimAccess.getAimTarget(101L) != null || aimAccess.isFireControlArmed()) {
            h.fail("locking fire control did not clear the stored aim target / disarm fire control");
            return;
        }

        var seatType = BuiltInRegistries.ENTITY_TYPE.wrapAsHolder(ModRegistry.CONTROL_CHAIR_SEAT.get());
        if (!seatType.is(SableTags.RETAIN_IN_SUB_LEVEL)) {
            h.fail("control_chair_seat is missing from sable:retain_in_sub_level");
            return;
        }
        if (!seatType.is(SableTags.DESTROY_WITH_SUB_LEVEL)) {
            h.fail("control_chair_seat is missing from sable:destroy_with_sub_level");
            return;
        }

        BlockPos seatPos = h.absolutePos(new BlockPos(1, 1, 3));
        BlockState seatState = state;
        level.setBlockAndUpdate(seatPos, seatState);
        Player player = h.makeMockPlayer(GameType.SURVIVAL);
        player.setPos(seatPos.getX() + 0.5, seatPos.getY() + 0.5, seatPos.getZ() + 0.5);
        InteractionResult result = seatState.useWithoutItem(level, player,
                new BlockHitResult(Vec3.atCenterOf(seatPos), Direction.UP, seatPos, false));
        if (!result.consumesAction()) {
            h.fail("sitting interaction did not consume: " + result);
            return;
        }
        if (!(player.getVehicle() instanceof ControlChairSeatEntity seat)) {
            h.fail("player was not mounted on chair seat, vehicle=" + player.getVehicle());
            return;
        }
        if (!seatPos.equals(seat.chairPos())) {
            h.fail("seat chairPos mismatch: " + seat.chairPos());
            return;
        }

        // Walkers now accept stock control payloads only from the seated driver
        // of a linked walker. This unseated caller must be rejected before the
        // chair block entity receives the keys.
        FakePlayer unseatedPilot = FakePlayerFactory.getMinecraft(level);
        unseatedPilot.setPos(seatPos.getX() + 0.5, seatPos.getY() + 0.5, seatPos.getZ() + 0.5);
        WalkerControlPayload.apply(new WalkerControlPayload(seatPos, 1, (byte) 0, (byte) 0), unseatedPilot);
        if (!(level.getBlockEntity(seatPos) instanceof ControlChairBlockEntity piloted)) {
            h.fail("chair block entity missing during pilot payload");
            return;
        }
        if (piloted.keys != 0) {
            h.fail("unseated stock WalkerControlPayload bypassed chair driver authority, keys=" + piloted.keys);
            return;
        }

        player.stopRiding();
        if (player.isPassenger()) {
            h.fail("player still riding after stopRiding");
            return;
        }
        seat.tick();
        if (!seat.isRemoved()) {
            h.fail("empty chair seat was not discarded");
            return;
        }

        // Marked face activation: clicking the north face of emitterBlock powers emitterBlock
        // from its north side (same weak-signal semantics as SableLife output faces).
        BlockPos emitterBlock = h.absolutePos(new BlockPos(5, 1, 5));
        level.setBlockAndUpdate(emitterBlock, net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
        BlockPos sourcePos = emitterBlock.north();
        var faceOwner = new com.combatwalkers.content.ChairFaceSignals.Owner(UUID.randomUUID(), pos);
        var signals = new java.util.HashMap<com.combatwalkers.content.ChairFaceSignals.SignalFace, Integer>();
        signals.put(new com.combatwalkers.content.ChairFaceSignals.SignalFace(sourcePos, Direction.SOUTH), 15);
        com.combatwalkers.content.ChairFaceSignals.setActive(level, faceOwner, signals);
        if (level.getSignal(sourcePos, Direction.NORTH) != 15) {
            h.fail("marked face weak signal not returned by getSignal: "
                    + level.getSignal(sourcePos, Direction.NORTH));
            return;
        }
        // Only the marked face may emit; the five other sides must stay unpowered.
        for (Direction d : Direction.values()) {
            int sig = d == Direction.NORTH ? 15 : 0;
            int actual = level.getSignal(emitterBlock.relative(d), d);
            if (actual != sig) {
                h.fail("marked face leaked signal on side " + d + ": expected " + sig + " got " + actual);
                return;
            }
        }
        if (!level.hasNeighborSignal(emitterBlock)) {
            h.fail("marked face did not power the marked block");
            return;
        }
        com.combatwalkers.content.ChairFaceSignals.clear(level, faceOwner);
        if (level.getSignal(sourcePos, Direction.NORTH) != 0 || level.hasNeighborSignal(emitterBlock)) {
            h.fail("marked face signal was not cleared");
            return;
        }

        // Redstone channel function: a frequency pair can be pressed/refreshed/released.
        var channelOwner = new com.combatwalkers.content.ChairRedstoneChannels.Owner(UUID.randomUUID(), pos);
        var channelPair = new com.combatwalkers.content.RedstoneChannelPair(
                new ItemStack(net.minecraft.world.item.Items.REDSTONE),
                new ItemStack(net.minecraft.world.item.Items.GLOWSTONE_DUST));
        com.combatwalkers.content.ChairRedstoneChannels.setActive(level, channelOwner, java.util.List.of(channelPair));
        com.combatwalkers.content.ChairRedstoneChannels.clear(level, channelOwner);

        h.succeed();
    }

    private static final class TestLinkReceiver implements com.simibubi.create.content.redstone.link.IRedstoneLinkable {
        private final BlockPos pos;
        private final net.createmod.catnip.data.Couple<com.simibubi.create.content.redstone.link.RedstoneLinkNetworkHandler.Frequency> key;
        private int strength;
        private int minStrength = 15;
        private int zeroTicks;

        private TestLinkReceiver(BlockPos pos,
                net.createmod.catnip.data.Couple<com.simibubi.create.content.redstone.link.RedstoneLinkNetworkHandler.Frequency> key) {
            this.pos = pos;
            this.key = key;
        }

        @Override
        public int getTransmittedStrength() {
            return 0;
        }

        @Override
        public void setReceivedStrength(int power) {
            this.strength = power;
            if (power < minStrength) {
                minStrength = power;
            }
            if (power <= 0) {
                zeroTicks++;
            }
        }

        @Override
        public boolean isListening() {
            return true;
        }

        @Override
        public boolean isAlive() {
            return true;
        }

        @Override
        public BlockPos getLocation() {
            return pos;
        }

        @Override
        public net.createmod.catnip.data.Couple<com.simibubi.create.content.redstone.link.RedstoneLinkNetworkHandler.Frequency> getNetworkKey() {
            return key;
        }
    }

    @GameTest(template = "chair_test")
    public static void redstoneChannelHeldContinuously(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos pos = h.absolutePos(new BlockPos(1, 1, 1));
        ItemStack first = new ItemStack(net.minecraft.world.item.Items.REDSTONE);
        ItemStack second = new ItemStack(net.minecraft.world.item.Items.GLOWSTONE_DUST);
        var key = net.createmod.catnip.data.Couple.create(
                com.simibubi.create.content.redstone.link.RedstoneLinkNetworkHandler.Frequency.of(first),
                com.simibubi.create.content.redstone.link.RedstoneLinkNetworkHandler.Frequency.of(second));
        TestLinkReceiver receiver = new TestLinkReceiver(pos.offset(2, 0, 0), key);
        com.simibubi.create.Create.REDSTONE_LINK_NETWORK_HANDLER.addToNetwork(level, receiver);
        var owner = new com.combatwalkers.content.ChairRedstoneChannels.Owner(UUID.randomUUID(), pos);
        var firstCopy = new com.combatwalkers.content.RedstoneChannelPair(
                new ItemStack(net.minecraft.world.item.Items.REDSTONE),
                new ItemStack(net.minecraft.world.item.Items.GLOWSTONE_DUST));
        var secondCopy = new com.combatwalkers.content.RedstoneChannelPair(
                new ItemStack(net.minecraft.world.item.Items.REDSTONE),
                new ItemStack(net.minecraft.world.item.Items.GLOWSTONE_DUST));
        if (!firstCopy.equals(secondCopy) || firstCopy.hashCode() != secondCopy.hashCode()) {
            h.fail("frequency item pairs with identical items must compare equal");
            return;
        }
        var wrenchItem = BuiltInRegistries.ITEM.get(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("create", "wrench"));
        CompoundTag wrenchTag = new ItemStack(wrenchItem).saveOptional(level.registryAccess()) instanceof CompoundTag t ? t : new CompoundTag();
        ItemStack wrenchA = ItemStack.parseOptional(level.registryAccess(), wrenchTag);
        ItemStack wrenchB = ItemStack.parseOptional(level.registryAccess(), wrenchTag.copy());
        var wrenchPairA = new com.combatwalkers.content.RedstoneChannelPair(wrenchA, wrenchA);
        var wrenchPairB = new com.combatwalkers.content.RedstoneChannelPair(wrenchB, wrenchB);
        if (!wrenchPairA.equals(wrenchPairB) || wrenchPairA.hashCode() != wrenchPairB.hashCode()) {
            h.fail("frequency item pairs with identical components must compare equal");
            return;
        }
        // Hold the key: client refreshes the payload every 5 ticks; entries expire after 30 unreported ticks.
        int[] ticks = {0};
        h.onEachTick(() -> {
            if (ticks[0] < 45 && ticks[0] % 5 == 0) {
                com.combatwalkers.content.ChairRedstoneChannels.setActive(level, owner, List.of(firstCopy));
            }
            ticks[0]++;
        });
        h.runAfterDelay(45, () -> {
            if (receiver.zeroTicks > 0 || receiver.minStrength < 15) {
                h.fail("redstone link signal dropped while held: zeroTicks=" + receiver.zeroTicks
                        + " min=" + receiver.minStrength);
                return;
            }
            // Stop refreshing: like Create's ManualFrequencyEntry, the entry must expire after 30 ticks.
            h.runAfterDelay(32, () -> {
                if (receiver.strength != 0) {
                    h.fail("redstone link signal did not expire after refresh stopped: " + receiver.strength);
                    return;
                }
                com.combatwalkers.content.ChairRedstoneChannels.clear(level, owner);
                h.succeed();
            });
        });
    }

    private static class TestWalkerCore extends dev.letitwalk.content.WalkerCoreBlockEntity {
        private TestWalkerCore(BlockPos pos) {
            super(dev.letitwalk.ModContent.WALKER_CORE_BE.get(), pos, dev.letitwalk.ModContent.WALKER_CORE.get().defaultBlockState());
        }
    }

    @GameTest(template = "chair_test")
    public static void walkerDirectAndAnalogInputMerge(GameTestHelper h) {
        BlockPos pos = h.absolutePos(new BlockPos(1, 1, 1));
        TestWalkerCore core = new TestWalkerCore(pos);
        int direct = 1 | (4 << 8);
        int analogDash = 65536 | (2 << 8);
        core.receiveInput(direct, 100L);
        core.receiveAnalog(analogDash, 0.0, 0.0, 100L);
        if ((core.input & 1) == 0 || (core.input & 65536) == 0) {
            h.fail("direct movement and proxy DASH were not merged, input=" + core.input);
            return;
        }
        if (core.analogDrive < 0.99D) {
            h.fail("direct movement lost analogDrive=1 when proxy analog drive=0, got " + core.analogDrive);
            return;
        }
        if (((core.input >> 8) & 7) != 4) {
            h.fail("direct movement gear was overwritten by proxy gear, input=" + core.input);
            return;
        }
        core.receiveInput(direct, 105L);
        core.receiveAnalog(analogDash, 0.0, 0.0, 105L);
        core.receiveInput(4 << 8, 110L);
        if ((core.input & 1) != 0 || (core.input & 65536) == 0) {
            h.fail("releasing movement did not clear W while keeping proxy DASH, input=" + core.input);
            return;
        }
        core.receiveAnalog(analogDash, 0.0, 0.0, 121L);
        if (core.input != analogDash) {
            h.fail("expired direct overlay was not dropped, input=" + core.input + " expected=" + analogDash);
            return;
        }
        if (Math.abs(core.analogDrive) > 0.001D) {
            h.fail("analogDrive did not fall back to proxy drive after direct expiry: " + core.analogDrive);
            return;
        }
        core.receiveAnalog(0, 0.0, 0.0, 122L);
        if (core.input != 0) {
            h.fail("release of both sources did not clear input: " + core.input);
            return;
        }
        core.receiveAnalog(1 | 4, 0.375D, 0.625D, 123L);
        if (core.analogDrive != 0.375D || core.analogTurn != 0.625D) {
            h.fail("analog strengths did not survive merging");
            return;
        }
        core.receiveInput(4, 124L);
        if (core.analogDrive != 0.375D || core.analogTurn != 1.0D) {
            h.fail("direct steering should override only the turn axis");
            return;
        }
        core.receiveInput(1, 125L);
        if (core.analogDrive != 1.0D || core.analogTurn != 0.625D) {
            h.fail("direct movement should override only the drive axis");
            return;
        }
        core.receiveInput(4 | (1 << 18), 126L);
        if (core.analogDrive != 1.0D || core.analogTurn != 0.625D) {
            h.fail("crab steering should use the drive axis");
            return;
        }
        h.succeed();
    }

}
