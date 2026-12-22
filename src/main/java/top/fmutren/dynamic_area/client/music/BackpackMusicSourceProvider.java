package top.fmutren.dynamic_area.client.music;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.NetworkRegistry;
import net.p3pp3rf1y.sophisticatedbackpacks.backpack.BackpackItemClient;
import net.p3pp3rf1y.sophisticatedbackpacks.backpack.wrapper.BackpackWrapper;
import net.p3pp3rf1y.sophisticatedbackpacks.backpack.wrapper.IBackpackWrapper;
import net.p3pp3rf1y.sophisticatedbackpacks.client.gui.IBackpackScreen;
import net.p3pp3rf1y.sophisticatedbackpacks.util.PlayerInventoryProvider;
import net.p3pp3rf1y.sophisticatedcore.common.gui.StorageContainerMenuBase;
import net.p3pp3rf1y.sophisticatedcore.common.gui.UpgradeContainerBase;
import net.p3pp3rf1y.sophisticatedcore.upgrades.IUpgradeWrapper;
import net.p3pp3rf1y.sophisticatedcore.upgrades.jukebox.DiscHandlerRegistry;
import net.p3pp3rf1y.sophisticatedcore.upgrades.jukebox.JukeboxUpgradeContainer;
import net.p3pp3rf1y.sophisticatedcore.upgrades.jukebox.JukeboxUpgradeWrapper;
import net.p3pp3rf1y.sophisticatedcore.upgrades.jukebox.RepeatMode;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import top.fmutren.dynamic_area.DynamicArea;
import top.fmutren.dynamic_area.network.BackpackMusicActionPayload;

/**
 * 追踪玩家身上精妙背包里的唱片机升级。每座背包的每个唱片机升级使用独立岛 ID，
 * 因此同时播放的多张唱片会各自排队上岛，而不是按同一个 ID 合并。
 * <p>
 * 精妙背包在客户端只缓存背包内容副本。本模组在服务端也安装时，通过可选操作包让服务端执行
 * 真正的暂停/上一首/下一首并回传最新内容；服务端没有该通道时不进行本地预测切歌，只显示同步到
 * 的真实状态（打开同一座背包界面时可尝试使用它自己的按钮接口）。客户端在缺少内容时以及打开/
 * 关闭精妙背包界面时会通过精妙背包自己的客户端请求同步真实内容。
 */
@OnlyIn(Dist.CLIENT)
public final class BackpackMusicSourceProvider implements MusicSourceProvider {
    private static final Logger LOGGER = LoggerFactory.getLogger("DynamicArea/BackpackMusic");
    private final Map<ResourceLocation, Source> sources = new LinkedHashMap<>();
    /** 上一次看到的 upgradeInventory 标签对象；服务端回传内容后该对象会整体替换。 */
    private final Map<UUID, Object> lastUpgradeInventory = new HashMap<>();
    private final Set<UUID> seenBackpacks = new HashSet<>();
    /** 已经主动请求过初始背包内容的 UUID，避免每 tick 重复请求。 */
    private final Set<UUID> initialSyncRequested = new HashSet<>();
    private Screen lastScreen;
    private boolean wasBackpackScreen;

