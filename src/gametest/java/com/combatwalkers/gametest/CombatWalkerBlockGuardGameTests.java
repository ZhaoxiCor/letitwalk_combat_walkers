package com.combatwalkers.gametest;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.config.CombatWalkersConfig;
import com.combatwalkers.content.CombatWalkerAccess;
import com.combatwalkers.content.CombatWalkerBlockGuard;
import com.combatwalkers.content.CombatWalkerControllerBlock;
import com.combatwalkers.content.CombatWalkerDamageEvent;
import com.combatwalkers.content.CombatWalkerHitType;
import com.combatwalkers.content.CombatWalkerState;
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
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * GameTests for the generic block-change guard: a live combat walker with
 * construction mode OFF denies external block replacements and settles a
 * configurable fallback hit through {@code CombatWalkerDamage}, once per tick.
 */
@GameTestHolder(ModRegistry.MOD_ID)
@PrefixGameTestTemplate(false)
public final class CombatWalkerBlockGuardGameTests {
    private static final int SETTLE_TICKS = 80;
    private static final double EPSILON = 1.0E-3D;
    private static final double DEFAULT_FALLBACK = 8.0D;
    private static final String BATCH = "combat_walker_block_guard";

    private CombatWalkerBlockGuardGameTests() {
    }

    private static final class Rig {
        @Nullable
        SubLevel hull;
        @Nullable
        WalkerCoreBlockEntity core;
        @Nullable
        CombatWalkerAccess access;
        @Nullable
        CombatWalkerState state;
        @Nullable
        BlockPos first;
        @Nullable
        BlockPos second;
        double actual;
        int hits;
        int blockHits;
        int explosionHits;
        final List<String> types = new ArrayList<>();

        void bind(GameTestHelper h, ServerLevel level, BlockPos pad) {
            SubLevel sub = findWalker(h, pad);
            WalkerCoreBlockEntity found = sub == null ? null : coreAt(level, sub);
            if (sub == null || found == null || !(found instanceof CombatWalkerAccess combatAccess)
                    || !combatAccess.convertToCombatWalker()) {
                h.fail("giant walker rig did not produce a convertible core: sub=" + sub + " core=" + found);
                return;
            }
            combatAccess.setConstructionMode(false);
            hull = sub;
            core = found;
            access = combatAccess;
            state = combatAccess.getCombatWalkerState();
            WalkerCoreBlockEntity coreRef = found;
            NeoForge.EVENT_BUS.addListener(CombatWalkerDamageEvent.Post.class, event -> {
                if (event.getCore() == coreRef) {
                    actual += event.getActualDamage();
                    hits++;
                    CombatWalkerHitType type = event.getHit().type();
                    types.add(type.name());
                    if (type == CombatWalkerHitType.BLOCK) {
                        blockHits++;
                    } else if (type == CombatWalkerHitType.EXPLOSION) {
                        explosionHits++;
                    }
                }
            });
            locateProtectedBlocks(level, found);
        }

        private void locateProtectedBlocks(ServerLevel level, WalkerCoreBlockEntity found) {
            BlockPos center = found.getBlockPos();
            for (int dx = -4; dx <= 4; dx++) {
                for (int dy = -4; dy <= 4; dy++) {
                    for (int dz = -4; dz <= 4; dz++) {
                        BlockPos candidate = center.offset(dx, dy, dz);
                        BlockState stateAt = level.getBlockState(candidate);
                        if (stateAt.isAir() || level.getBlockEntity(candidate) != null) {
                            continue;
                        }
                        if (CombatWalkerControllerBlock.findWalkerCore(level, candidate) != found) {
                            continue;
                        }
                        if (first == null) {
                            first = candidate.immutable();
                        } else if (second == null && !candidate.equals(first)) {
                            second = candidate.immutable();
                            return;
                        }
                    }
                }
            }
        }
    }

