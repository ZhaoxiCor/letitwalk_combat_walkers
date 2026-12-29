package com.combatwalkers.content;

import dev.letitwalk.content.WalkerCoreBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/**
 * Server tick adapter between the physical equipment blocks and
 * {@link WalkerHealthEquipment}. A cyclic slot (recharger, repairer or
 * redstone-triggered amplifier) counts as powered only while its
 * validated block position has an adjacent redstone signal, matching normal
 * block redstone behavior (levers, redstone blocks, dust, repeaters, and any
 * mod-provided weak power on the walker). The signal only gates starting a new
 * cycle: an active cooldown keeps advancing without it, armor repairs already
 * in their windup still complete, and flickering the signal cannot reset or
 * shorten the cooldown. For redstone amplifiers the running cycle <em>is</em>
 * the damage-reduction window, so cutting power never removes an active
 * benefit early; the benefit simply is not renewed once the window ends.
 */
public final class WalkerHealthEquipmentRuntime {
    private WalkerHealthEquipmentRuntime() {
    }

    /**
     * Advances every installed cyclic equipment block of one walker.
     *
     * @return true when a cooldown changed and the core needs saving
     */
    public static boolean tick(WalkerCoreBlockEntity core) {
        if (!(core instanceof CombatWalkerAccess access) || !access.isCombatWalker()
                || !(core.getLevel() instanceof ServerLevel level)) {
            return false;
        }
        CombatWalkerState combat = access.getCombatWalkerState();
        WalkerEquipmentState equipment = access.getEquipmentState();
        if (combat == null || equipment == null || combat.isDestroyed()) {
            return false;
        }
        WalkerEquipmentRules.Snapshot snapshot = WalkerEquipmentRules.resolve(core);
        boolean changed = false;
        for (WalkerEquipmentSlot slot : WalkerEquipmentSlot.values()) {
            if (!slot.isCyclicEquipment()) {
                continue;
            }
            BlockPos pos = snapshot.position(slot);
            boolean powered = pos != null && level.isLoaded(pos) && level.hasNeighborSignal(pos);
            int before = equipment.cooldownTicks(slot);
            int after = WalkerHealthEquipment.tick(combat, slot, before, powered);
            if (equipment.setCooldownTicks(slot, after)) {
                changed = true;
            }
        }
        if (changed) {
            core.setChanged();
        }
        return changed;
    }
}
