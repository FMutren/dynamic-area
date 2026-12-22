package top.fmutren.dynamic_area.ae2;

import appeng.api.features.IPlayerRegistry;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.networking.crafting.CraftingJobStatus;
import appeng.api.networking.crafting.ICraftingCPU;
import appeng.api.networking.crafting.ICraftingLink;
import appeng.api.networking.crafting.ICraftingService;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.execution.CraftingCpuLogic;
import appeng.crafting.execution.ExecutingCraftingJob;
import appeng.items.tools.powered.WirelessTerminalItem;
import appeng.me.cluster.implementations.CraftingCPUCluster;
import appeng.menu.me.common.MEStorageMenu;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import top.fmutren.dynamic_area.ae2.Ae2CraftingProgressPayload.Detail;
import top.fmutren.dynamic_area.ae2.Ae2CraftingProgressPayload.Result;
import top.fmutren.dynamic_area.ae2.Ae2CraftingProgressPayload.Step;
import top.fmutren.dynamic_area.ae2.Ae2CraftingProgressPayload.Task;

/**
 * 可选服务端同步（仅在服务端同时安装本模组与 AE2 时加载）。
 * 只读取任务发起者本人、且玩家当前携带 AE2 终端的合成任务；进度随每次查询同步，
 * 详细步骤仅在客户端打开详细界面并请求时计算。
 */
public final class Ae2CraftingServer {
    private static final Logger LOGGER = LoggerFactory.getLogger("DynamicArea/AE2Server");
    private static final Map<UUID, PlayerState> STATES = new HashMap<>();
    private static final int MAX_GRIDS_PER_PLAYER = 8;
    private static final int MAX_DETAIL_STEPS = 32;
    private static final long STALE_TASK_GRACE_MS = 3000L;

    private static final Field JOB_FIELD;
    private static final Field PLAYER_ID_FIELD;
    private static boolean listenersRegistered;

    static {
        Field job = null;
        Field playerId = null;
        try {
            job = CraftingCpuLogic.class.getDeclaredField("job");
            job.setAccessible(true);
            playerId = ExecutingCraftingJob.class.getDeclaredField("playerId");
            playerId.setAccessible(true);
        } catch (ReflectiveOperationException | RuntimeException e) {
            LOGGER.error("无法读取 AE2 合成任务内部字段，AE2 合成进度同步将不可用", e);
        }
        JOB_FIELD = job;
        PLAYER_ID_FIELD = playerId;
    }

    private Ae2CraftingServer() {
    }

