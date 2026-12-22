package top.fmutren.dynamic_area.client.music;

import com.github.tartaricacid.netmusic.item.ItemMusicCD;
import com.gly091020.netMusicListNeoforge.NetMusicList;
import com.gly091020.netMusicListNeoforge.item.NetMusicListItem;
import com.gly091020.netMusicListNeoforge.item.NetMusicPlayerItem;
import com.gly091020.netMusicListNeoforge.packet.MusicPlayerActionPacket;
import com.gly091020.netMusicListNeoforge.sounds.RingerSound;
import com.gly091020.netMusicListNeoforge.util.MusicManager;
import com.gly091020.netMusicListNeoforge.util.PlayMode;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import net.neoforged.neoforge.network.PacketDistributor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import top.fmutren.dynamic_area.DynamicArea;

/**
 * Net Music: Better Experience 的随身播放器兼容。直接读取其客户端的 RingerSound 列表，
 * 每个 ringerId 使用独立岛 ID。暂停/切歌通过它自己的服务端 Action 包执行（这是前置模组
 * 自己的协议，不是灵动领域的服务端内容），同时在客户端先预测切歌结果，服务端下发新的
 * RingerSound 或预测超时后再按真实状态刷新。
 */
@OnlyIn(Dist.CLIENT)
public final class BetterExperienceMusicSourceProvider implements MusicSourceProvider {
    private static final Logger LOGGER = LoggerFactory.getLogger("DynamicArea/BetterExperienceMusic");
    /** 预测等待服务端确认的游戏刻数（约 2 秒）。 */
    private static final long PREDICTION_GRACE_TICKS = 40L;
    private final Map<ResourceLocation, Source> sources = new LinkedHashMap<>();

    @Override
    public void tick(Minecraft minecraft, long nowMs) {
        Player player = minecraft.player;
        Level level = minecraft.level;
        if (player == null || level == null) {
            this.sources.clear();
            return;
        }
        long gameTime = level.getGameTime();
        List<RingerSound> sounds = MusicManager.getSelfSounds();
        for (RingerSound sound : sounds) {
            try {
                UUID ringerId = sound.getRingerId();
                if (ringerId == null) {
                    continue;
                }
                ResourceLocation id = sourceId(ringerId);
                Source source = this.sources.get(id);
                if (source == null) {
                    source = new Source(id, ringerId);
                    this.sources.put(id, source);
                }
                source.seen = true;
                FoundPlayer found = findPlayerItem(player, ringerId);
                ItemStack inner = found == null ? ItemStack.EMPTY : found.inner;
                source.control.update(inner, sound.getSlot());

                boolean newSound = source.lastSound != sound;
                source.lastSound = sound;
                boolean expired = source.predicting && gameTime >= source.predictionUntilGameTime;
                if (source.predicting && (newSound || expired)) {
                    source.clearPrediction();
                }

                if (source.predicting) {
                    source.advancePrediction(gameTime);
                    source.refreshPredictedMetadata(inner);
                } else if (!source.followReal(sound, inner, level)) {
                    continue;
                }

                PlaylistState playlist = playlistState(inner);
                source.publish(playlist.canPrevious, playlist.canNext, nowMs);
            } catch (RuntimeException e) {
                LOGGER.error("扫描 Better Experience 随身播放器时发生异常", e);
            }
        }

        this.sources.entrySet().removeIf(entry -> {
            Source source = entry.getValue();
            if (source.seen) {
                source.seen = false;
                return false;
            }
            FoundPlayer found = findPlayerItem(player, source.ringerId);
            if (found == null || !hasSong(found.inner)) {
                MusicIslandRegistry.remove(entry.getKey());
                return true;
            }
            long currentGameTime = level.getGameTime();
            boolean expired = source.predicting && currentGameTime >= source.predictionUntilGameTime;
            if (source.predicting && !expired) {
                source.advancePrediction(currentGameTime);
                source.refreshPredictedMetadata(found.inner);
                PlaylistState playlist = playlistState(found.inner);
                if (source.displayPlaying) {
                    MusicIslandRegistry.update(source.id, source.metadata, source.elapsedTicks, true,
                            playlist.canPrevious, playlist.canNext, source.control, nowMs);
                } else if (MusicIslandRegistry.contains(source.id)) {
                    MusicIslandRegistry.update(source.id, source.metadata, source.elapsedTicks, false,
                            playlist.canPrevious, playlist.canNext, source.control, nowMs);
                }
                return false;
            }
            if (source.predicting) {
                source.clearPrediction();
            }
            source.displayPlaying = false;
            // 随身播放器仍在玩家身上但声音已停止：保留暂停宽限，10 秒后由注册表移除；之后释放 source。
            if (!MusicIslandRegistry.contains(source.id)) {
                return true;
            }
            return !MusicIslandRegistry.update(source.id, source.metadata, source.elapsedTicks, false,
                    false, false, source.control, nowMs);
        });
    }

