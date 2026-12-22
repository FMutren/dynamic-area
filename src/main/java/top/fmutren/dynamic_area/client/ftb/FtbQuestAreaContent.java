package top.fmutren.dynamic_area.client.ftb;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import top.fmutren.dynamic_area.Config;
import top.fmutren.dynamic_area.DynamicArea;
import top.fmutren.dynamic_area.api.AreaCanvas;
import top.fmutren.dynamic_area.api.AreaContent;
import top.fmutren.dynamic_area.api.AreaDraw;
import top.fmutren.dynamic_area.api.AreaIcon;
import top.fmutren.dynamic_area.api.AreaMeasureContext;
import top.fmutren.dynamic_area.api.AreaPriority;
import top.fmutren.dynamic_area.api.AreaSize;
import top.fmutren.dynamic_area.client.AreaExpandMotion;

/**
 * FTB Quests 任务完成通知内容：动画和布局与成就通知基本一致。
 * <ul>
 *     <li>紧凑态左侧为任务完成图标，右侧先显示“任务已完成”，停留 0.5 秒后切换为任务名称；</li>
 *     <li>展开为详细界面时，左侧图标双轴翻转并切换为任务图标；</li>
 *     <li>详细态任务名称位于图标右侧，下方灰色小字显示任务简介。</li>
 * </ul>
 */
@OnlyIn(Dist.CLIENT)
public final class FtbQuestAreaContent implements AreaContent {
    public static final float COMPACT_HEIGHT = 30.0F;
    public static final float DETAIL_HEIGHT = 54.0F;
    public static final long BADGE_HOLD_MS = 500L;
    public static final long BADGE_EXIT_MS = 200L;
    public static final long TITLE_ENTER_MS = 200L;
    private static final float TEXT_SLIDE_DISTANCE = 6.0F;

    public static final int COLOR_ACCENT = 0xFFFFFFFF;
    public static final int SOURCE_COLOR = 0xFFA0A0A0;

    private static final float COMPACT_ICON = 16.0F;
    private static final float DETAIL_ICON = 24.0F;
    private static final float COMPACT_PAD = 10.0F;
    private static final float COMPACT_GAP = 6.0F;
    private static final float COMPACT_TEXT_X = COMPACT_PAD + COMPACT_ICON + COMPACT_GAP;
    private static final float COMPACT_TEXT_Y = (COMPACT_HEIGHT - 9.0F) / 2.0F;

    private static final float DETAIL_PAD = 14.0F;
    private static final float DETAIL_GAP = 8.0F;
    private static final float DETAIL_TEXT_X = DETAIL_PAD + DETAIL_ICON + DETAIL_GAP;
    private static final float DETAIL_TITLE_Y = 11.0F;
    private static final float DETAIL_SOURCE_Y = 24.0F;
    private static final float SOURCE_SCALE = 0.75F;
    private static final float DESCRIPTION_MAX_WIDTH = 220.0F;
    private static final float DESCRIPTION_LINE_SPACING = 9.0F;
    private static final int DESCRIPTION_MAX_LINES = 2;

    private static final ResourceLocation COMPLETION_TEXTURE = DynamicArea.id("textures/gui/ftb_quest.png");
    private static final AreaIcon COMPLETION_ICON = AreaIcon.texture(COMPLETION_TEXTURE, 128);

    private final ResourceLocation id;
    private final Component title;
    private final String description;
    private final AreaIcon questIcon;

    public FtbQuestAreaContent(ResourceLocation id, Component title, String description, AreaIcon questIcon) {
        this.id = id;
        this.title = title == null ? Component.empty() : title;
        this.description = description == null ? "" : description;
        this.questIcon = questIcon == null ? COMPLETION_ICON : questIcon;
    }

    public static AreaIcon completionIcon() {
        return COMPLETION_ICON;
    }

    @Override
    public ResourceLocation id() {
        return this.id;
    }

    @Override
    public int priority() {
        return AreaPriority.HIGH;
    }

    @Override
    public long displayDurationMs() {
        return Config.values().achievementDurationMs;
    }

    @Override
    public AreaIcon subIslandIcon(long ageMs) {
        return COMPLETION_ICON;
    }

    @Override
    public int subIslandAccentColor() {
        return COLOR_ACCENT;
    }

    private long swapStartMs() {
        return Config.scaledDuration(Config.values().enterDurationMs) + BADGE_HOLD_MS;
    }

    private float badgeExitProgress(long ageMs) {
        return AreaDraw.easeInOutCubic(AreaDraw.clamp(
                (ageMs - this.swapStartMs()) / (float) BADGE_EXIT_MS, 0.0F, 1.0F));
    }

    private float titleEnterProgress(long ageMs) {
        return AreaDraw.easeInOutCubic(AreaDraw.clamp(
                (ageMs - this.swapStartMs() - BADGE_EXIT_MS) / (float) TITLE_ENTER_MS, 0.0F, 1.0F));
    }

    private String badgeText() {
        return Component.translatable("dynamic_area.ftbquest.completed").getString();
    }

    private String titleText() {
        return this.title.getString();
    }

    private String sourceText() {
        return this.description == null ? "" : this.description;
    }

