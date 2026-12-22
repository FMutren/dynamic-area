package top.fmutren.dynamic_area.client;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import org.jetbrains.annotations.ApiStatus;
import top.fmutren.dynamic_area.api.AreaContent;
import top.fmutren.dynamic_area.api.DynamicAreaApi;

/**
 * 内部状态桥：供本模组自身集成读取管理器的内部生命周期状态（例如同 ID 通知的合并判断），
 * 不通过公共 API 暴露，也不承诺第三方调用稳定。
 */
@OnlyIn(Dist.CLIENT)
@ApiStatus.Internal
public final class ClientAreaInternals {
    private ClientAreaInternals() {
    }

    /** 指定内容对象是否仍在有效队列中（含内部排队与待上岛），用于同一通知的合并。 */
    public static boolean isPending(AreaContent content) {
        return AreaManager.INSTANCE.isPending(content);
    }

    /**
     * 数据源仍存在时，如果其界面被外部 {@code clear()} 或 {@code remove()} 清掉，则重新上岛。
     * 供音乐、AE2 等持续存在的集成内容在后续更新周期中自愈。
     *
     * @return 本次是否重新调用了上岛
     */
    public static boolean ensureShowing(AreaContent content) {
        if (content == null || DynamicAreaApi.isShowing(content.id())) {
            return false;
        }
        DynamicAreaApi.show(content);
        return true;
    }
}
