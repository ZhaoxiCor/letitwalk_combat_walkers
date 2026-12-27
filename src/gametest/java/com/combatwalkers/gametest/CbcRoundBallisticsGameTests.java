package com.combatwalkers.gametest;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.armament.contract.BallisticDiagnostic;
import com.combatwalkers.armament.contract.BallisticResolution;
import com.combatwalkers.armament.compat.createbigcannons.CbcRoundBallistics;
import com.combatwalkers.armament.compat.createbigcannons.CbcBallisticsCache;
import com.combatwalkers.firecontrol.ballistics.BallisticSolver;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemContainerContents;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import rbasamoyai.createbigcannons.index.CBCDataComponents;
import rbasamoyai.createbigcannons.munitions.autocannon.AutocannonCartridgeItem;
import rbasamoyai.createbigcannons.munitions.autocannon.ammo_container.AutocannonAmmoContainerItem;

import java.util.List;

/**
 * Read-only ballistic calibration probes for real CBC round stacks, including
 * filled AP cartridges and ammo-container magazines. Probing a magazine must
 * resolve the next actual round without consuming or mutating the container.
 */
@GameTestHolder(ModRegistry.MOD_ID)
@PrefixGameTestTemplate(false)
public final class CbcRoundBallisticsGameTests {
    private CbcRoundBallisticsGameTests() {
    }

