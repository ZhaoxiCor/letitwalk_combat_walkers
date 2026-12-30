package com.combatwalkers.network;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.firecontrol.model.AssistTargetKind;
import com.combatwalkers.firecontrol.sensor.RadarCapability;
import com.combatwalkers.firecontrol.sensor.RadarHudContact;
import com.combatwalkers.firecontrol.sensor.RadarHudSnapshot;
import com.combatwalkers.missile.MissileLock;
import com.combatwalkers.missile.MissileTargets;
import com.combatwalkers.missile.SubLevelContact;
import io.netty.buffer.Unpooled;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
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
        // A designated Sable group can be out of range while a second station has a lock.
        List<SubLevelContact> groups = List.of(new SubLevelContact(-2, UUID.randomUUID(), null),
                new SubLevelContact(-1, UUID.randomUUID(), new Vec3(1, 2, 3)));
        CombatWalkerRadarHudPayload payload = new CombatWalkerRadarHudPayload(
                true, 64.0D, 120.0F, 90.0F, contacts, -1, true, Set.of(-2),
                List.of(new MissileLock(21, MissileLock.LOCK_TICKS, true)), groups);
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        UUID player = UUID.randomUUID();
        RadarHudUpdate full = CombatWalkerRadarHudPayload.next(player, 1, 1, null, payload);
        CombatWalkerRadarHudPayload.clearPlayer(player);
        RadarHudUpdate.STREAM_CODEC.encode(buf, full);
        CombatWalkerRadarHudPayload decoded = CombatWalkerRadarHudPayload.INACTIVE.apply(RadarHudUpdate.STREAM_CODEC.decode(buf));
        if (!decoded.subLevels().equals(groups) || !decoded.friendlyIds().equals(payload.friendlyIds())
                || !decoded.locks().equals(payload.locks()) || !payload.primaryId().equals(decoded.primaryId())
                || !decoded.allowFriendlyTargets() || decoded.frameYaw() != 90 || buf.readableBytes() != 0
                || !decoded.missileRadar()
                || decoded.contacts().size() != CombatWalkerRadarHudPayload.MAX_CONTACTS) {
            h.fail("radar HUD payload round-trip failed: " + decoded);
            return;
        }
        for (int i = 0; i < contacts.size(); i++) {
            var before = contacts.get(i);
            var after = decoded.contacts().get(i);
            if (before.kind() != after.kind() || before.observed() != after.observed()
                    || Math.abs(before.right() - after.right()) > 0.004F
                    || Math.abs(before.forward() - after.forward()) > 0.004F) {
                h.fail("normalized radar contact outside quantization tolerance");
                return;
            }
        }
        CombatWalkerRadarHudPayload inactive = new CombatWalkerRadarHudPayload(
                false, 64.0D, 120.0F, 10.0F, contacts, -1, true, Set.of(-2), payload.locks(), groups);
        if (inactive.active() || !inactive.contacts().isEmpty() || inactive.range() != 0.0D
                || inactive.primaryId() != null || !inactive.friendlyIds().isEmpty()
                || !inactive.subLevels().isEmpty() || !inactive.locks().isEmpty()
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
    public static void missileLocksFollowHullWhileArrowFollowsPilot(GameTestHelper h) {
        Vec3 core = new Vec3(10, 25, 20);
        Vec3 eye = core.add(0, 3, -2);
        Vec3 forward = new Vec3(0, 0, 1);
        Vec3 lookingBack = forward.reverse();
        Vec3 front = core.add(0, 0, 30);
        Vec3 rear = core.add(0, 0, -30);
        var cone = new MissileTargets.LockCone(core, forward, 96);
        if (cone.contains(rear) || !cone.contains(front)
                || !MissileTargets.inViewCone(eye, lookingBack, rear)
                || MissileTargets.inViewCone(eye, lookingBack, front)) {
            h.fail("turning the pilot's camera must not turn the missile lock cone");
            return;
        }
        var turned = new MissileTargets.LockCone(core, lookingBack, 96);
        if (!turned.contains(rear) || turned.contains(front)) {
            h.fail("turning the chassis must change the missile lock cone");
            return;
        }
        h.succeed();
    }

    @GameTest(template = "chair_test", batch = "radar_hud_payload")
    public static void missileBearingUsesAngleIndependentlyOfRange(GameTestHelper h) {
        Vec3 eye = new Vec3(4, 30, 8);
        Vec3 look = new Vec3(0, 0, 1);
        Vec3 far = eye.add(look.scale(150));
        Vec3 outside = eye.add(30, 0, 8);
        if (!MissileTargets.inViewCone(eye, look, far) || MissileTargets.inCone(eye, look, far, 96)
                || MissileTargets.inViewCone(eye, look, outside) || MissileTargets.inCone(eye, look, outside, 96)
                || !MissileTargets.inCone(eye, look, eye.add(0, 0, 96), 96)) {
            h.fail("off-axis arrow and lock envelope disagree");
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
        if (!CombatWalkerRadarHudPayload.next(playerId, 7L, 1, null, first).reset()
                || CombatWalkerRadarHudPayload.next(playerId, 7L, 1, null, first) != null
                || !CombatWalkerRadarHudPayload.next(playerId, 8L, 2, null, first).reset()) {
            h.fail("radar HUD send gate must suppress duplicates and resend on a new epoch");
            return;
        }
        CombatWalkerRadarHudPayload.clearPlayer(playerId);
        h.succeed();
    }

    @GameTest(template = "chair_test", batch = "radar_hud_payload")
    public static void missileUpdatesDoNotRepeatUnchangedScopeOrMembers(GameTestHelper h) {
        UUID player = UUID.randomUUID(), member = UUID.randomUUID();
        try {
            var center = new SubLevelContact(-1, member, null);
            var other = new SubLevelContact(-2, UUID.randomUUID(), null);
            var bodies = List.of(other, center);
            var start = withLock(0, bodies);
            var full = CombatWalkerRadarHudPayload.next(player, 1, 7, null, start);
            var state = CombatWalkerRadarHudPayload.INACTIVE.apply(full);
            if (CombatWalkerRadarHudPayload.next(player, 1, 7, null, withLock(1, bodies)) != null) {
                h.fail("intermediate lock progress must not trigger a packet");
                return;
            }
            var correction = CombatWalkerRadarHudPayload.next(player, 1, 7, null, withLock(10, bodies));
            if (correction == null || correction.sequence() != 2 || correction.sweep() != null
                    || correction.locks() == null || !correction.changes().isEmpty()) {
                h.fail("correction must contain only the locks");
                return;
            }
            var surface = new SubLevelContact(-1, member, new Vec3(1, 2, 3));
            var expected = withLock(MissileLock.LOCK_TICKS, List.of(surface));
            var change = CombatWalkerRadarHudPayload.next(player, 1, 7, null, expected);
            var buf = new FriendlyByteBuf(Unpooled.buffer());
            RadarHudUpdate.STREAM_CODEC.encode(buf, change);
            var update = RadarHudUpdate.STREAM_CODEC.decode(buf);
            state = state.apply(correction).apply(update);
            if (update.changes().size() != 2 || update.changes().stream().anyMatch(c -> c.member() != null)
                    || !state.equals(expected)) {
                h.fail("surface update and removal must retain the original UUID");
                return;
            }
            var release = new CombatWalkerRadarHudPayload(true, 64, 120, 0, List.of(), null, false,
                    Set.of(-1), List.of(), List.of(center));
            var delta = CombatWalkerRadarHudPayload.next(player, 1, 7, null, release);
            if (!state.apply(delta).equals(release)) {
                h.fail("losing a lock must restore the live member center and clear the primary");
                return;
            }
            h.succeed();
        } finally {
            CombatWalkerRadarHudPayload.clearPlayer(player);
        }
    }

    @GameTest(template = "chair_test", batch = "radar_hud_payload")
    public static void missileOnlyPayloadKeepsLockDataWithoutOpticalScope(GameTestHelper h) {
        UUID player = UUID.randomUUID();
        try {
            var groups = List.of(new SubLevelContact(-1, UUID.randomUUID(), null));
            var locks = List.of(new MissileLock(-1, 10, true));
            CombatWalkerRadarHudPayload missileOnly = new CombatWalkerRadarHudPayload(true,
                    RadarCapability.DEFAULT_RANGE, RadarCapability.DEFAULT_FOV_DEGREES, 0.0F, List.of(), -1,
                    true, Set.of(), locks, groups, false);
            RadarHudUpdate full = CombatWalkerRadarHudPayload.next(player, 1, 1, null, missileOnly);
            if (full == null || full.config() == null || full.config().scope()
                    || !full.config().allowFriendlyTargets() || full.sweep() == null
                    || !full.sweep().contacts().isEmpty()) {
                h.fail("missile-only reset must transport scope=false with an empty sweep: " + full);
                return;
            }
            FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
            RadarHudUpdate.STREAM_CODEC.encode(buf, full);
            CombatWalkerRadarHudPayload decoded = CombatWalkerRadarHudPayload.INACTIVE
                    .apply(RadarHudUpdate.STREAM_CODEC.decode(buf));
            if (!decoded.active() || decoded.scope() || !decoded.contacts().isEmpty()
                    || !Integer.valueOf(-1).equals(decoded.primaryId()) || !decoded.allowFriendlyTargets()
                    || !decoded.missileRadar()
                    || !decoded.locks().equals(locks) || !decoded.subLevels().equals(groups)
                    || buf.readableBytes() != 0) {
                h.fail("missile-only payload round-trip lost data or enabled the optical scope: " + decoded);
                return;
            }
            // An optical payload keeps the scope and never flips it implicitly.
            CombatWalkerRadarHudPayload optical = CombatWalkerRadarHudPayload.fromSnapshot(
                    new RadarHudSnapshot(RadarCapability.DEFAULT_RANGE, RadarCapability.DEFAULT_FOV_DEGREES,
                            45.0F, List.of()));
            if (!optical.active() || !optical.scope() || optical.missileRadar()) {
                h.fail("optical-only snapshot payload must keep the scope enabled without missile locks: " + optical);
                return;
            }
            RadarHudUpdate opticalFull = CombatWalkerRadarHudPayload.next(player, 1, 1, null, optical);
            if (opticalFull == null || opticalFull.config() == null || !opticalFull.config().scope()
                    || opticalFull.config().missileRadar()) {
                h.fail("optical reset must transport scope=true and missileRadar=false: " + opticalFull);
                return;
            }
            CombatWalkerRadarHudPayload opticalState = CombatWalkerRadarHudPayload.INACTIVE.apply(opticalFull);
            CombatWalkerRadarHudPayload both = new CombatWalkerRadarHudPayload(true,
                    RadarCapability.DEFAULT_RANGE, RadarCapability.DEFAULT_FOV_DEGREES, 45.0F, List.of(),
                    null, false, Set.of(), List.of(), List.of(), true, true);
            RadarHudUpdate installMissileRadar = CombatWalkerRadarHudPayload.next(player, 1, 1, null, both);
            if (installMissileRadar == null || installMissileRadar.config() == null
                    || !installMissileRadar.config().scope() || !installMissileRadar.config().missileRadar()
                    || !opticalState.apply(installMissileRadar).missileRadar()) {
                h.fail("installing the missile radar must resend the config with missileRadar=true: "
                        + installMissileRadar);
                return;
            }
            h.succeed();
        } finally {
            CombatWalkerRadarHudPayload.clearPlayer(player);
        }
    }

    private static CombatWalkerRadarHudPayload withLock(int ticks, List<SubLevelContact> bodies) {
        return new CombatWalkerRadarHudPayload(true, 64, 120, 0, List.of(), -1, false, Set.of(),
                List.of(new MissileLock(-1, ticks, true)), bodies);
    }
}
