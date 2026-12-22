package top.fmutren.dynamic_area.client.achievement;

import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.advancements.AdvancementType;
import net.minecraft.advancements.DisplayInfo;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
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
 * 成就通知内容：完整实现灵动领域式成就通知动画。
 * <ol>
 *     <li>胶囊从中间向两侧展开，左侧奖杯图标与右侧“进度/目标/挑战已达成”一起滑出；</li>
 *     <li>滑动完成后停 0.5 秒，状态文字在 0.2 秒内向左慢速滑动并淡出，随后成就名称在 0.2 秒内向右滑入渐显；</li>
 *     <li>按展开键后，奖杯翻转并切换为成就本身图标，位移到左上角并放大；</li>
 *     <li>详细态中成就名称位于图标右侧，下方显示灰色小字来源。</li>
 * </ol>
 * 图标与文字颜色由成就类型决定：普通白色、目标紫色、挑战金色。
 */
@OnlyIn(Dist.CLIENT)
public final class AchievementAreaContent implements AreaContent {
    public static final float COMPACT_HEIGHT = 30.0F;
    public static final float DETAIL_HEIGHT = 54.0F;
    public static final long BADGE_HOLD_MS = 500L;
    /** 状态文字向左移动并淡出的时长（时间不变）。 */
    public static final long BADGE_EXIT_MS = 200L;
    /** 状态文字完全退出后，成就名称向右滑入渐显的时长。 */
    public static final long TITLE_ENTER_MS = 200L;
    /** 同时间内位移越小，滑动速度越慢。 */
    private static final float TEXT_SLIDE_DISTANCE = 6.0F;

    public static final int COLOR_TASK = 0xFFFFFFFF;
    public static final int COLOR_GOAL = 0xFFA855F7;
    public static final int COLOR_CHALLENGE = 0xFFFFD24A;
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

    private static final ResourceLocation TROPHY_TEXTURE = DynamicArea.id("textures/gui/trophy.png");
    private static final AreaIcon TROPHY_ICON = AreaIcon.texture(TROPHY_TEXTURE, 128);

    private static final AtomicInteger DEMO_SEQUENCE = new AtomicInteger();
    private final ResourceLocation id;
    private final Component title;
    private final Component source;
    private final ItemStack icon;
    private final AreaIcon itemIcon;
    private final AdvancementType type;

    /**
     * @param title  成就名称
     * @param source 成就来源（显示为“来源：xxx”）
     * @param icon   成就本身图标
     * @param type   成就类型，决定配色与状态文字
     */
    public AchievementAreaContent(Component title, Component source, ItemStack icon, AdvancementType type) {
        this(title, source, icon, type, DynamicArea.id("achievement"));
    }

    private AchievementAreaContent(Component title, Component source, ItemStack icon, AdvancementType type,
                                   ResourceLocation id) {
        this.id = id;
        this.title = title;
        this.source = source;
        this.icon = icon == null ? ItemStack.EMPTY : icon.copy();
        this.itemIcon = AreaIcon.item(this.icon);
        this.type = type == null ? AdvancementType.TASK : type;
    }

    /** 从原版成就显示信息构造。 */
    public static AchievementAreaContent from(DisplayInfo display, Component source) {
        return new AchievementAreaContent(display.getTitle(), source, display.getIcon(), display.getType());
    }

    /** 构造一个演示用的成就通知（设置界面与命令测试用）。 */
    public static AchievementAreaContent demo(AdvancementType type) {
        ItemStack icon = switch (type) {
            case GOAL -> new ItemStack(Items.DIAMOND);
            case CHALLENGE -> new ItemStack(Items.NETHER_STAR);
            default -> new ItemStack(Items.BOOK);
        };
        return new AchievementAreaContent(
                Component.translatable("dynamic_area.demo.title"),
                Component.translatable("dynamic_area.demo.source"),
                icon,
                type,
                DynamicArea.id("achievement_demo_" + DEMO_SEQUENCE.incrementAndGet()));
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
        return TROPHY_ICON;
    }

    @Override
    public int subIslandAccentColor() {
        return accentColor(this.type);
    }

    /** 成就类型对应的强调色：普通白色、目标紫色、挑战金色。 */
    public static int accentColor(AdvancementType type) {
        return switch (type) {
            case GOAL -> COLOR_GOAL;
            case CHALLENGE -> COLOR_CHALLENGE;
            default -> COLOR_TASK;
        };
    }

    private long swapStartMs() {
        return Config.scaledDuration(Config.values().enterDurationMs) + BADGE_HOLD_MS;
    }

