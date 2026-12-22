package top.fmutren.dynamic_area.client.music;

import com.github.tartaricacid.netmusic.item.ItemMusicCD;
import com.gly091020.netMusicListNeoforge.NetMusicList;
import com.gly091020.netMusicListNeoforge.api.musicSource.MusicSource;
import com.gly091020.netMusicListNeoforge.client.cdpreview.CDPreviewIconManager;
import com.gly091020.netMusicListNeoforge.item.NetMusicListItem;
import com.gly091020.netMusicListNeoforge.util.NetMusicListUtil;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/**
 * 有 Better Experience 时优先使用它：支持 Net Music 普通唱片、播放列表唱片，
 * 并复用它的封面缓存为封面下载/缓存。
 */
public final class BetterExperienceMetadataResolver implements MusicMetadataResolver {
    @Nullable
    @Override
    public MusicDiscMetadata resolve(ItemStack stack, Level level) {
        ItemMusicCD.SongInfo info = null;
        if (stack.is(NetMusicList.MUSIC_LIST_ITEM.get())) {
            info = NetMusicListItem.getSongInfo(stack);
        } else {
            info = ItemMusicCD.getSongInfo(stack);
        }
        if (info == null) {
            return null;
        }
        return fromSongInfo(info, stack);
    }

    /**
     * 直接用 Net Music 歌曲信息构造元数据，供随身播放器找不到内部唱片物品时兜底。
     */
    public static MusicDiscMetadata fromSongInfo(ItemMusicCD.SongInfo info, ItemStack stack) {
        String title = info.songName == null ? "" : info.songName;
        if (title.isEmpty()) {
            title = stack == null || stack.isEmpty() ? "未知歌曲" : stack.getHoverName().getString();
        }
        String artist = joinArtists(info.artists);
        long totalTicks = Math.max(0L, (long) info.songTime * 20L);
        long songId = 0L;
        MusicSource source = MusicSource.tryPasteFromSongInfo(info);
        if (source != null && !source.isEmpty()) {
            if ("netease".equals(source.loaderType())) {
                try {
                    songId = Long.parseLong(source.identifier());
                } catch (NumberFormatException ignored) {
                    songId = 0L;
                }
            }
        } else {
            songId = NetEaseLyrics.extractSongId(info.songUrl);
        }
        return new MusicDiscMetadata(title, artist, resolveCover(info), true,
                stack == null ? ItemStack.EMPTY : stack, totalTicks, songId);
    }

    @Nullable
    private static ResourceLocation resolveCover(ItemMusicCD.SongInfo info) {
        if (info.songUrl == null || info.songUrl.isBlank()) {
            return null;
        }
        MusicSource source = MusicSource.tryPasteFromSongInfo(info);
        if (source == null || source.isEmpty()) {
            try {
                long id = NetMusicListUtil.getIdFromUrl(info.songUrl);
                source = new MusicSource("netease", String.valueOf(id), info.songTime);
            } catch (Exception e) {
                return null;
            }
        }
        String key = source.loaderType() + ":" + source.identifier();
        CDPreviewIconManager.requestIcon(key, source);
        return CDPreviewIconManager.getIcon(key);
    }

    static String joinArtists(@Nullable List<String> artists) {
        if (artists == null || artists.isEmpty()) {
            return "";
        }
        return String.join(" / ", artists);
    }
}
