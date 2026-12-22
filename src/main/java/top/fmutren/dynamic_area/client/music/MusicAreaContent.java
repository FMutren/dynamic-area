package top.fmutren.dynamic_area.client.music;

import java.util.Locale;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import top.fmutren.dynamic_area.api.AreaCanvas;
import top.fmutren.dynamic_area.api.AreaContent;
import top.fmutren.dynamic_area.api.AreaDraw;
import top.fmutren.dynamic_area.api.AreaIcon;
import top.fmutren.dynamic_area.api.AreaMeasureContext;
import top.fmutren.dynamic_area.api.AreaSize;
import top.fmutren.dynamic_area.api.ProgressRingAnimation;
import top.fmutren.dynamic_area.DynamicArea;
import top.fmutren.dynamic_area.api.InteractiveAreaContent;

/**
 * 音乐播放岛。紧凑态左侧为封面/唱片、右侧为当前播放时间；展开后左侧在 Net Music 唱片上
 * 从方形封面翻转为顺时针旋转、填满圆盘的圆形封面，右侧显示歌曲名、作者与时间，底部提供上一首/暂停/下一首按钮。
 */
@OnlyIn(Dist.CLIENT)
public final class MusicAreaContent implements AreaContent, InteractiveAreaContent {
    private static final float COMPACT_HEIGHT = 34.0F;
    private static final float DETAIL_HEIGHT = 92.0F;
    private static final float COMPACT_ART_X = 8.0F;
    private static final float COMPACT_ART_Y = 6.0F;
    private static final float COMPACT_ART_SIZE = 22.0F;
    /** 与 AreaManager 的子岛图标布局一致：直径按 16/30 缩放，左边距（内容坐标）为 10。 */
    private static final float SUB_ISLAND_ICON_SCALE = 16.0F / 30.0F;
    private static final float SUB_ISLAND_ICON_INSET = 10.0F;
    private static final float COMPACT_BAR_X = 38.0F;
    private static final float COMPACT_BAR_Y = 26.0F;
    private static final float COMPACT_TITLE_X = 38.0F;
    private static final float COMPACT_TITLE_Y = (COMPACT_HEIGHT - 9.0F) / 2.0F;
    private static final float DETAIL_ART_X = 14.0F;
    private static final float DETAIL_ART_Y = 14.0F;
    private static final float DETAIL_ART_SIZE = 64.0F;
    private static final float DETAIL_TEXT_X = 88.0F;
    private static final float DETAIL_TITLE_Y = 12.0F;
    private static final float DETAIL_ARTIST_Y = 27.0F;
    private static final float DETAIL_TIME_Y = 12.0F;
    private static final float DETAIL_BAR_Y = 44.0F;
    private static final float DETAIL_BUTTON_Y = 62.0F;
    private static final float DETAIL_BUTTON_SIZE = 18.0F;
    private static final float DETAIL_BUTTON_GAP = 6.0F;
    private static final float DETAIL_MIN_WIDTH = 240.0F;
    private static final float DETAIL_MAX_WIDTH = 360.0F;
    private static final float COMPACT_MIN_WIDTH = 160.0F;
    private static final float COMPACT_MAX_WIDTH = 240.0F;
    private static final float DETAIL_PAD_RIGHT = 14.0F;
    private static final float DETAIL_BUTTONS_WIDTH = DETAIL_BUTTON_SIZE * 3.0F + DETAIL_BUTTON_GAP * 2.0F;
    private static final float LYRIC_X = DETAIL_TEXT_X + DETAIL_BUTTONS_WIDTH + 8.0F;
    private static final float LYRIC_MIN_WIDTH = 80.0F;
    private static final float LYRIC_SCALE = 0.75F;
    private static final int LYRIC_COLOR = 0xFFB8B8B8;
    private static final int TITLE_COLOR = 0xFFFFFFFF;
    private static final int MUTED_COLOR = 0xFFA0A0A0;
    private static final int TIME_COLOR = 0xFFFFFFFF;
    private static final int DETAIL_TIME_COLOR = 0xFFA0A0A0;
    private static final int BAR_BACKGROUND = 0x40FFFFFF;
    private static final int BAR_FILL = 0xFFFFFFFF;
    private static final int BUTTON_ICON = 0xFFFFFFFF;
    private static final int BUTTON_ICON_DISABLED = 0x66FFFFFF;
    private static final float DETAIL_COVER_ROTATION_DEGREES_PER_MS = 0.036F;
    private static final ResourceLocation PREVIOUS_ICON = DynamicArea.id("textures/gui/music/previous.png");
    private static final ResourceLocation NEXT_ICON = DynamicArea.id("textures/gui/music/next.png");
    private static final ResourceLocation PAUSE_ICON = DynamicArea.id("textures/gui/music/pause.png");
    private static final ResourceLocation PLAY_ICON = DynamicArea.id("textures/gui/music/play.png");

