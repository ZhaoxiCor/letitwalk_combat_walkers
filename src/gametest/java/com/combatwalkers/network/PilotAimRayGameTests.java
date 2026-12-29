package com.combatwalkers.network;

import com.combatwalkers.ModRegistry;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(ModRegistry.MOD_ID)
@PrefixGameTestTemplate(false)
public final class PilotAimRayGameTests {
    private PilotAimRayGameTests() {
    }

    @GameTest(template = "chair_test", batch = "assist_aim")
    public static void clipOnlyThroughContiguousLoadedChunks(GameTestHelper h) {
        Vec3 eye = new Vec3(8, 64, 8);
        Vec3 far = eye.add(256, 0, 0);
        Vec3 shortRay = PilotAuthority.loadedAimEnd(eye, far, (x, z) -> x != 2);
        if (!(shortRay.x < 32 && shortRay.x > 31.999 && shortRay.z == 8)
                || !PilotAuthority.loadedAimEnd(eye, far, (x, z) -> true).equals(far)) {
            h.fail("a gap along a loaded-endpoint path must stop clipping before the gap");
            return;
        }
        Vec3 diagonal = PilotAuthority.loadedAimEnd(eye, eye.add(-128, 64, -128),
                (x, z) -> x >= -1 && z >= -1);
        if (!(diagonal.x > -16 && diagonal.x < -15.999 && diagonal.x == diagonal.z
                && Math.abs(diagonal.y - 76) < 0.001)) {
            h.fail("negative diagonal did not stop just inside the last loaded corner: " + diagonal);
            return;
        }
        Vec3 sky = eye.add(0, 256, 0);
        if (!PilotAuthority.loadedAimEnd(eye, sky, (x, z) -> x == 0 && z == 0).equals(sky)
                || !PilotAuthority.loadedAimEnd(eye, sky, (x, z) -> false).equals(eye)) {
            h.fail("vertical aim must only consult the eye chunk");
            return;
        }
        h.succeed();
    }
}
