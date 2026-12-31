package com.combatwalkers.armament.compat.createbigcannons;

import com.combatwalkers.armament.contract.WeaponStation.MissileReadiness;
import com.combatwalkers.content.CombatWalkerWeaponProxyBlockEntity;
import com.combatwalkers.missile.GuidanceFuzeItem;
import com.combatwalkers.content.WalkerWeaponState;
import com.combatwalkers.content.WalkerWeaponSystem;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Direction.Axis;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.items.IItemHandler;
import org.jetbrains.annotations.Nullable;
import rbasamoyai.createbigcannons.cannon_control.contraption.AbstractMountedCannonContraption;
import rbasamoyai.createbigcannons.cannon_control.contraption.MountedAutocannonContraption;
import rbasamoyai.createbigcannons.cannon_control.contraption.MountedBigCannonContraption;
import rbasamoyai.createbigcannons.cannon_control.contraption.PitchOrientedContraptionEntity;
import rbasamoyai.createbigcannons.cannons.big_cannons.BigCannonBlock;
import rbasamoyai.createbigcannons.cannons.big_cannons.BigCannonBehavior;
import rbasamoyai.createbigcannons.cannons.big_cannons.IBigCannonBlockEntity;
import rbasamoyai.createbigcannons.cannons.big_cannons.breeches.quickfiring_breech.QuickfiringBreechBlock;
import rbasamoyai.createbigcannons.cannons.big_cannons.breeches.quickfiring_breech.CannonMountPoint;
import rbasamoyai.createbigcannons.cannons.big_cannons.breeches.quickfiring_breech.QuickfiringBreechBlockEntity;
import rbasamoyai.createbigcannons.munitions.autocannon.AutocannonAmmoItem;
import rbasamoyai.createbigcannons.munitions.big_cannon.BigCannonMunitionBlock;
import rbasamoyai.createbigcannons.munitions.big_cannon.FuzedProjectileBlock;
import rbasamoyai.createbigcannons.munitions.big_cannon.ProjectileBlock;
import rbasamoyai.createbigcannons.munitions.big_cannon.he_shell.HEShellBlock;
import rbasamoyai.createbigcannons.munitions.big_cannon.propellant.BigCannonPropellantBlock;
import rbasamoyai.createbigcannons.munitions.big_cannon.propellant.BigCartridgeBlock;
import rbasamoyai.createbigcannons.munitions.big_cannon.propellant.BigCartridgeBlockItem;

import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import java.util.WeakHashMap;
import java.util.function.Predicate;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;

/**
 * Ordnance logistics for walker-mounted CBC cannons (PLAN 6.4, slices S5/S6).
 *
 * <p>For pilot-controlled stations the single supply endpoint is the walker's current weapon proxy
 * ({@link WalkerWeaponState#proxyPos()}), never a per-mount binding. Only the
 * six direct neighbours of that proxy, in {@link Direction#values()} order and
 * slot order, are ever consulted; handlers are fetched fresh for each
 * operation and never cached. Computer-controlled stations use their own
 * mount proxy with the same transactions. No ammunition is stored in the walker: rounds
 * move one at a time from a container directly into CBC's native autocannon
 * queue through the public {@link IItemHandler} API
 * ({@code MountedAutocannonContraption#getItemStorage()} slot 1).</p>
 *
 * <p>Autocannons (S5) receive single rounds through CBC's public item-handler
 * queue. Big cannons (S6) have no item-handler inventory: quick-firing
 * breeches are loaded through CBC 5.11.7's
 * {@code CannonMountPoint.bigCannonInsert(ItemStack, boolean, MountedBigCannonContraption, PitchOrientedContraptionEntity)}
 * with its native cooldown and by-product semantics. Sliding, screw and other
 * non-quick-firing breeches are loaded through CBC's public
 * {@code CannonMountPoint.loadProjectile}/{@code loadCartridge} stage routines,
 * which place the projectile in the chamber and then push it one block forward
 * with a positive propellant, exactly matching CBC's hand-loading block data.
 * Big cannons have two independent ghost filters: projectiles and propellant.
 * A configured propellant filter must match the exact item/components
 * of a positive {@link BigCannonPropellantBlock} candidate (a charged big
 * cartridge at the chosen power level, or a powder charge). An empty filter
 * disables propellant loading on pilot-controlled stations. Computer-controlled
 * stations accept the first positive propellant in that case. Quick-firing projectiles and big
 * cartridges keep CBC's native {@code bigCannonInsert}; powder and other
 * direct-only propellants use the validated public {@code loadCartridge} stage.
 * Both paths move at most one item per requested tick. This class never writes
 * cannon block-entity NBT and never keeps a second ammunition store: the
 * projectile or cartridge only leaves the source container in the same
 * transaction that hands it to CBC.</p>
 *
 * <p>CBC's {@code bigCannonInsert} return value is not a pure remainder. When
 * a projectile is pushed into a fired chamber, CBC loads the new projectile
 * and returns the spent cartridge it displaced (simulation returns a copy of
 * that old cartridge too). Such a non-empty return whose item/components
 * differ from the single input is therefore a successful load with a
 * by-product: the by-product is recovered through the containers adjacent to
 * the same supply proxy, or dropped as a normal pickup at the proxy's visible
 * world position when it cannot be stored. Only a non-empty return matching
 * the input's item and components is an unaccepted remainder. After a real
 * station shot the engine also clears the spent big-cartridge block left by
 * CBC through public behavior APIs, recovers that casing immediately, and
 * leaves a transient reload request so the next complete round is chambered
 * even after the fire trigger is released.</p>
 */
public final class CbcOrdnanceSupply {
    /** CBC's {@code AutocannonBreechInterface} queue slot; slot 0 is the output buffer and never touched. */
    public static final int AUTOCANNON_QUEUE_SLOT = 1;
    /** Native autocannon input queue limit: at most this many rounds are supplied per requested tick. */
    public static final int MAX_AUTOCANNON_ROUNDS_PER_TICK = 5;
    /** A cached "no proxy" answer is re-resolved at most this often (server game time). */
    static final long PROXY_MISS_RECHECK_TICKS = 20L;

    private static final int ROUND_NONE = 0;
    private static final int ROUND_DELIVERED = 1;
    private static final int ROUND_REFUSED = -1;
    /** Nothing extracted from this handler. Other adjacent sources can still be tried. */
    private static final int BIG_NOT_LOADED = 0;
    /** Big-cannon transaction result: exactly one input item was accepted by CBC (possibly with a by-product). */
    private static final int BIG_LOADED = 1;
    /** Big-cannon transaction result: a committed extraction could not be completed; stop this tick. */
    private static final int BIG_ABORTED = 2;

