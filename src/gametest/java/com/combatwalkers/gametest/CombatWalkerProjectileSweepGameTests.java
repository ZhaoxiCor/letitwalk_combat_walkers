package com.combatwalkers.gametest;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.config.CombatWalkersConfig;
import com.combatwalkers.content.CombatWalkerAccess;
import com.combatwalkers.content.CombatWalkerDamageEvent;
import com.combatwalkers.content.CombatWalkerHit;
import com.combatwalkers.content.CombatWalkerHitType;
import com.combatwalkers.content.CombatWalkerHitbox;
import com.combatwalkers.content.CombatWalkerHitboxManager;
import com.combatwalkers.content.CombatWalkerProjectileSweep;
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
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.Snowball;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * GameTests for the fast-projectile sweep layer: a projectile whose own tick
 * crosses the walker without self-reporting a hit is billed once with its own
 * damage (or the configured fallback), repeated sweeps of the same projectile
 * in one tick settle once, and a vanilla arrow that hits the hitbox proxy
 * itself is not billed a second time by the sweep.
 */
@GameTestHolder(ModRegistry.MOD_ID)
@PrefixGameTestTemplate(false)
public final class CombatWalkerProjectileSweepGameTests {
    private static final int SETTLE_TICKS = 80;
    private static final double EPSILON = 1.0E-3D;
    private static final double SWEEP_FALLBACK = 6.0D;
    private static final String BATCH = "combat_walker_sweep";

    private CombatWalkerProjectileSweepGameTests() {
    }

    private record Hit(CombatWalkerHitType type, UUID directEntityId, double actual, @Nullable Vec3 position) {
    }

    private static final class Rig {
        @Nullable
        SubLevel hull;
        @Nullable
        WalkerCoreBlockEntity core;
        @Nullable
        CombatWalkerHitbox proxy;
        @Nullable
        CombatWalkerState state;
        final List<Hit> hits = new ArrayList<>();

        void convert(GameTestHelper h, ServerLevel level, BlockPos pad) {
            SubLevel sub = findWalker(h, pad);
            WalkerCoreBlockEntity found = sub == null ? null : coreAt(level, sub);
            if (sub == null || found == null || !(found instanceof CombatWalkerAccess access)
                    || !access.convertToCombatWalker()) {
                h.fail("giant walker rig did not produce a convertible core: sub=" + sub + " core=" + found);
                return;
            }
            access.setConstructionMode(false);
            hull = sub;
            core = found;
            state = access.getCombatWalkerState();
        }

        void attach(GameTestHelper h) {
            if (core == null) {
                return;
            }
            proxy = CombatWalkerHitboxManager.proxyFor(core.walkerId());
            if (proxy == null) {
                h.fail("hitbox proxy was not created for the giant walker");
                return;
            }
            WalkerCoreBlockEntity coreRef = core;
            NeoForge.EVENT_BUS.addListener(CombatWalkerDamageEvent.Post.class, event -> {
                if (event.getCore() == coreRef) {
                    CombatWalkerHit hit = event.getHit();
                    hits.add(new Hit(hit.type(),
                            hit.directEntity() == null ? null : hit.directEntity().getUUID(),
                            event.getActualDamage(), hit.hitPosition()));
                }
            });
        }

        int hitsFor(UUID projectileId) {
            int count = 0;
            for (Hit hit : hits) {
                if (projectileId.equals(hit.directEntityId())) {
                    count++;
                }
            }
            return count;
        }
    }

    @GameTest(template = "walker_arena", batch = BATCH, timeoutTicks = 700)
    public static void sweepCatchesMissedFastProjectileAndDedups(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        CombatWalkersConfig.PROJECTILE_SWEEP_FALLBACK_DAMAGE.set(SWEEP_FALLBACK);
        Rig rig = new Rig();
        buildGiant(h, level, 310);
        h.startSequence()
                .thenExecuteFor(SETTLE_TICKS, () -> {
                })
                .thenExecute(() -> rig.convert(h, level, padOf(310)))
                .thenExecuteFor(3, () -> {
                })
                .thenExecute(() -> rig.attach(h))
                .thenExecute(() -> checkSweepWithOwnDamage(h, level, rig))
                .thenExecuteFor(5, () -> {
                })
                .thenExecute(() -> checkSweepFallbackDamage(h, level, rig))
                .thenExecuteFor(5, () -> {
                })
                .thenExecute(() -> checkNativeHitIsNotDoubleCharged(h, level, rig))
                .thenExecuteFor(25, () -> {
                })
                .thenExecute(() -> checkNativeHitCount(h, rig))
                .thenExecute(() -> {
                    CombatWalkersConfig.PROJECTILE_SWEEP_FALLBACK_DAMAGE.set(SWEEP_FALLBACK);
                    h.succeed();
                });
    }

