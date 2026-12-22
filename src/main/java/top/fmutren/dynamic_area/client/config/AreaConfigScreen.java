package top.fmutren.dynamic_area.client.config;

import java.util.function.Consumer;
import java.util.function.Function;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import top.fmutren.dynamic_area.Config;
import top.fmutren.dynamic_area.api.DynamicAreaApi;

/**
 * 灵动领域设置界面（可从模组列表的配置按钮进入）。
 * 滑块与开关会实时写入配置并即时生效，“完成”/关闭时保存配置并自动热重载 JSON 定义。
 */
@OnlyIn(Dist.CLIENT)
public class AreaConfigScreen extends Screen {
    private static final int ROW_HEIGHT = 18;
    private static final int ROW_STEP = 19;
    private static final int ROW_COUNT = 1;
    private static final int TOP_PADDING = 18;
    private static final int COLUMN_GAP = 6;

    private final Screen parent;
    private int panelWidth;
    private int left;
    private int top;
    private int col1;
    private int col2;
    private int colWidth;

    public AreaConfigScreen(Screen parent) {
        super(Component.translatable("dynamic_area.config.title"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        this.panelWidth = Math.min(360, this.width - 20);
        this.left = (this.width - this.panelWidth) / 2;
        this.colWidth = (this.panelWidth - COLUMN_GAP) / 2;
        this.col1 = this.left;
        this.col2 = this.left + this.colWidth + COLUMN_GAP;
        int contentHeight = TOP_PADDING + ROW_COUNT * ROW_STEP + 2 + 20 + 2 + 20 + 2 + 20;
        this.top = Math.max(2, (this.height - contentHeight) / 2);

        int y = this.top + TOP_PADDING;
        // 第 1 行：总开关、全局显示灵动区域
        this.addToggle(this.col1, y, this.colWidth, "dynamic_area.config.enabled",
                Config.values().enabled, Config::setEnabled);
        this.addToggle(this.col2, y, this.colWidth, "dynamic_area.config.global_area_display",
                Config.values().globalAreaDisplay, Config::setGlobalAreaDisplay);

        // 操作按钮：上岛信息配置 / 样式配置；交互配置；完成
        int buttonY = this.top + TOP_PADDING + ROW_COUNT * ROW_STEP + 2;
        int buttonWidth = (this.panelWidth - COLUMN_GAP) / 2;
        this.addRenderableWidget(Button.builder(Component.translatable("dynamic_area.config.island_info_menu"), button ->
                        this.minecraft.setScreen(new AreaIslandInfoScreen(this)))
                .bounds(this.left, buttonY, buttonWidth, 20).build());
        this.addRenderableWidget(Button.builder(Component.translatable("dynamic_area.config.style_menu"), button ->
                        this.minecraft.setScreen(new AreaStyleConfigScreen(this)))
                .bounds(this.left + buttonWidth + COLUMN_GAP, buttonY, buttonWidth, 20).build());
        int interactionY = buttonY + 22;
        this.addRenderableWidget(Button.builder(Component.translatable("dynamic_area.config.interaction_menu"), button ->
                        this.minecraft.setScreen(new AreaInteractionConfigScreen(this)))
                .bounds(this.left, interactionY, buttonWidth, 20).build());

        // 完成按钮
        int doneY = interactionY + 22;
        this.addRenderableWidget(Button.builder(Component.translatable("gui.done"), button -> this.onClose())
                .bounds(this.width / 2 - 60, doneY, 120, 20).build());
    }

    private void addToggle(int x, int y, int width, String labelKey, boolean value, Consumer<Boolean> setter) {
        this.addRenderableWidget(CycleButton.onOffBuilder(value).create(x, y, width, ROW_HEIGHT,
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
        DynamicAreaApi.reload();
        if (this.minecraft != null) {
            this.minecraft.setScreen(this.parent);
        }
    }

    static double round(double value, int decimals) {
        double factor = Math.pow(10.0, decimals);
        return Math.round(value * factor) / factor;
    }

    static int roundTo100(double value) {
        return (int) (Math.round(value / 100.0) * 100L);
    }

    /** 带标题与数值显示的滑块，样式配置二级菜单复用。 */
    static final class ValueSlider extends AbstractSliderButton {
        private final String labelKey;
        private final double min;
        private final double max;
        private final Function<Double, String> formatter;
        private final Consumer<Double> setter;

        ValueSlider(int x, int y, int width, int height, String labelKey, double min, double max, double value,
                    Function<Double, String> formatter, Consumer<Double> setter) {
            super(x, y, width, height, Component.empty(),
                    Mth.clamp((value - min) / (max - min), 0.0, 1.0));
            this.labelKey = labelKey;
            this.min = min;
            this.max = max;
            this.formatter = formatter;
            this.setter = setter;
            this.updateMessage();
        }

        @Override
        protected void updateMessage() {
            if (this.labelKey == null || this.formatter == null) {
                return;
            }
            double actual = this.min + this.value * (this.max - this.min);
            this.setMessage(Component.translatable(this.labelKey).append(": ").append(this.formatter.apply(actual)));
        }

        @Override
        protected void applyValue() {
            double actual = this.min + this.value * (this.max - this.min);
            if (this.setter != null) {
                this.setter.accept(actual);
            }
        }
    }
}
