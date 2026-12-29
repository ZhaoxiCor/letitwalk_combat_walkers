package com.combatwalkers.content;

import com.combatwalkers.firecontrol.sensor.RadarMode;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Persistent per-hand and per-mounted-weapon configuration stored on the
 * walker core. Hand entries are keyed by the hand block's plot position;
 * mounted weapon entries are keyed by the mounted weapon block's plot position.
 *
 * Each hand has one gripped weapon, one ammo mark item (ghost marker) and an
 * internal ammo buffer. Each mounted weapon has one ammo mark and an internal
 * ammo buffer.
 */
public final class WalkerWeaponState {
    private static final String TAG_HANDS = "Hands";
    private static final String TAG_MOUNTED = "Mounted";
    private static final String TAG_CANNONS = "Cannons";
    private static final String TAG_ASSIGNMENT = "Assignment";
    private static final String TAG_AIM_SOURCE = "AimSource";
    private static final String TAG_PROXY_POS = "ProxyPos";
    private static final String TAG_POS = "Pos";
    private static final String TAG_WEAPON = "Weapon";
    private static final String TAG_AMMO_FILTER = "AmmoFilter";
    private static final String TAG_PROPELLANT_FILTER = "PropellantFilter";
    private static final String TAG_AMMO = "Ammo";
    private static final String TAG_MAGAZINE = "Magazine";
    private static final String TAG_MAGAZINE_ROUND = "MagazineRound";
    private static final String TAG_FIRE_COOLDOWN = "FireCooldown";
    private static final String TAG_RELOAD_TICKS = "ReloadTicks";
    private static final String TAG_RADAR_MODE = "RadarMode";
    private static final String TAG_MINER_FILTERS = "MinerFilters";
    private static final String TAG_MINER_SLOT = "Slot";
    private static final String TAG_MINER_ITEMS = "Filters";
    private static final String TAG_MINER_INDEX = "Index";
    private static final String TAG_MINER_ITEM = "Item";

    private final Map<BlockPos, HandEntry> hands = new LinkedHashMap<>();
    private final Map<BlockPos, MountedEntry> mounted = new LinkedHashMap<>();
    private final Map<BlockPos, CannonEntry> cannons = new LinkedHashMap<>();
    private final Map<WalkerEquipmentSlot, List<ItemStack>> minerFilters =
            new EnumMap<>(WalkerEquipmentSlot.class);
    @Nullable
    private BlockPos proxyPos;
    private RadarMode radarMode = RadarMode.DEFAULT_MODE;
    private long cannonConfigRevision;
    private long minerConfigRevision;

    /**
     * Result of replacing a hand weapon or ammo mark. Whenever live rounds
     * leave the magazine/buffer they are returned here as the exact stacks that
     * were stored, so callers can deliver every round to the player, an
     * adjacent container or a pickup entity. No mutation path silently voids
     * loaded ammunition.
     */
    public record HandMutation(boolean changed, List<ItemStack> ejected) {
        public HandMutation {
            ejected = ejected == null ? List.of() : List.copyOf(ejected);
        }

        public boolean hasEjected() {
            return !ejected.isEmpty();
        }
    }

    private static final HandMutation UNCHANGED = new HandMutation(false, List.of());

    public static final class HandEntry {
        private final BlockPos pos;
        private ItemStack weapon = ItemStack.EMPTY;
        private ItemStack ammoFilter = ItemStack.EMPTY;
        private ItemStack ammoBuffer = ItemStack.EMPTY;
        private int magazine;
        /** Actual round type held by the magazine counter (count one). */
        private ItemStack magazineRound = ItemStack.EMPTY;
        private int fireCooldown;
        private int reloadTicks;
        private final WeaponDispersionState dispersionState = new WeaponDispersionState();

        private HandEntry(BlockPos pos) {
            this.pos = pos;
        }

        public BlockPos pos() {
            return pos;
        }

        public ItemStack weapon() {
            return weapon.copy();
        }

        public ItemStack ammoFilter() {
            return ammoFilter.copy();
        }

        public ItemStack ammoBuffer() {
            return ammoBuffer.copy();
        }

        public int magazine() {
            return magazine;
        }

        /** Copy (count one) of the real round type currently loaded in the magazine. */
        public ItemStack magazineRound() {
            return magazineRound.copy();
        }

        public int fireCooldown() {
            return fireCooldown;
        }

        public int reloadTicks() {
            return reloadTicks;
        }

        public WeaponDispersionState dispersionState() {
            return dispersionState;
        }

        public void setMagazine(int value) {
            int next = Math.max(0, value);
            if (next == 0) {
                magazine = 0;
                magazineRound = ItemStack.EMPTY;
                return;
            }
            if (magazineRound.isEmpty()) {
                ItemStack known = !ammoBuffer.isEmpty() ? ammoBuffer : ammoFilter;
                if (!known.isEmpty()) {
                    magazineRound = known.copyWithCount(1);
                }
            }
            magazine = next;
        }

