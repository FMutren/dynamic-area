package top.fmutren.dynamic_area.client;

import net.minecraft.client.gui.GuiGraphics;
import top.fmutren.dynamic_area.api.AreaCanvas;

/** 传给内容的画布实现。字段由管理器每帧填充。 */
final class Canvas implements AreaCanvas {
    GuiGraphics graphics;
    float width;
    float height;
    boolean expanded;
    float open;
    long ageMs;
    float appear;
    float disappear;
    float opacity = 1.0F;
    float subIslandMorph;

    void prepare(GuiGraphics graphics, float width, float height, boolean expanded, float open, long ageMs,
                 float appear, float disappear, float opacity, float subIslandMorph) {
        this.graphics = graphics;
        this.width = width;
        this.height = height;
        this.expanded = expanded;
        this.open = open;
        this.ageMs = ageMs;
        this.appear = appear;
        this.disappear = disappear;
        this.opacity = opacity;
        this.subIslandMorph = subIslandMorph;
    }

    @Override
    public GuiGraphics graphics() {
        return this.graphics;
    }

    @Override
    public float width() {
        return this.width;
    }

    @Override
    public float height() {
        return this.height;
    }

    @Override
    public boolean expanded() {
        return this.expanded;
    }

    @Override
    public float expandProgress() {
        return this.open;
    }

    @Override
    public float subIslandMorph() {
        return this.subIslandMorph;
    }

    @Override
    public long ageMs() {
        return this.ageMs;
    }

    @Override
    public float appearProgress() {
        return this.appear;
    }

    @Override
    public float disappearProgress() {
        return this.disappear;
    }

    @Override
    public float alpha() {
        return this.appear * (1.0F - this.disappear) * this.opacity;
    }
}