    private final ResourceLocation id;
    private MusicDiscMetadata metadata = MusicDiscMetadata.empty();
    private MusicPlaybackControl control;
    private long elapsedTicks;
    private long totalTicks;
    private boolean playing;
    private boolean canPrevious;
    private boolean canNext;
    private float detailCoverAngle;
    private long lastUpdateMs = -1L;
    private boolean hasUpdate;
    private long scrollClockMs;
    private String marqueeTitle = "";
    private long titleScrollStartClock;
    private String lyricLine = "";
    private long lyricScrollStartClock;

    public MusicAreaContent(ResourceLocation id, MusicPlaybackControl control) {
        this.id = id;
        this.control = control;
    }

    public void update(MusicDiscMetadata metadata, long elapsedTicks, boolean playing,
                       boolean canPrevious, boolean canNext, MusicPlaybackControl control, long nowMs) {
        MusicDiscMetadata previous = this.metadata;
        boolean newSong = this.hasUpdate && previous != null
                && (!previous.title().equals(metadata.title()) || !previous.artist().equals(metadata.artist())
                || previous.netMusic() != metadata.netMusic());
        if (newSong) {
            this.detailCoverAngle = 0.0F;
        }
        long delta = 0L;
        if (this.lastUpdateMs >= 0L && playing && this.playing) {
            delta = Math.max(0L, Math.min(1000L, nowMs - this.lastUpdateMs));
            this.scrollClockMs += delta;
            if (!newSong) {
                this.detailCoverAngle = (this.detailCoverAngle + delta * DETAIL_COVER_ROTATION_DEGREES_PER_MS) % 360.0F;
            }
        }
        this.metadata = metadata;
        this.totalTicks = Math.max(0L, metadata.totalTicks());
        this.elapsedTicks = this.totalTicks > 0L
                ? Math.max(0L, Math.min(this.totalTicks, elapsedTicks))
                : Math.max(0L, elapsedTicks);
        this.playing = playing;
        this.canPrevious = canPrevious;
        this.canNext = canNext;
        this.control = control;
        this.lastUpdateMs = nowMs;
        this.hasUpdate = true;

        String currentTitle = this.title();
        if (!currentTitle.equals(this.marqueeTitle)) {
            this.marqueeTitle = currentTitle;
            this.titleScrollStartClock = this.scrollClockMs;
        }
        String currentLyric = NetEaseLyrics.currentLine(metadata.songId(), this.elapsedTicks);
        if (currentLyric == null) {
            currentLyric = "";
        }
        if (!currentLyric.equals(this.lyricLine)) {
            this.lyricLine = currentLyric;
            this.lyricScrollStartClock = this.scrollClockMs;
        }
    }

    @Override
    public ResourceLocation id() {
        return this.id;
    }

    @Override
    public boolean canExpand() {
        return true;
    }

    /** 由播放源负责暂停 10 秒后的移除，不使用管理器自身的显示时长计时。 */
    @Override
    public long displayDurationMs() {
        return 0L;
    }

    @Override
    public AreaSize measure(AreaMeasureContext context) {
        Font font = context.font();
        String title = this.title();
        String artist = this.artist();
        String compactTime = formatTicks(this.elapsedTicks);
        String detailTime = detailTimeText();
        if (!context.expanded()) {
            float titleWidth = Math.min(120.0F, font.width(title));
            float contentWidth = titleWidth > 0.0F ? titleWidth + 8.0F : 0.0F;
            float width = Math.max(COMPACT_MIN_WIDTH,
                    8.0F + COMPACT_ART_SIZE + 8.0F + contentWidth
                            + Math.max(font.width(compactTime), 50.0F) + 10.0F);
            return new AreaSize(Math.min(COMPACT_MAX_WIDTH, width), COMPACT_HEIGHT);
        }
        float titleWidth = font.width(title);
        float artistWidth = font.width(artist) * 0.75F;
        float timeWidth = font.width(detailTime);
        float rightWidth = Math.max(DETAIL_BUTTONS_WIDTH,
                Math.max(artistWidth, titleWidth + timeWidth + 8.0F));
        float width = Math.max(DETAIL_MIN_WIDTH, DETAIL_TEXT_X + rightWidth + DETAIL_PAD_RIGHT);
        return new AreaSize(Math.min(DETAIL_MAX_WIDTH, width), DETAIL_HEIGHT);
    }