    @GameTest(template = "walker_arena", batch = BATCH, timeoutTicks = 700)
    public static void protectedBlockChangesAreDeniedAndChargeFallback(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        CombatWalkersConfig.BLOCK_CHANGE_FALLBACK_DAMAGE.set(DEFAULT_FALLBACK);
        Rig rig = new Rig();
        buildGiant(h, level, 300);
        h.startSequence()
                .thenExecuteFor(SETTLE_TICKS, () -> {
                })
                .thenExecute(() -> rig.bind(h, level, padOf(300)))
                .thenExecuteFor(3, () -> {
                })
                .thenExecute(() -> checkDenyAndFallback(h, level, rig))
                .thenExecuteFor(5, () -> {
                })
                .thenExecute(() -> checkDestroyAndExempt(h, level, rig))
                .thenExecuteFor(5, () -> {
                })
                .thenExecute(() -> checkConfiguredAmount(h, level, rig))
                .thenExecute(() -> {
                    CombatWalkersConfig.BLOCK_CHANGE_FALLBACK_DAMAGE.set(DEFAULT_FALLBACK);
                    h.succeed();
                });
    }

    private static void checkDenyAndFallback(GameTestHelper h, ServerLevel level, Rig rig) {
        if (rig.first == null || rig.second == null || rig.state == null) {
            h.fail("no protected walker blocks were found near the core");
            return;
        }
        BlockState beforeFirst = level.getBlockState(rig.first);
        BlockState beforeSecond = level.getBlockState(rig.second);
        double shieldBefore = rig.state.shield();
        double armorBefore = rig.state.armor();

        boolean changedFirst = level.setBlock(rig.first, Blocks.AIR.defaultBlockState(), 3);
        boolean changedSecond = level.setBlock(rig.second, Blocks.AIR.defaultBlockState(), 3);

        if (changedFirst || changedSecond) {
            h.fail("setBlock on protected walker blocks was not denied: first=" + changedFirst
                    + " second=" + changedSecond);
            return;
        }
        if (!level.getBlockState(rig.first).equals(beforeFirst)
                || !level.getBlockState(rig.second).equals(beforeSecond)) {
            h.fail("denied setBlock still changed a protected walker block");
            return;
        }
        if (rig.hits != 1 || rig.blockHits != 1 || !rig.types.equals(List.of("BLOCK"))) {
            h.fail("two denied block changes in one tick must settle exactly one BLOCK fallback: hits="
                    + rig.hits + " blockHits=" + rig.blockHits + " types=" + rig.types);
            return;
        }
        if (rig.actual <= 0.0D) {
            h.fail("block-change fallback settled with no damage: actual=" + rig.actual);
            return;
        }
        if (rig.state.shield() >= shieldBefore && rig.state.armor() >= armorBefore) {
            h.fail("block-change fallback did not reduce walker pools: shield " + shieldBefore + " -> "
                    + rig.state.shield() + " armor " + armorBefore + " -> " + rig.state.armor());
            return;
        }
        if (rig.state.isDestroyed()) {
            h.fail("block-change fallback unexpectedly destroyed the walker");
        }
    }