    private record CachedProxy(BlockPos pointer, @Nullable BlockPos resolved, long missGameTime) {
    }

    /**
     * Weakly keyed by weapon state (owned by the walker core) so server
     * restarts / discarded cores drop their cache entry automatically. Only
     * the server thread touches it; the synchronized wrapper is defensive.
     */
    private static final Map<WalkerWeaponState, CachedProxy> PROXY_CACHE =
            Collections.synchronizedMap(new WeakHashMap<>());

    private CbcOrdnanceSupply() {
    }

    /**
     * Per-tick cached view of {@link WalkerWeaponSystem#resolveSupplyProxy}.
     * A resolved proxy is reused while {@code state.proxyPos()} is unchanged
     * and the target block entity is still a live, walker-owned weapon proxy;
     * only a changed pointer or an invalid target triggers re-resolution (and
     * therefore a possible fallback plot scan). A "no proxy" answer is cached
     * for a short window so an empty firing path does not scan Sable plots on
     * every tick; it is re-resolved after the window, or immediately after
     * {@link #invalidate(WalkerWeaponState)} / a pointer change.
     */
    @Nullable
    public static BlockPos supplyProxy(@Nullable ServerLevel level, @Nullable WalkerCoreBlockEntity core,
                                       @Nullable WalkerWeaponState state) {
        if (level == null || core == null || state == null) {
            return null;
        }
        BlockPos pointer = state.proxyPos();
        CachedProxy cached = PROXY_CACHE.get(state);
        if (cached != null && Objects.equals(cached.pointer(), pointer)) {
            if (cached.resolved() != null) {
                if (isLiveOwnedProxy(level, core, cached.resolved())) {
                    return cached.resolved();
                }
            } else {
                long now = level.getGameTime();
                long elapsed = now - cached.missGameTime();
                if (elapsed >= 0L && elapsed < PROXY_MISS_RECHECK_TICKS) {
                    return null;
                }
            }
        }
        BlockPos resolved = WalkerWeaponSystem.resolveSupplyProxy(level, core, state);
        // resolveSupplyProxy may have written the fallback proxy back into the
        // state; cache the post-resolution pointer so that write is not treated
        // as a pointer change on the next call.
        PROXY_CACHE.put(state, new CachedProxy(state.proxyPos(), resolved, level.getGameTime()));
        return resolved;
    }

    /** Drops the cached supply-proxy resolution of one weapon state. */
    public static void invalidate(@Nullable WalkerWeaponState state) {
        if (state != null) {
            PROXY_CACHE.remove(state);
        }
    }

    /** Drops every cached supply-proxy resolution. */
    public static void clearCache() {
        PROXY_CACHE.clear();
    }

    /**
     * Whether {@code pos} is still a live weapon proxy block entity on one of
     * this walker's own Sable sub-levels. Mirrors the validation used by
     * {@link WalkerWeaponSystem#resolveSupplyProxy}.
     */
    private static boolean isLiveOwnedProxy(ServerLevel level, WalkerCoreBlockEntity core, BlockPos pos) {
        if (!level.isLoaded(pos)) {
            return false;
        }
        if (!(level.getBlockEntity(pos) instanceof CombatWalkerWeaponProxyBlockEntity proxy) || proxy.isRemoved()) {
            return false;
        }
        return WalkerWeaponSystem.isOwnWalkerBlock(core, level, pos);
    }

    /**
     * Logistics step called by a cannon station only after the safety lock,
     * the fire request and the alignment gate have all passed.
     *
     * @return the number of items actually delivered this tick: rounds queued
     *         into CBC's native autocannon queue, or {@code 0}/{@code 1} for a
     *         big cannon (at most one projectile or propellant per call)
     */
    public static int ensureForShot(@Nullable ServerLevel level, @Nullable WalkerCoreBlockEntity core,
                                    @Nullable WalkerWeaponState state, @Nullable BlockPos mountPos,
                                    @Nullable AbstractMountedCannonContraption cannon,
                                    @Nullable CbcCannonHeadClassifier.Head head) {
        if (level == null || core == null || state == null || mountPos == null || cannon == null || head == null) {
            return 0;
        }
        return switch (head.family()) {
            case AUTOCANNON -> ensureAutocannon(level, core, state, mountPos, cannon);
            case BIG_CANNON -> ensureBigCannon(level, core, state, mountPos, cannon, head);
        };
    }

    /**
     * S5 scope: autocannons only. Tops up CBC's native input queue from the
     * containers adjacent to the current supply proxy. The target handler is
     * consulted before any source is touched, so a full queue, an installed
     * magazine or a target that refuses the round never deducts an item.
     */
    private static int ensureAutocannon(ServerLevel level, WalkerCoreBlockEntity core, WalkerWeaponState state,
                                        BlockPos mountPos, AbstractMountedCannonContraption cannon) {
        if (!(cannon instanceof MountedAutocannonContraption autocannon)) {
            return 0;
        }
        IItemHandler target = autocannon.getItemStorage();
        if (target == null) {
            return 0;
        }
        BlockPos proxyPos = supplyProxy(level, core, state);
        if (proxyPos == null) {
            return 0;
        }
        // Configuration is read live on every call; the filter is a single-item copy.
        ItemStack filter = state.cannonAmmoFilter(mountPos);
        int supplied = 0;
        while (supplied < MAX_AUTOCANNON_ROUNDS_PER_TICK) {
            int outcome = fillOneRound(level, proxyPos, target, filter);
            if (outcome != ROUND_DELIVERED) {
                break;
            }
            supplied++;
        }
        return supplied;
    }

