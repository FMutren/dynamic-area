package top.fmutren.dynamic_area.client.potion;

import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import org.jetbrains.annotations.Nullable;
import top.fmutren.dynamic_area.Config;
import top.fmutren.dynamic_area.DynamicArea;
import top.fmutren.dynamic_area.api.AreaCanvas;
import top.fmutren.dynamic_area.api.AreaContent;
import top.fmutren.dynamic_area.api.AreaDraw;
import top.fmutren.dynamic_area.api.AreaIcon;
import top.fmutren.dynamic_area.api.AreaMeasureContext;
import top.fmutren.dynamic_area.api.AreaSize;
import top.fmutren.dynamic_area.api.ProgressRingAnimation;

/**
 * 药水效果通知：固定为紧凑胶囊，左侧为带等级角标的药水图标、右侧为剩余时间。
 * 药水岛不能展开为详细界面，由效果存续驱动显示。每座药水岛使用独立的 ID，不会像成就那样按同 ID 在岛内堆叠。
 */
@OnlyIn(Dist.CLIENT)
public final class PotionAreaContent implements AreaContent {
    public static final float COMPACT_HEIGHT = 30.0F;
    private static final float COMPACT_PAD = 10.0F;
    private static final float COMPACT_ICON = 16.0F;
    private static final float COMPACT_GAP = 6.0F;
    private static final float COMPACT_TEXT_X = COMPACT_PAD + COMPACT_ICON + COMPACT_GAP;
    private static final float COMPACT_TIME_Y = (COMPACT_HEIGHT - 9.0F) / 2.0F;
    private static final int COMPACT_TIME_COLOR = 0xFFFFFFFF;
    private static final long TIME_FADE_IN_MS = 280L;

    private final ResourceLocation effectId;
    private final Holder<MobEffect> effectHolder;
    private final ResourceLocation id;
    private final AreaIcon icon;

    private boolean initialised;
    private long fullDurationTicks;
    private long lastDurationTicks;
    private int lastAmplifier;
    private boolean effectPresent;
    /** 剩余时间被延长/刷新时，时间文字的渐入开始时间；{@link Long#MIN_VALUE} 表示无动画。 */
    private long timeFadeStartMs = Long.MIN_VALUE;

    public PotionAreaContent(ResourceLocation effectId, Holder<MobEffect> effectHolder) {
        this.effectId = effectId;
        this.effectHolder = effectHolder;
        this.id = islandId(effectId);
        this.icon = (graphics, x, y, size, color, alpha) ->
                drawEffectIcon(graphics, this.effectHolder, x, y, size, alpha, this.currentAmplifier());
    }

    public static ResourceLocation islandId(ResourceLocation effectId) {
        return DynamicArea.id("potion/" + effectId.getNamespace() + "/" + effectId.getPath());
    }

    @Override
    public ResourceLocation id() {
        return this.id;
    }

    @Override
    public Presentation presentation() {
        return Config.potionSideQueueEnabled() ? Presentation.SIDE_QUEUE : Presentation.NORMAL;
    }

    @Override
    public boolean canExpand() {
        return false;
    }

    /** 药水岛由效果存续驱动，不参与普通内容的自动收起计时。 */
    @Override
    public long displayDurationMs() {
        return 0L;
    }

