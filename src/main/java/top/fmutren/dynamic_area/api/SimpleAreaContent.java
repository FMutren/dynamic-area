package top.fmutren.dynamic_area.api;

import java.util.Objects;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

/**
 * 标准布局的领域内容：紧凑态为“图标 + 标题”胶囊，展开态为“图标 + 标题 + 副标题 + 进度条”
 * 的圆角矩形。JSON 热加载定义也会被转换成本类实例。
 * <p>
 * 尺寸完全按内容计算；也可以通过 Builder 的 {@code minCompactWidth} / {@code minExpandedWidth}
 * 指定最小宽度，通过 {@code expandedHeight} 指定详细高度。
 */
@OnlyIn(Dist.CLIENT)
public final class SimpleAreaContent implements AreaContent {
    public static final float DEFAULT_COMPACT_HEIGHT = 30.0F;
    public static final float DEFAULT_EXPANDED_HEIGHT = 58.0F;

    private static final float PAD_X = 12.0F;
    private static final float COMPACT_ICON = 16.0F;
    private static final float DETAIL_ICON = 22.0F;
    private static final float GAP = 7.0F;
    private static final int SUBTITLE_COLOR = 0xFF9A9A9A;

    private final ResourceLocation id;
    private final AreaIcon icon;
    private final Component title;
    private final Component subtitle;
    private final int accent;
    private final float progress;
    private final int priority;
    private final long durationMs;
    private final boolean expandable;
    private final float minCompactWidth;
    private final float minExpandedWidth;
    private final float expandedHeight;

    private SimpleAreaContent(Builder builder) {
        this.id = builder.id;
        this.icon = builder.icon;
        this.title = builder.title;
        this.subtitle = builder.subtitle;
        this.accent = builder.accent;
        this.progress = AreaDraw.clamp(builder.progress, -1.0F, 1.0F);
        this.priority = builder.priority;
        this.durationMs = builder.durationMs;
        this.expandable = builder.expandable;
        this.minCompactWidth = Math.max(0.0F, builder.minCompactWidth);
        this.minExpandedWidth = Math.max(0.0F, builder.minExpandedWidth);
        this.expandedHeight = Math.max(DEFAULT_COMPACT_HEIGHT, builder.expandedHeight);
    }

    public static Builder builder(ResourceLocation id, Component title, AreaIcon icon) {
        return new Builder(id, title, icon == null ? AreaIcon.NONE : icon);
    }

    public static Builder builder(ResourceLocation id, Component title) {
        return new Builder(id, title, AreaIcon.NONE);
    }

    @Override
    public ResourceLocation id() {
        return this.id;
    }

    @Override
    public int priority() {
        return this.priority;
    }

    @Override
    public boolean canExpand() {
        return this.expandable;
    }

    @Override
    public long displayDurationMs() {
        return this.durationMs;
    }

    @Override
    public AreaIcon subIslandIcon(long ageMs) {
        return this.icon == AreaIcon.NONE ? null : this.icon;
    }

    @Override
    public int subIslandAccentColor() {
        return this.accent;
    }

    private float titleWidth(Font font) {
        return font.width(this.title.getString());
    }

    private float subtitleWidth(Font font) {
        return this.subtitle == null ? 0.0F : font.width(this.subtitle.getString()) * 0.75F;
    }

    @Override
    public AreaSize measure(AreaMeasureContext context) {
        Font font = context.font();
        if (context.expanded()) {
            float contentWidth = Math.max(titleWidth(font), subtitleWidth(font));
            if (this.progress >= 0.0F) {
                contentWidth = Math.max(contentWidth, 64.0F);
            }
            float width = Math.max(this.minExpandedWidth, PAD_X * 2.0F + DETAIL_ICON + GAP + contentWidth);
            return new AreaSize(width, this.expandedHeight);
        }
        float width = Math.max(this.minCompactWidth, PAD_X * 2.0F + COMPACT_ICON + GAP + titleWidth(font));
        return new AreaSize(width, DEFAULT_COMPACT_HEIGHT);
    }

