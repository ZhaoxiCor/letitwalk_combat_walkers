package com.combatwalkers.gametest;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.armament.compat.createbigcannons.CbcNativeFireAttempt;
import com.combatwalkers.content.CombatWalkerAccess;
import com.combatwalkers.content.CombatWalkerDamage;
import com.combatwalkers.content.CombatWalkerDamageEvent;
import com.combatwalkers.content.CombatWalkerHit;
import com.combatwalkers.content.CombatWalkerShotOwnership;
import com.combatwalkers.content.CombatWalkerState;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import rbasamoyai.createbigcannons.munitions.big_cannon.ap_shot.APShotProjectile;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Step one of the generic damage settlement: hit context, pre/post events and
 * per-tick cross-channel deduplication.
 */
@GameTestHolder(ModRegistry.MOD_ID)
@PrefixGameTestTemplate(false)
public final class CombatWalkerDamageSettlementGameTests {
    private static final double EPS = 1.0E-6D;

    private CombatWalkerDamageSettlementGameTests() {
    }

    private static final class TestWalkerCore extends WalkerCoreBlockEntity {
        private TestWalkerCore(BlockPos pos) {
            super(dev.letitwalk.ModContent.WALKER_CORE_BE.get(), pos,
                    dev.letitwalk.ModContent.WALKER_CORE.get().defaultBlockState());
        }
    }

    private static CombatWalkerAccess liveWalker(GameTestHelper h, ServerLevel level) {
        BlockPos pos = h.absolutePos(new BlockPos(1, 1, 1));
        WalkerCoreBlockEntity core = new TestWalkerCore(pos);
        core.setLevel(level);
        CombatWalkerAccess access = (CombatWalkerAccess) core;
        if (!access.convertToCombatWalker()) {
            h.fail("could not convert test core into a combat walker");
        }
        access.setConstructionMode(false);
        return access;
    }

    private static void expectPool(GameTestHelper h, String what, double actual, double expected) {
        if (Math.abs(actual - expected) > EPS) {
            h.fail(what + ": expected " + expected + " but was " + actual);
        }
    }

    @GameTest(template = "chair_test", batch = "combat_walker_damage_settlement")
    public static void damageEventsModifyCancelAndReport(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        CombatWalkerAccess access = liveWalker(h, level);
        WalkerCoreBlockEntity core = (WalkerCoreBlockEntity) access;
        CombatWalkerState state = access.getCombatWalkerState();
        DamageSource source = level.damageSources().generic();

        float[] replacement = {25.0F};
        boolean[] cancel = {false};
        int[] preCount = {0};
        List<CombatWalkerDamageEvent.Post> posts = new ArrayList<>();
        NeoForge.EVENT_BUS.addListener(CombatWalkerDamageEvent.Pre.class, event -> {
            if (event.getCore() != core) {
                return;
            }
            preCount[0]++;
            if (cancel[0]) {
                event.setCanceled(true);
                return;
            }
            event.setDamage(replacement[0]);
        });
        NeoForge.EVENT_BUS.addListener(CombatWalkerDamageEvent.Post.class, event -> {
            if (event.getCore() == core) {
                posts.add(event);
            }
        });

        if (!CombatWalkerDamage.hurt(core, 100.0F, source)) {
            h.fail("damage with a pre-event replacement was not applied");
            return;
        }
        expectPool(h, "shield after modified hit", state.shield(), 175.0D);
        expectPool(h, "armor after modified hit", state.armor(), 200.0D);
        if (preCount[0] != 1 || posts.size() != 1) {
            h.fail("expected one pre and one post event, got " + preCount[0] + " and " + posts.size());
            return;
        }
        CombatWalkerDamageEvent.Post post = posts.get(0);
        if (Math.abs(post.getRequestedDamage() - 25.0F) > 1.0E-4F
                || Math.abs(post.getShieldDamage() - 25.0F) > 1.0E-4F
                || Math.abs(post.getArmorDamage()) > 1.0E-4F
                || Math.abs(post.getActualDamage() - 25.0F) > 1.0E-4F
                || post.isDestroyed()) {
            h.fail("post event amounts are wrong: requested=" + post.getRequestedDamage()
                    + " shield=" + post.getShieldDamage() + " armor=" + post.getArmorDamage()
                    + " destroyed=" + post.isDestroyed());
            return;
        }

        cancel[0] = true;
        if (CombatWalkerDamage.hurt(core, 100.0F, source)) {
            h.fail("a canceled pre event must reject the hit");
            return;
        }
        expectPool(h, "shield after canceled hit", state.shield(), 175.0D);
        if (posts.size() != 1) {
            h.fail("a canceled hit must not post a post event");
            return;
        }

        cancel[0] = false;
        replacement[0] = 0.0F;
        if (CombatWalkerDamage.hurt(core, 100.0F, source)) {
            h.fail("a pre event that zeroes the damage must reject the hit");
            return;
        }
        expectPool(h, "shield after zeroed hit", state.shield(), 175.0D);
        if (preCount[0] != 3 || posts.size() != 1) {
            h.fail("unexpected event counts after zeroed hit: pre=" + preCount[0] + " post=" + posts.size());
            return;
        }
        h.succeed();
    }