    @Nullable
    private MobEffectInstance currentInstance() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null) {
            return null;
        }
        return minecraft.player.getEffect(this.effectHolder);
    }

    private void syncEffect() {
        MobEffectInstance instance = this.currentInstance();
        if (instance == null) {
            this.effectPresent = false;
            return;
        }
        this.effectPresent = true;
        int amplifier = instance.getAmplifier();
        long duration = instance.isInfiniteDuration() ? Long.MAX_VALUE : instance.getDuration();
        boolean timeIncreased = this.initialised && (duration == Long.MAX_VALUE
                ? this.lastDurationTicks != Long.MAX_VALUE
                : this.lastDurationTicks != Long.MAX_VALUE && duration > this.lastDurationTicks + 2L);
        boolean refreshed = !this.initialised
                || amplifier != this.lastAmplifier
                || (duration == Long.MAX_VALUE && this.lastDurationTicks != Long.MAX_VALUE)
                || (duration != Long.MAX_VALUE
                && (this.lastDurationTicks == Long.MAX_VALUE || duration > this.lastDurationTicks + 2L));
        if (refreshed) {
            this.fullDurationTicks = duration;
        }
        if (timeIncreased) {
            // 剩余时间被再次喝药/延长刷新时，让新的时间文字从透明渐入。
            this.timeFadeStartMs = System.currentTimeMillis();
        }
        this.initialised = true;
        this.lastAmplifier = amplifier;
        this.lastDurationTicks = duration;
    }

    private int currentAmplifier() {
        MobEffectInstance instance = this.currentInstance();
        return instance == null ? this.lastAmplifier : instance.getAmplifier();
    }

    @Nullable
    private String timeText() {
        MobEffectInstance instance = this.currentInstance();
        if (instance == null) {
            return "0:00";
        }
        if (instance.isInfiniteDuration()) {
            return "∞";
        }
        int seconds = Math.max(0, instance.getDuration() / 20);
        return String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60);
    }

    @Override
    public AreaSize measure(AreaMeasureContext context) {
        this.syncEffect();
        if (Config.values().disablePotionMainIsland) {
            // 禁用药水主岛时只按子岛缩略图标的圆形尺寸参与主岛布局。
            return new AreaSize(COMPACT_HEIGHT, COMPACT_HEIGHT);
        }
        Font font = context.font();
        String time = this.timeText();
        float width = COMPACT_PAD * 2.0F + COMPACT_ICON + COMPACT_GAP + font.width(time);
        return new AreaSize(Math.max(64.0F, width), COMPACT_HEIGHT);
    }

    @Override
    public void render(AreaCanvas canvas) {
        this.syncEffect();
        GuiGraphics graphics = canvas.graphics();
        float alpha = canvas.alpha();
        if (alpha <= 0.001F) {
            return;
        }
        if (Config.values().disablePotionMainIsland) {
            // 只绘制与子岛缩略一致的图标样式，不显示主岛胶囊的时间文字。
            // 转场中尺寸随画布高度插值；转场起点（subIslandMorph=1）使用主岛内容坐标的
            // 图标左起点，让 AreaManager 叠加 contentShift 后正好对齐子岛图标位置，避免偏移。
            float morph = AreaDraw.clamp(canvas.subIslandMorph(), 0.0F, 1.0F);
            float areaWidth = Math.max(0.0F, canvas.width());
            float areaHeight = Math.max(0.0F, canvas.height());
            float iconSize = areaHeight * (COMPACT_ICON / COMPACT_HEIGHT);
            float centeredX = (areaWidth - iconSize) / 2.0F;
            float iconX = AreaDraw.lerp(centeredX, COMPACT_PAD, morph);
            float iconY = (areaHeight - iconSize) / 2.0F;
            drawEffectIcon(graphics, this.effectHolder, iconX, iconY, iconSize, alpha,
                    this.currentAmplifier());
            return;
        }
        Font font = canvas.font();
        drawEffectIcon(graphics, this.effectHolder, COMPACT_PAD, (COMPACT_HEIGHT - COMPACT_ICON) / 2.0F,
                COMPACT_ICON, alpha, this.currentAmplifier());

        String time = this.timeText();
        // 主岛收缩成子岛时时间文字渐出；子岛升回主岛时反向渐入，位置和样式保持不变。
        float subIslandMorph = AreaDraw.clamp(canvas.subIslandMorph(), 0.0F, 1.0F);
        float timeAlpha = alpha * (1.0F - AreaDraw.smoothstep(subIslandMorph));
        if (this.timeFadeStartMs != Long.MIN_VALUE) {
            long elapsed = System.currentTimeMillis() - this.timeFadeStartMs;
            if (elapsed >= TIME_FADE_IN_MS) {
                this.timeFadeStartMs = Long.MIN_VALUE;
            } else {
                float t = AreaDraw.easeOutCubic(AreaDraw.clamp(elapsed / (float) TIME_FADE_IN_MS, 0.0F, 1.0F));
                timeAlpha *= t;
            }
        }
        if (timeAlpha > 0.001F) {
            graphics.pose().pushPose();
            graphics.pose().translate(COMPACT_TEXT_X, COMPACT_TIME_Y, 0.0F);
            graphics.drawString(font, time, 0, 0, AreaDraw.withAlpha(COMPACT_TIME_COLOR, timeAlpha), false);
            graphics.pose().popPose();
        }
    }

    @Override
    public int progressRingColor() {
        int defaultColor = 0xFF000000 | (this.effectHolder.value().getColor() & 0x00FFFFFF);
        return Config.potionColor(this.effectId, defaultColor);
    }

    @Override
    public float progressRingPercent() {
        this.syncEffect();
        if (!this.effectPresent) {
            return 0.0F;
        }
        if (this.fullDurationTicks == Long.MAX_VALUE || this.lastDurationTicks == Long.MAX_VALUE) {
            return 100.0F;
        }
        if (this.fullDurationTicks <= 0L) {
            return 0.0F;
        }
        return AreaDraw.clamp((float) this.lastDurationTicks / (float) this.fullDurationTicks * 100.0F,
                0.0F, 100.0F);
    }

    @Override
    public ProgressRingAnimation progressRingAnimation() {
        // 药水环在主岛/子岛期间都常驻，只在药水岛整体加入或离开显示时
        // 由管理器让环从 0 填充到当前剩余比例、或缩回为 0。
        return ProgressRingAnimation.FILL;
    }

    @Override
    @Nullable
    public AreaIcon subIslandIcon(long ageMs) {
        return this.icon;
    }

    @Override
    public int subIslandAccentColor() {
        return 0xFFFFFFFF;
    }

    /** 画药水图标，并在图标右下角画一个深色等级角标。 */
    private static void drawEffectIcon(GuiGraphics graphics, Holder<MobEffect> holder, float x, float y,
                                       float size, float alpha, int amplifier) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft == null) {
            return;
        }
        TextureAtlasSprite sprite = minecraft.getMobEffectTextures().get(holder);
        if (sprite == null) {
            return;
        }
        float clampedAlpha = AreaDraw.clamp(alpha, 0.0F, 1.0F);
        graphics.pose().pushPose();
        graphics.pose().translate(x, y, 0.0F);
        float iconScale = size / 18.0F;
        graphics.pose().scale(iconScale, iconScale, 1.0F);
        graphics.setColor(1.0F, 1.0F, 1.0F, clampedAlpha);
        graphics.blit(0, 0, 0, 18, 18, sprite);
        graphics.setColor(1.0F, 1.0F, 1.0F, 1.0F);
        graphics.pose().popPose();

        Font font = minecraft.font;
        String levelText = Integer.toString(Math.max(1, amplifier + 1));
        float badgeHeight = Math.max(7.0F, size * 0.5F);
        float textScale = badgeHeight / 13.0F;
        float textWidth = font.width(levelText) * textScale;
        float badgeWidth = Math.max(badgeHeight, textWidth + 3.0F);
        float badgeX = x + size - badgeWidth + 1.0F;
        float badgeY = y + size - badgeHeight + 1.0F;

        graphics.pose().pushPose();
        AreaDraw.fillRounded(graphics, badgeX, badgeY, badgeWidth, badgeHeight, badgeHeight / 2.0F,
                AreaDraw.withAlpha(0xE6000000, clampedAlpha));
        graphics.pose().translate(badgeX + (badgeWidth - textWidth) / 2.0F,
                badgeY + (badgeHeight - font.lineHeight * textScale) / 2.0F, 0.0F);
        graphics.pose().scale(textScale, textScale, 1.0F);
        graphics.drawString(font, levelText, 0, 0, AreaDraw.withAlpha(0xFFFFFFFF, clampedAlpha), false);
        graphics.pose().popPose();
    }
}