    @Override
    public void render(AreaCanvas canvas) {
        MusicDiscMetadata current = this.metadata;
        float alpha = canvas.alpha();
        if (alpha <= 0.001F || current == null) {
            return;
        }
        GuiGraphics graphics = canvas.graphics();
        Font font = canvas.font();
        float e = AreaDraw.clamp(canvas.expandProgress(), 0.0F, 1.0F);
        float areaWidth = canvas.width();
        float areaHeight = canvas.height();
        if (areaWidth <= 0.0F || areaHeight <= 0.0F) {
            return;
        }

        float artX = AreaDraw.lerp(COMPACT_ART_X, DETAIL_ART_X, e);
        float artY = AreaDraw.lerp(COMPACT_ART_Y, DETAIL_ART_Y, e);
        float artSize = AreaDraw.lerp(COMPACT_ART_SIZE, DETAIL_ART_SIZE, e);
        // 主岛收缩成子岛时，专辑图标平滑缩到子岛图标的尺寸和位置；升回主岛时反向展开。
        float subIslandMorph = AreaDraw.clamp(canvas.subIslandMorph(), 0.0F, 1.0F);
        if (subIslandMorph > 0.001F) {
            float iconSize = areaHeight * SUB_ISLAND_ICON_SCALE;
            artX = AreaDraw.lerp(artX, SUB_ISLAND_ICON_INSET, subIslandMorph);
            artY = AreaDraw.lerp(artY, (areaHeight - iconSize) / 2.0F, subIslandMorph);
            artSize = AreaDraw.lerp(artSize, iconSize, subIslandMorph);
        }
        this.drawArtwork(graphics, artX, artY, artSize, e, alpha);

        // 进度条：从缩略态右侧下方移动到详细态文字区下方，始终从左向右前进。
        float barX = AreaDraw.lerp(COMPACT_BAR_X, DETAIL_TEXT_X, e);
        float barY = AreaDraw.lerp(COMPACT_BAR_Y, DETAIL_BAR_Y, e);
        float barRightPad = AreaDraw.lerp(10.0F, DETAIL_PAD_RIGHT, e);
        float barWidth = Math.max(0.0F, areaWidth - barX - barRightPad);
        if (barWidth > 0.5F) {
            float barHeight = 3.0F;
            AreaDraw.fillRounded(graphics, barX, barY, barWidth, barHeight, barHeight / 2.0F,
                    scaleAlpha(BAR_BACKGROUND, alpha));
            float progress = this.progress();
            if (progress > 0.001F) {
                AreaDraw.fillRounded(graphics, barX, barY, barWidth * progress, barHeight, barHeight / 2.0F,
                        AreaDraw.withAlpha(BAR_FILL, alpha));
            }
        }

        String compactTime = formatTicks(this.elapsedTicks);
        String detailTime = detailTimeText();
        float compactTimeWidth = font.width(compactTime);
        float detailTimeWidth = font.width(detailTime);
        float compactTimeX = areaWidth - 10.0F - compactTimeWidth;
        float detailTimeX = areaWidth - DETAIL_PAD_RIGHT - detailTimeWidth;

        // 歌曲名称：缩略态位于封面与时间之间，展开时平滑移动到详细态标题位置。
        float titleX = AreaDraw.lerp(COMPACT_TITLE_X, DETAIL_TEXT_X, e);
        float titleY = AreaDraw.lerp(COMPACT_TITLE_Y, DETAIL_TITLE_Y, e);
        float compactTitleWidth = Math.max(0.0F, compactTimeX - 8.0F - COMPACT_TITLE_X);
        float detailTitleWidth = Math.max(0.0F, detailTimeX - 8.0F - DETAIL_TEXT_X);
        float titleWidth = AreaDraw.lerp(compactTitleWidth, detailTitleWidth, e);
        drawMarquee(graphics, font, this.title(), titleX, titleY,
                AreaDraw.withAlpha(TITLE_COLOR, alpha), titleWidth, 1.0F,
                this.titleScrollStartClock, this.scrollClockMs);

        float compactTimeAlpha = alpha
                * compactTimeVisibility(areaWidth, compactTimeWidth)
                * (1.0F - AreaDraw.smoothstep(AreaDraw.clamp(e / 0.45F, 0.0F, 1.0F)));
        if (compactTimeAlpha > 0.001F) {
            drawText(graphics, font, compactTime, compactTimeX,
                    (COMPACT_HEIGHT - 9.0F) / 2.0F, AreaDraw.withAlpha(TIME_COLOR, compactTimeAlpha));
        }

        float detailTextAlpha = alpha * AreaDraw.smoothstep(AreaDraw.clamp((e - 0.20F) / 0.50F, 0.0F, 1.0F));
        if (detailTextAlpha > 0.001F) {
            drawText(graphics, font, detailTime, detailTimeX, DETAIL_TIME_Y,
                    AreaDraw.withAlpha(DETAIL_TIME_COLOR, detailTextAlpha));

            String artist = this.artist();
            if (!artist.isEmpty()) {
                float maxArtistWidth = Math.max(0.0F, areaWidth - DETAIL_TEXT_X - DETAIL_PAD_RIGHT);
                String artistText = font.plainSubstrByWidth(artist, (int) (maxArtistWidth / 0.75F));
                if (!artistText.isEmpty()) {
                    graphics.pose().pushPose();
                    graphics.pose().translate(DETAIL_TEXT_X, DETAIL_ARTIST_Y, 0.0F);
                    graphics.pose().scale(0.75F, 0.75F, 1.0F);
                    graphics.drawString(font, artistText, 0, 0,
                            AreaDraw.withAlpha(MUTED_COLOR, detailTextAlpha), false);
                    graphics.pose().popPose();
                }
            }
        }

        float buttonAlpha = alpha * AreaDraw.smoothstep(AreaDraw.clamp((e - 0.55F) / 0.35F, 0.0F, 1.0F));
        if (buttonAlpha > 0.001F) {
            boolean toggleEnabled = this.canTogglePlayback();
            boolean previousEnabled = this.canSkipPrevious();
            boolean nextEnabled = this.canSkipNext();
            float previousX = DETAIL_TEXT_X;
            float pauseX = previousX + DETAIL_BUTTON_SIZE + DETAIL_BUTTON_GAP;
            float nextX = pauseX + DETAIL_BUTTON_SIZE + DETAIL_BUTTON_GAP;
            drawButton(graphics, previousX, DETAIL_BUTTON_Y, DETAIL_BUTTON_SIZE, buttonAlpha,
                    previousEnabled, PREVIOUS_ICON);
            drawButton(graphics, pauseX, DETAIL_BUTTON_Y, DETAIL_BUTTON_SIZE, buttonAlpha,
                    toggleEnabled, this.playing ? PAUSE_ICON : PLAY_ICON);
            drawButton(graphics, nextX, DETAIL_BUTTON_Y, DETAIL_BUTTON_SIZE, buttonAlpha,
                    nextEnabled, NEXT_ICON);

            // 右下角空余位置放当前歌词；宽度不足时隐藏，避免挤压按钮和时间。
            float lyricWidth = areaWidth - DETAIL_PAD_RIGHT - LYRIC_X;
            if (lyricWidth >= LYRIC_MIN_WIDTH && !this.lyricLine.isEmpty()) {
                float lyricY = DETAIL_BUTTON_Y + (DETAIL_BUTTON_SIZE - 9.0F * LYRIC_SCALE) / 2.0F;
                drawMarquee(graphics, font, this.lyricLine, LYRIC_X, lyricY,
                        AreaDraw.withAlpha(LYRIC_COLOR, buttonAlpha), lyricWidth, LYRIC_SCALE,
                        this.lyricScrollStartClock, this.scrollClockMs);
            }
        }
    }