    private static void checkDestroyAndExempt(GameTestHelper h, ServerLevel level, Rig rig) {
        if (rig.first == null || rig.second == null) {
            return;
        }
        BlockState before = level.getBlockState(rig.first);
        int hitsBefore = rig.hits;
        boolean destroyed = level.destroyBlock(rig.first, false);
        if (destroyed) {
            h.fail("destroyBlock on a protected walker block was not denied");
            return;
        }
        if (!level.getBlockState(rig.first).equals(before)) {
            h.fail("denied destroyBlock still changed the protected walker block");
            return;
        }
        if (rig.hits != hitsBefore + 1 || rig.blockHits != 2) {
            h.fail("destroyBlock deny did not settle one new BLOCK fallback: hits=" + rig.hits
                    + " blockHits=" + rig.blockHits + " types=" + rig.types);
            return;
        }

        BlockState original = level.getBlockState(rig.first);
        int hitsBeforeExempt = rig.hits;
        boolean edited = CombatWalkerBlockGuard.exempt(
                () -> level.setBlock(rig.first, Blocks.AIR.defaultBlockState(), 3));
        if (!edited || !level.getBlockState(rig.first).isAir()) {
            h.fail("exempt internal edit was blocked by the guard: edited=" + edited
                    + " state=" + level.getBlockState(rig.first));
            return;
        }
        if (rig.hits != hitsBeforeExempt) {
            h.fail("exempt internal edit settled damage: hits " + hitsBeforeExempt + " -> " + rig.hits);
            return;
        }
        boolean restored = CombatWalkerBlockGuard.exempt(() -> level.setBlock(rig.first, original, 3));
        if (!restored || !level.getBlockState(rig.first).equals(original)) {
            h.fail("could not restore the exempt-edited walker block: restored=" + restored
                    + " state=" + level.getBlockState(rig.first));
        }
    }

    private static void checkConfiguredAmount(GameTestHelper h, ServerLevel level, Rig rig) {
        if (rig.second == null) {
            return;
        }
        BlockState before = level.getBlockState(rig.second);
        double actualBefore = rig.actual;
        int hitsBefore = rig.hits;
        CombatWalkersConfig.BLOCK_CHANGE_FALLBACK_DAMAGE.set(3.5D);
        boolean changed;
        try {
            changed = level.setBlock(rig.second, Blocks.AIR.defaultBlockState(), 3);
        } finally {
            CombatWalkersConfig.BLOCK_CHANGE_FALLBACK_DAMAGE.set(DEFAULT_FALLBACK);
        }
        if (changed || !level.getBlockState(rig.second).equals(before)) {
            h.fail("setBlock was not denied with a custom fallback amount");
            return;
        }
        if (rig.hits != hitsBefore + 1) {
            h.fail("custom fallback amount did not settle one hit: hits " + hitsBefore + " -> " + rig.hits);
            return;
        }
        double delta = rig.actual - actualBefore;
        if (Math.abs(delta - 3.5D) > EPSILON) {
            h.fail("configured blockChanges.fallbackDamage=3.5 was not applied: settled " + delta);
        }
    }

    @GameTest(template = "walker_arena", batch = BATCH, timeoutTicks = 700)
    public static void constructionModeAllowsEditsWithoutFallback(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        CombatWalkersConfig.BLOCK_CHANGE_FALLBACK_DAMAGE.set(DEFAULT_FALLBACK);
        Rig rig = new Rig();
        buildGiant(h, level, 301);
        h.startSequence()
                .thenExecuteFor(SETTLE_TICKS, () -> {
                })
                .thenExecute(() -> rig.bind(h, level, padOf(301)))
                .thenExecuteFor(3, () -> {
                })
                .thenExecute(() -> checkConstructionEdits(h, level, rig));
    }

