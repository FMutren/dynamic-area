package top.fmutren.dynamic_area.client.ae2;

import java.util.List;
import java.util.UUID;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec2;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import org.jetbrains.annotations.Nullable;
import top.fmutren.dynamic_area.DynamicArea;
import top.fmutren.dynamic_area.ae2.Ae2CraftingProgressPayload.Step;
import top.fmutren.dynamic_area.api.AreaCanvas;
import top.fmutren.dynamic_area.api.AreaContent;
import top.fmutren.dynamic_area.api.AreaDraw;
import top.fmutren.dynamic_area.api.AreaIcon;
import top.fmutren.dynamic_area.api.AreaMeasureContext;
import top.fmutren.dynamic_area.api.AreaSize;
import top.fmutren.dynamic_area.api.ProgressRingAnimation;

/**
 * AE2 合成任务在灵动领域上的内容。
 * <p>
 * 缩略态：左侧目标物品图标，右侧在“合成中...”与目标物品名称之间轮播，岛边缘显示合成进度环。
 * 详细态：在同一个轮播标题下方显示“正在合成”的步骤列表；步骤只在打开详细界面时向服务端请求。
 * 完成后的版本不再轮播，显示“已完成”并在 10 秒后自动收起。
 */
@OnlyIn(Dist.CLIENT)
public final class Ae2CraftingAreaContent implements AreaContent {
    public static final String CRAFTING_TEXT = "合成中...";
    public static final String COMPLETED_TEXT = "已完成";
    private static final String LOADING_DETAIL_TEXT = "正在获取合成步骤...";
    private static final String EMPTY_DETAIL_TEXT = "暂无合成步骤";

    private static final float COMPACT_HEIGHT = 30.0F;
    private static final float COMPACT_PAD = 10.0F;
    private static final float COMPACT_ICON = 16.0F;
    private static final float COMPACT_GAP = 7.0F;
    private static final float COMPACT_TEXT_X = COMPACT_PAD + COMPACT_ICON + COMPACT_GAP;
    private static final float COMPACT_TITLE_MAX_WIDTH = 150.0F;

    private static final float DETAIL_PAD = 10.0F;
    private static final float DETAIL_ICON = 36.0F;
    private static final float DETAIL_GAP = 10.0F;
    private static final float DETAIL_TEXT_X = DETAIL_PAD + DETAIL_ICON + DETAIL_GAP;
    private static final float DETAIL_TITLE_Y = 10.0F;
    private static final float DETAIL_TITLE_GAP = 2.0F;
    private static final float DETAIL_CONTENT_MAX_WIDTH = 190.0F;

    private static final float STEP_ICON = 14.0F;
    private static final float STEP_GAP = 5.0F;
    private static final float STEP_ROW_HEIGHT = 16.0F;
    private static final int MAX_VISIBLE_STEPS = 7;

    private static final long ROTATE_MS = 3000L;
    private static final long TEXT_FADE_MS = 140L;
    private static final long MARQUEE_STEP_MS = 220L;
    private static final long MARQUEE_PAUSE_MS = 440L;

    private static final int RING_ACTIVE_COLOR = 0xFF4EA8FF;
    private static final int RING_COMPLETED_COLOR = 0xFF63E06B;
    private static final int TITLE_ACTIVE_COLOR = 0xFFFFFFFF;
    private static final int TITLE_NAME_COLOR = 0xFFA8D8FF;
    private static final int TITLE_COMPLETED_COLOR = 0xFF8CFFA0;
    private static final int STEP_TEXT_COLOR = 0xFFE0E0E0;
    private static final int STEP_MUTED_COLOR = 0xFF9A9A9A;

    private final ResourceLocation id;
    private final UUID jobId;
    private final boolean completed;
    private final long createdMs;
    private ItemStack icon = ItemStack.EMPTY;
    private String itemId = "";
    private String itemName = "";
    private long requestedAmount;
    private float progress;
    private boolean suspended;
    private List<Step> steps = List.of();
    private int totalSteps;
    private boolean detailLoaded;

    private Ae2CraftingAreaContent(ResourceLocation id, UUID jobId, boolean completed) {
        this.id = id;
        this.jobId = jobId;
        this.completed = completed;
        this.createdMs = System.currentTimeMillis();
    }