    private static void checkSweepWithOwnDamage(GameTestHelper h, ServerLevel level, Rig rig) {
        if (rig.proxy == null || rig.state == null) {
            return;
        }
        AABB box = rig.proxy.getBoundingBox();
        Vec3 from = new Vec3(box.maxX + 2.0D, (box.minY + box.maxY) * 0.5D, (box.minZ + box.maxZ) * 0.5D);
        Vec3 to = new Vec3(box.minX - 2.0D, from.y, from.z);

        AbstractArrow arrow = EntityType.ARROW.create(level);
        if (arrow == null) {
            h.fail("could not create arrow for sweep test");
            return;
        }
        arrow.setNoGravity(true);
        arrow.setPos(from);
        arrow.setDeltaMovement(Vec3.ZERO);
        if (!level.addFreshEntity(arrow)) {
            h.fail("could not add sweep arrow to the level");
            return;
        }
        double shieldBefore = rig.state.shield();
        int hitsBefore = rig.hits.size();

        // Simulate a projectile whose own tick moved it from one side of the
        // walker to the other without self-reporting a hit.
        CombatWalkerProjectileSweep.recordStart(arrow);
        arrow.setPos(to);
        int settled = CombatWalkerProjectileSweep.resolveLevel(level);

        if (settled != 1 || rig.hits.size() != hitsBefore + 1) {
            h.fail("sweep must settle exactly one hit for a missed fast projectile: settled=" + settled
                    + " newHits=" + (rig.hits.size() - hitsBefore) + " box=" + box);
            return;
        }
        Hit hit = rig.hits.get(rig.hits.size() - 1);
        if (hit.type() != CombatWalkerHitType.PROJECTILE || !arrow.getUUID().equals(hit.directEntityId())) {
            h.fail("sweep hit context wrong: type=" + hit.type() + " direct=" + hit.directEntityId()
                    + " expected=" + arrow.getUUID());
            return;
        }
        double expectedDamage = arrow.getBaseDamage();
        if (Math.abs(hit.actual() - expectedDamage) > EPSILON) {
            h.fail("sweep must use the projectile's own damage " + expectedDamage + ", got " + hit.actual());
            return;
        }
        if (hit.position() == null || Math.abs(hit.position().y - from.y) > 1.0E-2D
                || hit.position().x < box.minX - 1.0E-2D || hit.position().x > box.maxX + 1.0E-2D
                || hit.position().z < box.minZ - 1.0E-2D || hit.position().z > box.maxZ + 1.0E-2D) {
            h.fail("sweep hit position must be the entry point on the walker's body box: hit=" + hit.position()
                    + " proxyBox=" + box + " from=" + from);
            return;
        }
        if (!(rig.state.shield() < shieldBefore)) {
            h.fail("sweep hit did not reduce the walker shield: " + shieldBefore + " -> " + rig.state.shield());
            return;
        }

        // Same projectile crossing again in the same tick must be deduplicated.
        arrow.setPos(from);
        CombatWalkerProjectileSweep.recordStart(arrow);
        arrow.setPos(to);
        int again = CombatWalkerProjectileSweep.resolveLevel(level);
        if (again != 0 || rig.hits.size() != hitsBefore + 1) {
            h.fail("same projectile must settle at most once per tick: settled=" + again
                    + " newHits=" + (rig.hits.size() - hitsBefore));
            return;
        }
        arrow.discard();
    }