    @GameTest(template = "chair_test", batch = "combat_walker_damage_settlement")
    public static void sameTickDuplicateChannelsSettleOnce(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        CombatWalkerAccess access = liveWalker(h, level);
        WalkerCoreBlockEntity core = (WalkerCoreBlockEntity) access;
        CombatWalkerState state = access.getCombatWalkerState();
        DamageSource source = level.damageSources().generic();
        BlockPos pos = core.getBlockPos();

        Entity arrow = EntityType.ARROW.create(level);
        Entity otherArrow = EntityType.ARROW.create(level);
        if (arrow == null || otherArrow == null) {
            h.fail("could not create arrow carriers for the dedup test");
            return;
        }
        CombatWalkerHit projectileHit = CombatWalkerHit.projectile(arrow, null,
                Vec3.atCenterOf(pos), pos, Direction.UP);
        if (!CombatWalkerDamage.hurt(core, 10.0F, source, projectileHit)) {
            h.fail("first projectile hit was not settled");
            return;
        }
        expectPool(h, "shield after first projectile hit", state.shield(), 190.0D);
        if (CombatWalkerDamage.hurt(core, 10.0F, source, projectileHit)) {
            h.fail("the same projectile reported twice in one tick must settle once");
            return;
        }
        expectPool(h, "shield after duplicate projectile hit", state.shield(), 190.0D);

        CombatWalkerHit otherProjectileHit = CombatWalkerHit.projectile(otherArrow, null,
                Vec3.atCenterOf(pos), pos, Direction.UP);
        if (!CombatWalkerDamage.hurt(core, 10.0F, source, otherProjectileHit)) {
            h.fail("a different projectile must settle independently");
            return;
        }
        expectPool(h, "shield after second projectile hit", state.shield(), 180.0D);

        Object blast = new Object();
        CombatWalkerHit explosionHit = CombatWalkerHit.explosion(null, null,
                Vec3.atCenterOf(pos), pos, blast);
        if (!CombatWalkerDamage.hurt(core, 5.0F, source, explosionHit)) {
            h.fail("explosion hit was not settled");
            return;
        }
        expectPool(h, "shield after explosion hit", state.shield(), 175.0D);
        if (CombatWalkerDamage.hurt(core, 5.0F, source, explosionHit)) {
            h.fail("the same explosion reported twice in one tick must settle once");
            return;
        }
        expectPool(h, "shield after duplicate explosion hit", state.shield(), 175.0D);

        h.runAfterDelay(2, () -> {
            if (!CombatWalkerDamage.hurt(core, 10.0F, source, projectileHit)) {
                h.fail("the per-tick dedup must accept the projectile again on a later tick");
                return;
            }
            expectPool(h, "shield after projectile hit on later tick", state.shield(), 165.0D);
            h.succeed();
        });
    }