        /**
         * Sets a non-zero magazine count together with the actual round stack
         * that was consumed into it. The count is stored separately; the round
         * type is kept (count one) so unloading can return the exact item and
         * components even when the buffer itself is empty.
         */
        public void setMagazine(ItemStack round, int value) {
            int next = Math.max(0, value);
            ItemStack type = single(round);
            if (next > 0 && !type.isEmpty()) {
                magazineRound = type;
            }
            setMagazine(next);
        }

        public void setFireCooldown(int value) {
            fireCooldown = Math.max(0, value);
        }

        public void setReloadTicks(int value) {
            reloadTicks = Math.max(0, value);
        }

        boolean setWeapon(ItemStack stack) {
            ItemStack next = single(stack);
            if (matchesWeapon(next)) {
                return false;
            }
            if (hasLiveRounds()) {
                throw new IllegalStateException(
                        "Replacing a hand weapon with live rounds requires replaceWeapon() so ejected ammunition can be returned");
            }
            return replaceWeapon(next).changed();
        }

        /**
         * Returns every live magazine/buffer stack without mutating this entry.
         * The magazine's item type comes from the real loaded round recorded at
         * reload time, with legacy-save inference from the mark/buffer.
         */
        List<ItemStack> liveRounds() {
            List<ItemStack> rounds = new ArrayList<>();
            if (magazine > 0) {
                ItemStack type = !magazineRound.isEmpty() ? magazineRound
                        : !ammoBuffer.isEmpty() ? ammoBuffer : ammoFilter;
                if (type.isEmpty()) {
                    throw new IllegalStateException(
                            "Cannot refund a live magazine whose stored round type is unknown");
                }
                int remaining = magazine;
                int perStack = Math.max(1, type.getMaxStackSize());
                while (remaining > 0) {
                    int count = Math.min(remaining, perStack);
                    rounds.add(type.copyWithCount(count));
                    remaining -= count;
                }
            }
            if (!ammoBuffer.isEmpty()) {
                rounds.add(ammoBuffer.copy());
            }
            return rounds;
        }

        boolean hasLiveRounds() {
            return magazine > 0 || !ammoBuffer.isEmpty();
        }

        HandMutation replaceWeapon(ItemStack stack) {
            ItemStack next = single(stack);
            if (matchesWeapon(next)) {
                return UNCHANGED;
            }
            List<ItemStack> ejected = liveRounds();
            weapon = next;
            magazine = 0;
            magazineRound = ItemStack.EMPTY;
            fireCooldown = 0;
            reloadTicks = 0;
            dispersionState.reset();
            ammoBuffer = ItemStack.EMPTY;
            // An ammo mark is only valid while a compatible weapon is gripped.
            if (!ammoFilter.isEmpty()
                    && (weapon.isEmpty() || !WalkerWeaponRules.isCompatibleAmmo(weapon, ammoFilter))) {
                ammoFilter = ItemStack.EMPTY;
            }
            return new HandMutation(true, ejected);
        }

        private boolean matchesWeapon(ItemStack next) {
            return ItemStack.matches(weapon, next);
        }

        boolean setAmmoFilter(ItemStack stack) {
            ItemStack next = single(stack);
            if (!next.isEmpty() && (weapon.isEmpty() || !WalkerWeaponRules.isCompatibleAmmo(weapon, next))) {
                return false;
            }
            if (ItemStack.matches(ammoFilter, next)) {
                return false;
            }
            if (hasLiveRounds()) {
                throw new IllegalStateException(
                        "Changing an ammo mark with live rounds requires replaceAmmoFilter() so ejected ammunition can be returned");
            }
            return replaceAmmoFilter(next).changed();
        }

        HandMutation replaceAmmoFilter(ItemStack stack) {
            ItemStack next = single(stack);
            if (!next.isEmpty() && (weapon.isEmpty() || !WalkerWeaponRules.isCompatibleAmmo(weapon, next))) {
                return UNCHANGED;
            }
            if (ItemStack.matches(ammoFilter, next)) {
                return UNCHANGED;
            }
            List<ItemStack> ejected = liveRounds();
            ammoFilter = next;
            magazine = 0;
            magazineRound = ItemStack.EMPTY;
            fireCooldown = 0;
            reloadTicks = 0;
            dispersionState.reset();
            ammoBuffer = ItemStack.EMPTY;
            return new HandMutation(true, ejected);
        }

        boolean setAmmoBuffer(ItemStack stack) {
            ItemStack next = sanitizeBuffer(stack);
            if (ItemStack.matches(ammoBuffer, next)) {
                return false;
            }
            ammoBuffer = next;
            return true;
        }
    }