    @Override
    public boolean onAreaClick(double localX, double localY, float expandProgress, float width, float height) {
        if (expandProgress < 0.55F || this.metadata == null) {
            return false;
        }
        float previousX = DETAIL_TEXT_X;
        float pauseX = previousX + DETAIL_BUTTON_SIZE + DETAIL_BUTTON_GAP;
        float nextX = pauseX + DETAIL_BUTTON_SIZE + DETAIL_BUTTON_GAP;
        if (insideButton(localX, localY, previousX)) {
            this.triggerPrevious();
            return true;
        }
        if (insideButton(localX, localY, pauseX)) {
            if (this.playing) {
                this.triggerPause();
            } else {
                this.triggerPlay();
            }
            return true;
        }
        if (insideButton(localX, localY, nextX)) {
            this.triggerNext();
            return true;
        }
        return false;
    }

    @Override
    public boolean onAreaNavigation(boolean left) {
        // 只有当前主岛是音乐岛时管理器才会调用这里。即使按钮灰显（暂停或没有上一首/下一首），
        // 也消费该按键，避免主岛队列意外切换；只有按钮启用时才真正切歌，与详细界面的 UI 保持一致。
        if (left) {
            this.triggerPrevious();
        } else {
            this.triggerNext();
        }
        return true;
    }

