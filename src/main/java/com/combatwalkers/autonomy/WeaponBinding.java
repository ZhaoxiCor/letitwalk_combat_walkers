package com.combatwalkers.autonomy;

import com.combatwalkers.armament.compat.createbigcannons.CbcMountProxyBlockEntity;
import com.combatwalkers.content.RedstoneChannelPair;
import com.combatwalkers.iff.IffRelation;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;

/** Per-proxy, so structure copies do not retain references to the original computer or plot. */
public record WeaponBinding(RedstoneChannelPair frequency, Rule rule, boolean pulse,
                            ItemStack ammo, ItemStack propellant) {
    private static final String KEY = "letitwalk_combat_walkers:wireless_control";
    public enum Rule {
        OFF, HOSTILE_ONLY, PREFER_HOSTILE, FREE;
        boolean accepts(IffRelation relation) {
            return this != OFF && relation.canLock() && (this != HOSTILE_ONLY || relation == IffRelation.HOSTILE);
        }
    }

    public boolean enabled() {
        return rule != Rule.OFF && !frequency.isEmpty();
    }

    static WeaponBinding read(CbcMountProxyBlockEntity proxy, HolderLookup.Provider registries) {
        CompoundTag data = proxy.getPersistentData().getCompound(KEY);
        Rule mode;
        try {
            mode = data.contains("Rule") ? Rule.valueOf(data.getString("Rule")) : Rule.OFF;
        } catch (IllegalArgumentException ignored) {
            mode = Rule.OFF;
        }
        return new WeaponBinding(new RedstoneChannelPair(ItemStack.parseOptional(registries, data.getCompound("A")),
                ItemStack.parseOptional(registries, data.getCompound("B"))), mode, data.getBoolean("Pulse"),
                ItemStack.parseOptional(registries, data.getCompound("Ammo")),
                ItemStack.parseOptional(registries, data.getCompound("Propellant")));
    }

    void write(CbcMountProxyBlockEntity proxy, HolderLookup.Provider registries) {
        CompoundTag data = new CompoundTag();
        if (!frequency.first().isEmpty()) data.put("A", frequency.first().save(registries));
        if (!frequency.second().isEmpty()) data.put("B", frequency.second().save(registries));
        data.putString("Rule", rule.name());
        data.putBoolean("Pulse", pulse);
        if (!ammo.isEmpty()) data.put("Ammo", ammo.save(registries));
        if (!propellant.isEmpty()) data.put("Propellant", propellant.save(registries));
        proxy.getPersistentData().put(KEY, data);
        proxy.setChanged();
    }
}
