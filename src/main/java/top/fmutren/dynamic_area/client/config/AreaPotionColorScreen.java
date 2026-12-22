package top.fmutren.dynamic_area.client.config;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffect;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import top.fmutren.dynamic_area.Config;
import top.fmutren.dynamic_area.api.AreaDraw;

/**
 * 单个药水效果的颜色编辑界面：RGB 滑块 + 恢复默认颜色。
 */
@OnlyIn(Dist.CLIENT)
public final class AreaPotionColorScreen extends Screen {
    private final Screen parent;
    private final ResourceLocation effectId;
    private final Holder<MobEffect> holder;
    private final int defaultColor;
    private int currentColor;

    public AreaPotionColorScreen(Screen parent, ResourceLocation effectId, Holder<MobEffect> holder) {
        super(Component.translatable("dynamic_area.potion.color_title"));
        this.parent = parent;
        this.effectId = effectId;
        this.holder = holder;
        this.defaultColor = 0xFF000000 | (holder.value().getColor() & 0x00FFFFFF);
        this.currentColor = Config.potionColor(effectId, this.defaultColor);
    }

    @Override
    protected void init() {
        int sliderWidth = Math.min(240, this.width - 40);
        int sliderX = (this.width - sliderWidth) / 2;
        int sliderY = 80;
        this.addRenderableWidget(new ChannelSlider(sliderX, sliderY, sliderWidth, 20, "R",
                (this.currentColor >> 16) & 0xFF, value -> this.setChannel(0, value)));
        this.addRenderableWidget(new ChannelSlider(sliderX, sliderY + 26, sliderWidth, 20, "G",
                (this.currentColor >> 8) & 0xFF, value -> this.setChannel(1, value)));
        this.addRenderableWidget(new ChannelSlider(sliderX, sliderY + 52, sliderWidth, 20, "B",
                this.currentColor & 0xFF, value -> this.setChannel(2, value)));

        int buttonWidth = (sliderWidth - 8) / 2;
        this.addRenderableWidget(Button.builder(Component.translatable("dynamic_area.potion.default_color"), button -> {
                    Config.resetPotionColor(this.effectId);
                    this.currentColor = this.defaultColor;
                    if (this.minecraft != null) {
                        this.minecraft.setScreen(new AreaPotionColorScreen(this.parent, this.effectId, this.holder));
                    }
                })
                .bounds(sliderX, 162, buttonWidth, 20).build());
        this.addRenderableWidget(Button.builder(Component.translatable("gui.done"), button -> this.onClose())
                .bounds(sliderX + buttonWidth + 8, 162, buttonWidth, 20).build());
    }

    private void setChannel(int channel, int value) {
        int v = Mth.clamp(value, 0, 255);
        if (channel == 0) {
            this.currentColor = (this.currentColor & 0xFF00FFFF) | (v << 16);
        } else if (channel == 1) {
            this.currentColor = (this.currentColor & 0xFFFF00FF) | (v << 8);
        } else {
            this.currentColor = (this.currentColor & 0xFFFFFF00) | v;
        }
        this.currentColor |= 0xFF000000;
        Config.setPotionColor(this.effectId, this.currentColor);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        int centerX = this.width / 2;
        graphics.drawCenteredString(this.font, this.title, centerX, 12, 0xFFFFFFFF);
        graphics.drawCenteredString(this.font, this.holder.value().getDisplayName(), centerX, 28, 0xFFFFFFFF);

        AreaDraw.fillRounded(graphics, centerX - 81, 44, 162, 14, 7, 0xFFFFFFFF);
        AreaDraw.fillRounded(graphics, centerX - 80, 45, 160, 12, 6, this.currentColor);
        graphics.drawCenteredString(this.font,
                Component.literal(String.format("#%06X", this.currentColor & 0x00FFFFFF)),
                centerX, 62, 0xFFA0A0A0);
    }

    @Override
    public void onClose() {
        Config.save();
        if (this.minecraft != null) {
            this.minecraft.setScreen(this.parent);
        }
    }

    /** RGB 单通道滑块。 */
    private static final class ChannelSlider extends AbstractSliderButton {
        private final String label;
        private final java.util.function.IntConsumer setter;

        ChannelSlider(int x, int y, int width, int height, String label, int value,
                      java.util.function.IntConsumer setter) {
            super(x, y, width, height, Component.empty(), Mth.clamp(value / 255.0, 0.0, 1.0));
            this.label = label;
            this.setter = setter;
            this.updateMessage();
        }

        @Override
        protected void updateMessage() {
            this.setMessage(Component.literal(this.label + ": " + Math.round(this.value * 255.0)));
        }

        @Override
        protected void applyValue() {
            this.setter.accept((int) Math.round(Mth.clamp(this.value, 0.0, 1.0) * 255.0));
        }
    }
}
