package top.fmutren.dynamic_area.client.config;

import java.util.function.Consumer;
import java.util.function.Function;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import top.fmutren.dynamic_area.Config;

/**
 * “样式配置”二级菜单：集中放置背景不透明度、整体缩放、动画速度、偏移、圆角等滑块，
 * 以及“禁用药水主岛”“始终显示药水岛”“AE2界面兼容”等开关。
 */
@OnlyIn(Dist.CLIENT)
public final class AreaStyleConfigScreen extends Screen {
    private static final int ROW_HEIGHT = 18;
    private static final int ROW_STEP = 19;
    private static final int TOP_PADDING = 22;
    private static final int COLUMN_GAP = 6;
    private static final int ROW_COUNT = 6;

    private final Screen parent;
    private int panelWidth;
    private int left;
    private int top;
    private int colWidth;

    public AreaStyleConfigScreen(Screen parent) {
        super(Component.translatable("dynamic_area.config.style_title"));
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
        // 第 1 行：背景不透明度、整体缩放
        this.addSlider(col1, y, "dynamic_area.config.background_opacity",
                0.20, 1.0, Config.values().backgroundOpacity,
                value -> String.format("%d%%", Math.round(value * 100.0)),
                value -> Config.setBackgroundOpacity(AreaConfigScreen.round(value, 2)));
        this.addSlider(col2, y, "dynamic_area.config.scale",
                0.75, 1.50, Config.values().scale,
                value -> String.format("%.2fx", value),
                value -> Config.setScale(AreaConfigScreen.round(value, 2)));
        y += ROW_STEP;

        // 第 2 行：动画速度、默认显示时长
        this.addSlider(col1, y, "dynamic_area.config.animation_speed",
                0.50, 2.00, Config.values().animationSpeed,
                value -> String.format("%.2fx", value),
                value -> Config.setAnimationSpeed(AreaConfigScreen.round(value, 2)));
        this.addSlider(col2, y, "dynamic_area.config.default_duration",
                1000.0, 30000.0, Config.values().defaultDurationMs,
                value -> String.format("%.1fs", value / 1000.0),
                value -> Config.setDefaultDurationMs(AreaConfigScreen.roundTo100(value)));
        y += ROW_STEP;

        // 第 3 行：水平偏移、顶部偏移
        this.addSlider(col1, y, "dynamic_area.config.offset_x",
                -200.0, 200.0, Config.values().offsetX,
                value -> String.format("%dpx", Math.round(value)),
                value -> Config.setOffsetX((int) Math.round(value)));
        this.addSlider(col2, y, "dynamic_area.config.offset_y",
                0.0, 100.0, Config.values().offsetY,
                value -> String.format("%dpx", Math.round(value)),
                value -> Config.setOffsetY((int) Math.round(value)));
        y += ROW_STEP;

        // 第 4 行：圆角半径、成就显示时长
        this.addSlider(col1, y, "dynamic_area.config.corner_radius",
                4.0, 40.0, Config.values().cornerRadius,
                value -> String.format("%dpx", Math.round(value)),
                value -> Config.setCornerRadius((int) Math.round(value)));
        this.addSlider(col2, y, "dynamic_area.config.achievement_duration",
                1000.0, 30000.0, Config.values().achievementDurationMs,
                value -> String.format("%.1fs", value / 1000.0),
                value -> Config.setAchievementDurationMs(AreaConfigScreen.roundTo100(value)));
        y += ROW_STEP;

        // 第 5 行：禁用药水主岛、始终显示药水岛（后者仅在前者开启时可用）
        this.addRenderableWidget(CycleButton.onOffBuilder(Config.values().disablePotionMainIsland).create(
                col1, y, this.colWidth, ROW_HEIGHT,
                Component.translatable("dynamic_area.config.disable_potion_main_island"),
                (button, selected) -> {
                    Config.setDisablePotionMainIsland(selected);
                    this.rebuildWidgets();
                }));
        CycleButton<Boolean> alwaysShowButton = CycleButton.onOffBuilder(Config.potionSideQueueEnabled()).create(
                col2, y, this.colWidth, ROW_HEIGHT,
                Component.translatable("dynamic_area.config.always_show_potion_islands"),
                (button, selected) -> Config.setAlwaysShowPotionIslands(selected));
        alwaysShowButton.active = Config.values().disablePotionMainIsland;
        this.addRenderableWidget(alwaysShowButton);
        y += ROW_STEP;

        // 第 6 行：子岛显示数量、AE2界面兼容
        this.addSlider(col1, y, "dynamic_area.config.sub_island_count",
                0.0, Config.MAX_VISIBLE_SUB_ISLANDS, Config.values().subIslandCount,
                value -> String.format("%d", Math.round(value)),
                value -> Config.setSubIslandCount((int) Math.round(value)));
        CycleButton<Boolean> ae2Toggle = CycleButton.onOffBuilder(Config.values().ae2TerminalCompatibility).create(
                col2, y, this.colWidth, ROW_HEIGHT,
                Component.translatable("dynamic_area.config.ae2_terminal_compatibility"),
                (button, selected) -> Config.setAe2TerminalCompatibility(selected));
        ae2Toggle.setTooltip(Tooltip.create(
                Component.translatable("dynamic_area.config.ae2_terminal_compatibility.tooltip")));
        this.addRenderableWidget(ae2Toggle);

        int buttonY = this.top + TOP_PADDING + ROW_COUNT * ROW_STEP + 2;
        this.addRenderableWidget(Button.builder(Component.translatable("dynamic_area.config.back"), button ->
                        this.onClose())
                .bounds(this.width / 2 - 60, buttonY, 120, 20).build());
    }

    private void addSlider(int x, int y, String labelKey, double min, double max, double value,
                           Function<Double, String> formatter, Consumer<Double> setter) {
        this.addRenderableWidget(new AreaConfigScreen.ValueSlider(x, y, this.colWidth, ROW_HEIGHT, labelKey,
                min, max, value, formatter, setter));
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
