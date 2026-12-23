package com.combatwalkers.content;

import dev.letitwalk.content.LegFootBlock;
import dev.letitwalk.content.LegJointBlock;
import dev.letitwalk.content.LegJointBlockEntity;
import dev.letitwalk.content.LimbMode;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import dev.letitwalk.walker.LegRuntime;
import dev.letitwalk.walker.WalkerAssembler;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.companion.math.BoundingBox3ic;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Placement rule for the walker hand: a hand may only be attached to the open
 * end of an arm limb chain. The chain analysis mirrors Let it Walk's own
 * {@code BuiltLegAssembler} rules (hull gathering, joint chains, branch merge,
 * and the "footed / LimbMode.ARM" arm classification) without mutating the
 * level; the candidate hand is evaluated virtually.
 */
public final class WalkerHandPlacement {
    private static final int MAX_STRUCTURE = 8192;
    private static final int MAX_HULL = 4096;
    private static final int MAX_SEGMENT = 512;
    private static final int MAX_JOINTS = 32;

    private WalkerHandPlacement() {
    }

    /**
     * @param pos       placement position of the candidate hand
     * @param handState candidate state (must carry the hand's FACING)
     */
    public static boolean canPlace(Level level, BlockPos pos, BlockState handState) {
        if (level == null || pos == null || !(handState.getBlock() instanceof WalkerHandBlock)) {
            return false;
        }
        Direction facing = handState.getValue(WalkerHandBlock.FACING);
        BlockPos support = pos.relative(facing.getOpposite());
        if (!level.isLoaded(pos) || !level.isLoaded(support)) {
            return false;
        }
        BlockState supportState = level.getBlockState(support);
        boolean supportJoint = supportState.getBlock() instanceof LegJointBlock;
        if (!assemblable(supportState)
                || supportState.getBlock() instanceof WalkerHandBlock) {
            return false;
        }
        // A hand may sit directly on the outward-facing side of an arm's
        // terminal leg_hinge, so the hinge itself is the support block.
        if (supportJoint
                && !pos.equals(support.relative(supportState.getValue(LegJointBlock.FACING)))) {
            return false;
        }
        // Assembled walkers store each limb segment in its own Sable sub-level plot.
        SubLevel containing = Sable.HELPER.getContaining(level, support);
        if (containing != null) {
            return canPlaceOnAssembledWalker(level, pos, support, containing);
        }
        BlockPos corePos = findCore(level, support);
        if (corePos == null) {
            return false;
        }
        View view = new View(level, pos, handState);
        Set<BlockPos> hull = gather(view, corePos, Set.of(), MAX_HULL);
        if (hull == null || hull.isEmpty() || hull.contains(pos)) {
            return false;
        }
        List<Chain> chains = chains(view, hull);
        boolean anyFooted = false;
        for (Chain chain : chains) {
            anyFooted |= chain.footed;
        }
        Chain target = null;
        for (Chain chain : chains) {
            for (int i = 0; i < chain.segments.size(); i++) {
                if (!chain.segments.get(i).contains(pos)) {
                    continue;
                }
                if (i != chain.segments.size() - 1 || target != null) {
                    return false; // hand would sit inside the limb, not at its end
                }
                target = chain;
            }
        }
        if (target == null) {
            return false;
        }
        boolean arm = target.armed || (!target.footed && anyFooted);
        if (!arm || target.lastHasJoint) {
            return false;
        }
        for (Set<BlockPos> segment : target.segments) {
            for (BlockPos block : segment) {
                if (!block.equals(pos) && view.state(block).getBlock() instanceof WalkerHandBlock) {
                    return false; // one hand per limb
                }
            }
        }
        return isTip(target, pos, support, supportJoint);
    }

