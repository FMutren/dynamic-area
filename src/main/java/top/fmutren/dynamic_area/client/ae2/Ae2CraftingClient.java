package top.fmutren.dynamic_area.client.ae2;

import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.client.gui.me.common.FinishedJobToast;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.toasts.Toast;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ToastAddEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.NetworkRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import top.fmutren.dynamic_area.Config;
import top.fmutren.dynamic_area.ae2.Ae2CraftingProgressPayload;
import top.fmutren.dynamic_area.ae2.Ae2CraftingProgressPayload.Detail;
import top.fmutren.dynamic_area.ae2.Ae2CraftingProgressPayload.Result;
import top.fmutren.dynamic_area.ae2.Ae2CraftingProgressPayload.Task;
import top.fmutren.dynamic_area.ae2.Ae2CraftingRequestPayload;
import top.fmutren.dynamic_area.ae2.Ae2TerminalItems;
import top.fmutren.dynamic_area.api.DynamicAreaApi;
import top.fmutren.dynamic_area.client.ClientAreaInternals;

/**
 * AE2 合成岛客户端逻辑。
 * <ul>
 *     <li>玩家携带 AE2 终端且服务端提供可选同步通道时，每 0.5 秒查询一次正在运行的合成进度；
 *         步骤只在当前主岛打开详细界面时随查询请求获取；</li>
 *     <li>服务端没有可选通道时，不显示正在合成的岛，只拦截 AE2 原版的任务完成提醒
 *         （{@link FinishedJobToast}）并改成岛上的“已完成”提醒；</li>
 *     <li>玩家不再携带 AE2 终端、关闭配置或离开世界时，移除所有 AE2 合成岛。</li>
 * </ul>
 */
@OnlyIn(Dist.CLIENT)
public final class Ae2CraftingClient {
    private static final Logger LOGGER = LoggerFactory.getLogger("DynamicArea/AE2Client");
    private static final int REQUEST_INTERVAL_TICKS = 10;
    private static final Field FINISHED_TOAST_WHAT = findToastKeyField();

    private static Ae2CraftingClient instance;

    private final Map<UUID, Ae2CraftingAreaContent> activeTasks = new HashMap<>();
    private final Map<ResourceLocation, Ae2CraftingAreaContent> completedIslands = new HashMap<>();
    private int ticksSinceRequest;
    private UUID lastDetailRequest;
    private boolean hadTerminal;

    private Ae2CraftingClient() {
    }

    public static void init() {
        if (instance != null) {
            return;
        }
        instance = new Ae2CraftingClient();
        NeoForge.EVENT_BUS.register(instance);
        LOGGER.info("AE2 合成任务岛兼容已启用");
    }