    public static final class MountedEntry {
        private final BlockPos pos;
        private ItemStack ammoFilter = ItemStack.EMPTY;
        private ItemStack ammoBuffer = ItemStack.EMPTY;

        private MountedEntry(BlockPos pos) {
            this.pos = pos;
        }

        public BlockPos pos() {
            return pos;
        }

        public ItemStack ammoFilter() {
            return ammoFilter.copy();
        }

        public ItemStack ammoBuffer() {
            return ammoBuffer.copy();
        }

        boolean setAmmoFilter(ItemStack stack) {
            ItemStack next = single(stack);
            if (ItemStack.matches(ammoFilter, next)) {
                return false;
            }
            ammoFilter = next;
            return true;
        }

        boolean setAmmoBuffer(ItemStack stack) {
            ItemStack next = sanitizeBuffer(stack);
            if (ItemStack.matches(ammoBuffer, next)) {
                return false;
            }
            ammoBuffer = next;
            return true;
        }
    }

    /**
     * Sparse per-mount cannon configuration (PLAN 4.3): an optional explicit
     * fire assignment (null means never configured, so the runtime default
     * alternation applies), an optional explicit aim source (null means an old
     * save without the tag, which always resolves to follow-mouse, never to
     * autonomous), an optional single-item projectile ammo filter and an
     * optional single-item big-cannon propellant filter. Entries are
     * keyed by the mount's plot-local block position, exactly like the CBC
     * mount block entity position and the mounted station id. The class is a
     * read-only view for callers: only {@link WalkerWeaponState} mutates it.
     */
    public static final class CannonEntry {
        private final BlockPos pos;
        @Nullable
        private FireAssignment assignment;
        @Nullable
        private AimSource aimSource;
        private ItemStack ammoFilter = ItemStack.EMPTY;
        private ItemStack propellantFilter = ItemStack.EMPTY;

        private CannonEntry(BlockPos pos) {
            this.pos = pos;
        }

        public BlockPos pos() {
            return pos;
        }

        /** Explicit saved binding, or null when this mount was never configured. */
        @Nullable
        public FireAssignment assignment() {
            return assignment;
        }

        /** Explicit saved aim source, or null when the old save had no such tag. */
        @Nullable
        public AimSource aimSource() {
            return aimSource;
        }

        /** Single-item copy of the ammo filter, or {@link ItemStack#EMPTY}. */
        public ItemStack ammoFilter() {
            return ammoFilter.copy();
        }

        /** Single-item copy of the big-cannon propellant filter, or {@link ItemStack#EMPTY}. */
        public ItemStack propellantFilter() {
            return propellantFilter.copy();
        }

        private boolean isEmpty() {
            return assignment == null && aimSource == null && ammoFilter.isEmpty() && propellantFilter.isEmpty();
        }
    }

    public boolean isEmpty() {
        return hands.isEmpty() && mounted.isEmpty() && cannons.isEmpty() && proxyPos == null
                && radarMode == RadarMode.DEFAULT_MODE && minerFilters.isEmpty();
    }

    /**
     * Padded immutable view of one miner's ghost item filters: always exactly
     * {@link WalkerEquipmentSlot#filterSlotCount()} entries, each a single
     * item or {@link ItemStack#EMPTY}. Non-miner slots return an empty list.
     */
    public List<ItemStack> minerFilters(WalkerEquipmentSlot slot) {
        if (slot == null || !slot.isMiner()) {
            return List.of();
        }
        List<ItemStack> stored = minerFilters.get(slot);
        List<ItemStack> padded = new ArrayList<>(slot.filterSlotCount());
        for (int i = 0; i < slot.filterSlotCount(); i++) {
            padded.add(stored != null && i < stored.size() ? single(stored.get(i)) : ItemStack.EMPTY);
        }
        return List.copyOf(padded);
    }

    public ItemStack minerFilter(WalkerEquipmentSlot slot, int index) {
        if (slot == null || !slot.isMiner() || index < 0 || index >= slot.filterSlotCount()) {
            return ItemStack.EMPTY;
        }
        return minerFilters(slot).get(index).copy();
    }

    /**
     * Stores or clears one ghost miner filter. Any non-empty stack is reduced
     * to a single-item copy (the given count is ignored and the supplied stack
     * is never retained). Empty filter slots never participate in matching.
     *
     * @return whether the stored configuration changed
     */
    public boolean setMinerFilter(WalkerEquipmentSlot slot, int index, ItemStack stack) {
        if (slot == null || !slot.isMiner() || index < 0 || index >= slot.filterSlotCount()) {
            return false;
        }
        ItemStack next = single(stack);
        List<ItemStack> padded = new ArrayList<>(minerFilters(slot));
        if (ItemStack.matches(padded.get(index), next)) {
            return false;
        }
        padded.set(index, next);
        if (WalkerMinerRules.hasAnyFilter(padded)) {
            minerFilters.put(slot, List.copyOf(padded));
        } else {
            minerFilters.remove(slot);
        }
        minerConfigRevision++;
        return true;
    }

