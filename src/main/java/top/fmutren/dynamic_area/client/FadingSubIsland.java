package top.fmutren.dynamic_area.client;

import org.jetbrains.annotations.Nullable;
import top.fmutren.dynamic_area.api.AreaIcon;

final class FadingSubIsland {
    @Nullable
    final AreaIcon icon;
    final int accent;
    final long startMs;
    /** 过期子岛所占据的右侧槽位（0 为紧邻主岛的第一个子岛）。 */
    final int slot;

    FadingSubIsland(@Nullable AreaIcon icon, int accent, long startMs, int slot) {
        this.icon = icon;
        this.accent = accent;
        this.startMs = startMs;
        this.slot = slot;
    }
}
