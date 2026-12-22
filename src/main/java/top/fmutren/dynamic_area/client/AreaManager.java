package top.fmutren.dynamic_area.client;

import com.mojang.logging.LogUtils;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.function.LongSupplier;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import top.fmutren.dynamic_area.Config;
import top.fmutren.dynamic_area.api.AreaContent;
import top.fmutren.dynamic_area.api.AreaDraw;
import top.fmutren.dynamic_area.api.AreaIcon;
import top.fmutren.dynamic_area.api.AreaMeasureContext;
import top.fmutren.dynamic_area.api.AreaSize;
import top.fmutren.dynamic_area.api.DynamicAreaApi;
import top.fmutren.dynamic_area.api.InteractiveAreaContent;
import top.fmutren.dynamic_area.api.ProgressRingAnimation;

/**
 * 灵动领域状态机与渲染器：
 * 维护一个从左（最新）到右（较旧）排列的队列，当前选中的队列项作为主岛显示，
 * 主岛右侧的第一个队列项显示为子岛。队列两侧各允许一个空位，空位时主岛隐藏；
 * 每个队列项拥有独立创建时间与过期时间，按自身时间正常消失。
 */
@OnlyIn(Dist.CLIENT)
public final class AreaManager implements DynamicAreaApi.Backend {
    public static final AreaManager INSTANCE = new AreaManager();
    private static final Logger LOGGER = LogUtils.getLogger();
    /** 独立侧边队列（Presentation.SIDE_QUEUE）的圆形直径，与药水岛缩略高度一致。 */
    private static final float SIDE_QUEUE_DIAMETER = 30.0F;
    private static final float SIZE_SMOOTH_TAU_MS = 85.0F;
    /** 独立药水队列横向位置的平滑时间常数；主岛出现/消失时只做水平平移，避免斜向跳动。 */
    private static final float SIDE_QUEUE_SMOOTH_TAU_MS = 85.0F;
    private static final float SUB_ISLAND_GAP = 5.0F;
    private static final long SUB_ISLAND_INTRO_MS = 200L;
    /** 转场中被替换的旧子岛：在 0.2 秒内按曲线缩放淡出到没有。 */
    private static final long SUB_ISLAND_EXIT_MS = 200L;
    /** 同 ID 岛内内容切换：旧内容淡出、新内容淡入，不重复伸缩岛。 */
    private static final long CONTENT_FADE_MS = 300L;
    /** 内容可选边框的厚度（本地坐标）。 */
    private static final float BORDER_THICKNESS = 2.0F;
    /**
     * 主岛的 Z 抬升。物品模型自身会使用 z=150，主岛整体高于 150，
     * 才能保证主岛背景和内容真正压在子岛/旧岛里的方块预览之上；
     * 同时小于 NeoForge 相邻 GUI 层的 200 间隔，避免侵入下一层。
     */
    private static final float MAIN_Z_OFFSET = 160.0F;
    private static final float MAIN_ICON_INSET = 10.0F;
    private static final float COMPACT_ICON_SIZE = 16.0F;
    private static final float COMPACT_REFERENCE_HEIGHT = 30.0F;
    private static final int NO_EMPTY_SLOT = Integer.MIN_VALUE;
    /** 第三方内容回调异常日志限频：同一内容+回调每 10 秒最多记录一条。 */
    private static final long CONTENT_ERROR_LOG_INTERVAL_MS = 10_000L;
    /** 异常日志限频表的 key 上限，避免第三方内容异常导致内存无界增长。 */
    private static final int MAX_CONTENT_ERROR_LOG_KEYS = 128;
    /** 内容 id 本身异常时的兜底标识。 */
    private static final ResourceLocation UNKNOWN_CONTENT_ID =
            ResourceLocation.fromNamespaceAndPath("dynamic_area", "unknown");
    private static final int CALLBACK_ID = 0;
    private static final int CALLBACK_MEASURE = 1;
    private static final int CALLBACK_RENDER = 2;
    private static final int CALLBACK_TICK = 3;
    private static final int CALLBACK_ON_SHOW = 4;
    private static final int CALLBACK_ON_HIDE = 5;
    private static final int CALLBACK_CAN_EXPAND = 6;
    private static final int CALLBACK_BORDER_COLOR = 7;
    private static final int CALLBACK_PROGRESS_RING_COLOR = 8;
    private static final int CALLBACK_PROGRESS_RING_PERCENT = 9;
    private static final int CALLBACK_DISPLAY_DURATION = 10;
    private static final int CALLBACK_SUB_ISLAND_ICON = 11;
    private static final int CALLBACK_SUB_ISLAND_ACCENT = 12;
    private static final int CALLBACK_SUB_ISLAND_PROGRESS_RING_COLOR = 13;
    private static final int CALLBACK_SUB_ISLAND_PROGRESS_RING_PERCENT = 14;
    private static final int CALLBACK_SUB_ISLAND_PROGRESS_RING_ANIMATED = 15;
    private static final int CALLBACK_PROGRESS_RING_ANIMATION = 16;
    private static final int CALLBACK_PRESENTATION = 17;
    private static final int CALLBACK_COUNT = 18;

    private final List<AreaEntry> entries = new ArrayList<>();
    /** “始终显示药水岛”开启时的独立药水队列：不占用主岛/子岛队列，始终绘制在普通岛区域右侧。 */
    private final List<AreaEntry> sideEntries = new ArrayList<>();
    /** 独立药水队列横向位置平滑状态（相对屏幕中心的逻辑坐标）。 */
    private boolean sideQueueXInitialised;
    private float sideQueueX;
    private long sideQueueLastRenderMs;
    /**
     * 当前动画（收起或转场）进行中时新上岛的内容先暂存在这里。
     * 等当前动画结束后再取出并正常上岛，避免把正在移动/展开的岛瞬间重置。
     */
    private final Deque<AreaContent> pendingShows = new ArrayDeque<>();
    private int selected = -1;
    /** 主岛是否锁定；锁定时新内容只进入左侧队列，不改变当前主岛。 */
    private boolean mainLocked;
    /** 上次手动切换或锁定时记录的主岛 ID；未手动切换时不会更新。 */
    @Nullable
    private ResourceLocation lockedMainId;
    @Nullable
    private Transition transition;
    private final List<FadingSubIsland> fadingSubIslands = new ArrayList<>();
    /** 最近一次右侧子岛变化的时间；用于让最右端的新子岛淡入。 */
    private long subIslandRevealStartMs = -1L;

    private boolean exiting;
    private long appearStartMs;
    private long exitStartMs;
    private int exitEmptySlot = NO_EMPTY_SLOT;
    /** 0 = 居中收起；-1 = 顺着 ← 向左消失；1 = 顺着 → 向右消失。 */
    private int exitDirection;
    /** 目标在收起途中回来时，用当前宽度平滑恢复，避免突然弹出或重新播放上岛动画。 */
    private boolean exitRecovering;
    private long exitRecoverStartMs;
    private float exitRecoverFrom;
    /** 新的收起从当前恢复宽度开始时使用的起始宽度系数。 */
    private float exitStartFactor = 1.0F;

    private boolean expanded;
    private long openStartMs;
    private float openFrom;
    private float openTo;

    private boolean sizesInitialised;
    private float compactWidth;
    private float compactHeight;
    private float expandedWidth;
    private float expandedHeight;
    private long lastRenderMs = -1L;
    private AreaEntry lastClickMain;
    private float lastClickLeft;
    private float lastClickTop;
    private float lastClickWidth;
    private float lastClickHeight;
    private float lastClickScale = 1.0F;
    private float lastClickOpen;

    /** 最近一帧独立药水队列的屏幕区域，用于手势命中测试。 */
    private boolean lastSideQueueVisible;
    private float lastSideQueueLeft;
    private float lastSideQueueTop;
    private float lastSideQueueRight;
    private float lastSideQueueBottom;

    /** 在其他界面上方按下灵动领域后的指针手势状态。 */
    private boolean pointerGestureActive;
    @Nullable
    private Screen pointerGestureScreen;
    private double pointerGestureStartX;
    private double pointerGestureStartY;
    private boolean pointerGestureOnMain;
    private int pointerGestureSubSlot;
    private boolean pointerGestureSwallowOnly;
    private static final double POINTER_SWIPE_THRESHOLD = 12.0D;

    /** 最近一帧主岛在屏幕上的几何，用于把鼠标坐标换算到内容本地坐标。 */
    @Nullable
    /** 第三方内容回调异常日志限频表：内容实例 -> 各回调上次记录时间。 */
    private final Map<AreaContent, long[]> contentErrorLogTimes = new IdentityHashMap<>();
    private boolean subIslandIconErrorLogged;

    /** 同 ID 岛内轮播时的旧内容与淡出进度；岛的形状保持不动，仅内容交叉淡入淡出。 */
    @Nullable
    private AreaContent mainFadeOutContent;
    private long mainFadeOutAgeMs;
    private long mainFadeStartMs;

    private final Canvas canvas = new Canvas();

    private AreaManager() {
    }

    private LongSupplier clock = Util::getMillis;

    /** 仅用于测试注入确定性时钟，生产环境使用 {@link Util#getMillis()}。 */
    void setClock(@Nullable LongSupplier clock) {
        this.clock = clock == null ? Util::getMillis : clock;
    }

    void resetClock() {
        this.clock = Util::getMillis;
    }

    private long now() {
        return this.clock.getAsLong();
    }

    @Nullable
    private AreaEntry mainEntry() {
        if (this.selected < 0 || this.selected >= this.entries.size()) {
            return null;
        }
        return this.entries.get(this.selected);
    }

    /** 主岛右侧当前实际可显示的子岛数量（受配置与队列长度限制）。 */
    private int visibleSubIslandCount() {
        if (this.selected < 0 || this.selected >= this.entries.size()) {
            return 0;
        }
        int configured = Math.max(0, Math.min(Config.values().subIslandCount, Config.MAX_VISIBLE_SUB_ISLANDS));
        return Math.min(configured, this.entries.size() - this.selected - 1);
    }

    /** 当前主岛右侧应显示的子岛内容快照（转场和渲染使用）。 */
    private List<AreaEntry> visibleSubIslands() {
        int count = this.visibleSubIslandCount();
        if (count <= 0) {
            return List.of();
        }
        List<AreaEntry> subIslands = new ArrayList<>(count);
        for (int i = 1; i <= count; i++) {
            subIslands.add(this.entries.get(this.selected + i));
        }
        return subIslands;
    }

    // ------------------------------------------------------------------
    // DynamicAreaApi.Backend
    // ------------------------------------------------------------------

    @Override
    public boolean isOnClientThread() {
        return Minecraft.getInstance().isSameThread();
    }

    @Override
    public void execute(Runnable task) {
        Minecraft.getInstance().execute(task);
    }

    @Override
    public void show(AreaContent content) {
        if (content == null || !Config.values().enabled) {
            return;
        }
        long now = now();
        if (this.shouldUseSideQueue(content)) {
            this.showSideQueue(content, now);
            return;
        }
        ResourceLocation incomingId = this.safeId(content);
        if (this.exiting) {
            this.pendingShows.addLast(content);
            return;
        }
        if (this.transition != null) {
            if (this.shouldProtectCurrentMain(incomingId)) {
                // 锁定期间新内容先排队，不打断当前转场，也不改变当前主岛。
                this.pendingShows.addLast(content);
                return;
            }
            // 子岛正在向左延伸成主岛时，新主岛直接接着当前画面组成下一次转场；
            // 其余转场仍然排队，避免打断已有动画。
            if (this.pendingShows.isEmpty() && this.canComposePromotion()
                    && this.findEntryById(incomingId) == null) {
                this.composeShowDuringPromotion(content, now);
            } else {
                this.pendingShows.addLast(content);
            }
            return;
        }
        if (!this.pendingShows.isEmpty()) {
            this.pendingShows.addLast(content);
            return;
        }
        this.showNow(content, now);
    }

    @Override
    public boolean replace(AreaContent content) {
        if (content == null || !Config.values().enabled) {
            return false;
        }
        ResourceLocation id = this.safeId(content);
        if (this.shouldUseSideQueue(content)) {
            AreaEntry side = this.findSideEntryById(id);
            if (side != null) {
                side.content = content;
                side.expiresAtMs = this.expiresAt(content, now());
                side.sideRemovingSinceMs = -1L;
                return true;
            }
        }
        AreaEntry existing = this.findEntryById(id);
        if (existing != null) {
            if (existing == this.mainEntry() && this.exiting) {
                // 退出中的主岛即将被删除；此时替换内容会让新内容“上岛即消失”。
                // 调用方应先等待收起结束，或直接调用 remove(id) 后重新 show。
                return false;
            }
            this.replaceEntryContent(existing, content, now());
            return true;
        }
        return this.replacePending(id, content);
    }

    /**
     * 用新内容原地替换一座已有岛的当前内容，不进入内部 FIFO；主岛替换时处理展开状态与内容回调。
     * 该岛已有的内部 FIFO 队列保持不变，之后仍会按原顺序接续。
     */
    private void replaceEntryContent(AreaEntry entry, AreaContent content, long now) {
        AreaContent old = entry.content;
        entry.content = content;
        entry.createdAtMs = now;
        entry.expiresAtMs = this.expiresAt(content, now);
        if (this.mainEntry() != entry) {
            // 子岛/隐藏岛的内容并未处于“当前主岛内容”生命周期，不调用 onHide/onShow。
            return;
        }
        if (this.expanded && !this.safeCanExpand(content)) {
            // 新内容不支持展开时收回展开状态，避免停留在无法继续展开的详情界面。
            float current = this.computeOpen(now);
            this.expanded = false;
            this.openFrom = current;
            this.openTo = 0.0F;
            this.openStartMs = now;
        }
        if (old != content) {
            this.notifyHide(old);
            this.notifyShow(content);
        }
    }

    /**
     * 用新内容原地替换仍待上岛的同 ID 内容；这些内容尚未调用过 onShow，因此不触发内容回调。
     * 同 ID 的多条待上岛内容会合并为一条替换内容，保持队列中原来的先后位置。
     */
    private boolean replacePending(ResourceLocation id, AreaContent content) {
        if (this.pendingShows.isEmpty()) {
            return false;
        }
        ArrayDeque<AreaContent> updated = new ArrayDeque<>(this.pendingShows.size());
        boolean replaced = false;
        for (AreaContent pending : this.pendingShows) {
            if (this.safeId(pending).equals(id)) {
                if (!replaced) {
                    updated.addLast(content);
                    replaced = true;
                }
                // 同 ID 的其他待上岛项合并进这一次替换，避免之后再次接续旧内容。
            } else {
                updated.addLast(pending);
            }
        }
        if (!replaced) {
            return false;
        }
        this.pendingShows.clear();
        this.pendingShows.addAll(updated);
        return true;
    }

    /** 子岛接替主岛的转场进行中时，是否可以直接衔接新主岛。 */
    private boolean canComposePromotion() {
        Transition tr = this.transition;
        return tr != null && tr.towardRight && !tr.oldMainDrawn && tr.oldMain != null
                && this.mainEntry() != null;
    }