    public static Ae2CraftingAreaContent active(ResourceLocation id, UUID jobId, ItemStack icon,
                                                String itemId, String itemName, long requestedAmount,
                                                float progress, boolean suspended) {
        Ae2CraftingAreaContent content = new Ae2CraftingAreaContent(id, jobId, false);
        content.updateProgress(icon, itemId, itemName, requestedAmount, progress, suspended);
        return content;
    }

    public static Ae2CraftingAreaContent completed(ResourceLocation id, UUID jobId, ItemStack icon,
                                                   String itemId, String itemName) {
        Ae2CraftingAreaContent content = new Ae2CraftingAreaContent(id, jobId, true);
        content.icon = icon == null ? ItemStack.EMPTY : icon.copy();
        content.itemId = itemId == null ? "" : itemId;
        content.itemName = itemName == null ? "" : itemName;
        content.progress = 1.0F;
        return content;
    }

    public static ResourceLocation islandId(UUID jobId) {
        return DynamicArea.id("ae2_crafting_" + jobId.toString().replace("-", ""));
    }

    public UUID jobId() {
        return this.jobId;
    }

    public boolean isActive() {
        return !this.completed;
    }

    public String itemId() {
        return this.itemId;
    }

    public void updateProgress(ItemStack icon, String itemId, String itemName, long requestedAmount,
                               float progress, boolean suspended) {
        this.icon = icon == null ? ItemStack.EMPTY : icon.copy();
        if (itemId != null && !itemId.isEmpty()) {
            this.itemId = itemId;
        }
        if (itemName != null && !itemName.isEmpty()) {
            this.itemName = itemName;
        }
        this.requestedAmount = requestedAmount;
        this.progress = clamp01(progress);
        this.suspended = suspended;
    }

    public void setDetail(List<Step> steps, int totalSteps) {
        this.steps = steps == null ? List.of() : List.copyOf(steps);
        this.totalSteps = Math.max(this.steps.size(), totalSteps);
        this.detailLoaded = true;
    }

    @Override
    public ResourceLocation id() {
        return this.id;
    }

    @Override
    public AreaSize measure(AreaMeasureContext context) {
        Font font = context.font();
        if (context.expanded() && this.canExpand()) {
            float contentWidth = this.detailContentWidth(font);
            float width = DETAIL_PAD * 2.0F + DETAIL_ICON + DETAIL_GAP + contentWidth;
            float titleHeight = font.lineHeight;
            float bodyHeight = this.detailBodyRows() * STEP_ROW_HEIGHT;
            float contentHeight = titleHeight + DETAIL_TITLE_GAP + bodyHeight;
            float height = Math.max(DETAIL_PAD * 2.0F + DETAIL_ICON,
                    DETAIL_TITLE_Y + contentHeight + DETAIL_PAD);
            return new AreaSize(Math.max(120.0F, width), height);
        }
        float textWidth = this.compactTitleWidth(font);
        float width = COMPACT_PAD * 2.0F + COMPACT_ICON + COMPACT_GAP + textWidth;
        return new AreaSize(Math.max(64.0F, width), COMPACT_HEIGHT);
    }

    private String rotationText() {
        if (this.itemName != null && !this.itemName.isEmpty()) {
            return this.itemName;
        }
        return this.itemId == null ? "" : this.itemId;
    }

    private float compactTitleWidth(Font font) {
        if (this.completed) {
            return Math.min(font.width(COMPLETED_TEXT), COMPACT_TITLE_MAX_WIDTH);
        }
        String rotationText = this.rotationText();
        float width = font.width(CRAFTING_TEXT);
        if (!rotationText.isEmpty()) {
            width = Math.max(width, Math.min(font.width(rotationText), COMPACT_TITLE_MAX_WIDTH));
        }
        return width;
    }

    private float detailTitleWidth(Font font) {
        if (this.completed) {
            return Math.min(font.width(COMPLETED_TEXT), DETAIL_CONTENT_MAX_WIDTH);
        }
        String rotationText = this.rotationText();
        float width = font.width(CRAFTING_TEXT);
        if (!rotationText.isEmpty()) {
            width = Math.max(width, Math.min(font.width(rotationText), DETAIL_CONTENT_MAX_WIDTH));
        }
        return width;
    }

