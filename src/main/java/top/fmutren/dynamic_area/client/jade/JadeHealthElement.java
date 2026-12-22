package top.fmutren.dynamic_area.client.jade;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec2;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import org.jetbrains.annotations.Nullable;
import snownee.jade.api.JadeIds;
import snownee.jade.api.ui.Element;
import snownee.jade.overlay.OverlayRenderer;
import snownee.jade.overlay.WailaTickHandler;
import snownee.jade.track.HealthTrackInfo;

/**
 * 灵动领域内使用的心形生命值元素。
 * <p>
 * 直接使用客户端原有的 {@code minecraft:hud/heart/...} GUI 精灵，资源包替换会正常生效；
 * 沿用 Jade 的 HealthTrackInfo 受伤闪烁逻辑。
 */
@OnlyIn(Dist.CLIENT)
public final class JadeHealthElement extends Element {
    private static final ResourceLocation HEART_CONTAINER = ResourceLocation.withDefaultNamespace("hud/heart/container");
    private static final ResourceLocation HEART_CONTAINER_BLINKING = ResourceLocation.withDefaultNamespace("hud/heart/container_blinking");
    private static final ResourceLocation HEART_FULL = ResourceLocation.withDefaultNamespace("hud/heart/full");
    private static final ResourceLocation HEART_FULL_BLINKING = ResourceLocation.withDefaultNamespace("hud/heart/full_blinking");
    private static final ResourceLocation HEART_HALF = ResourceLocation.withDefaultNamespace("hud/heart/half");
    private static final ResourceLocation HEART_HALF_BLINKING = ResourceLocation.withDefaultNamespace("hud/heart/half_blinking");

    private final float health;
    private final int iconCount;
    private final int iconsPerLine;
    private final int lineCount;
    @Nullable
    private HealthTrackInfo track;

    private JadeHealthElement(float health, int iconCount, int iconsPerLine, int lineCount, Vec2 size) {
        this.health = health;
        this.iconCount = iconCount;
        this.iconsPerLine = iconsPerLine;
        this.lineCount = lineCount;
        this.tag(JadeIds.MC_ENTITY_HEALTH);
        this.size(size);
    }

    /** 按 Jade 原 HealthElement 的尺寸重建，保证替换后行布局不变。 */
    public static JadeHealthElement from(Vec2 size, float health, float maxHealth) {
        int iconsPerLine = Math.max(1, Math.round((size.x - 1.0F) / 8.0F));
        int lineCount = Math.max(1, Math.round((size.y - 5.0F) / 4.0F));
        int iconCount = Math.max(0, Mth.ceil(maxHealth * 0.5F));
        return new JadeHealthElement(health, iconCount, iconsPerLine, lineCount, size);
    }

    @Override
    public Vec2 getSize() {
        return this.size;
    }

    @Override
    public void render(GuiGraphics graphics, float x, float y, float maxX, float maxY) {
        float alpha = Mth.clamp(OverlayRenderer.alpha, 0.0F, 1.0F);
        if (alpha <= 0.001F || this.iconCount <= 0) {
            return;
        }
        float halfHealth = this.health * 0.5F;
        float lastHalfHealth = halfHealth;
        boolean blink = false;
        if (this.track == null && this.getTag() != null) {
            this.track = WailaTickHandler.instance().progressTracker.getOrCreate(
                    this.getTag(), HealthTrackInfo.class, () -> new HealthTrackInfo(this.health));
        }
        if (this.track != null) {
            this.track.setHealth(this.health);
            this.track.update(Minecraft.getInstance().getTimer().getRealtimeDeltaTicks());
            lastHalfHealth = this.track.getLastHealth() * 0.5F;
            blink = this.track.isBlinking();
        }

        int xOffset = (this.iconCount - 1) % this.iconsPerLine * 8;
        int yOffset = this.lineCount * 4 - 4;

        RenderSystem.enableBlend();
        graphics.setColor(1.0F, 1.0F, 1.0F, alpha);
        for (int i = this.iconCount; i > 0; --i) {
            int xPos = (int) (x + xOffset);
            int yPos = (int) (y + yOffset);
            this.blit(graphics, blink ? HEART_CONTAINER_BLINKING : HEART_CONTAINER, xPos, yPos);
            if (i <= Mth.floor(halfHealth)) {
                this.blit(graphics, HEART_FULL, xPos, yPos);
            }

            if (i > halfHealth) {
                if (i <= Mth.floor(lastHalfHealth)) {
                    this.blit(graphics, HEART_FULL_BLINKING, xPos, yPos);
                } else if (i > lastHalfHealth && i < lastHalfHealth + 1.0F) {
                    this.blit(graphics, HEART_HALF_BLINKING, xPos, yPos);
                }
                if (i < halfHealth + 1.0F) {
                    this.blit(graphics, HEART_HALF, xPos, yPos);
                }
            }

            xOffset -= 8;
            if (xOffset < 0) {
                xOffset = this.iconsPerLine * 8 - 8;
                yOffset -= 4;
            }
        }
        graphics.setColor(1.0F, 1.0F, 1.0F, 1.0F);
    }

    private void blit(GuiGraphics graphics, ResourceLocation sprite, int x, int y) {
        graphics.blitSprite(sprite, x, y, 9, 9);
    }

    @Override
    public String getMessage() {
        return I18n.get("narration.jade.health", Mth.ceil(this.health));
    }
}
