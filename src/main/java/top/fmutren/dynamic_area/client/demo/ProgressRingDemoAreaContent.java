package top.fmutren.dynamic_area.client.demo;

import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.Util;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import top.fmutren.dynamic_area.DynamicArea;
import top.fmutren.dynamic_area.api.AreaCanvas;
import top.fmutren.dynamic_area.api.AreaContent;
import top.fmutren.dynamic_area.api.AreaDraw;
import top.fmutren.dynamic_area.api.AreaIcon;
import top.fmutren.dynamic_area.api.AreaMeasureContext;
import top.fmutren.dynamic_area.api.AreaSize;
import top.fmutren.dynamic_area.api.DynamicAreaApi;
import top.fmutren.dynamic_area.api.SimpleAreaContent;

/**
 * 进度环测试岛：5 秒内进度环走完一圈，之后保留 3 秒，总共 8 秒后消失。
 * 每次创建使用独立的演示 ID，因此连续点击测试按钮会生成新的岛，而不会排进已有成就/演示岛内部队列。
 */
@OnlyIn(Dist.CLIENT)
public final class ProgressRingDemoAreaContent implements AreaContent {
    private static final AtomicInteger SEQUENCE = new AtomicInteger();
    private static final long RING_DURATION_MS = 5000L;
    private static final long TOTAL_DURATION_MS = 8000L;
    private static final int RING_COLOR = 0xFF5AD8FF;

    private final SimpleAreaContent base;
    private final long startMs;

    private ProgressRingDemoAreaContent() {
        ResourceLocation id = DynamicArea.id("progress_ring_demo_" + SEQUENCE.incrementAndGet());
        this.base = SimpleAreaContent.builder(id, Component.translatable("dynamic_area.demo.progress.title"),
                        AreaIcon.item(new ItemStack(Items.CLOCK)))
                .subtitle(Component.translatable("dynamic_area.demo.progress.subtitle"))
                .accent(RING_COLOR)
                .durationMs(TOTAL_DURATION_MS)
                .expandable(false)
                .build();
        this.startMs = Util.getMillis();
    }

    public static ProgressRingDemoAreaContent create() {
        return new ProgressRingDemoAreaContent();
    }

    @Override
    public ResourceLocation id() {
        return this.base.id();
    }

    @Override
    public AreaSize measure(AreaMeasureContext context) {
        return this.base.measure(context);
    }

    @Override
    public void render(AreaCanvas canvas) {
        this.base.render(canvas);
    }

    @Override
    public boolean canExpand() {
        return false;
    }

    @Override
    public long displayDurationMs() {
        return TOTAL_DURATION_MS;
    }

    @Override
    public void tick() {
        this.updateProgress();
    }

    @Override
    public void onShow() {
        this.updateProgress();
    }

    @Override
    public AreaIcon subIslandIcon(long ageMs) {
        return this.base.subIslandIcon(ageMs);
    }

    @Override
    public int subIslandAccentColor() {
        return this.base.subIslandAccentColor();
    }

    private void updateProgress() {
        long elapsed = Math.max(0L, Util.getMillis() - this.startMs);
        float percent = AreaDraw.clamp((float) elapsed / (float) RING_DURATION_MS * 100.0F, 0.0F, 100.0F);
        DynamicAreaApi.setProgress(this.id(), RING_COLOR, percent);
    }
}
