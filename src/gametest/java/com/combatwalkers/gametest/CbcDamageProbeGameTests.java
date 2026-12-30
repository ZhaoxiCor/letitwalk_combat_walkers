package com.combatwalkers.gametest;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.content.CombatWalkerAccess;
import com.combatwalkers.content.CombatWalkerDamageEvent;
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
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import rbasamoyai.createbigcannons.munitions.big_cannon.ap_shot.APShotProjectile;
import rbasamoyai.createbigcannons.munitions.big_cannon.he_shell.HEShellProjectile;
import rbasamoyai.createbigcannons.index.CBCMunitionPropertiesHandlers;
import rbasamoyai.createbigcannons.munitions.fragment_burst.ProjectileBurstProperties;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Probe-only GameTests for CBC ordnance against a real combat walker with the
 * generic settlement layer (events + server-only hitbox proxy). No CBC-specific
 * production adapter is present: these tests only report whether the generic
 * channels are enough. Failures are intentionally left unfixed until triaged.
 */
@GameTestHolder(ModRegistry.MOD_ID)
@PrefixGameTestTemplate(false)
public final class CbcDamageProbeGameTests {
    private static final String CBC = "createbigcannons";
    private static final int SETTLE_TICKS = 80;
    private static final int OBSERVE_TICKS = 140;
    private static final double DAMAGE_EPSILON = 1.0E-4D;
    private static final Logger LOG = LoggerFactory.getLogger("CBCPROBE");

    private CbcDamageProbeGameTests() {
    }

    private static final class Probe {
        @Nullable
        SubLevel hull;
        @Nullable
        WalkerCoreBlockEntity core;
        @Nullable
        CombatWalkerState state;
        Vec3 target = Vec3.ZERO;
        double actual;
        int hits;
        final List<String> hitTypes = new ArrayList<>();
        final List<Double> hitAmounts = new ArrayList<>();
        double expectedPerHit = -1.0D;

        void bind(GameTestHelper h, ServerLevel level, BlockPos pad) {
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
            target = sub.logicalPose().transformPosition(Vec3.atCenterOf(found.getBlockPos()));
            WalkerCoreBlockEntity coreRef = found;
            NeoForge.EVENT_BUS.addListener(CombatWalkerDamageEvent.Post.class, event -> {
                if (event.getCore() == coreRef) {
                    actual += event.getActualDamage();
                    hits++;
                    hitAmounts.add((double) event.getActualDamage());
                    String type = event.getHit().type().name();
                    if (!hitTypes.contains(type)) {
                        hitTypes.add(type);
                    }
                }
            });
        }

        Vec3 spawn(double offset) {
            return new Vec3(hull.boundingBox().maxX() + offset, target.y, target.z);
        }

        Vec3 velocity(Vec3 from, double speed) {
            return target.subtract(from).normalize().scale(speed);
        }

        void finish(GameTestHelper h, String label) {
            LOG.info("[CBCPROBE] {}: hits={} types={} actual={} shield={} armor={} destroyed={}",
                    label, hits, hitTypes, actual,
                    state == null ? null : state.shield(), state == null ? null : state.armor(),
                    state == null ? null : state.isDestroyed());
            if (state == null || core == null) {
                h.fail(label + ": walker probe was not bound");
                return;
            }
            if (actual <= DAMAGE_EPSILON) {
                h.fail(label + " dealt no damage: hits=" + hits + " actual=" + actual
                        + " shield=" + state.shield() + " armor=" + state.armor()
                        + " destroyed=" + state.isDestroyed()
                        + " target=" + target + " spawn=" + (hull == null ? null : spawn(6.0)));
                return;
            }
            if (expectedPerHit > 0.0D) {
                for (double amount : hitAmounts) {
                    if (Math.abs(amount - expectedPerHit) > DAMAGE_EPSILON) {
                        h.fail(label + " per-fragment damage mismatch: expected " + expectedPerHit
                                + " per hit but got " + hitAmounts + " types=" + hitTypes);
                        return;
                    }
                }
            }
            h.succeed();
        }
    }

    @GameTest(template = "walker_arena", batch = "cbc_damage_probe", timeoutTicks = 700)
    public static void cbcApShotDirectHitProbe(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        Probe probe = new Probe();
        buildGiant(h, level, probe, 180);
        h.startSequence()
                .thenExecuteFor(SETTLE_TICKS, () -> {
                })
                .thenExecute(() -> probe.bind(h, level, padOf(180)))
                .thenExecuteFor(3, () -> {
                })
                .thenExecute(() -> {
                    if (probe.hull == null) {
                        return;
                    }
                    EntityType<?> type = cbcType("ap_shot");
                    Entity created = type == null ? null : type.create(level);
                    if (!(created instanceof APShotProjectile shot)) {
                        h.fail("could not create CBC AP shot projectile: " + created);
                        return;
                    }
                    Vec3 spawn = probe.spawn(6.0D);
                    shot.setPos(spawn.x, spawn.y, spawn.z);
                    shot.setDeltaMovement(probe.velocity(spawn, 4.0D));
                    if (!level.addFreshEntity(shot)) {
                        h.fail("could not add CBC AP shot to the level");
                    }
                })
                .thenExecuteFor(OBSERVE_TICKS, () -> {
                })
                .thenExecute(() -> probe.finish(h, "CBC AP shot direct hit"));
    }

