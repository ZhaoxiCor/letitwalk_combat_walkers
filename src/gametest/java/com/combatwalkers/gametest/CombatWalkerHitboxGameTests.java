package com.combatwalkers.gametest;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.config.CombatWalkersConfig;
import com.combatwalkers.content.CombatWalkerAccess;
import com.combatwalkers.content.CombatWalkerDamage;
import com.combatwalkers.content.CombatWalkerDamageEvent;
import com.combatwalkers.content.CombatWalkerHit;
import com.combatwalkers.content.CombatWalkerHitType;
import com.combatwalkers.content.CombatWalkerHitbox;
import com.combatwalkers.content.CombatWalkerHitboxManager;
import com.combatwalkers.content.CombatWalkerState;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import dev.letitwalk.demo.DemoWalkers;
import dev.letitwalk.walker.WalkerTracker;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.companion.math.BoundingBox3d;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Husk;
import net.minecraft.world.entity.monster.Pillager;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Step two: server-only invisible hitbox proxy for a real, assembled combat
 * walker. Verifies lifecycle, server-side discoverability, damage routing,
 * same-tick cross-channel dedup and hostile-mob targeting.
 */
@GameTestHolder(ModRegistry.MOD_ID)
@PrefixGameTestTemplate(false)
public final class CombatWalkerHitboxGameTests {
    private static final double EPS = 1.0E-6D;

    private CombatWalkerHitboxGameTests() {
    }

    private static final class Context {
        @Nullable
        SubLevel sub;
        @Nullable
        WalkerCoreBlockEntity core;
        @Nullable
        CombatWalkerAccess access;
        @Nullable
        CombatWalkerState state;
        @Nullable
        CombatWalkerHitbox proxy;
        @Nullable
        Mob husk;
    }

    @GameTest(template = "walker_arena", batch = "combat_walker_hitbox", timeoutTicks = 600)
    public static void proxyLifecycleRoutingAndCrossChannelDedup(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos pad = flatPad(level, 160);
        DemoWalkers.build(level, pad.above(), Direction.SOUTH, DemoWalkers.Type.BUILT_BIPED, pad.getY() + 1);
        Context ctx = new Context();
        h.startSequence()
                .thenExecuteFor(80, () -> {
                })
                .thenExecute(() -> bindCombatWalker(h, level, pad, ctx))
                .thenExecuteFor(3, () -> {
                })
                .thenExecute(() -> checkProxyAndRouting(h, level, ctx))
                .thenExecute(() -> {
                    if (ctx.access != null) {
                        ctx.access.setConstructionMode(true);
                    }
                })
                .thenExecuteFor(3, () -> {
                })
                .thenExecute(() -> {
                    checkProxyRemovedInConstruction(h, ctx);
                    if (ctx.access != null) {
                        ctx.access.setConstructionMode(false);
                    }
                })
                .thenExecuteFor(3, () -> {
                })
                .thenExecute(() -> checkProxyRecreated(h, ctx));
    }

