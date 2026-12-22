package top.fmutren.dynamic_area.client;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import net.neoforged.fml.loading.FMLPaths;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import top.fmutren.dynamic_area.DynamicArea;
import top.fmutren.dynamic_area.api.AreaDraw;
import top.fmutren.dynamic_area.api.AreaIcon;
import top.fmutren.dynamic_area.api.SimpleAreaContent;

/**
 * 声明式领域定义（JSON）的加载器，支持热加载。
 * <p>
 * 会读取两处来源，后者按 ID 覆盖前者：
 * <ol>
 *     <li>资源包：{@code assets/<namespace>/dynamic_area/areas/<name>.json}，ID 为
 *     {@code <namespace>:<name>}；</li>
 *     <li>配置目录：{@code config/dynamic_area/areas/<name>.json}，ID 为
 *     {@code dynamic_area:<name>}。</li>
 * </ol>
 * 加载完成后可通过客户端命令 {@code /dynamic_area show <id>} 或
 * {@code DynamicAreaApi.reload()} 触发的热重载来刷新。
 */
@OnlyIn(Dist.CLIENT)
public final class AreaDefinitions {
    public static final String RESOURCE_DIR = "dynamic_area/areas";
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final ResourceLocation TROPHY = DynamicArea.id("textures/gui/trophy.png");
    private static final Map<ResourceLocation, SimpleAreaContent> DEFINITIONS = new LinkedHashMap<>();

    private AreaDefinitions() {
    }

    public static Path configDirectory() {
        return FMLPaths.CONFIGDIR.get().resolve("dynamic_area").resolve("areas");
    }

    /** 当前已加载的定义（只读视图）。 */
    public static Map<ResourceLocation, SimpleAreaContent> definitions() {
        synchronized (DEFINITIONS) {
            return Map.copyOf(DEFINITIONS);
        }
    }

    @Nullable
    public static SimpleAreaContent get(ResourceLocation id) {
        synchronized (DEFINITIONS) {
            return DEFINITIONS.get(id);
        }
    }

    /** 便捷方法：主线程读取当前资源管理器并热重载。 */
    public static int reload(Minecraft minecraft) {
        return reload(minecraft.getResourceManager());
    }