    /**
     * One single-round transaction: simulate target insert, simulate source
     * extract, actually extract one item, then actually insert it into the
     * target. The source is only touched after both simulations succeeded; any
     * item taken from the source that does not end up in the target is put back
     * into its source slot, or dropped at the proxy centre when that fails.
     *
     * @return {@link #ROUND_DELIVERED}, {@link #ROUND_NONE} or {@link #ROUND_REFUSED}
     */
    private static int fillOneRound(ServerLevel level, BlockPos proxyPos, IItemHandler target, ItemStack filter) {
        for (Direction direction : Direction.values()) {
            IItemHandler source;
            try {
                source = WalkerWeaponSystem.itemHandler(level, proxyPos.relative(direction), direction.getOpposite());
            } catch (RuntimeException ex) {
                continue;
            }
            if (source == null) {
                continue;
            }
            int slots;
            try {
                slots = source.getSlots();
            } catch (RuntimeException ex) {
                continue;
            }
            for (int slot = 0; slot < slots; slot++) {
                ItemStack candidate;
                try {
                    candidate = source.getStackInSlot(slot);
                } catch (RuntimeException ex) {
                    continue;
                }
                if (!matchesAutocannonFilter(candidate, filter)) {
                    continue;
                }
                ItemStack one = candidate.copyWithCount(1);
                // 1) Native queue simulation first: a full queue, an occupied magazine
                // or an incompatible target refuses before any source item is taken.
                ItemStack simulatedInsert;
                try {
                    simulatedInsert = target.insertItem(AUTOCANNON_QUEUE_SLOT, one.copy(), true);
                } catch (RuntimeException ex) {
                    return ROUND_REFUSED;
                }
                if (simulatedInsert == null || !simulatedInsert.isEmpty()) {
                    return ROUND_REFUSED;
                }
                // 2) Single-item source extraction simulation.
                ItemStack simulatedExtract;
                try {
                    simulatedExtract = source.extractItem(slot, 1, true);
                } catch (RuntimeException ex) {
                    continue;
                }
                if (simulatedExtract == null || simulatedExtract.isEmpty() || simulatedExtract.getCount() != 1
                        || !ItemStack.isSameItemSameComponents(one, simulatedExtract)) {
                    continue;
                }
                // 3) Commit the source extraction.
                ItemStack extracted;
                try {
                    extracted = source.extractItem(slot, 1, false);
                } catch (RuntimeException ex) {
                    return ROUND_REFUSED;
                }
                if (extracted == null || extracted.isEmpty()) {
                    continue;
                }
                if (extracted.getCount() != 1 || !ItemStack.isSameItemSameComponents(one, extracted)) {
                    // Misbehaving source: never feed an unexpected stack to the target.
                    returnToSourceOrDrop(level, proxyPos, source, slot, extracted);
                    return ROUND_REFUSED;
                }
                // 4) Commit the native queue insertion through the public handler API.
                ItemStack remainder;
                try {
                    remainder = target.insertItem(AUTOCANNON_QUEUE_SLOT, extracted.copy(), false);
                } catch (RuntimeException ex) {
                    returnToSourceOrDrop(level, proxyPos, source, slot, extracted);
                    return ROUND_REFUSED;
                }
                if (remainder == null) {
                    remainder = extracted.copy();
                }
                if (!remainder.isEmpty()) {
                    // Simulation promised success, so this should not happen; an
                    // unstored remainder is never counted as delivered. Put it back
                    // into the source slot, or drop it at the proxy centre.
                    returnToSourceOrDrop(level, proxyPos, source, slot, remainder);
                    return ROUND_REFUSED;
                }
                return ROUND_DELIVERED;
            }
        }
        return ROUND_NONE;
    }

    /**
     * Autocannon filter rule (PLAN 6.4): an empty filter accepts every
     * {@link AutocannonAmmoItem}; a non-empty filter requires the exact item
     * and components of the candidate (its count is ignored).
     */
    static boolean matchesAutocannonFilter(@Nullable ItemStack candidate, @Nullable ItemStack filter) {
        if (candidate == null || candidate.isEmpty() || !(candidate.getItem() instanceof AutocannonAmmoItem)) {
            return false;
        }
        if (filter == null || filter.isEmpty()) {
            return true;
        }
        return ItemStack.isSameItemSameComponents(filter, candidate);
    }