    private static Item cbc(String path) {
        return BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("createbigcannons", path));
    }

    private static ItemStack optionalItem(String namespace, String path) {
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath(namespace, path);
        return BuiltInRegistries.ITEM.containsKey(id) ? new ItemStack(BuiltInRegistries.ITEM.get(id)) : ItemStack.EMPTY;
    }

    @GameTest(template = "chair_test", batch = "cbc_ballistics_probe")
    public static void probeResolvesApCartridgesAndMagazineWithoutMutatingIt(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        ItemStack machineGun = new ItemStack(cbc("machine_gun_round"));
        ItemStack apRound = new ItemStack(cbc("ap_autocannon_round"));
        ItemStack apCartridge = new ItemStack(cbc("autocannon_cartridge"));
        AutocannonCartridgeItem.writeProjectile(apRound, apCartridge);
        BallisticSolver.Profile directAp = CbcRoundBallistics.probe(level, apCartridge);
        BallisticSolver.Profile directMg = CbcRoundBallistics.probe(level, machineGun);
        CbcBallisticsCache.invalidateAll();
        long probesBefore = CbcBallisticsCache.probeCount();
        BallisticSolver.Profile cachedFirst = CbcBallisticsCache.get(level, apCartridge);
        BallisticSolver.Profile cachedSecond = CbcBallisticsCache.get(level, apCartridge.copyWithCount(1));
        if (cachedFirst == null || cachedSecond != cachedFirst
                || CbcBallisticsCache.probeCount() != probesBefore + 1L) {
            h.fail("verified round cache must reuse the exact immutable profile without re-probing: first="
                    + cachedFirst + " second=" + cachedSecond + " probes="
                    + (CbcBallisticsCache.probeCount() - probesBefore));
            return;
        }
        CbcBallisticsCache.invalidateAll();
        BallisticSolver.Profile afterReload = CbcBallisticsCache.get(level, apCartridge);
        if (afterReload == null || afterReload == cachedFirst || !afterReload.equals(cachedFirst)
                || CbcBallisticsCache.probeCount() != probesBefore + 2L) {
            h.fail("cache invalidation must force a fresh live probe: before=" + cachedFirst
                    + " after=" + afterReload + " probes=" + (CbcBallisticsCache.probeCount() - probesBefore));
            return;
        }
        if (directAp == null || !directAp.fullModel() || directAp.gravity() != 0.025D
                || directAp.dragPerTick() != 0.01D
                || !directAp.roundId().equals(ResourceLocation.fromNamespaceAndPath("createbigcannons", "autocannon_cartridge"))
                || directMg == null || !directMg.fullModel()
                || !directMg.roundId().equals(ResourceLocation.fromNamespaceAndPath("createbigcannons", "machine_gun_round"))) {
            h.fail("built-in AP cartridge and machine-gun round must both resolve FULL: ap=" + directAp
                    + " mg=" + directMg + " apDiag=" + CbcRoundBallistics.diagnose(level, apCartridge));
            return;
        }
        ItemStack magazine = new ItemStack(cbc("autocannon_ammo_container"));
        magazine.set(CBCDataComponents.AMMO, ItemContainerContents.fromItems(List.of(apCartridge.copyWithCount(12))));
        int before = AutocannonAmmoContainerItem.getTotalAmmoCount(magazine);
        BallisticSolver.Profile fromMagazine = CbcRoundBallistics.probe(level, magazine);
        int after = AutocannonAmmoContainerItem.getTotalAmmoCount(magazine);
        ItemStack next = CbcRoundBallistics.currentRound(magazine);
        ItemStack nextProjectile = next.isEmpty() ? ItemStack.EMPTY : AutocannonCartridgeItem.getProjectileStack(next);
        if (before != 12 || after != 12 || fromMagazine == null || !fromMagazine.fullModel()
                || !fromMagazine.roundId().equals(directAp.roundId())
                || !fromMagazine.fingerprint().equals(directAp.fingerprint())
                || next.isEmpty() || !AutocannonCartridgeItem.hasProjectile(next)
                || !nextProjectile.is(cbc("ap_autocannon_round"))) {
            h.fail("magazine probing must resolve the next filled AP cartridge read-only: before=" + before
                    + " after=" + after + " profile=" + fromMagazine + " next=" + next
                    + " projectile=" + nextProjectile + " diag=" + CbcRoundBallistics.diagnose(level, magazine));
            return;
        }
        ItemStack emptyMagazine = new ItemStack(cbc("autocannon_ammo_container"));
        ItemStack blankCartridge = new ItemStack(cbc("autocannon_cartridge"));
        ItemStack flakRound = new ItemStack(cbc("flak_autocannon_round"));
        ItemStack flakCartridge = new ItemStack(cbc("autocannon_cartridge"));
        AutocannonCartridgeItem.writeProjectile(flakRound, flakCartridge);
        BallisticSolver.Profile flak = CbcRoundBallistics.probe(level, flakCartridge);
        if (flak == null || !flak.fullModel() || flak.gravity() != 0.025D || flak.dragPerTick() != 0.01D
                || flak.fingerprint().equals(directAp.fingerprint())) {
            h.fail("flak cartridge must resolve FULL from its own live profile (not AP's): flak=" + flak
                    + " ap=" + directAp + " diag=" + CbcRoundBallistics.diagnose(level, flakCartridge));
            return;
        }
        if (CbcRoundBallistics.probe(level, emptyMagazine) != null
                || CbcRoundBallistics.probe(level, blankCartridge) != null
                || CbcRoundBallistics.currentRound(emptyMagazine) != ItemStack.EMPTY) {
            h.fail("empty magazine and blank casing must stay unresolved");
            return;
        }
        BallisticDiagnostic verified = CbcBallisticsCache.resolve(level, apCartridge).diagnostic();
        BallisticDiagnostic blank = CbcBallisticsCache.resolve(level, blankCartridge).diagnostic();
        BallisticDiagnostic empty = CbcBallisticsCache.resolve(level, emptyMagazine).diagnostic();
        BallisticDiagnostic wrongItem = CbcBallisticsCache.resolve(level,
                new ItemStack(net.minecraft.world.item.Items.STONE)).diagnostic();
        BallisticDiagnostic noStack = CbcBallisticsCache.resolve(level, ItemStack.EMPTY).diagnostic();
        if (verified.resolution() != BallisticResolution.FULL
                || !verified.roundId().equals("createbigcannons:autocannon_cartridge")
                || blank.resolution() != BallisticResolution.NO_PROJECTILE
                || !blank.roundId().equals("createbigcannons:autocannon_cartridge")
                || empty.resolution() != BallisticResolution.NO_ROUND
                || !empty.roundId().equals("createbigcannons:autocannon_ammo_container")
                || wrongItem.resolution() != BallisticResolution.NOT_AUTOCANNON_AMMO
                || !wrongItem.roundId().equals("minecraft:stone")
                || noStack.resolution() != BallisticResolution.NO_ROUND || !noStack.roundId().isEmpty()) {
            h.fail("structured ballistic diagnostics misclassified real rounds: verified=" + verified
                    + " blank=" + blank + " empty=" + empty + " wrongItem=" + wrongItem + " noStack=" + noStack);
            return;
        }
        // Rejected non-empty rounds use the same profile cache as accepted
        // ones: repeating the explanation must not construct another probe.
        CbcBallisticsCache.invalidateAll();
        long failuresBefore = CbcBallisticsCache.probeCount();
        BallisticDiagnostic firstBlank = CbcBallisticsCache.resolve(level, blankCartridge).diagnostic();
        BallisticDiagnostic secondBlank = CbcBallisticsCache.resolve(level,
                new ItemStack(cbc("autocannon_cartridge"))).diagnostic();
        if (!firstBlank.equals(blank) || !secondBlank.equals(blank)
                || CbcBallisticsCache.probeCount() != failuresBefore + 1L) {
            h.fail("unresolved diagnostic must be cached by exact round and not re-probed every tick: first="
                    + firstBlank + " second=" + secondBlank + " probes="
                    + (CbcBallisticsCache.probeCount() - failuresBefore));
            return;
        }
        // Installed-pack addon rounds: checked when those optional mods are
        // on the test runtime, skipped otherwise. All are linear-drag
        // subclasses of CBC's autocannon projectile with standard flight.
        ItemStack antiairMg = optionalItem("cbcmoreshells", "antiair_machine_gun_round");
        boolean hasMilitarySupplement = ModList.get().isLoaded("cbcmoreshells");
        if (hasMilitarySupplement && antiairMg.isEmpty()) {
            h.fail("cbcmoreshells is loaded but antiair_machine_gun_round is not registered");
            return;
        }
        if (hasMilitarySupplement) {
            BallisticSolver.Profile profile = CbcRoundBallistics.probe(level, antiairMg);
            if (profile == null || !profile.fullModel()) {
                h.fail("cbcmoreshells anti-air machine-gun round must resolve FULL: " + profile
                        + " diag=" + CbcRoundBallistics.diagnose(level, antiairMg));
                return;
            }
        }
        if (ModList.get().isLoaded("cbc_firepower_components")) {
            for (String path : List.of("large_autocannon_round", "large_autocannon_he_round")) {
                ItemStack stack = optionalItem("cbc_firepower_components", path);
                if (stack.isEmpty()) {
                    h.fail("cbc_firepower_components is loaded but " + path + " is not registered");
                    return;
                }
                BallisticSolver.Profile profile = CbcRoundBallistics.probe(level, stack);
                if (profile == null || !profile.fullModel()) {
                    h.fail("cbc_firepower_components " + path + " must resolve FULL: " + profile
                            + " diag=" + CbcRoundBallistics.diagnose(level, stack));
                    return;
                }
            }
        }
        h.succeed();
    }
}
