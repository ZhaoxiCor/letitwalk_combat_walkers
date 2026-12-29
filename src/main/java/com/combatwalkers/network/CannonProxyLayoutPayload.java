package com.combatwalkers.network;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.content.CannonMountInfo;
import com.combatwalkers.content.AimSource;
import com.combatwalkers.content.CombatWalkerWeaponProxyMenu;
import com.combatwalkers.content.FireAssignment;
import io.netty.handler.codec.DecoderException;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Server -&gt; client: the live assembled-cannon directory and configuration of
 * one weapon proxy, shown by the cannon page of an open weapon proxy menu
 * (PLAN 5.4 / S3).
 *
 * <p>The list is sorted by mount position and truncated to
 * {@link #MAX_CANNONS} entries. The same per-cannon encoding is reused at the
 * tail of the menu open data buffer (after the legacy four fields), so the
 * client menu and later layout updates always decode identical entries.</p>
 *
 * <p>The legacy {@link WeaponProxyLayoutPayload} stays unchanged and keeps
 * carrying the hand/mounted layout. The client only applies this payload when
 * its currently open menu is bound to the same {@code proxyPos}.</p>
 */
public record CannonProxyLayoutPayload(BlockPos proxyPos, List<CannonMountInfo> cannons)
        implements CustomPacketPayload {
    /** Maximum number of cannon rows a proxy page displays. */
    public static final int MAX_CANNONS = CombatWalkerWeaponProxyMenu.MAX_CANNONS;
    /** Upper bound of an encoded cannon material id, in characters. */
    public static final int MAX_MATERIAL_ID_LENGTH = 128;

    public static final Type<CannonProxyLayoutPayload> TYPE =
            new Type<>(ModRegistry.id("cannon_proxy_layout"));

    public static final StreamCodec<RegistryFriendlyByteBuf, CannonProxyLayoutPayload> STREAM_CODEC =
            StreamCodec.of(CannonProxyLayoutPayload::encode, CannonProxyLayoutPayload::decode);

    public CannonProxyLayoutPayload {
        Objects.requireNonNull(proxyPos, "proxyPos");
        Objects.requireNonNull(cannons, "cannons");
        proxyPos = proxyPos.immutable();
        // Never put more than eight rows on the wire, even if a caller passes the full catalog.
        cannons = cannons.size() <= MAX_CANNONS
                ? List.copyOf(cannons)
                : List.copyOf(cannons.subList(0, MAX_CANNONS));
    }

    private static void encode(RegistryFriendlyByteBuf buf, CannonProxyLayoutPayload payload) {
        BlockPos.STREAM_CODEC.encode(buf, payload.proxyPos());
        writeCannons(buf, payload.cannons());
    }

    private static CannonProxyLayoutPayload decode(RegistryFriendlyByteBuf buf) {
        BlockPos proxyPos = BlockPos.STREAM_CODEC.decode(buf);
        return new CannonProxyLayoutPayload(proxyPos, readCannons(buf));
    }

    /**
     * Writes a cannon list (count followed by each entry, at most
     * {@link #MAX_CANNONS} entries). Shared with the weapon proxy menu open
     * data, which appends this block after its legacy fields.
     */
    public static void writeCannons(RegistryFriendlyByteBuf buf, List<CannonMountInfo> cannons) {
        int count = Math.min(cannons.size(), MAX_CANNONS);
        buf.writeVarInt(count);
        for (int i = 0; i < count; i++) {
            writeCannon(buf, cannons.get(i));
        }
    }

    /** Reads the block written by {@link #writeCannons(RegistryFriendlyByteBuf, List)}. */
    public static List<CannonMountInfo> readCannons(RegistryFriendlyByteBuf buf) {
        int count = buf.readVarInt();
        if (count < 0 || count > MAX_CANNONS) {
            throw new DecoderException("Too many proxy cannons: " + count);
        }
        List<CannonMountInfo> result = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            result.add(readCannon(buf));
        }
        return List.copyOf(result);
    }

    private static void writeCannon(RegistryFriendlyByteBuf buf, CannonMountInfo info) {
        BlockPos.STREAM_CODEC.encode(buf, info.mountPos());
        buf.writeVarInt(info.family().ordinal());
        buf.writeUtf(info.materialId().toString(), MAX_MATERIAL_ID_LENGTH);
        buf.writeVarInt(info.barrelCount());
        buf.writeVarInt(info.chamberCount());
        buf.writeVarInt(info.muzzleCount());
        buf.writeVarInt(info.breechCount());
        buf.writeVarInt(info.recoilSpringCount());
        buf.writeVarInt(info.breechKind().ordinal());
        buf.writeBoolean(info.autoLoadable());
        buf.writeVarInt(info.effectiveAssignment().wireId());
        buf.writeVarInt(info.aimSource().wireId());
        ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, info.ammoFilter());
        ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, info.propellantFilter());
        buf.writeBoolean(info.fixedMount());
    }

    private static CannonMountInfo readCannon(RegistryFriendlyByteBuf buf) {
        BlockPos mountPos = BlockPos.STREAM_CODEC.decode(buf);
        CannonMountInfo.Family[] families = CannonMountInfo.Family.values();
        int familyOrdinal = buf.readVarInt();
        if (familyOrdinal < 0 || familyOrdinal >= families.length) {
            throw new DecoderException("Unknown cannon family ordinal: " + familyOrdinal);
        }
        CannonMountInfo.Family family = families[familyOrdinal];
        String materialString = buf.readUtf(MAX_MATERIAL_ID_LENGTH);
        ResourceLocation materialId = ResourceLocation.tryParse(materialString);
        if (materialId == null) {
            throw new DecoderException("Invalid cannon material id: " + materialString);
        }
        int barrelCount = readNonNegative(buf, "barrelCount");
        int chamberCount = readNonNegative(buf, "chamberCount");
        int muzzleCount = readNonNegative(buf, "muzzleCount");
        int breechCount = readNonNegative(buf, "breechCount");
        int recoilSpringCount = readNonNegative(buf, "recoilSpringCount");
        CannonMountInfo.BreechKind[] breechKinds = CannonMountInfo.BreechKind.values();
        int breechKindOrdinal = buf.readVarInt();
        if (breechKindOrdinal < 0 || breechKindOrdinal >= breechKinds.length) {
            throw new DecoderException("Unknown cannon breech kind ordinal: " + breechKindOrdinal);
        }
        CannonMountInfo.BreechKind breechKind = breechKinds[breechKindOrdinal];
        boolean autoLoadable = buf.readBoolean();
        int wireId = buf.readVarInt();
        FireAssignment assignment = FireAssignment.byWireId(wireId);
        if (assignment == null) {
            throw new DecoderException("Unknown fire assignment wire id: " + wireId);
        }
        if (!assignment.isAllowedFor(family)) {
            throw new DecoderException("Fire assignment " + assignment.serializedName()
                    + " is not legal for cannon family " + family);
        }
        int aimWireId = buf.readVarInt();
        AimSource aimSource = AimSource.byWireId(aimWireId);
        if (aimSource == null) {
            throw new DecoderException("Unknown aim source wire id: " + aimWireId);
        }
        if (!aimSource.isAllowedFor(family)) {
            throw new DecoderException("Aim source " + aimSource.serializedName()
                    + " is not legal for cannon family " + family);
        }
        ItemStack ammoFilter = ItemStack.OPTIONAL_STREAM_CODEC.decode(buf);
        ItemStack propellantFilter = ItemStack.OPTIONAL_STREAM_CODEC.decode(buf);
        boolean fixedMount = buf.readBoolean();
        try {
            return new CannonMountInfo(mountPos, family, materialId, barrelCount, chamberCount, muzzleCount,
                    breechCount, recoilSpringCount, breechKind, autoLoadable, assignment, ammoFilter,
                    propellantFilter, aimSource, fixedMount);
        } catch (IllegalArgumentException ex) {
            throw new DecoderException("Invalid cannon mount entry: " + ex.getMessage(), ex);
        }
    }

    private static int readNonNegative(RegistryFriendlyByteBuf buf, String name) {
        int value = buf.readVarInt();
        if (value < 0) {
            throw new DecoderException("Negative " + name + ": " + value);
        }
        return value;
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("2");
        registrar.playToClient(TYPE, STREAM_CODEC, CannonProxyLayoutPayload::handle);
    }

    private static void handle(CannonProxyLayoutPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> CombatWalkerWeaponProxyMenu.acceptCannonLayout(
                context.player(), payload.proxyPos(), payload.cannons()));
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
