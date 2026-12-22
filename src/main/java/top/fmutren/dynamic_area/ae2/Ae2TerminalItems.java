package top.fmutren.dynamic_area.ae2;

import appeng.items.tools.powered.WirelessTerminalItem;
import appeng.util.SearchInventoryEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * 判断玩家是否携带 AE2 终端：包括无线终端、无线合成终端，以及 AE2 的各类终端部件物品
 * （ME 终端、合成终端、模式编码终端、模式访问终端）。仅在安装了 AE2 时加载。
 * <p>
 * 物品查找复用 AE2 自己的 {@link SearchInventoryEvent#getItems(Player)}；
 * AE2 的合成完成提醒「需携带终端」判定也使用这个事件，因此装在 Curios 等饰品栏位中的终端
 * 会与其他模组通过该事件扩展的物品栏一起被识别。
 */
public final class Ae2TerminalItems {
    private static final Map<Item, Boolean> CACHE = new ConcurrentHashMap<>();

    private Ae2TerminalItems() {
    }

    public static boolean isTerminal(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        return CACHE.computeIfAbsent(stack.getItem(), Ae2TerminalItems::isTerminalItem);
    }

    private static boolean isTerminalItem(Item item) {
        if (item instanceof WirelessTerminalItem) {
            return true;
        }
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(item);
        return "ae2".equals(id.getNamespace()) && id.getPath().contains("terminal");
    }

    /** 玩家物品栏（含副手、Curios 等由 AE2 搜索事件扩展的栏位）中是否有 AE2 终端。 */
    public static boolean hasTerminal(Player player) {
        if (player == null) {
            return false;
        }
        // 常规物品栏和副手先查，避免在常见情况下每次 tick 都触发 AE2 的搜索事件。
        for (ItemStack stack : player.getInventory().items) {
            if (isTerminal(stack)) {
                return true;
            }
        }
        for (ItemStack stack : player.getInventory().offhand) {
            if (isTerminal(stack)) {
                return true;
            }
        }
        for (ItemStack stack : searchedStacks(player)) {
            if (isTerminal(stack)) {
                return true;
            }
        }
        return false;
    }

    /** 收集玩家携带的终端物品，用于查找无线终端对应的网络。 */
    public static List<ItemStack> terminals(Player player) {
        List<ItemStack> result = new ArrayList<>();
        if (player == null) {
            return result;
        }
        for (ItemStack stack : searchedStacks(player)) {
            if (isTerminal(stack)) {
                result.add(stack);
            }
        }
        for (ItemStack stack : player.getInventory().offhand) {
            if (isTerminal(stack)) {
                result.add(stack);
            }
        }
        return result;
    }

    /**
     * AE2 的 {@code SearchInventoryEvent} 默认会加入 36 格物品栏以及 Curios 饰品栏位；
     * 其他模组也可以通过该事件扩展搜索范围。异常时退回只扫描普通物品栏。
     */
    private static List<ItemStack> searchedStacks(Player player) {
        try {
            return SearchInventoryEvent.getItems(player);
        } catch (RuntimeException e) {
            return player.getInventory().items;
        }
    }
}