    public static void handleProgress(Ae2CraftingProgressPayload payload) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft == null) {
            return;
        }
        if (!minecraft.isSameThread()) {
            minecraft.execute(() -> {
                if (instance != null) {
                    instance.process(payload);
                }
            });
            return;
        }
        if (instance != null) {
            instance.process(payload);
        }
    }

    private static Field findToastKeyField() {
        try {
            for (Field field : FinishedJobToast.class.getDeclaredFields()) {
                if (AEKey.class.isAssignableFrom(field.getType())) {
                    field.setAccessible(true);
                    return field;
                }
            }
        } catch (RuntimeException e) {
            LOGGER.error("无法读取 AE2 完成提醒的物品字段", e);
        }
        return null;
    }

    @SubscribeEvent
    public void onClientTick(ClientTickEvent.Post event) {
        try {
            this.tickClient();
        } catch (RuntimeException | LinkageError e) {
            LOGGER.error("AE2 合成任务岛客户端 tick 异常", e);
        }
    }

    private void tickClient() {
        Minecraft minecraft = Minecraft.getInstance();
        LocalPlayer player = minecraft.player;
        if (player == null || minecraft.level == null || minecraft.getConnection() == null) {
            this.clearState();
            return;
        }
        if (!Config.values().enabled || !Config.values().ae2CraftingIntegration) {
            this.removeAllIslands();
            this.hadTerminal = false;
            return;
        }

        this.pruneCompletedIslands();
        boolean terminal = Ae2TerminalItems.hasTerminal(player);
        if (!terminal) {
            if (this.hadTerminal || !this.activeTasks.isEmpty() || !this.completedIslands.isEmpty()) {
                this.removeAllIslands();
            }
            this.hadTerminal = false;
            this.ticksSinceRequest = 0;
            this.lastDetailRequest = null;
            return;
        }

        boolean gainedTerminal = !this.hadTerminal;
        this.hadTerminal = true;
        boolean channelAvailable = NetworkRegistry.hasChannel(minecraft.getConnection(),
                Ae2CraftingRequestPayload.TYPE.id());
        if (!channelAvailable) {
            // 没有服务端可选通道时不显示正在合成的任务；完成提醒仍由 Toast 拦截路径处理。
            this.removeActiveIslands();
            this.ticksSinceRequest = 0;
            this.lastDetailRequest = null;
            return;
        }

        this.ensureActiveIslandsVisible();
        UUID detailJob = this.currentDetailJobId();
        this.ticksSinceRequest++;
        boolean detailChanged = !Objects.equals(detailJob, this.lastDetailRequest);
        if (gainedTerminal || detailChanged || this.ticksSinceRequest >= REQUEST_INTERVAL_TICKS) {
            this.ticksSinceRequest = 0;
            this.lastDetailRequest = detailJob;
            PacketDistributor.sendToServer(new Ae2CraftingRequestPayload(detailJob));
        }
    }

    @SubscribeEvent
    public void onToastAdd(ToastAddEvent event) {
        try {
            this.interceptCompletedToast(event);
        } catch (RuntimeException | LinkageError e) {
            LOGGER.error("拦截 AE2 完成提醒失败", e);
        }
    }

    private void interceptCompletedToast(ToastAddEvent event) {
        if (!Config.values().enabled || !Config.values().ae2CraftingIntegration) {
            return;
        }
        Toast toast = event.getToast();
        if (!(toast instanceof FinishedJobToast)) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        LocalPlayer player = minecraft.player;
        if (player == null || minecraft.level == null) {
            return;
        }
        // 这个提醒本身就是 AE2 在其“完成任务需携带终端”判定通过后生成的；
        // 因此这里不再重复用本模组的终端判定，直接按 AE2 的判定结果处理。
        AEKey what = this.toastKey(toast);
        if (what == null) {
            return;
        }
        event.setCanceled(true);

        // 有服务端通道时由服务端返回的完成结果负责切换“已完成”岛，
        // 这里只负责隐藏原版提醒，避免两处同时弹出。
        if (minecraft.getConnection() != null && NetworkRegistry.hasChannel(
                minecraft.getConnection(), Ae2CraftingRequestPayload.TYPE.id())) {
            return;
        }

        // 无服务端通道：不显示正在合成的任务，只把这个完成提醒转换为岛上的“已完成”提醒。
        ResourceLocation keyId = what.getId();
        String itemId = keyId == null ? "" : keyId.toString();
        String itemName = what.getDisplayName().getString();
        UUID syntheticJobId = UUID.randomUUID();
        ResourceLocation islandId = Ae2CraftingAreaContent.islandId(syntheticJobId);
        Ae2CraftingAreaContent completed = Ae2CraftingAreaContent.completed(
                islandId, syntheticJobId, iconOf(what), itemId, itemName);
        this.pruneCompletedIslands();
        this.completedIslands.put(islandId, completed);
        DynamicAreaApi.show(completed);
    }

    private void process(Ae2CraftingProgressPayload payload) {
        Minecraft minecraft = Minecraft.getInstance();
        LocalPlayer player = minecraft.player;
        if (player == null || minecraft.level == null) {
            return;
        }
        if (!Config.values().enabled || !Config.values().ae2CraftingIntegration || !Ae2TerminalItems.hasTerminal(player)) {
            return;
        }
        this.pruneCompletedIslands();
        Set<UUID> resultIds = new HashSet<>();

        for (Result result : payload.results()) {
            UUID jobId = result.jobId();
            resultIds.add(jobId);
            ResourceLocation islandId = Ae2CraftingAreaContent.islandId(jobId);
            this.activeTasks.remove(jobId);
            if (result.finished()) {
                Ae2CraftingAreaContent completed = Ae2CraftingAreaContent.completed(
                        islandId, jobId, result.icon(), result.itemId(), result.itemName());
                this.completedIslands.put(islandId, completed);
                if (!DynamicAreaApi.replace(completed)) {
                    DynamicAreaApi.show(completed);
                }
            } else {
                this.completedIslands.remove(islandId);
                DynamicAreaApi.removeImmediately(islandId);
            }
        }

        Set<UUID> activeIds = new HashSet<>();
        for (Task task : payload.tasks()) {
            UUID jobId = task.jobId();
            activeIds.add(jobId);
            if (resultIds.contains(jobId)) {
                continue;
            }
            ResourceLocation islandId = Ae2CraftingAreaContent.islandId(jobId);
            if (this.completedIslands.containsKey(islandId)) {
                continue;
            }
            Ae2CraftingAreaContent content = this.activeTasks.get(jobId);
            if (content == null) {
                content = Ae2CraftingAreaContent.active(islandId, jobId, task.icon(),
                        task.itemId(), task.itemName(), task.requestedAmount(), task.progress(), task.suspended());
                this.activeTasks.put(jobId, content);
                DynamicAreaApi.show(content);
            } else {
                content.updateProgress(task.icon(), task.itemId(), task.itemName(),
                        task.requestedAmount(), task.progress(), task.suspended());
                ClientAreaInternals.ensureShowing(content);
            }
        }

        for (Iterator<Map.Entry<UUID, Ae2CraftingAreaContent>> iterator =
             this.activeTasks.entrySet().iterator(); iterator.hasNext(); ) {
            Map.Entry<UUID, Ae2CraftingAreaContent> entry = iterator.next();
            if (!activeIds.contains(entry.getKey())) {
                iterator.remove();
                DynamicAreaApi.removeImmediately(entry.getValue().id());
            }
        }

        Detail detail = payload.detail();
        if (detail != null) {
            Ae2CraftingAreaContent content = this.activeTasks.get(detail.jobId());
            if (content != null) {
                content.setDetail(detail.steps(), detail.totalSteps());
            }
        }
    }

    private void ensureActiveIslandsVisible() {
        for (Ae2CraftingAreaContent content : this.activeTasks.values()) {
            // 外部 clear()/remove() 清掉实际界面后，仍在进行的合成任务下一 tick 自动重建。
            ClientAreaInternals.ensureShowing(content);
        }
    }

    private UUID currentDetailJobId() {
        if (!DynamicAreaApi.isExpanded()) {
            return null;
        }
        for (Map.Entry<UUID, Ae2CraftingAreaContent> entry : this.activeTasks.entrySet()) {
            if (entry.getValue().isActive() && DynamicAreaApi.isMain(entry.getValue().id())) {
                return entry.getKey();
            }
        }
        return null;
    }

    private void pruneCompletedIslands() {
        Iterator<Map.Entry<ResourceLocation, Ae2CraftingAreaContent>> iterator =
                this.completedIslands.entrySet().iterator();
        while (iterator.hasNext()) {
            if (!DynamicAreaApi.isShowing(iterator.next().getKey())) {
                iterator.remove();
            }
        }
    }

    private void removeActiveIslands() {
        if (!this.activeTasks.isEmpty()) {
            List<ResourceLocation> ids = new ArrayList<>(this.activeTasks.size());
            for (Ae2CraftingAreaContent content : this.activeTasks.values()) {
                ids.add(content.id());
            }
            this.activeTasks.clear();
            for (ResourceLocation id : ids) {
                DynamicAreaApi.removeImmediately(id);
            }
        }
        this.lastDetailRequest = null;
        this.ticksSinceRequest = 0;
    }

    private void removeAllIslands() {
        this.removeActiveIslands();
        if (!this.completedIslands.isEmpty()) {
            List<ResourceLocation> ids = new ArrayList<>(this.completedIslands.keySet());
            this.completedIslands.clear();
            for (ResourceLocation id : ids) {
                DynamicAreaApi.removeImmediately(id);
            }
        }
        this.lastDetailRequest = null;
        this.ticksSinceRequest = 0;
    }

    private void clearState() {
        this.removeAllIslands();
        this.hadTerminal = false;
    }

    private AEKey toastKey(Toast toast) {
        if (FINISHED_TOAST_WHAT == null) {
            return null;
        }
        try {
            Object value = FINISHED_TOAST_WHAT.get(toast);
            return value instanceof AEKey key ? key : null;
        } catch (IllegalAccessException e) {
            LOGGER.error("读取 AE2 完成提醒物品失败", e);
            return null;
        }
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
}
