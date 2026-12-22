package top.fmutren.dynamic_area.mixin;

import appeng.api.config.TerminalStyle;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;
import top.fmutren.dynamic_area.Config;

/**
 * AE2 终端界面兼容：开启配置且终端使用最长样式（FULL）时，把终端行数减少 2 行；
 * 其他终端样式保持不变。
 */
@Mixin(targets = "appeng.client.gui.me.common.MEStorageScreen")
public abstract class AE2TerminalRowsMixin {
    @Redirect(
            method = "init",
            at = @At(
                    value = "INVOKE",
                    target = "Lappeng/api/config/TerminalStyle;getRows(I)I"))
    private int dynamicArea$reduceAe2TerminalRows(TerminalStyle style, int possibleRows) {
        int rows = style.getRows(possibleRows);
        if (!Config.values().ae2TerminalCompatibility || style != TerminalStyle.FULL) {
            return rows;
        }
        return Math.max(2, rows - 2);
    }
}