    /**
     * Resolves which way the back of the hand points: laterally outward from the
     * walker core, based on which side of the core the arm end sits on.
     */
    @Nullable
    public static Direction resolveOutward(Level level, BlockPos pos, Direction facing) {
        if (level == null || pos == null || facing == null) {
            return null;
        }
        BlockPos support = pos.relative(facing.getOpposite());
        SubLevel containing = Sable.HELPER.getContaining(level, support);
        if (containing != null) {
            WalkerCoreBlockEntity core = CombatWalkerControllerBlock.findWalkerCore(level, support);
            if (core == null || core.legs.isEmpty()) {
                return null;
            }
            Direction right = horizontalRight(core.facing());
            if (right == null) {
                return null;
            }
            UUID subId = containing.getUniqueId();
            LegRuntime targetLeg = null;
            for (LegRuntime leg : core.legs) {
                if (!leg.arm || leg.built == null || leg.built.segments.isEmpty()) {
                    continue;
                }
                UUID lastId = leg.built.segments.get(leg.built.segments.size() - 1);
                if (subId.equals(lastId)) {
                    targetLeg = leg;
                    break;
                }
            }
            if (targetLeg == null) {
                return null;
            }
            Vec3 footPlot = targetLeg.built.footPlot;
            double[] restFoot = targetLeg.built.restFoot;
            double handX = restFoot[0] + (pos.getX() + 0.5D) - footPlot.x;
            double handZ = restFoot[2] + (pos.getZ() + 0.5D) - footPlot.z;
            double lateral = handX * right.getStepX() + handZ * right.getStepZ();
            return lateral >= 0.0D ? right : right.getOpposite();
        }
        BlockPos corePos = findCore(level, support);
        if (corePos == null) {
            return null;
        }
        WalkerCoreBlockEntity core = WalkerCoreBlockEntity.at(level, corePos);
        if (core == null) {
            return null;
        }
        Direction right = horizontalRight(core.facing());
        if (right == null) {
            return null;
        }
        double lateral = (pos.getX() - corePos.getX()) * (double) right.getStepX()
                + (pos.getZ() - corePos.getZ()) * (double) right.getStepZ();
        return lateral >= 0.0D ? right : right.getOpposite();
    }

    @Nullable
    private static Direction horizontalRight(Direction facing) {
        return facing != null && facing.getAxis().isHorizontal() ? facing.getClockWise() : null;
    }

    /**
     * Placement check for an already assembled walker: the support must belong
     * to the last segment sub-level of an arm limb (and there is no hand yet).
     * The hand can only be attached to a terminal block farthest from the last
     * joint's pivot within that segment.
     */
    private static boolean canPlaceOnAssembledWalker(Level level, BlockPos pos, BlockPos support,
                                                     SubLevel segmentSub) {
        WalkerCoreBlockEntity core = CombatWalkerControllerBlock.findWalkerCore(level, support);
        if (core == null || core.legs.isEmpty()) {
            return false;
        }
        LegRuntime targetLeg = null;
        for (LegRuntime leg : core.legs) {
            if (!leg.arm || leg.built == null || leg.built.segments.isEmpty()) {
                continue;
            }
            UUID lastId = leg.built.segments.get(leg.built.segments.size() - 1);
            if (lastId.equals(segmentSub.getUniqueId())) {
                targetLeg = leg;
                break;
            }
        }
        if (targetLeg == null || targetLeg.built.joints.isEmpty()) {
            return false;
        }
        BoundingBox3ic box = segmentSub.getPlot().getBoundingBox();
        if (box == null) {
            return false;
        }
        // The new block may only touch the support block inside this segment plot.
        for (Direction d : Direction.values()) {
            BlockPos neighbor = pos.relative(d);
            if (neighbor.equals(support)) {
                continue;
            }
            if (!level.getBlockState(neighbor).isAir()) {
                return false;
            }
        }
        Vec3 pivot = targetLeg.built.joints.get(targetLeg.built.joints.size() - 1).childPlot;
        double supportDist = Vec3.atCenterOf(support).distanceToSqr(pivot);
        double maxDist = -1.0D;
        for (int x = box.minX(); x <= box.maxX(); x++) {
            for (int y = box.minY(); y <= box.maxY(); y++) {
                for (int z = box.minZ(); z <= box.maxZ(); z++) {
                    BlockPos p = new BlockPos(x, y, z);
                    BlockState state = level.getBlockState(p);
                    if (state.isAir()) {
                        continue;
                    }
                    if (state.getBlock() instanceof WalkerHandBlock) {
                        return false; // one hand per arm
                    }
                    maxDist = Math.max(maxDist, Vec3.atCenterOf(p).distanceToSqr(pivot));
                }
            }
        }
        return maxDist >= 0.0D && supportDist >= maxDist - 1.0E-4D;
    }

    private static boolean isTip(Chain chain, BlockPos pos, BlockPos support, boolean supportJoint) {
        Set<BlockPos> last = chain.segments.get(chain.segments.size() - 1);
        BlockPos entry = chain.entries.get(chain.entries.size() - 1);
        if (supportJoint) {
            // The candidate hand forms its own final segment after the
            // terminal joint: ... previous segment (contains hinge) -> hand.
            if (!last.contains(pos) || last.size() != 1 || !entry.equals(pos)) {
                return false;
            }
            if (chain.segments.size() >= 2) {
                Set<BlockPos> previous = chain.segments.get(chain.segments.size() - 2);
                return previous.contains(support);
            }
            // Arm consisting of the root hinge attached directly to the hull.
            return true;
        }
        if (!last.contains(support)) {
            return false;
        }
        // The hand must be a leaf: its only same-segment neighbour is the support block.
        int sameSegmentNeighbours = 0;
        for (Direction d : Direction.values()) {
            if (last.contains(pos.relative(d))) {
                sameSegmentNeighbours++;
            }
        }
        if (sameSegmentNeighbours != 1) {
            return false;
        }
        // Support has to be one of the blocks farthest from the last joint's child.
        // The candidate hand itself is ignored (it is about to become the new leaf).
        java.util.Map<BlockPos, Integer> dist = new java.util.HashMap<>();
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        if (!last.contains(entry)) {
            entry = support;
        }
        dist.put(entry, 0);
        queue.add(entry);
        int maxDist = 0;
        while (!queue.isEmpty()) {
            BlockPos from = queue.poll();
            int d0 = dist.get(from);
            maxDist = Math.max(maxDist, d0);
            for (Direction d : Direction.values()) {
                BlockPos to = from.relative(d);
                if (!to.equals(pos) && last.contains(to) && !dist.containsKey(to)) {
                    dist.put(to, d0 + 1);
                    queue.add(to);
                }
            }
        }
        Integer supportDist = dist.get(support);
        return supportDist != null && supportDist == maxDist && !entry.equals(pos);
    }

