package top.fmutren.dynamic_area.client.music;

import com.github.tartaricacid.netmusic.NetMusic;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.NativeImage;
import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.jetbrains.annotations.Nullable;
import top.fmutren.dynamic_area.DynamicArea;

/**
 * 没有 Better Experience 时的网易云封面兜底下载。Better Experience 安装时不会走到这里，
 * 而是直接复用它的封面缓存。网络请求与图片解码在后台线程，纹理注册回到客户端主线程。
 */
final class NetEaseAlbumArt {
    private static final Logger LOGGER = LoggerFactory.getLogger("DynamicArea/NetEaseAlbumArt");
    private static final Pattern SONG_ID = Pattern.compile("[?&]id=(\\d+)");
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NORMAL)
            .connectTimeout(java.time.Duration.ofSeconds(5))
            .build();
    private static final Map<Long, ResourceLocation> ICONS = new HashMap<>();
    private static final Set<Long> REQUESTED = new HashSet<>();

    private NetEaseAlbumArt() {
    }

    @Nullable
    static ResourceLocation fromUrl(@Nullable String songUrl) {
        if (songUrl == null || !songUrl.contains("music.163.com")) {
            return null;
        }
        Matcher matcher = SONG_ID.matcher(songUrl);
        if (!matcher.find()) {
            return null;
        }
        long id;
        try {
            id = Long.parseLong(matcher.group(1));
        } catch (NumberFormatException e) {
            return null;
        }
        ResourceLocation loaded = ICONS.get(id);
        if (loaded != null) {
            return loaded;
        }
        if (REQUESTED.add(id)) {
            Thread thread = new Thread(() -> fetch(id), "DynamicArea-NetEaseCover-" + id);
            thread.setDaemon(true);
            thread.start();
        }
        return null;
    }

    private static void fetch(long songId) {
        try {
            String json = NetMusic.NET_EASE_WEB_API.song(songId);
            JsonObject root = JsonParser.parseString(json).getAsJsonObject();
            JsonArray songs = root.getAsJsonArray("songs");
            if (songs == null || songs.isEmpty()) {
                return;
            }
            JsonObject album = songs.get(0).getAsJsonObject().getAsJsonObject("album");
            if (album == null || !album.has("picUrl")) {
                return;
            }
            String coverUrl = album.get("picUrl").getAsString();
            HttpRequest request = HttpRequest.newBuilder(URI.create(coverUrl))
                    .timeout(java.time.Duration.ofSeconds(10))
                    .header("User-Agent", "Mozilla/5.0 DynamicArea")
                    .header("Referer", "https://music.163.com/")
                    .GET().build();
            HttpResponse<byte[]> response = HTTP.send(request, HttpResponse.BodyHandlers.ofByteArray());
            if (response.statusCode() / 100 != 2 || response.body() == null || response.body().length == 0) {
                LOGGER.warn("下载网易云封面失败：id={} status={}", songId, response.statusCode());
                return;
            }
            NativeImage image = NativeImage.read(new ByteArrayInputStream(response.body()));
            Minecraft.getInstance().execute(() -> {
                try {
                    ResourceLocation location = DynamicArea.id("music/cover/netmusic/" + songId);
                    Minecraft.getInstance().getTextureManager().register(location, new DynamicTexture(image));
                    ICONS.put(songId, location);
                } catch (RuntimeException e) {
                    LOGGER.warn("注册网易云封面纹理失败：id={}", songId, e);
                }
            });
        } catch (Exception e) {
            LOGGER.warn("获取网易云封面失败：id={}", songId, e);
        }
    }
}
