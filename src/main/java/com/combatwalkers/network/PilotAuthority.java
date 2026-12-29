package com.combatwalkers.network;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.armament.contract.TriggerGroup;
import com.combatwalkers.content.ChairFaceSignals;
import com.combatwalkers.content.ChairRedstoneChannels;
import com.combatwalkers.content.CombatWalkerAccess;
import com.combatwalkers.content.CombatWalkerControllerBlock;
import com.combatwalkers.content.CombatWalkerControllerMenu;
import com.combatwalkers.content.ControlChairBlockEntity;
import com.combatwalkers.content.FaceRef;
import com.combatwalkers.content.RedstoneChannelPair;
import com.combatwalkers.content.WalkerBodyFilter;
import com.combatwalkers.content.WalkerEquipmentRules;
import com.combatwalkers.content.WalkerPoseAccess;
import com.combatwalkers.content.WalkerWeaponState;
import com.combatwalkers.entity.ControlChairSeatEntity;
import com.combatwalkers.firecontrol.sensor.RadarMode;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.mixinterface.clip_overwrite.ClipContextExtension;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Server-side authority for client-to-server chair and walker control packets.
 *
 * <p>Seat-bound inputs are accepted only from the player currently riding the
 * seat that belongs to the addressed control chair. The addressed chair must
 * still exist, accept this player and resolve to a live combat walker. Legacy
 * fire-button packets are not registered at all; the unified trigger packet
 * carries both mouse buttons and group controls.</p>
 *
 * <p>Controller configuration is bound to the server-side menu instance the
 * player currently has open. Each player also has a small token bucket so a
 * modified client cannot flood aim, trigger, configuration or output packets
 * faster than any legitimate client needs.</p>
 */
public final class PilotAuthority {
    /** Maximum squared chair-interaction distance, in blocks. */
    public static final double MAX_CHAIR_DISTANCE_SQR = 144.0D;
    /** Maximum distance of the stored crosshair point from the server eye. */
    public static final double MAX_AIM_RANGE = 256.0D;
    /** Allows the client and server eye positions to differ slightly at the pick-range boundary. */
    private static final double AIM_RANGE_MOVEMENT_TOLERANCE = 0.5D;
    private static final double AIM_RAY_TOLERANCE_SQR = 1.0E-3D;
    /** Leaves room for BlockGetter's endpoint expansion while clipping before an unloaded chunk. */
    private static final double CHUNK_CLIP_BACKOFF_PARAMETER = 1.0E-6D;
    /** Burst size for mutating requests from one player. */
    public static final int REQUEST_BURST = 80;
    /** Sustained request budget per player; a normal client peaks near 30/s. */
    public static final double REQUEST_REFILL_PER_SECOND = 60.0D;

    private static final Map<UUID, RequestBucket> REQUEST_BUCKETS = new HashMap<>();

    private PilotAuthority() {
    }

    /** A player seated in a valid, still-present control chair. */
    public record SeatedPilot(ControlChairBlockEntity chair, WalkerCoreBlockEntity core,
                              CombatWalkerAccess access) {
    }

    /**
     * An unlinked chair can still be configured. On a linked walker only the
     * first seated pilot may start a HUD session or change chair controls.
     */
    @Nullable
    public static ControlChairBlockEntity requireSeatedChair(ServerLevel level, ServerPlayer player,
                                                             @Nullable BlockPos chairPos) {
        ControlChairBlockEntity chair = seatedChair(level, player, chairPos);
        if (chair == null) {
            return null;
        }
        WalkerCoreBlockEntity core = chair.resolveWalker(level);
        return core == null || PilotQueue.isDriver(player, core) ? chair : null;
    }

    /** Physical seat validation for queue maintenance, independent of driver rank. */
    @Nullable
    static ControlChairBlockEntity seatedChair(ServerLevel level, ServerPlayer player, @Nullable BlockPos chairPos) {
        if (level == null || player == null || chairPos == null
                || player.level() != level || player.isRemoved() || !player.isAlive() || player.isSpectator()) {
            return null;
        }
        if (!(player.getVehicle() instanceof ControlChairSeatEntity seat)
                || seat.level() != level || seat.isRemoved() || !seat.isAlive()
                || seat.chairPos() == null || !chairPos.equals(seat.chairPos())) {
            return null;
        }
        if (Sable.HELPER.distanceSquaredWithSubLevels(level, player.position(),
                Vec3.atCenterOf(chairPos)) > MAX_CHAIR_DISTANCE_SQR) {
            return null;
        }
        if (!level.hasChunkAt(chairPos) || !(level.getBlockEntity(chairPos) instanceof ControlChairBlockEntity chair)
                || !chair.canPlayerUse(player)) {
            return null;
        }
        return chair;
    }