    private static void checkConstructionEdits(GameTestHelper h, ServerLevel level, Rig rig) {
        if (rig.first == null || rig.access == null) {
            h.fail("no protected walker block or access for construction test");
            return;
        }
        BlockState original = level.getBlockState(rig.first);
        rig.access.setConstructionMode(true);
        boolean removed = level.setBlock(rig.first, Blocks.AIR.defaultBlockState(), 3);
        if (!removed || !level.getBlockState(rig.first).isAir()) {
            h.fail("construction mode ON must allow replacing walker blocks: removed=" + removed
                    + " state=" + level.getBlockState(rig.first));
            return;
        }
        if (rig.hits != 0) {
            h.fail("construction mode edit settled damage: hits=" + rig.hits + " types=" + rig.types);
            return;
        }
        boolean placedBack = level.setBlock(rig.first, original, 3);
        if (!placedBack || !level.getBlockState(rig.first).equals(original)) {
            h.fail("construction mode ON must allow restoring the walker block: placed=" + placedBack);
            return;
        }
        boolean destroyed = level.destroyBlock(rig.first, false);
        if (!destroyed || !level.getBlockState(rig.first).isAir()) {
            h.fail("construction mode ON must allow destroyBlock: destroyed=" + destroyed);
            return;
        }
        if (rig.hits != 0) {
            h.fail("construction mode destroyBlock settled damage: hits=" + rig.hits + " types=" + rig.types);
            return;
        }
        if (!level.setBlock(rig.first, original, 3)) {
            h.fail("could not restore walker block before leaving construction mode");
            return;
        }
        rig.access.setConstructionMode(false);
        int hitsBefore = rig.hits;
        boolean denied = !level.setBlock(rig.first, Blocks.AIR.defaultBlockState(), 3);
        if (!denied || !level.getBlockState(rig.first).equals(original)) {
            h.fail("after construction mode OFF the block edit must be denied: denied=" + denied
                    + " state=" + level.getBlockState(rig.first));
            return;
        }
        if (rig.hits != hitsBefore + 1 || rig.blockHits != 1) {
            h.fail("after construction mode OFF the denied edit must settle one BLOCK hit: hits="
                    + rig.hits + " blockHits=" + rig.blockHits);
            return;
        }
        h.succeed();
    }

    @GameTest(template = "walker_arena", batch = BATCH, timeoutTicks = 700)
    public static void explosionGriefingDoesNotDoubleChargeFallback(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        CombatWalkersConfig.BLOCK_CHANGE_FALLBACK_DAMAGE.set(DEFAULT_FALLBACK);
        Rig rig = new Rig();
        buildGiant(h, level, 302);
        h.startSequence()
                .thenExecuteFor(SETTLE_TICKS, () -> {
                })
                .thenExecute(() -> rig.bind(h, level, padOf(302)))
                .thenExecuteFor(3, () -> {
                })
                .thenExecute(() -> checkExplosion(h, level, rig));
    }

    private static void checkExplosion(GameTestHelper h, ServerLevel level, Rig rig) {
        if (rig.first == null || rig.hull == null || rig.state == null) {
            h.fail("explosion rig was not bound");
            return;
        }
        BlockState before = level.getBlockState(rig.first);
        Vec3 world = rig.hull.logicalPose().transformPosition(Vec3.atCenterOf(rig.first));
        level.explode(null, world.x, world.y, world.z, 3.0F, Level.ExplosionInteraction.TNT);

        if (!level.getBlockState(rig.first).equals(before)) {
            h.fail("explosion changed a protected walker block: " + before + " -> "
                    + level.getBlockState(rig.first));
            return;
        }
        if (rig.explosionHits < 1) {
            h.fail("explosion did not settle through the explosion channel: hits=" + rig.hits
                    + " types=" + rig.types + " actual=" + rig.actual);
            return;
        }
        if (rig.blockHits != 0) {
            h.fail("explosion griefing added a BLOCK fallback on top of the explosion channel: types="
                    + rig.types);
            return;
        }
        if (rig.actual <= 0.0D) {
            h.fail("explosion dealt no damage to the walker");
            return;
        }
        h.succeed();
    }

    private static void buildGiant(GameTestHelper h, ServerLevel level, int slot) {
        BlockPos pad = giantPad(level, slot);
        BlockPos placedCore = DemoWalkers.place(level, pad.above(), Direction.SOUTH,
                DemoWalkers.Type.BUILT_GIANT, pad.getY() + 1);
        Component assembled = WalkerAssembler.assemble(level, placedCore);
        if (assembled == null || assembled.getString().toLowerCase(Locale.ROOT).contains("could not")
                || assembled.getString().toLowerCase(Locale.ROOT).contains("need")) {
            h.fail("walker assembly for block guard test failed: " + assembled);
        }
    }

    private static BlockPos padOf(int slot) {
        return new BlockPos(slot * 96, 100, 0);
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
