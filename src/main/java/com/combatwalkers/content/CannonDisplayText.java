package com.combatwalkers.content;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

import java.util.ArrayList;
import java.util.List;

/**
 * Server-safe, vendor-neutral text builders shared by the cannon projection
 * and its screens. Keeping the composition rules here lets dedicated-server
 * tests verify the displayed parts without loading client-only screen classes.
 */
public final class CannonDisplayText {
    private static final String KEY_PREFIX = "gui.letitwalk_combat_walkers.weapon_proxy.";

    private CannonDisplayText() {
    }

    /**
     * Composition line of a cannon row: family-specific component counts in
     * fixed order, omitting every component the assembled cannon does not
     * have. Autocannons list breech, recoil springs, barrels; big cannons list
     * tail (cannon end), breech, chamber, barrel.
     */
    public static Component composition(CannonMountInfo info) {
        List<Component> parts = new ArrayList<>(4);
        if (info.family() == CannonMountInfo.Family.AUTOCANNON) {
            addPart(parts, info.breechCount(), "autocannon.breech");
            addPart(parts, info.recoilSpringCount(), "autocannon.springs");
            addPart(parts, info.barrelCount(), "autocannon.barrels");
        } else {
            addPart(parts, info.muzzleCount(), "big_cannon.tail");
            addPart(parts, info.breechCount(), "big_cannon.breech");
            addPart(parts, info.chamberCount(), "big_cannon.chamber");
            addPart(parts, info.barrelCount(), "big_cannon.barrel");
        }
        MutableComponent line = Component.empty();
        for (int i = 0; i < parts.size(); i++) {
            if (i > 0) {
                line.append(Component.translatable(KEY_PREFIX + "cannon.detail.separator"));
            }
            line.append(parts.get(i));
        }
        return line;
    }

    private static void addPart(List<Component> parts, int count, String key) {
        if (count > 0) {
            parts.add(Component.translatable(KEY_PREFIX + "cannon.detail." + key, count));
        }
    }
}
