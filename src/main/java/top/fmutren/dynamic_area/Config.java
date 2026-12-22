package top.fmutren.dynamic_area;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.SubscribeEvent;
import org.jetbrains.annotations.ApiStatus;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.config.ModConfigEvent;
import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * 灵动领域客户端配置。配置文件位于 {@code config/dynamic_area-client.toml}，
 * 修改后由 NeoForge 自动热重载；设置界面也会实时写回这里。
 */
@EventBusSubscriber(modid = DynamicArea.MODID, bus = EventBusSubscriber.Bus.MOD)
public class Config {
    /** 主岛右侧最多可同时显示的子岛数量。 */
    public static final int MAX_VISIBLE_SUB_ISLANDS = 5;

    /** 保护配置规格写入与内存缓存更新，避免配置重载与设置界面并发修改。 */
    private static final Object LOCK = new Object();
    private static final int MIN_DURATION_MS = 1000;
    private static final int MAX_DURATION_MS = 30000;
    private static final double MIN_ANIMATION_SPEED = 0.5;
    private static final double MAX_ANIMATION_SPEED = 2.0;
    private static final double MIN_BACKGROUND_OPACITY = 0.2;
    private static final double MAX_BACKGROUND_OPACITY = 1.0;
    private static final double MIN_SCALE = 0.75;
    private static final double MAX_SCALE = 1.5;
    private static final int MIN_OFFSET_X = -200;
    private static final int MAX_OFFSET_X = 200;
    private static final int MIN_OFFSET_Y = 0;
    private static final int MAX_OFFSET_Y = 100;
    private static final int MIN_CORNER_RADIUS = 4;
    private static final int MAX_CORNER_RADIUS = 40;
    private static final ModConfigSpec.Builder BUILDER = new ModConfigSpec.Builder();

    private static final ModConfigSpec.BooleanValue ENABLED = BUILDER
            .comment("是否启用灵动领域显示")
            .define("enabled", true);
    private static final ModConfigSpec.BooleanValue INTERCEPT_ACHIEVEMENTS = BUILDER
            .comment("拦截原版成就通知并改为在灵动领域上显示")
            .define("interceptAchievementToasts", true);
    private static final ModConfigSpec.BooleanValue INTERCEPT_RECIPE_TOASTS = BUILDER
            .comment("拦截原版配方解锁通知并改为在灵动领域上显示")
            .define("interceptRecipeToasts", true);
    private static final ModConfigSpec.BooleanValue POTION_EFFECTS = BUILDER
            .comment("把玩家当前身上的药水效果显示为灵动领域通知，并隐藏原版右上角的药水效果图标")
            .define("potionEffects", true);
    private static final ModConfigSpec.ConfigValue<List<? extends String>> POTION_COLORS = BUILDER
            .comment("药水效果进度环颜色覆盖，格式 effect_id=#RRGGBB（例如 minecraft:speed=#5AD8FF）；未列出的使用药水自身颜色")
            .defineListAllowEmpty("potionColors", List.<String>of(), () -> "", value -> value instanceof String);
    private static final ModConfigSpec.BooleanValue HIDE_IN_DEBUG = BUILDER
            .comment("打开 F3 调试界面时隐藏灵动领域")
            .define("hideInDebugScreen", false);
    private static final ModConfigSpec.BooleanValue ACHIEVEMENT_SOUND = BUILDER
            .comment("拦截的成就 / 配方通知在灵动领域上显示时播放原版提示音")
            .define("achievementSound", true);
    private static final ModConfigSpec.EnumValue<ToggleMode> TOGGLE_MODE = BUILDER
            .comment("详细界面切换模式：HOLD 按住展开、松开缩回；TOGGLE 按一次切换并保持")
            .defineEnum("toggleMode", ToggleMode.HOLD);

