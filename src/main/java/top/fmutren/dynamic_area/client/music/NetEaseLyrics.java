package top.fmutren.dynamic_area.client.music;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 网易云歌词获取与 LRC 解析。歌词在后台线程获取，只缓存文本；界面按当前播放时间取对应行。
 * 没有歌词或请求失败时返回 null/空串，界面隐藏歌词区域。
 */
final class NetEaseLyrics {
    private static final Logger LOGGER = LoggerFactory.getLogger("DynamicArea/NetEaseLyrics");
    private static final Pattern SONG_ID = Pattern.compile("[?&]id=(\\d+)");
    private static final Pattern TIME_TAG = Pattern.compile("\\[(\\d{1,2}):(\\d{2})(?:[.:](\\d{2,3}))?\\]");
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NORMAL)
            .connectTimeout(java.time.Duration.ofSeconds(5))
            .build();
    private static final Map<Long, Lyric> CACHE = new ConcurrentHashMap<>();
    private static final Set<Long> REQUESTED = ConcurrentHashMap.newKeySet();

    private NetEaseLyrics() {
    }

    /** 从网易云 URL 或 netmusiclib 的网易云源 URL 提取歌曲 ID；不匹配时返回 0。 */
    static long extractSongId(@Nullable String songUrl) {
        if (songUrl == null) {
            return 0L;
        }
        Matcher matcher = SONG_ID.matcher(songUrl);
        if (!matcher.find()) {
            return 0L;
        }
        try {
            return Long.parseLong(matcher.group(1));
        } catch (NumberFormatException e) {
            return 0L;
        }
    }

    /**
     * @param elapsedTicks 当前播放进度（tick，20 tick = 1 秒）
     * @return 当前应显示的歌词行；尚未加载、无歌词或当前行为空时返回 null
     */
    @Nullable
    static String currentLine(long songId, long elapsedTicks) {
        if (songId <= 0L) {
            return null;
        }
        Lyric lyric = CACHE.get(songId);
        if (lyric == null) {
            if (REQUESTED.add(songId)) {
                CompletableFuture.runAsync(() -> fetch(songId));
            }
            return null;
        }
        return lyric.lineAt(elapsedTicks * 50L);
    }

    private static void fetch(long songId) {
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(
                            "https://music.163.com/api/song/lyric?id=" + songId + "&lv=-1&kv=-1&tv=-1"))
                    .timeout(java.time.Duration.ofSeconds(10))
                    .header("User-Agent", "Mozilla/5.0 DynamicArea")
                    .header("Referer", "https://music.163.com/")
                    .GET().build();
            HttpResponse<String> response = HTTP.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() / 100 != 2 || response.body() == null) {
                LOGGER.warn("获取网易云歌词失败：id={} status={}", songId, response.statusCode());
                return;
            }
            JsonObject root = JsonParser.parseString(response.body()).getAsJsonObject();
            JsonElement lrc = root.get("lrc");
            if (lrc == null || !lrc.isJsonObject()) {
                CACHE.put(songId, Lyric.EMPTY);
                return;
            }
            JsonElement lyricElement = lrc.getAsJsonObject().get("lyric");
            if (lyricElement == null) {
                CACHE.put(songId, Lyric.EMPTY);
                return;
            }
            CACHE.put(songId, parse(lyricElement.getAsString()));
        } catch (Exception e) {
            LOGGER.warn("获取网易云歌词失败：id={}", songId, e);
        }
    }

    private static Lyric parse(String lrc) {
        List<LyricLine> lines = new ArrayList<>();
        String[] rawLines = lrc.split("\\r?\\n");
        for (String raw : rawLines) {
            Matcher matcher = TIME_TAG.matcher(raw);
            int position = 0;
            List<Long> times = new ArrayList<>();
            while (position < raw.length() && raw.charAt(position) == '[') {
                matcher.region(position, raw.length());
                if (!matcher.lookingAt()) {
                    break;
                }
                int minutes = Integer.parseInt(matcher.group(1));
                int seconds = Integer.parseInt(matcher.group(2));
                String fraction = matcher.group(3);
                int millis = 0;
                if (fraction != null) {
                    millis = Integer.parseInt(fraction);
                    if (fraction.length() == 2) {
                        millis *= 10;
                    }
                }
                times.add(minutes * 60_000L + seconds * 1_000L + millis);
                position = matcher.end();
            }
            if (times.isEmpty()) {
                continue;
            }
            String text = raw.substring(position).trim();
            for (long time : times) {
                lines.add(new LyricLine(time, text));
            }
        }
        if (lines.isEmpty()) {
            return Lyric.EMPTY;
        }
        lines.sort(Comparator.comparingLong(LyricLine::timeMs));
        return new Lyric(List.copyOf(lines));
    }

    private record LyricLine(long timeMs, String text) {
    }

    private record Lyric(List<LyricLine> lines) {
        private static final Lyric EMPTY = new Lyric(List.of());

        @Nullable
        private String lineAt(long timeMs) {
            String result = null;
            for (LyricLine line : this.lines) {
                if (line.timeMs > timeMs) {
                    break;
                }
                result = line.text;
            }
            if (result == null || result.isBlank()) {
                return null;
            }
            return result;
        }
    }
}
