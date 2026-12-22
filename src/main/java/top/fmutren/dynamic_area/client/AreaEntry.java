package top.fmutren.dynamic_area.client;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import top.fmutren.dynamic_area.api.AreaContent;

final class AreaEntry {
    final ResourceLocation id;
    AreaContent content;
    long createdAtMs;
    long expiresAtMs;
    final List<AreaContent> queued = new ArrayList<>();
    /** 该岛当前内容的进度环缓动/过渡状态；同 ID 内容替换时保留，使进度连续。 */
    final RingAnimator ringAnimator = new RingAnimator();
    /** API 设置的进度环绑定在这座岛上，岛变成子岛/隐藏时仍保留。 */
    boolean apiRingVisible;
    float apiRingPercent;
    int apiRingColor = 0xFFFFFFFF;
    /** 独立药水队列条目的离场开始时间；{@code < 0} 表示未在离场。 */
    long sideRemovingSinceMs = -1L;

    AreaEntry(ResourceLocation id, AreaContent content, long createdAtMs, long expiresAtMs) {
        this.id = id;
        this.content = content;
        this.createdAtMs = createdAtMs;
        this.expiresAtMs = expiresAtMs;
    }

    long ageMs(long now) {
        return Math.max(0L, now - this.createdAtMs);
    }

    boolean isExpired(long now) {
        return this.expiresAtMs != Long.MAX_VALUE && now >= this.expiresAtMs;
    }
}