    private static final ModConfigSpec.IntValue DEFAULT_DURATION_MS = BUILDER
            .comment("普通内容在缩略胶囊状态下自动收起的显示时长（毫秒）；展开为详细界面期间不收起，但计时继续")
            .defineInRange("defaultDurationMs", 5000, MIN_DURATION_MS, MAX_DURATION_MS);
    private static final ModConfigSpec.IntValue ACHIEVEMENT_DURATION_MS = BUILDER
            .comment("成就通知在缩略胶囊状态下自动收起的显示时长（毫秒）；展开为详细界面期间不收起，但计时继续")
            .defineInRange("achievementDurationMs", 5000, MIN_DURATION_MS, MAX_DURATION_MS);
    private static final ModConfigSpec.IntValue ENTER_DURATION_MS = BUILDER
            .comment("出现动画时长（毫秒）")
            .defineInRange("enterDurationMs", 380, 80, 1500);
    private static final ModConfigSpec.IntValue EXIT_DURATION_MS = BUILDER
            .comment("收起动画时长（毫秒）")
            .defineInRange("exitDurationMs", 260, 80, 1500);
    private static final ModConfigSpec.IntValue TOGGLE_DURATION_MS = BUILDER
            .comment("缩略/详细切换动画时长（毫秒）")
            .defineInRange("toggleDurationMs", 340, 80, 1500);
    private static final ModConfigSpec.DoubleValue ANIMATION_SPEED = BUILDER
            .comment("动画整体速度倍率（越大越快）")
            .defineInRange("animationSpeed", 1.0, MIN_ANIMATION_SPEED, MAX_ANIMATION_SPEED);
    private static final ModConfigSpec.DoubleValue BACKGROUND_OPACITY = BUILDER
            .comment("黑色背景的不透明度（0~1）")
            .defineInRange("backgroundOpacity", 0.92, MIN_BACKGROUND_OPACITY, MAX_BACKGROUND_OPACITY);
    private static final ModConfigSpec.DoubleValue SCALE = BUILDER
            .comment("灵动领域整体缩放")
            .defineInRange("scale", 1.0, MIN_SCALE, MAX_SCALE);
    private static final ModConfigSpec.IntValue OFFSET_X = BUILDER
            .comment("水平偏移（像素，正数向右）")
            .defineInRange("offsetX", 0, MIN_OFFSET_X, MAX_OFFSET_X);
    private static final ModConfigSpec.IntValue OFFSET_Y = BUILDER
            .comment("距离屏幕顶部的偏移（像素）")
            .defineInRange("offsetY", 8, MIN_OFFSET_Y, MAX_OFFSET_Y);
    private static final ModConfigSpec.IntValue CORNER_RADIUS = BUILDER
            .comment("详细界面圆角半径（像素）")
            .defineInRange("cornerRadius", 16, MIN_CORNER_RADIUS, MAX_CORNER_RADIUS);
    private static final ModConfigSpec.IntValue SUB_ISLAND_COUNT = BUILDER
            .comment("主岛右侧显示的子岛数量（0 表示不显示子岛，默认 1 即只显示右侧第一项）")
            .defineInRange("subIslandCount", 1, 0, MAX_VISIBLE_SUB_ISLANDS);
    private static final ModConfigSpec.BooleanValue JADE_INTEGRATION = BUILDER
            .comment("把 Jade 的方块/生物信息显示到灵动领域上；开启时会隐藏 Jade 原有 HUD（需要安装 Jade）")
            .define("jadeIntegration", true);
    private static final ModConfigSpec.BooleanValue SWAP_NAVIGATION_LOGIC = BUILDER
            .comment("反转 ←/→ 切换逻辑：开启后按 ← 执行原 → 的主岛切换、按 → 执行原 ← 的主岛切换；"
                    + "音乐岛详细界面的切歌方向不受影响")
            .define("swapNavigationLogic", false);
    private static final ModConfigSpec.BooleanValue AE2_CRAFTING_INTEGRATION = BUILDER
            .comment("把携带 AE2 终端时自己发起的合成任务显示到灵动领域上（需要安装 AE2；详细步骤只在打开详细界面时获取）")
            .define("ae2CraftingIntegration", true);
    private static final ModConfigSpec.BooleanValue BACKPACK_MUSIC = BUILDER
            .comment("把精妙背包唱片机、Better Experience 随身播放器等音乐播放源显示为灵动领域音乐岛（需要安装对应模组）")
            .define("backpackMusic", true);
    private static final ModConfigSpec.BooleanValue DISABLE_POTION_MAIN_ISLAND = BUILDER
            .comment("禁用药水主岛：药水岛永远只以子岛圆形缩略样式显示，不显示主岛胶囊与时间文字")
            .define("disablePotionMainIsland", false);
    private static final ModConfigSpec.BooleanValue ALWAYS_SHOW_POTION_ISLANDS = BUILDER
            .comment("始终显示药水岛：药水岛不占用主岛/子岛队列，使用独立的右侧队列始终显示在其他岛右侧")
            .define("alwaysShowPotionIslands", false);
    private static final ModConfigSpec.BooleanValue MUSIC_SWITCH_NEEDS_SELECTION = BUILDER
            .comment("音乐岛详细界面中，使用切歌按键时是否必须按住“选中岛”按键；选中岛按键未绑定时不生效")
            .define("musicSwitchNeedsSelection", true);
    private static final ModConfigSpec.BooleanValue FTB_QUESTS_INTEGRATION = BUILDER
            .comment("拦截 FTB Quests 的任务完成提示并改为在灵动领域上显示（需要安装 FTB Quests）")
            .define("ftbQuestsIntegration", true);
    private static final ModConfigSpec.BooleanValue GLOBAL_AREA_DISPLAY = BUILDER
            .comment("全局显示灵动区域：在其他界面上方继续显示灵动领域并允许点击交互（ESC 打开的暂停/设置类界面除外）")
            .define("globalAreaDisplay", true);
    private static final ModConfigSpec.BooleanValue AE2_TERMINAL_COMPATIBILITY = BUILDER
            .comment("AE2界面兼容：开启后 AE2 终端界面会减少两行高度，避免与灵动领域重叠（需要安装 AE2，重新打开终端后生效）")
            .define("ae2TerminalCompatibility", true);
    private static final ModConfigSpec.BooleanValue HOSTILE_NEURAL_NETWORKS_INTEGRATION = BUILDER
            .comment("敌对神经网络兼容：玩家携带生物学习机（Deep Learner）时，将左上角 HUD 改为灵动领域岛显示（需要安装 Hostile Neural Networks）")
            .define("hostileNeuralNetworksIntegration", true);