    @GameTest(template = "walker_arena", batch = "combat_walker_hitbox", timeoutTicks = 600)
    public static void idleHostileMobTargetsAndAttacksProxy(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        CombatWalkersConfig.HOSTILE_MOBS_TARGET_WALKERS.set(true);
        BlockPos pad = flatPad(level, 161);
        DemoWalkers.build(level, pad.above(), Direction.SOUTH, DemoWalkers.Type.BUILT_BIPED, pad.getY() + 1);
        Context ctx = new Context();
        double[] meleeActual = {0.0D};
        int[] meleeHits = {0};
        h.startSequence()
                .thenExecuteFor(80, () -> {
                })
                .thenExecute(() -> {
                    bindCombatWalker(h, level, pad, ctx);
                    WalkerCoreBlockEntity core = ctx.core;
                    if (core == null) {
                        return;
                    }
                    NeoForge.EVENT_BUS.addListener(CombatWalkerDamageEvent.Post.class, event -> {
                        if (event.getCore() == core && event.getHit().type() == CombatWalkerHitType.MELEE) {
                            meleeActual[0] += event.getActualDamage();
                            meleeHits[0]++;
                        }
                    });
                })
                .thenExecuteFor(3, () -> {
                })
                .thenExecute(() -> {
                    CombatWalkerHitbox proxy = ctx.proxy = CombatWalkerHitboxManager.proxyFor(ctx.core.walkerId());
                    if (proxy == null) {
                        h.fail("no hitbox proxy exists for the live walker");
                        return;
                    }
                    Husk husk = EntityType.HUSK.create(level);
                    if (husk == null) {
                        h.fail("could not create husk attacker");
                        return;
                    }
                    double x = Math.min(proxy.getBoundingBox().maxX + 3.0D, pad.getX() + 16.0D);
                    husk.setPos(x, pad.getY() + 1.0D, proxy.getZ());
                    husk.setPersistenceRequired();
                    if (!level.addFreshEntity(husk)) {
                        h.fail("could not add husk to the level");
                        return;
                    }
                    ctx.husk = husk;
                })
                .thenExecuteFor(30, () -> {
                })
                .thenExecute(() -> {
                    if (ctx.husk == null || ctx.proxy == null) {
                        h.fail("husk or proxy missing");
                        return;
                    }
                    if (ctx.husk.getTarget() != ctx.proxy) {
                        h.fail("idle husk did not pick the walker hitbox: target=" + ctx.husk.getTarget()
                                + " huskPos=" + ctx.husk.position() + " proxyBox=" + ctx.proxy.getBoundingBox());
                    }
                })
                .thenExecuteFor(100, () -> {
                })
                .thenExecute(() -> {
                    if (ctx.husk == null || ctx.proxy == null) {
                        h.fail("husk or proxy missing");
                        return;
                    }
                    if (meleeHits[0] <= 0 || meleeActual[0] <= 0.0D) {
                        h.fail("husk did not land a melee hit on the walker: hits=" + meleeHits[0]
                                + " actual=" + meleeActual[0] + " target=" + ctx.husk.getTarget()
                                + " huskPos=" + ctx.husk.position() + " proxyBox=" + ctx.proxy.getBoundingBox());
                        return;
                    }
                    if (ctx.proxy.isRemoved() || ctx.proxy.getHealth() <= 0.0F) {
                        h.fail("proxy must survive every hit: removed=" + ctx.proxy.isRemoved()
                                + " health=" + ctx.proxy.getHealth());
                        return;
                    }
                    h.succeed();
                });
    }

    @GameTest(template = "walker_arena", batch = "combat_walker_hitbox", timeoutTicks = 600)
    public static void zombieTargetsAndMeleesHitbox(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        CombatWalkersConfig.HOSTILE_MOBS_TARGET_WALKERS.set(true);
        BlockPos pad = flatPad(level, 162);
        DemoWalkers.build(level, pad.above(), Direction.SOUTH, DemoWalkers.Type.BUILT_BIPED, pad.getY() + 1);
        Context ctx = new Context();
        double[] meleeActual = {0.0D};
        int[] meleeHits = {0};
        h.startSequence()
                .thenExecuteFor(80, () -> {
                })
                .thenExecute(() -> {
                    bindCombatWalker(h, level, pad, ctx);
                    if (ctx.core == null) {
                        return;
                    }
                    WalkerCoreBlockEntity core = ctx.core;
                    NeoForge.EVENT_BUS.addListener(CombatWalkerDamageEvent.Post.class, event -> {
                        if (event.getCore() == core && event.getHit().type() == CombatWalkerHitType.MELEE) {
                            meleeActual[0] += event.getActualDamage();
                            meleeHits[0]++;
                        }
                    });
                })
                .thenExecuteFor(3, () -> {
                })
                .thenExecute(() -> spawnGroundMob(h, level, pad, ctx, EntityType.ZOMBIE))
                .thenExecuteFor(30, () -> {
                })
                .thenExecute(() -> {
                    if (ctx.husk == null || ctx.proxy == null) {
                        return;
                    }
                    if (ctx.husk.getTarget() != ctx.proxy) {
                        h.fail("idle zombie did not pick the walker hitbox: target=" + ctx.husk.getTarget()
                                + " zombiePos=" + ctx.husk.position() + " proxyBox=" + ctx.proxy.getBoundingBox());
                    }
                })
                .thenExecuteFor(100, () -> {
                })
                .thenExecute(() -> {
                    if (meleeHits[0] <= 0 || meleeActual[0] <= 0.0D) {
                        h.fail("zombie did not land a melee hit on the walker: hits=" + meleeHits[0]
                                + " actual=" + meleeActual[0]
                                + " target=" + (ctx.husk == null ? null : ctx.husk.getTarget())
                                + " zombiePos=" + (ctx.husk == null ? null : ctx.husk.position()));
                        return;
                    }
                    if (ctx.proxy == null || ctx.proxy.isRemoved() || ctx.proxy.getHealth() <= 0.0F) {
                        h.fail("proxy must survive zombie hits");
                        return;
                    }
                    h.succeed();
                });
    }

