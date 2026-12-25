package com.combatwalkers.content;

import com.simibubi.create.content.kinetics.base.BlockBreakingKineticBlockEntity;
import com.combatwalkers.network.CombatWalkerMiningPayload;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import dev.letitwalk.walker.BuiltLeg;
import dev.letitwalk.walker.LegRuntime;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.BoundingBox3ic;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Powered bore mining hand: an Offroad borehead bearing placed at an arm tip
 * acts as a tool hand. Cutter wheels mounted in the same terminal arm segment
 * provide cutting centres; while the controlling pilot holds that hand's fire
 * button with the fire-control insurance unlocked, the walker capacitor spins
 * a virtual motor up and the wheels excavate their sampling regions around the
 * pilot's crosshair. Progress is delegated to Offroad's own multi-mining
 * manager so block tags, hardness scaling and crack sync stay identical to
 * the native borehead; power, aiming and output are owned by this mod.
 *
 * <p>The bearing is never assembled into a Create contraption: no stress,
 * no built-in chest requirement, and the blocks stay on the arm structure.</p>
 */
public final class WalkerMiningHand {
    private static final Map<WalkerCoreBlockEntity, Map<BlockPos, Runtime>> RUNTIMES =
            Collections.synchronizedMap(new WeakHashMap<>());

    private WalkerMiningHand() {
    }

    private static final class Runtime implements InvocationHandler {
        final WalkerCoreBlockEntity core;
        final BlockPos handPos;
        float rpm;
        boolean powered;
        boolean live;
        int wheelCount;
        int activeTargets;
        int visitedCount;
        int stallTicks;
        int outputCursor;
        float visualAngle;
        List<BlockPos> wheelPlots = List.of();
        @Nullable
        ServerLevel level;
        @Nullable
        BlockPos proxyPos;
        @Nullable
        BlockPos location;
        @Nullable
        Object supplier;

        Runtime(WalkerCoreBlockEntity core, BlockPos handPos) {
            this.core = core;
            this.handPos = handPos.immutable();
        }

        boolean isActive() {
            return live && powered && rpm >= WalkerMiningRules.MIN_MINING_RPM
                    && stallTicks <= 0 && !core.isRemoved()
                    && level != null && !level.isClientSide;
        }

        @Override
        public Object invoke(Object proxy, Method method, Object[] args) {
            return switch (method.getName()) {
                case "getBreakingSpeed" -> {
                    BlockState state = args != null && args.length > 2 && args[2] instanceof BlockState s
                            ? s : null;
                    yield state == null ? 0.0F
                            : WalkerMiningRules.breakingSpeed(rpm, state, visitedCount);
                }
                case "isActive" -> isActive();
                case "getLocation" -> location;
                case "itemCallback" -> {
                    if (args != null && args.length > 0 && args[0] instanceof ItemStack stack) {
                        insertDrops(this, stack);
                    }
                    yield null;
                }
                case "toString" -> "CombatWalkersMiningSupplier[" + handPos.toShortString() + "]";
                case "hashCode" -> System.identityHashCode(proxy);
                case "equals" -> proxy == (args != null && args.length > 0 ? args[0] : null);
                default -> null;
            };
        }
    }

    private record WheelMount(BlockPos plotPos, Vec3 worldFrontCenter) {
    }

    private static Runtime runtime(WalkerCoreBlockEntity core, BlockPos handPos) {
        Map<BlockPos, Runtime> hands = RUNTIMES.computeIfAbsent(core, key -> new java.util.HashMap<>());
        return hands.computeIfAbsent(handPos.immutable(), key -> new Runtime(core, key));
    }

    /** Stops and forgets the motor for a hand that is no longer a borehead. */
    public static void clearRuntime(WalkerCoreBlockEntity core, BlockPos handPos) {
        if (core == null || handPos == null) {
            return;
        }
        Map<BlockPos, Runtime> hands = RUNTIMES.get(core);
        if (hands == null) {
            return;
        }
        Runtime runtime = hands.remove(handPos);
        if (runtime != null) {
            if (runtime.level != null && runtime.level.getServer() != null) {
                broadcastSpin(runtime.level, runtime, 0.0F, 0.0F, List.of());
            }
            runtime.live = false;
            runtime.powered = false;
            runtime.rpm = 0.0F;
            runtime.activeTargets = 0;
            runtime.visitedCount = 0;
        }
        if (hands.isEmpty()) {
            RUNTIMES.remove(core);
        }
    }