    /**
     * Same AP shot at one block per tick, as a control for the high-speed probe:
     * separates "CBC direct hits never reach the walker" from "fast shots tunnel".
     */
    @GameTest(template = "walker_arena", batch = "cbc_damage_probe", timeoutTicks = 700)
    public static void cbcApShotLowSpeedProbe(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        Probe probe = new Probe();
        buildGiant(h, level, probe, 183);
        h.startSequence()
                .thenExecuteFor(SETTLE_TICKS, () -> {
                })
                .thenExecute(() -> probe.bind(h, level, padOf(183)))
                .thenExecuteFor(3, () -> {
                })
                .thenExecute(() -> {
                    if (probe.hull == null) {
                        return;
                    }
                    EntityType<?> type = cbcType("ap_shot");
                    Entity created = type == null ? null : type.create(level);
                    if (!(created instanceof APShotProjectile shot)) {
                        h.fail("could not create CBC AP shot projectile: " + created);
                        return;
                    }
                    Vec3 spawn = probe.spawn(6.0D);
                    shot.setPos(spawn.x, spawn.y, spawn.z);
                    shot.setDeltaMovement(probe.velocity(spawn, 1.0D));
                    if (!level.addFreshEntity(shot)) {
                        h.fail("could not add CBC AP shot to the level");
                    }
                })
                .thenExecuteFor(OBSERVE_TICKS, () -> {
                })
                .thenExecute(() -> probe.finish(h, "CBC AP shot low-speed direct hit"));
    }

    @GameTest(template = "walker_arena", batch = "cbc_damage_probe", timeoutTicks = 700)
    public static void cbcHeShellExplosionProbe(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        Probe probe = new Probe();
        buildGiant(h, level, probe, 181);
        h.startSequence()
                .thenExecuteFor(SETTLE_TICKS, () -> {
                })
                .thenExecute(() -> probe.bind(h, level, padOf(181)))
                .thenExecuteFor(3, () -> {
                })
                .thenExecute(() -> {
                    if (probe.hull == null) {
                        return;
                    }
                    EntityType<?> type = cbcType("he_shell");
                    Entity created = type == null ? null : type.create(level);
                    if (!(created instanceof HEShellProjectile shell)) {
                        h.fail("could not create CBC HE shell projectile: " + created);
                        return;
                    }
                    Item fuze = BuiltInRegistries.ITEM.get(cbcId("impact_fuze"));
                    shell.setFuze(new ItemStack(fuze));
                    Vec3 spawn = probe.spawn(6.0D);
                    shell.setPos(spawn.x, spawn.y, spawn.z);
                    shell.setDeltaMovement(probe.velocity(spawn, 2.0D));
                    if (!level.addFreshEntity(shell)) {
                        h.fail("could not add CBC HE shell to the level");
                    }
                })
                .thenExecuteFor(OBSERVE_TICKS, () -> {
                })
                .thenExecute(() -> probe.finish(h, "CBC HE shell explosion"));
    }

    @GameTest(template = "walker_arena", batch = "cbc_damage_probe", timeoutTicks = 700)
    public static void cbcShrapnelBurstProbe(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        Probe probe = new Probe();
        buildGiant(h, level, probe, 182);
        h.startSequence()
                .thenExecuteFor(SETTLE_TICKS, () -> {
                })
                .thenExecute(() -> probe.bind(h, level, padOf(182)))
                .thenExecuteFor(3, () -> {
                })
                .thenExecute(() -> {
                    if (probe.hull == null) {
                        return;
                    }
                    try {
                        Class<?> burstClass = Class.forName(
                                "rbasamoyai.createbigcannons.munitions.fragment_burst.CBCProjectileBurst");
                        Method spawnConeBurst = burstClass.getMethod("spawnConeBurst", Level.class,
                                EntityType.class, Vec3.class, Vec3.class, int.class, double.class);
                        EntityType<?> shrapnelType = cbcType("shrapnel_burst");
                        Vec3 spawn = probe.spawn(9.0D);
                        Object burst = spawnConeBurst.invoke(null, level, shrapnelType, spawn,
                                probe.velocity(spawn, 1.2D), 24, 0.25D);
                        if (!(burst instanceof Entity burstEntity)) {
                            h.fail("CBC spawnConeBurst returned no entity: " + burst);
                            return;
                        }
                        probe.expectedPerHit = expectedBurstDamage(burstEntity);
                    } catch (ReflectiveOperationException e) {
                        h.fail("could not spawn CBC shrapnel burst: " + e);
                    }
                })
                .thenExecuteFor(OBSERVE_TICKS, () -> {
                })
                .thenExecute(() -> probe.finish(h, "CBC shrapnel burst"));
    }