    @Override
    public void tick(Minecraft minecraft, long nowMs) {
        Player player = minecraft.player;
        Level level = minecraft.level;
        if (player == null || level == null) {
            this.lastScreen = null;
            this.wasBackpackScreen = false;
            this.sources.clear();
            this.lastUpgradeInventory.clear();
            this.seenBackpacks.clear();
            this.initialSyncRequested.clear();
            return;
        }

        Screen screen = minecraft.screen;
        boolean backpackScreen = screen instanceof IBackpackScreen;
        boolean openSync = backpackScreen && (!this.wasBackpackScreen || screen != this.lastScreen);
        boolean closeSync = !backpackScreen && this.wasBackpackScreen;
        this.wasBackpackScreen = backpackScreen;
        this.lastScreen = screen;

        final boolean syncNow = openSync;
        final boolean syncOnClose = closeSync;
        this.seenBackpacks.clear();
        PlayerInventoryProvider.get().runOnBackpacks(player, (backpack, handlerName, identifier, slot) -> {
            try {
                IBackpackWrapper wrapper = BackpackWrapper.fromStack(backpack);
                Optional<UUID> contentsUuid = wrapper.getContentsUuid();
                if (contentsUuid.isEmpty()) {
                    return false;
                }
                UUID uuid = contentsUuid.get();
                this.seenBackpacks.add(uuid);
                Object upgradeInventory = wrapper.getBackpackContents()
                        .map(contents -> contents.get("upgradeInventory")).orElse(null);
                boolean known = this.lastUpgradeInventory.containsKey(uuid);
                Object previousUpgradeInventory = this.lastUpgradeInventory.put(uuid, upgradeInventory);
                if (known && previousUpgradeInventory != upgradeInventory) {
                    // 服务端回传了新的背包内容：重建升级包装器并丢弃本地预测，按权威内容刷新。
                    wrapper.onContentsNbtUpdated();
                    for (Source source : this.sources.values()) {
                        if (source.contentsUuid.equals(uuid)) {
                            source.clearPrediction();
                        }
                    }
                }
                boolean missingUpgradeContents = wrapper.getBackpackContents()
                        .map(contents -> !contents.contains("upgradeInventory")).orElse(true);
                // 精妙背包自己的客户端请求包：客户端还没有内容副本时先主动同步一次，
                // 打开/关闭背包界面时再同步。这样服务端没有本模组时也能显示真实播放状态。
                if (syncNow || syncOnClose || (missingUpgradeContents && this.initialSyncRequested.add(uuid))) {
                    BackpackItemClient.sendContentsRequest(backpack, uuid);
                }
                for (Map.Entry<Integer, IUpgradeWrapper> entry : wrapper.getUpgradeHandler().getSlotWrappers().entrySet()) {
                    if (!(entry.getValue() instanceof JukeboxUpgradeWrapper jukebox)) {
                        continue;
                    }
                    ResourceLocation id = sourceId(uuid, entry.getKey());
                    Source source = this.sources.get(id);
                    if (source == null && !jukebox.isPlaying()) {
                        continue;
                    }
                    if (source == null) {
                        source = new Source(id, uuid, entry.getKey());
                        this.sources.put(id, source);
                    }
                    source.seen = true;
                    if (syncNow) {
                        source.clearPrediction();
                    }
                    source.tick(jukebox, level, nowMs);
                }
            } catch (RuntimeException e) {
                LOGGER.error("扫描精妙背包唱片机时发生异常", e);
            }
            return false;
        });

        // 背包/升级已经不在玩家身上：不保留暂停宽限，立即离岛。
        this.sources.entrySet().removeIf(entry -> {
            boolean found = entry.getValue().seen;
            if (!found) {
                MusicIslandRegistry.remove(entry.getKey());
            }
            entry.getValue().seen = false;
            return !found;
        });
        this.lastUpgradeInventory.keySet().removeIf(uuid -> !this.seenBackpacks.contains(uuid));
        this.initialSyncRequested.removeIf(uuid -> !this.seenBackpacks.contains(uuid));
    }

    @Override
    public void reset() {
        this.sources.clear();
        this.lastUpgradeInventory.clear();
        this.seenBackpacks.clear();
        this.initialSyncRequested.clear();
        this.lastScreen = null;
        this.wasBackpackScreen = false;
    }

    private static ResourceLocation sourceId(UUID contentsUuid, int upgradeSlot) {
        return DynamicArea.id("music/backpacks/" + contentsUuid + "/" + upgradeSlot);
    }

    private static MusicDiscMetadata resolveDisc(ItemStack disc, Level level) {
        MusicDiscMetadata meta = MusicMetadataRegistry.resolve(disc, level);
        if (meta == null) {
            meta = new MusicDiscMetadata(disc.getHoverName().getString(), "", null, false, disc, 0L);
        }
        long total = meta.totalTicks();
        if (total <= 0L) {
            total = DiscHandlerRegistry.getMusicLengthInTicks(disc, level).orElse(0);
            if (total > 0L) {
                meta = new MusicDiscMetadata(meta.title(), meta.artist(), meta.cover(), meta.netMusic(),
                        meta.disc(), total, meta.songId());
            }
        }
        return meta;
    }

