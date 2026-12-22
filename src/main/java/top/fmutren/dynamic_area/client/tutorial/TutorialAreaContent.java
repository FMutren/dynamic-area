package top.fmutren.dynamic_area.client.tutorial;

import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.Util;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.toasts.TutorialToast;
import net.minecraft.client.tutorial.Tutorial;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import org.jetbrains.annotations.Nullable;
import top.fmutren.dynamic_area.DynamicArea;
import top.fmutren.dynamic_area.api.AreaCanvas;
import top.fmutren.dynamic_area.api.AreaContent;
import top.fmutren.dynamic_area.api.AreaDraw;
import top.fmutren.dynamic_area.api.AreaIcon;
import top.fmutren.dynamic_area.api.AreaMeasureContext;
import top.fmutren.dynamic_area.api.AreaSize;

/**
 * 教程提示通知：使用边框条设计，左侧为原版教程通知图标，右侧为缩略文本；
 * 按住展开键后显示完整标题与说明。
 */
@OnlyIn(Dist.CLIENT)
public final class TutorialAreaContent implements AreaContent {
    public static final float COMPACT_HEIGHT = 30.0F;
    public static final float DETAIL_HEIGHT = 54.0F;
    private static final float COMPACT_PAD = 10.0F;
    private static final float COMPACT_ICON = 16.0F;
    private static final float COMPACT_GAP = 6.0F;
    private static final float DETAIL_PAD = 12.0F;
    private static final float DETAIL_ICON = 20.0F;
    private static final float DETAIL_GAP = 8.0F;
    private static final float COMPACT_TITLE_X = COMPACT_PAD + COMPACT_ICON + COMPACT_GAP;
    private static final float DETAIL_TITLE_X = DETAIL_PAD + DETAIL_ICON + DETAIL_GAP;
    private static final float COMPACT_TITLE_Y = (COMPACT_HEIGHT - 9.0F) / 2.0F;
    private static final float DETAIL_TITLE_Y = 11.0F;
    private static final float DETAIL_MESSAGE_Y = 24.0F;
    private static final float MESSAGE_SCALE = 0.75F;
    private static final int BORDER_COLOR = 0xFF4FA8D8;
    private static final int TITLE_COLOR = 0xFFE8F8FF;
    private static final int MESSAGE_COLOR = 0xFFA0A0A0;

    private static final AtomicInteger DEMO_SEQUENCE = new AtomicInteger();
    private static final long DEMO_PROGRESS_MS = 5000L;
    private final ResourceLocation id;
    private final TutorialToast.Icons tutorialIcon;
    private final AreaIcon icon;
    private final Component title;
    @Nullable
    private final Component message;
    @Nullable
    private final TutorialToast sourceToast;
    private final boolean progressable;
    private final boolean simulateProgress;
    private final long progressStartMs;

    public TutorialAreaContent(TutorialToast.Icons tutorialIcon, Component title, @Nullable Component message,
                               @Nullable TutorialToast sourceToast, boolean progressable) {
        this(DynamicArea.id("tutorial"), tutorialIcon, title, message, sourceToast, progressable, false);
    }

    private TutorialAreaContent(ResourceLocation id, TutorialToast.Icons tutorialIcon, Component title,
                                @Nullable Component message, @Nullable TutorialToast sourceToast,
                                boolean progressable, boolean simulateProgress) {
        this.id = id;
        this.tutorialIcon = tutorialIcon == null ? TutorialToast.Icons.MOVEMENT_KEYS : tutorialIcon;
        this.icon = spriteIcon(spriteFor(this.tutorialIcon));
        this.title = title == null ? Component.empty() : title;
        this.message = message;
        this.sourceToast = sourceToast;
        this.progressable = progressable;
        this.simulateProgress = simulateProgress;
        this.progressStartMs = simulateProgress ? Util.getMillis() : 0L;
    }

    /** 测试用：构造与首次进入世界时相同的 WASD 移动提示，并模拟进度环推进。 */
    public static TutorialAreaContent demo() {
        Component title = Component.translatable("tutorial.move.title",
                Tutorial.key("forward"), Tutorial.key("left"), Tutorial.key("back"), Tutorial.key("right"));
        Component message = Component.translatable("tutorial.move.description", Tutorial.key("jump"));
        return new TutorialAreaContent(DynamicArea.id("tutorial_demo_" + DEMO_SEQUENCE.incrementAndGet()),
                TutorialToast.Icons.MOVEMENT_KEYS, title, message, null, true, true);
    }

    @Override
    public ResourceLocation id() {
        return this.id;
    }

    @Override
    public boolean canExpand() {
        return true;
    }

    @Override
    public int progressRingColor() {
        return this.progressable ? BORDER_COLOR : 0;
    }

