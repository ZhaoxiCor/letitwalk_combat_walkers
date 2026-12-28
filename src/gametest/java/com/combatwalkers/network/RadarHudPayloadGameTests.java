package com.combatwalkers.network;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.firecontrol.model.AssistTargetKind;
import com.combatwalkers.firecontrol.sensor.RadarCapability;
import com.combatwalkers.firecontrol.sensor.RadarHudContact;
import com.combatwalkers.firecontrol.sensor.RadarHudSnapshot;
import io.netty.buffer.Unpooled;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.FriendlyByteBuf;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@GameTestHolder(ModRegistry.MOD_ID)
@PrefixGameTestTemplate(false)
public final class RadarHudPayloadGameTests {
    private RadarHudPayloadGameTests() {
    }

    @GameTest(template = "chair_test", batch = "radar_hud_payload")
    public static void radarHudPayloadRoundTripsAndStaysBounded(GameTestHelper h) {
        List<RadarHudContact> contacts = new ArrayList<>();
        for (int i = 0; i < CombatWalkerRadarHudPayload.MAX_CONTACTS; i++) {
            contacts.add(new RadarHudContact(AssistTargetKind.values()[i % AssistTargetKind.values().length],
                    -0.5F + i * 0.05F, 0.25F, i % 2 == 0));
        }
        CombatWalkerRadarHudPayload payload = new CombatWalkerRadarHudPayload(
                true, 64.0D, 120.0F, 90.0F, contacts);
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        CombatWalkerRadarHudPayload.STREAM_CODEC.encode(buf, payload);
        CombatWalkerRadarHudPayload decoded = CombatWalkerRadarHudPayload.STREAM_CODEC.decode(buf);
        if (!payload.equals(decoded) || buf.readableBytes() != 0
                || decoded.contacts().size() != CombatWalkerRadarHudPayload.MAX_CONTACTS) {
            h.fail("radar HUD payload round-trip failed: " + decoded);
            return;
        }
        CombatWalkerRadarHudPayload inactive = new CombatWalkerRadarHudPayload(
                false, 64.0D, 120.0F, 10.0F, contacts);
        if (inactive.active() || !inactive.contacts().isEmpty() || inactive.range() != 0.0D
                || CombatWalkerRadarHudPayload.fromSnapshot(null) != CombatWalkerRadarHudPayload.INACTIVE) {
            h.fail("inactive radar payload must drop all display data: " + inactive);
            return;
        }
        RadarHudSnapshot snapshot = new RadarHudSnapshot(RadarCapability.DEFAULT_RANGE,
                RadarCapability.DEFAULT_FOV_DEGREES, 45.0F, List.of(contacts.get(0)));
        CombatWalkerRadarHudPayload fromSnapshot = CombatWalkerRadarHudPayload.fromSnapshot(snapshot);
        if (!fromSnapshot.active() || !fromSnapshot.contacts().get(0).equals(contacts.get(0))
                || fromSnapshot.frameYaw() != 45.0F) {
            h.fail("radar snapshot projection to HUD payload failed: " + fromSnapshot);
            return;
        }
        boolean rejected = false;
        try {
            List<RadarHudContact> tooMany = new ArrayList<>(contacts);
            tooMany.add(contacts.get(0));
            new CombatWalkerRadarHudPayload(true, 64.0D, 120.0F, 0.0F, tooMany);
        } catch (IllegalArgumentException expected) {
            rejected = true;
        }
        if (!rejected) {
            h.fail("radar HUD payload must reject more than " + CombatWalkerRadarHudPayload.MAX_CONTACTS
                    + " contacts");
            return;
        }
        h.succeed();
    }

    @GameTest(template = "chair_test", batch = "radar_hud_payload")
    public static void radarHudSendGateResendsOnNewSessionEpoch(GameTestHelper h) {
        UUID playerId = UUID.randomUUID();
        CombatWalkerRadarHudPayload first = new CombatWalkerRadarHudPayload(
                true, 64.0D, 120.0F, 0.0F, List.of(
                new RadarHudContact(AssistTargetKind.LIVING, 0.0F, 0.5F, true)));
        CombatWalkerRadarHudPayload.clearPlayer(playerId);
        if (!CombatWalkerRadarHudPayload.shouldSend(playerId, 7L, first)
                || CombatWalkerRadarHudPayload.shouldSend(playerId, 7L, first)
                || !CombatWalkerRadarHudPayload.shouldSend(playerId, 8L, first)) {
            h.fail("radar HUD send gate must suppress duplicates and resend on a new epoch");
            return;
        }
        CombatWalkerRadarHudPayload.clearPlayer(playerId);
        h.succeed();
    }
}