    /**
     * 子岛接替主岛的转场进行中又来了新主岛：
     * 不把当前子岛强行钉成主岛，而是记录它和当前子岛此刻的位置/尺寸，
     * 让新主岛从左侧进入，同时当前子岛从当前位置平滑回到子岛槽位。
     */
    private void composeShowDuringPromotion(AreaContent content, long now) {
        Transition promotion = this.transition;
        AreaEntry oldMain = this.mainEntry();
        if (promotion == null || promotion.oldMain == null || oldMain == null) {
            this.pendingShows.addLast(content);
            return;
        }

        Font font = Minecraft.getInstance().font;
        AreaSize promotedSize = this.measureCompact(promotion.oldMain, font, now);
        AreaSize currentSize = this.measureCompact(oldMain, font, now);
        float promotedOldW = Math.max(1.0F, promotedSize.width());
        float promotedOldH = Math.max(1.0F, promotedSize.height());
        float currentW = Math.max(1.0F, currentSize.width());
        float currentH = Math.max(1.0F, currentSize.height());
        float targetRaw = AreaDraw.clamp((now - promotion.startMs)
                / (float) Math.max(1L, promotion.durationMs), 0.0F, 1.0F);
        float targetT = AreaDraw.easeInOutCubic(targetRaw);
        float dotD = promotedOldH;

        OldMainStart oldMainStart = new OldMainStart(
                AreaDraw.lerp(promotedOldW / 2.0F + SUB_ISLAND_GAP + dotD / 2.0F, 0.0F, targetT),
                AreaDraw.lerp(dotD / 2.0F, currentH / 2.0F, targetT),
                AreaDraw.lerp(dotD, currentW, targetT),
                AreaDraw.lerp(dotD, currentH, targetT),
                subIslandIconShift(dotD) * (1.0F - targetT));

        List<AreaEntry> currentSubIslands = this.visibleSubIslands();
        List<SubIslandStart> subIslandStarts = new ArrayList<>(currentSubIslands.size());
        for (int i = 0; i < currentSubIslands.size(); i++) {
            AreaEntry entry = currentSubIslands.get(i);
            SubIslandStart start = null;
            int promotionOldIndex = i + 1;
            if (promotionOldIndex < promotion.oldSubIslands.size()
                    && promotion.oldSubIslands.get(promotionOldIndex) == entry) {
                float oldX = subIslandSlotCenterX(promotionOldIndex, promotedOldW, promotedOldH);
                float newX = subIslandSlotCenterX(i, currentW, currentH);
                start = new SubIslandStart(
                        AreaDraw.lerp(oldX, newX, targetT),
                        AreaDraw.lerp(promotedOldH / 2.0F, currentH / 2.0F, targetT),
                        AreaDraw.lerp(promotedOldH, currentH, targetT),
                        1.0F);
            } else {
                // 该子岛本身是上一段转场中新露出的，仍在淡入/缩放。
                start = new SubIslandStart(
                        subIslandSlotCenterX(i, currentW, currentH),
                        currentH / 2.0F,
                        currentH * (0.75F + 0.25F * targetT),
                        targetT);
            }
            subIslandStarts.add(start);
        }

        // 丢弃这段主岛接替转场，但保留刚刚计算出的当前画面作为新转场的起点。
        this.transition = null;
        this.showNow(content, now, oldMainStart, subIslandStarts);
    }

    /** 显示内容的外层逻辑；调用时不应存在进行中的收起/转场，也不应有待处理的排队内容。 */
    private void showNow(AreaContent content, long now) {
        this.showNow(content, now, null, null);
    }

    private void showNow(AreaContent content, long now, @Nullable OldMainStart oldMainStart,
                         @Nullable List<SubIslandStart> oldSubIslandStarts) {
        AreaEntry existing = this.findEntryById(this.safeId(content));
        if (existing != null) {
            // 同 ID 不占用外层队列位置，排在该岛自己的内部队列末尾
            existing.queued.add(content);
            return;
        }

        AreaEntry entry = this.createEntry(content, now);
        boolean hadEntries = !this.entries.isEmpty();
        AreaEntry oldMain = this.mainEntry();
        int oldSelected = this.selected;
        List<AreaEntry> oldSubIslands = this.visibleSubIslands();

        if (this.shouldProtectCurrentMain(entry.id)) {
            // 锁定主岛：新内容从队列左侧进入，但当前主岛、子岛布局和选中项都不变。
            this.entries.add(0, entry);
            this.selected = oldSelected + 1;
            return;
        }

        // 先让旧主岛内容结束显示，再把选中项指向新主岛，最后才调用新内容 onShow，
        // 这样 onShow 中通过 DynamicAreaApi.setProgress 设置的进度环会绑定到新主岛。
        if (oldMain != null) {
            this.notifyHide(oldMain.content);
        }
        this.entries.add(0, entry);
        this.selected = 0;
        this.exiting = false;
        this.exitRecovering = false;
        this.exitEmptySlot = NO_EMPTY_SLOT;
        this.expanded = false;
        this.sizesInitialised = false;
        this.lastRenderMs = -1L;

        this.notifyShow(entry.content);

        if (!hadEntries) {
            this.transition = null;
            this.appearStartMs = now;
            this.openStartMs = now;
            this.openFrom = 0.0F;
            this.openTo = 0.0F;
            this.subIslandRevealStartMs = -1L;
        } else {
            // 新内容从左侧入队成为主岛。插入后旧主岛位于子岛槽 oldSelected，
            // 只要该槽位可见，就让它从主岛位置平滑移动到对应子岛槽位；
            // 不在可见范围内时再按离场处理，避免旧主岛同时以淡出和淡入两种方式出现。
            int oldMainSubIslandSlot = -1;
            if (oldMain != null && oldSelected >= 0 && oldSelected < this.visibleSubIslandCount()) {
                oldMainSubIslandSlot = oldSelected;
            }
            this.startTransition(false, oldMain, oldSubIslands, now, oldMainSubIslandSlot, true,
                    oldMainStart, oldSubIslandStarts);
        }
    }

    /** 声明为侧边队列的内容进入独立右侧队列，不占用主岛/子岛队列。 */
    private boolean shouldUseSideQueue(AreaContent content) {
        return this.isSideQueueContent(content);
    }

    private boolean isSideQueueContent(AreaContent content) {
        return this.safePresentation(content) == AreaContent.Presentation.SIDE_QUEUE;
    }

    @Nullable
    private AreaEntry findSideEntryById(ResourceLocation id) {
        for (AreaEntry entry : this.sideEntries) {
            if (entry.id.equals(id)) {
                return entry;
            }
        }
        return null;
    }

    /** 添加或刷新独立侧边队列中的条目；不参与主岛/子岛队列转场。 */
    private void showSideQueue(AreaContent content, long now) {
        ResourceLocation id = this.safeId(content);
        AreaEntry existing = this.findSideEntryById(id);
        if (existing != null) {
            existing.content = content;
            existing.expiresAtMs = this.expiresAt(content, now);
            if (existing.sideRemovingSinceMs >= 0L) {
                existing.sideRemovingSinceMs = -1L;
                existing.createdAtMs = now;
            }
            return;
        }
        this.sideEntries.add(this.createEntry(content, now));
    }

    /** 维护独立侧边队列：呈现方式变化时迁移条目，并清理已结束离场动画的条目。 */
    private void updateSideQueue(long now) {
        this.syncSideQueueMode(now);
        if (this.sideEntries.isEmpty()) {
            return;
        }
        long exitDuration = Math.max(1L, Config.scaledDuration(Config.values().exitDurationMs));
        Iterator<AreaEntry> iterator = this.sideEntries.iterator();
        while (iterator.hasNext()) {
            AreaEntry entry = iterator.next();
            if (entry.sideRemovingSinceMs >= 0L) {
                if (now - entry.sideRemovingSinceMs >= exitDuration) {
                    iterator.remove();
                }
            } else if (entry.isExpired(now)) {
                entry.sideRemovingSinceMs = now;
            }
        }
    }

    private void syncSideQueueMode(long now) {
        boolean moveToMain = false;
        for (AreaEntry entry : this.sideEntries) {
            if (!this.isSideQueueContent(entry.content)) {
                moveToMain = true;
                break;
            }
        }
        if (moveToMain) {
            this.moveSideQueueToMain(now);
        }
        boolean moveToSide = false;
        for (AreaEntry entry : this.entries) {
            if (this.isSideQueueContent(entry.content)) {
                moveToSide = true;
                break;
            }
        }
        if (!moveToSide) {
            for (AreaContent pending : this.pendingShows) {
                if (this.isSideQueueContent(pending)) {
                    moveToSide = true;
                    break;
                }
            }
        }
        if (moveToSide) {
            this.moveToSideQueue(now);
        }
    }

    /** 把普通队列与待上岛队列里声明为侧边呈现的内容移到独立队列。 */
    private void moveToSideQueue(long now) {
        if (this.transition != null) {
            this.finishTransition(now);
        }
        if (this.exiting) {
            this.finishExit(now);
            if (this.transition != null) {
                this.finishTransition(now);
            }
        }
        AreaEntry oldMain = this.mainEntry();
        boolean mainRemoved = false;
        List<AreaEntry> moved = new ArrayList<>();
        for (int i = this.entries.size() - 1; i >= 0; i--) {
            AreaEntry entry = this.entries.get(i);
            if (!this.isSideQueueContent(entry.content)) {
                continue;
            }
            this.entries.remove(i);
            moved.add(entry);
            if (i < this.selected) {
                this.selected--;
            } else if (i == this.selected) {
                mainRemoved = true;
            }
        }
        if (this.selected > this.entries.size()) {
            this.selected = this.entries.size();
        }
        moved.sort((a, b) -> Long.compare(a.createdAtMs, b.createdAtMs));
        for (AreaEntry entry : moved) {
            entry.sideRemovingSinceMs = -1L;
            this.sideEntries.add(entry);
        }
        if (!this.pendingShows.isEmpty()) {
            Iterator<AreaContent> iterator = this.pendingShows.iterator();
            while (iterator.hasNext()) {
                AreaContent pending = iterator.next();
                if (this.isSideQueueContent(pending)) {
                    iterator.remove();
                    this.sideEntries.add(this.createEntry(pending, now));
                }
            }
        }
        if (mainRemoved) {
            if (oldMain != null) {
                this.notifyHide(oldMain.content);
            }
            AreaEntry newMain = this.mainEntry();
            if (newMain != null) {
                this.notifyShow(newMain.content);
            }
            this.expanded = false;
            this.exitRecovering = false;
            this.openFrom = 0.0F;
            this.openTo = 0.0F;
            this.openStartMs = now;
            this.sizesInitialised = false;
            this.lastRenderMs = -1L;
            this.subIslandRevealStartMs = this.visibleSubIslandCount() > 0
                    ? now - SUB_ISLAND_INTRO_MS : -1L;
        }
    }

    /** 把不再声明侧边呈现的条目插回普通队列前部，离场中的条目直接丢弃。 */
    private void moveSideQueueToMain(long now) {
        if (this.transition != null) {
            this.finishTransition(now);
        }
        if (this.exiting) {
            this.finishExit(now);
            if (this.transition != null) {
                this.finishTransition(now);
            }
        }
        if (this.sideEntries.isEmpty()) {
            return;
        }
        List<AreaEntry> active = new ArrayList<>();
        for (AreaEntry entry : this.sideEntries) {
            if (entry.sideRemovingSinceMs < 0L) {
                active.add(entry);
            }
        }
        this.sideEntries.clear();
        if (active.isEmpty()) {
            return;
        }
        active.sort((a, b) -> Long.compare(b.createdAtMs, a.createdAtMs));
        List<AreaEntry> toInsert = new ArrayList<>();
        for (AreaEntry entry : active) {
            if (this.findEntryById(entry.id) == null) {
                entry.sideRemovingSinceMs = -1L;
                toInsert.add(entry);
            }
        }
        if (toInsert.isEmpty()) {
            return;
        }
        AreaEntry oldMain = this.mainEntry();
        this.entries.addAll(0, toInsert);
        this.selected = 0;
        this.exiting = false;
        this.exitRecovering = false;
        this.exitEmptySlot = NO_EMPTY_SLOT;
        this.exitDirection = 0;
        this.transition = null;
        this.expanded = false;
        this.openFrom = 0.0F;
        this.openTo = 0.0F;
        this.openStartMs = now;
        this.sizesInitialised = false;
        this.lastRenderMs = -1L;
        this.subIslandRevealStartMs = this.visibleSubIslandCount() > 0
                ? now - SUB_ISLAND_INTRO_MS : -1L;
        this.appearStartMs = now - Config.scaledDuration(Config.values().enterDurationMs);
        AreaEntry newMain = this.mainEntry();
        if (oldMain != null && oldMain != newMain) {
            this.notifyHide(oldMain.content);
        }
        if (newMain != null && newMain != oldMain) {
            this.notifyShow(newMain.content);
        }
    }

    /** 当前动画结束后，从排队内容中取出一个开始显示。 */
    private void drainPendingShow(long now) {
        if (!Config.values().enabled || this.exiting || this.transition != null || this.pendingShows.isEmpty()) {
            return;
        }
        this.showNow(this.pendingShows.pollFirst(), now);
    }

    /** 子岛接替主岛的转场中，如果已经有排队的新主岛，直接衔接当前画面。 */
    private void tryComposePendingShow(long now) {
        if (!Config.values().enabled || !this.canComposePromotion() || this.pendingShows.isEmpty()) {
            return;
        }
        AreaContent pending = this.pendingShows.peekFirst();
        if (pending == null || this.findEntryById(this.safeId(pending)) != null) {
            return;
        }
        if (this.shouldProtectCurrentMain(this.safeId(pending))) {
            // 锁定主岛期间，排队的新岛不能在转场衔接时被提前拉成主岛。
            return;
        }
        this.pendingShows.pollFirst();
        this.composeShowDuringPromotion(pending, now);
    }

    @Override
    public void hide() {
        if (this.mainEntry() != null && !this.exiting) {
            this.startExit(now(), false);
        }
    }

    /**
     * 公共 API {@code DynamicAreaApi.cancelRemove(id)} 的客户端实现：目标在收起途中重新出现时，
     * 取消当前主岛的居中收起并从当前宽度平滑恢复。方向性滑出动画不中断，避免位置跳变。
     */
    @Override
    public boolean cancelRemove(ResourceLocation id) {
        if (id == null || !this.exiting || this.exitDirection != 0) {
            return false;
        }
        AreaEntry main = this.mainEntry();
        if (main == null || !main.id.equals(id)) {
            return false;
        }
        long now = now();
        float duration = (float) Math.max(1L, Config.scaledDuration(Config.values().exitDurationMs));
        float raw = AreaDraw.clamp((now - this.exitStartMs) / duration, 0.0F, 1.0F);
        float exit = AreaDraw.easeInCubic(raw);
        float currentFactor = AreaDraw.lerp(this.exitStartFactor, 0.0F, exit);
        this.exiting = false;
        this.exitEmptySlot = NO_EMPTY_SLOT;
        this.exitDirection = 0;
        this.exitRecovering = true;
        this.exitRecoverStartMs = now;
        this.exitRecoverFrom = AreaDraw.clamp(currentFactor, 0.0F, 1.0F);
        return true;
    }

    @Override
    public void clear() {
        AreaEntry main = this.mainEntry();
        this.entries.clear();
        this.sideEntries.clear();
        this.pendingShows.clear();
        this.contentErrorLogTimes.clear();
        this.selected = -1;
        this.mainLocked = false;
        this.lockedMainId = null;
        this.transition = null;
        this.fadingSubIslands.clear();
        this.mainFadeOutContent = null;
        this.sideQueueXInitialised = false;
        this.subIslandRevealStartMs = -1L;
        this.exiting = false;
        this.exitRecovering = false;
        this.exitEmptySlot = NO_EMPTY_SLOT;
        this.exitDirection = 0;
        this.expanded = false;
        this.sizesInitialised = false;
        this.lastRenderMs = -1L;
        this.lastClickMain = null;
        this.lastSideQueueVisible = false;
        this.pointerGestureActive = false;
        this.pointerGestureScreen = null;
        this.openFrom = 0.0F;
        this.openTo = 0.0F;
        this.openStartMs = now();
        if (main != null) {
            this.notifyHide(main.content);
        }
    }

    @Override
    public boolean isShowing() {
        return this.mainEntry() != null;
    }

    /** 指定 ID 是否存在于外层队列或待上岛队列中；语义与 {@link #containsArea(ResourceLocation)} 一致。 */
    @Override
    public boolean isShowing(ResourceLocation id) {
        return this.containsArea(id);
    }

