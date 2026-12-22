package top.fmutren.dynamic_area.client.hnn;

import dev.shadowsoffire.hostilenetworks.data.DataModel;
import dev.shadowsoffire.hostilenetworks.data.DataModelInstance;
import dev.shadowsoffire.hostilenetworks.data.ModelTier;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import org.jetbrains.annotations.Nullable;
import top.fmutren.dynamic_area.api.AreaCanvas;
import top.fmutren.dynamic_area.api.AreaContent;
import top.fmutren.dynamic_area.api.AreaDraw;
import top.fmutren.dynamic_area.api.AreaIcon;
import top.fmutren.dynamic_area.api.AreaMeasureContext;
import top.fmutren.dynamic_area.api.AreaSize;
import top.fmutren.dynamic_area.api.ProgressRingAnimation;

/**
 * 敌对神经网络数据模型岛：左侧为对应模拟模型图标，右侧文字在生物名称与“训练中...”/“训练完成”间轮播；
 * 详细界面显示当前模型等级与距离下次升级的剩余击杀数，进度环使用下一等级（满级使用自我意识）颜色，
 * 进度变化使用三次贝塞尔曲线平滑过渡，岛出现/离开时进度环播放填充/缩回动画。
 */
@OnlyIn(Dist.CLIENT)
public final class HnnModelAreaContent implements AreaContent {
    private static final float COMPACT_HEIGHT = 30.0F;
    private static final float COMPACT_PAD = 10.0F;
    private static final float COMPACT_ICON = 16.0F;
    private static final float COMPACT_GAP = 6.0F;
    private static final float COMPACT_TEXT_X = COMPACT_PAD + COMPACT_ICON + COMPACT_GAP;
    private static final float COMPACT_TITLE_MAX_WIDTH = 150.0F;
    private static final float COMPACT_TEXT_Y = (COMPACT_HEIGHT - 9.0F) / 2.0F;

    private static final float DETAIL_HEIGHT = 54.0F;
    private static final float DETAIL_PAD = 14.0F;
    private static final float DETAIL_ICON = 24.0F;
    private static final float DETAIL_GAP = 8.0F;
    private static final float DETAIL_TEXT_X = DETAIL_PAD + DETAIL_ICON + DETAIL_GAP;
    private static final float DETAIL_TITLE_Y = 11.0F;
    private static final float DETAIL_DETAIL_Y = 24.0F;
    private static final float DETAIL_CONTENT_MAX_WIDTH = 200.0F;

    private static final long ROTATE_MS = 3000L;
    private static final long TEXT_FADE_MS = 140L;
    private static final int TITLE_COLOR = 0xFFFFFFFF;
    private static final int DETAIL_COLOR = 0xFFC8C8C8;

    private final ResourceLocation id;
    private final long createdMs = System.currentTimeMillis();
    private ItemStack stack;
    private DataModelInstance instance;

    public HnnModelAreaContent(ResourceLocation id, ItemStack stack) {
        this.id = id;
        this.stack = stack == null ? ItemStack.EMPTY : stack.copy();
        this.instance = new DataModelInstance(this.stack, 0);
    }

    public void update(ItemStack stack) {
        this.stack = stack == null ? ItemStack.EMPTY : stack.copy();
        this.instance = new DataModelInstance(this.stack, 0);
    }

    @Override
    public ResourceLocation id() {
        return this.id;
    }

    @Override
    public AreaSize measure(AreaMeasureContext context) {
        Font font = context.font();
        float titleWidth = Math.max(font.width(this.nameText()), font.width(this.statusText()));
        if (context.expanded()) {
            float contentWidth = Math.max(
                    Math.min(titleWidth, DETAIL_CONTENT_MAX_WIDTH), font.width(this.detailText()));
            float width = DETAIL_PAD * 2.0F + DETAIL_ICON + DETAIL_GAP + contentWidth;
            return new AreaSize(Math.max(120.0F, width), DETAIL_HEIGHT);
        }
        float width = COMPACT_PAD * 2.0F + COMPACT_ICON + COMPACT_GAP
                + Math.min(titleWidth, COMPACT_TITLE_MAX_WIDTH);
        return new AreaSize(Math.max(64.0F, width), COMPACT_HEIGHT);
    }