    /**
     * Drops every saved mining filter of one miner slot when its physical
     * block is destroyed or removed. The next installed miner starts with
     * empty filters. Returns whether the saved data changed; the revision is
     * bumped so any running miner drops its current target and progress.
     */
    public boolean clearMinerFilters(WalkerEquipmentSlot slot) {
        if (slot == null || !slot.isMiner()) {
            return false;
        }
        if (minerFilters.remove(slot) == null) {
            return false;
        }
        minerConfigRevision++;
        return true;
    }

    /**
     * Transient revision bumped whenever a miner filter changes. Miners watch
     * it to drop current targets/progress and rescan with the new filter set.
     */
    public long minerConfigRevision() {
        return minerConfigRevision;
    }

    @Nullable
    public BlockPos proxyPos() {
        return proxyPos;
    }

    public void setProxyPos(@Nullable BlockPos pos) {
        proxyPos = pos == null ? null : pos.immutable();
    }

    public RadarMode radarMode() {
        return radarMode;
    }

    /** @return true when the stored radar mode actually changed. */
    public boolean setRadarMode(RadarMode mode) {
        Objects.requireNonNull(mode, "mode");
        if (radarMode == mode) {
            return false;
        }
        radarMode = mode;
        return true;
    }

    @Nullable
    public HandEntry handEntry(BlockPos pos) {
        return hands.get(pos);
    }

    public HandEntry getOrCreateHand(BlockPos pos) {
        return hands.computeIfAbsent(pos.immutable(), HandEntry::new);
    }

    @Nullable
    public MountedEntry mountedEntry(BlockPos pos) {
        return mounted.get(pos);
    }

    public MountedEntry getOrCreateMounted(BlockPos pos) {
        return mounted.computeIfAbsent(pos.immutable(), MountedEntry::new);
    }

    public ItemStack weapon(BlockPos pos) {
        HandEntry entry = hands.get(pos);
        return entry == null ? ItemStack.EMPTY : entry.weapon();
    }

    public ItemStack ammoFilter(BlockPos pos) {
        HandEntry entry = hands.get(pos);
        return entry == null ? ItemStack.EMPTY : entry.ammoFilter();
    }

    public ItemStack ammoBuffer(BlockPos pos) {
        HandEntry entry = hands.get(pos);
        return entry == null ? ItemStack.EMPTY : entry.ammoBuffer();
    }

    public boolean setWeapon(BlockPos pos, ItemStack stack) {
        return getOrCreateHand(pos).setWeapon(stack);
    }

    public boolean setAmmoFilter(BlockPos pos, ItemStack stack) {
        return getOrCreateHand(pos).setAmmoFilter(stack);
    }

    /**
     * Refund-aware replacement used by production UI paths. Returns the exact
     * live rounds removed so the caller can deliver them before dropping any
     * remainder at a world-visible location.
     */
    public HandMutation replaceWeapon(BlockPos pos, ItemStack stack) {
        return getOrCreateHand(pos).replaceWeapon(stack);
    }

    /** Refund-aware replacement of one hand's ammo mark. */
    public HandMutation replaceAmmoFilter(BlockPos pos, ItemStack stack) {
        return getOrCreateHand(pos).replaceAmmoFilter(stack);
    }

    /**
     * Drops the saved ammo-filter mark of one hand whose physical block has
     * been destroyed or removed. Live rounds and the gripped weapon stay in
     * the entry so the existing refund/recovery path can still return them;
     * an entry with nothing left to recover is removed completely. Returns
     * whether the saved data changed.
     */
    public boolean clearHandAmmoFilter(BlockPos pos) {
        HandEntry entry = hands.get(pos);
        if (entry == null || entry.ammoFilter.isEmpty()) {
            return false;
        }
        entry.ammoFilter = ItemStack.EMPTY;
        if (entry.weapon.isEmpty() && entry.ammoBuffer.isEmpty()
                && entry.magazine == 0 && entry.reloadTicks == 0) {
            hands.remove(pos);
        }
        return true;
    }

    /** Take the real contents once. Neither the ammo filter nor the hand's render copy is inventory. */
    List<ItemStack> takeHandContents(BlockPos pos) {
        HandEntry entry = hands.get(pos);
        if (entry == null) {
            return List.of();
        }
        if (entry.magazine > 0 && entry.magazineRound.isEmpty()
                && entry.ammoBuffer.isEmpty() && entry.ammoFilter.isEmpty()) {
            // Preserve legacy entries with an unidentified magazine for repair.
            return List.of();
        }
        List<ItemStack> contents = new ArrayList<>();
        if (!entry.weapon.isEmpty()) {
            contents.add(entry.weapon.copy());
        }
        contents.addAll(entry.liveRounds());
        hands.remove(pos);
        return contents;
    }