    @GameTest(template = "walker_arena", batch = "combat_walker_hitbox", timeoutTicks = 600)
    public static void pillagerTargetsAndShootsHitbox(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        CombatWalkersConfig.HOSTILE_MOBS_TARGET_WALKERS.set(true);
        BlockPos pad = flatPad(level, 163);
        DemoWalkers.build(level, pad.above(), Direction.SOUTH, DemoWalkers.Type.BUILT_BIPED, pad.getY() + 1);
        Context ctx = new Context();
        double[] projectileActual = {0.0D};
        int[] projectileHits = {0};
        h.startSequence()
                .thenExecuteFor(80, () -> {
                })
                .thenExecute(() -> {
                    bindCombatWalker(h, level, pad, ctx);
                    if (ctx.core == null) {
                        return;
                    }
                    WalkerCoreBlockEntity core = ctx.core;
                    NeoForge.EVENT_BUS.addListener(CombatWalkerDamageEvent.Post.class, event -> {
                        if (event.getCore() == core && event.getHit().type() == CombatWalkerHitType.PROJECTILE) {
                            projectileActual[0] += event.getActualDamage();
                            projectileHits[0]++;
                        }
                    });
                })
                .thenExecuteFor(3, () -> {
                })
                .thenExecute(() -> spawnRangedMob(h, level, pad, ctx))
                .thenExecuteFor(35, () -> {
                })
                .thenExecute(() -> {
                    if (ctx.husk == null || ctx.proxy == null) {
                        return;
                    }
                    if (ctx.husk.getTarget() != ctx.proxy) {
                        h.fail("idle pillager did not pick the walker hitbox: target=" + ctx.husk.getTarget()
                                + " pillagerPos=" + ctx.husk.position() + " proxyBox=" + ctx.proxy.getBoundingBox());
                    }
                })
                .thenExecuteFor(180, () -> {
                })
                .thenExecute(() -> {
                    if (projectileHits[0] <= 0 || projectileActual[0] <= 0.0D) {
                        h.fail("pillager did not land a ranged hit on the walker: hits=" + projectileHits[0]
                                + " actual=" + projectileActual[0]
                                + " target=" + (ctx.husk == null ? null : ctx.husk.getTarget())
                                + " pillagerPos=" + (ctx.husk == null ? null : ctx.husk.position()));
                        return;
                    }
                    if (ctx.proxy == null || ctx.proxy.isRemoved() || ctx.proxy.getHealth() <= 0.0F) {
                        h.fail("proxy must survive pillager arrows");
                        return;
                    }
                    h.succeed();
                });
    }

    @GameTest(template = "walker_arena", batch = "combat_walker_hostile_config", timeoutTicks = 600)
    public static void hostileMobTargetingConfigToggle(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        if (!CombatWalkersConfig.HOSTILE_MOBS_TARGET_WALKERS.getDefault()) {
            h.fail("hostileMobs.targetWalkers must default to true");
            return;
        }
        CombatWalkersConfig.HOSTILE_MOBS_TARGET_WALKERS.set(false);
        BlockPos pad = flatPad(level, 164);
        DemoWalkers.build(level, pad.above(), Direction.SOUTH, DemoWalkers.Type.BUILT_BIPED, pad.getY() + 1);
        Context ctx = new Context();
        h.startSequence()
                .thenExecuteFor(80, () -> {
                })
                .thenExecute(() -> {
                    bindCombatWalker(h, level, pad, ctx);
                })
                .thenExecuteFor(3, () -> {
                })
                .thenExecute(() -> spawnGroundMob(h, level, pad, ctx, EntityType.ZOMBIE))
                .thenExecuteFor(35, () -> {
                })
                .thenExecute(() -> {
                    if (ctx.husk == null || ctx.proxy == null) {
                        return;
                    }
                    if (ctx.husk.getTarget() != null) {
                        h.fail("with hostileMobs.targetWalkers=false an idle zombie must not target the walker: target="
                                + ctx.husk.getTarget());
                        CombatWalkersConfig.HOSTILE_MOBS_TARGET_WALKERS.set(true);
                    }
                })
                .thenExecute(() -> CombatWalkersConfig.HOSTILE_MOBS_TARGET_WALKERS.set(true))
                .thenExecuteFor(45, () -> {
                })
                .thenExecute(() -> {
                    if (ctx.husk == null || ctx.proxy == null) {
                        return;
                    }
                    if (ctx.husk.getTarget() != ctx.proxy) {
                        h.fail("after enabling hostileMobs.targetWalkers the zombie must target the walker: target="
                                + ctx.husk.getTarget());
                    }
                })
                .thenExecute(() -> CombatWalkersConfig.HOSTILE_MOBS_TARGET_WALKERS.set(false))
                .thenExecuteFor(5, () -> {
                })
                .thenExecute(() -> {
                    if (ctx.husk == null) {
                        return;
                    }
                    if (ctx.husk.getTarget() != null) {
                        CombatWalkersConfig.HOSTILE_MOBS_TARGET_WALKERS.set(true);
                        h.fail("disabling hostileMobs.targetWalkers must drop an existing walker target: target="
                                + ctx.husk.getTarget());
                    }
                    CombatWalkersConfig.HOSTILE_MOBS_TARGET_WALKERS.set(true);
                    h.succeed();
                });
    }

