package com.combatwalkers.armament.compat.createbigcannons;

import net.minecraft.world.item.ItemStack;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * Read-only snapshot of CBC's autocannon breech public state (§14.4 step 10).
 * Obtained exclusively through public getters ({@code canFire()},
 * {@code getFireRate()}, {@code getActualFireRate()}, {@code getInputBuffer()},
 * {@code getMagazine()}); CBC's state-mutating {@code extractNextInput()} is
 * never called by the station for inspection.
 *
 * @param canFire           CBC's native fire readiness (cooldown finished)
 * @param fireRate          currently assigned CBC fire-rate gear (1..15)
 * @param actualFireRate    CBC's native rounds per minute ({@code 1200 / cooldown})
 * @param queuedRounds      non-empty rounds waiting in the input buffer
 * @param hasMagazineRound  whether a loaded round sits in the magazine
 * @param roundId           registry id of the chambered/next queued round, or
 *                          null when no round is present or its item is unregistered
 * @param roundSample       single-count copy of the chambered/next queued round
 *                          stack (components preserved) for read-only ballistic
 *                          probing, or {@link ItemStack#EMPTY}
 */
public record CbcBreechState(boolean canFire, int fireRate, int actualFireRate, int queuedRounds,
                             boolean hasMagazineRound, @Nullable ResourceLocation roundId,
                             ItemStack roundSample) {
    public CbcBreechState {
        roundSample = roundSample == null || roundSample.isEmpty() ? ItemStack.EMPTY : roundSample.copyWithCount(1);
    }
    /** Whether at least one round is available to CBC's native fire path. */
    public boolean hasRound() {
        return hasMagazineRound || queuedRounds > 0;
    }
}