    private static int countDiscs(JukeboxUpgradeWrapper jukebox) {
        int count = 0;
        for (int i = 0; i < jukebox.getDiscInventory().getSlots(); i++) {
            if (!jukebox.getDiscInventory().getStackInSlot(i).isEmpty()) {
                count++;
            }
        }
        return count;
    }

    /**
     * @param wrap 为 true 时在当前唱片之后找不到就绕回最前面的唱片（重复全部/循环）
     * @return 下一张唱片的槽位；没有则返回 null
     */
    private static Integer findNextSlot(JukeboxUpgradeWrapper jukebox, int currentSlot, boolean wrap) {
        int slots = jukebox.getDiscInventory().getSlots();
        if (slots <= 0) {
            return null;
        }
        int start = Math.max(-1, currentSlot);
        for (int i = start + 1; i < slots; i++) {
            if (!jukebox.getDiscInventory().getStackInSlot(i).isEmpty()) {
                return i;
            }
        }
        if (wrap) {
            int end = Math.min(slots, Math.max(0, start));
            for (int i = 0; i < end; i++) {
                if (!jukebox.getDiscInventory().getStackInSlot(i).isEmpty()) {
                    return i;
                }
            }
        }
        return null;
    }

    private record RealState(ItemStack disc, int activeSlot, boolean playing, long finishTime) {
        private RealState {
            disc = disc == null ? ItemStack.EMPTY : disc.copy();
        }

        private boolean differs(RealState other) {
            return other == null || this.activeSlot != other.activeSlot || this.playing != other.playing
                    || this.finishTime != other.finishTime
                    || !ItemStack.isSameItemSameComponents(this.disc, other.disc);
        }
    }

    private final class Source {
        private final ResourceLocation id;
        private final UUID contentsUuid;
        private final int upgradeSlot;
        private final MusicPlaybackControl control = new MusicPlaybackControl() {
            @Override
            public void pause() {
                if (!Source.this.hasRealActionPath()) {
                    return;
                }
                Source.this.predictPause();
                Source.this.sendAction(BackpackMusicActionPayload.Action.STOP);
            }

            @Override
            public void play() {
                if (!Source.this.hasRealActionPath()) {
                    return;
                }
                Source.this.predictPlay();
                Source.this.sendAction(BackpackMusicActionPayload.Action.PLAY);
            }

            @Override
            public void previous() {
                if (!Source.this.hasRealActionPath()) {
                    return;
                }
                Source.this.predictPrevious(Minecraft.getInstance().level);
                Source.this.sendAction(BackpackMusicActionPayload.Action.PREVIOUS);
            }

            @Override
            public void next() {
                if (!Source.this.hasRealActionPath()) {
                    return;
                }
                Source.this.predictNext(Minecraft.getInstance().level);
                Source.this.sendAction(BackpackMusicActionPayload.Action.NEXT);
            }
        };
        private final Deque<Integer> history = new ArrayDeque<>();
        private MusicDiscMetadata metadata = MusicDiscMetadata.empty();
        private long totalTicks;
        private long elapsedTicks;
        private boolean displayPlaying;
        private boolean seen;
        private long lastGameTime = -1L;
        private JukeboxUpgradeWrapper jukebox;
        private RealState lastReal;
        /** 已经处理过自动结束的 finishTime，避免同一个已过期的结束时间反复触发切歌/暂停。 */
        private long handledFinishTime = -1L;

        // 客户端预测状态
        private boolean predicting;
        private int predictedSlot = -1;
        private MusicDiscMetadata predictedMetadata;
        private boolean predictedPaused;

        private Source(ResourceLocation id, UUID contentsUuid, int upgradeSlot) {
            this.id = id;
            this.contentsUuid = contentsUuid;
            this.upgradeSlot = upgradeSlot;
        }