    @Nullable
    private static BlockPos findCore(Level level, BlockPos start) {
        Set<BlockPos> seen = new HashSet<>();
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        seen.add(start);
        queue.add(start);
        while (!queue.isEmpty()) {
            BlockPos p = queue.poll();
            if (WalkerCoreBlockEntity.at(level, p) != null) {
                return p;
            }
            for (Direction d : Direction.values()) {
                BlockPos to = p.relative(d);
                if (seen.size() >= MAX_STRUCTURE) {
                    return null;
                }
                if (seen.add(to) && assemblable(level.getBlockState(to))) {
                    queue.add(to);
                }
            }
        }
        return null;
    }

    private static List<Chain> chains(View view, Set<BlockPos> hull) {
        List<BlockPos> roots = new ArrayList<>();
        for (BlockPos p : hull) {
            BlockState s = view.state(p);
            if (isJointBlock(s)) {
                BlockPos child = p.relative(s.getValue(LegJointBlock.FACING));
                if (!hull.contains(child) && assemblable(view.state(child))) {
                    roots.add(p);
                }
            }
        }
        roots.sort(Comparator.comparingLong(BlockPos::asLong));
        Set<BlockPos> used = new HashSet<>(hull);
        List<Chain> chains = new ArrayList<>();
        for (BlockPos root : roots) {
            Chain chain = walkChain(view, root, used);
            if (chain != null) {
                chains.add(chain);
            }
        }
        return chains;
    }

    @Nullable
    private static Chain walkChain(View view, BlockPos rootJoint, Set<BlockPos> used) {
        List<Set<BlockPos>> segments = new ArrayList<>();
        List<BlockPos> entries = new ArrayList<>();
        boolean armed = false;
        BlockPos joint = rootJoint;
        int guard = 0;
        while (joint != null && guard++ < MAX_JOINTS) {
            BlockState js = view.state(joint);
            if (!isJointBlock(js)) {
                break;
            }
            if (view.limbMode(joint) == LimbMode.ARM) {
                armed = true;
            }
            Direction facing = js.getValue(LegJointBlock.FACING);
            BlockPos entry = joint.relative(facing);
            Set<BlockPos> segment = gather(view, entry, used, MAX_SEGMENT);
            if (segment == null || segment.isEmpty()) {
                break;
            }
            used.addAll(segment);
            segments.add(segment);
            entries.add(entry);

            List<BlockPos> exits = new ArrayList<>();
            for (BlockPos p : segment) {
                BlockState s = view.state(p);
                if (isJointBlock(s)) {
                    BlockPos child = p.relative(s.getValue(LegJointBlock.FACING));
                    if (!segment.contains(child) && !used.contains(child) && assemblable(view.state(child))) {
                        exits.add(p);
                    }
                }
            }
            exits.sort(Comparator.comparingLong(BlockPos::asLong));
            BlockPos next = null;
            Set<BlockPos> nextTree = Set.of();
            double bestScore = Double.NEGATIVE_INFINITY;
            for (BlockPos exit : exits) {
                Direction facingExit = view.state(exit).getValue(LegJointBlock.FACING);
                Set<BlockPos> tree = gatherAll(view, exit.relative(facingExit), used);
                boolean foot = false;
                int minY = Integer.MAX_VALUE;
                for (BlockPos t : tree) {
                    if (view.state(t).getBlock() instanceof LegFootBlock) {
                        foot = true;
                    }
                    minY = Math.min(minY, t.getY());
                }
                double score = (foot ? 1_000_000.0 : 0.0) - minY;
                if (score > bestScore) {
                    bestScore = score;
                    next = exit;
                    nextTree = tree;
                }
            }
            for (BlockPos exit : exits) {
                if (exit.equals(next)) {
                    continue;
                }
                Set<BlockPos> exclude = new HashSet<>(used);
                exclude.addAll(nextTree);
                Direction facingExit = view.state(exit).getValue(LegJointBlock.FACING);
                Set<BlockPos> branch = gatherAll(view, exit.relative(facingExit), exclude);
                segment.addAll(branch);
                used.addAll(branch);
            }
            joint = next;
        }
        if (segments.isEmpty()) {
            return null;
        }
        Set<BlockPos> last = segments.get(segments.size() - 1);
        boolean footed = false;
        boolean lastHasJoint = false;
        for (BlockPos p : last) {
            BlockState s = view.state(p);
            if (s.getBlock() instanceof LegFootBlock) {
                footed = true;
            }
            if (isJointBlock(s)) {
                lastHasJoint = true;
            }
        }
        return new Chain(segments, entries, armed, footed, lastHasJoint);
    }

