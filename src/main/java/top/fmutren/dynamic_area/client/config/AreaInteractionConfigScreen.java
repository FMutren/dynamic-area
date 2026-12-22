package top.fmutren.dynamic_area.client.config;

import java.util.function.Consumer;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.controls.KeyBindsScreen;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import top.fmutren.dynamic_area.Config;
import top.fmutren.dynamic_area.ToggleMode;

/**
 * “交互逻辑配置”二级菜单：集中放置详细切换模式、F3 隐藏、反转切换逻辑、
 * 切歌需选中岛以及按键绑定入口。
 */
@OnlyIn(Dist.CLIENT)
public final class AreaInteractionConfigScreen extends Screen {
    private static final int ROW_HEIGHT = 18;
    private static final int ROW_STEP = 19;
    private static final int TOP_PADDING = 22;
    private static final int COLUMN_GAP = 6;
    private static final int ROW_COUNT = 2;

    private final Screen parent;
    private int panelWidth;
    private int left;
    private int top;
    private int colWidth;

    public AreaInteractionConfigScreen(Screen parent) {
        super(Component.translatable("dynamic_area.config.interaction_title"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        this.panelWidth = Math.min(360, this.width - 20);
        this.left = (this.width - this.panelWidth) / 2;
        this.colWidth = (this.panelWidth - COLUMN_GAP) / 2;
        int col1 = this.left;
        int col2 = this.left + this.colWidth + COLUMN_GAP;
        int contentHeight = TOP_PADDING + ROW_COUNT * ROW_STEP + 2 + 20;
        this.top = Math.max(2, (this.height - contentHeight) / 2);

        int y = this.top + TOP_PADDING;
        // 第 1 行：切歌需选中岛、F3 调试时隐藏
        this.addToggle(col1, y, "dynamic_area.config.music_switch_needs_selection",
                Config.values().musicSwitchNeedsSelection, Config::setMusicSwitchNeedsSelection);
        this.addToggle(col2, y, "dynamic_area.config.hide_in_debug",
                Config.values().hideInDebug, Config::setHideInDebug);
        y += ROW_STEP;

        // 第 2 行：反转 ←/→ 切换逻辑、详细切换模式
        this.addToggle(col1, y, "dynamic_area.config.swap_navigation_logic",
                Config.values().swapNavigationLogic, Config::setSwapNavigationLogic);
        this.addRenderableWidget(CycleButton.<ToggleMode>builder(mode -> Component.translatable(
                        mode == ToggleMode.HOLD
                                ? "dynamic_area.config.mode.hold"
                                : "dynamic_area.config.mode.toggle"))
                .withValues(ToggleMode.values())
                .withInitialValue(Config.values().toggleMode)
                .create(col2, y, this.colWidth, ROW_HEIGHT,
                        Component.translatable("dynamic_area.config.toggle_mode"),
                        (button, mode) -> Config.setToggleMode(mode)));

        int buttonY = this.top + TOP_PADDING + ROW_COUNT * ROW_STEP + 2;
        this.addRenderableWidget(Button.builder(Component.translatable("dynamic_area.config.key_binds"), button ->
                        this.minecraft.setScreen(new KeyBindsScreen(this, this.minecraft.options)))
                .bounds(col1, buttonY, this.colWidth, 20).build());
        this.addRenderableWidget(Button.builder(Component.translatable("dynamic_area.config.back"), button ->
                        this.onClose())
                .bounds(col2, buttonY, this.colWidth, 20).build());
    }

    private void addToggle(int x, int y, String labelKey, boolean value, Consumer<Boolean> setter) {
        this.addRenderableWidget(CycleButton.onOffBuilder(value).create(x, y, this.colWidth, ROW_HEIGHT,
                Component.translatable(labelKey), (button, selected) -> setter.accept(selected)));
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        graphics.drawCenteredString(this.font, this.title, this.width / 2, this.top, 0xFFFFFFFF);
    }

    @Override
    public void onClose() {
        Config.save();
        if (this.minecraft != null) {
            this.minecraft.setScreen(this.parent);
        }
    }
}
