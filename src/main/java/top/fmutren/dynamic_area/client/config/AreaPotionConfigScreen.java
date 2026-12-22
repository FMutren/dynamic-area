package top.fmutren.dynamic_area.client.config;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.effect.MobEffect;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import top.fmutren.dynamic_area.Config;
import top.fmutren.dynamic_area.api.AreaDraw;

/**
 * 药水自定义菜单：全部已注册药水效果的颜色列表；药水上岛开关位于“上岛信息配置”二级菜单。
 */
@OnlyIn(Dist.CLIENT)
public final class AreaPotionConfigScreen extends Screen {
    private static final int ROW_HEIGHT = 22;
    private final Screen parent;
    private int page;
    private int pageSize;
    private int totalPages = 1;
    private int listLeft;
    private int listTop = 42;
    private int listWidth;
    private int buttonX;
    private int swatchX;
    private int nameWidth;
    private int navY;
    private int buttonWidth = 100;
    private List<EffectChoice> pageChoices = List.of();

    public AreaPotionConfigScreen(Screen parent) {
        super(Component.translatable("dynamic_area.potion.title"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        int centerX = this.width / 2;
        List<EffectChoice> all = effectChoices();
        this.listWidth = Math.min(360, this.width - 20);
        this.listLeft = centerX - this.listWidth / 2;
        this.listTop = 42;
        this.navY = this.height - 58;
        int available = Math.max(ROW_HEIGHT * 3, this.navY - this.listTop - 4);
        this.pageSize = Math.max(3, Math.min(8, available / ROW_HEIGHT));
        this.totalPages = Math.max(1, (all.size() + this.pageSize - 1) / this.pageSize);
        this.page = Math.max(0, Math.min(this.page, this.totalPages - 1));

        this.buttonWidth = Math.min(110, this.listWidth / 3);
        this.buttonX = this.listLeft + this.listWidth - this.buttonWidth;
        this.swatchX = this.buttonX - 18;
        this.nameWidth = Math.max(40, this.swatchX - (this.listLeft + 22) - 4);

        int from = this.page * this.pageSize;
        int to = Math.min(all.size(), from + this.pageSize);
        this.pageChoices = from >= all.size() ? List.of() : all.subList(from, to);

        for (int i = 0; i < this.pageChoices.size(); i++) {
            EffectChoice choice = this.pageChoices.get(i);
            int rowY = this.listTop + i * ROW_HEIGHT;
            this.addRenderableWidget(Button.builder(Component.literal(hex(Config.potionColor(
                                    choice.id(), choice.defaultColor()))), button -> {
                                if (this.minecraft != null) {
                                    this.minecraft.setScreen(new AreaPotionColorScreen(this, choice.id(), choice.holder()));
                                }
                            })
                    .bounds(this.buttonX, rowY + 2, this.buttonWidth, 18).build());
        }

        this.addRenderableWidget(Button.builder(Component.literal("<"), button -> {
                    if (this.page > 0) {
                        this.page--;
                        this.rebuildWidgets();
                    }
                })
                .bounds(centerX - 110, this.navY, 60, 20).build());
        this.addRenderableWidget(Button.builder(Component.literal(">"), button -> {
                    if (this.page + 1 < this.totalPages) {
                        this.page++;
                        this.rebuildWidgets();
                    }
                })
                .bounds(centerX + 50, this.navY, 60, 20).build());
        this.addRenderableWidget(Button.builder(Component.translatable("dynamic_area.potion.back"), button ->
                        this.onClose())
                .bounds(centerX - 60, this.navY + 26, 120, 20).build());
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        graphics.drawCenteredString(this.font, this.title, this.width / 2, 10, 0xFFFFFFFF);
        for (int i = 0; i < this.pageChoices.size(); i++) {
            EffectChoice choice = this.pageChoices.get(i);
            int rowY = this.listTop + i * ROW_HEIGHT;
            drawEffectIcon(graphics, choice.holder(), this.listLeft, rowY + 3, 16);
            String name = choice.holder().value().getDisplayName().getString();
            graphics.enableScissor(this.listLeft + 22, rowY + 2, this.swatchX - 2, rowY + 20);
            graphics.drawString(this.font, name, this.listLeft + 22, rowY + 6, 0xFFFFFFFF, false);
            graphics.disableScissor();

            int color = Config.potionColor(choice.id(), choice.defaultColor());
            AreaDraw.fillRounded(graphics, this.swatchX - 1, rowY + 4, 16, 16, 5, 0xFFFFFFFF);
            AreaDraw.fillRounded(graphics, this.swatchX, rowY + 5, 14, 14, 4, color);
        }
        graphics.drawCenteredString(this.font,
                Component.translatable("dynamic_area.potion.page", this.page + 1, this.totalPages),
                this.width / 2, this.navY + 6, 0xFFA0A0A0);
    }

    private static List<EffectChoice> effectChoices() {
        List<EffectChoice> choices = new ArrayList<>();
        BuiltInRegistries.MOB_EFFECT.holders().forEach(holder -> {
            ResourceLocation id = holder.unwrapKey().map(ResourceKey::location).orElse(null);
            if (id == null) {
                return;
            }
            int defaultColor = 0xFF000000 | (holder.value().getColor() & 0x00FFFFFF);
            choices.add(new EffectChoice(id, holder, defaultColor));
        });
        choices.sort(Comparator.comparing(choice -> choice.id().toString()));
        return choices;
    }

    private static String hex(int color) {
        return String.format("#%06X", color & 0x00FFFFFF);
    }

    private static void drawEffectIcon(GuiGraphics graphics, Holder<MobEffect> holder, int x, int y, int size) {
        Minecraft minecraft = Minecraft.getInstance();
        TextureAtlasSprite sprite = minecraft.getMobEffectTextures().get(holder);
        if (sprite == null) {
            return;
        }
        graphics.pose().pushPose();
        graphics.pose().translate(x, y, 0.0F);
        float scale = size / 18.0F;
        graphics.pose().scale(scale, scale, 1.0F);
        graphics.setColor(1.0F, 1.0F, 1.0F, 1.0F);
        graphics.blit(0, 0, 0, 18, 18, sprite);
        graphics.pose().popPose();
    }

    @Override
    public void onClose() {
        Config.save();
        if (this.minecraft != null) {
            this.minecraft.setScreen(this.parent);
        }
    }

    private record EffectChoice(ResourceLocation id, Holder<MobEffect> holder, int defaultColor) {
    }
}
