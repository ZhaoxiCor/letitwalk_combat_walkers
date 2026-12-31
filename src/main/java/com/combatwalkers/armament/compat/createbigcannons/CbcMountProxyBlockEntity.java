package com.combatwalkers.armament.compat.createbigcannons;

import com.combatwalkers.ModRegistry;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * CBC cannon mount proxy. The proxy — not the CBC mount — is the unit of
 * walker control: it owns the persisted binding to exactly one adjacent CBC
 * cannon mount and the transient walker lease on that mount.
 *
 * <p>A mount that is not bound to a live proxy never receives a station and
 * is never put into takeover, so CBC's native shaft, redstone, assembly and
 * firing paths run unchanged. Binding changes are forwarded to
 * {@link CbcMountProxyRegistry}, whose revision lets the armament coordinator
 * attach or detach the corresponding station on the next tick.</p>
 *
 * <p>Unbinding or proxy removal releases an active mount gracefully: the mount
 * slews back to its assembly default pose on its own tick and only then clears
 * takeover. The lease itself is never persisted.</p>
 */
public class CbcMountProxyBlockEntity extends BlockEntity {
    private static final String TAG_BOUND_MOUNT = "BoundMount";
    private static final String TAG_MOUNT_OFFSET = "BoundMountOffset";

    @Nullable
    private BlockPos boundMountPos;
    /** Runtime-only walker lease; never written to NBT or synced. */
    private boolean leaseActive;
    /** Identity token prevents a detached computer from releasing its successor's lease. */
    @Nullable private AutonomousMount computerLease;
    /**
     * Runtime helper: a binding loaded from NBT may be evaluated before the
     * neighbouring mount block entity has been added to its chunk. The server
     * tick retries registration until the bound mount resolves.
     */
    private boolean registrySettled;

    public CbcMountProxyBlockEntity(BlockPos pos, BlockState state) {
        super(ModRegistry.CBC_MOUNT_PROXY_BE.get(), pos, state);
    }

    @Nullable
    public BlockPos boundMountPos() {
        return boundMountPos;
    }

    public boolean isBoundTo(BlockPos mountPos) {
        return mountPos != null && mountPos.equals(boundMountPos);
    }

    public boolean isLeaseActive() {
        return leaseActive;
    }