        private void tick(JukeboxUpgradeWrapper jukebox, Level level, long nowMs) {
            this.jukebox = jukebox;
            long gameTime = level.getGameTime();
            long delta = this.lastGameTime >= 0L ? Math.max(0L, gameTime - this.lastGameTime) : 0L;
            this.lastGameTime = gameTime;

            RealState real = new RealState(jukebox.getDisc(), jukebox.getDiscSlotActive(),
                    jukebox.isPlaying(), jukebox.getDiscFinishTime());
            if (this.predicting && real.differs(this.lastReal)) {
                // 客户端收到服务端新的背包内容（打开界面或其他同步）时，放弃预测按真实状态刷新。
                this.clearPrediction();
            }
            this.lastReal = real;

            if (this.predicting) {
                this.refreshPredictedMetadata(jukebox, level);
                if (this.displayPlaying) {
                    this.elapsedTicks += delta;
                    if (this.totalTicks > 0L && this.elapsedTicks >= this.totalTicks) {
                        this.handlePredictedEnd(jukebox, level);
                    }
                }
            } else if (real.playing() && !real.disc().isEmpty()) {
                this.followReal(jukebox, real, level, delta);
            } else {
                if (!real.disc().isEmpty()) {
                    this.metadata = resolveDisc(real.disc(), level);
                    this.totalTicks = this.metadata.totalTicks();
                }
                this.displayPlaying = false;
            }

            this.trimHistory(jukebox.getDiscInventory().getSlots());
            boolean canPrevious = !this.history.isEmpty();
            boolean canNext = countDiscs(jukebox) > 1;
            this.publish(canPrevious, canNext, nowMs);
        }

        private void followReal(JukeboxUpgradeWrapper jukebox, RealState real, Level level, long delta) {
            MusicDiscMetadata resolved = resolveDisc(real.disc(), level);
            boolean sameSong = !this.metadata.disc().isEmpty()
                    && ItemStack.isSameItemSameComponents(this.metadata.disc(), real.disc());
            this.metadata = resolved;
            this.totalTicks = resolved.totalTicks();
            if (!sameSong || this.totalTicks <= 0L) {
                this.elapsedTicks = 0L;
            }
            this.displayPlaying = true;
            long gameTime = level.getGameTime();
            if (this.totalTicks > 0L && real.finishTime() > 0L) {
                long remaining = real.finishTime() - gameTime;
                this.elapsedTicks = Math.max(0L, Math.min(this.totalTicks, this.totalTicks - remaining));
                if (gameTime >= real.finishTime() && this.handledFinishTime != real.finishTime()) {
                    this.handledFinishTime = real.finishTime();
                    this.autoAdvance(jukebox, level, real.activeSlot(), this.metadata, jukebox.getRepeatMode());
                }
            } else if (this.totalTicks > 0L) {
                this.elapsedTicks = Math.min(this.totalTicks, this.elapsedTicks + delta);
                if (this.elapsedTicks >= this.totalTicks) {
                    this.autoAdvance(jukebox, level, real.activeSlot(), this.metadata, jukebox.getRepeatMode());
                }
            }
        }

        /** 歌曲自然结束（真实结束时间已到或预测时间走完）后的预测切歌。 */
        private void autoAdvance(JukeboxUpgradeWrapper jukebox, Level level, int fromSlot,
                                 MusicDiscMetadata currentMetadata, RepeatMode repeatMode) {
            if (repeatMode == RepeatMode.ONE || (repeatMode == RepeatMode.ALL && countDiscs(jukebox) <= 1)) {
                this.startPrediction(fromSlot, currentMetadata, true);
                return;
            }
            Integer nextSlot = findNextSlot(jukebox, fromSlot, repeatMode == RepeatMode.ALL);
            if (nextSlot == null) {
                // RepeatMode.NO 且后面已经没有唱片：按结束暂停处理，稍后自动离岛。
                this.startPrediction(fromSlot, currentMetadata, false);
                this.elapsedTicks = this.totalTicks;
                return;
            }
            this.pushHistory(fromSlot, jukebox.getDiscInventory().getSlots());
            this.startPrediction(nextSlot,
                    resolveDisc(jukebox.getDiscInventory().getStackInSlot(nextSlot), level), true);
        }

