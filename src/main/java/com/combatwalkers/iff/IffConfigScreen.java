package com.combatwalkers.iff;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

final class IffConfigScreen extends Screen {
    private static final int WIDTH = 282;
    private static final int HEIGHT = 202;
    private final IffConfigPayload config;
    private EditBox own;
    private EditBox friends;
    private EditBox enemies;
    private Button done;
    private int left, top;

    private IffConfigScreen(IffConfigPayload config) {
        super(Component.translatable("block.letitwalk_combat_walkers.iff_controller"));
        this.config = config;
    }

    static void open(IffConfigPayload config) {
        Minecraft.getInstance().setScreen(new IffConfigScreen(config));
    }

    private static Component label(String key) {
        return Component.translatable("gui.letitwalk_combat_walkers.iff." + key);
    }

    @Override
    protected void init() {
        left = (width - WIDTH) / 2;
        top = (height - HEIGHT) / 2;
        own = field(39, "channel", own == null ? config.channel() : own.getValue(), 5);
        friends = field(76, "whitelist", friends == null ? config.whitelist() : friends.getValue(), IffChannels.MAX_TEXT);
        enemies = field(113, "blacklist", enemies == null ? config.blacklist() : enemies.getValue(), IffChannels.MAX_TEXT);
        done = addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, button -> {
            PacketDistributor.sendToServer(new IffConfigPayload(config.pos(), own.getValue(),
                    friends.getValue(), enemies.getValue()));
            onClose();
        }).bounds(left + 12, top + 171, 125, 20).build());
        addRenderableWidget(Button.builder(CommonComponents.GUI_CANCEL, button -> onClose())
                .bounds(left + 145, top + 171, 125, 20).build());
        validateChannels();
    }

    private EditBox field(int y, String key, String value, int maxLength) {
        EditBox box = new EditBox(font, left + 13, top + y, WIDTH - 26, 18, label(key));
        box.setMaxLength(maxLength);
        box.setValue(value);
        box.setResponder(ignored -> validateChannels());
        return addRenderableWidget(box);
    }

    private void validateChannels() {
        done.active = IffChannels.parse(own.getValue(), friends.getValue(), enemies.getValue()) != null;
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(graphics, mouseX, mouseY, partialTick);
        graphics.fill(left, top, left + WIDTH, top + HEIGHT, 0xF1121924);
        graphics.renderOutline(left, top, WIDTH, HEIGHT, 0xFF51647C);
        graphics.drawString(font, title, left + 12, top + 9, 0xFFECF4FF);
        graphics.drawString(font, label("channel"), left + 12, top + 26, 0xFFE5EAFA);
        graphics.drawString(font, label("whitelist"), left + 12, top + 63, 0xFF79B9FF);
        graphics.drawString(font, label("blacklist"), left + 12, top + 100, 0xFF69F58F);
        graphics.drawWordWrap(font, label(done.active ? "hint" : "invalid"), left + 12, top + 137,
                WIDTH - 24, done.active ? 0xFFBACBDC : 0xFFFFAA85);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