    @Override
    public void setLevel(Level level) {
        super.setLevel(level);
        if (level instanceof ServerLevel) {
            CbcMountProxyRegistry.refresh(this);
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (boundMountPos != null) {
            tag.putLong(TAG_BOUND_MOUNT, boundMountPos.asLong());
            if (isAdjacent(boundMountPos)) tag.putLong(TAG_MOUNT_OFFSET, boundMountPos.subtract(worldPosition).asLong());
        }
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        boundMountPos = tag.contains(TAG_BOUND_MOUNT) ? BlockPos.of(tag.getLong(TAG_BOUND_MOUNT)) : null;
        // A translated copy has a different plot origin. Preserve old saves with only BoundMount.
        if (tag.contains(TAG_MOUNT_OFFSET) && (boundMountPos == null || !isAdjacent(boundMountPos))) {
            BlockPos translated = worldPosition.offset(BlockPos.of(tag.getLong(TAG_MOUNT_OFFSET)));
            boundMountPos = isAdjacent(translated) ? translated : null;
        }
        computerLease = null;
        leaseActive = false;
        registrySettled = false;
        if (level instanceof ServerLevel) {
            CbcMountProxyRegistry.refresh(this);
        }
    }

    /** Server tick: finishes registry registration for bindings restored from a save. */
    public void serverTick() {
        if (registrySettled) {
            return;
        }
        CbcMountProxyRegistry.refresh(this);
        if (boundMountPos == null || isAcceptingControl()) {
            registrySettled = true;
        }
    }

    @Override
    public void setRemoved() {
        if (level instanceof ServerLevel) {
            // Removing the proxy is an unbind: an actively controlled mount
            // returns to its default pose before CBC's native control resumes.
            releaseMount(true);
            computerLease = null;
            leaseActive = false;
            CbcMountProxyRegistry.remove(this);
        }
        super.setRemoved();
    }

    // ---------------------------------------------------------------------
    // Binding
    // ---------------------------------------------------------------------

    /** Persisted binding target resolved to a live, adjacent, same-sub-level CBC mount. */
    @Nullable
    public CbcFireControlMount boundMount() {
        if (!(level instanceof ServerLevel server) || boundMountPos == null) {
            return null;
        }
        if (!isAdjacent(boundMountPos) || !sameSubLevel(server, boundMountPos)) {
            return null;
        }
        BlockEntity be = server.getBlockEntity(boundMountPos);
        if (!(be instanceof CbcFireControlMount mount) || be.isRemoved()) {
            return null;
        }
        return mount;
    }

    /** True when the persisted binding currently points at a valid adjacent CBC mount. */
    public boolean isAcceptingControl() {
        return boundMount() != null;
    }

    /**
     * Adjacent live CBC cannon mounts (movable or fixed) that are in the same
     * Sable sub-level and not already bound to a different proxy, in stable
     * direction order.
     */
    public List<BlockPos> bindableCandidates() {
        if (!(level instanceof ServerLevel server)) {
            return List.of();
        }
        List<BlockPos> result = new ArrayList<>(2);
        for (Direction direction : Direction.values()) {
            BlockPos candidate = worldPosition.relative(direction);
            BlockEntity be = server.getBlockEntity(candidate);
            if (!(be instanceof CbcFireControlMount) || be.isRemoved()) {
                continue;
            }
            if (!sameSubLevel(server, candidate)) {
                continue;
            }
            if (CbcMountProxyRegistry.isMountBoundByOther(server, worldPosition, candidate)) {
                continue;
            }
            result.add(candidate.immutable());
        }
        return result;
    }

    /** Placement rule: bind automatically only when exactly one mount is adjacent and free. */
    public boolean autoBindOnPlacement() {
        if (!(level instanceof ServerLevel)) {
            return false;
        }
        List<BlockPos> candidates = bindableCandidates();
        return candidates.size() == 1 && bindTo(candidates.get(0));
    }

    /**
     * Empty-hand right-click: bind to the next adjacent candidate, cycling
     * away from the current binding. Returns the new binding, or null when
     * there is no bindable neighbour.
     */
    @Nullable
    public BlockPos cycleBinding() {
        List<BlockPos> candidates = bindableCandidates();
        if (candidates.isEmpty()) {
            return null;
        }
        int current = boundMountPos == null ? -1 : candidates.indexOf(boundMountPos);
        BlockPos next = candidates.get((current + 1) % candidates.size());
        return bindTo(next) ? next : null;
    }

    /** Sneak empty-hand right-click: release the mount gracefully and clear the binding. */
    public boolean unbind() {
        if (boundMountPos == null || !(level instanceof ServerLevel)) {
            return false;
        }
        releaseMount(true);
        computerLease = null;
        leaseActive = false;
        boundMountPos = null;
        registrySettled = true;
        setChanged();
        CbcMountProxyRegistry.refresh(this);
        return true;
    }

    /** Binds this proxy to {@code target}; an active lease on the old target is parked first. */
    public boolean bindTo(BlockPos target) {
        if (!(level instanceof ServerLevel server) || !isValidBindTarget(server, target)) {
            return false;
        }
        if (target.equals(boundMountPos) && isAcceptingControl()) {
            return true;
        }
        releaseMount(true);
        computerLease = null;
        leaseActive = false;
        boundMountPos = target.immutable();
        // Let the server tick confirm registration once the region (and its
        // Sable sub-level membership) is fully materialised.
        registrySettled = false;
        setChanged();
        CbcMountProxyRegistry.refresh(this);
        return true;
    }

    /** The bound mount block entity disappeared (broken/replaced); drop the binding without parking. */
    public void onBoundMountRemoved() {
        if (boundMountPos == null) {
            return;
        }
        computerLease = null;
        leaseActive = false;
        boundMountPos = null;
        registrySettled = true;
        setChanged();
        CbcMountProxyRegistry.refresh(this);
    }

    // ---------------------------------------------------------------------
    // Runtime lease (walker authority)
    // ---------------------------------------------------------------------

    /**
     * Grants a walker lease to the bound mount and puts it into takeover.
     * Refused unless the binding still resolves to a valid adjacent mount.
     */
    public boolean acquireLease() {
        return acquireLease(null);
    }

    boolean hasComputerLease() {
        return computerLease != null;
    }

    boolean availableTo(@Nullable AutonomousMount requester) {
        return computerLease == null || computerLease == requester;
    }

    boolean acquireLease(@Nullable AutonomousMount requester) {
        if (!availableTo(requester)) return false;
        if (!(level instanceof ServerLevel)) {
            return false;
        }
        CbcFireControlMount mount = boundMount();
        if (mount == null) {
            return false;
        }
        leaseActive = true;
        mount.cbw$setFireControlTakeover(true);
        if (!mount.cbw$isFireControlTakeover()) {
            leaseActive = false;
            return false;
        }
        computerLease = requester;
        return true;
    }

    void releaseComputerLease(AutonomousMount requester) {
        if (computerLease != requester) return;
        computerLease = null;
        releaseLease(false);
    }

    /**
     * Ends the lease. {@code returnToDefaultPose} requests the graceful
     * park-then-release hand-back; false releases immediately (walker detached
     * while the binding itself stays intact).
     */
    public void releaseLease(boolean returnToDefaultPose) {
        if (computerLease != null || !(level instanceof ServerLevel)) {
            return;
        }
        leaseActive = false;
        releaseMount(returnToDefaultPose);
    }

    private void releaseMount(boolean returnToDefaultPose) {
        CbcFireControlMount mount = boundMount();
        if (mount == null || !mount.cbw$isFireControlTakeover()) {
            return;
        }
        if (returnToDefaultPose) {
            mount.cbw$releaseWithReturnToDefaultPose();
        } else {
            mount.cbw$setFireControlTakeover(false);
        }
    }

    // ---------------------------------------------------------------------
    // Geometry helpers
    // ---------------------------------------------------------------------

    private boolean isAdjacent(BlockPos other) {
        int dx = Math.abs(worldPosition.getX() - other.getX());
        int dy = Math.abs(worldPosition.getY() - other.getY());
        int dz = Math.abs(worldPosition.getZ() - other.getZ());
        return dx + dy + dz == 1;
    }

    private boolean isValidBindTarget(ServerLevel server, BlockPos target) {
        if (target == null || !isAdjacent(target) || !sameSubLevel(server, target)) {
            return false;
        }
        BlockEntity be = server.getBlockEntity(target);
        if (!(be instanceof CbcFireControlMount) || be.isRemoved()) {
            return false;
        }
        return !CbcMountProxyRegistry.isMountBoundByOther(server, worldPosition, target);
    }

    private boolean sameSubLevel(ServerLevel server, BlockPos other) {
        SubLevel self = Sable.HELPER.getContaining(server, worldPosition);
        SubLevel target = Sable.HELPER.getContaining(server, other);
        if (self == null || target == null) {
            return self == target;
        }
        return self.getUniqueId().equals(target.getUniqueId());
    }
}