    /** 状态文字退出进度：0 之前完整展示，0→1 向左移动并渐隐。 */
    private float badgeExitProgress(long ageMs) {
        return AreaDraw.easeInOutCubic(AreaDraw.clamp(
                (ageMs - this.swapStartMs()) / (float) BADGE_EXIT_MS, 0.0F, 1.0F));
    }

    /** 成就名称进入进度：状态文字完全退出后才从 0→1，向右移动并渐显。 */
    private float titleEnterProgress(long ageMs) {
        return AreaDraw.easeInOutCubic(AreaDraw.clamp(
                (ageMs - this.swapStartMs() - BADGE_EXIT_MS) / (float) TITLE_ENTER_MS, 0.0F, 1.0F));
    }

    private String badgeText() {
        return this.type.getDisplayName().getString();
    }

    private String titleText() {
        return this.title.getString();
    }

    private String sourceLine() {
        return Component.translatable("dynamic_area.achievement.source", this.source).getString();
    }

    @Override
    public AreaSize measure(AreaMeasureContext context) {
        Font font = context.font();
        float badgeWidth = font.width(this.badgeText());
        float titleWidth = font.width(this.titleText());
        float sourceWidth = font.width(this.sourceLine()) * SOURCE_SCALE;
        if (context.expanded()) {
            // 详细态宽度同时容纳状态文字、成就名称与来源，保证状态文字未切换时宽度也不跳变
            float width = DETAIL_PAD * 2.0F + DETAIL_ICON + DETAIL_GAP
                    + Math.max(badgeWidth, Math.max(titleWidth, sourceWidth));
            return new AreaSize(Math.max(120.0F, width), DETAIL_HEIGHT);
        }
        // 紧凑态预先按两种文字中较宽的一个预留宽度：状态文字 → 成就名称切换时胶囊宽度不变，
        // 不会出现宽度拉伸造成的卡顿或闪烁。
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
        int accent = accentColor(this.type);

        // ---------------- 左侧图标：滑出 + 双轴翻转 + 切换成成就图标 ----------------
        AreaExpandMotion.renderIcon(graphics, e, appear, baseAlpha,
                this::drawTrophyIcon, this::drawAdvancementIcon);

        // ---------------- 右侧主文字：先展示状态文字，再分两步顺序切换 ----------------
        // 文字切换只由 ageMs 驱动，展开详细界面不会提前把状态文字替换成成就名称。
        // 第一步：状态文字向左滑动并淡出；第二步（完全退出后）：成就名称向右滑入并渐显。
        // 两段动画不同时出现，避免叠字造成的闪烁；紧凑态宽度按较宽文字预留，切换期间宽度不变。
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
            this.drawText(graphics, font, badgeText, textX, textY, accent, badgeAlpha);
        }
        float titleAlpha = baseAlpha * titleEnter;
        if (titleAlpha > 0.001F) {
            float compactX = COMPACT_TEXT_X + (textAreaWidth - titleWidth) / 2.0F;
            // 从偏左位置向右移动到最终位置，同时渐显
            float textX = AreaDraw.lerp(compactX, DETAIL_TEXT_X, e) + slideOffset
                    - TEXT_SLIDE_DISTANCE * (1.0F - titleEnter);
            this.drawText(graphics, font, titleText, textX, textY, accent, titleAlpha);
        }

        // ---------------- 来源：详细态下方的灰色小字 ----------------
        float sourceAlpha = baseAlpha * AreaDraw.smoothstep(AreaDraw.clamp((e - 0.3F) / 0.5F, 0.0F, 1.0F));
        if (sourceAlpha > 0.001F) {
            graphics.pose().pushPose();
            graphics.pose().translate(DETAIL_TEXT_X, DETAIL_SOURCE_Y, 0.0F);
            graphics.pose().scale(SOURCE_SCALE, SOURCE_SCALE, 1.0F);
            graphics.drawString(font, this.sourceLine(), 0, 0,
                    AreaDraw.withAlpha(SOURCE_COLOR, sourceAlpha), false);
            graphics.pose().popPose();
        }
    }

    private void drawTrophyIcon(GuiGraphics graphics, float x, float y, float size, float alpha) {
        TROPHY_ICON.render(graphics, x, y, size, accentColor(this.type), alpha);
    }

    private void drawAdvancementIcon(GuiGraphics graphics, float x, float y, float size, float alpha) {
        this.itemIcon.render(graphics, x, y, size, 0xFFFFFFFF, alpha);
    }

    private void drawText(GuiGraphics graphics, Font font, String text, float x, float y, int color, float alpha) {
        graphics.pose().pushPose();
        graphics.pose().translate(x, y, 0.0F);
        graphics.drawString(font, text, 0, 0, AreaDraw.withAlpha(color, alpha), false);
        graphics.pose().popPose();
    }
}