    private List<String> descriptionLines(Font font) {
        String text = this.sourceText();
        if (text.isEmpty()) {
            return List.of();
        }
        float rawLimit = DESCRIPTION_MAX_WIDTH / SOURCE_SCALE;
        List<String> lines = new ArrayList<>(DESCRIPTION_MAX_LINES);
        String remaining = text;
        while (!remaining.isEmpty() && lines.size() < DESCRIPTION_MAX_LINES) {
            if (font.width(remaining) <= rawLimit) {
                lines.add(remaining);
                break;
            }
            if (lines.size() == DESCRIPTION_MAX_LINES - 1) {
                String ellipsis = "…";
                int limit = Math.max(0, (int) (rawLimit - font.width(ellipsis)));
                String fitted = font.plainSubstrByWidth(remaining, limit);
                lines.add(fitted + ellipsis);
                break;
            }
            String fitted = font.plainSubstrByWidth(remaining, (int) rawLimit);
            if (fitted.isEmpty()) {
                fitted = remaining.substring(0, 1);
            }
            lines.add(fitted);
            remaining = remaining.substring(fitted.length()).stripLeading();
        }
        return lines;
    }

    @Override
    public AreaSize measure(AreaMeasureContext context) {
        Font font = context.font();
        float badgeWidth = font.width(this.badgeText());
        float titleWidth = font.width(this.titleText());
        if (context.expanded()) {
            float descriptionWidth = 0.0F;
            for (String line : this.descriptionLines(font)) {
                descriptionWidth = Math.max(descriptionWidth, font.width(line) * SOURCE_SCALE);
            }
            float width = DETAIL_PAD * 2.0F + DETAIL_ICON + DETAIL_GAP
                    + Math.max(badgeWidth, Math.max(titleWidth, descriptionWidth));
            return new AreaSize(Math.max(120.0F, width), DETAIL_HEIGHT);
        }
        float width = COMPACT_PAD * 2.0F + COMPACT_ICON + COMPACT_GAP + Math.max(badgeWidth, titleWidth);
        return new AreaSize(Math.max(64.0F, width), COMPACT_HEIGHT);
    }

    @Override
    public void render(AreaCanvas canvas) {
        GuiGraphics graphics = canvas.graphics();
        Font font = canvas.font();
        float baseAlpha = canvas.alpha();
        if (baseAlpha <= 0.001F) {
            return;
        }

        long age = canvas.ageMs();
        float e = AreaDraw.clamp(canvas.expandProgress(), 0.0F, 1.0F);
        float appear = canvas.appearProgress();
        float slide = 1.0F - appear;
        float badgeExit = this.badgeExitProgress(age);
        float titleEnter = this.titleEnterProgress(age);

        AreaExpandMotion.renderIcon(graphics, e, appear, baseAlpha,
                this::drawCompletionIcon, this::drawQuestIcon);

        String badgeText = this.badgeText();
        String titleText = this.titleText();
        float badgeWidth = font.width(badgeText);
        float titleWidth = font.width(titleText);
        float textAreaWidth = Math.max(badgeWidth, titleWidth);
        float textY = AreaDraw.lerp(COMPACT_TEXT_Y, DETAIL_TITLE_Y, e);
        float slideOffset = slide * 14.0F * (1.0F - e);

        float badgeAlpha = baseAlpha * (1.0F - badgeExit);
        if (badgeAlpha > 0.001F) {
            float compactX = COMPACT_TEXT_X + (textAreaWidth - badgeWidth) / 2.0F;
            float textX = AreaDraw.lerp(compactX, DETAIL_TEXT_X, e) + slideOffset
                    - TEXT_SLIDE_DISTANCE * badgeExit;
            this.drawText(graphics, font, badgeText, textX, textY, COLOR_ACCENT, badgeAlpha);
        }
        float titleAlpha = baseAlpha * titleEnter;
        if (titleAlpha > 0.001F) {
            float compactX = COMPACT_TEXT_X + (textAreaWidth - titleWidth) / 2.0F;
            float textX = AreaDraw.lerp(compactX, DETAIL_TEXT_X, e) + slideOffset
                    - TEXT_SLIDE_DISTANCE * (1.0F - titleEnter);
            this.drawText(graphics, font, titleText, textX, textY, COLOR_ACCENT, titleAlpha);
        }

        float sourceAlpha = baseAlpha * AreaDraw.smoothstep(AreaDraw.clamp((e - 0.3F) / 0.5F, 0.0F, 1.0F));
        if (sourceAlpha > 0.001F) {
            List<String> lines = this.descriptionLines(font);
            for (int i = 0; i < lines.size(); i++) {
                graphics.pose().pushPose();
                graphics.pose().translate(DETAIL_TEXT_X, DETAIL_SOURCE_Y + i * DESCRIPTION_LINE_SPACING, 0.0F);
                graphics.pose().scale(SOURCE_SCALE, SOURCE_SCALE, 1.0F);
                graphics.drawString(font, lines.get(i), 0, 0,
                        AreaDraw.withAlpha(SOURCE_COLOR, sourceAlpha), false);
                graphics.pose().popPose();
            }
        }
    }

    private void drawCompletionIcon(GuiGraphics graphics, float x, float y, float size, float alpha) {
        COMPLETION_ICON.render(graphics, x, y, size, COLOR_ACCENT, alpha);
    }

    private void drawQuestIcon(GuiGraphics graphics, float x, float y, float size, float alpha) {
        this.questIcon.render(graphics, x, y, size, 0xFFFFFFFF, alpha);
    }

    private void drawText(GuiGraphics graphics, Font font, String text, float x, float y, int color, float alpha) {
        graphics.pose().pushPose();
        graphics.pose().translate(x, y, 0.0F);
        graphics.drawString(font, text, 0, 0, AreaDraw.withAlpha(color, alpha), false);
        graphics.pose().popPose();
    }
}
