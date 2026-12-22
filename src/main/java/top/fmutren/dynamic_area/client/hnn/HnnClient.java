package top.fmutren.dynamic_area.client.hnn;

import dev.shadowsoffire.hostilenetworks.Hostile;
import dev.shadowsoffire.hostilenetworks.HostileNetworks;
import dev.shadowsoffire.hostilenetworks.data.DataModelInstance;
import dev.shadowsoffire.hostilenetworks.data.ModelTierRegistry;
import dev.shadowsoffire.hostilenetworks.item.DeepLearnerItem;
import java.lang.reflect.Method;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.items.ComponentItemHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import top.fmutren.dynamic_area.Config;
import top.fmutren.dynamic_area.DynamicArea;
import top.fmutren.dynamic_area.api.DynamicAreaApi;

/**
 * 把敌对神经网络（HNN）的 Deep Learner 左上角 HUD 替换为灵动领域岛：
 * 学习机内每个有效数据模型对应一座岛，图标使用模型物品（含对应模拟模型）。
 */
@OnlyIn(Dist.CLIENT)
public final class HnnClient {
    private static final Logger LOGGER = LoggerFactory.getLogger("DynamicArea/HNN");
    private static final int SLOT_COUNT = 4;
    private static final ResourceLocation DEEP_LEARNER_LAYER = HostileNetworks.loc("deep_learner");
    private static HnnClient instance;
    private static Method curiosGetDeepLearner;
    private static boolean curiosLookupFailed;

    private final HnnModelAreaContent[] contents = new HnnModelAreaContent[SLOT_COUNT];
    private boolean interceptHud;

    private HnnClient() {
    }

    public static void init() {
        if (instance != null) {
            return;
        }
        instance = new HnnClient();
        NeoForge.EVENT_BUS.register(instance);
        LOGGER.info("敌对神经网络（HNN）学习机岛兼容已启用");
    }

    @SubscribeEvent
    public void onClientTick(ClientTickEvent.Post event) {
        try {
            this.tick();
        } catch (RuntimeException | LinkageError e) {
            LOGGER.error("处理敌对神经网络学习机岛时出错", e);
        }
    }

    @SubscribeEvent
    public void onRenderGuiLayer(RenderGuiLayerEvent.Pre event) {
        if (!this.interceptHud || !DEEP_LEARNER_LAYER.equals(event.getName())) {
            return;
        }
        var screen = Minecraft.getInstance().screen;
        if (screen != null && (!Config.values().globalAreaDisplay || screen.isPauseScreen())) {
            // 当前界面不会绘制灵动领域时，保留 HNN 原 HUD（例如关闭全局显示时的聊天界面）。
            return;
        }
        event.setCanceled(true);
    }

    private void tick() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || minecraft.player == null) {
            this.clearWithoutRemoval();
            return;
        }
        if (!Config.values().enabled || !Config.values().hostileNeuralNetworksIntegration
                || ModelTierRegistry.INSTANCE.getValues().isEmpty()) {
            this.interceptHud = false;
            this.removeTracked();
            return;
        }
        ItemStack learner = findDeepLearner(minecraft.player);
        if (learner.isEmpty()) {
            this.interceptHud = false;
            this.removeTracked();
            return;
        }

        ComponentItemHandler handler = DeepLearnerItem.getItemHandler(learner);
        boolean anyModel = false;
        // 逆序创建/更新，使槽位 0 最后上岛并位于最左（主岛），与学习机内的模型顺序一致。
        for (int slot = SLOT_COUNT - 1; slot >= 0; slot--) {
            ItemStack modelStack = handler.getStackInSlot(slot);
            boolean valid = !modelStack.isEmpty()
                    && new DataModelInstance(modelStack, 0).isValid();
            if (!valid) {
                this.removeSlot(slot);
                continue;
            }
            anyModel = true;
            HnnModelAreaContent content = this.contents[slot];
            if (content != null && !DynamicAreaApi.isShowing(content.id())) {
                this.contents[slot] = content = null;
            }
            if (content == null) {
                content = new HnnModelAreaContent(idForSlot(slot), modelStack);
                this.contents[slot] = content;
                DynamicAreaApi.show(content);
            } else {
                content.update(modelStack);
            }
        }
        this.interceptHud = anyModel;
    }

    private void removeSlot(int slot) {
        HnnModelAreaContent content = this.contents[slot];
        if (content == null) {
            return;
        }
        if (DynamicAreaApi.remove(content.id()) || !DynamicAreaApi.isShowing(content.id())) {
            this.contents[slot] = null;
        }
    }

    private void removeTracked() {
        for (int slot = 0; slot < SLOT_COUNT; slot++) {
            this.removeSlot(slot);
        }
    }

    private void clearWithoutRemoval() {
        for (int slot = 0; slot < SLOT_COUNT; slot++) {
            this.contents[slot] = null;
        }
        this.interceptHud = false;
    }

    private static ResourceLocation idForSlot(int slot) {
        return DynamicArea.id("hostilenetworks/model_" + slot);
    }

    private static ItemStack findDeepLearner(Player player) {
        ItemStack stack = player.getMainHandItem();
        if (stack.is(Hostile.Items.DEEP_LEARNER)) {
            return stack;
        }
        stack = player.getOffhandItem();
        if (stack.is(Hostile.Items.DEEP_LEARNER)) {
            return stack;
        }
        if (!ModList.get().isLoaded("curios") || curiosLookupFailed) {
            return ItemStack.EMPTY;
        }
        try {
            if (curiosGetDeepLearner == null) {
                Class<?> clazz = Class.forName("dev.shadowsoffire.hostilenetworks.curios.CuriosCompat");
                curiosGetDeepLearner = clazz.getMethod("getDeepLearner", Player.class);
            }
            Object value = curiosGetDeepLearner.invoke(null, player);
            if (value instanceof ItemStack curiosStack && curiosStack.is(Hostile.Items.DEEP_LEARNER)) {
                return curiosStack;
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            curiosLookupFailed = true;
            LOGGER.warn("无法读取 Curios 槽位中的生物学习机", e);
        }
        return ItemStack.EMPTY;
    }
}