        private void handlePredictedEnd(JukeboxUpgradeWrapper jukebox, Level level) {
            RepeatMode repeat = jukebox.getRepeatMode();
            int fromSlot = this.predictedSlot;
            if (repeat == RepeatMode.ONE || (repeat == RepeatMode.ALL && countDiscs(jukebox) <= 1)) {
                this.elapsedTicks = 0L;
                return;
            }
            Integer nextSlot = findNextSlot(jukebox, fromSlot, repeat == RepeatMode.ALL);
            if (nextSlot != null) {
                this.pushHistory(fromSlot, jukebox.getDiscInventory().getSlots());
                this.startPrediction(nextSlot,
                        resolveDisc(jukebox.getDiscInventory().getStackInSlot(nextSlot), level), true);
            } else {
                this.displayPlaying = false;
                this.predictedPaused = true;
                this.elapsedTicks = this.totalTicks;
            }
        }

        private void refreshPredictedMetadata(JukeboxUpgradeWrapper jukebox, Level level) {
            if (this.predictedSlot < 0 || this.predictedSlot >= jukebox.getDiscInventory().getSlots()) {
                return;
            }
            ItemStack disc = jukebox.getDiscInventory().getStackInSlot(this.predictedSlot);
            if (disc.isEmpty()) {
                return;
            }
            MusicDiscMetadata resolved = resolveDisc(disc, level);
            this.predictedMetadata = resolved;
            this.metadata = resolved;
            long total = resolved.totalTicks();
            if (total > 0L) {
                this.totalTicks = total;
            }
        }

        private void startPrediction(int slot, MusicDiscMetadata meta, boolean playing) {
            this.predicting = true;
            this.predictedSlot = slot;
            this.predictedMetadata = meta;
            this.predictedPaused = !playing;
            this.metadata = meta;
            this.totalTicks = meta.totalTicks();
            this.elapsedTicks = 0L;
            this.displayPlaying = playing;
            this.lastGameTime = -1L;
        }

        private void clearPrediction() {
            this.predicting = false;
            this.predictedSlot = -1;
            this.predictedMetadata = null;
            this.predictedPaused = false;
        }

        /**
         * 是否存在能真正把操作交给服务端的路径。没有时不启动本地预测，避免界面显示成
         * 已经切歌但实际音乐没有变化。
         */
        private boolean hasRealActionPath() {
            Minecraft minecraft = Minecraft.getInstance();
            if (findOpenJukeboxContainer(minecraft) != null) {
                return true;
            }
            return minecraft.getConnection() != null
                    && NetworkRegistry.hasChannel(minecraft.getConnection(), BackpackMusicActionPayload.TYPE.id());
        }

        /**
         * 优先使用当前打开的精妙背包自己的按钮接口；否则在服务端有本模组通道时发包执行。
         */
        private void sendAction(BackpackMusicActionPayload.Action action) {
            Minecraft minecraft = Minecraft.getInstance();
            JukeboxUpgradeContainer openJukebox = findOpenJukeboxContainer(minecraft);
            if (openJukebox != null) {
                applyContainerAction(openJukebox, action);
                return;
            }
            if (minecraft.getConnection() == null
                    || !NetworkRegistry.hasChannel(minecraft.getConnection(), BackpackMusicActionPayload.TYPE.id())) {
                return;
            }
            PacketDistributor.sendToServer(
                    new BackpackMusicActionPayload(this.contentsUuid, this.upgradeSlot, action));
        }

