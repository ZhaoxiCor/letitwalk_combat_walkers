package com.combatwalkers.client;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.missile.MissileLock;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundSource;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/** One local acquisition loop per cockpit. A salvo completing together produces a single confirmation. */
final class MissileLockSounds {
    @Nullable private static SoundInstance acquiring;
    @Nullable private static SoundInstance confirmed;

    private MissileLockSounds() {}

    static void update(List<MissileLock> previous, List<MissileLock> current) {
        var manager = Minecraft.getInstance().getSoundManager();
        boolean tracking = current.stream().anyMatch(lock -> !lock.locked());
        if (tracking && acquiring == null) {
            acquiring = new SimpleSoundInstance(ModRegistry.MISSILE_ACQUIRING.getId(), SoundSource.PLAYERS,
                    0.55F, 1.0F, SoundInstance.createUnseededRandom(), true, 0,
                    SoundInstance.Attenuation.NONE, 0, 0, 0, true);
            manager.play(acquiring);
        } else if (!tracking && acquiring != null) {
            manager.stop(acquiring);
            acquiring = null;
        }

        // Use target identity, not row order or loaded state. Reloading should never replay the cue.
        for (MissileLock lock : current) {
            if (!lock.locked() || previous.stream().anyMatch(old -> old.entityId() == lock.entityId() && old.locked())) {
                continue;
            }
            if (confirmed == null || !manager.isActive(confirmed)) {
                confirmed = new SimpleSoundInstance(ModRegistry.MISSILE_LOCKED.getId(), SoundSource.PLAYERS,
                        0.75F, 1.0F, SoundInstance.createUnseededRandom(), false, 0,
                        SoundInstance.Attenuation.NONE, 0, 0, 0, true);
                manager.play(confirmed);
            }
            break;
        }
    }

    static void clear() {
        if (acquiring != null) Minecraft.getInstance().getSoundManager().stop(acquiring);
        if (confirmed != null) Minecraft.getInstance().getSoundManager().stop(confirmed);
        acquiring = null;
        confirmed = null;
    }
}
