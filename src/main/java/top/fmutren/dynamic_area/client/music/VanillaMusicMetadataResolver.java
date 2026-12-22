package top.fmutren.dynamic_area.client.music;

import java.util.Optional;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.JukeboxPlayable;
import net.minecraft.world.item.JukeboxSong;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/**
 * 原版唱片以及无法识别时的兜底解析器。
 */
public final class VanillaMusicMetadataResolver implements MusicMetadataResolver {
    @Nullable
    @Override
    public MusicDiscMetadata resolve(ItemStack stack, Level level) {
        if (stack.isEmpty()) {
            return null;
        }
        String fallbackTitle = stack.getHoverName().getString();
        String title = fallbackTitle;
        String artist = "";
        long totalTicks = 0L;
        JukeboxPlayable playable = stack.get(DataComponents.JUKEBOX_PLAYABLE);
        if (playable != null && level != null) {
            Optional<JukeboxSong> song = playable.song().unwrap(level.registryAccess()).map(holder -> holder.value());
            if (song.isPresent()) {
                String description = song.get().description().getString();
                int split = description.indexOf(" - ");
                if (split > 0 && split + 3 < description.length()) {
                    artist = description.substring(0, split);
                    title = description.substring(split + 3);
                } else {
                    title = description;
                }
                totalTicks = song.get().lengthInTicks();
            }
        }
        return new MusicDiscMetadata(title, artist, null, false, stack, totalTicks);
    }
}
