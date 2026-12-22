package top.fmutren.dynamic_area.client.recipe;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.Util;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import top.fmutren.dynamic_area.Config;
import top.fmutren.dynamic_area.DynamicArea;
import top.fmutren.dynamic_area.api.AreaCanvas;
import top.fmutren.dynamic_area.api.AreaContent;
import top.fmutren.dynamic_area.api.AreaDraw;
import top.fmutren.dynamic_area.api.AreaIcon;
import top.fmutren.dynamic_area.api.AreaMeasureContext;
import top.fmutren.dynamic_area.api.AreaPriority;
import top.fmutren.dynamic_area.api.AreaSize;
import top.fmutren.dynamic_area.client.AreaExpandMotion;

/**
 * 配方解锁领域内容。
 * <ul>
 *     <li>紧凑胶囊：左侧锁图标与右侧“新的配方已解锁”一起滑出；静止 0.5 秒后锁播放开锁动画，
 *     由关闭的锁切换为用户提供的开锁图标；</li>
 *     <li>展开详细界面：播放与成就相同的双轴翻转动画，图标变为解锁的物品图标，“新的配方已解锁”
 *     移动到图标右侧；下方灰色小字显示当前解锁物品名称；</li>
 *     <li>详细界面中解锁物品每 1 秒按列表切换一次，图标与物品名称上下翻动跟随切换。</li>
 * </ul>
 */
@OnlyIn(Dist.CLIENT)
public final class RecipeAreaContent implements AreaContent {
    public static final float COMPACT_HEIGHT = 30.0F;
    public static final float DETAIL_HEIGHT = 54.0F;
    public static final long UNLOCK_HOLD_MS = 500L;
    public static final int UNLOCK_ANIM_MS = 320;
    public static final long ITEM_INTERVAL_MS = 1000L;
    public static final float ITEM_ROLL_MS = 250.0F;

    private static final int ACCENT = 0xFFFFFFFF;
    private static final int SOURCE_COLOR = 0xFFA0A0A0;
    private static final float ROLL_OFFSET = 9.0F;

    private static final float COMPACT_ICON = 16.0F;
    private static final float DETAIL_ICON = 24.0F;
    private static final float COMPACT_PAD = 10.0F;
    private static final float COMPACT_GAP = 6.0F;
    private static final float COMPACT_TEXT_X = COMPACT_PAD + COMPACT_ICON + COMPACT_GAP;
    private static final float COMPACT_TEXT_Y = (COMPACT_HEIGHT - 9.0F) / 2.0F;
    private static final float DETAIL_PAD = 14.0F;
    private static final float DETAIL_GAP = 8.0F;
    private static final float DETAIL_TEXT_X = DETAIL_PAD + DETAIL_ICON + DETAIL_GAP;
    private static final float DETAIL_TITLE_Y = 11.0F;
    private static final float DETAIL_SOURCE_Y = 24.0F;
    private static final float SOURCE_SCALE = 0.75F;

    private static final AreaIcon LOCKED_ICON = AreaIcon.texture(
            DynamicArea.id("textures/gui/lock.png"), 128);
    private static final AreaIcon UNLOCKED_ICON = AreaIcon.texture(
            DynamicArea.id("textures/gui/lock_open.png"), 128);

    private final Component title = Component.translatable("dynamic_area.recipe.unlocked");
    private final List<ItemStack> items = new ArrayList<>();
    private final List<AreaIcon> itemIcons = new ArrayList<>();

    private boolean renderWasExpanded;
    private long cycleStartMs;
    private int frozenIndex;

    public RecipeAreaContent(List<ItemStack> initialItems) {
        this.addItems(initialItems);
    }

    /** 追加新解锁的配方产物；与已有物品相同的会被忽略。 */
    public void addItems(List<ItemStack> newItems) {
        if (newItems == null) {
            return;
        }
        for (ItemStack candidate : newItems) {
            if (candidate == null || candidate.isEmpty()) {
                continue;
            }
            if (this.containsSimilar(candidate)) {
                continue;
            }
            ItemStack copy = candidate.copy();
            copy.setCount(1);
            this.items.add(copy);
            this.itemIcons.add(AreaIcon.item(copy));
        }
    }

