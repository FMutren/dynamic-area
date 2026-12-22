package top.fmutren.dynamic_area.client.music;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import net.neoforged.fml.ModList;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import top.fmutren.dynamic_area.Config;
import top.fmutren.dynamic_area.client.IntegrationLoader;

/**
 * 音乐兼容的客户端入口。可选模组的解析器/播放源只在对应模组存在时反射加载，
 * 避免未安装时解析到这些模组的类。每张唱片使用独立岛 ID，多个播放源并行排队。
 */
@OnlyIn(Dist.CLIENT)
public final class MusicIntegration {
    private static final Logger LOGGER = LoggerFactory.getLogger("DynamicArea/Music");
    private static final List<MusicSourceProvider> PROVIDERS = new ArrayList<>();
    private static boolean initialised;
    private static Object betterExperienceConfig;
    private static Field betterExperienceMusicHud;
    private static boolean betterExperienceHudHidden;
    private static boolean betterExperienceHudWasVisible;

    private MusicIntegration() {
    }

    public static void init() {
        if (initialised) {
            return;
        }
        initialised = true;
        boolean netMusic = ModList.get().isLoaded("netmusic");
        boolean betterExperience = netMusic && ModList.get().isLoaded("net_music_list");
        if (betterExperience) {
            loadResolver("top.fmutren.dynamic_area.client.music.BetterExperienceMetadataResolver");
            prepareBetterExperienceHud();
        }
        if (netMusic) {
            loadResolver("top.fmutren.dynamic_area.client.music.NetMusicMetadataResolver");
        }
        MusicMetadataRegistry.register(new VanillaMusicMetadataResolver());

        if (ModList.get().isLoaded("sophisticatedbackpacks")) {
            loadProvider("top.fmutren.dynamic_area.client.music.BackpackMusicSourceProvider");
        }
        if (betterExperience) {
            loadProvider("top.fmutren.dynamic_area.client.music.BetterExperienceMusicSourceProvider");
        }
        if (!PROVIDERS.isEmpty()) {
            LOGGER.info("已启用音乐岛兼容，共 {} 个播放源", PROVIDERS.size());
        }
    }

    public static void tick(Minecraft minecraft) {
        if (!initialised || PROVIDERS.isEmpty()) {
            return;
        }
        if (!Config.values().enabled || !Config.values().backpackMusic) {
            // 关闭音乐岛功能时停止扫描并让已有音乐岛正常离岛；重新开启后播放源会再次上岛。
            MusicIslandRegistry.removeAll();
            return;
        }
        LocalPlayer player = minecraft.player;
        ClientLevel level = minecraft.level;
        if (player == null || level == null) {
            return;
        }
        long nowMs = System.currentTimeMillis();
        for (MusicSourceProvider provider : PROVIDERS) {
            try {
                provider.tick(minecraft, nowMs);
            } catch (RuntimeException e) {
                LOGGER.error("音乐播放源 tick 发生异常：{}", provider.getClass().getName(), e);
            }
        }
    }

    public static void reset() {
        for (MusicSourceProvider provider : PROVIDERS) {
            try {
                provider.reset();
            } catch (RuntimeException e) {
                LOGGER.error("重置音乐播放源发生异常：{}", provider.getClass().getName(), e);
            }
        }
        MusicIslandRegistry.clear();
        CoverColorExtractor.clearCache();
        CircularCoverTexture.clearCache();
    }

    /**
     * 缓存 Better Experience 的 HUD 显示开关字段。这里只通过反射访问，未安装该模组时不会解析到它的类。
     */
    private static void prepareBetterExperienceHud() {
        try {
            Class<?> modClass = Class.forName("com.gly091020.netMusicListNeoforge.NetMusicList");
            Object config = modClass.getField("CONFIG").get(null);
            if (config == null) {
                return;
            }
            betterExperienceConfig = config;
            betterExperienceMusicHud = config.getClass().getField("musicHUD");
        } catch (ReflectiveOperationException | LinkageError e) {
            LOGGER.error("准备隐藏 Better Experience 音乐 HUD 失败", e);
        }
    }

    /** 当前渲染帧内临时隐藏 Better Experience 自带的左上角播放 HUD；不写回它的配置文件。 */
    public static void hideBetterExperienceHud() {
        if (betterExperienceMusicHud == null || betterExperienceHudHidden || !Config.values().enabled
                || !Config.values().backpackMusic) {
            return;
        }
        try {
            if (!betterExperienceMusicHud.getBoolean(betterExperienceConfig)) {
                return;
            }
            betterExperienceHudWasVisible = true;
            betterExperienceMusicHud.setBoolean(betterExperienceConfig, false);
            betterExperienceHudHidden = true;
        } catch (ReflectiveOperationException e) {
            LOGGER.error("隐藏 Better Experience 音乐 HUD 失败", e);
            betterExperienceMusicHud = null;
        }
    }

    /** 恢复当前帧临时关闭的 Better Experience 音乐 HUD。 */
    public static void restoreBetterExperienceHud() {
        if (!betterExperienceHudHidden) {
            return;
        }
        try {
            if (betterExperienceHudWasVisible) {
                betterExperienceMusicHud.setBoolean(betterExperienceConfig, true);
            }
        } catch (ReflectiveOperationException e) {
            LOGGER.error("恢复 Better Experience 音乐 HUD 失败", e);
            betterExperienceMusicHud = null;
        } finally {
            betterExperienceHudHidden = false;
            betterExperienceHudWasVisible = false;
        }
    }

    private static void loadResolver(String className) {
        MusicMetadataResolver resolver =
                IntegrationLoader.loadClientInstance(className, MusicMetadataResolver.class, LOGGER.getName());
        if (resolver != null) {
            MusicMetadataRegistry.register(resolver);
        }
    }

    private static void loadProvider(String className) {
        MusicSourceProvider provider =
                IntegrationLoader.loadClientInstance(className, MusicSourceProvider.class, LOGGER.getName());
        if (provider != null) {
            PROVIDERS.add(provider);
        }
    }
}
