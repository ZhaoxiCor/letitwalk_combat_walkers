package com.combatwalkers.firecontrol;

import com.combatwalkers.firecontrol.sensor.RadarCapability;
import com.combatwalkers.firecontrol.sensor.RadarMode;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RadarCapabilityTest {
    private static final Vec3 ORIGIN = new Vec3(0.0D, 64.0D, 0.0D);
    private static final Vec3 SOUTH = new Vec3(0.0D, 0.0D, 1.0D);

    @Test
    void defaultsMatchAgreedWalkerRadarProfile() {
        assertEquals(64.0D, RadarCapability.DEFAULT.range());
        assertEquals(120.0F, RadarCapability.DEFAULT.fovDegrees());
        assertEquals(5, RadarCapability.DEFAULT.scanIntervalTicks());
        assertEquals(16, RadarCapability.DEFAULT.maxTracks());
    }

    @Test
    void envelopeUsesSphericalRangeAndTotalHorizontalFov() {
        RadarCapability radar = RadarCapability.DEFAULT;
        assertTrue(radar.inEnvelope(ORIGIN, SOUTH, ORIGIN.add(0.0D, 0.0D, 64.0D)));
        assertFalse(radar.inEnvelope(ORIGIN, SOUTH, ORIGIN.add(0.0D, 0.0D, 65.0D)));
        assertFalse(radar.inEnvelope(ORIGIN, SOUTH, ORIGIN.add(0.0D, 65.0D, 0.0D)));

        Vec3 atSixtyDegrees = ORIGIN.add(Math.sin(Math.toRadians(60.0D)) * 10.0D, 0.0D,
                Math.cos(Math.toRadians(60.0D)) * 10.0D);
        Vec3 beyondSixtyDegrees = ORIGIN.add(Math.sin(Math.toRadians(60.5D)) * 10.0D, 0.0D,
                Math.cos(Math.toRadians(60.5D)) * 10.0D);
        assertTrue(radar.inEnvelope(ORIGIN, SOUTH, atSixtyDegrees));
        assertFalse(radar.inEnvelope(ORIGIN, SOUTH, beyondSixtyDegrees));
        assertFalse(radar.inEnvelope(ORIGIN, SOUTH, ORIGIN.add(0.0D, 0.0D, -10.0D)));
        assertFalse(radar.inEnvelope(ORIGIN, SOUTH, ORIGIN.add(10.0D, 0.0D, 0.0D)));

        // A point directly overhead has no horizontal bearing and is outside
        // every sector narrower than 360 degrees.
        assertFalse(radar.inEnvelope(ORIGIN, SOUTH, ORIGIN.add(0.0D, 10.0D, 0.0D)));
        RadarCapability fullCircle = new RadarCapability(64.0D, 360.0F, 5, 16);
        assertTrue(fullCircle.inEnvelope(ORIGIN, SOUTH, ORIGIN.add(0.0D, 10.0D, 0.0D)));
        assertTrue(fullCircle.inEnvelope(ORIGIN, SOUTH, ORIGIN.add(0.0D, 0.0D, -10.0D)));
    }

    @Test
    void projectionUsesRightAndForwardAxesForForwardUpHud() {
        RadarCapability radar = RadarCapability.DEFAULT;
        // Facing south (+Z), right is west (-X).
        RadarCapability.RadarProjection projection = radar.project(ORIGIN, SOUTH,
                ORIGIN.add(-16.0D, 0.0D, 32.0D));
        assertNotNull(projection);
        assertEquals(0.25D, projection.right(), 1.0E-9D);
        assertEquals(0.5D, projection.forward(), 1.0E-9D);
        assertNull(radar.project(ORIGIN, new Vec3(0.0D, 1.0D, 0.0D), ORIGIN));
    }

    @Test
    void modesTradeFieldOfViewForRadiusAndRoundTripByName() {
        assertEquals(120.0F, RadarMode.FOV_120.fovDegrees());
        assertEquals(64.0D, RadarMode.FOV_120.range());
        assertEquals(180.0F, RadarMode.FOV_180.fovDegrees());
        assertEquals(48.0D, RadarMode.FOV_180.range());
        assertEquals(360.0F, RadarMode.FOV_360.fovDegrees());
        assertEquals(32.0D, RadarMode.FOV_360.range());
        assertEquals(RadarMode.FOV_180, RadarMode.FOV_120.next());
        assertEquals(RadarMode.FOV_360, RadarMode.FOV_180.next());
        assertEquals(RadarMode.FOV_120, RadarMode.FOV_360.next());
        assertEquals(RadarMode.FOV_360, RadarMode.byName("fov_360"));
        assertNull(RadarMode.byName("unknown"));
        RadarCapability wide = RadarMode.FOV_180.capability();
        assertEquals(48.0D, wide.range());
        assertEquals(180.0F, wide.fovDegrees());
        assertEquals(5, wide.scanIntervalTicks());
        assertEquals(16, wide.maxTracks());
        assertTrue(RadarMode.FOV_360.capability().inEnvelope(ORIGIN, SOUTH, ORIGIN.add(0.0D, 0.0D, -32.0D)));
        assertFalse(RadarMode.FOV_360.capability().inEnvelope(ORIGIN, SOUTH, ORIGIN.add(0.0D, 0.0D, -33.0D)));
    }
}