        /**
         * 服务端没有本模组通道时，如果玩家正打开着同一座精妙背包，可以走精妙背包自己的
         * JukeboxUpgradeContainer 按钮接口。该接口依赖当前打开的背包菜单，关着背包时不可用。
         */
        @Nullable
        private JukeboxUpgradeContainer findOpenJukeboxContainer(Minecraft minecraft) {
            Player player = minecraft.player;
            if (player == null || !(player.containerMenu instanceof StorageContainerMenuBase<?> menu)) {
                return null;
            }
            if (!(menu.getStorageWrapper() instanceof IBackpackWrapper backpack)
                    || backpack.getContentsUuid().filter(this.contentsUuid::equals).isEmpty()) {
                return null;
            }
            UpgradeContainerBase<?, ?> container = menu.getUpgradeContainers().get(this.upgradeSlot);
            return container instanceof JukeboxUpgradeContainer jukebox ? jukebox : null;
        }

        private void applyContainerAction(JukeboxUpgradeContainer jukebox, BackpackMusicActionPayload.Action action) {
            switch (action) {
                case STOP -> jukebox.stop();
                case PLAY -> jukebox.play();
                case PREVIOUS -> jukebox.previous();
                case NEXT -> jukebox.next();
            }
        }

        private int displaySlot() {
            if (this.predicting && this.predictedSlot >= 0) {
                return this.predictedSlot;
            }
            return this.lastReal == null ? -1 : this.lastReal.activeSlot();
        }

        private void predictPause() {
            if (!this.displayPlaying || this.jukebox == null) {
                return;
            }
            long elapsed = this.elapsedTicks;
            int slot = this.displaySlot();
            MusicDiscMetadata meta = this.metadata;
            this.startPrediction(slot, meta, false);
            this.elapsedTicks = Math.min(this.totalTicks, elapsed);
        }

        private void predictPlay() {
            if (this.displayPlaying || this.jukebox == null) {
                return;
            }
            int slot = this.displaySlot();
            MusicDiscMetadata meta = this.metadata;
            if (slot < 0 && meta.disc().isEmpty()) {
                return;
            }
            long elapsed = this.elapsedTicks;
            this.startPrediction(slot, meta, true);
            this.elapsedTicks = this.totalTicks > 0L && elapsed >= this.totalTicks ? 0L : elapsed;
        }

        private void predictNext(Level level) {
            if (level == null || this.jukebox == null || countDiscs(this.jukebox) <= 1) {
                return;
            }
            Integer nextSlot = findNextSlot(this.jukebox, this.displaySlot(), true);
            if (nextSlot == null || nextSlot == this.displaySlot()) {
                return;
            }
            this.pushHistory(this.displaySlot(), this.jukebox.getDiscInventory().getSlots());
            this.startPrediction(nextSlot,
                    resolveDisc(this.jukebox.getDiscInventory().getStackInSlot(nextSlot), level), true);
        }

        private void predictPrevious(Level level) {
            if (level == null || this.jukebox == null) {
                return;
            }
            int slots = this.jukebox.getDiscInventory().getSlots();
            int previous = -1;
            while (!this.history.isEmpty()) {
                int candidate = this.history.pollLast();
                if (candidate >= 0 && candidate < slots
                        && !this.jukebox.getDiscInventory().getStackInSlot(candidate).isEmpty()) {
                    previous = candidate;
                    break;
                }
            }
            if (previous < 0) {
                return;
            }
            this.startPrediction(previous,
                    resolveDisc(this.jukebox.getDiscInventory().getStackInSlot(previous), level), true);
        }

        private void pushHistory(int slot, int slots) {
            if (slot < 0) {
                return;
            }
            this.history.addLast(slot);
            this.trimHistory(slots);
        }

        private void trimHistory(int slots) {
            int max = Math.max(1, slots);
            while (this.history.size() > max) {
                this.history.pollFirst();
            }
        }

        private void publish(boolean canPrevious, boolean canNext, long nowMs) {
            long now = nowMs;
            if (this.displayPlaying) {
                MusicIslandRegistry.update(this.id, this.metadata, this.elapsedTicks, true, canPrevious,
                        canNext, this.control, now);
            } else if (MusicIslandRegistry.contains(this.id)) {
                // 暂停满 10 秒后注册表返回 false 并移除岛；之后不再重复上岛，直到恢复播放或重新同步。
                MusicIslandRegistry.update(this.id, this.metadata, this.elapsedTicks, false, canPrevious,
                        canNext, this.control, now);
            }
        }
    }
}
