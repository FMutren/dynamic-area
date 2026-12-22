package top.fmutren.dynamic_area;

/**
 * 切换按键（默认左 Shift）驱动详细界面的方式。
 */
public enum ToggleMode {
    /** 按住按键时展开为详细界面，松开自动缩回胶囊。 */
    HOLD,
    /** 按一下在缩略与详细之间切换并保持。 */
    TOGGLE
}
