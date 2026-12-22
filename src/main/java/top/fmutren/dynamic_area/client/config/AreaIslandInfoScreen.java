package top.fmutren.dynamic_area.client.config;

import java.util.function.Consumer;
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
 * “上岛信息配置”二级菜单：集中放置成就、配方解锁、Jade、药水、背包音乐、AE合成进度
 * 等上岛来源开关，以及药水颜色自定义入口。
 */
@OnlyIn(Dist.CLIENT)
public final class AreaIslandInfoScreen extends Screen {
    private static final int ROW_HEIGHT = 18;
    private static final int ROW_STEP = 19;
    private static final int TOP_PADDING = 22;
    private static final int COLUMN_GAP = 6;
    private static final int ROW_COUNT = 4;

    private final Screen parent;
    private int panelWidth;
    private int left;
    private int top;
    private int colWidth;

    public AreaIslandInfoScreen(Screen parent) {
        super(Component.translatable("dynamic_area.config.island_info_title"));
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
        // 第 1 行：成就、配方解锁
        this.addToggle(col1, y, "dynamic_area.config.intercept_achievements",
                Config.values().interceptAchievements, Config::setInterceptAchievements);
        this.addToggle(col2, y, "dynamic_area.config.intercept_recipes",
                Config.values().interceptRecipeToasts, Config::setInterceptRecipeToasts);
        y += ROW_STEP;

        // 第 2 行：Jade、药水
        this.addToggle(col1, y, "dynamic_area.config.jade_integration",
                Config.values().jadeIntegration, Config::setJadeIntegration);
        this.addToggle(col2, y, "dynamic_area.config.potion_effects",
                Config.values().potionEffects, Config::setPotionEffects);
        y += ROW_STEP;

        // 第 3 行：背包音乐、AE合成进度
        this.addToggle(col1, y, "dynamic_area.config.backpack_music",
                Config.values().backpackMusic, Config::setBackpackMusic);
        this.addToggle(col2, y, "dynamic_area.config.ae2_crafting_integration",
                Config.values().ae2CraftingIntegration, Config::setAe2CraftingIntegration);
        y += ROW_STEP;

        // 第 4 行：FTB任务、敌对神经网络
        this.addToggle(col1, y, "dynamic_area.config.ftb_quests_integration",
                Config.values().ftbQuestsIntegration, Config::setFtbQuestsIntegration);
        this.addToggle(col2, y, "dynamic_area.config.hostile_neural_networks_integration",
                Config.values().hostileNeuralNetworksIntegration, Config::setHostileNeuralNetworksIntegration);

        int buttonY = this.top + TOP_PADDING + ROW_COUNT * ROW_STEP + 2;
        this.addRenderableWidget(Button.builder(Component.translatable("dynamic_area.config.potion_menu"), button ->
                        this.minecraft.setScreen(new AreaPotionConfigScreen(this)))
                .bounds(col1, buttonY, this.colWidth, 20).build());
        this.addRenderableWidget(Button.builder(Component.translatable("dynamic_area.config.back"), button ->
                        this.onClose())
                .bounds(col2, buttonY, this.colWidth, 20).build());
    }

    private void addToggle(int x, int y, String labelKey, boolean value, Consumer<Boolean> setter) {
        this.addToggle(x, y, labelKey, value, setter, null);
    }

    private void addToggle(int x, int y, String labelKey, boolean value, Consumer<Boolean> setter,
                           String tooltipKey) {
        CycleButton<Boolean> toggle = CycleButton.onOffBuilder(value).create(x, y, this.colWidth, ROW_HEIGHT,
                Component.translatable(labelKey), (button, selected) -> setter.accept(selected));
        if (tooltipKey != null) {
            toggle.setTooltip(Tooltip.create(Component.translatable(tooltipKey)));
        }
        this.addRenderableWidget(toggle);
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
