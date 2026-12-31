package com.combatwalkers.autonomy;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.armament.compat.createbigcannons.CbcCannonMountCatalog;
import com.combatwalkers.armament.compat.createbigcannons.CbcMountProxyBlockEntity;
import com.combatwalkers.armament.compat.createbigcannons.CbcMountProxyRegistry;
import com.combatwalkers.armament.compat.createbigcannons.CbcOrdnanceSupply;
import com.combatwalkers.content.CannonMountInfo;
import com.combatwalkers.content.CombatWalkerWeaponProxyMenu;
import com.combatwalkers.content.RedstoneChannelPair;
import com.combatwalkers.iff.IffService;
import com.combatwalkers.network.CannonProxyLayoutPayload;
import dev.ryanhcode.sable.Sable;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.util.ArrayList;
import java.util.List;

import static com.combatwalkers.content.CombatWalkerWeaponProxyMenu.MAX_CANNONS;

/** The normal weapon menu owns slots and inventory sync. Only autonomous settings travel here. */
public record ComputerPayload(BlockPos computer, boolean walker, int bank, int total, List<Row> rows)
        implements CustomPacketPayload {
    public record Row(BlockPos proxy, CannonMountInfo info, RedstoneChannelPair frequency,
                      WeaponBinding.Rule rule, boolean pulse) {}
    public enum Action { SET_A, SET_B, CLEAR_A, CLEAR_B, NEXT_RULE, PREV_RULE, PULSE, AMMO, PROPELLANT }

    private static final Type<ComputerPayload> TYPE = new Type<>(ModRegistry.id("computer_page"));
    private static final StreamCodec<RegistryFriendlyByteBuf, ComputerPayload> CODEC = StreamCodec.of(
            (buf, page) -> {
                buf.writeBlockPos(page.computer);
                CannonProxyLayoutPayload.writeCannons(buf, page.cannons());
                page.writeSettings(buf);
            },
            buf -> readSettings(buf, buf.readBlockPos(), CannonProxyLayoutPayload.readCannons(buf)));

    @Override public Type<ComputerPayload> type() { return TYPE; }

    public List<CannonMountInfo> cannons() {
        return rows.stream().map(Row::info).toList();
    }

    public int banks() { return Math.max(1, Math.ceilDiv(total, MAX_CANNONS)); }

    public void writeSettings(RegistryFriendlyByteBuf buf) {
        buf.writeBoolean(walker);
        buf.writeVarInt(bank);
        buf.writeVarInt(total);
        for (var row : rows) {
            buf.writeBlockPos(row.proxy);
            ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, row.frequency.first());
            ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, row.frequency.second());
            buf.writeEnum(row.rule);
            buf.writeBoolean(row.pulse);
        }
    }

    public static ComputerPayload readSettings(RegistryFriendlyByteBuf buf, BlockPos computer, List<CannonMountInfo> infos) {
        boolean walker = buf.readBoolean();
        int bank = buf.readVarInt(), total = buf.readVarInt();
        List<Row> rows = new ArrayList<>();
        for (var info : infos) {
            rows.add(new Row(buf.readBlockPos(), info, new RedstoneChannelPair(
                    ItemStack.OPTIONAL_STREAM_CODEC.decode(buf), ItemStack.OPTIONAL_STREAM_CODEC.decode(buf)),
                    buf.readEnum(WeaponBinding.Rule.class), buf.readBoolean()));
        }
        return new ComputerPayload(computer, walker, bank, total, List.copyOf(rows));
    }

    // Include both positions so reordering, rebinding or switching menus cannot redirect a click.
    private record Edit(int menuId, BlockPos proxy, BlockPos mount, Action action) implements CustomPacketPayload {
        private static final Type<Edit> TYPE = new Type<>(ModRegistry.id("computer_edit"));
        private static final StreamCodec<RegistryFriendlyByteBuf, Edit> CODEC = StreamCodec.of(
                (buf, edit) -> {
                    buf.writeVarInt(edit.menuId);
                    buf.writeBlockPos(edit.proxy);
                    buf.writeBlockPos(edit.mount);
                    buf.writeEnum(edit.action);
                },
                buf -> new Edit(buf.readVarInt(), buf.readBlockPos(), buf.readBlockPos(), buf.readEnum(Action.class)));
        @Override public Type<Edit> type() { return TYPE; }
    }

    public static void send(int menuId, Row row, Action action) {
        PacketDistributor.sendToServer(new Edit(menuId, row.proxy, row.info.mountPos(), action));
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("2");
        registrar.playToClient(TYPE, CODEC, (page, context) -> context.enqueueWork(() -> {
            if (context.player().containerMenu instanceof CombatWalkerWeaponProxyMenu menu
                    && menu.computer() != null && menu.proxyPos().equals(page.computer)) menu.applyComputer(page);
        }));
        registrar.playToServer(Edit.TYPE, Edit.CODEC, (edit, context) -> context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)
                    || !(player.containerMenu instanceof CombatWalkerWeaponProxyMenu menu)
                    || menu.containerId != edit.menuId || menu.computer() == null
                    || edit.action == Action.AMMO || edit.action == Action.PROPELLANT) return;
            var page = menu.computer();
            for (int i = 0; i < page.rows.size(); i++) {
                Row row = page.rows.get(i);
                if (row.proxy.equals(edit.proxy) && row.info.mountPos().equals(edit.mount)) {
                    page.edit(player, menu, i, edit.action, menu.getCarried());
                    return;
                }
            }
        }));
    }

    static void open(ServerPlayer player, BlockPos pos) {
        if (canEdit(player, pos)) CombatWalkerWeaponProxyMenu.openComputer(player, pos);
    }

    public static boolean canEdit(ServerPlayer player, BlockPos pos) {
        var level = player.serverLevel();
        if (!player.mayBuild() || player.isSpectator() || !level.hasChunkAt(pos)
                || !(level.getBlockEntity(pos) instanceof AutonomousComputerBlockEntity)
                || !level.mayInteract(player, pos)) return false;
        Vec3 center = Vec3.atCenterOf(pos);
        var sub = Sable.HELPER.getContaining(level, pos);
        if (sub != null) center = sub.logicalPose().transformPosition(center);
        double reach = player.blockInteractionRange() + 1;
        return player.getEyePosition().distanceToSqr(center) <= reach * reach;
    }

    public static ComputerPayload snapshot(ServerLevel level, BlockPos computer, boolean walker, int requested) {
        var proxies = AutonomousFireControl.proxies(CbcMountProxyRegistry.snapshot(level),
                IffService.members(level, computer)).stream().map(CbcMountProxyRegistry.Entry::proxyPos)
                .filter(level::hasChunkAt).toList();
        var mounts = CbcCannonMountCatalog.listBound(level, proxies);
        int bank = Math.clamp(requested, 0, Math.max(0, Math.ceilDiv(mounts.size(), MAX_CANNONS) - 1));
        var rows = new ArrayList<Row>();
        for (var entry : mounts.entrySet().stream().skip((long) bank * MAX_CANNONS).limit(MAX_CANNONS).toList()) {
            if (!(level.getBlockEntity(entry.getKey()) instanceof CbcMountProxyBlockEntity proxy)) continue;
            var binding = WeaponBinding.read(proxy, level.registryAccess());
            var info = entry.getValue().withFilter(binding.ammo()).withPropellantFilter(binding.propellant());
            rows.add(new Row(entry.getKey(), info, binding.frequency(), binding.rule(), binding.pulse()));
        }
        return new ComputerPayload(computer, walker, bank, mounts.size(), List.copyOf(rows));
    }

    public void refresh(ServerPlayer player, CombatWalkerWeaponProxyMenu menu, int requested) {
        var next = snapshot(player.serverLevel(), computer, walker, requested);
        if (!equals(next)) {
            menu.applyComputer(next);
            PacketDistributor.sendToPlayer(player, next);
            menu.broadcastChanges();
        }
    }

    public void edit(ServerPlayer player, CombatWalkerWeaponProxyMenu menu, int index, Action action, ItemStack cursor) {
        if (index < 0 || index >= rows.size() || !menu.stillValid(player)) return;
        var row = rows.get(index);
        var level = player.serverLevel();
        if (!(level.getBlockEntity(computer) instanceof AutonomousComputerBlockEntity controller)
                || !level.hasChunkAt(row.proxy) || !level.mayInteract(player, row.proxy)
                || !(level.getBlockEntity(row.proxy) instanceof CbcMountProxyBlockEntity proxy)
                || !proxy.isBoundTo(row.info.mountPos()) || !proxy.isAcceptingControl()
                || IffService.members(level, computer).isEmpty()
                || !IffService.members(level, computer).equals(IffService.members(level, row.proxy))) return;
        var old = WeaponBinding.read(proxy, level.registryAccess());
        var pair = old.frequency();
        var rule = old.rule();
        boolean pulse = old.pulse();
        ItemStack ammo = old.ammo(), propellant = old.propellant();
        ItemStack item = RedstoneChannelPair.normalize(cursor);
        switch (action) {
            case SET_A, CLEAR_A -> pair = new RedstoneChannelPair(action == Action.CLEAR_A ? ItemStack.EMPTY : item, pair.second());
            case SET_B, CLEAR_B -> pair = new RedstoneChannelPair(pair.first(), action == Action.CLEAR_B ? ItemStack.EMPTY : item);
            case PREV_RULE, NEXT_RULE -> {
                if (pair.isEmpty()) return;
                var rules = WeaponBinding.Rule.values();
                rule = rules[Math.floorMod(rule.ordinal() + (action == Action.NEXT_RULE ? 1 : -1), rules.length)];
            }
            case PULSE -> pulse = !pulse;
            case AMMO -> {
                if (!item.isEmpty() && (!CbcCannonMountCatalog.isValidCannonAmmo(row.info, item)
                        || row.info.family() == CannonMountInfo.Family.BIG_CANNON && !CbcOrdnanceSupply.isGuidedShell(item))) {
                    player.displayClientMessage(Component.translatable("gui.letitwalk_combat_walkers.computer.invalid_ammo"), true);
                    return;
                }
                ammo = item;
            }
            case PROPELLANT -> {
                if (row.info.family() != CannonMountInfo.Family.BIG_CANNON
                        || !item.isEmpty() && !CbcCannonMountCatalog.isValidCannonPropellant(row.info, item)) return;
                propellant = item;
            }
        }
        if (pair.isEmpty()) rule = WeaponBinding.Rule.OFF;
        if (old.rule() == rule && old.pulse() == pulse && old.frequency().equals(pair)
                && ItemStack.matches(old.ammo(), ammo) && ItemStack.matches(old.propellant(), propellant)) return;
        var next = new WeaponBinding(pair, rule, pulse, ammo, propellant);
        next.write(proxy, level.registryAccess());
        controller.control.changed(level, row.proxy, next);
        refresh(player, menu, bank);
    }
}