    @Override
    public float progressRingPercent() {
        if (!this.progressable) {
            return 0.0F;
        }
        if (this.simulateProgress) {
            return AreaDraw.clamp((Util.getMillis() - this.progressStartMs)
                    / (float) DEMO_PROGRESS_MS * 100.0F, 0.0F, 100.0F);
        }
        if (this.sourceToast == null) {
            return 0.0F;
        }
        return AreaDraw.clamp(TutorialToastAccess.progress(this.sourceToast), 0.0F, 1.0F) * 100.0F;
    }

    @Override
    public AreaSize measure(AreaMeasureContext context) {
        Font font = context.font();
        String titleText = this.title.getString();
        if (context.expanded()) {
            float contentWidth = font.width(titleText);
            if (this.message != null) {
                contentWidth = Math.max(contentWidth, font.width(this.message.getString()) * MESSAGE_SCALE);
            }
            float width = DETAIL_PAD * 2.0F + DETAIL_ICON + DETAIL_GAP + contentWidth;
            return new AreaSize(Math.max(120.0F, width), DETAIL_HEIGHT);
        }
        float width = COMPACT_PAD * 2.0F + COMPACT_ICON + COMPACT_GAP + font.width(titleText);
        return new AreaSize(Math.max(64.0F, width), COMPACT_HEIGHT);
    }

    @Override
    public void render(AreaCanvas canvas) {
        GuiGraphics graphics = canvas.graphics();
        Font font = canvas.font();
        float alpha = canvas.alpha();
        if (alpha <= 0.001F) {
            return;
        }
        float e = AreaDraw.clamp(canvas.expandProgress(), 0.0F, 1.0F);

        float iconX = AreaDraw.lerp(COMPACT_PAD, DETAIL_PAD, e);
        float iconY = AreaDraw.lerp((COMPACT_HEIGHT - COMPACT_ICON) / 2.0F, (DETAIL_HEIGHT - DETAIL_ICON) / 2.0F, e);
        float iconSize = AreaDraw.lerp(COMPACT_ICON, DETAIL_ICON, e);
        this.icon.render(graphics, iconX, iconY, iconSize, 0xFFFFFFFF, alpha);

        String titleText = this.title.getString();
        float titleX = AreaDraw.lerp(COMPACT_TITLE_X, DETAIL_TITLE_X, e);
        float titleY = AreaDraw.lerp(COMPACT_TITLE_Y, DETAIL_TITLE_Y, e);
        graphics.pose().pushPose();
        graphics.pose().translate(titleX, titleY, 0.0F);
        graphics.drawString(font, titleText, 0, 0, AreaDraw.withAlpha(TITLE_COLOR, alpha), false);
        graphics.pose().popPose();

        if (this.message != null) {
            float messageAlpha = alpha * AreaDraw.smoothstep(
                    AreaDraw.clamp((e - 0.3F) / 0.5F, 0.0F, 1.0F));
            if (messageAlpha > 0.001F) {
                graphics.pose().pushPose();
                graphics.pose().translate(DETAIL_TITLE_X, DETAIL_MESSAGE_Y, 0.0F);
                graphics.pose().scale(MESSAGE_SCALE, MESSAGE_SCALE, 1.0F);
                graphics.drawString(font, this.message.getString(), 0, 0,
                        AreaDraw.withAlpha(MESSAGE_COLOR, messageAlpha), false);
                graphics.pose().popPose();
            }
        }
    }

    @Override
    public @Nullable AreaIcon subIslandIcon(long ageMs) {
        return this.icon;
    }

    @Override
    public int subIslandAccentColor() {
        return 0xFFFFFFFF;
    }

    private static AreaIcon spriteIcon(ResourceLocation sprite) {
        return (graphics, x, y, size, color, alpha) -> {
            graphics.pose().pushPose();
            graphics.pose().translate(x, y, 0.0F);
            float scale = size / 20.0F;
            graphics.pose().scale(scale, scale, 1.0F);
            graphics.setColor(1.0F, 1.0F, 1.0F, AreaDraw.clamp(alpha, 0.0F, 1.0F));
            graphics.blitSprite(sprite, 0, 0, 20, 20);
            graphics.setColor(1.0F, 1.0F, 1.0F, 1.0F);
            graphics.pose().popPose();
        };
    }

    private static ResourceLocation spriteFor(TutorialToast.Icons icon) {
        return switch (icon) {
            case MOUSE -> ResourceLocation.withDefaultNamespace("toast/mouse");
            case TREE -> ResourceLocation.withDefaultNamespace("toast/tree");
            case RECIPE_BOOK -> ResourceLocation.withDefaultNamespace("toast/recipe_book");
            case WOODEN_PLANKS -> ResourceLocation.withDefaultNamespace("toast/wooden_planks");
            case SOCIAL_INTERACTIONS -> ResourceLocation.withDefaultNamespace("toast/social_interactions");
            case RIGHT_CLICK -> ResourceLocation.withDefaultNamespace("toast/right_click");
            case MOVEMENT_KEYS -> ResourceLocation.withDefaultNamespace("toast/movement_keys");
        };
    }
}