    @Override
    public boolean isMain(ResourceLocation id) {
        if (id == null) {
            return false;
        }
        AreaEntry main = this.mainEntry();
        return main != null && main.id.equals(id);
    }

    @Override
    @Nullable
    public ResourceLocation currentMainId() {
        AreaEntry main = this.mainEntry();
        return main == null ? null : main.id;
    }

    @Override
    public boolean isMainLocked() {
        return this.mainLocked;
    }

    /**
     * 内部使用：内容仍在队列中且尚未过期（或位于内部排队/待上岛队列），用于通知拦截器合并同一类解锁。
     * 仅供本模组内部使用，不属于公共 API。
     */
    boolean isPending(AreaContent content) {
        if (content == null) {
            return false;
        }
        long now = now();
        for (AreaEntry entry : this.entries) {
            if (entry.content == content && !entry.isExpired(now)) {
                return true;
            }
            if (entry.queued.contains(content)) {
                return true;
            }
        }
        return this.pendingShows.contains(content);
    }

    /** 当前队列中是否存在指定 ID 的岛，或该内容正在等待上岛（用于药水、Jade 等会动态更新的内容）。 */
    private boolean containsArea(ResourceLocation id) {
        if (this.findEntryById(id) != null || this.findSideEntryById(id) != null) {
            return true;
        }
        for (AreaContent pending : this.pendingShows) {
            if (this.safeId(pending).equals(id)) {
                return true;
            }
        }
        return false;
    }

    /** 公共 API {@code DynamicAreaApi.remove(id)} 的客户端实现，语义同 {@link #removeAreaById(ResourceLocation)}。 */
    @Override
    public boolean remove(ResourceLocation id) {
        return this.removeAreaById(id);
    }

    /**
     * 按 ID 移除一座岛。主岛播放收起动画后移除；子岛播放淡出；隐藏项直接移除。
     * 转场或收起进行中时返回 false，由调用方下一 tick 重试。
     */
    private boolean removeAreaById(ResourceLocation id) {
        if (id == null) {
            return false;
        }
        AreaEntry side = this.findSideEntryById(id);
        if (side != null) {
            if (side.sideRemovingSinceMs < 0L) {
                side.sideRemovingSinceMs = now();
            }
            return true;
        }
        boolean removedPending = this.removePendingById(id);
        if (this.transition != null || this.exiting) {
            // 还在动画中：待上岛内容可以直接取消；已在队列中的岛要等动画结束再移除。
            return removedPending && this.findEntryById(id) == null;
        }
        int index = -1;
        for (int i = 0; i < this.entries.size(); i++) {
            if (this.entries.get(i).id.equals(id)) {
                index = i;
                break;
            }
        }
        if (index < 0) {
            return removedPending;
        }
        long now = now();
        if (index == this.selected) {
            this.startExit(now, false);
            return true;
        }
        if (index > this.selected && index <= this.selected + this.visibleSubIslandCount()) {
            AreaEntry subIsland = this.entries.get(index);
            int slot = index - this.selected - 1;
            this.entries.remove(index);
            this.addFadingSubIsland(subIsland, slot, now);
            return true;
        }
        this.entries.remove(index);
        if (index < this.selected) {
            this.selected--;
        }
        return true;
    }

    /**
     * 公共 API {@code DynamicAreaApi.removeImmediately(id)} 的客户端实现：
     * 立即移除指定岛，不播放收起或淡出动画。若目标岛正在被转场/收起引用，会先结束相关动画；
     * 仅存在于待上岛队列的目标会直接取消，不会影响其他正在进行的动画。
     */
    @Override
    public boolean removeImmediately(ResourceLocation id) {
        if (id == null) {
            return false;
        }
        AreaEntry side = this.findSideEntryById(id);
        if (side != null) {
            this.sideEntries.remove(side);
            return true;
        }
        boolean removedPending = this.removePendingById(id);
        AreaEntry target = this.findEntryById(id);
        if (target == null) {
            if (removedPending) {
                return true;
            }
            // 目标已经不在外层队列，但仍可能作为旧主岛/旧子岛保留在转场快照中；
            // 此时结束该转场即可把它从画面移除。
            if (this.transitionContainsId(id)) {
                this.finishTransition(now());
                return true;
            }
            return false;
        }

        long now = now();
        boolean targetWasMain = target == this.mainEntry();
        if (this.transitionReferences(target)) {
            this.finishTransition(now);
        }
        if (this.exiting && targetWasMain) {
            // 先正常收完主岛退场，才能安全移除当前主岛；若因此启动了子岛接替转场，也一并收尾。
            this.finishExit(now);
            if (this.transition != null) {
                this.finishTransition(now);
            }
        }

        int index = -1;
        for (int i = 0; i < this.entries.size(); i++) {
            if (this.entries.get(i).id.equals(id)) {
                index = i;
                break;
            }
        }
        if (index < 0) {
            return true;
        }
        AreaEntry removed = this.entries.remove(index);
        boolean wasMain = index == this.selected;
        if (index < this.selected) {
            this.selected--;
        }
        if (wasMain) {
            this.expanded = false;
            this.exitRecovering = false;
            this.mainFadeOutContent = null;
            this.openFrom = 0.0F;
            this.openTo = 0.0F;
            this.openStartMs = now;
            this.notifyHide(removed.content);
            AreaEntry next = this.mainEntry();
            if (next != null) {
                // 主岛被直接移除时，后面的子岛立刻接替为主岛。这里不重新播放入场动画、
                // 也不重置尺寸平滑状态：否则新主岛会从宽度 0 重新展开，其余子岛会在
                // 同一帧被压缩到看不见，表现为整体闪烁一下。
                this.subIslandRevealStartMs = this.visibleSubIslandCount() > 0 ? now - SUB_ISLAND_INTRO_MS : -1L;
                this.notifyShow(next.content);
            } else {
                this.subIslandRevealStartMs = -1L;
            }
        }
        return true;
    }

    /** 当前转场快照中是否仍引用指定 ID 的旧主岛或旧子岛。 */
    private boolean transitionContainsId(ResourceLocation id) {
        Transition tr = this.transition;
        if (tr == null) {
            return false;
        }
        if (tr.oldMain != null && tr.oldMain.id.equals(id)) {
            return true;
        }
        for (AreaEntry old : tr.oldSubIslands) {
            if (old.id.equals(id)) {
                return true;
            }
        }
        return false;
    }

    /** 当前转场是否正在绘制或引用这座岛。 */
    private boolean transitionReferences(AreaEntry entry) {
        Transition tr = this.transition;
        if (tr == null) {
            return false;
        }
        return tr.oldMain == entry
                || tr.oldSubIslands.contains(entry)
                || this.mainEntry() == entry
                || this.visibleSubIslands().contains(entry);
    }

    /** 记录一个正在淡出的子岛。调用时应已经从队列中移除了对应的岛。 */
    private void addFadingSubIsland(AreaEntry subIsland, int slot, long now) {
        long age = subIsland.ageMs(now);
        AreaIcon icon = this.subIslandIconOf(subIsland.content, age);
        int accent = this.subIslandAccentOf(subIsland.content);
        this.fadingSubIslands.add(new FadingSubIsland(icon, accent, now, Math.max(0, slot)));
        this.subIslandRevealStartMs = this.visibleSubIslandCount() > 0 ? now : -1L;
    }

    @Override
    public boolean isExpanded() {
        AreaEntry main = this.mainEntry();
        return main != null && !this.exiting && this.transition == null
                && this.expanded && this.safeCanExpand(main.content);
    }

    /** 当前详细界面是否正在由内容自己处理方向键（音乐岛详细界面）。 */
    boolean isExpandedInteractive() {
        AreaEntry main = this.mainEntry();
        return main != null && this.isExpanded() && main.content instanceof InteractiveAreaContent;
    }

    @Override
    public boolean setExpanded(boolean expanded) {
        long now = now();
        AreaEntry main = this.mainEntry();
        if (main == null || this.exiting || this.transition != null || !this.safeCanExpand(main.content)) {
            return false;
        }
        if (this.expanded == expanded) {
            return true;
        }
        float current = this.computeOpen(now);
        this.expanded = expanded;
        this.openFrom = current;
        this.openTo = expanded ? 1.0F : 0.0F;
        this.openStartMs = now;
        return true;
    }

    @Override
    public boolean toggleExpanded() {
        AreaEntry main = this.mainEntry();
        if (main == null || this.exiting || this.transition != null || !this.safeCanExpand(main.content)) {
            return false;
        }
        return this.setExpanded(!this.expanded);
    }

    @Override
    public int reload() {
        return AreaDefinitions.reload(Minecraft.getInstance().getResourceManager());
    }

    @Override
    public void setProgress(int color, float percent) {
        AreaEntry main = this.mainEntry();
        if (main != null) {
            this.applyApiProgress(main, color, percent);
        }
    }

    @Override
    public void clearProgress() {
        AreaEntry main = this.mainEntry();
        if (main != null) {
            this.clearApiProgress(main);
        }
    }

    @Override
    public void setProgress(ResourceLocation id, int color, float percent) {
        AreaEntry entry = this.findAnyEntryById(id);
        if (entry != null) {
            this.applyApiProgress(entry, color, percent);
        }
    }

    @Override
    public void clearProgress(ResourceLocation id) {
        AreaEntry entry = this.findAnyEntryById(id);
        if (entry != null) {
            this.clearApiProgress(entry);
        }
    }

    @Nullable
    private AreaEntry findAnyEntryById(ResourceLocation id) {
        if (id == null) {
            return null;
        }
        AreaEntry entry = this.findEntryById(id);
        return entry != null ? entry : this.findSideEntryById(id);
    }

    private void applyApiProgress(AreaEntry entry, int color, float percent) {
        // 允许直接传 0xRRGGBB；没有 alpha 时按不透明处理
        entry.apiRingColor = (color >>> 24) == 0 ? (color | 0xFF000000) : color;
        entry.apiRingPercent = AreaDraw.clamp(percent, 0.0F, 100.0F);
        entry.apiRingVisible = true;
    }

    private void clearApiProgress(AreaEntry entry) {
        entry.apiRingVisible = false;
        entry.apiRingPercent = 0.0F;
        entry.apiRingColor = 0xFFFFFFFF;
    }

    // ------------------------------------------------------------------
    // 队列导航（selection 范围：-1（左空位） .. entries.size()（右空位））
    // ------------------------------------------------------------------

    /**
     * 切换主岛锁定。锁定时新上岛只进入左侧队列，不改变当前主岛；手动切换会覆盖记录的主岛 ID，
     * 记录 ID 的岛重新上岛时自动切回该岛。
     */
    boolean toggleMainLock() {
        if (!Config.values().enabled) {
            return false;
        }
        if (this.mainLocked) {
            this.mainLocked = false;
            this.lockedMainId = null;
            return true;
        }
        if (this.exiting || this.transition != null) {
            return false;
        }
        AreaEntry main = this.mainEntry();
        if (main == null) {
            return false;
        }
        this.mainLocked = true;
        this.lockedMainId = main.id;
        return true;
    }

    /** 手动切换主岛后，锁定的主岛 ID 跟随新的主岛。 */
    private void recordManualMainSelection(@Nullable AreaEntry main) {
        if (this.mainLocked && main != null) {
            this.lockedMainId = main.id;
        }
    }

    /** 新内容是否应在锁定期间保持当前主岛不变（记录 ID 的岛重新上岛时除外）。 */
    private boolean shouldProtectCurrentMain(ResourceLocation incomingId) {
        return this.mainLocked && this.lockedMainId != null
                && !this.lockedMainId.equals(incomingId)
                && this.mainEntry() != null;
    }

    /**
     * 按下 ←：主岛向左收缩消失，右侧子岛向左延伸成为新主岛，右侧若还有下一个内容则渐入缩放成新子岛。
     * 已在右空位继续按 ← 无反应；从左侧空位按 ← 返回主岛。
     */
    boolean navigateLeft() {
        long now = now();
        if (!Config.values().enabled || this.exiting || this.transition != null || this.entries.isEmpty()) {
            return false;
        }
        if (this.selected == this.entries.size()) {
            return false;
        }
        AreaEntry main = this.mainEntry();
        if (main != null && this.isExpanded() && main.content instanceof InteractiveAreaContent interactive
                && interactive.onAreaNavigation(true)) {
            return true;
        }
        if (main != null && (this.expanded || this.computeOpen(now) > 0.001F)) {
            return false;
        }
        if (this.selected == -1) {
            AreaEntry newMain = this.entries.get(0);
            this.selected = 0;
            this.notifyShow(newMain.content);
            this.recordManualMainSelection(newMain);
            this.startTransition(true, null, List.of(), now, -1);
            return true;
        }
        if (this.selected + 1 >= this.entries.size()) {
            // 右侧已是空位：主岛直接播放消失动画并停在右空位；没有新的主岛 ID 可记录。
            this.startBoundaryExit(now, true);
            return true;
        }
        List<AreaEntry> oldSubIslands = this.visibleSubIslands();
        AreaEntry newMain = this.entries.get(this.selected + 1);
        this.notifyHide(main.content);
        this.selected++;
        this.notifyShow(newMain.content);
        this.recordManualMainSelection(newMain);
        this.startTransition(true, main, oldSubIslands, now, -1);
        return true;
    }

    /**
     * 按下 →：主岛右移变成子岛，主岛左侧的队列入队项从左侧向右延伸成为新主岛，
     * 原来的右侧子岛缩放渐出消失。已在左空位继续按 → 无反应；从右侧空位按 → 返回主岛。
     */
    boolean navigateRight() {
        long now = now();
        if (!Config.values().enabled || this.exiting || this.transition != null || this.entries.isEmpty()) {
            return false;
        }
        if (this.selected == -1) {
            return false;
        }
        AreaEntry main = this.mainEntry();
        if (main != null && this.isExpanded() && main.content instanceof InteractiveAreaContent interactive
                && interactive.onAreaNavigation(false)) {
            return true;
        }
        if (main != null && (this.expanded || this.computeOpen(now) > 0.001F)) {
            return false;
        }
        if (this.selected == this.entries.size()) {
            int index = this.entries.size() - 1;
            AreaEntry newMain = this.entries.get(index);
            this.selected = index;
            this.notifyShow(newMain.content);
            this.recordManualMainSelection(newMain);
            this.startTransition(false, null, List.of(), now, -1);
            return true;
        }
        if (this.selected - 1 < 0) {
            // 左侧已是空位：主岛直接播放消失动画并停在左空位；没有新的主岛 ID 可记录。
            this.startBoundaryExit(now, false);
            return true;
        }
        List<AreaEntry> oldSubIslands = this.visibleSubIslands();
        AreaEntry newMain = this.entries.get(this.selected - 1);
        this.notifyHide(main.content);
        this.selected--;
        this.notifyShow(newMain.content);
        this.recordManualMainSelection(newMain);
        this.startTransition(false, main, oldSubIslands, now, Config.values().subIslandCount > 0 ? 0 : -1);
        return true;
    }

    /**
     * 点击主岛右侧的某座子岛，将其直接切换为主岛。
     *
     * @param slotOffset 子岛槽位（1 为紧邻主岛的第一座子岛）
     */
    boolean selectSubIsland(int slotOffset) {
        long now = now();
        if (!Config.values().enabled || this.exiting || this.transition != null || this.entries.isEmpty()) {
            return false;
        }
        if (this.selected < 0 || this.selected >= this.entries.size()) {
            return false;
        }
        if (slotOffset < 1 || slotOffset > this.visibleSubIslandCount()) {
            return false;
        }
        if (this.expanded || this.computeOpen(now) > 0.001F) {
            return false;
        }
        AreaEntry main = this.mainEntry();
        if (main == null) {
            return false;
        }
        int targetIndex = this.selected + slotOffset;
        if (targetIndex >= this.entries.size()) {
            return false;
        }
        List<AreaEntry> oldSubIslands = this.visibleSubIslands();
        AreaEntry newMain = this.entries.get(targetIndex);
        this.notifyHide(main.content);
        this.selected = targetIndex;
        this.notifyShow(newMain.content);
        this.recordManualMainSelection(newMain);
        this.startTransition(true, main, oldSubIslands, now, -1, true, null, null, slotOffset);
        return true;
    }

