package com.combatwalkers.content;

import com.mojang.logging.LogUtils;
import com.combatwalkers.network.CombatWalkerMinerLaserPayload;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;

/**
 * Server-side runtime for the redstone-driven mining laser and surface miner.
 *
 * <p>Each installed miner keeps only transient state (active targets, progress,
 * scan buffer); positions and ghost filters persist on the walker core. A
 * neighbour redstone signal at the physical equipment block enables work.
 * Cutting power pauses progress and immediately hides the laser; restoring
 * power resumes from the current target/progress while it is still valid.
 * Energy is spent only at the instant a block is actually removed, never for
 * scanning, waiting or insufficient-power retries.</p>
 *
 * <p>Targets are world-space blocks selected by the weapon proxy's non-empty
 * filter items (matching either the block's own item or one of its drops).
 * Progress follows the vanilla hardness formula using the slot's tool speed
 * and diamond harvest tier. Drops are inserted into containers adjacent to
 * the walker's weapon proxy; anything that does not fit drops at the broken
 * block position.</p>
 */
public final class WalkerMinerRuntime {
    public static final List<WalkerEquipmentSlot> MINER_SLOTS =
            List.of(WalkerEquipmentSlot.MINING_LASER, WalkerEquipmentSlot.SURFACE_MINER);
    private static final Map<WalkerCoreBlockEntity, Runtime> RUNTIMES =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final double VISUAL_RANGE_SQUARED = 96.0D * 96.0D;
    private static final Logger LOGGER = LogUtils.getLogger();

    private WalkerMinerRuntime() {
    }

    private static final class Runtime {
        @Nullable
        private ServerLevel level;
        private final Map<WalkerEquipmentSlot, MinerState> states =
                new EnumMap<>(WalkerEquipmentSlot.class);
    }

    private static final class MinerState {
        private final WalkerEquipmentSlot slot;
        @Nullable
        private BlockPos minerPos;
        private final List<BlockPos> targets = new ArrayList<>();
        private final Map<BlockPos, Double> progress = new LinkedHashMap<>();
        private final List<BlockPos> scanBuffer = new ArrayList<>();
        private long filterRevisionSeen = Long.MIN_VALUE;
        private int scanCooldown;
        private int outputCursor;
        private boolean hadVisual;
        @Nullable
        private ServerLevel level;
        @Nullable
        private Vec3 lastOrigin;
        private String lastDiag = "";
        private long lastDiagTick = Long.MIN_VALUE;

        private MinerState(WalkerEquipmentSlot slot) {
            this.slot = slot;
        }
    }

    private record ScoredPos(BlockPos pos, double distanceSq) {
        private static int compare(ScoredPos a, double distSq, BlockPos pos) {
            int cmp = Double.compare(a.distanceSq, distSq);
            if (cmp != 0) {
                return cmp;
            }
            cmp = Integer.compare(a.pos.getX(), pos.getX());
            if (cmp != 0) {
                return cmp;
            }
            cmp = Integer.compare(a.pos.getY(), pos.getY());
            if (cmp != 0) {
                return cmp;
            }
            return Integer.compare(a.pos.getZ(), pos.getZ());
        }

        private static int compare(ScoredPos a, ScoredPos b) {
            int cmp = Double.compare(a.distanceSq, b.distanceSq);
            if (cmp != 0) {
                return cmp;
            }
            cmp = Integer.compare(a.pos.getX(), b.pos.getX());
            if (cmp != 0) {
                return cmp;
            }
            cmp = Integer.compare(a.pos.getY(), b.pos.getY());
            if (cmp != 0) {
                return cmp;
            }
            return Integer.compare(a.pos.getZ(), b.pos.getZ());
        }
    }

