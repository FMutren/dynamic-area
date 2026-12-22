package top.fmutren.dynamic_area.client.music;

import com.github.tartaricacid.netmusic.item.ItemMusicCD;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/**
 * 只安装 Net Music 时的兼容解析器。封面数据由 Net Music 的唱片组件不保存，
 * 因此封面为空，界面会用唱片物品作为占位。
 */
public final class NetMusicMetadataResolver implements MusicMetadataResolver {
    @Nullable
    @Override
    public MusicDiscMetadata resolve(ItemStack stack, Level level) {
        ItemMusicCD.SongInfo info = ItemMusicCD.getSongInfo(stack);
        if (info == null) {
            return null;
        }
        String title = info.songName == null ? "" : info.songName;
        if (title.isEmpty()) {
            title = stack.getHoverName().getString();
        }
        String artist = info.artists == null || info.artists.isEmpty()
                ? "" : String.join(" / ", info.artists);
        long totalTicks = Math.max(0L, (long) info.songTime * 20L);
        return new MusicDiscMetadata(title, artist, NetEaseAlbumArt.fromUrl(info.songUrl), true, stack,
                totalTicks, NetEaseLyrics.extractSongId(info.songUrl));
    }
}