    @Override
    @Nullable
    public AreaIcon subIslandIcon(long ageMs) {
        if (this.metadata != null && this.metadata.netMusic() && this.metadata.cover() != null) {
            ResourceLocation cover = this.metadata.cover();
            return (graphics, x, y, size, color, alpha) -> {
                graphics.pose().pushPose();
                graphics.pose().translate(x, y, 0.0F);
                drawCoverTexture(graphics, cover, 0.0F, 0.0F, size, alpha);
                graphics.pose().popPose();
            };
        }
        ItemStack disc = this.metadata == null ? ItemStack.EMPTY : this.metadata.disc();
        return disc.isEmpty() ? null : AreaIcon.item(disc);
    }

    @Override
    public int subIslandAccentColor() {
        return 0xFFFFFFFF;
    }

    @Override
    public int subIslandProgressRingColor() {
        return CoverColorExtractor.dominantColor(this.metadata == null ? null : this.metadata.cover());
    }

    @Override
    public float subIslandProgressRingPercent() {
        return this.progress() * 100.0F;
    }

    @Override
    public boolean subIslandProgressRingAnimated() {
        return true;
    }

    @Override
    public ProgressRingAnimation progressRingAnimation() {
        // 音乐岛的进度环只在子岛显示；子岛出现/升回主岛时按转场时长填充/缩回。
        return ProgressRingAnimation.FILL;
    }

    /** 暂停/播放按钮的启用条件；UI 与点击/快捷键共用，避免灰色按钮仍可操作。 */
    private boolean canTogglePlayback() {
        return this.control != null && this.metadata != null
                && (!this.metadata.title().isEmpty() || !this.metadata.disc().isEmpty());
    }

    /** 上一首按钮的启用条件；UI 与点击/快捷键共用。 */
    private boolean canSkipPrevious() {
        return this.control != null && this.playing && this.canPrevious;
    }

    /** 下一首按钮的启用条件；UI 与点击/快捷键共用。 */
    private boolean canSkipNext() {
        return this.control != null && this.playing && this.canNext;
    }

    private void triggerPause() {
        if (this.canTogglePlayback() && this.playing) {
            this.control.pause();
        }
    }

    private void triggerPlay() {
        if (this.canTogglePlayback() && !this.playing) {
            this.control.play();
        }
    }

    private void triggerPrevious() {
        if (this.canSkipPrevious()) {
            this.control.previous();
        }
    }

    private void triggerNext() {
        if (this.canSkipNext()) {
            this.control.next();
        }
    }

    private static boolean insideButton(double x, double y, float buttonX) {
        return x >= buttonX && x <= buttonX + DETAIL_BUTTON_SIZE
                && y >= DETAIL_BUTTON_Y && y <= DETAIL_BUTTON_Y + DETAIL_BUTTON_SIZE;
    }

