package top.fmutren.dynamic_area.client.music;

import com.mojang.blaze3d.platform.NativeImage;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * 从已加载的封面纹理中取主体色。封面通常由 Net Music: Better Experience 或本模组的
 * 网易云兜底下载注册为 DynamicTexture，因此可以直接读取其像素；结果按纹理缓存。
 * 只在客户端渲染线程调用。
 */
final class CoverColorExtractor {
    private static final int FALLBACK_COLOR = 0xFFFFFFFF;
    private static final Map<ResourceLocation, Integer> CACHE = new HashMap<>();

    private CoverColorExtractor() {
    }

    static int dominantColor(@Nullable ResourceLocation cover) {
        if (cover == null) {
            return FALLBACK_COLOR;
        }
        Integer cached = CACHE.get(cover);
        if (cached != null) {
            return cached;
        }
        int color;
        try {
            color = extract(cover);
        } catch (RuntimeException e) {
            color = 0;
        }
        if (color == 0) {
            color = FALLBACK_COLOR;
        }
        CACHE.put(cover, color);
        return color;
    }

    static void clearCache() {
        CACHE.clear();
    }

    private static int extract(ResourceLocation cover) {
        AbstractTexture texture;
        try {
            texture = Minecraft.getInstance().getTextureManager().getTexture(cover);
        } catch (RuntimeException e) {
            return 0;
        }
        if (!(texture instanceof DynamicTexture dynamic)) {
            return 0;
        }
        NativeImage image = dynamic.getPixels();
        if (image == null) {
            return 0;
        }
        int width = image.getWidth();
        int height = image.getHeight();
        if (width <= 0 || height <= 0) {
            return 0;
        }

        // 4 bit/通道的颜色直方图，按饱和度和明度加权，降低黑/白背景的权重。
        double[] weights = new double[4096];
        double[] reds = new double[4096];
        double[] greens = new double[4096];
        double[] blues = new double[4096];
        int stepX = Math.max(1, width / 32);
        int stepY = Math.max(1, height / 32);
        for (int y = 0; y < height; y += stepY) {
            for (int x = 0; x < width; x += stepX) {
                int abgr = image.getPixelRGBA(x, y);
                int alpha = (abgr >>> 24) & 0xFF;
                if (alpha < 128) {
                    continue;
                }
                int red = abgr & 0xFF;
                int green = (abgr >>> 8) & 0xFF;
                int blue = (abgr >>> 16) & 0xFF;
                int max = Math.max(red, Math.max(green, blue));
                int min = Math.min(red, Math.min(green, blue));
                if (max < 12) {
                    continue;
                }
                float saturation = max == 0 ? 0.0F : (float) (max - min) / max;
                float value = max / 255.0F;
                double weight = 1.0 + saturation * 2.5;
                if (saturation < 0.08F && value > 0.82F) {
                    weight *= 0.20; // 灰白背景
                } else if (saturation < 0.08F && value < 0.25F) {
                    weight *= 0.15; // 暗灰背景
                }
                int bin = ((red >> 4) << 8) | ((green >> 4) << 4) | (blue >> 4);
                weights[bin] += weight;
                reds[bin] += red * weight;
                greens[bin] += green * weight;
                blues[bin] += blue * weight;
            }
        }

        int bestBin = -1;
        double bestWeight = 0.0;
        for (int i = 0; i < weights.length; i++) {
            if (weights[i] > bestWeight) {
                bestWeight = weights[i];
                bestBin = i;
            }
        }
        if (bestBin < 0 || bestWeight <= 0.0) {
            return 0;
        }
        int red = (int) Math.round(reds[bestBin] / bestWeight);
        int green = (int) Math.round(greens[bestBin] / bestWeight);
        int blue = (int) Math.round(blues[bestBin] / bestWeight);

        // 黑色岛背景上太暗的环会看不见，保持色相把亮度抬到最低可见范围。
        int max = Math.max(red, Math.max(green, blue));
        if (max > 0 && max < 115) {
            float scale = 115.0F / max;
            red = Math.min(255, Math.round(red * scale));
            green = Math.min(255, Math.round(green * scale));
            blue = Math.min(255, Math.round(blue * scale));
        }
        return 0xFF000000 | (red << 16) | (green << 8) | blue;
    }
}
