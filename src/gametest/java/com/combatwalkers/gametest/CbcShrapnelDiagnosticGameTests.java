package com.combatwalkers.gametest;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.content.CombatWalkerAccess;
import com.combatwalkers.content.CombatWalkerDamageEvent;
import com.combatwalkers.content.CombatWalkerHitbox;
import com.combatwalkers.content.CombatWalkerHitboxManager;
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
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Diagnostic-only GameTest: spawns the same CBC shrapnel cone burst as the
 * damage probe and logs, per tick, how many sub-projectiles are still flying,
 * how far they travelled, and what CBC's partial block damage accumulator holds
 * for the test dimension. Used to see whether fragments hit the walker blocks
 * and never cross CBC's block-break threshold, or miss the walker entirely.
 */
@GameTestHolder(ModRegistry.MOD_ID)
@PrefixGameTestTemplate(false)
public final class CbcShrapnelDiagnosticGameTests {
    private static final Logger LOG = LoggerFactory.getLogger("CBWDIAG");
    private static final String CBC = "createbigcannons";

    private CbcShrapnelDiagnosticGameTests() {
    }

    @GameTest(template = "walker_arena", batch = "cbc_damage_probe", timeoutTicks = 700)
    public static void cbcShrapnelDiagnostic(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos pad = new BlockPos(184 * 96, 100, 0);
        giantPad(level, pad);
        BlockPos placedCore = DemoWalkers.place(level, pad.above(), Direction.SOUTH,
                DemoWalkers.Type.BUILT_GIANT, pad.getY() + 1);
        Component assembled = WalkerAssembler.assemble(level, placedCore);
        LOG.info("[CBWDIAG] assembled={}", assembled == null ? null : assembled.getString());
        State state = new State();
        h.startSequence()
                .thenExecuteFor(80, () -> {
                })
                .thenExecute(() -> bind(h, level, pad, state))
                .thenExecuteFor(3, () -> {
                })
                .thenExecute(() -> spawn(level, state))
                .thenExecuteFor(40, () -> tickDiag(level, state))
                .thenExecute(() -> {
                    LOG.info("[CBWDIAG] final hits={} types={} actual={} shield={} armor={}",
                            state.hits, state.types, state.actual,
                            state.combatState == null ? null : state.combatState.shield(),
                            state.combatState == null ? null : state.combatState.armor());
                    h.succeed();
                });
    }

    private static final class State {
        SubLevel hull;
        WalkerCoreBlockEntity core;
        CombatWalkerState combatState;
        Vec3 target = Vec3.ZERO;
        Entity burst;
        int hits;
        double actual;
        final List<String> types = new ArrayList<>();
        int tick;
    }

    private static void bind(GameTestHelper h, ServerLevel level, BlockPos pad, State state) {
        BoundingBox3d box = new BoundingBox3d(pad.getX() - 30, pad.getY() - 4, pad.getZ() - 30,
                pad.getX() + 30, pad.getY() + 40, pad.getZ() + 140);
        SubLevel sub = null;
        for (SubLevel candidate : Sable.HELPER.getAllIntersecting(level, box)) {
            if (WalkerTracker.coreOf(candidate) != null) {
                sub = candidate;
                break;
            }
        }
        BlockPos corePos = sub == null ? null : WalkerTracker.coreOf(sub);
        WalkerCoreBlockEntity found = corePos == null ? null : WalkerCoreBlockEntity.at(level, corePos);
        if (sub == null || !(found instanceof CombatWalkerAccess access) || !access.convertToCombatWalker()) {
            h.fail("no giant walker for diagnostic: sub=" + sub + " core=" + found);
            return;
        }
        access.setConstructionMode(false);
        state.hull = sub;
        state.core = found;
        state.combatState = access.getCombatWalkerState();
        state.target = sub.logicalPose().transformPosition(Vec3.atCenterOf(found.getBlockPos()));
        WalkerCoreBlockEntity coreRef = found;
        NeoForge.EVENT_BUS.addListener(CombatWalkerDamageEvent.Post.class, event -> {
            if (event.getCore() == coreRef) {
                state.hits++;
                state.actual += event.getActualDamage();
                state.types.add(event.getHit().type().name());
            }
        });
        LOG.info("[CBWDIAG] bound hull={} corePos={} target={} hullBox={}",
                sub.getUniqueId(), found.getBlockPos(), state.target, sub.boundingBox());
    }