    private void drawArtwork(GuiGraphics graphics, float x, float y, float size, float e, float alpha) {
        if (size <= 0.5F || this.metadata == null) {
            return;
        }
        if (!this.metadata.netMusic() || this.metadata.cover() == null) {
            drawDisc(graphics, x, y, size, alpha);
            return;
        }
        float flip = AreaDraw.smoothstep(AreaDraw.clamp(e, 0.0F, 1.0F));
        float scaleX = Math.abs((float) Math.cos(Math.PI * flip));
        graphics.pose().pushPose();
        graphics.pose().translate(x + size / 2.0F, y + size / 2.0F, 0.0F);
        graphics.pose().scale(scaleX, 1.0F, 1.0F);
        if (flip < 0.5F) {
            graphics.pose().translate(-size / 2.0F, -size / 2.0F, 0.0F);
            this.drawCover(graphics, size, alpha);
        } else {
            graphics.pose().mulPose(new Quaternionf().rotationZ((float) Math.toRadians(this.detailCoverAngle)));
            graphics.pose().translate(-size / 2.0F, -size / 2.0F, 0.0F);
            this.drawCircularCover(graphics, size, alpha);
        }
        graphics.pose().popPose();
    }

    private void drawDisc(GuiGraphics graphics, float x, float y, float size, float alpha) {
        ItemStack disc = this.metadata == null ? ItemStack.EMPTY : this.metadata.disc();
        if (disc.isEmpty()) {
            return;
        }
        graphics.pose().pushPose();
        graphics.pose().translate(x, y, 0.0F);
        float scale = size / 16.0F;
        graphics.pose().scale(scale, scale, 1.0F);
        graphics.setColor(1.0F, 1.0F, 1.0F, AreaDraw.clamp(alpha, 0.0F, 1.0F));
        graphics.renderFakeItem(disc, 0, 0);
        graphics.setColor(1.0F, 1.0F, 1.0F, 1.0F);
        graphics.pose().popPose();
    }

    /** 在已平移到左上角、单位为实际展示尺寸的坐标系中绘制封面。 */
    private void drawCover(GuiGraphics graphics, float size, float alpha) {
        ResourceLocation cover = this.metadata == null ? null : this.metadata.cover();
        if (cover != null) {
            drawCoverTexture(graphics, cover, 0.0F, 0.0F, size, alpha);
            return;
        }
        ItemStack disc = this.metadata == null ? ItemStack.EMPTY : this.metadata.disc();
        if (!disc.isEmpty()) {
            this.drawDisc(graphics, 0.0F, 0.0F, size, alpha);
            return;
        }
        AreaDraw.fillRounded(graphics, 0.0F, 0.0F, size, size, size * 0.12F,
                AreaDraw.withAlpha(0xFF2A2A2A, alpha));
    }

    /**
     * 详细界面左侧：保留白色外描边，内部由圆形裁剪后的封面填满，不再绘制黑胶唱片。
     */
    private void drawCircularCover(GuiGraphics graphics, float size, float alpha) {
        ResourceLocation cover = this.metadata == null ? null : this.metadata.cover();
        ResourceLocation circular = cover == null ? null : CircularCoverTexture.get(cover);
        if (circular == null) {
            this.drawDisc(graphics, 0.0F, 0.0F, size, alpha);
            return;
        }
        float outline = Math.max(1.5F, size * 0.035F);
        float coverSize = Math.max(0.0F, size - outline * 2.0F);
        AreaDraw.fillRounded(graphics, 0.0F, 0.0F, size, size, size / 2.0F,
                AreaDraw.withAlpha(0xFFFFFFFF, alpha));
        drawCoverTexture(graphics, circular, outline, outline, coverSize, alpha);
    }

    private static void drawCoverTexture(GuiGraphics graphics, ResourceLocation texture, float x, float y,
                                         float size, float alpha) {
        if (alpha <= 0.001F) {
            return;
        }
        int argb = AreaDraw.withAlpha(0xFFFFFFFF, alpha);
        drawTexture(graphics, texture, x, y, size, argb);
    }

    private static void drawText(GuiGraphics graphics, Font font, String text, float x, float y, int color) {
        graphics.pose().pushPose();
        graphics.pose().translate(x, y, 0.0F);
        graphics.drawString(font, text, 0, 0, color, false);
        graphics.pose().popPose();
    }