    /**
     * 处理主岛详细界面的左键点击。只有鼠标位置位于当前主岛且内容实现了内部交互接口时才会消费。
     * 全局显示开启时，非暂停类界面（如背包、箱子、聊天）上方显示的灵动领域也可以点击。
     */
    boolean handleMouseClick() {
        Minecraft minecraft = Minecraft.getInstance();
        if (!Config.values().enabled || minecraft.options.hideGui) {
            return false;
        }
        if (Config.values().hideInDebug && minecraft.getDebugOverlay().showDebugScreen()) {
            return false;
        }
        if (minecraft.screen != null) {
            if (!Config.values().globalAreaDisplay || minecraft.screen.isPauseScreen()) {
                return false;
            }
        }
        AreaEntry main = this.mainEntry();
        if (main == null || this.lastClickMain != main || !this.isExpanded()) {
            return false;
        }
        if (!(main.content instanceof InteractiveAreaContent interactive) || this.lastClickScale <= 0.0F) {
            return false;
        }
        double screenWidth = minecraft.getWindow().getScreenWidth();
        double screenHeight = minecraft.getWindow().getScreenHeight();
        if (screenWidth <= 0.0D || screenHeight <= 0.0D) {
            return false;
        }
        double mouseX = minecraft.mouseHandler.xpos() * minecraft.getWindow().getGuiScaledWidth() / screenWidth;
        double mouseY = minecraft.mouseHandler.ypos() * minecraft.getWindow().getGuiScaledHeight() / screenHeight;
        double localX = (mouseX - this.lastClickLeft) / this.lastClickScale;
        double localY = (mouseY - this.lastClickTop) / this.lastClickScale;
        return interactive.onAreaClick(localX, localY, this.lastClickOpen, this.lastClickWidth, this.lastClickHeight);
    }

    /** 其他界面上方按下鼠标左键：命中主岛/子岛/独立药水队列时开始跟踪点击或滑动。 */
    boolean handleScreenPointerPress() {
        Minecraft minecraft = Minecraft.getInstance();
        if (!Config.values().enabled || minecraft.options.hideGui) {
            return false;
        }
        if (Config.values().hideInDebug && minecraft.getDebugOverlay().showDebugScreen()) {
            return false;
        }
        Screen screen = minecraft.screen;
        if (screen == null || !Config.values().globalAreaDisplay || screen.isPauseScreen()) {
            return false;
        }
        double mouseX = mouseGuiX(minecraft);
        double mouseY = mouseGuiY(minecraft);

        // 详细界面中的内容按钮优先响应（音乐岛上一首/暂停/下一首）。
        if (this.handleMouseClick()) {
            this.pointerGestureActive = true;
            this.pointerGestureScreen = screen;
            this.pointerGestureOnMain = false;
            this.pointerGestureSubSlot = 0;
            this.pointerGestureSwallowOnly = true;
            return true;
        }
        this.pointerGestureActive = false;
        this.pointerGestureScreen = null;
        this.pointerGestureSwallowOnly = false;

        int subSlot = this.subIslandAt(mouseX, mouseY);
        boolean onMain = this.isPointInMain(mouseX, mouseY);
        boolean inHud = onMain || subSlot > 0 || this.isPointInSideQueue(mouseX, mouseY);
        if (!inHud) {
            if (this.isExpanded()) {
                this.setExpanded(false);
            }
            return false;
        }
        this.pointerGestureActive = true;
        this.pointerGestureScreen = screen;
        this.pointerGestureStartX = mouseX;
        this.pointerGestureStartY = mouseY;
        this.pointerGestureOnMain = onMain;
        this.pointerGestureSubSlot = subSlot;
        this.pointerGestureSwallowOnly = false;
        return true;
    }

    /** 其他界面上方松开鼠标左键：根据位移判断滑动切换，否则按点击位置展开主岛或切换子岛。 */
    boolean handleScreenPointerRelease() {
        if (!this.pointerGestureActive) {
            return false;
        }
        Screen gestureScreen = this.pointerGestureScreen;
        boolean swallowOnly = this.pointerGestureSwallowOnly;
        double startX = this.pointerGestureStartX;
        double startY = this.pointerGestureStartY;
        boolean onMain = this.pointerGestureOnMain;
        int subSlot = this.pointerGestureSubSlot;
        this.pointerGestureActive = false;
        this.pointerGestureScreen = null;
        this.pointerGestureSwallowOnly = false;
        this.pointerGestureOnMain = false;
        this.pointerGestureSubSlot = 0;

        Minecraft minecraft = Minecraft.getInstance();
        Screen screen = minecraft.screen;
        if (gestureScreen == null || screen != gestureScreen || !Config.values().globalAreaDisplay || screen.isPauseScreen()) {
            return false;
        }
        if (swallowOnly) {
            return true;
        }
        double mouseX = mouseGuiX(minecraft);
        double mouseY = mouseGuiY(minecraft);
        double dx = mouseX - startX;
        double dy = mouseY - startY;
        if (Math.abs(dx) >= POINTER_SWIPE_THRESHOLD && Math.abs(dx) > Math.abs(dy) * 1.2D) {
            if (dx < 0.0D) {
                this.navigateLeft();
            } else {
                this.navigateRight();
            }
            return true;
        }
        if (subSlot > 0) {
            this.selectSubIsland(subSlot);
            return true;
        }
        if (onMain) {
            if (!this.isExpanded()) {
                this.setExpanded(true);
            }
            return true;
        }
        // 点中灵动领域区域的间隙或独立药水队列，仅消费点击，不穿透到下层界面。
        return true;
    }

    private boolean isPointInMain(double mouseX, double mouseY) {
        AreaEntry main = this.mainEntry();
        if (main == null || this.lastClickMain != main || this.lastClickScale <= 0.0F) {
            return false;
        }
        return mouseX >= this.lastClickLeft
                && mouseX <= this.lastClickLeft + this.lastClickWidth * this.lastClickScale
                && mouseY >= this.lastClickTop
                && mouseY <= this.lastClickTop + this.lastClickHeight * this.lastClickScale;
    }

    /** 返回点击位置所在的子岛槽位（1 开始）；不在子岛上返回 0。 */
    private int subIslandAt(double mouseX, double mouseY) {
        AreaEntry main = this.mainEntry();
        if (main == null || this.lastClickMain != main || this.lastClickScale <= 0.0F) {
            return 0;
        }
        if (this.transition != null || this.exiting || this.exitRecovering || this.isExpanded()
                || this.lastClickOpen > 0.05F) {
            return 0;
        }
        int count = this.visibleSubIslandCount();
        if (count <= 0) {
            return 0;
        }
        float diameter = Math.max(1.0F, this.lastClickHeight);
        float scale = this.lastClickScale;
        float radius = Math.max(7.0F, diameter * scale * 0.5F);
        float spacing = (diameter + SUB_ISLAND_GAP) * scale;
        float centerY = this.lastClickTop + diameter * scale / 2.0F;
        float baseCenterX = this.lastClickLeft
                + (this.lastClickWidth + SUB_ISLAND_GAP + diameter / 2.0F) * scale;
        for (int i = 0; i < count; i++) {
            float centerX = baseCenterX + i * spacing;
            if (Math.abs(mouseX - centerX) <= radius && Math.abs(mouseY - centerY) <= radius) {
                return i + 1;
            }
        }
        return 0;
    }

    private boolean isPointInSideQueue(double mouseX, double mouseY) {
        return this.lastSideQueueVisible
                && mouseX >= this.lastSideQueueLeft && mouseX <= this.lastSideQueueRight
                && mouseY >= this.lastSideQueueTop && mouseY <= this.lastSideQueueBottom;
    }

    private static double mouseGuiX(Minecraft minecraft) {
        double width = minecraft.getWindow().getScreenWidth();
        if (width <= 0.0D) {
            return 0.0D;
        }
        return minecraft.mouseHandler.xpos() * minecraft.getWindow().getGuiScaledWidth() / width;
    }

    private static double mouseGuiY(Minecraft minecraft) {
        double height = minecraft.getWindow().getScreenHeight();
        if (height <= 0.0D) {
            return 0.0D;
        }
        return minecraft.mouseHandler.ypos() * minecraft.getWindow().getGuiScaledHeight() / height;
    }

    // ------------------------------------------------------------------
    // 状态机
    // ------------------------------------------------------------------

    private AreaEntry createEntry(AreaContent content, long now) {
        long expiresAt = this.expiresAt(content, now);
        return new AreaEntry(this.safeId(content), content, now, expiresAt);
    }

    @Nullable
    private AreaEntry findEntryById(ResourceLocation id) {
        for (AreaEntry entry : this.entries) {
            if (entry.id.equals(id)) {
                return entry;
            }
        }
        return null;
    }

    /** 取消仍在等待上岛的内容；这些内容尚未调用过 onShow。 */
    private boolean removePendingById(ResourceLocation id) {
        return this.pendingShows.removeIf(content -> this.safeId(content).equals(id));
    }

    private long expiresAt(AreaContent content, long now) {
        long duration = this.safeDisplayDurationMs(content);
        long effective = duration > 0L ? duration : (duration == 0L ? 0L : Config.values().defaultDurationMs);
        return effective <= 0L ? Long.MAX_VALUE : now + effective;
    }

    /**
     * 把岛内当前内容推进到内部同 ID 队列的下一个。没有排队内容时返回 false。
     * 计时总是在内容成为岛内当前内容时重新开始。
     */
    private boolean advanceEntry(AreaEntry entry, long now, boolean wasMain) {
        if (entry.queued.isEmpty()) {
            return false;
        }
        AreaContent old = entry.content;
        long oldAge = entry.ageMs(now);
        AreaContent next = entry.queued.remove(0);
        entry.content = next;
        entry.createdAtMs = now;
        entry.expiresAtMs = this.expiresAt(next, now);
        if (wasMain) {
            // 岛保持当前形态，不重置出现/展开/尺寸状态；旧内容淡出，新内容淡入
            this.notifyHide(old);
            this.notifyShow(next);
            this.mainFadeOutContent = old;
            this.mainFadeOutAgeMs = oldAge;
            this.mainFadeStartMs = now;
        }
        return true;
    }

    private void notifyShow(AreaContent content) {
        try {
            content.onShow();
        } catch (RuntimeException e) {
            this.logContentError(content, CALLBACK_ON_SHOW, "onShow", e);
        }
    }

    private void notifyHide(@Nullable AreaContent content) {
        if (content == null) {
            return;
        }
        try {
            content.onHide();
        } catch (RuntimeException e) {
            this.logContentError(content, CALLBACK_ON_HIDE, "onHide", e);
        }
    }

    /**
     * 统一记录第三方内容回调异常：同一内容 + 同一回调 10 秒内最多一条；
     * 正常路径不会进入此方法，因此不产生额外分配。
     */
    private void logContentError(AreaContent content, int callback, String action, RuntimeException e) {
        long now = now();
        long[] times = this.contentErrorLogTimes.get(content);
        if (times == null) {
            if (this.contentErrorLogTimes.size() >= MAX_CONTENT_ERROR_LOG_KEYS) {
                // 达到 key 上限后整体清空限频表，既限制内存，也不会让新内容的异常永久静默。
                this.contentErrorLogTimes.clear();
            }
            times = new long[CALLBACK_COUNT];
            Arrays.fill(times, Long.MIN_VALUE);
            this.contentErrorLogTimes.put(content, times);
        }
        long last = times[callback];
        if (last != Long.MIN_VALUE && now - last < CONTENT_ERROR_LOG_INTERVAL_MS) {
            return;
        }
        times[callback] = now;
        LOGGER.error("灵动领域内容 {} 的 {} 执行失败", contentIdOrUnknown(content), action, e);
    }

    /** 安全读取呈现方式；第三方实现抛异常时按普通队列处理并限频记录日志。 */
    private AreaContent.Presentation safePresentation(AreaContent content) {
        try {
            AreaContent.Presentation presentation = content.presentation();
            return presentation == null ? AreaContent.Presentation.NORMAL : presentation;
        } catch (RuntimeException e) {
            this.logContentError(content, CALLBACK_PRESENTATION, "presentation", e);
            return AreaContent.Presentation.NORMAL;
        }
    }

    /** 安全读取内容 id；id 抛异常时使用兜底 ID，避免第三方内容打断队列与 HUD。 */
    private ResourceLocation safeId(AreaContent content) {
        try {
            ResourceLocation id = content.id();
            return id == null ? UNKNOWN_CONTENT_ID : id;
        } catch (RuntimeException e) {
            this.logContentError(content, CALLBACK_ID, "id", e);
            return UNKNOWN_CONTENT_ID;
        }
    }

    /** 仅供异常日志使用，避免内容 id 回调再次抛异常时递归记录日志。 */
    private static ResourceLocation contentIdOrUnknown(AreaContent content) {
        try {
            ResourceLocation id = content.id();
            return id == null ? UNKNOWN_CONTENT_ID : id;
        } catch (RuntimeException e) {
            return UNKNOWN_CONTENT_ID;
        }
    }

    private boolean safeCanExpand(AreaContent content) {
        try {
            return content.canExpand();
        } catch (RuntimeException e) {
            this.logContentError(content, CALLBACK_CAN_EXPAND, "canExpand", e);
            return false;
        }
    }

    private int safeBorderColor(AreaContent content) {
        try {
            return content.borderColor();
        } catch (RuntimeException e) {
            this.logContentError(content, CALLBACK_BORDER_COLOR, "borderColor", e);
            return 0;
        }
    }

    private int safeProgressRingColor(AreaContent content) {
        try {
            return content.progressRingColor();
        } catch (RuntimeException e) {
            this.logContentError(content, CALLBACK_PROGRESS_RING_COLOR, "progressRingColor", e);
            return 0;
        }
    }

    private float safeProgressRingPercent(AreaContent content) {
        try {
            return content.progressRingPercent();
        } catch (RuntimeException e) {
            this.logContentError(content, CALLBACK_PROGRESS_RING_PERCENT, "progressRingPercent", e);
            return 0.0F;
        }
    }

    private int safeSubIslandProgressRingColor(AreaContent content) {
        try {
            return content.subIslandProgressRingColor();
        } catch (RuntimeException e) {
            this.logContentError(content, CALLBACK_SUB_ISLAND_PROGRESS_RING_COLOR,
                    "subIslandProgressRingColor", e);
            return 0;
        }
    }

    private float safeSubIslandProgressRingPercent(AreaContent content) {
        try {
            return content.subIslandProgressRingPercent();
        } catch (RuntimeException e) {
            this.logContentError(content, CALLBACK_SUB_ISLAND_PROGRESS_RING_PERCENT,
                    "subIslandProgressRingPercent", e);
            return 0.0F;
        }
    }

    private boolean safeSubIslandProgressRingAnimated(AreaContent content) {
        return this.safeProgressRingAnimation(content).usesFill();
    }

    private ProgressRingAnimation safeProgressRingAnimation(AreaContent content) {
        try {
            ProgressRingAnimation animation = content.progressRingAnimation();
            return animation == null ? ProgressRingAnimation.NONE : animation;
        } catch (RuntimeException e) {
            this.logContentError(content, CALLBACK_PROGRESS_RING_ANIMATION, "progressRingAnimation", e);
            return ProgressRingAnimation.NONE;
        }
    }

    private long safeDisplayDurationMs(AreaContent content) {
        try {
            return content.displayDurationMs();
        } catch (RuntimeException e) {
            this.logContentError(content, CALLBACK_DISPLAY_DURATION, "displayDurationMs", e);
            return -1L;
        }
    }

    private AreaSize measureCompact(AreaEntry entry, Font font, long now) {
        return this.safeMeasure(entry.content,
                new AreaMeasureContext(font, false, entry.ageMs(now), 0.0F));
    }