    @GameTest(template = "chair_test", batch = "combat_walker_damage_settlement")
    public static void ownOrdnanceNeverDamagesFiringWalker(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        CombatWalkerAccess access = liveWalker(h, level);
        WalkerCoreBlockEntity core = (WalkerCoreBlockEntity) access;
        CombatWalkerState state = access.getCombatWalkerState();
        UUID walkerId = core.walkerId();
        BlockPos pos = core.getBlockPos();
        Vec3 center = Vec3.atCenterOf(pos);
        DamageSource source = level.damageSources().generic();
        Entity own = EntityType.ARROW.create(level);
        Entity foreign = EntityType.ARROW.create(level);
        if (own == null || foreign == null || walkerId == null) {
            h.fail("could not prepare own-ordnance ownership test");
            return;
        }
        CombatWalkerShotOwnership.tag(own, walkerId);
        CombatWalkerHit ownProjectile = CombatWalkerHit.projectile(own, null, center, pos, Direction.UP);
        if (CombatWalkerDamage.hurt(core, 10.0F, source, ownProjectile)) {
            h.fail("walker's own tagged projectile must not settle damage against itself");
            own.discard();
            foreign.discard();
            return;
        }
        CombatWalkerHit ownExplosion = CombatWalkerHit.explosion(own, own, center, pos, new Object());
        if (CombatWalkerDamage.hurt(core, 10.0F, source, ownExplosion)) {
            h.fail("walker's own tagged explosion must not settle damage against itself");
            own.discard();
            foreign.discard();
            return;
        }
        CombatWalkerHit foreignProjectile = CombatWalkerHit.projectile(foreign, null, center, pos, Direction.UP);
        CombatWalkerShotOwnership.tag(foreign, UUID.randomUUID());
        CombatWalkerShotOwnership.pushContext(walkerId);
        boolean contextRejected;
        try {
            contextRejected = !CombatWalkerDamage.hurt(core, 10.0F, source, foreignProjectile);
        } finally {
            CombatWalkerShotOwnership.popContext();
        }
        if (!contextRejected) {
            h.fail("ordnance resolved under the firing walker's context must not damage that walker");
            own.discard();
            foreign.discard();
            return;
        }
        expectPool(h, "shield after all self-owned channels", state.shield(), 200.0D);
        if (!CombatWalkerDamage.hurt(core, 10.0F, source, foreignProjectile)) {
            h.fail("a projectile owned by another walker must still damage this walker");
            own.discard();
            foreign.discard();
            return;
        }
        expectPool(h, "shield after foreign projectile", state.shield(), 190.0D);

        EntityType<?> shotType = BuiltInRegistries.ENTITY_TYPE.get(
                ResourceLocation.fromNamespaceAndPath("createbigcannons", "ap_shot"));
        @SuppressWarnings("unchecked")
        EntityType<? extends APShotProjectile> typedShot =
                (EntityType<? extends APShotProjectile>) (EntityType<?>) shotType;
        APShotProjectile shot = new APShotProjectile(typedShot, level);
        CombatWalkerShotOwnership.pushContext(walkerId);
        try {
            CbcNativeFireAttempt.observeEntityAdd(shot, true);
        } finally {
            CombatWalkerShotOwnership.popContext();
        }
        if (!walkerId.equals(CombatWalkerShotOwnership.ownerOf(shot))) {
            h.fail("accepted CBC projectile was not tagged with the firing walker");
            shot.discard();
            own.discard();
            foreign.discard();
            return;
        }
        APShotProjectile burstLike = new APShotProjectile(typedShot, level);
        CombatWalkerShotOwnership.pushContext(walkerId);
        try {
            level.addFreshEntity(burstLike);
        } finally {
            CombatWalkerShotOwnership.popContext();
        }
        if (!walkerId.equals(CombatWalkerShotOwnership.ownerOf(burstLike))) {
            h.fail("projectile spawned during a walker shot context did not inherit its owner");
            burstLike.discard();
            shot.discard();
            own.discard();
            foreign.discard();
            return;
        }
        burstLike.discard();
        shot.discard();
        own.discard();
        foreign.discard();
        h.succeed();
    }
}