    private float stepTextMaxWidth(Font font) {
        return Math.max(20.0F, this.detailContentWidth(font) - STEP_ICON - STEP_GAP);
    }

    private float detailContentWidth(Font font) {
        float width = this.detailTitleWidth(font);
        if (!this.detailLoaded) {
            width = Math.max(width, Math.min(font.width(LOADING_DETAIL_TEXT), DETAIL_CONTENT_MAX_WIDTH));
        } else if (this.steps.isEmpty()) {
            width = Math.max(width, Math.min(font.width(EMPTY_DETAIL_TEXT), DETAIL_CONTENT_MAX_WIDTH));
        } else {
            int visible = Math.min(this.steps.size(), MAX_VISIBLE_STEPS);
            for (int i = 0; i < visible; i++) {
                String text = stepText(this.steps.get(i));
                float textWidth = Math.min(font.width(text),
                        DETAIL_CONTENT_MAX_WIDTH - STEP_ICON - STEP_GAP);
                width = Math.max(width, STEP_ICON + STEP_GAP + textWidth);
            }
            if (this.totalSteps > visible) {
                String footer = footerText(this.totalSteps - visible);
                width = Math.max(width, Math.min(font.width(footer), DETAIL_CONTENT_MAX_WIDTH));
            }
        }
        return Math.min(width, DETAIL_CONTENT_MAX_WIDTH);
    }

    private int detailBodyRows() {
        if (!this.detailLoaded || this.steps.isEmpty()) {
            return 1;
        }
        int visible = Math.min(this.steps.size(), MAX_VISIBLE_STEPS);
        return visible + (this.totalSteps > visible ? 1 : 0);
    }

    private float titleAreaWidth(Font font, float expandProgress) {
        float compact = this.compactTitleWidth(font);
        float detail = this.completed ? compact : this.detailContentWidth(font);
        return AreaDraw.lerp(compact, detail, AreaDraw.clamp(expandProgress, 0.0F, 1.0F));
    }

    @Override
    public void render(AreaCanvas canvas) {
        GuiGraphics graphics = canvas.graphics();
        float alpha = AreaDraw.clamp(canvas.alpha(), 0.0F, 1.0F);
        if (alpha <= 0.001F) {
            return;
        }
        float e = AreaDraw.clamp(canvas.expandProgress(), 0.0F, 1.0F);
        Font font = canvas.font();

        float iconSize = AreaDraw.lerp(COMPACT_ICON, DETAIL_ICON, e);
        float iconX = AreaDraw.lerp(COMPACT_PAD, DETAIL_PAD, e);
        float compactIconY = (COMPACT_HEIGHT - COMPACT_ICON) / 2.0F;
        float detailIconY = (canvas.height() - DETAIL_ICON) / 2.0F;
        float iconY = AreaDraw.lerp(compactIconY, detailIconY, e);
        this.drawIcon(graphics, iconX, iconY, iconSize, alpha);

        float titleHeight = font.lineHeight;
        float compactTitleY = (COMPACT_HEIGHT - titleHeight) / 2.0F;
        float titleX = AreaDraw.lerp(COMPACT_TEXT_X, DETAIL_TEXT_X, e);
        float titleY = AreaDraw.lerp(compactTitleY, DETAIL_TITLE_Y, e);
        float textAreaWidth = this.titleAreaWidth(font, e);

        long elapsed = Math.max(0L, System.currentTimeMillis() - this.createdMs);
        if (this.completed) {
            drawPlainText(graphics, font, COMPLETED_TEXT, titleX, titleY,
                    AreaDraw.withAlpha(TITLE_COMPLETED_COLOR, alpha), textAreaWidth);
        } else {
            int phase = (int) ((elapsed / ROTATE_MS) % 2L);
            long phaseElapsed = elapsed % ROTATE_MS;
            String rotationText = this.rotationText();
            boolean showName = phase == 1 && !rotationText.isEmpty();
            float phaseAlpha = rotationText.isEmpty()
                    ? 1.0F
                    : AreaDraw.smoothstep(Math.min(1.0F,
                            Math.min(phaseElapsed, ROTATE_MS - phaseElapsed) / (float) TEXT_FADE_MS));
            int color = AreaDraw.withAlpha(showName ? TITLE_NAME_COLOR : TITLE_ACTIVE_COLOR, alpha * phaseAlpha);
            if (showName) {
                drawMarquee(graphics, font, rotationText, titleX, titleY, color, textAreaWidth, phaseElapsed);
            } else {
                drawPlainText(graphics, font, CRAFTING_TEXT, titleX, titleY, color, textAreaWidth);
            }
        }

        float detailAlpha = alpha * AreaDraw.smoothstep(AreaDraw.clamp((e - 0.35F) / 0.65F, 0.0F, 1.0F));
        if (!this.completed && detailAlpha > 0.001F) {
            this.renderSteps(graphics, font, detailAlpha);
        }
    }