    /** 在收到第一个查询请求时再注册服务端事件监听，避免模组构造阶段提前加载 AE2 内部类。 */
    private static synchronized void ensureListeners() {
        if (listenersRegistered) {
            return;
        }
        listenersRegistered = true;
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                ServerTickEvent.Post.class, Ae2CraftingServer::onServerTick);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                ServerStoppedEvent.class, Ae2CraftingServer::onServerStopped);
    }

    private static void onServerStopped(ServerStoppedEvent event) {
        STATES.clear();
    }

    private static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        int tick = server.getTickCount();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            PlayerState state = STATES.computeIfAbsent(player.getUUID(), ignored -> new PlayerState());
            cacheMenuGrid(player, state);
        }
        if (tick % 10 == 0) {
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                PlayerState state = STATES.get(player.getUUID());
                if (state != null) {
                    cacheWirelessGrids(player, state);
                }
            }
        }
        if (tick % 20 == 0) {
            STATES.keySet().removeIf(uuid -> server.getPlayerList().getPlayer(uuid) == null);
        }
    }

    public static void handleRequest(ServerPlayer player, Ae2CraftingRequestPayload payload) {
        ensureListeners();
        PlayerState state = STATES.computeIfAbsent(player.getUUID(), ignored -> new PlayerState());
        cacheMenuGrid(player, state);
        cacheWirelessGrids(player, state);

        if (!Ae2TerminalItems.hasTerminal(player)) {
            PacketDistributor.sendToPlayer(player,
                    new Ae2CraftingProgressPayload(List.of(), List.of(), null));
            return;
        }

        Map<UUID, ScannedJob> current = scanOwnedJobs(player, state);
        List<Task> tasks = new ArrayList<>();
        List<Result> results = new ArrayList<>();
        Set<UUID> resultIds = new HashSet<>();

        // 先检查上一轮已知但本轮不在 CPU 列表中的任务：通过任务链接区分完成与取消。
        for (Iterator<Map.Entry<UUID, KnownTask>> iterator = state.knownTasks.entrySet().iterator();
             iterator.hasNext(); ) {
            KnownTask known = iterator.next().getValue();
            ScannedJob scanned = current.get(known.jobId);
            if (scanned != null) {
                known.updateFrom(scanned);
                known.missingSinceMs = 0L;
                continue;
            }
            if (sameJobStillOnCpu(known.logic, known.jobId)) {
                // 任务仍在同一个 CPU 上，只是本轮没有从网格扫描到（例如网络暂不可用）：
                // 在宽限期内保留最后一次快照，避免把仍在执行的任务误判为完成。
                long now = System.currentTimeMillis();
                if (known.missingSinceMs == 0L) {
                    known.missingSinceMs = now;
                }
                if (now - known.missingSinceMs > STALE_TASK_GRACE_MS) {
                    iterator.remove();
                }
                continue;
            }
            // 玩家通过终端发起的任务使用独立 CPU 链接：AE2 在成功结束时并不会在链接本身
            // 写入 done 标志（只有取消会写入 canceled），因此这里以 CPU 上任务已消失且未被取消
            // 作为完成判定；带请求者的任务仍兼容其链接自身的 done/canceled 状态。
            boolean done = safeIsDone(known.link);
            boolean cancelled = safeIsCanceled(known.link);
            boolean finished = done || !cancelled;
            results.add(new Result(known.jobId, known.icon, known.itemId, known.itemName,
                    known.requestedAmount, finished));
            resultIds.add(known.jobId);
            iterator.remove();
        }

        // 更新本轮扫描到的任务，并补充仍未结束的旧快照。
        for (ScannedJob scanned : current.values()) {
            KnownTask known = state.knownTasks.get(scanned.jobId);
            if (known == null) {
                known = KnownTask.from(scanned);
                state.knownTasks.put(scanned.jobId, known);
            } else {
                known.updateFrom(scanned);
                known.missingSinceMs = 0L;
            }
            if (!resultIds.contains(scanned.jobId)) {
                tasks.add(known.toTask());
            }
        }
        for (KnownTask known : state.knownTasks.values()) {
            if (current.containsKey(known.jobId) || resultIds.contains(known.jobId)) {
                continue;
            }
            tasks.add(known.toTask());
        }

        Detail detail = null;
        UUID requestedDetail = payload.detailJobId();
        if (requestedDetail != null) {
            ScannedJob scanned = current.get(requestedDetail);
            if (scanned != null) {
                try {
                    detail = buildDetail(scanned);
                } catch (RuntimeException e) {
                    LOGGER.debug("读取 AE2 合成任务步骤失败：{}", e.getMessage());
                }
            }
        }

        PacketDistributor.sendToPlayer(player,
                new Ae2CraftingProgressPayload(List.copyOf(tasks), List.copyOf(results), detail));
    }

    private static void cacheMenuGrid(ServerPlayer player, PlayerState state) {
        if (!(player.containerMenu instanceof MEStorageMenu menu)) {
            return;
        }
        IGridNode node = menu.getGridNode();
        if (node == null) {
            return;
        }
        addGrid(state, node.getGrid());
    }

    private static void cacheWirelessGrids(ServerPlayer player, PlayerState state) {
        for (ItemStack stack : Ae2TerminalItems.terminals(player)) {
            if (!(stack.getItem() instanceof WirelessTerminalItem wireless)) {
                continue;
            }
            try {
                addGrid(state, wireless.getLinkedGrid(stack, player.level(), null));
            } catch (RuntimeException e) {
                LOGGER.debug("查询无线终端链接网络失败：{}", e.getMessage());
            }
        }
    }

    private static void addGrid(PlayerState state, IGrid grid) {
        if (grid == null) {
            return;
        }
        for (IGrid existing : state.grids) {
            if (existing == grid) {
                return;
            }
        }
        state.grids.add(grid);
        while (state.grids.size() > MAX_GRIDS_PER_PLAYER) {
            state.grids.remove(0);
        }
    }

    private static Map<UUID, ScannedJob> scanOwnedJobs(ServerPlayer player, PlayerState state) {
        Map<UUID, ScannedJob> current = new HashMap<>();
        if (JOB_FIELD == null || PLAYER_ID_FIELD == null) {
            return current;
        }
        int playerId = IPlayerRegistry.getPlayerId(player);
        for (IGrid grid : state.grids) {
            try {
                ICraftingService crafting = grid.getCraftingService();
                if (crafting == null) {
                    continue;
                }
                for (ICraftingCPU cpu : crafting.getCpus()) {
                    if (!(cpu instanceof CraftingCPUCluster cluster)) {
                        continue;
                    }
                    CraftingCpuLogic logic = cluster.craftingLogic;
                    if (logic == null || !logic.hasJob() || !isOwnedBy(logic, playerId)) {
                        continue;
                    }
                    ICraftingLink link = logic.getLastLink();
                    CraftingJobStatus status = cpu.getJobStatus();
                    if (link == null || status == null || status.crafting() == null) {
                        continue;
                    }
                    GenericStack target = status.crafting();
                    AEKey what = target.what();
                    if (what == null) {
                        continue;
                    }
                    UUID jobId = link.getCraftingID();
                    if (jobId == null || current.containsKey(jobId)) {
                        continue;
                    }
                    float progress = status.totalItems() > 0L
                            ? clamp01((float) ((double) status.progress() / (double) status.totalItems()))
                            : 0.0F;
                    current.put(jobId, new ScannedJob(
                            jobId,
                            iconOf(what),
                            what.getId().toString(),
                            what.getDisplayName().getString(),
                            target.amount(),
                            progress,
                            logic.isJobSuspended(),
                            logic,
                            link));
                }
            } catch (RuntimeException e) {
                LOGGER.debug("读取 AE2 合成 CPU 失败：{}", e.getMessage());
            }
        }
        return current;
    }

    private static boolean isOwnedBy(CraftingCpuLogic logic, int aePlayerId) {
        try {
            Object job = JOB_FIELD.get(logic);
            if (job == null) {
                return false;
            }
            Object owner = PLAYER_ID_FIELD.get(job);
            return owner instanceof Integer ownerId && ownerId == aePlayerId;
        } catch (IllegalAccessException e) {
            return false;
        }
    }

    private static boolean sameJobStillOnCpu(CraftingCpuLogic logic, UUID jobId) {
        if (logic == null) {
            return false;
        }
        try {
            ICraftingLink current = logic.getLastLink();
            return current != null && jobId.equals(current.getCraftingID());
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static boolean safeIsDone(ICraftingLink link) {
        try {
            return link != null && link.isDone();
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static boolean safeIsCanceled(ICraftingLink link) {
        try {
            return link != null && link.isCanceled();
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static Detail buildDetail(ScannedJob job) {
        List<StepData> collected = new ArrayList<>();
        KeyCounter all = new KeyCounter();
        job.logic.getAllItems(all);
        for (var entry : all) {
            AEKey what = entry.getKey();
            long stored = job.logic.getStored(what);
            long active = job.logic.getWaitingFor(what);
            long pending = job.logic.getPendingOutputs(what);
            if (stored <= 0L && active <= 0L && pending <= 0L) {
                continue;
            }
            collected.add(new StepData(
                    iconOf(what),
                    what.getId().toString(),
                    what.getDisplayName().getString(),
                    stored,
                    active,
                    pending));
        }
        collected.sort(Comparator
                .comparingLong((StepData step) -> step.active + step.pending).reversed()
                .thenComparing(Comparator.comparingLong((StepData step) -> step.stored).reversed())
                .thenComparing(step -> step.itemId));
        int total = collected.size();
        List<Step> steps = new ArrayList<>(Math.min(total, MAX_DETAIL_STEPS));
        for (int i = 0; i < total && i < MAX_DETAIL_STEPS; i++) {
            StepData data = collected.get(i);
            steps.add(new Step(data.icon, data.itemId, data.itemName, data.stored, data.active, data.pending));
        }
        return new Detail(job.jobId, total, List.copyOf(steps));
    }

    private static ItemStack iconOf(AEKey what) {
        if (what instanceof AEItemKey itemKey) {
            try {
                return itemKey.toStack(1);
            } catch (RuntimeException ignored) {
                return ItemStack.EMPTY;
            }
        }
        return ItemStack.EMPTY;
    }

    private static float clamp01(float value) {
        if (!Float.isFinite(value)) {
            return 0.0F;
        }
        return Math.max(0.0F, Math.min(1.0F, value));
    }

    private static final class PlayerState {
        private final List<IGrid> grids = new ArrayList<>();
        private final Map<UUID, KnownTask> knownTasks = new HashMap<>();
    }

    private static final class ScannedJob {
        private final UUID jobId;
        private final ItemStack icon;
        private final String itemId;
        private final String itemName;
        private final long requestedAmount;
        private final float progress;
        private final boolean suspended;
        private final CraftingCpuLogic logic;
        private final ICraftingLink link;

        private ScannedJob(UUID jobId, ItemStack icon, String itemId, String itemName, long requestedAmount,
                           float progress, boolean suspended, CraftingCpuLogic logic, ICraftingLink link) {
            this.jobId = jobId;
            this.icon = icon;
            this.itemId = itemId;
            this.itemName = itemName;
            this.requestedAmount = requestedAmount;
            this.progress = progress;
            this.suspended = suspended;
            this.logic = logic;
            this.link = link;
        }
    }

    private static final class StepData {
        private final ItemStack icon;
        private final String itemId;
        private final String itemName;
        private final long stored;
        private final long active;
        private final long pending;

        private StepData(ItemStack icon, String itemId, String itemName, long stored, long active, long pending) {
            this.icon = icon;
            this.itemId = itemId;
            this.itemName = itemName;
            this.stored = stored;
            this.active = active;
            this.pending = pending;
        }
    }

    private static final class KnownTask {
        private final UUID jobId;
        private ItemStack icon;
        private String itemId;
        private String itemName;
        private long requestedAmount;
        private float progress;
        private boolean suspended;
        private ICraftingLink link;
        private CraftingCpuLogic logic;
        private long missingSinceMs;

        private KnownTask(UUID jobId, ItemStack icon, String itemId, String itemName, long requestedAmount,
                          float progress, boolean suspended, ICraftingLink link, CraftingCpuLogic logic) {
            this.jobId = jobId;
            this.icon = icon;
            this.itemId = itemId;
            this.itemName = itemName;
            this.requestedAmount = requestedAmount;
            this.progress = progress;
            this.suspended = suspended;
            this.link = link;
            this.logic = logic;
        }

        private static KnownTask from(ScannedJob scanned) {
            return new KnownTask(scanned.jobId, scanned.icon, scanned.itemId, scanned.itemName,
                    scanned.requestedAmount, scanned.progress, scanned.suspended, scanned.link, scanned.logic);
        }

        private void updateFrom(ScannedJob scanned) {
            this.icon = scanned.icon;
            this.itemId = scanned.itemId;
            this.itemName = scanned.itemName;
            this.requestedAmount = scanned.requestedAmount;
            this.progress = scanned.progress;
            this.suspended = scanned.suspended;
            this.link = scanned.link;
            this.logic = scanned.logic;
        }

        private Task toTask() {
            return new Task(this.jobId, this.icon, this.itemId, this.itemName,
                    this.requestedAmount, this.progress, this.suspended);
        }
    }
}