    @Override
    public void render(AreaCanvas canvas) {
        GuiGraphics graphics = canvas.graphics();
        float alpha = AreaDraw.clamp(canvas.alpha(), 0.0F, 1.0F);
        if (alpha <= 0.001F) {
            return;
        }
        Font font = canvas.font();
        float e = AreaDraw.clamp(canvas.expandProgress(), 0.0F, 1.0F);

        float iconSize = AreaDraw.lerp(COMPACT_ICON, DETAIL_ICON, e);
        float iconX = AreaDraw.lerp(COMPACT_PAD, DETAIL_PAD, e);
        float compactIconY = (COMPACT_HEIGHT - COMPACT_ICON) / 2.0F;
        float detailIconY = (canvas.height() - DETAIL_ICON) / 2.0F;
        float iconY = AreaDraw.lerp(compactIconY, detailIconY, e);
        this.drawModelIcon(graphics, iconX, iconY, iconSize, alpha);

        float titleX = AreaDraw.lerp(COMPACT_TEXT_X, DETAIL_TEXT_X, e);
        float titleY = AreaDraw.lerp(COMPACT_TEXT_Y, DETAIL_TITLE_Y, e);
        float titleMaxWidth = AreaDraw.lerp(COMPACT_TITLE_MAX_WIDTH, DETAIL_CONTENT_MAX_WIDTH, e);

        String name = this.nameText();
        String status = this.statusText();
        long elapsed = Math.max(0L, System.currentTimeMillis() - this.createdMs);
        int phase = (int) ((elapsed / ROTATE_MS) % 2L);
        long phaseElapsed = elapsed % ROTATE_MS;
        float phaseAlpha = AreaDraw.smoothstep(Math.min(1.0F,
                Math.min(phaseElapsed, ROTATE_MS - phaseElapsed) / (float) TEXT_FADE_MS));
        boolean showName = phase == 1 && !name.isEmpty();
        String titleText = showName ? name : status;
        this.drawFittedText(graphics, font, titleText, titleX, titleY, titleMaxWidth,
                AreaDraw.withAlpha(TITLE_COLOR, alpha * phaseAlpha));

        float detailAlpha = alpha * AreaDraw.smoothstep(AreaDraw.clamp((e - 0.35F) / 0.65F, 0.0F, 1.0F));
        if (detailAlpha > 0.001F) {
            String tierText = this.tierModelText();
            String remaining = this.remainingText();
            float detailX = DETAIL_TEXT_X;
            if (!tierText.isEmpty()) {
                this.drawText(graphics, font, tierText, detailX, DETAIL_DETAIL_Y,
                        AreaDraw.withAlpha(this.tierTextColor(), detailAlpha));
                detailX += font.width(tierText);
            }
            if (!remaining.isEmpty()) {
                this.drawText(graphics, font, remaining, detailX, DETAIL_DETAIL_Y,
                        AreaDraw.withAlpha(DETAIL_COLOR, detailAlpha));
            }
        }
    }

    @Override
    public int progressRingColor() {
        ModelTier tier = this.currentTier();
        if (tier == null) {
            return 0xFFFFFFFF;
        }
        ModelTier colorTier = tier;
        if (!tier.isMax()) {
            ModelTier next = this.instance.getNextTier();
            if (next != null) {
                colorTier = next;
            }
        }
        return 0xFF000000 | (colorTier.colorValue() & 0xFFFFFF);
    }

    @Override
    public float progressRingPercent() {
        ModelTier tier = this.currentTier();
        if (tier == null || tier.isMax()) {
            return 100.0F;
        }
        int tierData = this.instance.getTierData();
        int nextData = this.instance.getNextTierData();
        int span = nextData - tierData;
        if (span <= 0) {
            return 100.0F;
        }
        float percent = (this.instance.getData() - tierData) * 100.0F / span;
        return AreaDraw.clamp(percent, 0.0F, 100.0F);
    }