    private void startTransition(boolean towardRight, @Nullable AreaEntry oldMain, List<AreaEntry> oldSubIslands,
                                 long now, int oldMainSubIslandSlot) {
        this.startTransition(towardRight, oldMain, oldSubIslands, now, oldMainSubIslandSlot, true);
    }

    private void startTransition(boolean towardRight, @Nullable AreaEntry oldMain, List<AreaEntry> oldSubIslands,
                                 long now, int oldMainSubIslandSlot, boolean oldMainDrawn) {
        this.startTransition(towardRight, oldMain, oldSubIslands, now, oldMainSubIslandSlot, oldMainDrawn,
                null, null);
    }

    private void startTransition(boolean towardRight, @Nullable AreaEntry oldMain, List<AreaEntry> oldSubIslands,
                                 long now, int oldMainSubIslandSlot, boolean oldMainDrawn,
                                 @Nullable OldMainStart oldMainStart,
                                 @Nullable List<SubIslandStart> oldSubIslandStarts) {
        this.startTransition(towardRight, oldMain, oldSubIslands, now, oldMainSubIslandSlot, oldMainDrawn,
                oldMainStart, oldSubIslandStarts, 1);
    }

    private void startTransition(boolean towardRight, @Nullable AreaEntry oldMain, List<AreaEntry> oldSubIslands,
                                 long now, int oldMainSubIslandSlot, boolean oldMainDrawn,
                                 @Nullable OldMainStart oldMainStart,
                                 @Nullable List<SubIslandStart> oldSubIslandStarts,
                                 int towardRightJumpSlots) {
        long duration = Math.max(1L, Config.scaledDuration(Config.values().toggleDurationMs));
        this.transition = new Transition(towardRight, now, duration, oldMain, List.copyOf(oldSubIslands),
                oldMainSubIslandSlot, oldMainDrawn, oldMainStart,
                oldSubIslandStarts == null ? null : List.copyOf(oldSubIslandStarts),
                Math.max(1, towardRightJumpSlots));
        this.exiting = false;
        this.exitRecovering = false;
        this.exitEmptySlot = NO_EMPTY_SLOT;
        this.exitDirection = 0;
        this.mainFadeOutContent = null;
        this.expanded = false;
        this.appearStartMs = now - Config.scaledDuration(Config.values().enterDurationMs);
        this.openStartMs = now;
        this.openFrom = 0.0F;
        this.openTo = 0.0F;
        this.sizesInitialised = false;
        this.lastRenderMs = -1L;
        this.fadingSubIslands.clear();
        this.subIslandRevealStartMs = -1L;
    }

    private void finishTransition(long now) {
        if (this.transition == null) {
            return;
        }
        this.transition = null;
        this.exiting = false;
        this.exitRecovering = false;
        this.expanded = false;
        this.openFrom = 0.0F;
        this.openTo = 0.0F;
        this.openStartMs = now;
        this.appearStartMs = now - Config.scaledDuration(Config.values().enterDurationMs);
        this.subIslandRevealStartMs = this.visibleSubIslandCount() > 0 ? now - SUB_ISLAND_INTRO_MS : -1L;
        this.fadingSubIslands.clear();
        this.sizesInitialised = false;
        this.lastRenderMs = -1L;
    }

    private void startExit(long now, boolean unused) {
        if (this.mainEntry() == null || this.exiting) {
            return;
        }
        this.beginExit(now);
        this.exitDirection = 0;
        this.exitEmptySlot = NO_EMPTY_SLOT;
    }

    private void startBoundaryExit(long now, boolean towardRightEmpty) {
        if (this.mainEntry() == null || this.exiting) {
            return;
        }
        this.beginExit(now);
        // 右空位对应按下 ←（向左消失）；左空位对应按下 →（向右消失）
        this.exitDirection = towardRightEmpty ? -1 : 1;
        this.exitEmptySlot = towardRightEmpty ? this.entries.size() : -1;
    }

    private void beginExit(long now) {
        float current = this.computeOpen(now);
        float startFactor = 1.0F;
        if (this.exitRecovering) {
            float duration = (float) Math.max(1L, Config.scaledDuration(Config.values().exitDurationMs));
            float raw = AreaDraw.clamp((now - this.exitRecoverStartMs) / duration, 0.0F, 1.0F);
            startFactor = AreaDraw.lerp(this.exitRecoverFrom, 1.0F, AreaDraw.easeOutCubic(raw));
        }
        this.exitStartFactor = AreaDraw.clamp(startFactor, 0.0F, 1.0F);
        this.exiting = true;
        this.exitRecovering = false;
        this.exitStartMs = now;
        this.expanded = false;
        this.transition = null;
        this.mainFadeOutContent = null;
        this.exitDirection = 0;
        this.openFrom = current;
        this.openTo = 0.0F;
        this.openStartMs = now;
    }

    private void finishExit(long now) {
        int emptySlot = this.exitEmptySlot;
        this.exitEmptySlot = NO_EMPTY_SLOT;
        this.exitDirection = 0;
        this.exitRecovering = false;
        if (emptySlot != NO_EMPTY_SLOT) {
            // 边位消失：内容仍留在队列中，只是选区移到队列两侧的空位
            AreaEntry main = this.mainEntry();
            if (main != null) {
                this.notifyHide(main.content);
            }
            this.exiting = false;
            this.expanded = false;
            this.transition = null;
            this.fadingSubIslands.clear();
            this.sizesInitialised = false;
            this.lastRenderMs = -1L;
            this.openFrom = 0.0F;
            this.openTo = 0.0F;
            this.openStartMs = now;
            this.selected = emptySlot < 0 ? -1 : this.entries.size();
            this.subIslandRevealStartMs = -1L;
            return;
        }

        int index = this.selected;
        AreaEntry finished = this.mainEntry();
        // 主岛自己的收起动画已经播完；接下来若由右侧子岛接替主岛，则让子岛向左延伸成新主岛。
        List<AreaEntry> oldSubIslands = this.visibleSubIslands();
        if (finished != null && index >= 0 && index < this.entries.size()) {
            this.entries.remove(index);
            this.notifyHide(finished.content);
        }
        this.exiting = false;
        this.expanded = false;
        this.transition = null;
        this.fadingSubIslands.clear();
        this.sizesInitialised = false;
        this.lastRenderMs = -1L;
        this.openFrom = 0.0F;
        this.openTo = 0.0F;
        this.openStartMs = now;
        if (this.selected > this.entries.size()) {
            this.selected = this.entries.size();
        }

        AreaEntry next = this.mainEntry();
        if (next != null) {
            // 主岛刚收完，新主岛直接接替，不重新播放入场/子岛 reveal 动画；
            // 否则没有转场的边界路径会让新主岛和子岛瞬间闪一下。
            this.appearStartMs = now - Config.scaledDuration(Config.values().enterDurationMs);
            this.subIslandRevealStartMs = this.visibleSubIslandCount() > 0
                    ? now - SUB_ISLAND_INTRO_MS : -1L;
            this.notifyShow(next.content);
            if (finished != null && !oldSubIslands.isEmpty() && next == oldSubIslands.get(0)) {
                // 原来的第一座子岛接替主岛：从它的子岛位置向左延伸；旧主岛已经收完，这里只借它的尺寸计算起点。
                this.startTransition(true, finished, oldSubIslands, now, -1, false);
            }
        } else {
            this.subIslandRevealStartMs = -1L;
        }
    }

    private float computeOpen(long now) {
        if (this.mainEntry() == null) {
            return 0.0F;
        }
        if (this.openFrom == this.openTo) {
            return this.openTo;
        }
        float duration = (float) Config.scaledDuration(Config.values().toggleDurationMs);
        float t = AreaDraw.clamp((now - this.openStartMs) / duration, 0.0F, 1.0F);
        return AreaDraw.lerp(this.openFrom, this.openTo, AreaDraw.easeInOutCubic(t));
    }

    /** 客户端 tick 调用：驱动主内容、子岛过期、队列导航转场与主岛自动收起。 */
    void tick() {
        long now = now();
        if (!this.fadingSubIslands.isEmpty()) {
            this.fadingSubIslands.removeIf(fade -> now - fade.startMs >= SUB_ISLAND_INTRO_MS);
        }
        if (this.mainFadeOutContent != null
                && now - this.mainFadeStartMs >= Config.scaledDuration((int) CONTENT_FADE_MS)) {
            this.mainFadeOutContent = null;
        }

        if (!Config.values().enabled) {
            if (!this.entries.isEmpty() || !this.sideEntries.isEmpty() || !this.pendingShows.isEmpty()
                    || this.transition != null || this.exiting || this.selected != -1) {
                this.clear();
            }
            return;
        }

        this.updateSideQueue(now);
        AreaEntry main = this.mainEntry();
        if (main != null && !this.exiting) {
            try {
                main.content.tick();
            } catch (RuntimeException e) {
                this.logContentError(main.content, CALLBACK_TICK, "tick", e);
            }
        }

        if (this.exiting) {
            long exitDuration = Config.scaledDuration(Config.values().exitDurationMs);
            if (now - this.exitStartMs >= exitDuration) {
                this.finishExit(now);
                this.drainPendingShow(now);
            }
            return;
        }

        if (this.transition != null) {
            if (now - this.transition.startMs >= this.transition.durationMs) {
                this.finishTransition(now);
                this.drainPendingShow(now);
            } else {
                // 主岛收起/消失期间排队的上岛内容，若遇上“子岛接替主岛”的转场，
                // 不必等子岛先完全变成主岛，而是直接衔接到当前画面。
                this.tryComposePendingShow(now);
            }
            return;
        }

        this.drainPendingShow(now);
        if (this.transition != null) {
            return;
        }
        this.processExpiries(now);
        main = this.mainEntry();
        if (main == null) {
            return;
        }
        if (!this.expanded && main.isExpired(now)) {
            if (!this.advanceEntry(main, now, true)) {
                this.startExit(now, false);
            }
        }
    }

    /** 各项按自身过期时间正常消失：主岛由 tick 启动收起，子岛淡出替换，隐藏项直接移除。 */
    private void processExpiries(long now) {
        if (this.entries.isEmpty()) {
            return;
        }
        boolean hasMain = this.selected >= 0 && this.selected < this.entries.size();
        if (!hasMain) {
            // 处于左/右空位：所有队列项都是隐藏项；到期优先切换同 ID 内部队列，否则移除并保持选区在对应空位
            for (int i = this.entries.size() - 1; i >= 0; i--) {
                AreaEntry entry = this.entries.get(i);
                if (entry.isExpired(now) && !this.advanceEntry(entry, now, false)) {
                    this.entries.remove(i);
                    if (i < this.selected) {
                        this.selected--;
                    }
                }
            }
            return;
        }

        int visibleEnd = this.selected + this.visibleSubIslandCount();
        for (int i = this.entries.size() - 1; i >= 0; i--) {
            if (i >= this.selected && i <= visibleEnd) {
                continue;
            }
            AreaEntry entry = this.entries.get(i);
            if (entry.isExpired(now) && !this.advanceEntry(entry, now, false)) {
                this.entries.remove(i);
                if (i < this.selected) {
                    this.selected--;
                }
            }
        }

        // 可见子岛从右往左处理：过期后优先切换到岛内队列，耗尽则淡出并让后续岛接替子岛位置
        int subIslandCount = this.visibleSubIslandCount();
        for (int i = this.selected + subIslandCount; i > this.selected; i--) {
            if (i >= this.entries.size()) {
                continue;
            }
            AreaEntry subIsland = this.entries.get(i);
            if (!subIsland.isExpired(now)) {
                continue;
            }
            if (this.advanceEntry(subIsland, now, false)) {
                continue;
            }
            int slot = i - this.selected - 1;
            this.entries.remove(i);
            this.addFadingSubIsland(subIsland, slot, now);
        }
    }

    // ------------------------------------------------------------------
    // 渲染
    // ------------------------------------------------------------------

    private AreaSize safeMeasure(AreaContent content, AreaMeasureContext context) {
        try {
            AreaSize size = content.measure(context);
            return size == null ? AreaSize.ZERO : size;
        } catch (RuntimeException e) {
            this.logContentError(content, CALLBACK_MEASURE, "measure", e);
            return AreaSize.ZERO;
        }
    }

