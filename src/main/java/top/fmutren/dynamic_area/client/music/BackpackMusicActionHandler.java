package top.fmutren.dynamic_area.client.music;

import java.util.Map;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.p3pp3rf1y.sophisticatedbackpacks.backpack.wrapper.BackpackWrapper;
import net.p3pp3rf1y.sophisticatedbackpacks.backpack.wrapper.IBackpackWrapper;
import net.p3pp3rf1y.sophisticatedbackpacks.network.BackpackContentsPayload;
import net.p3pp3rf1y.sophisticatedbackpacks.util.PlayerInventoryProvider;
import net.p3pp3rf1y.sophisticatedcore.upgrades.IUpgradeWrapper;
import net.p3pp3rf1y.sophisticatedcore.upgrades.jukebox.JukeboxUpgradeWrapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import top.fmutren.dynamic_area.network.BackpackMusicActionPayload;

/**
 * 在服务端执行精妙背包唱片机的真实操作，并把操作后的背包内容同步回客户端。
 * 仅在服务端同时安装本模组与精妙背包时会通过
 * {@link top.fmutren.dynamic_area.network.BackpackMusicServerBridge} 反射加载。
 */
public final class BackpackMusicActionHandler {
    private static final Logger LOGGER = LoggerFactory.getLogger("DynamicArea/BackpackMusicServer");

    private BackpackMusicActionHandler() {
    }

    public static void handle(ServerPlayer player, UUID contentsUuid, int upgradeSlot,
                       BackpackMusicActionPayload.Action action) {
        boolean[] handled = {false};
        PlayerInventoryProvider.get().runOnBackpacks(player, (backpack, handlerName, identifier, slot) -> {
            IBackpackWrapper wrapper = BackpackWrapper.fromStack(backpack);
            if (wrapper.getContentsUuid().isEmpty() || !contentsUuid.equals(wrapper.getContentsUuid().get())) {
                return false;
            }
            Map<Integer, IUpgradeWrapper> upgrades = wrapper.getUpgradeHandler().getSlotWrappers();
            if (!(upgrades.get(upgradeSlot) instanceof JukeboxUpgradeWrapper jukebox)) {
                return false;
            }
            apply(player, jukebox, action);
            handled[0] = true;
            // 精妙背包客户端只缓存内容副本，操作后主动回传最新内容，让岛按真实状态刷新。
            wrapper.getBackpackContents().map(CompoundTag::copy).ifPresent(contents ->
                    PacketDistributor.sendToPlayer(player, new BackpackContentsPayload(contentsUuid, contents)));
            return true;
        });
        if (!handled[0]) {
            LOGGER.debug("未找到可操作的精妙背包唱片机：storage={}, upgradeSlot={}", contentsUuid, upgradeSlot);
        }
    }

    private static void apply(ServerPlayer player, JukeboxUpgradeWrapper jukebox,
                              BackpackMusicActionPayload.Action action) {
        switch (action) {
            case STOP -> jukebox.stop(player);
            case PLAY -> jukebox.play(player);
            case PREVIOUS -> jukebox.previous();
            case NEXT -> jukebox.next();
        }
    }
}