    /**
     * Returns {@code stack} to the exact source slot it came from; anything the
     * source refuses is dropped as an {@link ItemEntity} at the proxy centre so
     * no item can be lost.
     */
    private static void returnToSourceOrDrop(ServerLevel level, BlockPos proxyPos, @Nullable IItemHandler source,
                                             int slot, @Nullable ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return;
        }
        ItemStack remaining = stack.copy();
        if (source != null) {
            try {
                ItemStack left = source.insertItem(slot, remaining.copy(), false);
                if (left != null) {
                    remaining = left.isEmpty() ? ItemStack.EMPTY : left.copy();
                }
            } catch (RuntimeException ex) {
                // Keep the full remainder and drop it at the proxy centre below.
            }
        }
        if (!remaining.isEmpty()) {
            ItemEntity entity = new ItemEntity(level, proxyPos.getX() + 0.5D, proxyPos.getY() + 0.5D,
                    proxyPos.getZ() + 0.5D, remaining.copy());
            entity.setDefaultPickUpDelay();
            level.addFreshEntity(entity);
        }
    }

    /**
     * Big-cannon auto-loading (PLAN 6.4 / S6). Called by the station only
     * after the safety lock, the fire request and the alignment gate passed.
     *
     * <p>Every call re-reads the live mount and pitch-oriented contraption
     * entity. Quick-firing breeches are gated live on CBC's
     * {@code canBeAutomaticallyLoaded()} and keep their native cooldown; a
     * breech that was cooling or open when classified becomes loadable again
     * once CBC reports it ready. Sliding, screw and other non-quick-firing
     * breeches use the direct two-stage CBC block-data loader instead. Both
     * paths take projectiles according to the projectile filter and only take
     * propellant that matches a non-empty propellant filter, from the weapon
     * proxy's adjacent containers.</p>
     *
     * @return {@code 1} when one projectile or one matching positive
     *         propellant was accepted by CBC this tick, otherwise {@code 0}
     */
    private static int ensureBigCannon(ServerLevel level, WalkerCoreBlockEntity core, WalkerWeaponState state,
                                       BlockPos mountPos, AbstractMountedCannonContraption cannon,
                                       CbcCannonHeadClassifier.Head head) {
        if (level.isClientSide || !(cannon instanceof MountedBigCannonContraption big)) {
            return 0;
        }
        if (!(level.getBlockEntity(mountPos) instanceof CbcFireControlMount mount) || !mount.cbw$isRunning()) {
            return 0;
        }
        PitchOrientedContraptionEntity entity = mount.getContraption();
        if (entity == null || !entity.isAlive() || entity.getContraption() != big) {
            return 0;
        }
        BlockPos proxyPos = supplyProxy(level, core, state);
        if (proxyPos == null) {
            return 0;
        }
        // A spent big cartridge left by any earlier shot is cleared and
        // recovered first, so direct-loaded sliding/screw breeches can accept
        // the next projectile even if the original post-shot recovery could
        // not run (for example while no live proxy was available).
        recoverSpentBigCartridge(level, proxyPos, big, entity);
        // Configuration is read live on every call; both filters are single-item copies.
        ItemStack projectileFilter = state.cannonAmmoFilter(mountPos);
        ItemStack propellantFilter = state.cannonPropellantFilter(mountPos);
        return loadBigCannonOnce(level, proxyPos, big, entity, projectileFilter, propellantFilter);
    }

    /**
     * Refreshes CBC's own automatic-loading gate for a mounted big cannon:
     * the block entity at {@code startPos.relative(initialOrientation.getOpposite())}
     * must be a {@link QuickfiringBreechBlockEntity} that currently reports
     * {@link QuickfiringBreechBlockEntity#canBeAutomaticallyLoaded()} (no
     * loading cooldown, not swung open).
     */
    private static boolean bigCannonBreechReady(MountedBigCannonContraption big) {
        BlockPos startPos = big.getStartPos();
        Direction orientation = big.initialOrientation();
        if (startPos == null || orientation == null || big.presentBlockEntities == null) {
            return false;
        }
        BlockEntity breech = big.presentBlockEntities.get(startPos.relative(orientation.getOpposite()));
        return breech instanceof QuickfiringBreechBlockEntity quickfiring && quickfiring.canBeAutomaticallyLoaded();
    }

    /**
     * One big-cannon loading transaction against the six direct neighbours of
     * {@code proxyPos} (fresh handlers, {@link Direction#values()} order, slot
     * order). At most one item is extracted. The chamber contents determine
     * whether to load a filtered projectile or a positive
     * {@link BigCannonPropellantBlock} item matching the explicit propellant
     * filter. Returns {@code 1} when CBC accepted the
     * item (including the native by-product case where a new projectile
     * displaces and hands back the spent cartridge), otherwise {@code 0} with
     * the source untouched. A returned by-product is recovered into the
     * adjacent containers of {@code proxyPos} or dropped at the proxy's
     * visible world position; simulation never stores or drops anything.
     *
     * <p>Transaction-level entry alongside {@link #ensureForShot}: production
     * loading goes through {@link #ensureBigCannon}, which resolves the live
     * mount/entity pair and the supply proxy. Server thread only.</p>
     */
    public static int loadBigCannonOnce(@Nullable ServerLevel level, @Nullable BlockPos proxyPos,
                                        @Nullable MountedBigCannonContraption big,
                                        @Nullable PitchOrientedContraptionEntity entity,
                                        @Nullable ItemStack projectileFilter,
                                        @Nullable ItemStack propellantFilter) {
        if (level == null || proxyPos == null || big == null || entity == null) {
            return 0;
        }
        if (!bigCannonTransactionAllowed(level, big, entity)) {
            return 0;
        }
        return attemptBigCannonLoad(level, proxyPos, big, entity,
                projectileFilter == null ? ItemStack.EMPTY : projectileFilter,
                propellantFilter == null ? ItemStack.EMPTY : propellantFilter, null);
    }

    /**
     * Compatibility overload without a propellant filter. As required by the
     * separate propellant-filter contract, an omitted filter permits projectile
     * loading only and never selects a propellant automatically.
     */
    public static int loadBigCannonOnce(@Nullable ServerLevel level, @Nullable BlockPos proxyPos,
                                        @Nullable MountedBigCannonContraption big,
                                        @Nullable PitchOrientedContraptionEntity entity,
                                        @Nullable ItemStack projectileFilter) {
        return loadBigCannonOnce(level, proxyPos, big, entity, projectileFilter, ItemStack.EMPTY);
    }

    /**
     * Same single-transaction contract as {@link #loadBigCannonOnce} but over
     * one caller-supplied source handler (slot order). Exposed for focused
     * GameTests that need a controlled or misbehaving source to exercise the
     * rollback path; production loading always enumerates the proxy's direct
     * neighbours through {@link #loadBigCannonOnce}.
     */
    public static int loadBigCannonFromSourceOnce(@Nullable ServerLevel level, @Nullable BlockPos proxyPos,
                                                  @Nullable MountedBigCannonContraption big,
                                                  @Nullable PitchOrientedContraptionEntity entity,
                                                  @Nullable ItemStack projectileFilter,
                                                  @Nullable ItemStack propellantFilter,
                                                  @Nullable IItemHandler source) {
        if (level == null || proxyPos == null || big == null || entity == null || source == null) {
            return 0;
        }
        if (!bigCannonTransactionAllowed(level, big, entity)) {
            return 0;
        }
        return attemptBigCannonLoad(level, proxyPos, big, entity,
                projectileFilter == null ? ItemStack.EMPTY : projectileFilter,
                propellantFilter == null ? ItemStack.EMPTY : propellantFilter, source);
    }

    /** Compatibility overload without a propellant filter: projectile loading only. */
    public static int loadBigCannonFromSourceOnce(@Nullable ServerLevel level, @Nullable BlockPos proxyPos,
                                                  @Nullable MountedBigCannonContraption big,
                                                  @Nullable PitchOrientedContraptionEntity entity,
                                                  @Nullable ItemStack projectileFilter,
                                                  @Nullable IItemHandler source) {
        return loadBigCannonFromSourceOnce(level, proxyPos, big, entity, projectileFilter, ItemStack.EMPTY, source);
    }

    /** Server thread, live entity/contraption pairing and live quick-firing gate shared by both entry points. */
    private static boolean bigCannonTransactionAllowed(ServerLevel level, MountedBigCannonContraption big,
                                                       PitchOrientedContraptionEntity entity) {
        if (level.isClientSide) {
            return false;
        }
        MinecraftServer server = level.getServer();
        if (server == null || !server.isSameThread()) {
            return false;
        }
        if (!entity.isAlive() || entity.getContraption() != big) {
            return false;
        }
        // Only quick-firing breeches have a transient native gate. All other
        // assembled big cannons are loaded in proxy-controlled stages below.
        return !bigCannonUsesNativeQuickfiring(big) || bigCannonBreechReady(big);
    }

    /**
     * Whether the live contraption's breech is a CBC quick-firing breech. Such
     * mounts must keep using the native insertion path so CBC's loading
     * cooldown, chamber ordering and displaced-cartridge by-product stay
     * authoritative. Any other breech kind uses the direct two-stage loader.
     */
    private static boolean bigCannonUsesNativeQuickfiring(MountedBigCannonContraption big) {
        BlockPos startPos = big.getStartPos();
        Direction orientation = big.initialOrientation();
        if (startPos == null || orientation == null) {
            return false;
        }
        BlockPos breechPos = startPos.relative(orientation.getOpposite());
        if (big.presentBlockEntities.get(breechPos) instanceof QuickfiringBreechBlockEntity) {
            return true;
        }
        StructureTemplate.StructureBlockInfo info = big.getBlocks().get(breechPos);
        return info != null && info.state().getBlock() instanceof QuickfiringBreechBlock;
    }

    /** Autonomous mounts only accept HE shells fitted with the guidance fuze. */
    public static boolean isGuidedShell(ItemStack stack) {
        return !stack.isEmpty() && Block.byItem(stack.getItem()) instanceof HEShellBlock
                && FuzedProjectileBlock.getFuzeFromItemStack(stack).getItem() instanceof GuidanceFuzeItem;
    }

    /** Standalone mounts draw one round or one loading stage from their own proxy's neighbours. */
    static void supplyAutonomous(ServerLevel level, BlockPos proxyPos, AbstractMountedCannonContraption cannon,
                                 PitchOrientedContraptionEntity entity, ItemStack ammoFilter, ItemStack propellantFilter) {
        if (cannon instanceof MountedAutocannonContraption auto) {
            IItemHandler target = auto.getItemStorage();
            if (target != null) fillOneRound(level, proxyPos, target, ammoFilter);
            return;
        }
        if (!(cannon instanceof MountedBigCannonContraption big) || !bigCannonTransactionAllowed(level, big, entity)
                || bigCannonRoundLoaded(big)) return;
        recoverSpentBigCartridge(level, proxyPos, big, entity);
        boolean cartridge = awaitingPropellant(big);
        if (cartridge && !hasGuidedShell(big)) return;
        // Empty filters retain the computer's original automatic choice. Never relax the round-type checks.
        Predicate<ItemStack> filter;
        if (cartridge) {
            filter = propellantFilter.isEmpty() ? CbcOrdnanceSupply::isPositiveBigCannonPropellant
                    : stack -> matchesBigCannonPropellantFilter(stack, propellantFilter);
        } else {
            filter = stack -> matchesBigCannonProjectileFilter(stack, ammoFilter) && isGuidedShell(stack);
        }
        attemptBigCannonItem(level, proxyPos, big, entity, filter, null, cartridge);
    }

    private static int attemptBigCannonLoad(ServerLevel level, BlockPos proxyPos, MountedBigCannonContraption big,
                                            PitchOrientedContraptionEntity entity, ItemStack projectileFilter,
                                            ItemStack propellantFilter,
                                            @Nullable IItemHandler singleSource) {
        // The first stage seats a projectile at startPos. Only the propellant
        // stage moves that projectile forward and takes its place in the chamber.
        boolean cartridge = awaitingPropellant(big);
        if (cartridge && propellantFilter.isEmpty()) return 0;
        Predicate<ItemStack> filter = cartridge
                ? stack -> matchesBigCannonPropellantFilter(stack, propellantFilter)
                : stack -> matchesBigCannonProjectileFilter(stack, projectileFilter);
        return attemptBigCannonItem(level, proxyPos, big, entity, filter, singleSource, cartridge) == BIG_LOADED ? 1 : 0;
    }

    /** Looks for the first eligible item of the current loading stage. */
    private static int attemptBigCannonItem(ServerLevel level, BlockPos proxyPos, MountedBigCannonContraption big,
                                            PitchOrientedContraptionEntity entity, Predicate<ItemStack> filter,
                                            @Nullable IItemHandler singleSource, boolean cartridge) {
        if (singleSource != null) {
            return attemptBigCannonItemFromHandler(level, proxyPos, big, entity, filter, singleSource, cartridge);
        }
        for (Direction direction : Direction.values()) {
            IItemHandler source;
            try {
                source = WalkerWeaponSystem.itemHandler(level, proxyPos.relative(direction), direction.getOpposite());
            } catch (RuntimeException ex) {
                continue;
            }
            if (source == null) {
                continue;
            }
            int outcome = attemptBigCannonItemFromHandler(level, proxyPos, big, entity, filter, source, cartridge);
            if (outcome != BIG_NOT_LOADED) {
                return outcome;
            }
        }
        return BIG_NOT_LOADED;
    }

    /**
     * Single-stage, single-item transaction. CBC 5.11.7's return value is
     * classified against the single input item ({@code one}):
     * <ul>
     *   <li><b>empty</b>: accepted, no by-product;</li>
     *   <li><b>non-empty with the same item and components as the input</b>:
     *       not accepted (the input would be / was handed back);</li>
     *   <li><b>non-empty with a different item or components</b>: accepted,
     *       and the returned stack is a displaced by-product (for example the
     *       spent cartridge pushed out by a new projectile).</li>
     * </ul>
     * <ol>
     *   <li>{@code CannonMountPoint.bigCannonInsert(one.copy(), true, ...)}:
     *       an unaccepted return skips this candidate before touching the
     *       source; a simulated by-product is only inspected, never stored or
     *       spawned;</li>
     *   <li>simulate extracting one item from the source slot;</li>
     *   <li>actually extract exactly that one item;</li>
     *   <li>{@code CannonMountPoint.bigCannonInsert(extracted, false, ...)}:
     *       empty or a different by-product counts as loaded; an exception,
     *       {@code null} or a same-components non-empty return is a failure
     *       whose returned stack goes back to the source slot or is dropped at
     *       the proxy centre. A genuine by-product goes through
     *       {@link #recoverBigCannonByproduct} instead.</li>
     * </ol>
     * Any source item that CBC did not accept is returned to its source slot or
     * dropped as a normal item entity; nothing is ever duplicated or silently voided.
     */
    private static int attemptBigCannonItemFromHandler(ServerLevel level, BlockPos proxyPos,
                                                       MountedBigCannonContraption big,
                                                       PitchOrientedContraptionEntity entity,
                                                       Predicate<ItemStack> filter,
                                                       IItemHandler source, boolean cartridge) {
        int slots;
        try {
            slots = source.getSlots();
        } catch (RuntimeException ex) {
            return BIG_NOT_LOADED;
        }
        boolean nativeQuickfiring = bigCannonUsesNativeQuickfiring(big);
        for (int slot = 0; slot < slots; slot++) {
            ItemStack candidate;
            try {
                candidate = source.getStackInSlot(slot);
            } catch (RuntimeException ex) {
                continue;
            }
            if (candidate == null || candidate.isEmpty()) {
                continue;
            }
            boolean eligible;
            try {
                eligible = filter.test(candidate);
            } catch (RuntimeException ex) {
                continue;
            }
            if (!eligible) {
                continue;
            }
            ItemStack one = candidate.copyWithCount(1);
            // Quick-firing breeches keep CBC's native insertion path for
            // projectiles and big cartridges. Other propellants (powder
            // charges and addon propellants) have no native bigCannonInsert
            // branch, so they use the same validated loadCartridge stage as
            // non-quick-firing breeches while still respecting CBC's gate.
            boolean nativeCandidate = nativeQuickfiring
                    && (!cartridge || Block.byItem(one.getItem()) instanceof BigCartridgeBlock);
            // 1) Target acceptance first, before any source item is touched.
            // Quick-firing breeches ask CBC's native simulation (cooling/open
            // gates, occupied chamber, displaced by-product). Other breeches
            // validate CBC's two hand-loading stages directly on the live
            // chamber and forward block.
            boolean accepted;
            try {
                if (nativeCandidate) {
                    ItemStack simulated = CannonMountPoint.bigCannonInsert(one.copy(), true, big, entity);
                    accepted = bigCannonInsertAccepted(simulated, one);
                } else {
                    accepted = directBigCannonCanLoad(big, entity, one, cartridge);
                }
            } catch (RuntimeException ex) {
                continue;
            }
            if (!accepted) {
                continue;
            }
            // 2) Single-item source extraction simulation.
            ItemStack simulatedExtract;
            try {
                simulatedExtract = source.extractItem(slot, 1, true);
            } catch (RuntimeException ex) {
                continue;
            }
            if (simulatedExtract == null || simulatedExtract.isEmpty() || simulatedExtract.getCount() != 1
                    || !ItemStack.isSameItemSameComponents(one, simulatedExtract)) {
                continue;
            }
            // 3) Commit exactly one item out of the source.
            ItemStack extracted;
            try {
                extracted = source.extractItem(slot, 1, false);
            } catch (RuntimeException ex) {
                return BIG_ABORTED;
            }
            if (extracted == null || extracted.isEmpty()) {
                // Simulation promised one item and the actual extraction produced
                // none: stop this tick instead of guessing at the source state.
                return BIG_ABORTED;
            }
            if (extracted.getCount() != 1 || !ItemStack.isSameItemSameComponents(one, extracted)) {
                // Misbehaving source: never hand an unexpected stack to the cannon.
                returnToSourceOrDrop(level, proxyPos, source, slot, extracted);
                return BIG_ABORTED;
            }
            if (!nativeCandidate) {
                // 4a) Non-quick-firing breech: use CBC's public hand-loading
                // stage routines. Projectile stage fills the empty chamber;
                // cartridge stage pushes that projectile forward by one block
                // and seats the cartridge behind it, matching manual loading.
                try {
                    if (!directBigCannonLoad(big, entity, extracted, cartridge)) {
                        returnToSourceOrDrop(level, proxyPos, source, slot, extracted);
                        return BIG_ABORTED;
                    }
                    return BIG_LOADED;
                } catch (RuntimeException ex) {
                    returnToSourceOrDrop(level, proxyPos, source, slot, extracted);
                    return BIG_ABORTED;
                }
            }
            // 4b) Commit through CBC's native quick-firing entry point.
            // `extracted` is passed as-is so any in-place mutation CBC performed
            // before throwing is what gets rolled back. The return is not a pure
            // remainder: empty means plain success, the same item+components is
            // a refusal of our input, and a different stack is a by-product CBC
            // pushed out (old casing).
            ItemStack remainder;
            try {
                remainder = CannonMountPoint.bigCannonInsert(extracted, false, big, entity);
            } catch (RuntimeException ex) {
                returnToSourceOrDrop(level, proxyPos, source, slot, extracted);
                return BIG_ABORTED;
            }
            if (remainder == null) {
                // No confirmed consumption: keep the item instead of losing it.
                returnToSourceOrDrop(level, proxyPos, source, slot, extracted);
                return BIG_ABORTED;
            }
            if (remainder.isEmpty()) {
                return BIG_LOADED;
            }
            if (ItemStack.isSameItemSameComponents(remainder, extracted)) {
                // Same item and components as the single extracted input: CBC
                // refused it and handed the input back. Roll it back to the
                // source slot, or drop it at the proxy centre when refused there.
                returnToSourceOrDrop(level, proxyPos, source, slot, remainder);
                return BIG_ABORTED;
            }
            // Non-empty with different item/components: CBC consumed our input
            // and returned a displaced by-product (e.g. the old spent cartridge
            // pushed out by a new projectile). Recover the by-product through the
            // supply proxy's adjacent containers, dropping any leftover at a
            // world-visible position. It is never returned to the input slot.
            try {
                recoverBigCannonByproduct(level, proxyPos, entity, remainder);
            } catch (RuntimeException ex) {
                // By-product recovery is best-effort and must never fail the committed load
                // or tear down the station tick.
            }
            return BIG_LOADED;
        }
        return BIG_NOT_LOADED;
    }

    /**
     * Target-side validation for CBC's public two-stage hand-loading routines
     * on non-quick-firing big cannons. Stage one requires an empty chamber
     * ({@code startPos}) and an empty forward cannon block able to receive the
     * projectile next tick. Stage two requires the projectile already seated in
     * the chamber and an empty forward block that can receive it when the
     * cartridge pushes it forward. The munition's own CBC hand-loading state is
     * validated against the cannon axis, so wrong-axis or non-munition items
     * are refused before the source container is touched.
     */
    private static boolean directBigCannonCanLoad(MountedBigCannonContraption big,
                                                  PitchOrientedContraptionEntity entity,
                                                  ItemStack one, boolean cartridge) {
        BlockPos startPos = big.getStartPos();
        Direction direction = big.initialOrientation();
        if (startPos == null || direction == null || one.isEmpty()) {
            return false;
        }
        BlockEntity startBe = big.presentBlockEntities.get(startPos);
        BlockEntity forwardBe = big.presentBlockEntities.get(startPos.relative(direction));
        if (!(startBe instanceof IBigCannonBlockEntity start)
                || !(forwardBe instanceof IBigCannonBlockEntity forward)
                || !(startBe.getBlockState().getBlock() instanceof BigCannonBlock cannonBlock)
                || !(Block.byItem(one.getItem()) instanceof BigCannonMunitionBlock munition)) {
            return false;
        }
        Axis axis = cannonBlock.getFacing(startBe.getBlockState()).getAxis();
        StructureTemplate.StructureBlockInfo loadInfo;
        try {
            loadInfo = munition.getHandloadingInfo(one, startPos, direction, entity.level().registryAccess());
        } catch (RuntimeException ex) {
            return false;
        }
        if (loadInfo == null || loadInfo.state().isAir()
                || !IBigCannonBlockEntity.isValidMunitionState(axis, loadInfo)) {
            return false;
        }
        StructureTemplate.StructureBlockInfo seated = start.cannonBehavior().block();
        if (cartridge) {
            return seated.state().getBlock() instanceof ProjectileBlock<?>
                    && forward.cannonBehavior().canLoadBlock(seated);
        }
        return seated.state().isAir() && start.cannonBehavior().canLoadBlock(loadInfo)
                && forward.cannonBehavior().canLoadBlock(loadInfo);
    }

    /**
     * Commits one validated stage through CBC's public loading routines. These
     * are the same routines CBC uses for hand-loaded big cannons: they update
     * the chamber/forward block behaviors and synchronize the changed
     * structure blocks to clients. No NBT is written directly here.
     */
    private static boolean directBigCannonLoad(MountedBigCannonContraption big,
                                               PitchOrientedContraptionEntity entity,
                                               ItemStack one, boolean cartridge) {
        if (!directBigCannonCanLoad(big, entity, one, cartridge)
                || !(Block.byItem(one.getItem()) instanceof BigCannonMunitionBlock munition)) {
            return false;
        }
        if (cartridge) {
            CannonMountPoint.loadCartridge(one, munition, entity, big);
        } else {
            CannonMountPoint.loadProjectile(one, munition, entity, big);
        }
        return true;
    }

    /**
     * Acceptance rule for CBC 5.11.7's {@code bigCannonInsert} return value.
     * Empty is plain acceptance. A non-empty stack with the same item and
     * components as the single input is the unaccepted input itself. Any other
     * non-empty stack is a by-product handed back on a successful load (the
     * spent cartridge displaced by a new projectile). {@code null} is never
     * treated as accepted.
     */
    public static boolean bigCannonInsertAccepted(@Nullable ItemStack returned, ItemStack input) {
        if (returned == null) {
            return false;
        }
        return returned.isEmpty() || !ItemStack.isSameItemSameComponents(returned, input);
    }

    /**
     * Recovers a by-product returned by a real (never simulated) big-cannon
     * insertion. It is first offered to the containers adjacent to
     * {@code proxyPos} in the same direction/slot order as autocannon shell
     * recovery. Whatever those containers refuse (no container, full, or a
     * throwing handler) is spawned as a normal pickup-delayed
     * {@link ItemEntity} at a world-visible position: the Sable logical pose
     * of the supply proxy, else of the cannon contraption entity, else the
     * plain level centre of {@code proxyPos}. The stored/dropped items are
     * always deducted from the stack handed to the drop, so nothing is
     * duplicated or voided.
     */
    private static void recoverBigCannonByproduct(ServerLevel level, BlockPos proxyPos,
                                                  @Nullable PitchOrientedContraptionEntity entity,
                                                  ItemStack byproduct) {
        if (byproduct == null || byproduct.isEmpty()) {
            return;
        }
        ItemStack remaining;
        try {
            remaining = CbcShellRecovery.depositAt(level, proxyPos, byproduct);
        } catch (RuntimeException ex) {
            remaining = byproduct.copy();
        }
        if (remaining == null) {
            remaining = byproduct.copy();
        }
        if (remaining.isEmpty()) {
            return;
        }
        try {
            Vec3 dropPos = bigCannonByproductDropPosition(level, proxyPos, entity);
            ItemEntity drop = new ItemEntity(level, dropPos.x, dropPos.y, dropPos.z, remaining.copy());
            drop.setDefaultPickUpDelay();
            level.addFreshEntity(drop);
        } catch (RuntimeException ex) {
            // Never let a failed drop tear down the station tick.
        }
    }

    /**
     * World-space drop position for a by-product. Sable sub-levels keep their
     * blocks in plot coordinates, so raw block coordinates could be outside
     * the visible world when the walker is moving; the logical pose maps the
     * proxy (preferred) or the cannon contraption entity into world space.
     */
    private static Vec3 bigCannonByproductDropPosition(ServerLevel level, BlockPos proxyPos,
                                                       @Nullable PitchOrientedContraptionEntity entity) {
        try {
            SubLevel proxySubLevel = Sable.HELPER.getContaining(level, proxyPos);
            if (proxySubLevel != null) {
                return proxySubLevel.logicalPose().transformPosition(Vec3.atCenterOf(proxyPos));
            }
        } catch (RuntimeException ex) {
            // Fall through to the cannon entity / plain level position below.
        }
        if (entity != null) {
            try {
                SubLevel cannonSubLevel = Sable.HELPER.getContaining(entity);
                if (cannonSubLevel != null) {
                    return cannonSubLevel.logicalPose().transformPosition(entity.position());
                }
            } catch (RuntimeException ex) {
                // Fall through to the plain level position below.
            }
        }
        return Vec3.atCenterOf(proxyPos);
    }

    /**
     * Big-cannon projectile filter rule (PLAN 6.4): only items whose block is a
     * {@link ProjectileBlock} are candidates; an empty filter accepts every
     * such projectile, a non-empty filter requires the exact item and
     * components of the candidate (count is ignored). Cartridges are never
     * selected through this rule.
     */
    public static boolean matchesBigCannonProjectileFilter(@Nullable ItemStack candidate, @Nullable ItemStack filter) {
        if (candidate == null || candidate.isEmpty()) {
            return false;
        }
        if (!(Block.byItem(candidate.getItem()) instanceof ProjectileBlock)) {
            return false;
        }
        if (filter == null || filter.isEmpty()) {
            return true;
        }
        return ItemStack.isSameItemSameComponents(filter, candidate);
    }

    /**
     * Cartridge rule: the item's block must be a {@link BigCartridgeBlock} and
     * the stack must carry a positive propellant power (spent/empty cartridges
     * and plain cartridges without stored power are refused). The projectile
     * filter is intentionally not consulted.
     */
    public static boolean isPositiveBigCartridge(@Nullable ItemStack candidate) {
        if (candidate == null || candidate.isEmpty()) {
            return false;
        }
        return Block.byItem(candidate.getItem()) instanceof BigCartridgeBlock
                && BigCartridgeBlockItem.getPower(candidate) > 0;
    }

    /**
     * Propellant candidate rule: the item's block must implement CBC's
     * {@link BigCannonPropellantBlock} and report a positive, finite charge
     * power for the stack. This accepts filled big cartridges of every power
     * level and loaded powder charges, while empty cartridges, empty powder
     * bags, projectiles and unrelated items are refused.
     */
    public static boolean isPositiveBigCannonPropellant(@Nullable ItemStack candidate) {
        if (candidate == null || candidate.isEmpty()) {
            return false;
        }
        Block block = Block.byItem(candidate.getItem());
        if (!(block instanceof BigCannonPropellantBlock propellant)) {
            return false;
        }
        try {
            float power = propellant.getChargePower(candidate);
            return Float.isFinite(power) && power > 0.0F;
        } catch (RuntimeException ex) {
            return false;
        }
    }

    /**
     * Big-cannon propellant filter: the filter must be non-empty and itself a
     * positive propellant, and the candidate must have the exact same item and
     * components (stack count is ignored). Different big-cartridge charge
     * levels are therefore distinct filter choices. An empty filter never
     * matches: it explicitly disables automatic propellant loading.
     */
    public static boolean matchesBigCannonPropellantFilter(@Nullable ItemStack candidate,
                                                          @Nullable ItemStack filter) {
        if (filter == null || filter.isEmpty() || !isPositiveBigCannonPropellant(filter)) {
            return false;
        }
        return isPositiveBigCannonPropellant(candidate)
                && ItemStack.isSameItemSameComponents(filter, candidate);
    }

    static boolean awaitingPropellant(MountedBigCannonContraption big) {
        var seated = seatedBlock(big);
        return seated != null && seated.state().getBlock() instanceof ProjectileBlock<?>;
    }

    /**
     * Whether CBC's chamber currently contains a loaded, positive-power
     * propellant behind the projectile. Spent cartridges (power zero) and an
     * empty chamber both return false.
     */
    public static boolean bigCannonRoundLoaded(MountedBigCannonContraption big) {
        StructureTemplate.StructureBlockInfo info = seatedBlock(big);
        if (info == null || info.state().isAir()) {
            return false;
        }
        if (!(info.state().getBlock() instanceof BigCannonPropellantBlock propellant)) {
            return false;
        }
        try {
            float power = propellant.getChargePower(info);
            return Float.isFinite(power) && power > 0.0F;
        } catch (RuntimeException ex) {
            return false;
        }
    }

    /**
     * Extracts CBC's native spent big-cartridge casing from the chamber after
     * a real shot and recovers it through the supply proxy's direct
     * neighbours, falling back to a normal visible pickup at the proxy.
     *
     * <p>CBC's {@link BigCartridgeBlock#consumePropellant} leaves
     * {@code big_cartridge[filled=false]} with power zero seated in the
     * chamber. Quick-firing breeches normally hand that casing back only when
     * the next projectile displaces it; direct-loaded breeches would keep it
     * seated and refuse the next projectile. The engine therefore asks CBC
     * for the extracted item, clears the chamber through the public
     * {@link BigCannonBehavior#removeBlock()} API, synchronizes the changed
     * block data and deposits the casing. Nothing is extracted unless a live
     * proxy is available and the seated block really is a zero-power
     * {@link BigCartridgeBlock}.</p>
     *
     * @return true when a spent cartridge was removed and handed to recovery
     */
    public static boolean recoverSpentBigCartridge(@Nullable ServerLevel level, @Nullable BlockPos proxyPos,
                                                  @Nullable MountedBigCannonContraption big,
                                                  @Nullable PitchOrientedContraptionEntity entity) {
        if (level == null || proxyPos == null || big == null || entity == null || level.isClientSide) {
            return false;
        }
        BlockPos startPos = big.getStartPos();
        if (startPos == null || !(big.presentBlockEntities.get(startPos) instanceof IBigCannonBlockEntity start)
                || !(start.cannonBehavior() instanceof BigCannonBehavior behavior)) {
            return false;
        }
        StructureTemplate.StructureBlockInfo seated = behavior.block();
        if (seated == null || !(seated.state().getBlock() instanceof BigCartridgeBlock cartridge)
                || BigCartridgeBlock.getPowerFromData(seated) > 0.0F) {
            return false;
        }
        ItemStack spent;
        try {
            spent = cartridge.getExtractedItem(seated, level.registryAccess());
        } catch (RuntimeException ex) {
            return false;
        }
        if (spent == null || spent.isEmpty() || !spent.is(cartridge.asItem())) {
            return false;
        }
        behavior.removeBlock();
        try {
            BlockEntity startBe = big.presentBlockEntities.get(startPos);
            StructureTemplate.StructureBlockInfo template = big.getBlocks().get(startPos);
            if (startBe != null && template != null) {
                BigCannonBlock.writeAndSyncSingleBlockData(startBe, template, entity, big);
            }
        } catch (RuntimeException ex) {
            // The chamber is already cleared in CBC's authoritative behavior;
            // still recover the casing rather than losing the extracted item.
        }
        try {
            recoverBigCannonByproduct(level, proxyPos, entity, spent);
        } catch (RuntimeException ex) {
            // Best-effort transport to the visible world; the casing is never
            // counted as loaded propellant.
        }
        return true;
    }

    @Nullable
    private static StructureTemplate.StructureBlockInfo seatedBlock(MountedBigCannonContraption big) {
        BlockPos startPos = big.getStartPos();
        if (startPos == null || !(big.presentBlockEntities.get(startPos) instanceof IBigCannonBlockEntity start)
                || !(start.cannonBehavior() instanceof BigCannonBehavior behavior)) {
            return null;
        }
        return behavior.block();
    }

    /** Read the live bore, including manually loaded rounds with multiple propellant blocks. */
    @Nullable
    private static StructureTemplate.StructureBlockInfo projectileInBore(MountedBigCannonContraption big) {
        BlockPos pos = big.getStartPos();
        Direction direction = big.initialOrientation();
        if (pos == null || direction == null) return null;
        while (big.presentBlockEntities.get(pos) instanceof IBigCannonBlockEntity segment) {
            var block = segment.cannonBehavior().block();
            if (block.state().getBlock() instanceof ProjectileBlock<?>) return block;
            pos = pos.relative(direction);
        }
        return null;
    }

    static MissileReadiness missileReadiness(MountedBigCannonContraption big, ItemStack filter) {
        var start = big.getStartPos();
        var direction = big.initialOrientation();
        // CBC needs consecutive positions for the propellant and the HE projectile.
        if (start == null || direction == null || big.presentBlockEntities == null
                || !(big.presentBlockEntities.get(start) instanceof IBigCannonBlockEntity)
                || !(big.presentBlockEntities.get(start.relative(direction)) instanceof IBigCannonBlockEntity)) {
            return MissileReadiness.UNSUPPORTED;
        }
        var shell = projectileInBore(big);
        if (shell != null) {
            if (!(shell.state().getBlock() instanceof HEShellBlock)) return MissileReadiness.UNSUPPORTED;
            if (!bigCannonRoundLoaded(big)) return MissileReadiness.EMPTY;
            return guided(shell) ? MissileReadiness.GUIDED : MissileReadiness.LOADED;
        }
        return filter.isEmpty() || Block.byItem(filter.getItem()) instanceof HEShellBlock
                ? MissileReadiness.EMPTY : MissileReadiness.UNSUPPORTED;
    }

    static boolean hasGuidedShell(MountedBigCannonContraption big) {
        var shell = projectileInBore(big);
        return shell != null && shell.state().getBlock() instanceof HEShellBlock && guided(shell);
    }

    private static boolean guided(StructureTemplate.StructureBlockInfo shell) {
        // CBC stores the serialized stack in Fuze. Avoid decoding item components every aiming tick.
        if (shell.nbt() == null || !shell.nbt().contains("Fuze")) return false;
        ResourceLocation id = ResourceLocation.tryParse(shell.nbt().getCompound("Fuze").getString("id"));
        return id != null && BuiltInRegistries.ITEM.get(id) instanceof GuidanceFuzeItem;
    }
}
