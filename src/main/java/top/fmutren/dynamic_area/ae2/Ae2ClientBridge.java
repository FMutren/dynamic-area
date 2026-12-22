package top.fmutren.dynamic_area.ae2;

import java.lang.reflect.Method;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.loading.FMLEnvironment;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 客户端方向网络包处理的隔离入口：专用服务端不会解析到任何 AE2 客户端实现类。
 */
public final class Ae2ClientBridge {
    private static final Logger LOGGER = LoggerFactory.getLogger("DynamicArea/AE2Client");
    private static Method handleProgress;
    private static boolean resolved;

    private Ae2ClientBridge() {
    }

    public static void handleProgress(Ae2CraftingProgressPayload payload) {
        if (FMLEnvironment.dist != Dist.CLIENT) {
            return;
        }
        Method method = resolve();
        if (method == null) {
            return;
        }
        try {
            method.invoke(null, payload);
        } catch (ReflectiveOperationException e) {
            LOGGER.error("处理 AE2 合成任务同步失败", e);
        }
    }

    private static synchronized Method resolve() {
        if (resolved) {
            return handleProgress;
        }
        resolved = true;
        try {
            Class<?> clazz = Class.forName("top.fmutren.dynamic_area.client.ae2.Ae2CraftingClient");
            handleProgress = clazz.getMethod("handleProgress", Ae2CraftingProgressPayload.class);
        } catch (ReflectiveOperationException | LinkageError e) {
            LOGGER.error("无法加载 AE2 合成客户端桥接", e);
        }
        return handleProgress;
    }
}