    /**
     * 单行滚动文字：文字能放下时直接绘制；放不下时按字符窗口逐步滚动，
     * 避免在 HUD 中额外使用裁剪区域。
     */
    private static void drawMarquee(GuiGraphics graphics, Font font, String text, float x, float y, int color,
                                    float maxWidth, float scale, long startClock, long nowClock) {
        if (text == null || text.isEmpty() || maxWidth <= 1.0F || ((color >>> 24) & 0xFF) == 0) {
            return;
        }
        float available = maxWidth / Math.max(0.01F, scale);
        if (available <= 1.0F) {
            return;
        }
        String window;
        if (font.width(text) <= available) {
            window = text;
        } else {
            int fitChars = Math.max(1, font.plainSubstrByWidth(text, (int) available).length());
            int maxStart = Math.max(0, text.length() - fitChars);
            long age = Math.max(0L, nowClock - startClock);
            long stepMs = 260L;
            int pauseSteps = 6;
            long cycle = maxStart + pauseSteps + 1L;
            long position = (age / stepMs) % Math.max(1L, cycle);
            int start = (int) Math.min(maxStart, Math.max(0L, position - pauseSteps));
            window = font.plainSubstrByWidth(text.substring(start), (int) available);
        }
        if (window.isEmpty()) {
            return;
        }
        graphics.pose().pushPose();
        graphics.pose().translate(x, y, 0.0F);
        graphics.pose().scale(scale, scale, 1.0F);
        graphics.drawString(font, window, 0, 0, color, false);
        graphics.pose().popPose();
    }

    private static void drawButton(GuiGraphics graphics, float x, float y, float size, float alpha,
                                   boolean enabled, ResourceLocation icon) {
        int color = scaleAlpha(enabled ? BUTTON_ICON : BUTTON_ICON_DISABLED, alpha);
        drawTexture(graphics, icon, x, y, size, color);
    }

    /** 按内容透明度缩放颜色自身的 alpha，而不是覆盖它。 */
    private static int scaleAlpha(int color, float alpha) {
        int base = (color >>> 24) & 0xFF;
        int scaled = Math.round(base * AreaDraw.clamp(alpha, 0.0F, 1.0F));
        return (scaled << 24) | (color & 0x00FFFFFF);
    }

    /**
     * 绘制一个按指定 ARGB 着色的方形贴图。贴图区域按 0~1 的完整 UV 采样，
     * 不要求知道贴图像素尺寸。
     */
    private static void drawTexture(GuiGraphics graphics, ResourceLocation texture, float x, float y, float size,
                                    int argb) {
        if (texture == null || size <= 0.5F || ((argb >>> 24) & 0xFF) == 0) {
            return;
        }
        int red = (argb >> 16) & 0xFF;
        int green = (argb & 0x00FF00) >> 8;
        int blue = argb & 0xFF;
        int alpha = (argb >>> 24) & 0xFF;
        graphics.pose().pushPose();
        try {
            graphics.pose().translate(x, y, 0.0F);
            float scale = size / 18.0F;
            graphics.pose().scale(scale, scale, 1.0F);
            graphics.setColor(red / 255.0F, green / 255.0F, blue / 255.0F, alpha / 255.0F);
            graphics.blit(texture, 0, 0, 0.0F, 0.0F, 18, 18, 18, 18);
        } finally {
            graphics.setColor(1.0F, 1.0F, 1.0F, 1.0F);
            graphics.pose().popPose();
        }
    }

    private String title() {
        if (this.metadata == null) {
            return "";
        }
        return this.metadata.title().isEmpty() ? "未知唱片" : this.metadata.title();
    }

    private String artist() {
        return this.metadata == null ? "" : this.metadata.artist();
    }

    private float progress() {
        if (this.totalTicks <= 0L) {
            return 0.0F;
        }
        return AreaDraw.clamp((float) this.elapsedTicks / (float) this.totalTicks, 0.0F, 1.0F);
    }

    /**
     * 收缩成子岛时岛屿会逐渐变窄，时间文本会先压到封面上；
     * 在文字和封面开始重叠之前先淡出，避免盖住封面。
     */
    private static float compactTimeVisibility(float areaWidth, float timeWidth) {
        float noOverlapWidth = COMPACT_ART_X + COMPACT_ART_SIZE + 8.0F + timeWidth + 10.0F;
        return AreaDraw.smoothstep(AreaDraw.clamp((areaWidth - noOverlapWidth) / 24.0F, 0.0F, 1.0F));
    }

    private String detailTimeText() {
        if (this.totalTicks <= 0L) {
            return formatTicks(this.elapsedTicks);
        }
        return formatTicks(this.elapsedTicks) + " / " + formatTicks(this.totalTicks);
    }

    private static String formatTicks(long ticks) {
        long seconds = Math.max(0L, ticks / 20L);
        return String.format(Locale.ROOT, "%d:%02d", seconds / 60L, seconds % 60L);
    }

}