    /**
     * Advances both miner slots of one combat walker for one server tick.
     * Safe to call for walkers without miners or without an active proxy.
     */
    public static void tick(@Nullable WalkerCoreBlockEntity core) {
        if (core == null || !(core instanceof CombatWalkerAccess access)
                || !(core.getLevel() instanceof ServerLevel server)
                || core.isRemoved() || !access.isCombatWalker()) {
            release(core);
            return;
        }
        CombatWalkerState combat = access.getCombatWalkerState();
        if (combat == null || combat.isDestroyed()) {
            release(core);
            return;
        }
        WalkerEquipmentRules.Snapshot snapshot = WalkerEquipmentRules.resolve(core);
        boolean hasMiner = false;
        for (WalkerEquipmentSlot slot : MINER_SLOTS) {
            if (snapshot.has(slot)) {
                hasMiner = true;
                break;
            }
        }
        if (!hasMiner) {
            release(core);
            return;
        }
        WalkerWeaponState weaponState = access.getOrCreateWeaponState();
        if (weaponState == null) {
            release(core);
            return;
        }
        Runtime runtime = RUNTIMES.computeIfAbsent(core, ignored -> new Runtime());
        runtime.level = server;
        Iterator<Map.Entry<WalkerEquipmentSlot, MinerState>> iterator =
                runtime.states.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<WalkerEquipmentSlot, MinerState> entry = iterator.next();
            if (!snapshot.has(entry.getKey())) {
                stopState(entry.getValue());
                iterator.remove();
            }
        }
        for (WalkerEquipmentSlot slot : MINER_SLOTS) {
            BlockPos minerPos = snapshot.position(slot);
            if (minerPos == null) {
                continue;
            }
            MinerState state = runtime.states.computeIfAbsent(slot, MinerState::new);
            tickMiner(server, core, combat, weaponState, slot, minerPos, state);
        }
        if (runtime.states.isEmpty()) {
            synchronized (RUNTIMES) {
                RUNTIMES.remove(core);
            }
        }
    }

    private static void tickMiner(ServerLevel server, WalkerCoreBlockEntity core,
                                  CombatWalkerState combat, WalkerWeaponState weaponState,
                                  WalkerEquipmentSlot slot, BlockPos minerPos, MinerState state) {
        state.level = server;
        state.minerPos = minerPos.immutable();
        Vec3 origin = logicalCenter(server, core, minerPos);
        SubLevel owner = Sable.HELPER.getContaining(server, minerPos);
        state.lastOrigin = origin;
        long filterRevision = weaponState.minerConfigRevision();
        if (filterRevision != state.filterRevisionSeen) {
            state.filterRevisionSeen = filterRevision;
            resetTargeting(state);
        }
        List<ItemStack> filters = weaponState.minerFilters(slot);
        boolean plotPowered = server.isLoaded(minerPos) && server.hasNeighborSignal(minerPos);
        boolean worldPowered = hasWorldNeighborSignal(server, origin);
        boolean powered = plotPowered || worldPowered;
        if (!powered || !WalkerMinerRules.hasAnyFilter(filters)) {
            // Paused, not lost: partial progress survives a redstone outage.
            diagnose(server, slot, state, minerPos, owner, origin, plotPowered, worldPowered, filters, false);
            clearVisual(server, state);
            return;
        }

        // Revalidate existing targets before doing any work.
        Iterator<BlockPos> targetIterator = state.targets.iterator();
        while (targetIterator.hasNext()) {
            BlockPos target = targetIterator.next();
            if (!WalkerMinerRules.withinRange(origin, target, slot.minerRange())
                    || !isValidTarget(server, core, target, filters)) {
                targetIterator.remove();
                state.progress.remove(target);
            }
        }

        fillTargets(server, core, slot, filters, origin, state);
        diagnose(server, slot, state, minerPos, owner, origin, plotPowered, worldPowered, filters, true);

        List<BlockPos> processing = new ArrayList<>(state.targets);
        for (BlockPos target : processing) {
            BlockState blockState = server.getBlockState(target);
            if (!isValidTarget(server, core, target, filters)) {
                state.targets.remove(target);
                state.progress.remove(target);
                continue;
            }
            double delta = WalkerMinerRules.progressPerTick(slot, blockState.getDestroySpeed(server, target));
            if (delta <= 0.0D) {
                state.targets.remove(target);
                state.progress.remove(target);
                continue;
            }
            double current = state.progress.getOrDefault(target, 0.0D) + delta;
            if (current + 1.0E-9D < 1.0D) {
                state.progress.put(target, current);
                continue;
            }
            if (!combat.spendCapacitance(slot.energyCost())) {
                // Whole-cost atomic failure: no break, no partial charge, no
                // progress loss. Retry on every powered tick until it succeeds.
                state.progress.put(target, 1.0D - 1.0E-6D);
                continue;
            }
            ItemStack tool = WalkerMinerRules.harvestTool();
            BlockEntity blockEntity = blockState.hasBlockEntity() ? server.getBlockEntity(target) : null;
            List<ItemStack> drops = Block.getDrops(blockState, server, target, blockEntity, null, tool);
            boolean broken = server.destroyBlock(target, false);
            if (!broken) {
                combat.addCapacitance(slot.energyCost());
                state.progress.put(target, 1.0D - 1.0E-6D);
                continue;
            }
            deliverDrops(server, core, weaponState, state, target, drops);
            state.targets.remove(target);
            state.progress.remove(target);
            // Fill the freed slot promptly on the next tick (buffer first).
            state.scanCooldown = 0;
        }

        if (!state.targets.isEmpty()) {
            broadcastVisual(server, state, origin, false);
            state.hadVisual = true;
        } else {
            clearVisual(server, state);
        }
    }

    private static void fillTargets(ServerLevel server, WalkerCoreBlockEntity core,
                                    WalkerEquipmentSlot slot, List<ItemStack> filters,
                                    Vec3 origin, MinerState state) {
        int maximum = slot.maxConcurrentBlocks();
        consumeScanBuffer(server, core, slot, filters, origin, state, maximum);
        if (state.targets.size() >= maximum) {
            return;
        }
        if (state.scanCooldown > 0) {
            state.scanCooldown--;
            return;
        }
        List<BlockPos> found = scanNearest(server, core, slot, filters, origin,
                maximum + WalkerMinerRules.SCAN_BUFFER_EXTRA, state.targets);
        state.scanBuffer.clear();
        state.scanBuffer.addAll(found);
        if (state.scanBuffer.isEmpty()) {
            state.scanCooldown = WalkerMinerRules.SCAN_INTERVAL_TICKS;
            return;
        }
        consumeScanBuffer(server, core, slot, filters, origin, state, maximum);
        if (state.scanBuffer.isEmpty() && state.targets.size() < maximum) {
            // Let the next tick verify whether any more candidates exist, then
            // throttle idle rescans if the scan really found nothing new.
            state.scanCooldown = 0;
        }
    }

    private static void consumeScanBuffer(ServerLevel server, WalkerCoreBlockEntity core,
                                          WalkerEquipmentSlot slot, List<ItemStack> filters,
                                          Vec3 origin, MinerState state, int maximum) {
        Iterator<BlockPos> iterator = state.scanBuffer.iterator();
        while (iterator.hasNext() && state.targets.size() < maximum) {
            BlockPos candidate = iterator.next();
            iterator.remove();
            if (state.targets.contains(candidate)) {
                continue;
            }
            if (!WalkerMinerRules.withinRange(origin, candidate, slot.minerRange())
                    || !isValidTarget(server, core, candidate, filters)) {
                continue;
            }
            state.targets.add(candidate);
            state.progress.putIfAbsent(candidate, 0.0D);
        }
    }

    private static List<BlockPos> scanNearest(ServerLevel server, WalkerCoreBlockEntity core,
                                              WalkerEquipmentSlot slot, List<ItemStack> filters,
                                              Vec3 origin, int limit, List<BlockPos> excluded) {
        int minX = (int) Math.floor(origin.x - slot.minerRange());
        int maxX = (int) Math.floor(origin.x + slot.minerRange());
        int minY = Math.max(server.getMinBuildHeight(), (int) Math.floor(origin.y - slot.minerRange()));
        int maxY = Math.min(server.getMaxBuildHeight() - 1, (int) Math.floor(origin.y + slot.minerRange()));
        int minZ = (int) Math.floor(origin.z - slot.minerRange());
        int maxZ = (int) Math.floor(origin.z + slot.minerRange());
        if (maxY < minY) {
            return List.of();
        }
        double rangeSq = slot.minerRange() * slot.minerRange() + 1.0E-9D;
        ItemStack tool = WalkerMinerRules.harvestTool();
        Map<Block, Boolean> dropCache = new HashMap<>();
        Set<UUID> ownBodyIds = new HashSet<>();
        for (SubLevel sub : WalkerWeaponSystem.walkerSubLevels(core, server)) {
            ownBodyIds.add(sub.getUniqueId());
        }
        Set<BlockPos> excludedSet = excluded.isEmpty() ? Set.of() : new HashSet<>(excluded);
        List<ScoredPos> best = new ArrayList<>(limit);
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        int chunkSampleY = Math.max(server.getMinBuildHeight(),
                Math.min(server.getMaxBuildHeight() - 1, (int) Math.floor(origin.y)));
        for (int x = minX; x <= maxX; x++) {
            double dx = x + 0.5D - origin.x;
            for (int z = minZ; z <= maxZ; z++) {
                double dz = z + 0.5D - origin.z;
                if (dx * dx + dz * dz > rangeSq) {
                    continue;
                }
                if (!server.isLoaded(cursor.set(x, chunkSampleY, z))) {
                    continue;
                }
                for (int y = minY; y <= maxY; y++) {
                    double dy = y + 0.5D - origin.y;
                    double distanceSq = dx * dx + dy * dy + dz * dz;
                    if (distanceSq > rangeSq) {
                        continue;
                    }
                    cursor.set(x, y, z);
                    if (!best.isEmpty() && best.size() >= limit) {
                        ScoredPos worst = best.get(best.size() - 1);
                        if (ScoredPos.compare(worst, distanceSq, cursor) <= 0) {
                            continue;
                        }
                    }
                    if (excludedSet.contains(cursor)) {
                        continue;
                    }
                    BlockState state = server.getBlockState(cursor);
                    if (!isBreakableState(server, cursor, state, tool)) {
                        continue;
                    }
                    if (!matchesBlock(server, cursor, state, filters, tool, dropCache)) {
                        continue;
                    }
                    if (isOwnSubLevel(server, cursor, ownBodyIds)) {
                        continue;
                    }
                    ScoredPos candidate = new ScoredPos(cursor.immutable(), distanceSq);
                    int insertAt = 0;
                    while (insertAt < best.size() && ScoredPos.compare(best.get(insertAt), candidate) <= 0) {
                        insertAt++;
                    }
                    best.add(insertAt, candidate);
                    if (best.size() > limit) {
                        best.remove(best.size() - 1);
                    }
                }
            }
        }
        List<BlockPos> result = new ArrayList<>(best.size());
        for (ScoredPos candidate : best) {
            result.add(candidate.pos);
        }
        return result;
    }

    private static boolean isBreakableState(ServerLevel server, BlockPos pos,
                                            BlockState state, ItemStack tool) {
        if (state.isAir() || state.getDestroySpeed(server, pos) < 0.0F) {
            return false;
        }
        return WalkerMinerRules.canHarvest(state, tool);
    }

    private static boolean matchesBlock(ServerLevel server, BlockPos pos, BlockState state,
                                        List<ItemStack> filters, ItemStack tool,
                                        @Nullable Map<Block, Boolean> dropCache) {
        if (state.getBlock().asItem() != net.minecraft.world.item.Items.AIR
                && WalkerMinerRules.matchesFilter(filters, new ItemStack(state.getBlock().asItem()))) {
            return true;
        }
        Block block = state.getBlock();
        if (dropCache != null && dropCache.containsKey(block)) {
            return dropCache.get(block);
        }
        BlockEntity blockEntity = state.hasBlockEntity() ? server.getBlockEntity(pos) : null;
        boolean matches = false;
        for (ItemStack drop : Block.getDrops(state, server, pos, blockEntity, null, tool)) {
            if (WalkerMinerRules.matchesFilter(filters, drop)) {
                matches = true;
                break;
            }
        }
        if (dropCache != null) {
            dropCache.put(block, matches);
        }
        return matches;
    }

    private static boolean isValidTarget(ServerLevel server, WalkerCoreBlockEntity core,
                                         BlockPos pos, List<ItemStack> filters) {
        if (!server.isLoaded(pos)) {
            return false;
        }
        BlockState state = server.getBlockState(pos);
        ItemStack tool = WalkerMinerRules.harvestTool();
        if (!isBreakableState(server, pos, state, tool)) {
            return false;
        }
        if (!matchesBlock(server, pos, state, filters, tool, null)) {
            return false;
        }
        return !WalkerWeaponSystem.isOwnWalkerBlock(core, server, pos);
    }

    private static boolean isOwnSubLevel(ServerLevel server, BlockPos pos, Set<UUID> ownBodyIds) {
        if (ownBodyIds.isEmpty()) {
            return false;
        }
        SubLevel containing = Sable.HELPER.getContaining(server, pos);
        return containing != null && ownBodyIds.contains(containing.getUniqueId());
    }

    private static Vec3 logicalCenter(ServerLevel server, WalkerCoreBlockEntity core, BlockPos pos) {
        Vec3 local = Vec3.atCenterOf(pos);
        // The miner may be mounted on any walker sub-level (hull, arm or
        // hand segment). Each Sable sub-level has its own plot coordinates,
        // so the position must be transformed with the pose of the sub-level
        // actually containing the miner, not with the hull's pose. Using the
        // hull pose for an arm-mounted miner lands far away from the visible
        // block and the scan finds no targets at all. A miner block sitting in
        // the main level (no containing sub-level) is already a world-space
        // position and must not be transformed by any pose.
        SubLevel owner = Sable.HELPER.getContaining(server, pos);
        if (owner == null || owner.isRemoved()) {
            return local;
        }
        return owner.logicalPose().transformPosition(local);
    }

    /**
     * Redstone signal coming from a block physically adjacent to the miner's
     * world position, regardless of which sub-level (or main level) that power
     * source lives in. The plot-space check covers redstone placed in the same
     * Sable sub-level as the miner; this world-space check covers power sources
     * placed against the walker's visible faces from another sub-level or the
     * main world.
     */
    private static boolean hasWorldNeighborSignal(ServerLevel server, Vec3 origin) {
        BlockPos worldPos = BlockPos.containing(origin);
        if (server.hasNeighborSignal(worldPos)) {
            return true;
        }
        for (Direction direction : Direction.values()) {
            BlockPos neighbor = worldPos.relative(direction);
            if (server.isLoaded(neighbor) && server.hasNeighborSignal(neighbor)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Throttled state diagnostics (logged on state change, at most once per
     * second per miner) for troubleshooting installations that appear powered
     * and filtered but never mine.
     */
    private static void diagnose(ServerLevel server, WalkerEquipmentSlot slot, MinerState state,
                                 BlockPos minerPos, @Nullable SubLevel owner, Vec3 origin,
                                 boolean plotPowered, boolean worldPowered,
                                 List<ItemStack> filters, boolean active) {
        StringBuilder filterText = new StringBuilder();
        for (ItemStack filter : filters) {
            if (filter != null && !filter.isEmpty()) {
                if (filterText.length() > 0) {
                    filterText.append(',');
                }
                filterText.append(filter.getItem());
            }
        }
        boolean hasTargets = !state.targets.isEmpty();
        String signature = (owner == null ? "world" : owner.getUniqueId().toString())
                + '|' + plotPowered + '|' + worldPowered + '|' + filterText + '|' + hasTargets;
        long now = server.getGameTime();
        if (now - state.lastDiagTick < 20 || signature.equals(state.lastDiag)) {
            return;
        }
        state.lastDiag = signature;
        state.lastDiagTick = now;
        LOGGER.info("Miner {} at {}: owner={} origin=({}, {}, {}) plotPower={} worldPower={} filters=[{}] targets={} active={}",
                slot, minerPos, owner == null ? "world" : owner.getUniqueId().toString(),
                String.format("%.2f", origin.x), String.format("%.2f", origin.y), String.format("%.2f", origin.z),
                plotPowered, worldPowered, filterText, state.targets.size(), active);
    }

    private static void deliverDrops(ServerLevel server, WalkerCoreBlockEntity core,
                                     WalkerWeaponState weaponState, MinerState state,
                                     BlockPos brokenPos, List<ItemStack> drops) {
        if (drops == null || drops.isEmpty()) {
            return;
        }
        BlockPos proxyPos = resolveProxy(server, core, weaponState);
        List<IItemHandler> handlers = proxyPos == null ? List.of() : collectOutputHandlers(server, proxyPos);
        for (ItemStack drop : drops) {
            if (drop == null || drop.isEmpty()) {
                continue;
            }
            int remaining = drop.getCount();
            if (!handlers.isEmpty()) {
                int start = Math.floorMod(state.outputCursor++, handlers.size());
                for (int pass = 0; pass < handlers.size() && remaining > 0; pass++) {
                    IItemHandler handler = handlers.get((start + pass) % handlers.size());
                    for (int slot = 0; slot < handler.getSlots() && remaining > 0; slot++) {
                        ItemStack rest = handler.insertItem(slot, drop.copyWithCount(remaining), false);
                        int restCount = rest == null ? remaining
                                : Math.max(0, Math.min(remaining, rest.getCount()));
                        int inserted = remaining - restCount;
                        if (inserted > 0) {
                            remaining -= inserted;
                        }
                    }
                }
            }
            if (remaining > 0) {
                // Original block position, never the proxy or a remote drop point.
                Block.popResource(server, brokenPos, drop.copyWithCount(remaining));
            }
        }
    }

    @Nullable
    private static BlockPos resolveProxy(ServerLevel server, WalkerCoreBlockEntity core,
                                         WalkerWeaponState state) {
        BlockPos proxyPos = state.proxyPos();
        if (proxyPos != null && server.isLoaded(proxyPos)
                && server.getBlockEntity(proxyPos) instanceof CombatWalkerWeaponProxyBlockEntity proxy
                && !proxy.isRemoved()) {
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

    private static void resetTargeting(MinerState state) {
        state.targets.clear();
        state.progress.clear();
        state.scanBuffer.clear();
        state.scanCooldown = 0;
    }

    private static void stopState(MinerState state) {
        if (state.level != null) {
            clearVisual(state.level, state);
        }
        resetTargeting(state);
        state.hadVisual = false;
        state.level = null;
    }

    private static void clearVisual(ServerLevel server, MinerState state) {
        if (!state.hadVisual) {
            return;
        }
        Vec3 origin = state.lastOrigin;
        if (origin != null) {
            broadcastVisual(server, state, origin, true);
        }
        state.hadVisual = false;
    }

    private static void broadcastVisual(ServerLevel server, MinerState state, Vec3 origin, boolean clear) {
        if (state.minerPos == null) {
            return;
        }
        CombatWalkerMinerLaserPayload payload = new CombatWalkerMinerLaserPayload(
                state.minerPos, state.slot == WalkerEquipmentSlot.SURFACE_MINER,
                origin.x, origin.y, origin.z, clear ? List.of() : state.targets);
        for (ServerPlayer player : server.players()) {
            if (player.distanceToSqr(origin) <= VISUAL_RANGE_SQUARED) {
                PacketDistributor.sendToPlayer(player, payload);
            }
        }
    }

    /** Snapshot of the currently addressed target blocks for tests and probes. */
    public static List<BlockPos> activeTargets(@Nullable WalkerCoreBlockEntity core,
                                               WalkerEquipmentSlot slot) {
        if (core == null || slot == null || !slot.isMiner()) {
            return List.of();
        }
        synchronized (RUNTIMES) {
            Runtime runtime = RUNTIMES.get(core);
            if (runtime == null) {
                return List.of();
            }
            MinerState state = runtime.states.get(slot);
            return state == null ? List.of() : List.copyOf(state.targets);
        }
    }

    /** Clears all transient targets, progress and lasers for one core. */
    public static void release(@Nullable WalkerCoreBlockEntity core) {
        if (core == null) {
            return;
        }
        Runtime runtime;
        synchronized (RUNTIMES) {
            runtime = RUNTIMES.remove(core);
        }
        if (runtime != null) {
            for (MinerState state : runtime.states.values()) {
                stopState(state);
            }
            runtime.states.clear();
        }
    }

    public static void releaseAll() {
        List<Runtime> detached;
        synchronized (RUNTIMES) {
            detached = new ArrayList<>(RUNTIMES.values());
            RUNTIMES.clear();
        }
        for (Runtime runtime : detached) {
            for (MinerState state : runtime.states.values()) {
                stopState(state);
            }
            runtime.states.clear();
        }
    }

    public static void releaseLevel(@Nullable ServerLevel level) {
        if (level == null) {
            return;
        }
        List<Runtime> detached = new ArrayList<>();
        synchronized (RUNTIMES) {
            Iterator<Map.Entry<WalkerCoreBlockEntity, Runtime>> iterator = RUNTIMES.entrySet().iterator();
            while (iterator.hasNext()) {
                Map.Entry<WalkerCoreBlockEntity, Runtime> entry = iterator.next();
                if (entry.getKey().getLevel() == level || entry.getValue().level == level) {
                    detached.add(entry.getValue());
                    iterator.remove();
                }
            }
        }
        for (Runtime runtime : detached) {
            for (MinerState state : runtime.states.values()) {
                stopState(state);
            }
            runtime.states.clear();
        }
    }
}