    /** Also guards the upstream movement packet, which otherwise bypasses fire control. */
    public static boolean canDriveChair(ServerPlayer player, BlockPos pos) {
        ServerLevel level = player.serverLevel();
        ControlChairBlockEntity chair = seatedChair(level, player, pos);
        WalkerCoreBlockEntity core = chair == null ? null : chair.resolveWalker(level);
        return core != null && PilotQueue.isDriver(player, core);
    }

    /**
     * Full pilot check shared by aim, trigger and chair output packets.
     * Returns the authenticated chair/core/access triple, or null when any
     * link in the chair-seat-walker chain is absent.
     */
    @Nullable
    public static SeatedPilot requireSeatedPilot(ServerLevel level, ServerPlayer player,
                                                 @Nullable BlockPos chairPos) {
        ControlChairBlockEntity chair = seatedChair(level, player, chairPos);
        if (chair == null) {
            return null;
        }
        WalkerCoreBlockEntity core = CombatWalkerAimPayload.resolveChairWalker(level, chair);
        if (!(core instanceof CombatWalkerAccess access) || !access.isCombatWalker()
                || !PilotQueue.isDriver(player, core)) {
            return null;
        }
        return new SeatedPilot(chair, core, access);
    }

    /** Applies the unified trigger mask after validating the seated pilot. */
    public static boolean applyTrigger(ServerPlayer player, BlockPos chairPos, int heldMask, boolean releaseAll) {
        ServerLevel level = levelOf(player);
        if (level == null || !allowRequest(player)) {
            return false;
        }
        SeatedPilot pilot = requireSeatedPilot(level, player, chairPos);
        if (pilot == null) {
            return false;
        }
        if (releaseAll || !pilot.chair().isFireControlUnlocked()) {
            pilot.access().setFireControlArmed(false);
            pilot.access().clearPilotTriggers();
            return true;
        }
        pilot.access().setFireControlArmed(true);
        pilot.access().bindAuthenticatedPilot(player, level.getGameTime());
        pilot.access().setPilotTriggerMask(heldMask & TriggerGroup.ALL_MASK, level.getGameTime());
        return true;
    }

    /**
     * Applies one pilot aim packet. The target must be finite, inside the
     * crosshair range and reachable through the loaded portion of the path
     * without passing through a world/walker block. Unloaded chunks are never
     * queried by the ray clip and do not invalidate the virtual aim point. The
     * server derives the assist ray from its own copy of the pilot eye and this
     * validated point.
     */
    public static boolean applyAim(ServerPlayer player, BlockPos chairPos, boolean hasTarget, Vec3 target) {
        ServerLevel level = levelOf(player);
        if (level == null || !allowRequest(player)) {
            return false;
        }
        SeatedPilot pilot = requireSeatedPilot(level, player, chairPos);
        if (pilot == null) {
            return false;
        }
        Vec3 eye = player.getEyePosition();
        Vec3 direction;
        Vec3 aimPoint = null;
        if (hasTarget) {
            if (target == null || !finite(target)) {
                return false;
            }
            Vec3 delta = target.subtract(eye);
            double distanceSqr = delta.lengthSqr();
            double maxAcceptedRange = MAX_AIM_RANGE + AIM_RANGE_MOVEMENT_TOLERANCE;
            if (!(distanceSqr >= 1.0E-8D) || distanceSqr > maxAcceptedRange * maxAcceptedRange) {
                return false;
            }
            double distance = Math.sqrt(distanceSqr);
            Vec3 validatedTarget = distance > MAX_AIM_RANGE
                    ? eye.add(delta.scale(MAX_AIM_RANGE / distance)) : target;
            Vec3 clipEnd = loadedRayEnd(level, eye, validatedTarget);
            if (!eye.equals(clipEnd) && !clearLoadedRay(level, pilot.core(), eye, clipEnd)) {
                return false;
            }
            direction = delta.normalize();
            aimPoint = validatedTarget;
        } else {
            direction = player.getViewVector(1.0F);
            if (!finite(direction) || direction.lengthSqr() < 1.0E-8D) {
                return false;
            }
            direction = direction.normalize();
        }
        long now = level.getGameTime();
        if (pilot.chair().isFireControlUnlocked()) {
            pilot.access().bindAuthenticatedPilot(player, now);
        }
        pilot.access().setPilotAimInput(eye, direction, player.getUUID(), now);
        CombatWalkerAimPayload.applyAim(pilot.chair(), pilot.core(), pilot.access(), hasTarget,
                aimPoint == null ? Vec3.ZERO : aimPoint, now);
        return true;
    }

