package top.fmutren.dynamic_area.client.music;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/**
 * 一首唱片的静态元数据。封面与总时长可能在播放源加载完成前暂时缺失。
 *
 * @param title      歌曲/唱片名称
 * @param artist     作者，原版唱片从 {@code JukeboxSong.description} 的 “作者 - 曲名” 中拆分；未知时为空串
 * @param cover      已加载的歌曲封面贴图；没有封面时为 null
 * @param netMusic   是否属于 Net Music 系列（包含 Better Experience 播放列表/随身播放器）
 * @param disc       唱片物品，供原版唱片图标以及无封面时的占位显示使用
 * @param totalTicks 总时长（tick）；未知时为 0
 * @param songId     网易云歌曲 ID；用于获取歌词，未知时为 0
 */
public record MusicDiscMetadata(
        String title,
        String artist,
        @Nullable ResourceLocation cover,
        boolean netMusic,
        ItemStack disc,
        long totalTicks,
        long songId) {
    public MusicDiscMetadata {
        title = title == null ? "" : title;
        artist = artist == null ? "" : artist;
        disc = disc == null ? ItemStack.EMPTY : disc.copy();
        totalTicks = Math.max(0L, totalTicks);
        songId = Math.max(0L, songId);
    }

    public MusicDiscMetadata(String title, String artist, @Nullable ResourceLocation cover,
                             boolean netMusic, ItemStack disc, long totalTicks) {
        this(title, artist, cover, netMusic, disc, totalTicks, 0L);
    }

    public static MusicDiscMetadata empty() {
        return new MusicDiscMetadata("", "", null, false, ItemStack.EMPTY, 0L, 0L);
    }
}
