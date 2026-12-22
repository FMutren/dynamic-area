package top.fmutren.dynamic_area.client.music;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.resources.ResourceLocation;
import top.fmutren.dynamic_area.api.DynamicAreaApi;
import top.fmutren.dynamic_area.client.ClientAreaInternals;

/**
 * 音乐岛生命周期管理：每个播放源使用独立 ID；暂停后保留 10 秒再自行离岛。
 * <p>
 * 播放源只负责在“仍在身上/仍存在”时持续调用 {@link #update(...)}；源被移除时调用
 * {@link #remove(ResourceLocation)}。超时由这里统一处理，返回值告诉播放源该源已被移除。
 */
public final class MusicIslandRegistry {
    public static final long PAUSE_GRACE_MS = 10_000L;

    private static final Map<ResourceLocation, Entry> ENTRIES = new LinkedHashMap<>();

    private MusicIslandRegistry() {
    }

    /**
     * 创建或更新一座音乐岛。
     *
     * @return 该播放源是否仍在管理器中；返回 false 表示暂停已满 10 秒并被移出
     */
    public static boolean update(ResourceLocation id, MusicDiscMetadata metadata, long elapsedTicks,
                                 boolean playing, boolean canPrevious, boolean canNext,
                                 MusicPlaybackControl control, long nowMs) {
        Entry entry = ENTRIES.get(id);
        if (entry == null) {
            MusicAreaContent content = new MusicAreaContent(id, control);
            content.update(metadata, elapsedTicks, playing, canPrevious, canNext, control, nowMs);
            entry = new Entry(content);
            ENTRIES.put(id, entry);
            DynamicAreaApi.show(content);
        } else {
            entry.content.update(metadata, elapsedTicks, playing, canPrevious, canNext, control, nowMs);
            // 外部 clear()/remove() 清掉实际界面后，播放源仍在时下一 tick 自动重建。
            ClientAreaInternals.ensureShowing(entry.content);
        }

        if (playing) {
            entry.pausedSinceMs = -1L;
        } else {
            if (entry.pausedSinceMs < 0L) {
                entry.pausedSinceMs = nowMs;
            }
            if (nowMs - entry.pausedSinceMs >= PAUSE_GRACE_MS) {
                ENTRIES.remove(id);
                DynamicAreaApi.remove(id);
                return false;
            }
        }
        return true;
    }

    /**
     * 播放源消失（背包被放下/移除、随身播放器被移除等）时立即移除对应岛。
     */
    public static void remove(ResourceLocation id) {
        if (ENTRIES.remove(id) != null) {
            DynamicAreaApi.remove(id);
        }
    }

    public static boolean contains(ResourceLocation id) {
        return ENTRIES.containsKey(id);
    }

    /**
     * 清空客户端追踪；管理器自身的 clear() 负责清理实际界面。
     */
    public static void clear() {
        ENTRIES.clear();
    }

    /** 关闭音乐岛功能时移除所有音乐岛（主岛走正常收起动画，子岛淡出），并清空追踪。 */
    public static void removeAll() {
        if (ENTRIES.isEmpty()) {
            return;
        }
        List<ResourceLocation> ids = new ArrayList<>(ENTRIES.keySet());
        ENTRIES.clear();
        for (ResourceLocation id : ids) {
            DynamicAreaApi.remove(id);
        }
    }

    private static final class Entry {
        private final MusicAreaContent content;
        private long pausedSinceMs = -1L;

        private Entry(MusicAreaContent content) {
            this.content = content;
        }
    }
}
