package top.fmutren.dynamic_area.client;

import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import top.fmutren.dynamic_area.client.ae2.Ae2Integration;
import top.fmutren.dynamic_area.client.ftb.FtbQuestsIntegration;
import top.fmutren.dynamic_area.client.hnn.HnnIntegration;
import top.fmutren.dynamic_area.client.music.MusicIntegration;
import top.fmutren.dynamic_area.client.potion.PotionEffectTracker;

/**
 * 客户端功能集的统一组合根：集中处理音乐、AE2、FTB、HNN、药水等内部功能的初始化与
 * 每 tick/退出世界时的重置顺序，避免这些调用散落在各个入口类里。
 * <p>
 * 每个集成的初始化方法内部仍会自行判断可选模组是否存在并做反射隔离。
 */
@OnlyIn(Dist.CLIENT)
public final class ClientIntegrationRegistry {
    private ClientIntegrationRegistry() {
    }

    /** 客户端初始化时调用一次，顺序与既有行为保持一致。 */
    public static void initAll() {
        MusicIntegration.init();
        Ae2Integration.init();
        FtbQuestsIntegration.init();
        HnnIntegration.init();
    }

    /** 每客户端 tick 调用，负责药水与音乐的轻量刷新。 */
    public static void tickAll(Minecraft minecraft) {
        PotionEffectTracker.tick(minecraft);
        MusicIntegration.tick(minecraft);
    }

    /** 退出世界时重置所有集成追踪状态。 */
    public static void resetAll() {
        PotionEffectTracker.reset();
        MusicIntegration.reset();
    }
}