    private boolean containsSimilar(ItemStack stack) {
        for (ItemStack existing : this.items) {
            if (ItemStack.isSameItemSameComponents(existing, stack)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public ResourceLocation id() {
        return DynamicArea.id("recipe_unlocked");
    }

    @Override
    public int priority() {
        return AreaPriority.HIGH;
    }

    @Override
    public AreaIcon subIslandIcon(long ageMs) {
        return this.unlockProgress(ageMs) >= 0.5F ? UNLOCKED_ICON : LOCKED_ICON;
    }

    @Override
    public int subIslandAccentColor() {
        return ACCENT;
    }

    private String titleText() {
        return this.title.getString();
    }

    private String itemName(int index) {
        if (index < 0 || index >= this.items.size()) {
            return "";
        }
        return this.items.get(index).getHoverName().getString();
    }

    private float unlockProgress(long ageMs) {
        long start = Config.scaledDuration(Config.values().enterDurationMs) + UNLOCK_HOLD_MS;
        float duration = (float) Config.scaledDuration(UNLOCK_ANIM_MS);
        return AreaDraw.smoothstep(AreaDraw.clamp((ageMs - start) / duration, 0.0F, 1.0F));
    }

    @Override
    public AreaSize measure(AreaMeasureContext context) {
        Font font = context.font();
        String titleText = this.titleText();
        if (context.expanded()) {
            float maxNameWidth = 0.0F;
            for (int i = 0; i < this.items.size(); i++) {
                maxNameWidth = Math.max(maxNameWidth, font.width(this.itemName(i)) * SOURCE_SCALE);
            }
            float contentWidth = Math.max(font.width(titleText), maxNameWidth);
            float width = DETAIL_PAD * 2.0F + DETAIL_ICON + DETAIL_GAP + contentWidth;
            return new AreaSize(Math.max(120.0F, width), DETAIL_HEIGHT);
        }
        float width = COMPACT_PAD * 2.0F + COMPACT_ICON + COMPACT_GAP + font.width(titleText);
        return new AreaSize(Math.max(64.0F, width), COMPACT_HEIGHT);
    }

    @Override
    public void render(AreaCanvas canvas) {
        GuiGraphics graphics = canvas.graphics();
        Font font = canvas.font();
        float baseAlpha = canvas.alpha();
        if (baseAlpha <= 0.001F) {
            return;
        }

        long now = Util.getMillis();
        long age = canvas.ageMs();
        float e = AreaDraw.clamp(canvas.expandProgress(), 0.0F, 1.0F);
        float appear = canvas.appearProgress();
        float slide = 1.0F - appear;
        boolean expandedTarget = canvas.expanded();
        int count = this.items.size();

        int currentIndex = 0;
        int previousIndex = 0;
        float roll = 1.0F;
        if (expandedTarget) {
            if (!this.renderWasExpanded) {
                this.renderWasExpanded = true;
                this.cycleStartMs = now;
            }
            long elapsed = Math.max(0L, now - this.cycleStartMs);
            if (count > 1) {
                long cycles = elapsed / ITEM_INTERVAL_MS;
                currentIndex = (int) (cycles % count);
                if (cycles > 0L) {
                    previousIndex = (currentIndex - 1 + count) % count;
                    long phase = elapsed % ITEM_INTERVAL_MS;
                    roll = AreaDraw.smoothstep(AreaDraw.clamp(phase / ITEM_ROLL_MS, 0.0F, 1.0F));
                } else {
                    previousIndex = currentIndex;
                }
            } else if (count == 1) {
                currentIndex = 0;
                previousIndex = 0;
            }
            this.frozenIndex = currentIndex;
        } else {
            // 收起动画期间保持最后一个展示的物品不动
            this.renderWasExpanded = false;
            currentIndex = this.frozenIndex;
            previousIndex = currentIndex;
            roll = 1.0F;
        }
        if (count == 0) {
            currentIndex = 0;
            previousIndex = 0;
            roll = 1.0F;
        }

        float unlock = this.unlockProgress(age);
        final int shownIndex = currentIndex;
        final int oldIndex = previousIndex;
        final float rollProgress = roll;
        final float unlockProgress = unlock;

        // ---------------- 左侧图标：锁滑出 -> 开锁 -> 双轴翻转切换为解锁物品图标 ----------------
        AreaExpandMotion.renderIcon(graphics, e, appear, baseAlpha,
                (g, x, y, size, alpha) -> this.drawLock(g, x, y, size, unlockProgress, alpha),
                (g, x, y, size, alpha) -> this.drawItems(g, x, y, size, shownIndex, oldIndex,
                        rollProgress, alpha));

        // ---------------- 右侧标题：始终为“新的配方已解锁”，展开时移动到图标右侧 ----------------
        float textX = AreaDraw.lerp(COMPACT_TEXT_X, DETAIL_TEXT_X, e) + slide * 14.0F * (1.0F - e);
        float textY = AreaDraw.lerp(COMPACT_TEXT_Y, DETAIL_TITLE_Y, e);
        this.drawText(graphics, font, this.titleText(), textX, textY, ACCENT, baseAlpha);

        // ---------------- 详细态灰色小字：解锁物品名称，随列表上下翻动 ----------------
        float subtitleAlpha = baseAlpha * AreaDraw.smoothstep(
                AreaDraw.clamp((e - 0.3F) / 0.5F, 0.0F, 1.0F));
        if (subtitleAlpha > 0.001F && count > 0) {
            if (expandedTarget && rollProgress < 0.999F && oldIndex != shownIndex) {
                float fadeOut = fadeOut(rollProgress);
                float fadeIn = fadeIn(rollProgress);
                this.drawItemName(graphics, font, oldIndex,
                        DETAIL_SOURCE_Y - rollProgress * ROLL_OFFSET, subtitleAlpha * fadeOut);
                this.drawItemName(graphics, font, shownIndex,
                        DETAIL_SOURCE_Y + (1.0F - rollProgress) * ROLL_OFFSET, subtitleAlpha * fadeIn);
            } else {
                this.drawItemName(graphics, font, shownIndex, DETAIL_SOURCE_Y, subtitleAlpha);
            }
        }
    }

    /**
     * 锁图标。开锁动画期间不缩放，只做快速上下抖动；同时以关闭的锁覆盖在开锁图标上并逐渐淡出，
     * 这样锁身保持完整，只让锁环看起来得到解锁。
     */
    private void drawLock(GuiGraphics graphics, float x, float y, float size, float unlock, float alpha) {
        float drawX = -size / 2.0F;
        // 上下快速抖动两下并逐渐衰减，结束时回到原位
        float shake = 2.5F * (float) Math.sin(Math.PI * 4.0F * unlock) * (1.0F - unlock);
        float drawY = -size / 2.0F + shake;

        UNLOCKED_ICON.render(graphics, drawX, drawY, size, ACCENT, alpha);
        float lockedAlpha = alpha * (1.0F - AreaDraw.smoothstep(unlock));
        if (lockedAlpha > 0.001F) {
            LOCKED_ICON.render(graphics, drawX, drawY, size, ACCENT, lockedAlpha);
        }
    }

    /** 滚动切换时的渐出透明度：前半段平滑淡出到 0。 */
    private static float fadeOut(float roll) {
        return 1.0F - AreaDraw.smoothstep(AreaDraw.clamp(roll / 0.55F, 0.0F, 1.0F));
    }

    /** 滚动切换时的渐入透明度：后半段平滑淡入到 1。 */
    private static float fadeIn(float roll) {
        return AreaDraw.smoothstep(AreaDraw.clamp((roll - 0.45F) / 0.55F, 0.0F, 1.0F));
    }

    /** 已解锁物品图标；切换时旧图标上移渐出、新图标从下方上移渐入。 */
    private void drawItems(GuiGraphics graphics, float x, float y, float size, int currentIndex, int previousIndex,
                           float roll, float alpha) {
        if (this.itemIcons.isEmpty()) {
            return;
        }
        if (roll < 0.999F && previousIndex != currentIndex) {
            this.drawItem(graphics, previousIndex, x, y - roll * ROLL_OFFSET, size, alpha * fadeOut(roll));
            this.drawItem(graphics, currentIndex, x, y + (1.0F - roll) * ROLL_OFFSET, size, alpha * fadeIn(roll));
        } else {
            this.drawItem(graphics, currentIndex, x, y, size, alpha);
        }
    }

    private void drawItem(GuiGraphics graphics, int index, float x, float y, float size, float alpha) {
        if (index < 0 || index >= this.itemIcons.size() || alpha <= 0.001F) {
            return;
        }
        this.itemIcons.get(index).render(graphics, x, y, size, 0xFFFFFFFF, alpha);
    }

    private void drawItemName(GuiGraphics graphics, Font font, int index, float y, float alpha) {
        if (index < 0 || index >= this.items.size() || alpha <= 0.001F) {
            return;
        }
        graphics.pose().pushPose();
        graphics.pose().translate(DETAIL_TEXT_X, y, 0.0F);
        graphics.pose().scale(SOURCE_SCALE, SOURCE_SCALE, 1.0F);
        graphics.drawString(font, this.itemName(index), 0, 0,
                AreaDraw.withAlpha(SOURCE_COLOR, alpha), false);
        graphics.pose().popPose();
    }

    private void drawText(GuiGraphics graphics, Font font, String text, float x, float y, int color, float alpha) {
        graphics.pose().pushPose();
        graphics.pose().translate(x, y, 0.0F);
        graphics.drawString(font, text, 0, 0, AreaDraw.withAlpha(color, alpha), false);
        graphics.pose().popPose();
    }
}
