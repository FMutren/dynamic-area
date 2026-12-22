package top.fmutren.dynamic_area.client.music;

import com.mojang.blaze3d.platform.NativeImage;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import top.fmutren.dynamic_area.DynamicArea;

/**
 * 从已加载的方形封面生成圆形裁剪贴图，供音乐岛详细界面的大圆形封面使用。
 * 结果按原封面贴图缓存，避免每帧重新处理像素。
 */
final class CircularCoverTexture {
    private static final int TEXTURE_SIZE = 256;
    private static final Map<ResourceLocation, ResourceLocation> CACHE = new HashMap<>();

    private CircularCoverTexture() {
    }

    @Nullable
    static ResourceLocation get(ResourceLocation cover) {
        ResourceLocation cached = CACHE.get(cover);
        if (cached != null) {
            return cached;
        }
        ResourceLocation generated = generate(cover);
        if (generated != null) {
            CACHE.put(cover, generated);
        }
        return generated;
    }

    private static ResourceLocation generate(ResourceLocation cover) {
        try {
            AbstractTexture texture = Minecraft.getInstance().getTextureManager().getTexture(cover);
            if (!(texture instanceof DynamicTexture dynamic)) {
                return null;
            }
            NativeImage source = dynamic.getPixels();
            if (source == null) {
                return null;
            }
            int sourceWidth = source.getWidth();
            int sourceHeight = source.getHeight();
            if (sourceWidth <= 0 || sourceHeight <= 0) {
                return null;
            }

            NativeImage masked = new NativeImage(TEXTURE_SIZE, TEXTURE_SIZE, false);
            float center = TEXTURE_SIZE / 2.0F;
            float radius = center - 0.5F;
            for (int y = 0; y < TEXTURE_SIZE; y++) {
                for (int x = 0; x < TEXTURE_SIZE; x++) {
                    float dx = x + 0.5F - center;
                    float dy = y + 0.5F - center;
                    float coverage = clamp(radius - (float) Math.sqrt(dx * dx + dy * dy), 0.0F, 1.0F);
                    if (coverage <= 0.0F) {
                        masked.setPixelRGBA(x, y, 0);
                        continue;
                    }
                    int sourceX = clamp((int) ((x + 0.5F) * sourceWidth / TEXTURE_SIZE), 0, sourceWidth - 1);
                    int sourceY = clamp((int) ((y + 0.5F) * sourceHeight / TEXTURE_SIZE), 0, sourceHeight - 1);
                    int abgr = source.getPixelRGBA(sourceX, sourceY);
                    int alpha = Math.round(((abgr >>> 24) & 0xFF) * coverage);
                    masked.setPixelRGBA(x, y, (alpha << 24) | (abgr & 0x00FFFFFF));
                }
            }

            ResourceLocation location = DynamicArea.id("music/cover/circular/" + UUID.randomUUID());
            Minecraft.getInstance().getTextureManager().register(location, new DynamicTexture(masked));
            return location;
        } catch (RuntimeException e) {
            return null;
        }
    }

    static void clearCache() {
        if (CACHE.isEmpty()) {
            return;
        }
        for (ResourceLocation location : CACHE.values()) {
            Minecraft.getInstance().getTextureManager().release(location);
        }
        CACHE.clear();
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }
}