    /**
     * Ticks one borehead hand. Called from {@link WalkerWeaponCombat#tickHand}
     * for both hands every server tick; only a hand whose plot block is an
     * Offroad borehead bearing runs the mining logic.
     */
    public static boolean tickHand(ServerLevel server, WalkerCoreBlockEntity core, CombatWalkerAccess access,
                                   WalkerWeaponState state, int side, BlockPos handPos, long gameTime) {
        if (server == null || core == null || access == null || state == null || handPos == null) {
            return false;
        }
        BlockState handState = server.getBlockState(handPos);
        if (!WalkerMiningRules.isBorehead(handState)) {
            clearRuntime(core, handPos);
            return false;
        }
        Runtime runtime = runtime(core, handPos);
        runtime.level = server;
        runtime.live = true;
        runtime.location = BlockPos.containing(Vec3.atCenterOf(handPos));

        LegRuntime leg = legForHand(core, handPos);
        if (leg == null) {
            stop(runtime, 1);
            return false;
        }
        CombatWalkerState combat = access.getCombatWalkerState();
        if (combat == null || combat.isDestroyed()) {
            stop(runtime, 1);
            return false;
        }

        List<WheelMount> wheels = findWheelMounts(server, core, leg);
        runtime.wheelCount = wheels.size();
        runtime.wheelPlots = wheels.stream().map(WheelMount::plotPos).toList();
        if (runtime.powered) {
            runtime.visualAngle = (runtime.visualAngle + runtime.rpm * 8.0F) % 360.0F;
        }
        broadcastSpin(server, runtime, runtime.powered ? runtime.rpm : 0.0F, runtime.visualAngle,
                runtime.wheelPlots);
        boolean held = WalkerWeaponCombat.fireControlAllowsFire(access)
                && access.isFireHeld(side == WalkerWeaponSystem.HAND_RIGHT, gameTime);
        if (!held || wheels.isEmpty()) {
            stop(runtime, Math.max(1, wheels.size()));
            return false;
        }

        // Charge first, using last tick's work load. Without the full amount
        // the motor cannot stay powered: it spins down, adds no heat and the
        // supplier stops contributing progress to Offroad's manager.
        double energyCost = WalkerMiningRules.energyPerTick(runtime.rpm, runtime.activeTargets);
        if (energyCost > 0.0D && !combat.spendCapacitance(energyCost)) {
            runtime.powered = false;
            runtime.rpm = WalkerMiningRules.spinDown(runtime.rpm, wheels.size());
            runtime.activeTargets = 0;
            runtime.visitedCount = 0;
            return false;
        }
        runtime.powered = true;
        runtime.rpm = WalkerMiningRules.spinUp(runtime.rpm, wheels.size());
        double heat = WalkerMiningRules.heatPerTick(runtime.rpm, runtime.activeTargets);
        if (heat > 0.0D) {
            combat.addHeat(heat);
        }

        if (runtime.stallTicks > 0) {
            runtime.stallTicks--;
            runtime.activeTargets = 0;
            runtime.visitedCount = 0;
            return false;
        }

        BlockPos proxyPos = resolveProxy(server, core, state);
        runtime.proxyPos = proxyPos;
        if (proxyPos == null || collectOutputHandlers(server, proxyPos).isEmpty()) {
            // No weapon proxy or no adjacent output container: do not start
            // cutting. Retry periodically rather than voiding any drops.
            runtime.activeTargets = 0;
            runtime.visitedCount = 0;
            runtime.stallTicks = 1;
            return false;
        }
        if (runtime.rpm < WalkerMiningRules.MIN_MINING_RPM) {
            runtime.activeTargets = 0;
            runtime.visitedCount = 0;
            return false;
        }

        Vec3 aimTarget = access.getAimTarget(gameTime);
        if (aimTarget == null) {
            runtime.activeTargets = 0;
            runtime.visitedCount = 0;
            return false;
        }
        SubLevel hull = Sable.HELPER.getContaining(server, core.getBlockPos());
        Vec3 corePlotLower = Vec3.atLowerCornerOf(core.getBlockPos());
        WalkerArmAim.HandPose localPose = WalkerArmAim.currentHandPose(core, leg);
        Vec3 localCentre = localPose != null ? localPose.position() : Vec3.ZERO;
        Vec3 handWorldCentre = hull != null && !hull.isRemoved()
                ? hull.logicalPose().transformPosition(corePlotLower.add(localCentre))
                : corePlotLower.add(localCentre);
        // Reach is measured from wherever the hand actually is. Aiming success is
        // deliberately not required: the solver may have fallen back to the stock
        // hanging arm swing, yet the cutters still follow the pilot's crosshair.
        if (!WalkerMiningRules.inReach(handWorldCentre, aimTarget)) {
            runtime.activeTargets = 0;
            runtime.visitedCount = 0;
            return false;
        }
        BlockPos anchorPos = findAnchorBlock(server, core, handWorldCentre, aimTarget);
        if (anchorPos == null) {
            runtime.activeTargets = 0;
            runtime.visitedCount = 0;
            return false;
        }
        if (runtime.supplier == null) {
            runtime.supplier = OffroadMiningBridge.createSupplier(runtime);
        }
        if (runtime.supplier == null) {
            runtime.activeTargets = 0;
            runtime.visitedCount = 0;
            return false;
        }
        runtime.location = anchorPos;

        List<Vec3> actualCentres = new ArrayList<>(wheels.size());
        for (WheelMount wheel : wheels) {
            actualCentres.add(wheel.worldFrontCenter());
        }
        List<Vec3> cutCentres = WalkerMiningRules.projectedCutCentres(
                Vec3.atCenterOf(anchorPos), aimTarget.subtract(handWorldCentre), handWorldCentre, actualCentres);

        Set<BlockPos> candidates = new LinkedHashSet<>();
        for (Vec3 center : cutCentres) {
            int minX = (int) Math.floor(center.x - (WalkerMiningRules.SEARCH_RADIUS + 2.0D));
            int maxX = (int) Math.floor(center.x + (WalkerMiningRules.SEARCH_RADIUS + 2.0D));
            int minY = (int) Math.floor(center.y - (WalkerMiningRules.SEARCH_RADIUS + 2.0D));
            int maxY = (int) Math.floor(center.y + (WalkerMiningRules.SEARCH_RADIUS + 2.0D));
            int minZ = (int) Math.floor(center.z - (WalkerMiningRules.SEARCH_RADIUS + 2.0D));
            int maxZ = (int) Math.floor(center.z + (WalkerMiningRules.SEARCH_RADIUS + 2.0D));
            for (int x = minX; x <= maxX; x++) {
                for (int y = minY; y <= maxY; y++) {
                    for (int z = minZ; z <= maxZ; z++) {
                        BlockPos pos = new BlockPos(x, y, z);
                        if (WalkerMiningRules.inSamplingRegion(center, pos, WalkerMiningRules.SEARCH_RADIUS)) {
                            candidates.add(pos);
                        }
                    }
                }
            }
        }

        int visited = 0;
        for (BlockPos pos : candidates) {
            if (!isMineableAt(server, core, pos)) {
                continue;
            }
            visited++;
            OffroadMiningBridge.addOrRefreshPos(server, pos, runtime.supplier);
        }
        runtime.visitedCount = visited;
        runtime.activeTargets = visited;
        return false;
    }