    @Override
    public void render(AreaCanvas canvas) {
        GuiGraphics graphics = canvas.graphics();
        Font font = canvas.font();
        float e = canvas.expandProgress();
        float alpha = canvas.alpha();
        if (alpha <= 0.001F) {
            return;
        }

        // 图标位置在胶囊与详细布局之间插值
        float iconX = PAD_X;
        float compactIconY = (DEFAULT_COMPACT_HEIGHT - COMPACT_ICON) / 2.0F;
        float detailIconY = Math.max(8.0F, (this.expandedHeight - DETAIL_ICON) / 2.0F - 5.0F);
        float iconY = AreaDraw.lerp(compactIconY, detailIconY, e);
        float iconSize = AreaDraw.lerp(COMPACT_ICON, DETAIL_ICON, e);
        this.icon.render(graphics, iconX, iconY, iconSize, this.accent, alpha);

        // 标题
        float compactTextX = PAD_X + COMPACT_ICON + GAP;
        float detailTextX = PAD_X + DETAIL_ICON + GAP;
        float textX = AreaDraw.lerp(compactTextX, detailTextX, e);
        float compactTextY = (DEFAULT_COMPACT_HEIGHT - 9.0F) / 2.0F;
        float detailTitleY = this.subtitle == null ? (this.expandedHeight - 9.0F) / 2.0F - 2.0F : 11.0F;
        float textY = AreaDraw.lerp(compactTextY, detailTitleY, e);
        String titleText = this.title.getString();

        graphics.pose().pushPose();
        graphics.pose().translate(textX, textY, 0.0F);
        graphics.drawString(font, titleText, 0, 0, AreaDraw.withAlpha(this.accent, alpha), false);
        graphics.pose().popPose();

        // 副标题（仅详细态）
        if (this.subtitle != null) {
            float subtitleAlpha = alpha * AreaDraw.smoothstep(e);
            if (subtitleAlpha > 0.001F) {
                graphics.pose().pushPose();
                graphics.pose().translate(detailTextX, 24.0F, 0.0F);
                graphics.pose().scale(0.75F, 0.75F, 1.0F);
                graphics.drawString(font, this.subtitle.getString(), 0, 0,
                        AreaDraw.withAlpha(SUBTITLE_COLOR, subtitleAlpha), false);
                graphics.pose().popPose();
            }
        }

        // 进度条（仅详细态）
        if (this.progress >= 0.0F) {
            float progressAlpha = alpha * AreaDraw.smoothstep(e);
            if (progressAlpha > 0.001F) {
                float barX = PAD_X;
                float barY = this.expandedHeight - 8.0F;
                float barWidth = Math.max(1.0F, canvas.width() - PAD_X * 2.0F);
                float barHeight = 3.0F;
                AreaDraw.fillRounded(graphics, barX, barY, barWidth, barHeight, barHeight / 2.0F,
                        AreaDraw.withAlpha(0x40FFFFFF, progressAlpha));
                float fill = barWidth * AreaDraw.clamp(this.progress, 0.0F, 1.0F);
                if (fill > 0.5F) {
                    AreaDraw.fillRounded(graphics, barX, barY, fill, barHeight, barHeight / 2.0F,
                            AreaDraw.withAlpha(this.accent, progressAlpha));
                }
            }
        }
    }

    /** {@link SimpleAreaContent} 的构造器。 */
    public static final class Builder {
        private final ResourceLocation id;
        private final Component title;
        private AreaIcon icon;
        private Component subtitle;
        private int accent = 0xFFFFFFFF;
        private float progress = -1.0F;
        private int priority = AreaPriority.NORMAL;
        private long durationMs = -1L;
        private boolean expandable = true;
        private float minCompactWidth;
        private float minExpandedWidth;
        private float expandedHeight = DEFAULT_EXPANDED_HEIGHT;

        private Builder(ResourceLocation id, Component title, AreaIcon icon) {
            this.id = Objects.requireNonNull(id, "id");
            this.title = Objects.requireNonNull(title, "title");
            this.icon = Objects.requireNonNull(icon, "icon");
        }

        /** 覆盖图标（默认无图标）。 */
        public Builder icon(AreaIcon icon) {
            this.icon = icon == null ? AreaIcon.NONE : icon;
            return this;
        }

        public Builder subtitle(Component subtitle) {
            this.subtitle = subtitle;
            return this;
        }

        /** 图标、标题与进度条的强调色（ARGB）。 */
        public Builder accent(int accent) {
            this.accent = accent;
            return this;
        }

        /** 进度条数值（0~1）；小于 0 表示不显示进度条。 */
        public Builder progress(float progress) {
            this.progress = progress;
            return this;
        }

        public Builder priority(int priority) {
            this.priority = priority;
            return this;
        }

        /** 自动收起时长；0 表示不自动收起，-1 表示使用配置的默认时长。 */
        public Builder durationMs(long durationMs) {
            this.durationMs = durationMs;
            return this;
        }

        public Builder expandable(boolean expandable) {
            this.expandable = expandable;
            return this;
        }

        public Builder minCompactWidth(float minCompactWidth) {
            this.minCompactWidth = minCompactWidth;
            return this;
        }

        public Builder minExpandedWidth(float minExpandedWidth) {
            this.minExpandedWidth = minExpandedWidth;
            return this;
        }

        public Builder expandedHeight(float expandedHeight) {
            this.expandedHeight = expandedHeight;
            return this;
        }

        public SimpleAreaContent build() {
            return new SimpleAreaContent(this);
        }
    }
}
