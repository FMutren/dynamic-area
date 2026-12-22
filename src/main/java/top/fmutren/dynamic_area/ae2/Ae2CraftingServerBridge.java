package top.fmutren.dynamic_area.ae2;

import java.lang.reflect.Method;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 服务端方向请求处理的隔离入口：只在真正收到请求时加载 AE2 相关服务端实现，
 * 避免在模组构造阶段提前解析 AE2 内部类。
 */
public final class Ae2CraftingServerBridge {
    private static final Logger LOGGER = LoggerFactory.getLogger("DynamicArea/AE2Server");
    private static Method handleRequest;
    private static boolean resolved;

    private Ae2CraftingServerBridge() {
    }

    public static void handleRequest(ServerPlayer player, Ae2CraftingRequestPayload payload) {
        Method method = resolve();
        if (method == null) {
            return;
        }
        try {
            method.invoke(null, player, payload);
        } catch (ReflectiveOperationException e) {
            LOGGER.error("处理 AE2 合成任务查询失败", e);
        }
    }

    private static synchronized Method resolve() {
        if (resolved) {
            return handleRequest;
        }
        resolved = true;
        try {
            Class<?> clazz = Class.forName("top.fmutren.dynamic_area.ae2.Ae2CraftingServer");
            handleRequest = clazz.getMethod("handleRequest", ServerPlayer.class, Ae2CraftingRequestPayload.class);
        } catch (ReflectiveOperationException | LinkageError e) {
            LOGGER.error("无法加载 AE2 合成服务端桥接", e);
        }
        return handleRequest;
    }
}