    static final ModConfigSpec SPEC = BUILDER.build();

    /** 全部配置值的运行时快照；字段类型、含义与默认值与原静态配置字段一一对应。 */
    public static final class Values {
        public volatile boolean enabled = true;
        public volatile boolean interceptAchievements = true;
        public volatile boolean interceptRecipeToasts = true;
        public volatile boolean potionEffects = true;
        public volatile Map<String, Integer> potionColors = Map.of();
        public volatile boolean hideInDebug = false;
        public volatile boolean achievementSound = true;
        public volatile ToggleMode toggleMode = ToggleMode.HOLD;
        public volatile int defaultDurationMs = 5000;
        public volatile int achievementDurationMs = 5000;
        public volatile int enterDurationMs = 380;
        public volatile int exitDurationMs = 260;
        public volatile int toggleDurationMs = 340;
        public volatile double animationSpeed = 1.0;
        public volatile double backgroundOpacity = 0.92;
        public volatile double scale = 1.0;
        public volatile int offsetX = 0;
        public volatile int offsetY = 8;
        public volatile int cornerRadius = 16;
        public volatile int subIslandCount = 1;
        public volatile boolean jadeIntegration = true;
        public volatile boolean swapNavigationLogic = false;
        public volatile boolean ae2CraftingIntegration = true;
        public volatile boolean backpackMusic = true;
        public volatile boolean disablePotionMainIsland = false;
        public volatile boolean alwaysShowPotionIslands = false;
        public volatile boolean musicSwitchNeedsSelection = true;
        public volatile boolean ftbQuestsIntegration = true;
        public volatile boolean globalAreaDisplay = true;
        public volatile boolean ae2TerminalCompatibility = true;
        public volatile boolean hostileNeuralNetworksIntegration = true;
    }