    public boolean setAmmoBuffer(BlockPos pos, ItemStack stack) {
        return getOrCreateHand(pos).setAmmoBuffer(stack);
    }

    public ItemStack mountedAmmoFilter(BlockPos pos) {
        MountedEntry entry = mounted.get(pos);
        return entry == null ? ItemStack.EMPTY : entry.ammoFilter();
    }

    public ItemStack mountedAmmoBuffer(BlockPos pos) {
        MountedEntry entry = mounted.get(pos);
        return entry == null ? ItemStack.EMPTY : entry.ammoBuffer();
    }

    public boolean setMountedAmmoFilter(BlockPos pos, ItemStack stack) {
        return getOrCreateMounted(pos).setAmmoFilter(stack);
    }

    public boolean setMountedAmmoBuffer(BlockPos pos, ItemStack stack) {
        return getOrCreateMounted(pos).setAmmoBuffer(stack);
    }

    /** Removes every saved setting (binding, aim source, both filters) of one cannon mount. */
    public boolean clearCannonConfig(BlockPos pos) {
        Objects.requireNonNull(pos, "pos");
        if (cannons.remove(pos) == null) {
            return false;
        }
        cannonConfigRevision++;
        return true;
    }

    /** Plot-local positions that currently have saved cannon configuration. */
    public List<BlockPos> cannonPositions() {
        return List.copyOf(cannons.keySet());
    }

    /**
     * Read-only view of one saved cannon configuration entry.
     *
     * @return the entry, or null when this mount has neither a saved assignment nor a filter
     */
    @Nullable
    public CannonEntry cannonEntry(BlockPos pos) {
        return cannons.get(pos);
    }

    /**
     * The explicit binding saved for this mount position.
     *
     * @return the saved binding, or null when never configured (runtime default applies)
     */
    @Nullable
    public FireAssignment cannonAssignment(BlockPos pos) {
        CannonEntry entry = cannons.get(pos);
        return entry == null ? null : entry.assignment;
    }

    /**
     * The explicit aim source saved for this mount position.
     *
     * @return the saved aim source, or null for an old save without the tag
     *         (resolves to follow-mouse, never to autonomous)
     */
    @Nullable
    public AimSource cannonAimSource(BlockPos pos) {
        CannonEntry entry = cannons.get(pos);
        return entry == null ? null : entry.aimSource;
    }

    /**
     * Stores or clears the explicit binding of one cannon mount. The value is
     * kept verbatim even when it is illegal for the mount's current family, so
     * a later model swap can restore the player's choice; the runtime resolves
     * legality and falls back to the default alternation.
     *
     * @param assignment the binding to save, or null to clear the explicit binding
     * @return whether the stored configuration changed
     */
    public boolean setCannonAssignment(BlockPos pos, @Nullable FireAssignment assignment) {
        Objects.requireNonNull(pos, "pos");
        CannonEntry existing = cannons.get(pos);
        if (existing == null) {
            if (assignment == null) {
                return false;
            }
            CannonEntry entry = new CannonEntry(pos.immutable());
            entry.assignment = assignment;
            cannons.put(entry.pos, entry);
            cannonConfigRevision++;
            return true;
        }
        if (existing.assignment == assignment) {
            return false;
        }
        existing.assignment = assignment;
        cannonConfigRevision++;
        if (existing.isEmpty()) {
            cannons.remove(existing.pos);
        }
        return true;
    }

    /**
     * Stores or clears the explicit aim source of one cannon mount. The value
     * is kept verbatim even when it is illegal for the mount's current family;
     * the runtime resolves legality (big cannons only ever follow the mouse).
     *
     * @param aimSource the aim source to save, or null to clear the explicit value
     * @return whether the stored configuration changed
     */
    public boolean setCannonAimSource(BlockPos pos, @Nullable AimSource aimSource) {
        Objects.requireNonNull(pos, "pos");
        CannonEntry existing = cannons.get(pos);
        if (existing == null) {
            if (aimSource == null) {
                return false;
            }
            CannonEntry entry = new CannonEntry(pos.immutable());
            entry.aimSource = aimSource;
            cannons.put(entry.pos, entry);
            cannonConfigRevision++;
            return true;
        }
        if (existing.aimSource == aimSource) {
            return false;
        }
        existing.aimSource = aimSource;
        cannonConfigRevision++;
        if (existing.isEmpty()) {
            cannons.remove(existing.pos);
        }
        return true;
    }

    /**
     * Single-item copy of the ammo filter saved for this mount position, or
     * {@link ItemStack#EMPTY} when none is configured.
     */
    public ItemStack cannonAmmoFilter(BlockPos pos) {
        CannonEntry entry = cannons.get(pos);
        return entry == null ? ItemStack.EMPTY : entry.ammoFilter.copy();
    }