    private void renderSteps(GuiGraphics graphics, Font font, float alpha) {
        float bodyTop = DETAIL_TITLE_Y + font.lineHeight + DETAIL_TITLE_GAP;
        float stepTextX = DETAIL_TEXT_X + STEP_ICON + STEP_GAP;
        float stepTextMax = this.stepTextMaxWidth(font);
        int textColor = AreaDraw.withAlpha(STEP_TEXT_COLOR, alpha);
        int mutedColor = AreaDraw.withAlpha(STEP_MUTED_COLOR, alpha);
        if (!this.detailLoaded) {
            float rowY = bodyTop + (STEP_ROW_HEIGHT - font.lineHeight) / 2.0F;
            drawPlainText(graphics, font, LOADING_DETAIL_TEXT, DETAIL_TEXT_X, rowY, mutedColor,
                    this.detailContentWidth(font));
            return;
        }
        if (this.steps.isEmpty()) {
            float rowY = bodyTop + (STEP_ROW_HEIGHT - font.lineHeight) / 2.0F;
            drawPlainText(graphics, font, EMPTY_DETAIL_TEXT, DETAIL_TEXT_X, rowY, mutedColor,
                    this.detailContentWidth(font));
            return;
        }
        int visible = Math.min(this.steps.size(), MAX_VISIBLE_STEPS);
        for (int i = 0; i < visible; i++) {
            Step step = this.steps.get(i);
            float rowTop = bodyTop + i * STEP_ROW_HEIGHT;
            if (step.icon() != null && !step.icon().isEmpty()) {
                this.drawIconStack(graphics, step.icon(), DETAIL_TEXT_X,
                        rowTop + (STEP_ROW_HEIGHT - STEP_ICON) / 2.0F, STEP_ICON, alpha);
            }
            String text = fitText(font, stepText(step), stepTextMax);
            float textY = rowTop + (STEP_ROW_HEIGHT - font.lineHeight) / 2.0F;
            drawPlainText(graphics, font, text, stepTextX, textY, textColor, stepTextMax);
        }
        if (this.totalSteps > visible) {
            String footer = fitText(font, footerText(this.totalSteps - visible), this.detailContentWidth(font));
            float rowTop = bodyTop + visible * STEP_ROW_HEIGHT;
            float textY = rowTop + (STEP_ROW_HEIGHT - font.lineHeight) / 2.0F;
            drawPlainText(graphics, font, footer, DETAIL_TEXT_X, textY, mutedColor,
                    this.detailContentWidth(font));
        }
    }

    private void drawIcon(GuiGraphics graphics, float x, float y, float size, float alpha) {
        this.drawIconStack(graphics, this.icon, x, y, size, alpha);
    }

    private void drawIconStack(GuiGraphics graphics, ItemStack stack, float x, float y, float size, float alpha) {
        if (stack == null || stack.isEmpty() || size <= 0.1F || alpha <= 0.001F) {
            return;
        }
        graphics.pose().pushPose();
        try {
            graphics.pose().translate(x, y, 0.0F);
            float scale = size / 16.0F;
            graphics.pose().scale(scale, scale, 1.0F);
            graphics.setColor(1.0F, 1.0F, 1.0F, AreaDraw.clamp(alpha, 0.0F, 1.0F));
            graphics.renderFakeItem(stack, 0, 0);
        } finally {
            graphics.setColor(1.0F, 1.0F, 1.0F, 1.0F);
            graphics.pose().popPose();
        }
    }