    /** 唯一运行时配置真源；配置重载时整体替换，设置界面写入时更新当前快照。 */
    private static volatile Values current = new Values();

    /** 返回当前运行时配置快照；字段本身为 volatile，读取方无需额外加锁。 */
    @ApiStatus.Internal
    public static Values values() {
        return current;
    }

    /** 替换当前运行时配置快照并返回旧快照，供测试注入与恢复使用；传入 null 时恢复默认快照。 */
    @ApiStatus.Internal
    public static Values replaceValues(Values replacement) {
        synchronized (LOCK) {
            Values previous = current;
            current = replacement == null ? new Values() : replacement;
            return previous;
        }
    }

    /** 从配置规格构造全新的运行时快照并整体替换，整个过程与设置界面的写入共用同一把锁。 */
    public static void apply() {
        synchronized (LOCK) {
            Map<String, Integer> colors = new HashMap<>();
            for (String entry : POTION_COLORS.get()) {
                if (entry == null) {
                    continue;
                }
                int split = entry.indexOf('=');
                if (split <= 0) {
                    continue;
                }
                int parsed = parsePotionColor(entry.substring(split + 1));
                if (parsed != 0) {
                    colors.put(entry.substring(0, split).trim(), parsed);
                }
            }
            Values newValues = new Values();
            newValues.enabled = ENABLED.get();
            newValues.interceptAchievements = INTERCEPT_ACHIEVEMENTS.get();
            newValues.interceptRecipeToasts = INTERCEPT_RECIPE_TOASTS.get();
            newValues.potionEffects = POTION_EFFECTS.get();
            newValues.potionColors = Map.copyOf(colors);
            newValues.hideInDebug = HIDE_IN_DEBUG.get();
            newValues.achievementSound = ACHIEVEMENT_SOUND.get();
            newValues.toggleMode = TOGGLE_MODE.get();
            newValues.defaultDurationMs = clampInt(DEFAULT_DURATION_MS.get(), MIN_DURATION_MS, MAX_DURATION_MS);
            newValues.achievementDurationMs = clampInt(ACHIEVEMENT_DURATION_MS.get(), MIN_DURATION_MS, MAX_DURATION_MS);
            newValues.enterDurationMs = ENTER_DURATION_MS.get();
            newValues.exitDurationMs = EXIT_DURATION_MS.get();
            newValues.toggleDurationMs = TOGGLE_DURATION_MS.get();
            newValues.animationSpeed = clampDouble(ANIMATION_SPEED.get(), MIN_ANIMATION_SPEED, MAX_ANIMATION_SPEED);
            newValues.backgroundOpacity = clampDouble(BACKGROUND_OPACITY.get(), MIN_BACKGROUND_OPACITY, MAX_BACKGROUND_OPACITY);
            newValues.scale = clampDouble(SCALE.get(), MIN_SCALE, MAX_SCALE);
            newValues.offsetX = clampInt(OFFSET_X.get(), MIN_OFFSET_X, MAX_OFFSET_X);
            newValues.offsetY = clampInt(OFFSET_Y.get(), MIN_OFFSET_Y, MAX_OFFSET_Y);
            newValues.cornerRadius = clampInt(CORNER_RADIUS.get(), MIN_CORNER_RADIUS, MAX_CORNER_RADIUS);
            newValues.subIslandCount = clampInt(SUB_ISLAND_COUNT.get(), 0, MAX_VISIBLE_SUB_ISLANDS);
            newValues.jadeIntegration = JADE_INTEGRATION.get();
            newValues.swapNavigationLogic = SWAP_NAVIGATION_LOGIC.get();
            newValues.ae2CraftingIntegration = AE2_CRAFTING_INTEGRATION.get();
            newValues.backpackMusic = BACKPACK_MUSIC.get();
            newValues.disablePotionMainIsland = DISABLE_POTION_MAIN_ISLAND.get();
            boolean requestedAlwaysShow = ALWAYS_SHOW_POTION_ISLANDS.get();
            if (!newValues.disablePotionMainIsland && requestedAlwaysShow) {
                // 即使配置文件被手动改成 true，也只有在禁用药水主岛开启时才允许独立药水队列。
                ALWAYS_SHOW_POTION_ISLANDS.set(false);
                requestedAlwaysShow = false;
            }
            newValues.alwaysShowPotionIslands = requestedAlwaysShow;
            newValues.musicSwitchNeedsSelection = MUSIC_SWITCH_NEEDS_SELECTION.get();
            newValues.ftbQuestsIntegration = FTB_QUESTS_INTEGRATION.get();
            newValues.globalAreaDisplay = GLOBAL_AREA_DISPLAY.get();
            newValues.ae2TerminalCompatibility = AE2_TERMINAL_COMPATIBILITY.get();
            newValues.hostileNeuralNetworksIntegration = HOSTILE_NEURAL_NETWORKS_INTEGRATION.get();
            current = newValues;
        }
    }