    /**
     * 重新加载全部 JSON 定义，返回成功加载的数量。遇到错误的文件会记录日志并跳过。
     */
    public static int reload(ResourceManager resourceManager) {
        Map<ResourceLocation, SimpleAreaContent> loaded = new LinkedHashMap<>();
        Path configDir = configDirectory();
        try {
            Files.createDirectories(configDir);
        } catch (IOException e) {
            LOGGER.warn("无法创建灵动领域配置目录 {}：{}", configDir, e.getMessage());
        }

        // 资源包里的定义
        try {
            Map<ResourceLocation, Resource> resources = resourceManager.listResources(RESOURCE_DIR,
                    location -> location.getPath().endsWith(".json"));
            for (Map.Entry<ResourceLocation, Resource> entry : resources.entrySet()) {
                ResourceLocation resourceId = entry.getKey();
                String path = resourceId.getPath();
                String prefix = RESOURCE_DIR + "/";
                if (!path.startsWith(prefix) || !path.endsWith(".json")) {
                    continue;
                }
                String name = path.substring(prefix.length(), path.length() - ".json".length());
                ResourceLocation id;
                try {
                    id = ResourceLocation.fromNamespaceAndPath(resourceId.getNamespace(), name);
                } catch (RuntimeException e) {
                    LOGGER.warn("跳过非法领域定义文件名 {}：{}", resourceId, e.getMessage());
                    continue;
                }
                try (Reader reader = entry.getValue().openAsReader()) {
                    SimpleAreaContent content = parse(id, JsonParser.parseReader(reader));
                    if (content != null) {
                        loaded.put(id, content);
                    }
                } catch (IOException | RuntimeException e) {
                    LOGGER.warn("读取资源包领域定义 {} 失败：{}", resourceId, e.toString());
                }
            }
        } catch (RuntimeException e) {
            LOGGER.warn("扫描资源包领域定义失败：{}", e.toString());
        }

        // 配置目录里的定义（同名 ID 覆盖资源包）
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(configDir, "*.json")) {
            for (Path file : stream) {
                String fileName = file.getFileName().toString();
                String name = fileName.substring(0, fileName.length() - ".json".length());
                ResourceLocation id;
                try {
                    id = ResourceLocation.fromNamespaceAndPath(DynamicArea.MODID, name.toLowerCase(Locale.ROOT));
                } catch (RuntimeException e) {
                    LOGGER.warn("跳过非法领域定义文件名 {}：{}", file, e.getMessage());
                    continue;
                }
                try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                    SimpleAreaContent content = parse(id, JsonParser.parseReader(reader));
                    if (content != null) {
                        loaded.put(id, content);
                    }
                } catch (IOException | RuntimeException e) {
                    LOGGER.warn("读取配置目录领域定义 {} 失败：{}", file, e.toString());
                }
            }
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("扫描配置目录领域定义失败：{}", e.toString());
        }

        synchronized (DEFINITIONS) {
            DEFINITIONS.clear();
            DEFINITIONS.putAll(loaded);
        }
        LOGGER.info("灵动领域已加载 {} 个 JSON 界面定义", loaded.size());
        return loaded.size();
    }

    @Nullable
    private static SimpleAreaContent parse(ResourceLocation id, JsonElement element) {
        if (element == null || !element.isJsonObject()) {
            throw new IllegalArgumentException("领域定义必须是 JSON 对象");
        }
        JsonObject object = element.getAsJsonObject();
        Component title = readText(object.get("title"));
        if (title == null) {
            throw new IllegalArgumentException("缺少必填字段 title");
        }
        Component subtitle = readText(object.get("subtitle"));

        SimpleAreaContent.Builder builder = SimpleAreaContent.builder(id, title, readIcon(object.get("icon")))
                .subtitle(subtitle)
                .accent(AreaDraw.parseColor(readString(object, "accent"), 0xFFFFFFFF))
                .priority(readInt(object, "priority", 0))
                .durationMs(readLong(object, "durationMs", -1L))
                .expandable(readBoolean(object, "expandable", true))
                .minCompactWidth(readFloat(object, "minCompactWidth", 0.0F))
                .minExpandedWidth(readFloat(object, "minExpandedWidth", 0.0F))
                .expandedHeight(readFloat(object, "expandedHeight", SimpleAreaContent.DEFAULT_EXPANDED_HEIGHT));

        JsonElement progress = object.get("progress");
        if (progress != null && !progress.isJsonNull()) {
            builder.progress(progress.getAsFloat());
        }
        return builder.build();
    }

    private static AreaIcon readIcon(@Nullable JsonElement element) {
        if (element == null || element.isJsonNull()) {
            return AreaIcon.NONE;
        }
        if (element.isJsonPrimitive()) {
            // 简写：字符串视为物品 ID
            return itemIcon(element.getAsString());
        }
        if (!element.isJsonObject()) {
            return AreaIcon.NONE;
        }
        JsonObject object = element.getAsJsonObject();
        if (object.has("item")) {
            return itemIcon(object.get("item").getAsString());
        }
        if (object.has("builtin")) {
            String builtin = object.get("builtin").getAsString();
            if ("trophy".equals(builtin)) {
                return AreaIcon.texture(TROPHY, 128);
            }
            LOGGER.warn("未知的内置图标 {}", builtin);
            return AreaIcon.NONE;
        }
        if (object.has("texture")) {
            ResourceLocation texture = ResourceLocation.tryParse(object.get("texture").getAsString());
            if (texture == null) {
                LOGGER.warn("非法的图标贴图路径 {}", object.get("texture"));
                return AreaIcon.NONE;
            }
            int textureSize = object.has("textureSize") ? object.get("textureSize").getAsInt() : 128;
            return AreaIcon.texture(texture, textureSize);
        }
        return AreaIcon.NONE;
    }

    private static AreaIcon itemIcon(String itemId) {
        ResourceLocation location = ResourceLocation.tryParse(itemId);
        if (location == null) {
            LOGGER.warn("非法的物品图标 ID {}", itemId);
            return AreaIcon.NONE;
        }
        Item item = BuiltInRegistries.ITEM.get(location);
        if (item == null) {
            LOGGER.warn("找不到物品图标 {}", itemId);
            return AreaIcon.NONE;
        }
        return AreaIcon.item(new ItemStack(item));
    }

    @Nullable
    private static Component readText(@Nullable JsonElement element) {
        if (element == null || element.isJsonNull()) {
            return null;
        }
        if (element.isJsonPrimitive()) {
            return Component.literal(element.getAsString());
        }
        if (element.isJsonObject()) {
            JsonObject object = element.getAsJsonObject();
            if (object.has("translate")) {
                return Component.translatable(object.get("translate").getAsString());
            }
            if (object.has("text")) {
                return Component.literal(object.get("text").getAsString());
            }
        }
        throw new IllegalArgumentException("文本字段必须是字符串或 {\"text\":...}/{\"translate\":...} 对象");
    }

    private static String readString(JsonObject object, String key) {
        JsonElement element = object.get(key);
        return element == null || element.isJsonNull() ? null : element.getAsString();
    }

    private static int readInt(JsonObject object, String key, int fallback) {
        JsonElement element = object.get(key);
        return element == null || element.isJsonNull() ? fallback : element.getAsInt();
    }

    private static long readLong(JsonObject object, String key, long fallback) {
        JsonElement element = object.get(key);
        return element == null || element.isJsonNull() ? fallback : element.getAsLong();
    }

    private static float readFloat(JsonObject object, String key, float fallback) {
        JsonElement element = object.get(key);
        return element == null || element.isJsonNull() ? fallback : element.getAsFloat();
    }

    private static boolean readBoolean(JsonObject object, String key, boolean fallback) {
        JsonElement element = object.get(key);
        return element == null || element.isJsonNull() ? fallback : element.getAsBoolean();
    }
}