    /** HUD 层调用：绘制当前主岛、右侧子岛或导航转场动画。 */
    void render(GuiGraphics graphics) {
        Minecraft minecraft = Minecraft.getInstance();
        if (!Config.values().enabled || minecraft.options.hideGui) {
            return;
        }
        if (Config.values().hideInDebug && minecraft.getDebugOverlay().showDebugScreen()) {
            return;
        }
        this.lastSideQueueVisible = false;
        AreaEntry main = this.mainEntry();
        if (main == null && this.transition == null) {
            this.lastClickMain = null;
            this.renderSideOnlyQueue(graphics, now());
            return;
        }

        long now = now();
        Font font = minecraft.font;
        if (this.transition != null) {
            this.lastClickMain = null;
            this.renderTransition(graphics, now, font);
            return;
        }
        if (main == null) {
            return;
        }

        long age = main.ageMs(now);
        boolean mainCanExpand = this.safeCanExpand(main.content);
        AreaSize compactTarget = this.safeMeasure(main.content,
                new AreaMeasureContext(font, false, age, 0.0F));
        AreaSize detailTarget = mainCanExpand
                ? this.safeMeasure(main.content, new AreaMeasureContext(font, true, age, 1.0F))
                : compactTarget;

        if (!this.sizesInitialised) {
            this.compactWidth = compactTarget.width();
            this.compactHeight = compactTarget.height();
            this.expandedWidth = detailTarget.width();
            this.expandedHeight = detailTarget.height();
            this.sizesInitialised = true;
            this.lastRenderMs = now;
        } else {
            float delta = Math.min(100.0F, Math.max(0.0F, (float) (now - this.lastRenderMs)));
            this.lastRenderMs = now;
            float k = 1.0F - (float) Math.exp(-delta / SIZE_SMOOTH_TAU_MS);
            this.compactWidth += (compactTarget.width() - this.compactWidth) * k;
            this.compactHeight += (compactTarget.height() - this.compactHeight) * k;
            this.expandedWidth += (detailTarget.width() - this.expandedWidth) * k;
            this.expandedHeight += (detailTarget.height() - this.expandedHeight) * k;
        }

        if (this.compactWidth <= 0.0F && this.expandedWidth <= 0.0F) {
            return;
        }
        this.compactHeight = Math.max(1.0F, this.compactHeight);
        this.expandedHeight = Math.max(1.0F, this.expandedHeight);
        this.compactWidth = Math.max(0.0F, this.compactWidth);
        this.expandedWidth = Math.max(0.0F, this.expandedWidth);

        float enterDuration = (float) Config.scaledDuration(Config.values().enterDurationMs);
        float exitDuration = (float) Config.scaledDuration(Config.values().exitDurationMs);
        float appear = AreaDraw.easeOutCubic(AreaDraw.clamp((now - this.appearStartMs) / enterDuration, 0.0F, 1.0F));
        if (!this.exiting && appear < 1.0F && now - this.appearStartMs >= enterDuration) {
            appear = 1.0F;
        }
        float exit = this.exiting
                ? AreaDraw.easeInCubic(AreaDraw.clamp((now - this.exitStartMs) / exitDuration, 0.0F, 1.0F))
                : 0.0F;
        float exitFactor = this.exiting ? AreaDraw.lerp(this.exitStartFactor, 0.0F, exit) : 1.0F;
        if (!this.exiting && this.exitRecovering) {
            float recoveryRaw = AreaDraw.clamp((now - this.exitRecoverStartMs) / exitDuration, 0.0F, 1.0F);
            float recovery = AreaDraw.easeOutCubic(recoveryRaw);
            exitFactor = AreaDraw.lerp(this.exitRecoverFrom, 1.0F, recovery);
            if (recoveryRaw >= 1.0F) {
                this.exitRecovering = false;
                this.exitRecoverFrom = 1.0F;
                exitFactor = 1.0F;
            }
        }
        float open = this.computeOpen(now);

        float baseWidth = AreaDraw.lerp(this.compactWidth, this.expandedWidth, open);
        float baseHeight = AreaDraw.lerp(this.compactHeight, this.expandedHeight, open);
        float width = baseWidth * appear * exitFactor;
        // 收起/切换时保持岛的高度不变，只做水平方向收缩
        float height = baseHeight * AreaDraw.lerp(0.35F, 1.0F, appear);
        // 主岛收起/恢复时宽度会经过 0~1 像素；此时只跳过主岛本身，
        // 右侧子岛必须继续绘制，否则主岛消失前子岛会无端闪烁消失一瞬间。
        boolean drawMainIsland = width >= 1.0F && height >= 1.0F;
        if (!drawMainIsland && !this.exiting && !this.exitRecovering) {
            // 主岛刚出现、宽度尚不足 1 像素时仍要保留始终显示的独立药水队列。
            this.lastClickMain = null;
            float sideCompactness = 1.0F - AreaDraw.smoothstep(AreaDraw.clamp(open, 0.0F, 1.0F));
            float sideTargetX = width / 2.0F
                    + this.visibleSubIslandCount() * (height + SUB_ISLAND_GAP) * sideCompactness
                    + SUB_ISLAND_GAP;
            this.renderSideQueueAtScreen(graphics, now, this.background(), sideTargetX,
                    SIDE_QUEUE_DIAMETER / 2.0F, SIDE_QUEUE_DIAMETER, 1.0F);
            return;
        }

        // 边位按键消失时顺着按键方向滑出并收缩，而不是在中间消失
        float exitSlide = this.exiting && this.exitDirection != 0
                ? this.exitDirection * (baseWidth * 0.65F + 16.0F) * exit
                : 0.0F;

        float scale = (float) Config.values().scale;
        if (!(scale > 0.0F) || !Float.isFinite(scale)) {
            scale = 1.0F;
        }
        float centerX = graphics.guiWidth() / 2.0F + Config.values().offsetX;
        float top = Config.values().offsetY;
        float left = centerX - width * scale / 2.0F + exitSlide * scale;

        // 详情界面稳定展开时，把主岛原点对齐到物理像素，避免 GUI 精灵图集在半个像素偏移下
        // 从相邻精灵（例如空气气泡）采样到边缘像素，在盔甲图标左侧出现蓝色杂点。
        if (this.expanded && open >= 0.999F && !this.exiting) {
            double guiScale = minecraft.getWindow().getGuiScale();
            if (guiScale > 0.0D) {
                float grid = (float) (1.0D / guiScale);
                left = Math.round(left / grid) * grid;
                top = Math.round(top / grid) * grid;
            }
        }

        float capsuleRadius = Math.min(width, height) / 2.0F;
        float detailRadius = Math.min(Config.values().cornerRadius, Math.min(width, height) / 2.0F);
        float radius = AreaDraw.lerp(capsuleRadius, detailRadius, open);

        this.lastClickMain = main;
        this.lastClickLeft = left;
        this.lastClickTop = top;
        this.lastClickWidth = width;
        this.lastClickHeight = height;
        this.lastClickScale = scale;
        this.lastClickOpen = open;

        int background = this.background();
        int clipLeft = Mth.floor(left);
        int clipTop = Mth.floor(top);
        int clipRight = Mth.ceil(left + width * scale);
        int clipBottom = Mth.ceil(top + height * scale);
        if (drawMainIsland && (clipRight <= clipLeft || clipBottom <= clipTop)) {
            return;
        }

        float sideTargetX = Float.NaN;
        float sideCenterY = SIDE_QUEUE_DIAMETER / 2.0F;
        float sideDiameter = SIDE_QUEUE_DIAMETER;
        graphics.pose().pushPose();
        try {
            graphics.pose().translate(left, top, 0.0F);
            graphics.pose().scale(scale, scale, 1.0F);

            // 先绘制子岛等次要元素，最后绘制主岛，保证主岛始终位于最上层
            if (this.exiting) {
                // 子岛固定在原位，不跟着主岛收缩或滑出；主岛收完后再由第一座子岛向左侧延伸成新主岛
                float subIslandExit = this.exitDirection != 0
                        ? AreaDraw.easeInOutCubic(AreaDraw.clamp(
                                (now - this.exitStartMs)
                                        / (float) Math.max(1L, Config.scaledDuration((int) SUB_ISLAND_EXIT_MS)),
                                0.0F, 1.0F))
                        : 0.0F;
                float subIslandAnchorOffset = (width - this.compactWidth) / 2.0F - exitSlide;
                graphics.pose().pushPose();
                graphics.pose().translate(subIslandAnchorOffset, 0.0F, 0.0F);
                this.renderSubIslands(graphics, now, open, background, this.compactWidth, this.compactHeight,
                        1.0F - subIslandExit, 1.0F - subIslandExit);
                float sideCompactness = 1.0F - AreaDraw.smoothstep(AreaDraw.clamp(open, 0.0F, 1.0F));
                sideTargetX = this.compactWidth / 2.0F
                        + this.visibleSubIslandCount() * (this.compactHeight + SUB_ISLAND_GAP) * sideCompactness
                        + SUB_ISLAND_GAP;
                graphics.pose().popPose();
            } else if (this.exitRecovering) {
                // 正在从收起中途恢复：子岛先保持收起时的固定锚点，再随主岛宽度恢复平滑回到正常位置。
                float recoveryAnchor = (width - this.compactWidth) / 2.0F;
                graphics.pose().pushPose();
                graphics.pose().translate(recoveryAnchor, 0.0F, 0.0F);
                this.renderSubIslands(graphics, now, open, background, this.compactWidth, this.compactHeight,
                        1.0F, 1.0F);
                float sideCompactness = 1.0F - AreaDraw.smoothstep(AreaDraw.clamp(open, 0.0F, 1.0F));
                sideTargetX = this.compactWidth / 2.0F
                        + this.visibleSubIslandCount() * (this.compactHeight + SUB_ISLAND_GAP) * sideCompactness
                        + SUB_ISLAND_GAP;
                graphics.pose().popPose();
            } else {
                this.renderSubIslands(graphics, now, open, background, width, height, 1.0F, 1.0F);
                float sideCompactness = 1.0F - AreaDraw.smoothstep(AreaDraw.clamp(open, 0.0F, 1.0F));
                sideTargetX = width / 2.0F
                        + this.visibleSubIslandCount() * (height + SUB_ISLAND_GAP) * sideCompactness
                        + SUB_ISLAND_GAP;
            }
            if (drawMainIsland) {
                // 主岛整体抬到子岛与物品预览之上
                graphics.pose().translate(0.0F, 0.0F, MAIN_Z_OFFSET);

                graphics.enableScissor(clipLeft, clipTop, clipRight, clipBottom);
                try {
                    this.drawIslandBackground(graphics, 0.0F, 0.0F, width, height, radius, background,
                            this.safeBorderColor(main.content), 1.0F);
                    AreaContent fadingOut = this.mainFadeOutContent;
                    float oldContentAlpha = 0.0F;
                    float newContentAlpha = 1.0F;
                    if (fadingOut != null) {
                        float fadeRaw = AreaDraw.clamp((now - this.mainFadeStartMs)
                                / (float) Math.max(1L, Config.scaledDuration((int) CONTENT_FADE_MS)), 0.0F, 1.0F);
                        if (fadeRaw >= 1.0F) {
                            this.mainFadeOutContent = null;
                            fadingOut = null;
                        } else {
                            // 顺序淡入淡出：旧内容先虚化消失，随后新内容渐入；岛形状保持不变
                            float oldPart = AreaDraw.clamp(fadeRaw / 0.5F, 0.0F, 1.0F);
                            oldContentAlpha = 1.0F - AreaDraw.easeInOutCubic(oldPart);
                            float newPart = AreaDraw.clamp((fadeRaw - 0.45F) / 0.55F, 0.0F, 1.0F);
                            newContentAlpha = AreaDraw.easeInOutCubic(newPart);
                        }
                    }
                    if (fadingOut != null && oldContentAlpha > 0.001F) {
                        this.canvas.prepare(graphics, width, height, mainCanExpand && this.expanded,
                                open, this.mainFadeOutAgeMs, appear, 1.0F - exitFactor, oldContentAlpha, 0.0F);
                        try {
                            fadingOut.render(this.canvas);
                        } catch (RuntimeException e) {
                            this.logContentError(fadingOut, CALLBACK_RENDER, "render", e);
                        }
                    }
                    if (fadingOut == null || newContentAlpha > 0.001F) {
                        this.canvas.prepare(graphics, width, height, mainCanExpand && this.expanded, open,
                                age, appear, 1.0F - exitFactor, fadingOut != null ? newContentAlpha : 1.0F, 0.0F);
                        try {
                            main.content.render(this.canvas);
                        } catch (RuntimeException e) {
                            this.logContentError(main.content, CALLBACK_RENDER, "render", e);
                        }
                    }
                } finally {
                    graphics.disableScissor();
                }

                float ringVisibility = AreaDraw.clamp(appear * exitFactor, 0.0F, 1.0F);
                this.drawEntryProgressRing(graphics, main, 0.0F, 0.0F, width, height, radius,
                        ringVisibility, ringVisibility);
            }
        } finally {
            graphics.pose().popPose();
        }
        if (!Float.isNaN(sideTargetX)) {
            this.renderSideQueueAtScreen(graphics, now, background, sideTargetX, sideCenterY,
                    sideDiameter, 1.0F);
        }
    }

    private int background() {
        int backgroundAlpha = Math.round(AreaDraw.clamp((float) Config.values().backgroundOpacity, 0.0F, 1.0F) * 255.0F);
        return backgroundAlpha << 24; // 纯黑
    }

    /**
     * 绘制岛背景；内容提供边框颜色时绘制外圈边框并用背景色填充内部。
     * 背景色可已包含淡入淡出后的 alpha；边框透明度再乘 extraAlpha。
     */
    private static void drawIslandBackground(GuiGraphics graphics, float x, float y, float width, float height,
                                             float radius, int background, int borderColor, float extraAlpha) {
        int borderAlphaBase = (borderColor >>> 24) & 0xFF;
        if (borderAlphaBase == 0 || width <= 0.1F || height <= 0.1F) {
            AreaDraw.fillRounded(graphics, x, y, width, height, radius, background);
            return;
        }
        int borderAlpha = Math.round(borderAlphaBase * AreaDraw.clamp(extraAlpha, 0.0F, 1.0F));
        if (borderAlpha <= 0) {
            AreaDraw.fillRounded(graphics, x, y, width, height, radius, background);
            return;
        }
        int border = (borderAlpha << 24) | (borderColor & 0x00FFFFFF);
        float thickness = Math.min(BORDER_THICKNESS, Math.min(width, height) / 2.0F);
        if (thickness <= 0.0F) {
            AreaDraw.fillRounded(graphics, x, y, width, height, radius, background);
            return;
        }
        AreaDraw.fillRounded(graphics, x, y, width, height, radius, border);
        float innerWidth = width - thickness * 2.0F;
        float innerHeight = height - thickness * 2.0F;
        if (innerWidth > 0.0F && innerHeight > 0.0F) {
            AreaDraw.fillRounded(graphics, x + thickness, y + thickness, innerWidth, innerHeight,
                    Math.max(0.0F, radius - thickness), background);
        }
    }

    private Ring ringFor(AreaEntry entry) {
        if (entry == null) {
            return null;
        }
        if (entry.apiRingVisible) {
            return new Ring(entry.apiRingColor, entry.apiRingPercent);
        }
        int color = this.safeProgressRingColor(entry.content);
        if (((color >>> 24) & 0xFF) == 0) {
            return null;
        }
        ProgressRingAnimation animation = this.safeProgressRingAnimation(entry.content);
        float percent = entry.ringAnimator.update(this.safeProgressRingPercent(entry.content),
                animation.usesEasing());
        return new Ring(color, percent);
    }

    private void drawEntryProgressRing(GuiGraphics graphics, AreaEntry entry, float islandLeft, float islandTop,
                                       float islandWidth, float islandHeight, float islandRadius, float alpha,
                                       float fillFactor) {
        Ring ring = this.ringFor(entry);
        if (ring != null) {
            float percent = ring.percent();
            if (!entry.apiRingVisible && this.safeProgressRingAnimation(entry.content).usesFill()) {
                percent *= AreaDraw.clamp(fillFactor, 0.0F, 1.0F);
            }
            AreaProgressRingRenderer.draw(graphics, islandLeft, islandTop, islandWidth, islandHeight, islandRadius,
                    alpha, ring.color(), percent);
        }
    }

    @Nullable
    private Ring subIslandRingFor(AreaEntry entry) {
        if (entry == null) {
            return null;
        }
        if (entry.apiRingVisible) {
            return new Ring(entry.apiRingColor, entry.apiRingPercent);
        }
        int color = this.safeSubIslandProgressRingColor(entry.content);
        if (((color >>> 24) & 0xFF) == 0) {
            return null;
        }
        ProgressRingAnimation animation = this.safeProgressRingAnimation(entry.content);
        float percent = entry.ringAnimator.update(this.safeSubIslandProgressRingPercent(entry.content),
                animation.usesEasing());
        return new Ring(color, percent);
    }

    /**
     * @param entrance 主岛收缩成子岛时的转场进度（0~1）；普通子岛固定传 1
     */
    private void drawEntrySubIslandProgressRing(GuiGraphics graphics, AreaEntry entry, float islandLeft,
                                                float islandTop, float islandWidth, float islandHeight,
                                                float islandRadius, float alpha, float entrance) {
        Ring ring = this.subIslandRingFor(entry);
        if (ring == null) {
            return;
        }
        float percent = ring.percent();
        // 只有主岛没有常驻进度环的内容（如音乐岛）才把子岛环的出现/离开视为进度环本身
        // 的出现/离开；药水、AE2 等主岛已有常驻环的内容在子岛转场中保持环不变。
        boolean hasMainRing = ((this.safeProgressRingColor(entry.content) >>> 24) & 0xFF) != 0;
        if (!entry.apiRingVisible && this.safeSubIslandProgressRingAnimated(entry.content) && !hasMainRing) {
            percent *= AreaDraw.clamp(entrance, 0.0F, 1.0F);
        }
        AreaProgressRingRenderer.draw(graphics, islandLeft, islandTop, islandWidth, islandHeight, islandRadius,
                alpha, ring.color(), percent);
    }

    private record Ring(int color, float percent) {
    }