    /** Applies the chair fire-control insurance toggle for the seated pilot. */
    public static boolean applyChairConfig(ServerPlayer player, BlockPos chairPos, boolean fireControlUnlocked) {
        ServerLevel level = levelOf(player);
        if (level == null || !allowRequest(player)) {
            return false;
        }
        ControlChairBlockEntity chair = requireSeatedChair(level, player, chairPos);
        if (chair == null) {
            return false;
        }
        chair.setFireControlUnlocked(fireControlUnlocked);
        WalkerCoreBlockEntity core = CombatWalkerAimPayload.resolveChairWalker(level, chair);
        if (core instanceof CombatWalkerAccess access && access.isCombatWalker()) {
            access.setFireControlArmed(fireControlUnlocked);
        }
        return true;
    }

    /** Applies the chair crosshair-assist toggle for the seated pilot. */
    public static boolean applyChairAimMode(ServerPlayer player, BlockPos chairPos, boolean aimAssistEnabled) {
        ServerLevel level = levelOf(player);
        if (level == null || !allowRequest(player)) {
            return false;
        }
        ControlChairBlockEntity chair = requireSeatedChair(level, player, chairPos);
        if (chair == null) {
            return false;
        }
        WalkerCoreBlockEntity core = CombatWalkerAimPayload.resolveChairWalker(level, chair);
        CombatWalkerAccess access = core instanceof CombatWalkerAccess combatAccess
                && combatAccess.isCombatWalker() ? combatAccess : null;
        if (aimAssistEnabled && !WalkerEquipmentRules.hasAuxiliaryLock(core)) {
            chair.setAimAssistEnabled(false);
            if (access != null) {
                access.setAssistAimEnabled(false);
                access.clearAssistAim();
            }
            sendActionBar(player, Component.translatable(
                    "message.letitwalk_combat_walkers.aim_assist.requires_controller"));
            return false;
        }
        chair.setAimAssistEnabled(aimAssistEnabled);
        if (access != null) {
            access.setAssistAimEnabled(aimAssistEnabled);
            access.clearAssistAim();
        }
        sendActionBar(player, Component.translatable(aimAssistEnabled
                ? "message.letitwalk_combat_walkers.aim_assist.on"
                : "message.letitwalk_combat_walkers.aim_assist.off"));
        return true;
    }

    /** Cycles the seated pilot's walker radar mode (120 -> 180 -> 360 deg). */
    public static boolean cycleRadarMode(ServerPlayer player, BlockPos chairPos) {
        ServerLevel level = levelOf(player);
        if (level == null || !allowRequest(player)) {
            return false;
        }
        ControlChairBlockEntity chair = requireSeatedChair(level, player, chairPos);
        if (chair == null) {
            return false;
        }
        WalkerCoreBlockEntity core = CombatWalkerAimPayload.resolveChairWalker(level, chair);
        if (!(core instanceof CombatWalkerAccess access) || !access.isCombatWalker()) {
            return false;
        }
        if (!WalkerEquipmentRules.hasRadar(core)) {
            sendActionBar(player, Component.translatable(
                    "message.letitwalk_combat_walkers.radar.requires_controller"));
            return false;
        }
        WalkerWeaponState state = access.getOrCreateWeaponState();
        if (state == null) {
            return false;
        }
        RadarMode next = state.radarMode().next();
        if (!state.setRadarMode(next)) {
            return false;
        }
        core.setChanged();
        sendActionBar(player, Component.translatable("message.letitwalk_combat_walkers.radar_mode",
                (int) next.fovDegrees(), (int) Math.round(next.range())));
        return true;
    }

    private static void sendActionBar(ServerPlayer player, Component message) {
        if (player.connection != null) {
            player.displayClientMessage(message, true);
        }
    }