    /**
     * 与 AE2 合成状态界面一致的三种数量含义：
     * 正在合成（Crafting）、计划合成（Scheduled）、可用数量（From storage）。
     */
    private static String stepText(Step step) {
        String name = step.itemName() == null ? "" : step.itemName();
        if (step.active() > 0L) {
            String text = "正在合成 " + name + " ×" + step.active();
            if (step.pending() > 0L) {
                text += "，计划合成 ×" + step.pending();
            }
            return text;
        }
        if (step.pending() > 0L) {
            String text = "计划合成 " + name + " ×" + step.pending();
            if (step.stored() > 0L) {
                text += "，可用数量 ×" + step.stored();
            }
            return text;
        }
        return "可用数量 " + name + " ×" + step.stored();
    }

    private static String footerText(int remaining) {
        return "…还有 " + remaining + " 项步骤";
    }

    private static void drawPlainText(GuiGraphics graphics, Font font, String text, float x, float y,
                                      int color, float maxWidth) {
        if (text == null || text.isEmpty() || ((color >>> 24) & 0xFF) == 0) {
            return;
        }
        String fitted = fitText(font, text, maxWidth);
        graphics.drawString(font, fitted, x, y, color, false);
    }

    /** 单行文字能在宽度内放下时直接绘制；放不下时按字符窗口滚动。 */
    private static void drawMarquee(GuiGraphics graphics, Font font, String text, float x, float y, int color,
                                    float maxWidth, long ageMs) {
        if (text == null || text.isEmpty() || maxWidth <= 1.0F || ((color >>> 24) & 0xFF) == 0) {
            return;
        }
        String window;
        if (font.width(text) <= maxWidth) {
            window = text;
        } else {
            int fitChars = Math.max(1, font.plainSubstrByWidth(text, (int) maxWidth).length());
            int maxStart = Math.max(0, text.length() - fitChars);
            long cycle = maxStart + MARQUEE_PAUSE_MS / MARQUEE_STEP_MS + 1L;
            long position = (Math.max(0L, ageMs) / MARQUEE_STEP_MS) % Math.max(1L, cycle);
            long pauseSteps = MARQUEE_PAUSE_MS / MARQUEE_STEP_MS;
            int start = (int) Math.min(maxStart, Math.max(0L, position - pauseSteps));
            window = font.plainSubstrByWidth(text.substring(start), (int) maxWidth);
        }
        if (window.isEmpty()) {
            return;
        }
        graphics.pose().pushPose();
        try {
            graphics.pose().translate(x, y, 0.0F);
            graphics.drawString(font, window, 0, 0, color, false);
        } finally {
            graphics.pose().popPose();
        }
    }

    private static String fitText(Font font, String text, float maxWidth) {
        if (text == null || text.isEmpty() || maxWidth <= 1.0F) {
            return text == null ? "" : text;
        }
        if (font.width(text) <= maxWidth) {
            return text;
        }
        String ellipsis = "…";
        int available = (int) Math.max(0.0F, maxWidth - font.width(ellipsis));
        return font.plainSubstrByWidth(text, available) + ellipsis;
    }

    @Override
    public boolean canExpand() {
        return !this.completed;
    }

    @Override
    public int progressRingColor() {
        return this.completed ? RING_COMPLETED_COLOR : RING_ACTIVE_COLOR;
    }

    @Override
    public float progressRingPercent() {
        return this.completed ? 100.0F : AreaDraw.clamp(this.progress * 100.0F, 0.0F, 100.0F);
    }

    @Override
    public ProgressRingAnimation progressRingAnimation() {
        return ProgressRingAnimation.EASE_AND_FILL;
    }

    @Override
    public long displayDurationMs() {
        return this.completed ? 10000L : 0L;
    }

    @Override
    @Nullable
    public AreaIcon subIslandIcon(long ageMs) {
        if (this.icon.isEmpty()) {
            return null;
        }
        return (graphics, x, y, size, color, alpha) -> this.drawIcon(graphics, x, y, size, alpha);
    }

    @Override
    public int subIslandAccentColor() {
        return 0xFFFFFFFF;
    }

    private static float clamp01(float value) {
        if (!Float.isFinite(value)) {
            return 0.0F;
        }
        return AreaDraw.clamp(value, 0.0F, 1.0F);
    }
}
