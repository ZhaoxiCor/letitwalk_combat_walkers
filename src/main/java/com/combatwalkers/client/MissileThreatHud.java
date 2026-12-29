package com.combatwalkers.client;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.network.MissileThreatPayload;
import com.combatwalkers.network.MissileThreatPayload.Alert;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.jetbrains.annotations.Nullable;

/** Local cockpit warnings are independent of the pilot's own radar and lock sounds. */
public final class MissileThreatHud {
    private record Cue(Component label, ResourceLocation soundId, float volume, int interval) {}
    private static final Cue TRACKING = new Cue(Component.translatable("hud.letitwalk_combat_walkers.threat_tracking"),
            ModRegistry.THREAT_TRACKING.getId(), 0.55F, 40);
    private static final Cue LOCKED = new Cue(Component.translatable("hud.letitwalk_combat_walkers.threat_locked"),
            ModRegistry.THREAT_LOCKED.getId(), 0.75F, 30);
    private static final Cue MISSILE = new Cue(Component.translatable("hud.letitwalk_combat_walkers.threat_missile"),
            ModRegistry.THREAT_MISSILE.getId(), 0.75F, 20);
    @Nullable private static MissileThreatPayload warning;
    @Nullable private static SoundInstance sound;
    private static int repeatIn;

    private MissileThreatHud() {}

    private static Cue cue(Alert alert) {
        return switch (alert) {
            case TRACKING -> TRACKING;
            case LOCKED -> LOCKED;
            case MISSILE -> MISSILE;
            case CLEAR -> throw new IllegalStateException("No active missile warning");
        };
    }

    public static void apply(MissileThreatPayload payload) {
        if (payload.generation() == 0 || payload.generation() != ChairPilotControl.sessionGeneration()) return;
        if (warning != null && warning.alert() != payload.alert()) clear();
        if (payload.alert() != Alert.CLEAR) warning = payload;
    }

    static void clear() {
        if (sound != null) Minecraft.getInstance().getSoundManager().stop(sound);
        sound = null;
        warning = null;
        repeatIn = 0;
    }

    static void tick(ClientTickEvent.Post event) {
        if (warning == null) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || !mc.player.isAlive()
                || warning.generation() != ChairPilotControl.sessionGeneration()) {
            clear();
            return;
        }
        if (!CombatWalkerPilotHud.isActive() || mc.isPaused() || --repeatIn > 0) return;
        var manager = mc.getSoundManager();
        if (sound != null && manager.isActive(sound)) return;
        Cue cue = cue(warning.alert());
        sound = new SimpleSoundInstance(cue.soundId(), SoundSource.PLAYERS, cue.volume(),
                1.0F, SoundInstance.createUnseededRandom(), false, 0, SoundInstance.Attenuation.NONE, 0, 0, 0, true);
        manager.play(sound);
        repeatIn = cue.interval();
    }

    static void render(GuiGraphics graphics, float partialTick) {
        if (warning == null || warning.generation() != ChairPilotControl.sessionGeneration()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        int width = graphics.guiWidth();
        int height = graphics.guiHeight();
        Component label = cue(warning.alert()).label();
        int h = mc.font.lineHeight + 9;
        int w = Math.max(2 * h, mc.font.width(label) + 8);
        // Keep the frame above the existing 50 px target pointer and its distance readout.
        int top = Math.max(2, height / 2 - 64 - h);
        graphics.renderOutline(width / 2 - w / 2, top, w, h, MissileTargetHud.GREEN);
        graphics.drawString(mc.font, label, width / 2 - mc.font.width(label) / 2,
                top + (h - mc.font.lineHeight + 1) / 2, MissileTargetHud.GREEN, false);

        for (var bearing : warning.bearings()) {
            var entity = mc.level.getEntity(bearing.entityId());
            Vec3 point = entity != null && entity.isAlive() ? entity.getPosition(partialTick)
                    : mc.gameRenderer.getMainCamera().getPosition().add(bearing.direction().scale(100));
            double angle = CombatWalkerPilotHud.targetBearing(point.x, point.y, point.z, width, height);
            // Directly ahead and directly behind use twelve and six o'clock respectively.
            if (!Double.isFinite(angle)) angle = -Math.PI / 2;
            var pose = graphics.pose();
            pose.pushPose();
            pose.translate(width * 0.5, height * 0.5, 0);
            pose.mulPose(Axis.ZP.rotation((float) angle));
            graphics.fill(9, -2, 11, 3, MissileTargetHud.RED);
            graphics.fill(11, -1, 13, 2, MissileTargetHud.RED);
            graphics.fill(13, 0, 15, 1, MissileTargetHud.RED);
            pose.popPose();
        }
    }
}
