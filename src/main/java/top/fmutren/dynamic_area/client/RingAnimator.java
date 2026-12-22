package top.fmutren.dynamic_area.client;

import java.util.function.LongSupplier;
import top.fmutren.dynamic_area.api.AreaDraw;

/** 单个岛的进度环动画状态：按三次贝塞尔曲线缓动追赶内容提供的目标百分比。 */
final class RingAnimator {
    private final LongSupplier clock;
    /** 进度环缓动使用的三次贝塞尔速率曲线 cubic-bezier(0.4, 0, 0.2, 1)。 */
    static final float RING_BEZIER_X1 = 0.4F;
    static final float RING_BEZIER_Y1 = 0.0F;
    static final float RING_BEZIER_X2 = 0.2F;
    static final float RING_BEZIER_Y2 = 1.0F;
    static final long RING_ANIM_MIN_MS = 280L;
    static final long RING_ANIM_MAX_MS = 650L;

    boolean initialised;
    float fromPercent;
    float toPercent;
    long startMs;
    long durationMs = 1L;

    RingAnimator() {
        this(System::currentTimeMillis);
    }

    RingAnimator(LongSupplier clock) {
        this.clock = clock == null ? System::currentTimeMillis : clock;
    }

    float update(float target, boolean easing) {
        return this.update(target, easing, this.clock.getAsLong());
    }

    float update(float target, boolean easing, long now) {
        target = AreaDraw.clamp(target, 0.0F, 100.0F);
        if (!easing) {
            this.initialised = true;
            this.fromPercent = target;
            this.toPercent = target;
            this.startMs = now;
            this.durationMs = 1L;
            return target;
        }
        if (!this.initialised) {
            this.initialised = true;
            this.fromPercent = 0.0F;
            this.toPercent = target;
            this.startMs = now;
            this.durationMs = ringDurationMs(Math.abs(target));
        } else if (Math.abs(target - this.toPercent) > 0.001F) {
            float current = this.sample(now);
            this.fromPercent = current;
            this.toPercent = target;
            this.startMs = now;
            this.durationMs = ringDurationMs(Math.abs(target - current));
        }
        return this.sample(now);
    }

    float sample(long now) {
        long elapsed = Math.max(0L, now - this.startMs);
        float t = AreaDraw.clamp(elapsed / (float) Math.max(1L, this.durationMs), 0.0F, 1.0F);
        float eased = bezierEase(t);
        return AreaDraw.lerp(this.fromPercent, this.toPercent, eased);
    }

    static long ringDurationMs(float deltaPercent) {
        float ratio = AreaDraw.clamp(deltaPercent / 100.0F, 0.0F, 1.0F);
        return Math.round(RING_ANIM_MIN_MS + (RING_ANIM_MAX_MS - RING_ANIM_MIN_MS) * ratio);
    }

    /** 三次贝塞尔缓动：给定时间 t（x 轴），求曲线上的 y 值；使用牛顿迭代反解参数。 */
    static float bezierEase(float t) {
        if (t <= 0.0F) {
            return 0.0F;
        }
        if (t >= 1.0F) {
            return 1.0F;
        }
        float u = t;
        for (int i = 0; i < 8; i++) {
            float x = bezierComponent(u, RING_BEZIER_X1, RING_BEZIER_X2);
            float dx = bezierDerivative(u, RING_BEZIER_X1, RING_BEZIER_X2);
            if (Math.abs(dx) < 1.0E-5F) {
                break;
            }
            u = AreaDraw.clamp(u - (x - t) / dx, 0.0F, 1.0F);
        }
        return bezierComponent(u, RING_BEZIER_Y1, RING_BEZIER_Y2);
    }

    static float bezierComponent(float u, float p1, float p2) {
        float inv = 1.0F - u;
        return 3.0F * inv * inv * u * p1 + 3.0F * inv * u * u * p2 + u * u * u;
    }

    static float bezierDerivative(float u, float p1, float p2) {
        float inv = 1.0F - u;
        return 3.0F * inv * inv * p1 + 6.0F * inv * u * (p2 - p1) + 3.0F * u * u * (1.0F - p2);
    }
}
