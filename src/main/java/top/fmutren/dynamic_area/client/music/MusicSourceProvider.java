package top.fmutren.dynamic_area.client.music;

import net.minecraft.client.Minecraft;

/**
 * 可选的音乐播放源（精妙背包唱片机、Better Experience 随身播放器等）。
 * 实现类按需从客户端初始化中反射加载，保证未安装对应模组时不会解析到它们的类。
 */
public interface MusicSourceProvider {
    void tick(Minecraft minecraft, long nowMs);

    default void reset() {
    }
}