    /**
     * Stores or clears the cannon ammo filter. Any non-empty stack is reduced
     * to a single-item copy (the given count is ignored and the supplied stack
     * is never retained); comparison includes item components.
     *
     * @return whether the stored configuration changed
     */
    public boolean setCannonAmmoFilter(BlockPos pos, ItemStack stack) {
        Objects.requireNonNull(pos, "pos");
        ItemStack next = single(stack);
        CannonEntry existing = cannons.get(pos);
        if (existing == null) {
            if (next.isEmpty()) {
                return false;
            }
            CannonEntry entry = new CannonEntry(pos.immutable());
            entry.ammoFilter = next;
            cannons.put(entry.pos, entry);
            cannonConfigRevision++;
            return true;
        }
        if (ItemStack.matches(existing.ammoFilter, next)) {
            return false;
        }
        existing.ammoFilter = next;
        cannonConfigRevision++;
        if (existing.isEmpty()) {
            cannons.remove(existing.pos);
        }
        return true;
    }

    /**
     * Single-item copy of the big-cannon propellant filter saved for this
     * mount position, or {@link ItemStack#EMPTY} when none is configured.
     */
    public ItemStack cannonPropellantFilter(BlockPos pos) {
        CannonEntry entry = cannons.get(pos);
        return entry == null ? ItemStack.EMPTY : entry.propellantFilter.copy();
    }

    /**
     * Stores or clears the big-cannon propellant filter. Any non-empty stack is
     * reduced to a single-item copy; comparison includes item components, so
     * different big-cartridge power levels are distinct filters.
     *
     * @return whether the stored configuration changed
     */
    public boolean setCannonPropellantFilter(BlockPos pos, ItemStack stack) {
        Objects.requireNonNull(pos, "pos");
        ItemStack next = single(stack);
        CannonEntry existing = cannons.get(pos);
        if (existing == null) {
            if (next.isEmpty()) {
                return false;
            }
            CannonEntry entry = new CannonEntry(pos.immutable());
            entry.propellantFilter = next;
            cannons.put(entry.pos, entry);
            cannonConfigRevision++;
            return true;
        }
        if (ItemStack.matches(existing.propellantFilter, next)) {
            return false;
        }
        existing.propellantFilter = next;
        cannonConfigRevision++;
        if (existing.isEmpty()) {
            cannons.remove(existing.pos);
        }
        return true;
    }

    /**
     * Transient revision advanced whenever a cannon assignment, aim source or filter
     * actually changes. Starts at zero after construction/load and is never
     * persisted; the armament coordinator watches it to rebuild mounted
     * stations. Reading this value is side-effect free because reading a
     * never-configured mount must not create or bump anything.
     */
    public long cannonConfigRevision() {
        return cannonConfigRevision;
    }

    public CompoundTag save(HolderLookup.Provider registries) {
        CompoundTag root = new CompoundTag();
        if (proxyPos != null) {
            root.putLong(TAG_PROXY_POS, proxyPos.asLong());
        }
        if (radarMode != RadarMode.DEFAULT_MODE) {
            root.putString(TAG_RADAR_MODE, radarMode.serializedName());
        }
        ListTag handList = new ListTag();
        for (HandEntry entry : hands.values()) {
            if (entry.weapon.isEmpty() && entry.ammoFilter.isEmpty() && entry.ammoBuffer.isEmpty()
                    && entry.magazine == 0 && entry.reloadTicks == 0) {
                continue;
            }
            CompoundTag tag = new CompoundTag();
            tag.putLong(TAG_POS, entry.pos.asLong());
            putStack(tag, TAG_WEAPON, entry.weapon, registries);
            putStack(tag, TAG_AMMO_FILTER, entry.ammoFilter, registries);
            putStack(tag, TAG_AMMO, entry.ammoBuffer, registries);
            if (entry.magazine != 0) {
                tag.putInt(TAG_MAGAZINE, entry.magazine);
                putStack(tag, TAG_MAGAZINE_ROUND, entry.magazineRound, registries);
            }
            if (entry.fireCooldown != 0) {
                tag.putInt(TAG_FIRE_COOLDOWN, entry.fireCooldown);
            }
            if (entry.reloadTicks != 0) {
                tag.putInt(TAG_RELOAD_TICKS, entry.reloadTicks);
            }
            handList.add(tag);
        }
        root.put(TAG_HANDS, handList);
        ListTag mountedList = new ListTag();
        for (MountedEntry entry : mounted.values()) {
            if (entry.ammoFilter.isEmpty() && entry.ammoBuffer.isEmpty()) {
                continue;
            }
            CompoundTag tag = new CompoundTag();
            tag.putLong(TAG_POS, entry.pos.asLong());
            putStack(tag, TAG_AMMO_FILTER, entry.ammoFilter, registries);
            putStack(tag, TAG_AMMO, entry.ammoBuffer, registries);
            mountedList.add(tag);
        }
        root.put(TAG_MOUNTED, mountedList);
        ListTag cannonList = new ListTag();
        for (CannonEntry entry : cannons.values()) {
            if (entry.isEmpty()) {
                continue;
            }
            CompoundTag tag = new CompoundTag();
            tag.putLong(TAG_POS, entry.pos.asLong());
            if (entry.assignment != null) {
                tag.putString(TAG_ASSIGNMENT, entry.assignment.serializedName());
            }
            if (entry.aimSource != null) {
                tag.putString(TAG_AIM_SOURCE, entry.aimSource.serializedName());
            }
            putStack(tag, TAG_AMMO_FILTER, entry.ammoFilter, registries);
            putStack(tag, TAG_PROPELLANT_FILTER, entry.propellantFilter, registries);
            cannonList.add(tag);
        }
        root.put(TAG_CANNONS, cannonList);
        ListTag minerList = new ListTag();
        for (Map.Entry<WalkerEquipmentSlot, List<ItemStack>> entry : minerFilters.entrySet()) {
            WalkerEquipmentSlot slot = entry.getKey();
            List<ItemStack> filters = minerFilters(slot);
            ListTag items = new ListTag();
            for (int i = 0; i < filters.size(); i++) {
                ItemStack filter = filters.get(i);
                if (filter.isEmpty()) {
                    continue;
                }
                CompoundTag itemTag = new CompoundTag();
                itemTag.putInt(TAG_MINER_INDEX, i);
                putStack(itemTag, TAG_MINER_ITEM, filter, registries);
                items.add(itemTag);
            }
            if (items.isEmpty()) {
                continue;
            }
            CompoundTag minerTag = new CompoundTag();
            minerTag.putString(TAG_MINER_SLOT, slot.serializedName());
            minerTag.put(TAG_MINER_ITEMS, items);
            minerList.add(minerTag);
        }
        root.put(TAG_MINER_FILTERS, minerList);
        return root;
    }