    private static void spawnGroundMob(GameTestHelper h, ServerLevel level, BlockPos pad, Context ctx,
                                       EntityType<? extends Zombie> type) {
        if (ctx.core == null) {
            return;
        }
        CombatWalkerHitbox proxy = ctx.proxy = CombatWalkerHitboxManager.proxyFor(ctx.core.walkerId());
        if (proxy == null) {
            h.fail("no hitbox proxy exists for the live walker");
            return;
        }
        Zombie zombie = type.create(level);
        if (zombie == null) {
            h.fail("could not create " + type);
            return;
        }
        zombie.addEffect(new MobEffectInstance(MobEffects.FIRE_RESISTANCE, 2400, 0, false, false));
        zombie.setPos(Math.min(proxy.getBoundingBox().maxX + 3.0D, pad.getX() + 16.0D),
                pad.getY() + 1.0D, proxy.getZ());
        zombie.setPersistenceRequired();
        if (!level.addFreshEntity(zombie)) {
            h.fail("could not add " + type + " to the level");
            return;
        }
        ctx.husk = zombie;
    }

    private static void spawnRangedMob(GameTestHelper h, ServerLevel level, BlockPos pad, Context ctx) {
        if (ctx.core == null) {
            return;
        }
        CombatWalkerHitbox proxy = ctx.proxy = CombatWalkerHitboxManager.proxyFor(ctx.core.walkerId());
        if (proxy == null) {
            h.fail("no hitbox proxy exists for the live walker");
            return;
        }
        Pillager pillager = EntityType.PILLAGER.create(level);
        if (pillager == null) {
            h.fail("could not create pillager");
            return;
        }
        // EntityType#create does not run finalizeSpawn, so give the pillager its crossbow explicitly.
        pillager.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.CROSSBOW));
        pillager.setPos(Math.min(proxy.getBoundingBox().maxX + 8.0D, pad.getX() + 18.0D),
                pad.getY() + 1.0D, proxy.getZ());
        pillager.setPersistenceRequired();
        if (!level.addFreshEntity(pillager)) {
            h.fail("could not add pillager to the level");
            return;
        }
        ctx.husk = pillager;
    }

    private static void bindCombatWalker(GameTestHelper h, ServerLevel level, BlockPos pad, Context ctx) {
        SubLevel sub = findWalker(level, pad);
        WalkerCoreBlockEntity core = sub == null ? null : coreAt(level, sub);
        if (core == null || !(core instanceof CombatWalkerAccess access) || !access.convertToCombatWalker()) {
            h.fail("walker rig did not produce a convertible core: sub=" + sub + " core=" + core);
            return;
        }
        access.setConstructionMode(false);
        ctx.sub = sub;
        ctx.core = core;
        ctx.access = access;
        ctx.state = access.getCombatWalkerState();
    }

    private static void checkProxyAndRouting(GameTestHelper h, ServerLevel level, Context ctx) {
        WalkerCoreBlockEntity core = ctx.core;
        CombatWalkerState state = ctx.state;
        SubLevel sub = ctx.sub;
        if (core == null || state == null || sub == null) {
            h.fail("combat walker context missing");
            return;
        }
        CombatWalkerHitbox proxy = CombatWalkerHitboxManager.proxyFor(core.walkerId());
        if (proxy == null) {
            h.fail("live combat walker has no hitbox proxy");
            return;
        }
        ctx.proxy = proxy;
        List<CombatWalkerHitbox> found = level.getEntitiesOfClass(CombatWalkerHitbox.class,
                proxy.getBoundingBox().inflate(1.0D), e -> e == proxy);
        if (found.size() != 1) {
            h.fail("server-side entity query must find exactly one proxy, found " + found.size());
            return;
        }
        if (proxy.broadcastToPlayer(null) || proxy.shouldBeSaved()) {
            h.fail("proxy must not be broadcast to clients or saved");
            return;
        }
        Vec3 expected = sub.logicalPose().transformPosition(Vec3.atCenterOf(core.getBlockPos()));
        if (!proxy.getBoundingBox().inflate(1.0D).contains(expected)) {
            h.fail("proxy box " + proxy.getBoundingBox() + " does not cover walker core at " + expected);
            return;
        }

        double before = state.shield();
        DamageSource generic = level.damageSources().generic();
        if (!proxy.hurt(generic, 10.0F)) {
            h.fail("proxy did not forward generic damage");
            return;
        }
        if (Math.abs(state.shield() - (before - 10.0D)) > EPS) {
            h.fail("proxy damage did not reach the walker shield: before=" + before + " after=" + state.shield());
            return;
        }

        AbstractArrow arrow = EntityType.ARROW.create(level);
        if (arrow == null) {
            h.fail("could not create arrow carrier");
            return;
        }
        double beforeArrow = state.shield();
        DamageSource arrowSource = level.damageSources().arrow(arrow, null);
        CombatWalkerHit blockHit = CombatWalkerHit.projectile(arrow, null,
                proxy.getBoundingBox().getCenter(), core.getBlockPos(), Direction.UP);
        if (!proxy.hurt(arrowSource, 10.0F)) {
            h.fail("first projectile channel (proxy) was not settled");
            return;
        }
        if (CombatWalkerDamage.hurt(core, 10.0F, arrowSource, blockHit)) {
            h.fail("second channel for the same projectile in one tick must be deduplicated");
            return;
        }
        if (Math.abs(state.shield() - (beforeArrow - 10.0D)) > EPS) {
            h.fail("same-tick projectile must settle exactly once: before=" + beforeArrow
                    + " after=" + state.shield());
            return;
        }
        if (proxy.getHealth() <= 0.0F) {
            h.fail("proxy lost its own health");
        }
    }

    private static void checkProxyRemovedInConstruction(GameTestHelper h, Context ctx) {
        if (ctx.core == null || ctx.state == null || ctx.proxy == null) {
            h.fail("context missing for construction check");
            return;
        }
        if (!ctx.state.isConstructionMode()) {
            h.fail("construction mode must be ON before checking proxy removal");
            return;
        }
        if (!ctx.proxy.isRemoved() || CombatWalkerHitboxManager.proxyFor(ctx.core.walkerId()) != null) {
            h.fail("construction mode must remove the hitbox proxy: removed=" + ctx.proxy.isRemoved()
                    + " managed=" + CombatWalkerHitboxManager.proxyFor(ctx.core.walkerId()));
        }
    }

    private static void checkProxyRecreated(GameTestHelper h, Context ctx) {
        if (ctx.access == null || ctx.core == null || ctx.state == null || ctx.proxy == null) {
            h.fail("context missing for recreation check");
            return;
        }
        CombatWalkerHitbox recreated = CombatWalkerHitboxManager.proxyFor(ctx.core.walkerId());
        if (ctx.state.isConstructionMode()) {
            h.fail("construction mode must be ON at this point");
            return;
        }
        if (recreated == null || recreated == ctx.proxy || recreated.isRemoved()) {
            h.fail("leaving construction mode must create a fresh proxy: recreated=" + recreated
                    + " old=" + ctx.proxy);
            return;
        }
        ctx.proxy = recreated;
        double before = ctx.state.shield();
        if (!recreated.hurt(h.getLevel().damageSources().generic(), 5.0F)) {
            h.fail("recreated proxy did not forward damage");
            return;
        }
        if (Math.abs(ctx.state.shield() - (before - 5.0D)) > EPS) {
            h.fail("recreated proxy damage did not reach the walker shield: before=" + before
                    + " after=" + ctx.state.shield());
            return;
        }
        h.succeed();
    }

    private static BlockPos flatPad(ServerLevel level, int slot) {
        BlockPos pad = new BlockPos(slot * 96, 100, 0);
        forceChunks(level, pad);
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

    private static void forceChunks(ServerLevel level, BlockPos pad) {
        for (int cx = pad.getX() - 40 >> 4; cx <= pad.getX() + 40 >> 4; cx++) {
            for (int cz = pad.getZ() - 40 >> 4; cz <= pad.getZ() + 130 >> 4; cz++) {
                level.setChunkForced(cx, cz, true);
            }
        }
    }

    @Nullable
    private static SubLevel findWalker(ServerLevel level, BlockPos pad) {
        BoundingBox3d box = new BoundingBox3d(pad.getX() - 30, pad.getY() - 4, pad.getZ() - 30,
                pad.getX() + 30, pad.getY() + 40, pad.getZ() + 140);
        for (SubLevel sub : Sable.HELPER.getAllIntersecting(level, box)) {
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