    @Override
    public ProgressRingAnimation progressRingAnimation() {
        return ProgressRingAnimation.EASE_AND_FILL;
    }

    @Override
    public long displayDurationMs() {
        return 0L;
    }

    @Override
    @Nullable
    public AreaIcon subIslandIcon(long ageMs) {
        return (graphics, x, y, size, color, alpha) -> this.drawModelIcon(graphics, x, y, size, alpha);
    }

    @Override
    public int subIslandAccentColor() {
        return 0xFFFFFFFF;
    }

    private ModelTier currentTier() {
        return this.instance == null ? null : this.instance.getTier();
    }

    private String nameText() {
        DataModel model = this.instance.getModel();
        if (model == null) {
            return "";
        }
        Component name = model.name();
        return name == null ? "" : name.getString();
    }

    private String statusText() {
        ModelTier tier = this.currentTier();
        String key = tier != null && tier.isMax()
                ? "dynamic_area.hnn.completed"
                : "dynamic_area.hnn.training";
        return Component.translatable(key).getString();
    }

    private String tierModelText() {
        ModelTier tier = this.currentTier();
        if (tier == null) {
            return "";
        }
        return tier.getComponent().getString()
                + Component.translatable("dynamic_area.hnn.model_suffix").getString();
    }

    private String remainingText() {
        ModelTier tier = this.currentTier();
        if (tier == null || tier.isMax()) {
            return "";
        }
        int remaining = Math.max(0, this.instance.getActionsNeeded());
        return Component.translatable("dynamic_area.hnn.remaining", remaining).getString();
    }

    private String detailText() {
        return this.tierModelText() + this.remainingText();
    }

    /** 模型等级字样沿用 HNN 当前等级的字体颜色。 */
    private int tierTextColor() {
        ModelTier tier = this.currentTier();
        if (tier == null) {
            return 0xFFFFFFFF;
        }
        return 0xFF000000 | (tier.colorValue() & 0xFFFFFF);
    }

    private void drawModelIcon(GuiGraphics graphics, float x, float y, float size, float alpha) {
        if (this.stack == null || this.stack.isEmpty() || size <= 0.1F || alpha <= 0.001F) {
            return;
        }
        graphics.pose().pushPose();
        try {
            graphics.pose().translate(x, y, 0.0F);
            float scale = size / 16.0F;
            graphics.pose().scale(scale, scale, 1.0F);
            graphics.setColor(1.0F, 1.0F, 1.0F, AreaDraw.clamp(alpha, 0.0F, 1.0F));
            graphics.renderFakeItem(this.stack, 0, 0);
        } finally {
            graphics.setColor(1.0F, 1.0F, 1.0F, 1.0F);
            graphics.pose().popPose();
        }
    }

    private void drawFittedText(GuiGraphics graphics, Font font, String text, float x, float y,
                                float maxWidth, int color) {
        if (text == null || text.isEmpty() || maxWidth <= 1.0F || ((color >>> 24) & 0xFF) == 0) {
            return;
        }
        this.drawText(graphics, font, fitText(font, text, maxWidth), x, y, color);
    }

    private void drawText(GuiGraphics graphics, Font font, String text, float x, float y, int color) {
        if (text == null || text.isEmpty() || ((color >>> 24) & 0xFF) == 0) {
            return;
        }
        graphics.pose().pushPose();
        try {
            graphics.pose().translate(x, y, 0.0F);
            graphics.drawString(font, text, 0, 0, color, false);
        } finally {
            graphics.pose().popPose();
        }
    }

    private static String fitText(Font font, String text, float maxWidth) {
        if (text == null || text.isEmpty() || maxWidth <= 1.0F) {
            return "";
        }
        if (font.width(text) <= maxWidth) {
            return text;
        }
        String ellipsis = "…";
        int available = (int) Math.max(0.0F, maxWidth - font.width(ellipsis));
        return font.plainSubstrByWidth(text, available) + ellipsis;
    }
}
