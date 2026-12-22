package top.fmutren.dynamic_area.network;

import java.util.UUID;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.fml.ModList;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 通用侧到可选精妙背包服务端处理器的桥。使用反射延迟加载处理器，
 * 避免未安装精妙背包时在载荷类校验阶段解析到它的类。
 */
public final class BackpackMusicServerBridge {
    private static final Logger LOGGER = LoggerFactory.getLogger("DynamicArea/BackpackMusicServer");

    private BackpackMusicServerBridge() {
    }

    public static void handle(ServerPlayer player, UUID storageUuid, int upgradeSlot,
                              BackpackMusicActionPayload.Action action) {
        if (!ModList.get().isLoaded("sophisticatedbackpacks")) {
            return;
        }
        try {
            Class<?> handler = Class.forName(
                    "top.fmutren.dynamic_area.client.music.BackpackMusicActionHandler");
            handler.getDeclaredMethod("handle", ServerPlayer.class, UUID.class, int.class,
                    BackpackMusicActionPayload.Action.class).invoke(null, player, storageUuid, upgradeSlot, action);
        } catch (ReflectiveOperationException | LinkageError e) {
            LOGGER.error("调用精妙背包唱片机服务端处理器失败", e);
        }
    }
}
