package com.combatwalkers.iff;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.Arrays;
import java.util.stream.Collectors;

final class IffConfigScreen extends Screen {
    private static final int WIDTH = 282;
    private static final int HEIGHT = 234;
    private static final int LEARNED_PER_PAGE = 4;
    private final IffConfigPayload config;
    private EditBox own;
    private EditBox displayName;
    private EditBox friends;
    private EditBox enemies;
    private boolean clearLearned;
    private int learnedPage;
    private Button previous, next, clear;
    private Button done;
    private int left, top;

    private IffConfigScreen(IffConfigPayload config) {
        super(Component.translatable("block.letitwalk_combat_walkers.iff_controller"));
        this.config = config;
    }

    static void open(IffConfigPayload config) {
        Minecraft.getInstance().setScreen(new IffConfigScreen(config));
    }

    private static Component label(String key, Object... args) {
        return Component.translatable("gui.letitwalk_combat_walkers.iff." + key, args);
    }

    @Override
    protected void init() {
        left = (width - WIDTH) / 2;
        top = (height - HEIGHT) / 2;
        own = field(13, 39, 72, "channel", own == null ? config.channel() : own.getValue(), 5);
        displayName = field(97, 39, WIDTH - 110, "name",
                displayName == null ? config.displayName() : displayName.getValue(), IffService.MAX_NAME_LENGTH);
        friends = field(13, 76, WIDTH - 26, "whitelist",
                friends == null ? config.whitelist() : friends.getValue(), IffChannels.MAX_TEXT);
        enemies = field(13, 113, WIDTH - 26, "blacklist",
                enemies == null ? config.blacklist() : enemies.getValue(), IffChannels.MAX_TEXT);
        previous = addRenderableWidget(Button.builder(Component.literal("<"), button -> {
            learnedPage--;
            updateLearned();
        }).bounds(left + 12, top + 149, 18, 18).build());
        next = addRenderableWidget(Button.builder(Component.literal(">"), button -> {
            learnedPage++;
            updateLearned();
        }).bounds(left + 187, top + 149, 18, 18).build());
        clear = addRenderableWidget(Button.builder(label("clear"), button -> {
            clearLearned = !clearLearned;
            updateLearned();
        }).bounds(left + 208, top + 149, 62, 18).build());
        updateLearned();
        done = addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, button -> {
            PacketDistributor.sendToServer(new IffConfigPayload(config.pos(), own.getValue(),
                    friends.getValue(), enemies.getValue(), displayName.getValue(), new int[0], clearLearned));
            onClose();
        }).bounds(left + 12, top + 203, 125, 20).build());
        addRenderableWidget(Button.builder(CommonComponents.GUI_CANCEL, button -> onClose())
                .bounds(left + 145, top + 203, 125, 20).build());
        validateChannels();
    }

    private void updateLearned() {
        previous.active = !clearLearned && learnedPage > 0;
        next.active = !clearLearned && (learnedPage + 1) * LEARNED_PER_PAGE < config.learned().length;
        clear.active = config.learned().length != 0;
        clear.setMessage(label(clearLearned ? "undo" : "clear"));
    }

    private Component learnedText() {
        if (clearLearned) return label("will_clear");
        if (config.learned().length == 0) return label("empty");
        int start = learnedPage * LEARNED_PER_PAGE;
        int end = Math.min(start + LEARNED_PER_PAGE, config.learned().length);
        return Component.literal(Arrays.stream(config.learned(), start, end)
                .mapToObj(Integer::toString).collect(Collectors.joining(", ")));
    }

    private EditBox field(int x, int y, int width, String key, String value, int maxLength) {
        EditBox box = new EditBox(font, left + x, top + y, width, 18, label(key));
        box.setMaxLength(maxLength);
        box.setValue(value);
        box.setResponder(ignored -> validateChannels());
        return addRenderableWidget(box);
    }

    private void validateChannels() {
        done.active = IffChannels.parse(own.getValue(), friends.getValue(), enemies.getValue(), displayName.getValue()) != null;
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(graphics, mouseX, mouseY, partialTick);
        graphics.fill(left, top, left + WIDTH, top + HEIGHT, 0xF1121924);
        graphics.renderOutline(left, top, WIDTH, HEIGHT, 0xFF51647C);
        graphics.drawString(font, title, left + 12, top + 9, 0xFFECF4FF);
        graphics.drawString(font, label("channel"), left + 12, top + 26, 0xFFE5EAFA);
        graphics.drawString(font, label("name"), left + 96, top + 26, 0xFFE5EAFA);
        graphics.drawString(font, label("whitelist"), left + 12, top + 63, 0xFF79B9FF);
        graphics.drawString(font, label("blacklist"), left + 12, top + 100, 0xFF69F58F);
        int pages = Math.max(1, Math.ceilDiv(config.learned().length, LEARNED_PER_PAGE));
        graphics.drawString(font, label("learned", learnedPage + 1, pages), left + 12, top + 136, 0xFF69F58F);
        graphics.fill(left + 33, top + 149, left + 184, top + 167, 0xFF0B0F14);
        graphics.drawCenteredString(font, learnedText(), left + 108, top + 154,
                clearLearned ? 0xFFFFAA85 : 0xFFE5EAFA);
        graphics.drawWordWrap(font, label(done.active ? "hint" : "invalid"), left + 12, top + 173,
                WIDTH - 24, done.active ? 0xFFBACBDC : 0xFFFFAA85);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