    /** 缩略状态下绘制主岛右侧的可见子岛，以及子岛过期/移除时的淡出旧子岛。 */
    private void renderSubIslands(GuiGraphics graphics, long now, float open, int background,
                            float islandWidth, float islandHeight, float extraAlpha, float extraScale) {
        int count = this.visibleSubIslandCount();
        if (count == 0 && this.fadingSubIslands.isEmpty()) {
            return;
        }
        float compactness = 1.0F - AreaDraw.smoothstep(AreaDraw.clamp(open, 0.0F, 1.0F));
        if (compactness <= 0.001F) {
            return;
        }
        // 跟随当前实际绘制的岛尺寸（受出现、收起、展开插值影响），避免收起时子岛被拖向一侧
        float subIslandDiameter = Math.max(1.0F, islandHeight);
        float spacing = subIslandDiameter + SUB_ISLAND_GAP;
        float baseCenterX = islandWidth + SUB_ISLAND_GAP + subIslandDiameter / 2.0F;
        float centerY = subIslandDiameter / 2.0F;

        for (FadingSubIsland fade : this.fadingSubIslands) {
            float progress = AreaDraw.easeInOutCubic(AreaDraw.clamp(
                    (now - fade.startMs) / (float) SUB_ISLAND_INTRO_MS, 0.0F, 1.0F));
            float alpha = compactness * (1.0F - progress) * extraAlpha;
            if (alpha > 0.001F) {
                float diameter = subIslandDiameter * compactness * (1.0F - progress) * extraScale;
                float centerX = baseCenterX + fade.slot * spacing;
                this.drawSubIsland(graphics, fade.icon, fade.accent, centerX, centerY, diameter, alpha, background);
            }
        }

        for (int i = 0; i < count; i++) {
            AreaEntry subIsland = this.entries.get(this.selected + 1 + i);
            float reveal = 1.0F;
            if (i == count - 1 && this.subIslandRevealStartMs >= 0L) {
                reveal = AreaDraw.easeOutCubic(AreaDraw.clamp(
                        (now - this.subIslandRevealStartMs) / (float) SUB_ISLAND_INTRO_MS, 0.0F, 1.0F));
            }
            float alpha = compactness * reveal * extraAlpha;
            if (alpha <= 0.001F) {
                continue;
            }
            float diameter = subIslandDiameter * compactness * (0.75F + 0.25F * reveal) * extraScale;
            float centerX = baseCenterX + i * spacing;
            this.drawEntrySubIslandWithRing(graphics, subIsland, centerX, centerY, diameter, alpha, now, background);
        }
    }

    /** 独立药水队列条目当前的缩放/出现进度（0~1）。 */
    private float sideQueueScale(AreaEntry entry, long now) {
        if (entry.sideRemovingSinceMs >= 0L) {
            long exitDuration = Math.max(1L, Config.scaledDuration(Config.values().exitDurationMs));
            float raw = AreaDraw.clamp((now - entry.sideRemovingSinceMs) / (float) exitDuration, 0.0F, 1.0F);
            return 1.0F - AreaDraw.easeInOutCubic(raw);
        }
        long enterDuration = Math.max(1L, Config.scaledDuration(Config.values().enterDurationMs));
        float raw = AreaDraw.clamp((now - entry.createdAtMs) / (float) enterDuration, 0.0F, 1.0F);
        return AreaDraw.easeOutCubic(raw);
    }

    private float sideQueueWidth(long now, float fullDiameter) {
        float width = 0.0F;
        float lastScale = 0.0F;
        boolean any = false;
        for (AreaEntry entry : this.sideEntries) {
            float scale = this.sideQueueScale(entry, now);
            if (scale <= 0.001F) {
                continue;
            }
            width += fullDiameter * scale + SUB_ISLAND_GAP * scale;
            lastScale = scale;
            any = true;
        }
        return any ? Math.max(0.0F, width - SUB_ISLAND_GAP * lastScale) : 0.0F;
    }

    private void renderSideQueue(GuiGraphics graphics, long now, int background, float startX,
                                       float centerY, float fullDiameter, float baseAlpha) {
        if (this.sideEntries.isEmpty() || fullDiameter <= 0.1F) {
            return;
        }
        float cursor = startX;
        for (AreaEntry entry : this.sideEntries) {
            float scale = this.sideQueueScale(entry, now);
            if (scale <= 0.001F) {
                continue;
            }
            float diameter = Math.max(0.1F, fullDiameter * scale);
            float alpha = AreaDraw.clamp(baseAlpha * scale, 0.0F, 1.0F);
            float centerX = cursor + diameter / 2.0F;
            this.drawSideEntry(graphics, entry, centerX, centerY, diameter, alpha, now, background, scale);
            cursor += diameter + SUB_ISLAND_GAP * scale;
        }
    }

    private void drawSideEntry(GuiGraphics graphics, AreaEntry entry, float centerX, float centerY,
                                     float diameter, float alpha, long now, int background, float fillFactor) {
        AreaIcon icon = this.subIslandIconOf(entry.content, entry.ageMs(now));
        int accent = this.subIslandAccentOf(entry.content);
        this.drawSubIsland(graphics, icon, accent, centerX, centerY, diameter, alpha, background);
        Ring ring = this.subIslandRingFor(entry);
        if (ring == null) {
            return;
        }
        float percent = ring.percent();
        if (!entry.apiRingVisible && this.safeProgressRingAnimation(entry.content).usesFill()) {
            percent *= AreaDraw.clamp(fillFactor, 0.0F, 1.0F);
        }
        AreaProgressRingRenderer.draw(graphics, centerX - diameter / 2.0F, centerY - diameter / 2.0F,
                diameter, diameter, diameter / 2.0F, alpha, ring.color(), percent);
    }

    /** 平滑独立药水队列的横向起点（相对屏幕中心的逻辑坐标），保证主岛出现/消失时只水平平移。 */
    private float updateSideQueueX(long now, float targetStartX) {
        if (this.sideEntries.isEmpty()) {
            this.sideQueueXInitialised = false;
            return targetStartX;
        }
        if (!this.sideQueueXInitialised) {
            this.sideQueueXInitialised = true;
            this.sideQueueX = targetStartX;
            this.sideQueueLastRenderMs = now;
        } else {
            float delta = Math.min(100.0F, Math.max(0.0F, (float) (now - this.sideQueueLastRenderMs)));
            this.sideQueueLastRenderMs = now;
            if (delta > 0.0F) {
                float k = 1.0F - (float) Math.exp(-delta / SIDE_QUEUE_SMOOTH_TAU_MS);
                this.sideQueueX += (targetStartX - this.sideQueueX) * k;
            }
        }
        return this.sideQueueX;
    }

    private void renderSideQueueAtScreen(GuiGraphics graphics, long now, int background, float targetStartX,
                                               float centerY, float fullDiameter, float baseAlpha) {
        if (this.sideEntries.isEmpty()) {
            this.sideQueueXInitialised = false;
            return;
        }
        float startX = this.updateSideQueueX(now, targetStartX);
        float scale = (float) Config.values().scale;
        if (!(scale > 0.0F) || !Float.isFinite(scale)) {
            scale = 1.0F;
        }
        float centerX = graphics.guiWidth() / 2.0F + Config.values().offsetX;
        float top = Config.values().offsetY;
        float queueWidth = this.sideQueueWidth(now, fullDiameter);
        if (queueWidth > 0.1F) {
            this.lastSideQueueVisible = true;
            this.lastSideQueueLeft = centerX + startX * scale;
            this.lastSideQueueTop = top + (centerY - fullDiameter / 2.0F) * scale;
            this.lastSideQueueRight = centerX + (startX + queueWidth) * scale;
            this.lastSideQueueBottom = top + (centerY + fullDiameter / 2.0F) * scale;
        }
        graphics.pose().pushPose();
        try {
            graphics.pose().translate(centerX, top, 0.0F);
            graphics.pose().scale(scale, scale, 1.0F);
            this.renderSideQueue(graphics, now, background, startX, centerY, fullDiameter, baseAlpha);
        } finally {
            graphics.pose().popPose();
        }
    }

    /** 没有任何普通主岛、只有独立药水队列时：在顶部水平居中显示所有药水岛。 */
    private void renderSideOnlyQueue(GuiGraphics graphics, long now) {
        if (this.sideEntries.isEmpty()) {
            this.sideQueueXInitialised = false;
            return;
        }
        float fullDiameter = SIDE_QUEUE_DIAMETER;
        float totalWidth = this.sideQueueWidth(now, fullDiameter);
        if (totalWidth <= 0.1F) {
            return;
        }
        this.renderSideQueueAtScreen(graphics, now, this.background(), -totalWidth / 2.0F,
                fullDiameter / 2.0F, fullDiameter, 1.0F);
    }

    /** 转场中把独立药水队列放在普通岛区域（主岛与可见子岛）右侧；横向平滑到当前布局右边界。 */
    private void renderSideQueueForTransition(GuiGraphics graphics, Transition tr,
                                                    List<AreaEntry> newSubIslands,
                                                    float oldW, float oldH, float newW, float newH,
                                                    float t, long now, int background) {
        if (this.sideEntries.isEmpty()) {
            this.sideQueueXInitialised = false;
            return;
        }
        float newRight = newW / 2.0F + newSubIslands.size() * (newH + SUB_ISLAND_GAP);
        float oldRight = tr.oldMain != null
                ? oldW / 2.0F + tr.oldSubIslands.size() * (oldH + SUB_ISLAND_GAP)
                : newRight;
        float rightEdge = AreaDraw.lerp(oldRight, newRight, t);
        float fullDiameter = SIDE_QUEUE_DIAMETER;
        float startX = this.updateSideQueueX(now, rightEdge + SUB_ISLAND_GAP);
        this.renderSideQueue(graphics, now, background, startX, fullDiameter / 2.0F, fullDiameter, 1.0F);
    }

    private void drawEntrySubIsland(GuiGraphics graphics, AreaEntry entry, float centerX, float centerY, float diameter,
                              float alpha, long now, int background) {
        long age = entry.ageMs(now);
        AreaIcon icon = this.subIslandIconOf(entry.content, age);
        int accent = this.subIslandAccentOf(entry.content);
        this.drawSubIsland(graphics, icon, accent, centerX, centerY, diameter, alpha, background);
    }

    private void drawEntrySubIslandWithRing(GuiGraphics graphics, AreaEntry entry, float centerX, float centerY,
                                      float diameter, float alpha, long now, int background) {
        this.drawEntrySubIsland(graphics, entry, centerX, centerY, diameter, alpha, now, background);
        this.drawEntrySubIslandProgressRing(graphics, entry, centerX - diameter / 2.0F, centerY - diameter / 2.0F,
                diameter, diameter, diameter / 2.0F, alpha, 1.0F);
    }

    private void drawSubIsland(GuiGraphics graphics, @Nullable AreaIcon icon, int accent, float centerX, float centerY,
                         float diameter, float alpha, int background) {
        if (diameter <= 0.1F || alpha <= 0.001F) {
            return;
        }
        int circleAlpha = Math.round(((background >>> 24) & 0xFF) * alpha);
        if (circleAlpha > 0) {
            int color = (circleAlpha << 24) | (background & 0x00FFFFFF);
            AreaDraw.fillRounded(graphics, centerX - diameter / 2.0F, centerY - diameter / 2.0F,
                    diameter, diameter, diameter / 2.0F, color);
        }
        float iconSize = diameter * (COMPACT_ICON_SIZE / COMPACT_REFERENCE_HEIGHT);
        boolean iconRendered = false;
        if (icon != null && icon != AreaIcon.NONE) {
            try {
                icon.render(graphics, centerX - iconSize / 2.0F, centerY - iconSize / 2.0F,
                        iconSize, accent, alpha);
                iconRendered = true;
            } catch (RuntimeException e) {
                if (!this.subIslandIconErrorLogged) {
                    this.subIslandIconErrorLogged = true;
                    LOGGER.error("灵动领域子岛图标渲染失败", e);
                }
            }
        }
        if (!iconRendered) {
            float radius = diameter * 0.16F;
            AreaDraw.fillRounded(graphics, centerX - radius, centerY - radius,
                    radius * 2.0F, radius * 2.0F, radius, AreaDraw.withAlpha(accent, alpha));
        }
    }

    @Nullable
    private AreaIcon subIslandIconOf(AreaContent content, long ageMs) {
        try {
            return content.subIslandIcon(ageMs);
        } catch (RuntimeException e) {
            this.logContentError(content, CALLBACK_SUB_ISLAND_ICON, "subIslandIcon", e);
            return null;
        }
    }

    private int subIslandAccentOf(AreaContent content) {
        try {
            return content.subIslandAccentColor();
        } catch (RuntimeException e) {
            this.logContentError(content, CALLBACK_SUB_ISLAND_ACCENT, "subIslandAccentColor", e);
            return 0xFFFFFFFF;
        }
    }

    // ------------------------------------------------------------------
    // 转场渲染
    // ------------------------------------------------------------------

    private void renderTransition(GuiGraphics graphics, long now, Font font) {
        Transition tr = this.transition;
        AreaEntry newMain = this.mainEntry();
        if (tr == null || newMain == null) {
            return;
        }
        float raw = AreaDraw.clamp((now - tr.startMs) / (float) Math.max(1L, tr.durationMs), 0.0F, 1.0F);
        float t = AreaDraw.easeInOutCubic(raw);
        float subIslandRaw = AreaDraw.clamp((now - tr.startMs)
                / (float) Math.max(1L, Config.scaledDuration((int) SUB_ISLAND_EXIT_MS)), 0.0F, 1.0F);
        float subIslandExit = AreaDraw.easeInOutCubic(subIslandRaw);

        AreaSize newSize = this.measureCompact(newMain, font, now);
        AreaSize oldSize = tr.oldMain != null ? this.measureCompact(tr.oldMain, font, now) : AreaSize.ZERO;
        float newW = Math.max(1.0F, newSize.width());
        float newH = Math.max(1.0F, newSize.height());
        float oldW = Math.max(1.0F, oldSize.width());
        float oldH = Math.max(1.0F, oldSize.height());
        List<AreaEntry> newSubIslands = this.visibleSubIslands();

        float scale = (float) Config.values().scale;
        if (!(scale > 0.0F) || !Float.isFinite(scale)) {
            scale = 1.0F;
        }
        float centerX = graphics.guiWidth() / 2.0F + Config.values().offsetX;
        float top = Config.values().offsetY;
        int background = this.background();

        graphics.pose().pushPose();
        try {
            graphics.pose().translate(centerX, top, 0.0F);
            graphics.pose().scale(scale, scale, 1.0F);

            this.renderSideQueueForTransition(graphics, tr, newSubIslands, oldW, oldH, newW, newH,
                    t, now, background);
            if (tr.towardRight) {
                this.renderTowardRight(graphics, tr, newMain, newSubIslands, newW, newH, oldW, oldH, t, subIslandExit, now,
                        centerX, top, scale, background);
            } else {
                this.renderTowardLeft(graphics, tr, newMain, newSubIslands, newW, newH, oldW, oldH, t, subIslandExit, now,
                        centerX, top, scale, background);
            }
        } finally {
            graphics.pose().popPose();
        }
    }