    /**
     * Grapeshot burst (bag of grapeshot's fragments): same ProjectileBurst
     * sub-projectile entity damage path as shrapnel, damage type grapeshot.
     */
    @GameTest(template = "walker_arena", batch = "cbc_damage_probe", timeoutTicks = 700)
    public static void cbcGrapeshotBurstProbe(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        Probe probe = new Probe();
        buildGiant(h, level, probe, 185);
        h.startSequence()
                .thenExecuteFor(SETTLE_TICKS, () -> {
                })
                .thenExecute(() -> probe.bind(h, level, padOf(185)))
                .thenExecuteFor(3, () -> {
                })
                .thenExecute(() -> {
                    if (probe.hull == null) {
                        return;
                    }
                    try {
                        Class<?> burstClass = Class.forName(
                                "rbasamoyai.createbigcannons.munitions.fragment_burst.CBCProjectileBurst");
                        Method spawnConeBurst = burstClass.getMethod("spawnConeBurst", Level.class,
                                EntityType.class, Vec3.class, Vec3.class, int.class, double.class);
                        EntityType<?> burstType = cbcType("grapeshot_burst");
                        Vec3 spawn = probe.spawn(9.0D);
                        Object burst = spawnConeBurst.invoke(null, level, burstType, spawn,
                                probe.velocity(spawn, 1.2D), 12, 0.25D);
                        if (!(burst instanceof Entity burstEntity)) {
                            h.fail("CBC spawnConeBurst returned no grapeshot entity: " + burst);
                            return;
                        }
                        probe.expectedPerHit = expectedBurstDamage(burstEntity);
                    } catch (ReflectiveOperationException e) {
                        h.fail("could not spawn CBC grapeshot burst: " + e);
                    }
                })
                .thenExecuteFor(OBSERVE_TICKS, () -> {
                })
                .thenExecute(() -> probe.finish(h, "CBC grapeshot burst"));
    }

    /**
     * Autocannon flak burst: same ProjectileBurst entity damage path, damage
     * type flak, spawned closer because its lifetime is only five ticks.
     */
    @GameTest(template = "walker_arena", batch = "cbc_damage_probe", timeoutTicks = 700)
    public static void cbcFlakBurstProbe(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        Probe probe = new Probe();
        buildGiant(h, level, probe, 186);
        h.startSequence()
                .thenExecuteFor(SETTLE_TICKS, () -> {
                })
                .thenExecute(() -> probe.bind(h, level, padOf(186)))
                .thenExecuteFor(3, () -> {
                })
                .thenExecute(() -> {
                    if (probe.hull == null) {
                        return;
                    }
                    try {
                        Class<?> burstClass = Class.forName(
                                "rbasamoyai.createbigcannons.munitions.fragment_burst.CBCProjectileBurst");
                        Method spawnConeBurst = burstClass.getMethod("spawnConeBurst", Level.class,
                                EntityType.class, Vec3.class, Vec3.class, int.class, double.class);
                        EntityType<?> burstType = cbcType("flak_burst");
                        Vec3 spawn = probe.spawn(4.0D);
                        Object burst = spawnConeBurst.invoke(null, level, burstType, spawn,
                                probe.velocity(spawn, 1.2D), 10, 0.25D);
                        if (!(burst instanceof Entity burstEntity)) {
                            h.fail("CBC spawnConeBurst returned no flak entity: " + burst);
                            return;
                        }
                        probe.expectedPerHit = expectedBurstDamage(burstEntity);
                    } catch (ReflectiveOperationException e) {
                        h.fail("could not spawn CBC flak burst: " + e);
                    }
                })
                .thenExecuteFor(OBSERVE_TICKS, () -> {
                })
                .thenExecute(() -> probe.finish(h, "CBC flak burst"));
    }

    private static double expectedBurstDamage(Entity burst) {
        ProjectileBurstProperties props = CBCMunitionPropertiesHandlers.PROJECTILE_BURST.getPropertiesOf(burst);
        return props == null || props.damage() == null ? 0.0D : props.damage().entityDamage();
    }

    private static void buildGiant(GameTestHelper h, ServerLevel level, Probe probe, int slot) {
        BlockPos pad = giantPad(level, slot);
        BlockPos placedCore = DemoWalkers.place(level, pad.above(), Direction.SOUTH,
                DemoWalkers.Type.BUILT_GIANT, pad.getY() + 1);
        Component assembled = WalkerAssembler.assemble(level, placedCore);
        if (assembled == null || assembled.getString().toLowerCase(Locale.ROOT).contains("could not")
                || assembled.getString().toLowerCase(Locale.ROOT).contains("need")) {
            h.fail("walker assembly for CBC damage probe failed: " + assembled);
        }
    }

    private static BlockPos padOf(int slot) {
        return new BlockPos(slot * 96, 100, 0);
    }

    @Nullable
    private static EntityType<?> cbcType(String path) {
        ResourceLocation id = cbcId(path);
        return BuiltInRegistries.ENTITY_TYPE.containsKey(id) ? BuiltInRegistries.ENTITY_TYPE.get(id) : null;
    }

    private static ResourceLocation cbcId(String path) {
        return ResourceLocation.fromNamespaceAndPath(CBC, path);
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