    /**
     * Applies controller settings only when the sender has
     * the matching controller menu open and it is still valid.
     */
    public static boolean applyControllerConfig(ServerPlayer player, BlockPos controllerPos,
                                                boolean constructionMode, boolean gaitOptimization,
                                                boolean rememberWalkKeys) {
        ServerLevel level = levelOf(player);
        if (level == null || !allowRequest(player)) {
            return false;
        }
        if (!(player.containerMenu instanceof CombatWalkerControllerMenu menu)
                || !menu.controllerPos().equals(controllerPos)
                || !menu.stillValid(player)
                || !level.getBlockState(controllerPos).is(ModRegistry.COMBAT_WALKER_CONTROLLER.get())) {
            return false;
        }
        WalkerCoreBlockEntity core = CombatWalkerControllerBlock.findWalkerCore(level, controllerPos);
        if (!(core instanceof CombatWalkerAccess access) || !access.isCombatWalker()) {
            return false;
        }
        access.setConstructionMode(constructionMode);
        WalkerPoseAccess.applyGaitOptimization(core, gaitOptimization);
        WalkerPoseAccess.applyRememberWalkKeys(core, rememberWalkKeys);
        return true;
    }

    /**
     * Applies held face outputs for the seated pilot. Only faces belonging to
     * this walker's connected Sable structure survive the whitelist; an empty
     * list is always allowed to clear the caller's own previous outputs.
     */
    public static boolean applyFaceActivation(ServerPlayer player, BlockPos chairPos, @Nullable List<FaceRef> faces) {
        ServerLevel level = levelOf(player);
        if (level == null || !allowRequest(player)) {
            return false;
        }
        List<FaceRef> requested = faces == null ? List.of() : faces;
        ChairFaceSignals.Owner owner = new ChairFaceSignals.Owner(player.getUUID(), chairPos);
        SeatedPilot pilot = requireSeatedPilot(level, player, chairPos);
        if (pilot == null) {
            if (requested.isEmpty()) {
                ChairFaceSignals.clear(level, owner);
            }
            return false;
        }
        Map<ChairFaceSignals.SignalFace, Integer> signals = new HashMap<>();
        for (FaceRef face : requested) {
            if (signals.size() >= FaceActivationPayload.MAX_FACES) {
                break;
            }
            if (face != null && FaceActivationPayload.isValidWalkerFace(level, pilot.chair(), face.pos())) {
                BlockPos source = face.pos().relative(face.face());
                signals.put(new ChairFaceSignals.SignalFace(source, face.face().getOpposite()), 15);
            }
        }
        ChairFaceSignals.setActive(level, owner, signals);
        return true;
    }

    /** Release the exact seat's inputs even if its block or link has already gone away. */
    public static void onSeatDismount(ServerPlayer player, ServerLevel oldLevel, BlockPos chairPos, UUID seatId) {
        UUID playerId = player.getUUID();
        PilotQueue.leave(playerId, seatId);
        ChairFaceSignals.clear(oldLevel, new ChairFaceSignals.Owner(playerId, chairPos));
        ChairRedstoneChannels.clear(oldLevel, new ChairRedstoneChannels.Owner(playerId, chairPos));
        PilotHudSession.endForSeat(playerId, chairPos);
    }

    /**
     * Applies wireless redstone outputs for the seated pilot. The request is
     * bounded, de-duplicated and every surviving pair contains only live,
     * plain single-item frequency stacks. An empty list clears the caller's
     * own previous outputs even after a forced dismount.
     */
    public static boolean applyRedstoneChannels(ServerPlayer player, BlockPos chairPos,
                                                @Nullable List<RedstoneChannelPair> channels) {
        ServerLevel level = levelOf(player);
        if (level == null || !allowRequest(player)) {
            return false;
        }
        List<RedstoneChannelPair> requested = channels == null ? List.of() : channels;
        ChairRedstoneChannels.Owner owner = new ChairRedstoneChannels.Owner(player.getUUID(), chairPos);
        if (requireSeatedPilot(level, player, chairPos) == null) {
            if (requested.isEmpty()) {
                ChairRedstoneChannels.clear(level, owner);
            }
            return false;
        }
        List<RedstoneChannelPair> allowed = new ArrayList<>();
        for (RedstoneChannelPair pair : requested) {
            if (allowed.size() >= RedstoneChannelPayload.MAX_CHANNELS) {
                break;
            }
            if (pair == null || pair.isEmpty()
                    || !allowedFrequencyStack(pair.first()) || !allowedFrequencyStack(pair.second())) {
                continue;
            }
            RedstoneChannelPair normalized = new RedstoneChannelPair(pair.first(), pair.second());
            if (!allowed.contains(normalized)) {
                allowed.add(normalized);
            }
        }
        ChairRedstoneChannels.setActive(level, owner, allowed);
        return true;
    }

    /** Drops the token bucket when a player disconnects. */
    public static void clearPlayer(UUID playerId) {
        REQUEST_BUCKETS.remove(playerId);
        PilotQueue.leave(playerId, null);
    }

    /** Drops all per-player buckets when the server stops. */
    public static void clearAll() {
        REQUEST_BUCKETS.clear();
        PilotQueue.clear();
    }