    private static void checkSweepFallbackDamage(GameTestHelper h, ServerLevel level, Rig rig) {
        if (rig.proxy == null || rig.state == null) {
            return;
        }
        AABB box = rig.proxy.getBoundingBox();
        Vec3 from = new Vec3(box.maxX + 2.0D, (box.minY + box.maxY) * 0.5D, (box.minZ + box.maxZ) * 0.5D);
        Vec3 to = new Vec3(box.minX - 2.0D, from.y, from.z);

        Snowball snowball = EntityType.SNOWBALL.create(level);
        if (snowball == null) {
            h.fail("could not create snowball for sweep fallback test");
            return;
        }
        snowball.setNoGravity(true);
        snowball.setPos(from);
        snowball.setDeltaMovement(Vec3.ZERO);
        if (!level.addFreshEntity(snowball)) {
            h.fail("could not add sweep snowball to the level");
            return;
        }
        int hitsBefore = rig.hits.size();
        CombatWalkerProjectileSweep.recordStart(snowball);
        snowball.setPos(to);
        int settled = CombatWalkerProjectileSweep.resolveLevel(level);
        if (settled != 1 || rig.hits.size() != hitsBefore + 1) {
            h.fail("sweep must settle a projectile without a readable damage value: settled=" + settled
                    + " newHits=" + (rig.hits.size() - hitsBefore));
            return;
        }
        Hit hit = rig.hits.get(rig.hits.size() - 1);
        if (hit.type() != CombatWalkerHitType.PROJECTILE || !snowball.getUUID().equals(hit.directEntityId())) {
            h.fail("fallback sweep hit context wrong: type=" + hit.type() + " direct=" + hit.directEntityId());
            return;
        }
        if (Math.abs(hit.actual() - SWEEP_FALLBACK) > EPSILON) {
            h.fail("sweep fallback damage must be the configured " + SWEEP_FALLBACK + ", got " + hit.actual());
            return;
        }
        snowball.discard();
    }

    private static final UUID[] NATIVE_ARROW_ID = new UUID[1];
    private static int nativeHitsBefore;

    private static void checkNativeHitIsNotDoubleCharged(GameTestHelper h, ServerLevel level, Rig rig) {
        if (rig.proxy == null || rig.state == null) {
            return;
        }
        AABB box = rig.proxy.getBoundingBox();
        Vec3 from = new Vec3(box.maxX + 2.0D, (box.minY + box.maxY) * 0.5D, (box.minZ + box.maxZ) * 0.5D);
        AbstractArrow arrow = EntityType.ARROW.create(level);
        if (arrow == null) {
            h.fail("could not create native arrow for double-charge test");
            return;
        }
        arrow.setNoGravity(true);
        arrow.setPos(from);
        arrow.setDeltaMovement(new Vec3(-4.0D, 0.0D, 0.0D));
        if (!level.addFreshEntity(arrow)) {
            h.fail("could not add native arrow to the level");
            return;
        }
        NATIVE_ARROW_ID[0] = arrow.getUUID();
        nativeHitsBefore = rig.hits.size();
    }

    private static void checkNativeHitCount(GameTestHelper h, Rig rig) {
        if (NATIVE_ARROW_ID[0] == null) {
            return;
        }
        int newHits = rig.hits.size() - nativeHitsBefore;
        int forArrow = rig.hitsFor(NATIVE_ARROW_ID[0]);
        if (forArrow != 1 || newHits != 1) {
            h.fail("a fast vanilla arrow hitting the proxy must settle exactly once across all channels:"
                    + " forArrow=" + forArrow + " newHits=" + newHits + " hits=" + rig.hits);
        }
    }

    private static void buildGiant(GameTestHelper h, ServerLevel level, int slot) {
        BlockPos pad = giantPad(level, slot);
        BlockPos placedCore = DemoWalkers.place(level, pad.above(), Direction.SOUTH,
                DemoWalkers.Type.BUILT_GIANT, pad.getY() + 1);
        Component assembled = WalkerAssembler.assemble(level, placedCore);
        if (assembled == null || assembled.getString().toLowerCase(Locale.ROOT).contains("could not")
                || assembled.getString().toLowerCase(Locale.ROOT).contains("need")) {
            h.fail("walker assembly for projectile sweep test failed: " + assembled);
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