    @Override
    public void reset() {
        this.sources.clear();
    }

    private static ResourceLocation sourceId(UUID ringerId) {
        return DynamicArea.id("music/better_experience/" + ringerId);
    }

    private static boolean hasSong(ItemStack inner) {
        if (inner.isEmpty()) {
            return false;
        }
        if (inner.is(NetMusicList.MUSIC_LIST_ITEM.get())) {
            return NetMusicListItem.getSongInfo(inner) != null;
        }
        return ItemMusicCD.getSongInfo(inner) != null;
    }

    private static PlaylistState playlistState(ItemStack inner) {
        if (inner.isEmpty() || !inner.is(NetMusicList.MUSIC_LIST_ITEM.get())) {
            return new PlaylistState(false, false);
        }
        int size = NetMusicListItem.getSongInfoList(inner).size();
        return new PlaylistState(size > 1, size > 1);
    }

    private static FoundPlayer findPlayerItem(Player player, UUID ringerId) {
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            if (stack.is(NetMusicList.MUSIC_PLAYER_ITEM.get())
                    && ringerId.equals(NetMusicPlayerItem.getRingerId(stack))) {
                ItemStack inner = NetMusicPlayerItem.getContainer(stack).getItem(0);
                return new FoundPlayer(slot, stack, inner);
            }
        }
        return null;
    }

    private record FoundPlayer(int slot, ItemStack playerItem, ItemStack inner) {
    }

    private record PlaylistState(boolean canPrevious, boolean canNext) {
    }

    private final class Source {
        private final ResourceLocation id;
        private final UUID ringerId;
        private final Control control;
        private MusicDiscMetadata metadata = MusicDiscMetadata.empty();
        private long totalTicks;
        private long elapsedTicks;
        private boolean displayPlaying = true;
        private boolean seen;
        private RingerSound lastSound;

        private boolean predicting;
        private boolean predictedPaused;
        private long predictionUntilGameTime;
        private int predictedIndex = -1;
        private ItemMusicCD.SongInfo predictedInfo;
        private long lastGameTime = -1L;

        private Source(ResourceLocation id, UUID ringerId) {
            this.id = id;
            this.ringerId = ringerId;
            this.control = new Control(this);
        }

        private void publish(boolean canPrevious, boolean canNext, long nowMs) {
            if (this.displayPlaying) {
                MusicIslandRegistry.update(this.id, this.metadata, this.elapsedTicks, true, canPrevious,
                        canNext, this.control, nowMs);
            } else if (MusicIslandRegistry.contains(this.id)) {
                MusicIslandRegistry.update(this.id, this.metadata, this.elapsedTicks, false, canPrevious,
                        canNext, this.control, nowMs);
            }
        }

        private boolean followReal(RingerSound sound, ItemStack inner, Level level) {
            MusicDiscMetadata resolved = sound.getInfo() != null
                    ? BetterExperienceMetadataResolver.fromSongInfo(sound.getInfo(), inner)
                    : MusicMetadataRegistry.resolve(inner, level);
            if (resolved == null) {
                return false;
            }
            this.metadata = resolved;
            this.totalTicks = resolved.totalTicks();
            long position = Math.max(0L, sound.getPositionTick());
            this.elapsedTicks = this.totalTicks > 0L ? Math.min(this.totalTicks, position) : position;
            this.displayPlaying = true;
            this.lastGameTime = level.getGameTime();
            return true;
        }

        private void advancePrediction(long gameTime) {
            long delta = this.lastGameTime >= 0L ? Math.max(0L, gameTime - this.lastGameTime) : 0L;
            this.lastGameTime = gameTime;
            if (this.displayPlaying && this.totalTicks > 0L) {
                this.elapsedTicks = Math.min(this.totalTicks, this.elapsedTicks + delta);
            }
        }

        private void refreshPredictedMetadata(ItemStack inner) {
            if (this.predictedInfo == null) {
                return;
            }
            MusicDiscMetadata resolved = BetterExperienceMetadataResolver.fromSongInfo(this.predictedInfo, inner);
            this.metadata = resolved;
            if (resolved.totalTicks() > 0L) {
                this.totalTicks = resolved.totalTicks();
            }
        }

        private void startPrediction(ItemMusicCD.SongInfo info, ItemStack inner, boolean playing, int index,
                                     long gameTime) {
            MusicDiscMetadata resolved = BetterExperienceMetadataResolver.fromSongInfo(info, inner);
            this.predicting = true;
            this.predictedPaused = !playing;
            this.predictionUntilGameTime = gameTime + PREDICTION_GRACE_TICKS;
            this.predictedIndex = index;
            this.predictedInfo = info;
            this.metadata = resolved;
            this.totalTicks = resolved.totalTicks();
            this.elapsedTicks = 0L;
            this.displayPlaying = playing;
            this.lastGameTime = gameTime;
        }

        private void beginPausedPrediction(long gameTime) {
            if (!this.displayPlaying) {
                return;
            }
            this.predicting = true;
            this.predictedPaused = true;
            this.predictionUntilGameTime = gameTime + PREDICTION_GRACE_TICKS;
            this.displayPlaying = false;
            this.lastGameTime = gameTime;
        }

        private void clearPrediction() {
            this.predicting = false;
            this.predictedPaused = false;
            this.predictedIndex = -1;
            this.predictedInfo = null;
        }
    }

    private final class Control implements MusicPlaybackControl {
        private final Source source;
        private ItemStack inner = ItemStack.EMPTY;
        private int slot = -1;

        private Control(Source source) {
            this.source = source;
        }

        private void update(ItemStack inner, int slot) {
            this.inner = inner == null ? ItemStack.EMPTY : inner.copy();
            this.slot = slot;
        }

        @Override
        public void pause() {
            long gameTime = gameTime();
            this.source.beginPausedPrediction(gameTime);
            this.send(MusicPlayerActionPacket.Action.STOP, 0, null);
        }

        @Override
        public void play() {
            long gameTime = gameTime();
            this.predictCurrent(gameTime);
            this.send(MusicPlayerActionPacket.Action.PLAY, 0, this.mode());
        }

        @Override
        public void previous() {
            if (!this.inner.is(NetMusicList.MUSIC_LIST_ITEM.get())) {
                return;
            }
            List<ItemMusicCD.SongInfo> list = NetMusicListItem.getSongInfoList(this.inner);
            if (list.size() <= 1) {
                return;
            }
            int current = this.currentPlaylistIndex(list);
            int target = (current - 1 + list.size()) % list.size();
            this.source.startPrediction(list.get(target), this.inner, true, target, gameTime());
            this.send(MusicPlayerActionPacket.Action.SELECT_INDEX, target, this.mode());
        }

        @Override
        public void next() {
            long gameTime = gameTime();
            if (this.inner.is(NetMusicList.MUSIC_LIST_ITEM.get())) {
                List<ItemMusicCD.SongInfo> list = NetMusicListItem.getSongInfoList(this.inner);
                if (!list.isEmpty()) {
                    PlayMode mode = NetMusicListItem.getPlayMode(this.inner);
                    int current = this.currentPlaylistIndex(list);
                    int target = switch (mode) {
                        case SEQUENTIAL -> (current + 1) % list.size();
                        case LOOP -> current;
                        case RANDOM -> -1;
                    };
                    if (target >= 0) {
                        this.source.startPrediction(list.get(target), this.inner, true, target, gameTime);
                    }
                }
            } else {
                ItemMusicCD.SongInfo info = ItemMusicCD.getSongInfo(this.inner);
                if (info != null) {
                    // 单张唱片：服务端 NEXT 会从头重播当前这一首。
                    this.source.startPrediction(info, this.inner, true, -1, gameTime);
                }
            }
            this.send(MusicPlayerActionPacket.Action.NEXT, 0, this.mode());
        }

        private void predictCurrent(long gameTime) {
            if (this.inner.is(NetMusicList.MUSIC_LIST_ITEM.get())) {
                List<ItemMusicCD.SongInfo> list = NetMusicListItem.getSongInfoList(this.inner);
                if (!list.isEmpty()) {
                    int index = this.currentPlaylistIndex(list);
                    this.source.startPrediction(list.get(index), this.inner, true, index, gameTime);
                    return;
                }
            }
            ItemMusicCD.SongInfo info = ItemMusicCD.getSongInfo(this.inner);
            if (info != null) {
                this.source.startPrediction(info, this.inner, true, -1, gameTime);
            }
        }

        private int currentPlaylistIndex(List<ItemMusicCD.SongInfo> list) {
            int index;
            if (this.source.predicting && this.source.predictedIndex >= 0) {
                index = this.source.predictedIndex;
            } else {
                Integer stored = NetMusicListItem.getSongIndex(this.inner);
                index = stored == null ? 0 : stored;
            }
            return Math.floorMod(index, list.size());
        }

        private PlayMode mode() {
            if (this.inner.is(NetMusicList.MUSIC_LIST_ITEM.get())) {
                return NetMusicListItem.getPlayMode(this.inner);
            }
            return PlayMode.LOOP;
        }

        private void send(MusicPlayerActionPacket.Action action, int index, PlayMode mode) {
            Minecraft minecraft = Minecraft.getInstance();
            Player player = minecraft.player;
            if (player == null || minecraft.getConnection() == null) {
                return;
            }
            FoundPlayer found = findPlayerItem(player, this.source.ringerId);
            int packetSlot = found != null ? found.slot : this.slot;
            if (packetSlot < 0) {
                return;
            }
            PacketDistributor.sendToServer(new MusicPlayerActionPacket(action, packetSlot, index,
                    mode == null ? PlayMode.LOOP : mode, null));
        }

        private long gameTime() {
            Level level = Minecraft.getInstance().level;
            return level == null ? 0L : level.getGameTime();
        }
    }
}