    @Nullable
    private static ServerLevel levelOf(@Nullable ServerPlayer player) {
        if (player == null || player.isRemoved() || !player.isAlive() || player.isSpectator()
                || !(player.level() instanceof ServerLevel level)) {
            return null;
        }
        return level;
    }

    public static boolean clearAimRay(ServerLevel level, WalkerCoreBlockEntity core, Vec3 eye, Vec3 target) {
        // A lock needs a verified path all the way to the entity, unlike a virtual aim point.
        return loadedRayEnd(level, eye, target).equals(target) && clearLoadedRay(level, core, eye, target);
    }

    private static boolean clearLoadedRay(ServerLevel level, WalkerCoreBlockEntity core, Vec3 eye, Vec3 target) {
        ClipContext clip = new ClipContext(eye, target, ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, CollisionContext.empty());
        Set<UUID> ownSubLevels = WalkerBodyFilter.subLevelIds(core);
        if (!ownSubLevels.isEmpty() && clip instanceof ClipContextExtension extension) {
            extension.sable$setSubLevelIgnoring(sub -> ownSubLevels.contains(sub.getUniqueId()));
        }
        HitResult hit = WalkerBodyFilter.toWorldHit(level, level.clip(clip));
        if (hit.getType() == HitResult.Type.BLOCK) {
            return hit.getLocation().distanceToSqr(eye) + AIM_RAY_TOLERANCE_SQR
                    >= target.distanceToSqr(eye);
        }
        return true;
    }

    public static Vec3 loadedRayEnd(ServerLevel level, Vec3 start, Vec3 end) {
        return loadedAimEnd(start, end, (x, z) -> level.getChunkSource().getChunkNow(x, z) != null);
    }

    @FunctionalInterface
    interface LoadedChunks {
        boolean contains(int x, int z);
    }

    /**
     * Use vanilla's ray traversal in chunk coordinates, including its corner
     * ordering and endpoint expansion. Sable targeting requires a real surface
     * hit before this endpoint. Entity targeting rejects any truncated path.
     */
    static Vec3 loadedAimEnd(Vec3 start, Vec3 end, LoadedChunks loaded) {
        Vec3 from = new Vec3(start.x / 16.0D, 0, start.z / 16.0D);
        Vec3 to = new Vec3(end.x / 16.0D, 0, end.z / 16.0D);
        if (from.equals(to)) {
            return loaded.contains((int) Math.floor(from.x), (int) Math.floor(from.z)) ? end : start;
        }
        return BlockGetter.traverseBlocks(from, to, loaded, (chunks, pos) -> {
            if (chunks.contains(pos.getX(), pos.getZ())) {
                return null;
            }
            // Entry into a chunk occurs once both horizontal axes are inside.
            double entry = Math.max(entryTime(from.x, to.x, pos.getX()),
                    entryTime(from.z, to.z, pos.getZ()));
            return entry <= CHUNK_CLIP_BACKOFF_PARAMETER ? start
                    : start.lerp(end, entry - CHUNK_CLIP_BACKOFF_PARAMETER);
        }, chunks -> end);
    }

    private static double entryTime(double from, double to, int chunk) {
        if (from == to) return Double.NEGATIVE_INFINITY;
        return ((to > from ? chunk : chunk + 1) - from) / (to - from);
    }

    private static boolean allowedFrequencyStack(ItemStack stack) {
        return stack.isEmpty() || stack.getCount() == 1;
    }

    private static boolean finite(Vec3 value) {
        return Double.isFinite(value.x) && Double.isFinite(value.y) && Double.isFinite(value.z);
    }

    static boolean allowRequest(ServerPlayer player) {
        RequestBucket bucket = REQUEST_BUCKETS.computeIfAbsent(player.getUUID(),
                ignored -> new RequestBucket(System.nanoTime()));
        return bucket.take(System.nanoTime());
    }

    private static final class RequestBucket {
        private double tokens = REQUEST_BURST;
        private long lastRefillNanos;

        private RequestBucket(long now) {
            this.lastRefillNanos = now;
        }

        private boolean take(long now) {
            long elapsed = Math.max(0L, now - lastRefillNanos);
            if (elapsed > 0L) {
                tokens = Math.min(REQUEST_BURST,
                        tokens + elapsed * (REQUEST_REFILL_PER_SECOND / 1.0E9D));
                lastRefillNanos = now;
            }
            if (tokens < 1.0D) {
                return false;
            }
            tokens -= 1.0D;
            return true;
        }
    }
}
