package com.combatwalkers.content;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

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
    private static final String TAG_PROXY_POS = "ProxyPos";
    private static final String TAG_POS = "Pos";
    private static final String TAG_WEAPON = "Weapon";
    private static final String TAG_AMMO_FILTER = "AmmoFilter";
    private static final String TAG_AMMO = "Ammo";
    private static final String TAG_MAGAZINE = "Magazine";
    private static final String TAG_FIRE_COOLDOWN = "FireCooldown";
    private static final String TAG_RELOAD_TICKS = "ReloadTicks";

    private final Map<BlockPos, HandEntry> hands = new LinkedHashMap<>();
    private final Map<BlockPos, MountedEntry> mounted = new LinkedHashMap<>();
    @Nullable
    private BlockPos proxyPos;

    public static final class HandEntry {
        private final BlockPos pos;
        private ItemStack weapon = ItemStack.EMPTY;
        private ItemStack ammoFilter = ItemStack.EMPTY;
        private ItemStack ammoBuffer = ItemStack.EMPTY;
        private int magazine;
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
            magazine = Math.max(0, value);
        }

        public void setFireCooldown(int value) {
            fireCooldown = Math.max(0, value);
        }

        public void setReloadTicks(int value) {
            reloadTicks = Math.max(0, value);
        }

        boolean setWeapon(ItemStack stack) {
            ItemStack next = single(stack);
            if (ItemStack.matches(weapon, next)) {
                return false;
            }
            weapon = next;
            magazine = 0;
            fireCooldown = 0;
            reloadTicks = 0;
            dispersionState.reset();
            // An ammo mark is only valid while a compatible weapon is gripped.
            if (!ammoFilter.isEmpty()
                    && (weapon.isEmpty() || !WalkerWeaponRules.isCompatibleAmmo(weapon, ammoFilter))) {
                ammoFilter = ItemStack.EMPTY;
            }
            if (weapon.isEmpty()) {
                ammoBuffer = ItemStack.EMPTY;
            }
            return true;
        }

        boolean setAmmoFilter(ItemStack stack) {
            ItemStack next = single(stack);
            if (!next.isEmpty() && (weapon.isEmpty() || !WalkerWeaponRules.isCompatibleAmmo(weapon, next))) {
                return false;
            }
            if (ItemStack.matches(ammoFilter, next)) {
                return false;
            }
            ammoFilter = next;
            magazine = 0;
            fireCooldown = 0;
            reloadTicks = 0;
            dispersionState.reset();
            ammoBuffer = ItemStack.EMPTY;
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

    public boolean isEmpty() {
        return hands.isEmpty() && mounted.isEmpty() && proxyPos == null;
    }

    @Nullable
    public BlockPos proxyPos() {
        return proxyPos;
    }

    public void setProxyPos(@Nullable BlockPos pos) {
        proxyPos = pos == null ? null : pos.immutable();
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

    public CompoundTag save(HolderLookup.Provider registries) {
        CompoundTag root = new CompoundTag();
        if (proxyPos != null) {
            root.putLong(TAG_PROXY_POS, proxyPos.asLong());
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
        return root;
    }

    public static WalkerWeaponState load(CompoundTag root, HolderLookup.Provider registries) {
        WalkerWeaponState state = new WalkerWeaponState();
        if (root.contains(TAG_PROXY_POS)) {
            state.proxyPos = BlockPos.of(root.getLong(TAG_PROXY_POS));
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