    public static WalkerWeaponState load(CompoundTag root, HolderLookup.Provider registries) {
        WalkerWeaponState state = new WalkerWeaponState();
        if (root.contains(TAG_PROXY_POS)) {
            state.proxyPos = BlockPos.of(root.getLong(TAG_PROXY_POS));
        }
        RadarMode loadedRadarMode = root.contains(TAG_RADAR_MODE, Tag.TAG_STRING)
                ? RadarMode.byName(root.getString(TAG_RADAR_MODE)) : null;
        if (loadedRadarMode != null) {
            state.radarMode = loadedRadarMode;
        }
        ListTag handList = root.getList(TAG_HANDS, Tag.TAG_COMPOUND);
        for (int i = 0; i < handList.size(); i++) {
            CompoundTag tag = handList.getCompound(i);
            if (!tag.contains(TAG_POS)) {
                continue;
            }
            BlockPos pos = BlockPos.of(tag.getLong(TAG_POS));
            HandEntry entry = state.getOrCreateHand(pos);
            entry.weapon = single(readStack(tag, TAG_WEAPON, registries));
            entry.ammoFilter = single(readStack(tag, TAG_AMMO_FILTER, registries));
            entry.ammoBuffer = sanitizeBuffer(readStack(tag, TAG_AMMO, registries));
            entry.magazine = Math.max(0, tag.getInt(TAG_MAGAZINE));
            entry.magazineRound = single(readStack(tag, TAG_MAGAZINE_ROUND, registries));
            if (entry.magazine > 0 && entry.magazineRound.isEmpty()) {
                // Older saves stored only the count. The live rounds were
                // always pulled through the mark/buffer, so either identifies
                // the exact item for that format.
                ItemStack known = !entry.ammoBuffer.isEmpty() ? entry.ammoBuffer : entry.ammoFilter;
                entry.magazineRound = known.isEmpty() ? ItemStack.EMPTY : known.copyWithCount(1);
            }
            if (entry.magazine == 0) {
                entry.magazineRound = ItemStack.EMPTY;
            }
            entry.fireCooldown = Math.max(0, tag.getInt(TAG_FIRE_COOLDOWN));
            entry.reloadTicks = Math.max(0, tag.getInt(TAG_RELOAD_TICKS));
            if (entry.weapon.isEmpty() && entry.ammoFilter.isEmpty() && entry.ammoBuffer.isEmpty()
                    && entry.magazine == 0 && entry.reloadTicks == 0) {
                state.hands.remove(pos);
            }
        }
        ListTag mountedList = root.getList(TAG_MOUNTED, Tag.TAG_COMPOUND);
        for (int i = 0; i < mountedList.size(); i++) {
            CompoundTag tag = mountedList.getCompound(i);
            if (!tag.contains(TAG_POS)) {
                continue;
            }
            BlockPos pos = BlockPos.of(tag.getLong(TAG_POS));
            MountedEntry entry = state.getOrCreateMounted(pos);
            entry.ammoFilter = single(readStack(tag, TAG_AMMO_FILTER, registries));
            entry.ammoBuffer = sanitizeBuffer(readStack(tag, TAG_AMMO, registries));
            if (entry.ammoFilter.isEmpty() && entry.ammoBuffer.isEmpty()) {
                state.mounted.remove(pos);
            }
        }
        // Sparse cannon configuration. Unknown assignment names are treated as
        // "never configured" while keeping the filter; broken or stacked
        // filters are sanitised to a single item or EMPTY; entries without any
        // usable value are dropped. Loading never advances the transient
        // revision, which always starts at zero.
        ListTag cannonList = root.getList(TAG_CANNONS, Tag.TAG_COMPOUND);
        for (int i = 0; i < cannonList.size(); i++) {
            CompoundTag tag = cannonList.getCompound(i);
            if (!tag.contains(TAG_POS, Tag.TAG_LONG)) {
                continue;
            }
            BlockPos pos = BlockPos.of(tag.getLong(TAG_POS));
            FireAssignment assignment = tag.contains(TAG_ASSIGNMENT, Tag.TAG_STRING)
                    ? FireAssignment.byName(tag.getString(TAG_ASSIGNMENT)) : null;
            // Old saves have no AimSource tag: aimSource stays null and the
            // runtime resolves it to follow-mouse, never to autonomous.
            AimSource aimSource = tag.contains(TAG_AIM_SOURCE, Tag.TAG_STRING)
                    ? AimSource.byName(tag.getString(TAG_AIM_SOURCE)) : null;
            ItemStack filter = single(readStack(tag, TAG_AMMO_FILTER, registries));
            ItemStack propellantFilter = single(readStack(tag, TAG_PROPELLANT_FILTER, registries));
            if (assignment == null && aimSource == null && filter.isEmpty() && propellantFilter.isEmpty()) {
                continue;
            }
            CannonEntry entry = new CannonEntry(pos);
            entry.assignment = assignment;
            entry.aimSource = aimSource;
            entry.ammoFilter = filter;
            entry.propellantFilter = propellantFilter;
            state.cannons.put(pos, entry);
        }
        // Sparse miner ghost filters. Unknown slots, out-of-range indexes and
        // empty items are ignored; the padded live view always has exactly the
        // slot's declared filter capacity. Loading never advances the transient
        // revision, so a running miner sees a stable baseline after reload.
        ListTag minerList = root.getList(TAG_MINER_FILTERS, Tag.TAG_COMPOUND);
        for (int i = 0; i < minerList.size(); i++) {
            CompoundTag minerTag = minerList.getCompound(i);
            WalkerEquipmentSlot slot = WalkerEquipmentSlot.byName(minerTag.getString(TAG_MINER_SLOT));
            if (slot == null || !slot.isMiner()) {
                continue;
            }
            List<ItemStack> padded = new ArrayList<>(slot.filterSlotCount());
            for (int j = 0; j < slot.filterSlotCount(); j++) {
                padded.add(ItemStack.EMPTY);
            }
            ListTag items = minerTag.getList(TAG_MINER_ITEMS, Tag.TAG_COMPOUND);
            for (int j = 0; j < items.size(); j++) {
                CompoundTag itemTag = items.getCompound(j);
                int index = itemTag.getInt(TAG_MINER_INDEX);
                if (index < 0 || index >= padded.size()) {
                    continue;
                }
                padded.set(index, single(readStack(itemTag, TAG_MINER_ITEM, registries)));
            }
            if (WalkerMinerRules.hasAnyFilter(padded)) {
                state.minerFilters.put(slot, List.copyOf(padded));
            }
        }
        return state;
    }

    public List<BlockPos> handPositions() {
        return new ArrayList<>(hands.keySet());
    }

    private static ItemStack single(@Nullable ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return ItemStack.EMPTY;
        }
        return stack.copyWithCount(1);
    }

    private static ItemStack sanitizeBuffer(@Nullable ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return ItemStack.EMPTY;
        }
        ItemStack next = stack.copy();
        if (next.getCount() > next.getMaxStackSize()) {
            next.setCount(next.getMaxStackSize());
        }
        return next;
    }

    private static void putStack(CompoundTag tag, String key, ItemStack stack,
                                 HolderLookup.Provider registries) {
        if (stack != null && !stack.isEmpty()) {
            tag.put(key, stack.save(registries));
        }
    }

    private static ItemStack readStack(CompoundTag tag, String key, HolderLookup.Provider registries) {
        if (!tag.contains(key, Tag.TAG_COMPOUND)) {
            return ItemStack.EMPTY;
        }
        return ItemStack.parseOptional(registries, tag.getCompound(key));
    }
}