    /** ←：旧主岛向左收缩消失，右侧子岛向左延伸成新主岛；无旧主岛时从右空位返回。 */
    private void renderTowardRight(GuiGraphics graphics, Transition tr, AreaEntry newMain,
                                   List<AreaEntry> newSubIslands, float newW, float newH, float oldW, float oldH,
                                   float t, float subIslandExit, long now, float centerX, float top, float scale,
                                   int background) {
        float subIslandD;
        float subIslandCenterX;
        float subIslandCenterY;
        int fromSlot = Math.max(0, tr.towardRightJumpSlots - 1);
        if (tr.oldMain != null) {
            subIslandD = oldH;
            subIslandCenterX = subIslandSlotCenterX(fromSlot, oldW, oldH);
            subIslandCenterY = subIslandD / 2.0F;
        } else {
            subIslandD = newH;
            subIslandCenterX = subIslandSlotCenterX(fromSlot, newW, newH);
            subIslandCenterY = subIslandD / 2.0F;
        }
        float centerNowX = AreaDraw.lerp(subIslandCenterX, 0.0F, t);
        float centerNowY = AreaDraw.lerp(subIslandCenterY, newH / 2.0F, t);
        float widthNow = AreaDraw.lerp(subIslandD, newW, t);
        float heightNow = AreaDraw.lerp(subIslandD, newH, t);
        float shift = subIslandIconShift(subIslandD) * (1.0F - t);

        this.renderTransitionSubIslands(graphics, tr, newSubIslands, oldW, oldH, newW, newH, t, subIslandExit, now, background);

        // 新主岛最后绘制，转场中始终压在其他岛与子岛之上
        graphics.pose().pushPose();
        try {
            graphics.pose().translate(0.0F, 0.0F, MAIN_Z_OFFSET);
            this.drawCompactEntry(graphics, newMain, centerNowX - widthNow / 2.0F, centerNowY - heightNow / 2.0F,
                    widthNow, heightNow, 1.0F, shift, 1.0F - t, now, centerX, top, scale, background);
            // 子岛升回主岛时，子岛进度环按相反方向缩回到 0；没有主岛进度环的内容才需要补这一层。
            boolean retractSubIslandRing = tr.oldSubIslands.contains(newMain)
                    && this.safeSubIslandProgressRingAnimated(newMain.content)
                    && this.ringFor(newMain) == null;
            if (retractSubIslandRing) {
                this.drawEntrySubIslandProgressRing(graphics, newMain, centerNowX - widthNow / 2.0F,
                        centerNowY - heightNow / 2.0F, widthNow, heightNow,
                        Math.min(widthNow, heightNow) / 2.0F, 1.0F, 1.0F - t);
            } else {
                this.drawEntryProgressRing(graphics, newMain, centerNowX - widthNow / 2.0F,
                        centerNowY - heightNow / 2.0F, widthNow, heightNow,
                        Math.min(widthNow, heightNow) / 2.0F, 1.0F,
                        tr.oldSubIslands.contains(newMain) ? 1.0F : t);
            }
        } finally {
            graphics.pose().popPose();
        }
        if (tr.oldMain != null && tr.oldMainDrawn) {
            // 离场旧主岛也属于主岛动画，绘制在新主岛之上，避免被新主岛遮住。
            float oldWidth = oldW * (1.0F - t);
            float oldLeft = -oldW / 2.0F - 30.0F * t;
            graphics.pose().pushPose();
            try {
                graphics.pose().translate(0.0F, 0.0F, MAIN_Z_OFFSET + 1.0F);
                this.drawCompactEntry(graphics, tr.oldMain, oldLeft, 0.0F, oldWidth, oldH,
                        1.0F - t, 0.0F, 0.0F, now, centerX, top, scale, background);
                this.drawEntryProgressRing(graphics, tr.oldMain, oldLeft, 0.0F, oldWidth, oldH,
                        Math.min(oldWidth, oldH) / 2.0F, 1.0F - t, 1.0F - t);
            } finally {
                graphics.pose().popPose();
            }
        }
    }

    /** → / 入队：主岛左侧内容从左侧向右延伸成为新主岛，旧主岛右移成子岛，旧子岛缩放渐出。 */
    private void renderTowardLeft(GuiGraphics graphics, Transition tr, AreaEntry newMain,
                                  List<AreaEntry> newSubIslands, float newW, float newH, float oldW, float oldH,
                                  float t, float subIslandExit, long now, float centerX, float top, float scale,
                                  int background) {
        float newWidthNow = newW * t;

        this.renderTransitionSubIslands(graphics, tr, newSubIslands, oldW, oldH, newW, newH, t, subIslandExit, now, background);
        if (newWidthNow > 0.1F) {
            // 新主岛绘制在子岛之上
            graphics.pose().pushPose();
            try {
                graphics.pose().translate(0.0F, 0.0F, MAIN_Z_OFFSET);
                this.drawCompactEntry(graphics, newMain, -newW / 2.0F, 0.0F, newWidthNow, newH,
                        1.0F, 0.0F, 0.0F, now, centerX, top, scale, background);
                this.drawEntryProgressRing(graphics, newMain, -newW / 2.0F, 0.0F, newWidthNow, newH,
                        Math.min(newWidthNow, newH) / 2.0F, 1.0F, t);
            } finally {
                graphics.pose().popPose();
            }
        }
        if (tr.oldMain != null) {
            // 正在变成子岛（或离场）的旧主岛仍属于主岛动画，最后绘制以保持最上层。
            graphics.pose().pushPose();
            try {
                graphics.pose().translate(0.0F, 0.0F, MAIN_Z_OFFSET + 1.0F);
                if (tr.oldMainSubIslandSlot >= 0) {
                    float subIslandD = newH;
                    float subIslandCenterX = subIslandSlotCenterX(tr.oldMainSubIslandSlot, newW, newH);
                    float subIslandCenterY = subIslandD / 2.0F;
                    OldMainStart start = tr.oldMainStart;
                    float startCenterX = start == null ? 0.0F : start.centerX();
                    float startCenterY = start == null ? oldH / 2.0F : start.centerY();
                    float startWidth = start == null ? oldW : start.width();
                    float startHeight = start == null ? oldH : start.height();
                    float startShift = start == null ? 0.0F : start.contentShiftX();
                    float centerNowX = AreaDraw.lerp(startCenterX, subIslandCenterX, t);
                    float centerNowY = AreaDraw.lerp(startCenterY, subIslandCenterY, t);
                    float widthNow = AreaDraw.lerp(startWidth, subIslandD, t);
                    float heightNow = AreaDraw.lerp(startHeight, subIslandD, t);
                    float shift = AreaDraw.lerp(startShift, subIslandIconShift(subIslandD), t);
                    this.drawCompactEntry(graphics, tr.oldMain, centerNowX - widthNow / 2.0F,
                            centerNowY - heightNow / 2.0F, widthNow, heightNow, 1.0F, shift, t,
                            now, centerX, top, scale, background);
                    this.drawEntrySubIslandProgressRing(graphics, tr.oldMain, centerNowX - widthNow / 2.0F,
                            centerNowY - heightNow / 2.0F, widthNow, heightNow,
                            Math.min(widthNow, heightNow) / 2.0F, 1.0F, t);
                } else {
                    float oldWidth = oldW * (1.0F - t);
                    this.drawCompactEntry(graphics, tr.oldMain, -oldWidth / 2.0F, 0.0F,
                            oldWidth, oldH, 1.0F - t, 0.0F, 0.0F, now, centerX, top, scale, background);
                    this.drawEntryProgressRing(graphics, tr.oldMain, -oldWidth / 2.0F, 0.0F, oldWidth, oldH,
                            Math.min(oldWidth, oldH) / 2.0F, 1.0F - t, 1.0F - t);
                }
            } finally {
                graphics.pose().popPose();
            }
        }
    }

    /**
     * 转场中的子岛：旧子岛有的留在原位、有的向新位置移动，掉出可见范围的旧子岛淡出，
     * 新露出的子岛在目标位置淡入。主岛由调用方最后绘制，始终保持最上层。
     */
    private void renderTransitionSubIslands(GuiGraphics graphics, Transition tr, List<AreaEntry> newSubIslands,
                                      float oldW, float oldH, float newW, float newH,
                                      float t, float subIslandExit, long now, int background) {
        int oldCount = tr.oldSubIslands.size();
        int newCount = newSubIslands.size();
        int jump = Math.max(1, tr.towardRightJumpSlots);

        // 不再出现在新可见列表中的旧子岛：在原位置缩小淡出
        for (int oldIndex = 0; oldIndex < oldCount; oldIndex++) {
            AreaEntry oldSubIsland = tr.oldSubIslands.get(oldIndex);
            boolean remainsVisible = false;
            if (tr.towardRight) {
                // ←：第 jump-1 座旧子岛成为新主岛；其左侧子岛淡出，右侧子岛左移 jump 个槽位
                int newMainOldSubIndex = jump - 1;
                if (oldIndex == newMainOldSubIndex) {
                    remainsVisible = true;
                } else if (oldIndex > newMainOldSubIndex) {
                    int newSlot = oldIndex - jump;
                    remainsVisible = newSlot >= 0 && newSlot < newCount
                            && newSubIslands.get(newSlot) == oldSubIsland;
                }
            } else if (tr.oldMainSubIslandSlot >= 0) {
                // → / 新内容入队：旧主岛插入到子岛槽 oldMainSubIslandSlot，旧子岛依次右移
                int newSlot = oldIndex + 1 + tr.oldMainSubIslandSlot;
                remainsVisible = newSlot < newCount && newSubIslands.get(newSlot) == oldSubIsland;
            }
            if (!remainsVisible && subIslandExit < 0.999F) {
                SubIslandStart customStart = oldSubIslandStart(tr, oldIndex);
                if (customStart != null) {
                    this.drawEntrySubIslandWithRing(graphics, oldSubIsland, customStart.centerX(), customStart.centerY(),
                            customStart.diameter() * (1.0F - subIslandExit),
                            customStart.alpha() * (1.0F - subIslandExit), now, background);
                } else {
                    float cx = subIslandSlotCenterX(oldIndex, oldW, oldH);
                    float cy = oldH / 2.0F;
                    float drawSize = oldH * (1.0F - subIslandExit);
                    this.drawEntrySubIslandWithRing(graphics, oldSubIsland, cx, cy, drawSize, 1.0F - subIslandExit,
                            now, background);
                }
            }
        }

        // 仍然可见的旧子岛：从旧槽位移动到新槽位
        if (tr.towardRight) {
            for (int oldIndex = jump; oldIndex < oldCount; oldIndex++) {
                int newSlot = oldIndex - jump;
                if (newSlot >= newCount) {
                    break;
                }
                AreaEntry entry = tr.oldSubIslands.get(oldIndex);
                if (newSubIslands.get(newSlot) == entry) {
                    this.drawTransitionSubIslandMove(graphics, entry, oldIndex, newSlot, oldW, oldH, newW, newH, t,
                            now, background);
                }
            }
        } else if (tr.oldMainSubIslandSlot >= 0) {
            for (int oldIndex = 0; oldIndex < oldCount; oldIndex++) {
                int newSlot = oldIndex + 1 + tr.oldMainSubIslandSlot;
                if (newSlot >= newCount) {
                    break;
                }
                AreaEntry entry = tr.oldSubIslands.get(oldIndex);
                if (newSubIslands.get(newSlot) == entry) {
                    SubIslandStart customStart = oldSubIslandStart(tr, oldIndex);
                    if (customStart != null) {
                        this.drawTransitionSubIslandMoveFrom(graphics, entry, customStart, newSlot, newW, newH, t,
                                now, background);
                    } else {
                        this.drawTransitionSubIslandMove(graphics, entry, oldIndex, newSlot, oldW, oldH, newW, newH, t,
                                now, background);
                    }
                }
            }
        }

        // 新出现的子岛：在目标位置缩放淡入
        for (int newIndex = 0; newIndex < newCount; newIndex++) {
            AreaEntry entry = newSubIslands.get(newIndex);
            boolean mapped = false;
            if (tr.towardRight) {
                int oldIndex = newIndex + jump;
                mapped = oldIndex < oldCount && tr.oldSubIslands.get(oldIndex) == entry;
            } else if (tr.oldMainSubIslandSlot >= 0) {
                if (newIndex == tr.oldMainSubIslandSlot) {
                    // 旧主岛由主岛变形动画画成子岛，这里不重复绘制
                    mapped = entry == tr.oldMain;
                } else {
                    int oldIndex = newIndex - 1 - tr.oldMainSubIslandSlot;
                    mapped = oldIndex >= 0 && oldIndex < oldCount && tr.oldSubIslands.get(oldIndex) == entry;
                }
            }
            if (mapped) {
                continue;
            }
            float drawSize = newH * (0.75F + 0.25F * t);
            this.drawEntrySubIslandWithRing(graphics, entry, subIslandSlotCenterX(newIndex, newW, newH), newH / 2.0F,
                    drawSize, t, now, background);
        }
    }

    @Nullable
    private static SubIslandStart oldSubIslandStart(Transition tr, int oldIndex) {
        if (tr.oldSubIslandStarts == null || oldIndex < 0 || oldIndex >= tr.oldSubIslandStarts.size()) {
            return null;
        }
        return tr.oldSubIslandStarts.get(oldIndex);
    }

    private void drawTransitionSubIslandMoveFrom(GuiGraphics graphics, AreaEntry entry, SubIslandStart start,
                                                float newSlot, float newW, float newH, float t,
                                                long now, int background) {
        float newX = subIslandSlotCenterX(newSlot, newW, newH);
        float newY = newH / 2.0F;
        float centerX = AreaDraw.lerp(start.centerX(), newX, t);
        float centerY = AreaDraw.lerp(start.centerY(), newY, t);
        float diameter = AreaDraw.lerp(start.diameter(), newH, t);
        float alpha = AreaDraw.lerp(start.alpha(), 1.0F, t);
        this.drawEntrySubIslandWithRing(graphics, entry, centerX, centerY, diameter, alpha, now, background);
    }

    private void drawTransitionSubIslandMove(GuiGraphics graphics, AreaEntry entry, float oldSlot, float newSlot,
                                       float oldW, float oldH, float newW, float newH, float t,
                                       long now, int background) {
        float oldX = subIslandSlotCenterX(oldSlot, oldW, oldH);
        float newX = subIslandSlotCenterX(newSlot, newW, newH);
        float oldY = oldH / 2.0F;
        float newY = newH / 2.0F;
        float diameter = AreaDraw.lerp(oldH, newH, t);
        this.drawEntrySubIslandWithRing(graphics, entry, AreaDraw.lerp(oldX, newX, t), AreaDraw.lerp(oldY, newY, t),
                diameter, 1.0F, now, background);
    }

    /**
     * 计算转场坐标中某个子岛槽位的中心 X；转场中的主岛以 x=0 为中心，
     * 因此槽位要从主岛右边缘（mainWidth / 2）开始排。
     */
    private static float subIslandSlotCenterX(float slot, float mainWidth, float subIslandDiameter) {
        return mainWidth / 2.0F + SUB_ISLAND_GAP + subIslandDiameter / 2.0F + slot * (subIslandDiameter + SUB_ISLAND_GAP);
    }

    private static float subIslandIconShift(float subIslandDiameter) {
        float subIslandIconLeft = subIslandDiameter * (((COMPACT_REFERENCE_HEIGHT - COMPACT_ICON_SIZE) / 2.0F)
                / COMPACT_REFERENCE_HEIGHT);
        return subIslandIconLeft - MAIN_ICON_INSET;
    }

    private void drawCompactEntry(GuiGraphics graphics, AreaEntry entry, float left, float top, float width,
                                  float height, float alpha, float contentShiftX, float subIslandMorph, long now,
                                  float renderCenterX, float renderTop, float scale, int background) {
        if (width <= 0.1F || height <= 0.1F || alpha <= 0.001F) {
            return;
        }
        int bgAlpha = Math.round(((background >>> 24) & 0xFF) * alpha);
        if (bgAlpha > 0) {
            int color = (bgAlpha << 24) | (background & 0x00FFFFFF);
            drawIslandBackground(graphics, left, top, width, height, Math.min(width, height) / 2.0F,
                    color, this.safeBorderColor(entry.content), alpha);
        }

        int clipLeft = Mth.floor(renderCenterX + left * scale);
        int clipTop = Mth.floor(renderTop + top * scale);
        int clipRight = Mth.ceil(renderCenterX + (left + width) * scale);
        int clipBottom = Mth.ceil(renderTop + (top + height) * scale);
        if (clipRight <= clipLeft || clipBottom <= clipTop) {
            return;
        }

        graphics.enableScissor(clipLeft, clipTop, clipRight, clipBottom);
        try {
            graphics.pose().pushPose();
            graphics.pose().translate(left + contentShiftX, top, 0.0F);
            this.canvas.prepare(graphics, width, height, false, 0.0F, entry.ageMs(now), 1.0F, 0.0F, alpha,
                    subIslandMorph);
            try {
                entry.content.render(this.canvas);
            } catch (RuntimeException e) {
                this.logContentError(entry.content, CALLBACK_RENDER, "render", e);
            }
            graphics.pose().popPose();
        } finally {
            graphics.disableScissor();
        }
    }

    /** 调试用：打印当前状态。 */
    String debugSummary() {
        AreaEntry main = this.mainEntry();
        ResourceLocation id = main == null ? null : main.id;
        return "AreaManager{active=" + id + ", entries=" + this.entries.size()
                + ", selected=" + this.selected + ", expanded=" + this.expanded + ", exiting=" + this.exiting
                + ", locked=" + (this.mainLocked ? String.valueOf(this.lockedMainId) : "false")
                + ", transition=" + (this.transition == null ? "none"
                : (this.transition.towardRight ? "left" : "right"))
                + "}";
    }
}