    private static int clampInt(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private static double clampDouble(double value, double min, double max) {
        if (Double.isNaN(value)) {
            return min;
        }
        return Math.max(min, Math.min(max, value));
    }

    /** 按动画速度缩放后的毫秒时长。 */
    public static long scaledDuration(int baseMs) {
        Values values = current;
        return Math.max(1L, Math.round(baseMs / Math.max(0.05, values.animationSpeed)));
    }

    public static void setEnabled(boolean value) {
        synchronized (LOCK) {
            ENABLED.set(value);
            current.enabled = value;
        }
    }

    public static void setInterceptAchievements(boolean value) {
        synchronized (LOCK) {
            INTERCEPT_ACHIEVEMENTS.set(value);
            current.interceptAchievements = value;
        }
    }

    public static void setInterceptRecipeToasts(boolean value) {
        synchronized (LOCK) {
            INTERCEPT_RECIPE_TOASTS.set(value);
            current.interceptRecipeToasts = value;
        }
    }

    public static void setPotionEffects(boolean value) {
        synchronized (LOCK) {
            POTION_EFFECTS.set(value);
            current.potionEffects = value;
        }
    }

    /** 药水环颜色：优先使用配置覆盖，否则使用药水自身颜色。 */
    public static int potionColor(ResourceLocation effectId, int defaultColor) {
        if (effectId != null) {
            Map<String, Integer> colors = current.potionColors;
            Integer override = colors.get(effectId.toString());
            if (override != null) {
                return override;
            }
        }
        if ((defaultColor >>> 24) == 0) {
            defaultColor |= 0xFF000000;
        }
        return defaultColor;
    }

    public static void setPotionColor(ResourceLocation effectId, int color) {
        if (effectId == null) {
            return;
        }
        int opaque = 0xFF000000 | (color & 0x00FFFFFF);
        synchronized (LOCK) {
            // 写时复制：先构造新 Map，再整体替换，避免原地修改可能正被其他线程读取的共享 Map。
            Values values = current;
            Map<String, Integer> updated = new HashMap<>(values.potionColors);
            updated.put(effectId.toString(), opaque);
            Map<String, Integer> immutable = Map.copyOf(updated);
            values.potionColors = immutable;
            writePotionColors(immutable);
        }
    }

    public static void resetPotionColor(ResourceLocation effectId) {
        if (effectId == null) {
            return;
        }
        synchronized (LOCK) {
            Values values = current;
            Map<String, Integer> updated = new HashMap<>(values.potionColors);
            updated.remove(effectId.toString());
            Map<String, Integer> immutable = Map.copyOf(updated);
            values.potionColors = immutable;
            writePotionColors(immutable);
        }
    }

    /** 将给定颜色快照按 key 排序后写回配置规格；调用方必须持有 {@link #LOCK}。 */
    private static void writePotionColors(Map<String, Integer> colors) {
        List<String> values = new ArrayList<>();
        Map<String, Integer> sorted = new java.util.TreeMap<>(colors);
        for (Map.Entry<String, Integer> entry : sorted.entrySet()) {
            values.add(entry.getKey() + "=#"
                    + String.format("%06X", entry.getValue() & 0x00FFFFFF));
        }
        POTION_COLORS.set(values);
    }

    private static int parsePotionColor(String text) {
        String value = text == null ? "" : text.trim();
        if (value.startsWith("#")) {
            value = value.substring(1);
        }
        if (value.length() != 6 && value.length() != 8) {
            return 0;
        }
        try {
            int parsed = Integer.parseUnsignedInt(value, 16);
            if (value.length() == 6) {
                parsed |= 0xFF000000;
            }
            return (parsed >>> 24) == 0 ? 0xFF000000 | parsed : parsed;
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    public static void setHideInDebug(boolean value) {
        synchronized (LOCK) {
            HIDE_IN_DEBUG.set(value);
            current.hideInDebug = value;
        }
    }

    public static void setAchievementSound(boolean value) {
        synchronized (LOCK) {
            ACHIEVEMENT_SOUND.set(value);
            current.achievementSound = value;
        }
    }

    public static void setToggleMode(ToggleMode value) {
        ToggleMode mode = value == null ? ToggleMode.HOLD : value;
        synchronized (LOCK) {
            TOGGLE_MODE.set(mode);
            current.toggleMode = mode;
        }
    }

    public static void setDefaultDurationMs(int value) {
        int clamped = clampInt(value, MIN_DURATION_MS, MAX_DURATION_MS);
        synchronized (LOCK) {
            DEFAULT_DURATION_MS.set(clamped);
            current.defaultDurationMs = clamped;
        }
    }

    public static void setAchievementDurationMs(int value) {
        int clamped = clampInt(value, MIN_DURATION_MS, MAX_DURATION_MS);
        synchronized (LOCK) {
            ACHIEVEMENT_DURATION_MS.set(clamped);
            current.achievementDurationMs = clamped;
        }
    }

    public static void setAnimationSpeed(double value) {
        double clamped = clampDouble(value, MIN_ANIMATION_SPEED, MAX_ANIMATION_SPEED);
        synchronized (LOCK) {
            ANIMATION_SPEED.set(clamped);
            current.animationSpeed = clamped;
        }
    }

    public static void setBackgroundOpacity(double value) {
        double clamped = clampDouble(value, MIN_BACKGROUND_OPACITY, MAX_BACKGROUND_OPACITY);
        synchronized (LOCK) {
            BACKGROUND_OPACITY.set(clamped);
            current.backgroundOpacity = clamped;
        }
    }

    public static void setScale(double value) {
        double clamped = clampDouble(value, MIN_SCALE, MAX_SCALE);
        synchronized (LOCK) {
            SCALE.set(clamped);
            current.scale = clamped;
        }
    }

    public static void setOffsetX(int value) {
        int clamped = clampInt(value, MIN_OFFSET_X, MAX_OFFSET_X);
        synchronized (LOCK) {
            OFFSET_X.set(clamped);
            current.offsetX = clamped;
        }
    }

    public static void setOffsetY(int value) {
        int clamped = clampInt(value, MIN_OFFSET_Y, MAX_OFFSET_Y);
        synchronized (LOCK) {
            OFFSET_Y.set(clamped);
            current.offsetY = clamped;
        }
    }

    public static void setCornerRadius(int value) {
        int clamped = clampInt(value, MIN_CORNER_RADIUS, MAX_CORNER_RADIUS);
        synchronized (LOCK) {
            CORNER_RADIUS.set(clamped);
            current.cornerRadius = clamped;
        }
    }

    public static void setSubIslandCount(int value) {
        int clamped = clampInt(value, 0, MAX_VISIBLE_SUB_ISLANDS);
        synchronized (LOCK) {
            SUB_ISLAND_COUNT.set(clamped);
            current.subIslandCount = clamped;
        }
    }

    public static void setJadeIntegration(boolean value) {
        synchronized (LOCK) {
            JADE_INTEGRATION.set(value);
            current.jadeIntegration = value;
        }
    }

    public static void setSwapNavigationLogic(boolean value) {
        synchronized (LOCK) {
            SWAP_NAVIGATION_LOGIC.set(value);
            current.swapNavigationLogic = value;
        }
    }

    public static void setAe2CraftingIntegration(boolean value) {
        synchronized (LOCK) {
            AE2_CRAFTING_INTEGRATION.set(value);
            current.ae2CraftingIntegration = value;
        }
    }

    public static void setBackpackMusic(boolean value) {
        synchronized (LOCK) {
            BACKPACK_MUSIC.set(value);
            current.backpackMusic = value;
        }
    }

    public static void setDisablePotionMainIsland(boolean value) {
        synchronized (LOCK) {
            DISABLE_POTION_MAIN_ISLAND.set(value);
            Values values = current;
            values.disablePotionMainIsland = value;
            if (!value) {
                ALWAYS_SHOW_POTION_ISLANDS.set(false);
                values.alwaysShowPotionIslands = false;
            }
        }
    }

    public static void setAlwaysShowPotionIslands(boolean value) {
        synchronized (LOCK) {
            Values values = current;
            boolean effective = value && values.disablePotionMainIsland;
            ALWAYS_SHOW_POTION_ISLANDS.set(effective);
            values.alwaysShowPotionIslands = effective;
        }
    }

    /** “始终显示药水岛”的生效前提是同时开启“禁用药水主岛”。 */
    public static boolean potionSideQueueEnabled() {
        Values values = current;
        return values.disablePotionMainIsland && values.alwaysShowPotionIslands;
    }

    public static void setMusicSwitchNeedsSelection(boolean value) {
        synchronized (LOCK) {
            MUSIC_SWITCH_NEEDS_SELECTION.set(value);
            current.musicSwitchNeedsSelection = value;
        }
    }

    public static void setFtbQuestsIntegration(boolean value) {
        synchronized (LOCK) {
            FTB_QUESTS_INTEGRATION.set(value);
            current.ftbQuestsIntegration = value;
        }
    }

    public static void setGlobalAreaDisplay(boolean value) {
        synchronized (LOCK) {
            GLOBAL_AREA_DISPLAY.set(value);
            current.globalAreaDisplay = value;
        }
    }

    public static void setAe2TerminalCompatibility(boolean value) {
        synchronized (LOCK) {
            AE2_TERMINAL_COMPATIBILITY.set(value);
            current.ae2TerminalCompatibility = value;
        }
    }

    public static void setHostileNeuralNetworksIntegration(boolean value) {
        synchronized (LOCK) {
            HOSTILE_NEURAL_NETWORKS_INTEGRATION.set(value);
            current.hostileNeuralNetworksIntegration = value;
        }
    }

    /**
     * 把配置规格中的当前值写入配置文件；NeoForge 的 {@code ModConfigSpec.save()} 会同步触发配置重载事件，
     * 随后由 {@link #onConfigEvent(ModConfigEvent)} 刷新内存缓存。
     * <p>
     * 不要在持有 {@link #LOCK} 时调用本方法，避免与配置文件监视线程形成锁顺序反转。
     */
    public static void save() {
        SPEC.save();
    }

    @SubscribeEvent
    static void onConfigEvent(ModConfigEvent event) {
        apply();
    }
}