    private static void spawn(ServerLevel level, State state) {
        if (state.hull == null) {
            return;
        }
        try {
            Class<?> burstClass = Class.forName("rbasamoyai.createbigcannons.munitions.fragment_burst.CBCProjectileBurst");
            Method spawnConeBurst = burstClass.getMethod("spawnConeBurst", Level.class, EntityType.class,
                    Vec3.class, Vec3.class, int.class, double.class);
            EntityType<?> shrapnelType = BuiltInRegistries.ENTITY_TYPE.get(
                    ResourceLocation.fromNamespaceAndPath(CBC, "shrapnel_burst"));
            Vec3 spawn = new Vec3(state.hull.boundingBox().maxX() + 9.0D, state.target.y, state.target.z);
            Vec3 velocity = state.target.subtract(spawn).normalize().scale(1.2D);
            LOG.info("[CBWDIAG] spawn={} velocity={} partialBefore={}", spawn, velocity,
                    partialDamage(level, state));
            CombatWalkerHitbox proxy = state.core == null ? null
                    : CombatWalkerHitboxManager.proxyFor(state.core.walkerId());
            LOG.info("[CBWDIAG] proxy={} proxyBox={} proxyRemoved={}", proxy,
                    proxy == null ? null : proxy.getBoundingBox(), proxy == null || proxy.isRemoved());
            state.burst = (Entity) spawnConeBurst.invoke(null, level, shrapnelType, spawn, velocity, 24, 0.25D);
            LOG.info("[CBWDIAG] burst={} pos={}", state.burst, state.burst == null ? null : state.burst.position());
        } catch (ReflectiveOperationException e) {
            LOG.error("[CBWDIAG] spawn failed", e);
        }
    }

    private static void tickDiag(ServerLevel level, State state) {
        state.tick++;
        if (state.burst == null || state.tick > 14) {
            return;
        }
        int remaining = -1;
        double near = Double.MAX_VALUE;
        double far = -1.0D;
        try {
            List<?> subs = (List<?>) state.burst.getClass().getMethod("getSubProjectiles").invoke(state.burst);
            remaining = subs.size();
            for (Object sub : subs) {
                double[] displacement = (double[]) sub.getClass().getMethod("displacement").invoke(sub);
                double distance = Math.sqrt(displacement[0] * displacement[0]
                        + displacement[1] * displacement[1] + displacement[2] * displacement[2]);
                near = Math.min(near, distance);
                far = Math.max(far, distance);
            }
        } catch (ReflectiveOperationException e) {
            LOG.error("[CBWDIAG] read failed", e);
        }
        LOG.info("[CBWDIAG] tick={} burstRemoved={} remaining={} travel=[{}, {}] partial={}",
                state.tick, state.burst.isRemoved(), remaining, remaining > 0 ? near : -1.0D, far,
                partialDamage(level, state));
    }

    private static String partialDamage(ServerLevel level, State state) {
        try {
            Class<?> cbc = Class.forName("rbasamoyai.createbigcannons.CreateBigCannons");
            Field managerField = cbc.getDeclaredField("BLOCK_DAMAGE");
            managerField.setAccessible(true);
            Object manager = managerField.get(null);
            Field mapField = manager.getClass().getDeclaredField("blockDamage");
            mapField.setAccessible(true);
            Map<?, ?> byDimension = (Map<?, ?>) mapField.get(manager);
            Object forDimension = byDimension.get(level.dimension());
            if (!(forDimension instanceof Map<?, ?> entries) || entries.isEmpty()) {
                return "{}";
            }
            StringBuilder builder = new StringBuilder("{");
            BlockPos corePos = state.core == null ? null : state.core.getBlockPos();
            for (Map.Entry<?, ?> entry : entries.entrySet()) {
                BlockPos pos = (BlockPos) entry.getKey();
                builder.append(pos).append("=").append(entry.getValue());
                if (corePos != null) {
                    builder.append("(d=").append(pos.distManhattan(corePos)).append(')');
                }
                builder.append("; ");
            }
            return builder.append('}').toString();
        } catch (ReflectiveOperationException e) {
            return "error:" + e;
        }
    }

    private static void giantPad(ServerLevel level, BlockPos pad) {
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
    }
}