    @Nullable
    private static Set<BlockPos> gather(View view, BlockPos origin, Set<BlockPos> exclude, int max) {
        BlockState originState = view.state(origin);
        if (exclude.contains(origin) || !assemblable(originState)) {
            return Set.of();
        }
        Set<BlockPos> out = new HashSet<>();
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        out.add(origin);
        queue.add(origin);
        while (!queue.isEmpty()) {
            BlockPos from = queue.poll();
            BlockState fromState = view.state(from);
            boolean fromJoint = isJointBlock(fromState);
            Direction fromFacing = fromJoint ? fromState.getValue(LegJointBlock.FACING) : null;
            for (Direction d : Direction.values()) {
                BlockPos to = from.relative(d);
                if (out.contains(to) || exclude.contains(to)) {
                    continue;
                }
                BlockState toState = view.state(to);
                if (!assemblable(toState)) {
                    continue;
                }
                if (fromJoint && fromFacing == d) {
                    continue;
                }
                if (isJointBlock(toState) && toState.getValue(LegJointBlock.FACING) == d.getOpposite()) {
                    continue;
                }
                if (lockedOut(view, from, fromState, d, toState)) {
                    continue;
                }
                if (out.size() >= max) {
                    return null;
                }
                out.add(to);
                queue.add(to);
            }
        }
        return out;
    }

    private static Set<BlockPos> gatherAll(View view, BlockPos origin, Set<BlockPos> exclude) {
        Set<BlockPos> out = new HashSet<>();
        if (exclude.contains(origin) || !assemblable(view.state(origin))) {
            return out;
        }
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        out.add(origin);
        queue.add(origin);
        while (!queue.isEmpty() && out.size() < MAX_SEGMENT) {
            BlockPos from = queue.poll();
            BlockState fromState = view.state(from);
            for (Direction d : Direction.values()) {
                BlockPos to = from.relative(d);
                if (out.contains(to) || exclude.contains(to)) {
                    continue;
                }
                BlockState toState = view.state(to);
                if (!assemblable(toState) || lockedOut(view, from, fromState, d, toState)) {
                    continue;
                }
                out.add(to);
                queue.add(to);
            }
        }
        return out;
    }

    private static boolean lockedOut(View view, BlockPos from, BlockState fromState, Direction d, BlockState toState) {
        if (isJointBlock(fromState)) {
            Direction lock = view.lock(from);
            if (lock != null && d != lock && d != fromState.getValue(LegJointBlock.FACING)) {
                return true;
            }
        }
        if (!isJointBlock(toState)) {
            return false;
        }
        Direction lock = view.lock(from.relative(d));
        return lock != null && d.getOpposite() != lock && d.getOpposite() != toState.getValue(LegJointBlock.FACING);
    }

    private static boolean isJointBlock(BlockState state) {
        return state.getBlock() instanceof LegJointBlock;
    }

    private static boolean assemblable(BlockState state) {
        return WalkerAssembler.canAssembleState(state);
    }

    private record Chain(List<Set<BlockPos>> segments, List<BlockPos> entries,
                         boolean armed, boolean footed, boolean lastHasJoint) {
    }

    private static final class View {
        private final Level level;
        private final BlockPos handPos;
        private final BlockState handState;

        private View(Level level, BlockPos handPos, BlockState handState) {
            this.level = level;
            this.handPos = handPos;
            this.handState = handState;
        }

        private BlockState state(BlockPos pos) {
            return pos.equals(handPos) ? handState : level.getBlockState(pos);
        }

        private LimbMode limbMode(BlockPos pos) {
            if (pos.equals(handPos)) {
                return LimbMode.LEG;
            }
            return level.getBlockEntity(pos) instanceof LegJointBlockEntity joint
                    ? joint.limbMode() : LimbMode.LEG;
        }

        @Nullable
        private Direction lock(BlockPos pos) {
            if (pos.equals(handPos)) {
                return null;
            }
            return level.getBlockEntity(pos) instanceof LegJointBlockEntity joint
                    ? joint.locked() : null;
        }
    }
}