    /**
     * Resolves the pilot's crosshair hit point to a mineable whole block. The
     * client crosshair reports the exact surface point, which can sit on a
     * block boundary; probing a few centimetres back toward the hand picks the
     * block that was actually hit instead of the adjacent air cell. If the
     * crosshair is on an entity or a non-mineable shape, the nearest mineable
     * block around the point is used.
     */
    @Nullable
    private static BlockPos findAnchorBlock(ServerLevel server, WalkerCoreBlockEntity core,
                                            Vec3 handWorldCentre, Vec3 aimTarget) {
        Vec3 toTarget = aimTarget.subtract(handWorldCentre);
        Vec3 direction = toTarget.lengthSqr() > 1.0E-8D
                ? toTarget.normalize() : new Vec3(0.0D, -1.0D, 0.0D);
        for (double back : new double[]{0.05D, 0.15D, 0.35D, 0.75D}) {
            BlockPos candidate = BlockPos.containing(aimTarget.subtract(direction.scale(back)));
            if (isMineableAt(server, core, candidate)) {
                return candidate;
            }
        }
        BlockPos base = BlockPos.containing(aimTarget);
        BlockPos best = null;
        double bestDistance = Double.MAX_VALUE;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                for (int dz = -1; dz <= 1; dz++) {
                    BlockPos candidate = base.offset(dx, dy, dz);
                    if (!isMineableAt(server, core, candidate)) {
                        continue;
                    }
                    double distance = Vec3.atCenterOf(candidate).distanceToSqr(aimTarget);
                    if (distance < bestDistance) {
                        bestDistance = distance;
                        best = candidate;
                    }
                }
            }
        }
        return best;
    }

    /** Offroad's breakability filter, additionally excluding the walker itself. */
    private static boolean isMineableAt(ServerLevel server, WalkerCoreBlockEntity core, BlockPos pos) {
        BlockState state = server.getBlockState(pos);
        if (state.isAir() || WalkerWeaponSystem.isOwnWalkerBlock(core, server, pos)) {
            return false;
        }
        float hardness = state.getDestroySpeed(server, pos);
        if (!BlockBreakingKineticBlockEntity.isBreakable(state, hardness)) {
            return false;
        }
        return !state.getCollisionShape(server, pos).isEmpty();
    }

    /** Releases the trigger: spin down with no further energy or heat cost. */
    private static void stop(Runtime runtime, int wheels) {
        runtime.powered = false;
        runtime.activeTargets = 0;
        runtime.visitedCount = 0;
        runtime.rpm = WalkerMiningRules.spinDown(runtime.rpm, wheels);
        if (runtime.rpm < 0.05F) {
            runtime.rpm = 0.0F;
        }
    }

    private static void broadcastSpin(ServerLevel server, Runtime runtime, float rpm, float angle,
                                      List<BlockPos> wheels) {
        Vec3 plotCenter = Vec3.atCenterOf(runtime.core.getBlockPos());
        SubLevel hull = Sable.HELPER.getContaining(server, runtime.core.getBlockPos());
        Vec3 center = hull != null && !hull.isRemoved()
                ? hull.logicalPose().transformPosition(plotCenter) : plotCenter;
        CombatWalkerMiningPayload payload = new CombatWalkerMiningPayload(runtime.handPos, rpm, angle, wheels);
        double rangeSq = 96.0D * 96.0D;
        for (ServerPlayer player : server.players()) {
            if (player.distanceToSqr(center) <= rangeSq) {
                PacketDistributor.sendToPlayer(player, payload);
            }
        }
    }

    @Nullable
    private static LegRuntime legForHand(WalkerCoreBlockEntity core, BlockPos handPos) {
        for (LegRuntime leg : core.legs) {
            if (leg == null || !leg.arm) {
                continue;
            }
            BlockPos plot = WalkerArmAim.handPlot(core, leg);
            if (handPos.equals(plot)) {
                return leg;
            }
        }
        return null;
    }

    /**
     * Finds rock cutting wheels in the arm's terminal segment and resolves
     * each wheel's cutting centre (block centre + FACING normal, exactly as
     * Offroad's RockCuttingWheelActor registers it) into world space.
     */
    private static List<WheelMount> findWheelMounts(ServerLevel server, WalkerCoreBlockEntity core, LegRuntime leg) {
        if (leg == null || leg.built == null || leg.built.segments.isEmpty() || leg.built.footPlot == null
                || leg.built.restFoot == null || leg.built.restFoot.length < 3) {
            return List.of();
        }
        SubLevelContainer container = SubLevelContainer.getContainer(server);
        if (container == null) {
            return List.of();
        }
        BuiltLeg built = leg.built;
        SubLevel segment = container.getSubLevel(built.segments.get(built.segments.size() - 1));
        if (segment == null || segment.isRemoved()) {
            return List.of();
        }
        BoundingBox3ic box = segment.getPlot().getBoundingBox();
        if (box == null) {
            return List.of();
        }
        SubLevel hull = Sable.HELPER.getContaining(server, core.getBlockPos());
        List<WheelMount> wheels = new ArrayList<>();
        Vec3 footPlot = built.footPlot;
        for (int x = box.minX(); x <= box.maxX() && wheels.size() < WalkerMiningRules.MAX_WHEELS; x++) {
            for (int y = box.minY(); y <= box.maxY() && wheels.size() < WalkerMiningRules.MAX_WHEELS; y++) {
                for (int z = box.minZ(); z <= box.maxZ() && wheels.size() < WalkerMiningRules.MAX_WHEELS; z++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    BlockState state = server.getBlockState(pos);
                    if (!WalkerMiningRules.isRockCutter(state)) {
                        continue;
                    }
                    Direction facing = state.getValue(BlockStateProperties.FACING);
                    // Offroad: wheel block centre + FACING normal * 1.0.
                    Vec3 frontPlot = Vec3.atCenterOf(pos).add(Vec3.atLowerCornerOf(facing.getNormal()));
                    Vec3 delta = frontPlot.subtract(footPlot);
                    Vec3 rest = new Vec3(
                            built.restFoot[0] + delta.x,
                            built.restFoot[1] + delta.y,
                            built.restFoot[2] + delta.z);
                    Vec3 localPoint = WalkerArmAim.currentPlotPoint(core, leg, rest);
                    if (localPoint == null) {
                        continue;
                    }
                    Vec3 plotPoint = Vec3.atLowerCornerOf(core.getBlockPos()).add(localPoint);
                    Vec3 worldPoint = hull != null && !hull.isRemoved()
                            ? hull.logicalPose().transformPosition(plotPoint) : plotPoint;
                    wheels.add(new WheelMount(pos.immutable(), worldPoint));
                }
            }
        }
        return wheels;
    }

    @Nullable
    private static BlockPos resolveProxy(ServerLevel server, WalkerCoreBlockEntity core, WalkerWeaponState state) {
        BlockPos proxyPos = state.proxyPos();
        if (proxyPos != null && server.getBlockEntity(proxyPos) instanceof CombatWalkerWeaponProxyBlockEntity) {
            return proxyPos;
        }
        proxyPos = WalkerWeaponSystem.findProxyPos(core);
        if (proxyPos != null) {
            state.setProxyPos(proxyPos);
        }
        return proxyPos;
    }

    private static List<IItemHandler> collectOutputHandlers(ServerLevel server, BlockPos proxyPos) {
        List<IItemHandler> handlers = new ArrayList<>();
        for (Direction direction : Direction.values()) {
            IItemHandler handler = WalkerWeaponSystem.itemHandler(server, proxyPos.relative(direction),
                    direction.getOpposite());
            if (handler != null && handler.getSlots() > 0) {
                handlers.add(handler);
            }
        }
        return handlers;
    }

    /**
     * Offroad's destroy callback: insert each landed stack into containers
     * adjacent to the weapon proxy. Whatever cannot be inserted is left in
     * {@code stack}; Offroad then pops that remainder at the broken block, and
     * the motor stalls briefly instead of continuing to cut. Nothing is voided.
     */
    private static void insertDrops(Runtime runtime, ItemStack stack) {
        if (runtime.level == null || runtime.proxyPos == null) {
            runtime.stallTicks = WalkerMiningRules.STALL_RETRY_TICKS;
            return;
        }
        List<IItemHandler> handlers = collectOutputHandlers(runtime.level, runtime.proxyPos);
        if (handlers.isEmpty()) {
            runtime.stallTicks = WalkerMiningRules.STALL_RETRY_TICKS;
            return;
        }
        int remaining = stack.getCount();
        int start = Math.floorMod(runtime.outputCursor++, handlers.size());
        for (int pass = 0; pass < handlers.size() && remaining > 0; pass++) {
            IItemHandler handler = handlers.get((start + pass) % handlers.size());
            for (int slot = 0; slot < handler.getSlots() && remaining > 0; slot++) {
                ItemStack offered = stack.copyWithCount(remaining);
                ItemStack rest = handler.insertItem(slot, offered, false);
                int restCount = rest == null ? remaining : rest.getCount();
                int inserted = Math.max(0, remaining - restCount);
                if (inserted > 0) {
                    remaining -= inserted;
                }
            }
        }
        int insertedTotal = stack.getCount() - remaining;
        if (insertedTotal > 0) {
            stack.shrink(insertedTotal);
        }
        if (!stack.isEmpty()) {
            runtime.stallTicks = WalkerMiningRules.STALL_RETRY_TICKS;
        }
    }
}
