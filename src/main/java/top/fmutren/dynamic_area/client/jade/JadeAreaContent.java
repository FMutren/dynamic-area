package top.fmutren.dynamic_area.client.jade;

import com.mojang.blaze3d.systems.RenderSystem;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.Vec2;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import snownee.jade.addon.vanilla.BreakingProgressProvider;
import snownee.jade.api.Accessor;
import snownee.jade.api.AccessorClientHandler;
import snownee.jade.api.BlockAccessor;
import snownee.jade.api.EntityAccessor;
import snownee.jade.api.ITooltip;
import snownee.jade.api.JadeIds;
import snownee.jade.api.config.IWailaConfig;
import snownee.jade.api.theme.IThemeHelper;
import snownee.jade.api.ui.BoxProgress;
import snownee.jade.api.ui.ColorPalette;
import snownee.jade.api.ui.Element;
import snownee.jade.api.ui.IElement;
import snownee.jade.api.ui.ScreenDirection;
import snownee.jade.impl.Tooltip;
import snownee.jade.impl.WailaClientRegistration;
import snownee.jade.impl.ui.BoxElement;
import snownee.jade.impl.ui.HealthElement;
import snownee.jade.impl.ui.ItemStackElement;
import snownee.jade.overlay.OverlayRenderer;
import top.fmutren.dynamic_area.DynamicArea;
import top.fmutren.dynamic_area.api.AreaCanvas;
import top.fmutren.dynamic_area.api.AreaContent;
import top.fmutren.dynamic_area.api.AreaDraw;
import top.fmutren.dynamic_area.api.AreaIcon;
import top.fmutren.dynamic_area.api.AreaMeasureContext;
import top.fmutren.dynamic_area.api.AreaSize;

/**
 * Jade 目标信息在灵动领域上的内容适配（方块、生物等）。
 * <p>
 * 缩略态：左侧目标预览，右侧 Jade 显示的目标名称。
 * 详细态：只有物品名称和图标由本内容带动画，其余所有提示行、行间距、对齐、Jade 内边距和根图标占位
 * 都沿用 Jade 自己的 BoxElement/Tooltip 布局；岛只在最外层额外留出安全边距。
 * 其他模组通过 Jade 添加的内容也会原样显示。
 * 目标变化或数据刷新时只更新本内容，不重新上岛。
 */
@OnlyIn(Dist.CLIENT)
public final class JadeAreaContent implements AreaContent {
    public static final ResourceLocation ISLAND_ID = DynamicArea.id("jade");

    private static final float COMPACT_HEIGHT = 30.0F;
    private static final float COMPACT_PAD = 10.0F;
    /** 与子岛图标的 16px 保持一致，避免 Jade 岛退到子岛时预览大小跳变。 */
    private static final float COMPACT_ICON = 16.0F;
    private static final float COMPACT_GAP = 7.0F;
    private static final float COMPACT_TEXT_X = COMPACT_PAD + COMPACT_ICON + COMPACT_GAP;
    /** 详细态内容距离岛边缘至少保留 10px；Jade 的 BoxElement padding 计入其中，避免内容贴到圆角外。 */
    private static final float DETAIL_PAD = 10.0F;
    /** Jade 的 BoxElement 中根图标与提示行之间固定 3px 间距。 */
    private static final float JADE_ICON_GAP = 3.0F;
    /** 没有 Jade 标题元素时的兜底文字颜色。 */
    private static final int TITLE_COLOR = 0xFFFFFFFF;

    private final AreaIcon subIslandIcon = (graphics, x, y, size, color, alpha) ->
            this.renderPreview(graphics, x, y, size, alpha);

    /** 显示用副本：标题和图标元素替换为等尺寸占位，布局与 Jade 原始内容完全一致。 */
    private BoxElement detailRoot;
    private Tooltip tooltip;
    private Accessor<?> accessor;
    private Accessor<?> renderAccessor;
    private String title = "";
    @Nullable
    private IElement titleElement;
    @Nullable
    private IElement iconElement;
    private ItemStack previewStack = ItemStack.EMPTY;
    @Nullable
    private Layout layout;
    private int miningRingColor;
    private float miningRingPercent;
    private long miningRingGameTime = Long.MIN_VALUE;
    private float miningRingPartialTick = Float.NaN;

    public JadeAreaContent(BoxElement root, Accessor<?> accessor) {
        this.refresh(root, accessor);
    }

    /** Jade 目标或数据刷新：只更新显示内容，不重新播放岛的入场动画。 */
    public void refresh(BoxElement root, Accessor<?> accessor) {
        this.accessor = accessor;
        ITooltip sourceTooltip = root.getTooltip();
        Tooltip sourceJadeTooltip = sourceTooltip instanceof Tooltip jadeTooltip ? jadeTooltip : null;

        IElement sourceRootIcon = root.getIcon();
        IElement sourceInlineIcon = findElement(sourceJadeTooltip, JadeIds.CORE_ROOT_ICON);
        IElement sourceTitle = findElement(sourceJadeTooltip, JadeIds.CORE_OBJECT_NAME);
        IElement sourceIcon = sourceRootIcon != null ? sourceRootIcon : sourceInlineIcon;
        this.title = titleOf(sourceTooltip, accessor);

        // 详细视图统一使用完整 Jade 信息；Jade 处于精简模式时主动收集一次完整组件。
        BoxElement detailSource = root;
        Tooltip detailSourceTooltip = sourceJadeTooltip;
        Accessor<?> displayAccessor = accessor;
        if (sourceJadeTooltip != null && sourceJadeTooltip.sneakyDetails) {
            Detail detail = gatherFullDetail(accessor);
            if (detail != null) {
                detailSource = detail.root();
                detailSourceTooltip = detail.tooltip();
                displayAccessor = detail.accessor();
                applySourceIconToDetail(detailSource, detailSourceTooltip, sourceRootIcon, sourceInlineIcon);
                // 与 Jade 自己的收集流程一致：让其他模组在完整信息上继续追加/修改内容。
                for (var callback : WailaClientRegistration.instance().tooltipCollectedCallback.callbacks()) {
                    try {
                        callback.onTooltipCollected(detailSource, displayAccessor);
                    } catch (Throwable ignored) {
                        // 某个第三方回调失败时继续使用已经收集到的内容和其他回调的结果。
                    }
                }
            }
        }

        IElement detailRootIcon = detailSource.getIcon();
        IElement detailInlineIcon = detailRootIcon == null
                ? findElement(detailSourceTooltip, JadeIds.CORE_ROOT_ICON)
                : null;
        IElement detailTitle = findElement(detailSourceTooltip, JadeIds.CORE_OBJECT_NAME);
        // 完整信息中的名称/图标优先：Lite 模式下第三方回调只修改完整提示时，详细态也要正确显示。
        this.titleElement = detailTitle != null ? detailTitle : sourceTitle;
        IElement renderIcon = detailRootIcon != null ? detailRootIcon
                : (detailInlineIcon != null ? detailInlineIcon : sourceIcon);
        this.iconElement = null;
        this.previewStack = ItemStack.EMPTY;
        IElement concreteIcon = unwrap(renderIcon);
        if (concreteIcon instanceof ItemStackElement itemElement) {
            // 物品图标保持原模板的绘制方式（缩略态/子岛为 16px，详细态按 Jade 的图标槽尺寸绘制）。
            this.previewStack = itemElement.getItem().copy();
        } else if (renderIcon != null) {
            this.iconElement = renderIcon;
        } else {
            this.previewStack = fallbackIcon(accessor);
        }

        // 复制一份 Tooltip 用于显示，只把物品名称和图标元素换成等尺寸占位元素。
        // 这样其他模组添加的行、行距、对齐以及标题行上的其他元素都保持 Jade 原样。
        Tooltip displayTooltip = new Tooltip();
        IElement titlePlaceholder = null;
        IElement inlineIconPlaceholder = null;
        int titleLine = -1;
        int inlineIconLine = -1;
        if (detailSourceTooltip != null) {
            displayTooltip.sneakyDetails = detailSourceTooltip.sneakyDetails;
            for (int lineIndex = 0; lineIndex < detailSourceTooltip.lines.size(); lineIndex++) {
                Tooltip.Line sourceLine = detailSourceTooltip.lines.get(lineIndex);
                for (IElement element : sourceLine.sortedElements()) {
                    IElement toAdd = element;
                    if (detailTitle != null && titlePlaceholder == null && element == detailTitle) {
                        toAdd = new HiddenElement(element);
                        titlePlaceholder = toAdd;
                        titleLine = lineIndex;
                    } else if (detailInlineIcon != null && inlineIconPlaceholder == null && element == detailInlineIcon) {
                        toAdd = new HiddenElement(element);
                        inlineIconPlaceholder = toAdd;
                        inlineIconLine = lineIndex;
                    } else {
                        // 源元素可能仍被 Jade 或其他模组共享。这里把布局信息复制到独立包装中，
                        // 后续 append/replace 只会写入包装对象，不会回写源元素（例如补写标签）。
                        toAdd = isolate(element);
                    }
                    displayTooltip.append(lineIndex, toAdd);
                }
                displayTooltip.setLineMargin(lineIndex, ScreenDirection.UP, sourceLine.marginTop);
                displayTooltip.setLineMargin(lineIndex, ScreenDirection.DOWN, sourceLine.marginBottom);
            }
        }
        replaceHealthElement(displayTooltip, displayAccessor);
        this.tooltip = displayTooltip;

        BoxElement displayRoot = new BoxElement(displayTooltip, detailSource.getStyle());
        // 根图标只参与布局计算，也使用独立包装，避免 BoxElement 的尺寸缓存/内边距计算写回共享图标。
        displayRoot.setIcon(isolate(detailRootIcon));
        this.detailRoot = displayRoot;
        this.renderAccessor = displayAccessor;
        this.layout = computeLayout(displayRoot, titleLine, titlePlaceholder,
                inlineIconLine, inlineIconPlaceholder);

        // 目标或提示数据刷新后，下一帧重新读取当前的挖掘进度。
        this.miningRingGameTime = Long.MIN_VALUE;
        this.miningRingPartialTick = Float.NaN;
    }

    /**
     * Jade 处于 Lite 模式时，详细副本需要重新补上原来的根图标结构：非 INLINE 模式直接沿用根图标，
     * INLINE 模式则按 Jade 自己的做法把原内联根图标插回标题行。
     */
    private static void applySourceIconToDetail(BoxElement detailRoot, Tooltip detailTooltip,
                                                @Nullable IElement sourceRootIcon, @Nullable IElement sourceInlineIcon) {
        if (sourceRootIcon != null) {
            // 完整信息里补回的根图标来自原 Tooltip；用独立包装，让后续第三方回调只能改到包装对象。
            detailRoot.setIcon(isolate(sourceRootIcon));
        }
        if (sourceInlineIcon != null
                && IWailaConfig.get().getOverlay().getIconMode() == IWailaConfig.IconMode.INLINE
                && detailTooltip.get(JadeIds.CORE_ROOT_ICON).isEmpty()) {
            IElement isolatedInlineIcon = isolate(sourceInlineIcon);
            detailTooltip.replace(JadeIds.CORE_OBJECT_NAME, groups -> {
                if (!groups.isEmpty()) {
                    groups.getFirst().addFirst(isolatedInlineIcon);
                }
                return groups;
            });
        }
    }

    private Layout computeLayout(BoxElement root, int titleLine, @Nullable IElement titlePlaceholder,
                                 int inlineIconLine, @Nullable IElement inlineIconPlaceholder) {
        Vec2 jadeSize = root.getCachedSize();
        if (jadeSize.x <= 0.0F || jadeSize.y <= 0.0F) {
            return new Layout(jadeSize, 0.0F, 0.0F, 0.0F, null, null, 0.0F, 0.0F);
        }
        // Jade 的 BoxElement 自带 padding；岛额外补足到 DETAIL_PAD，使内容离圆角边缘仍有原有距离。
        // 相对布局、行距和行内对齐全部保持 Jade 原样，只是整块平移这个外内边距。
        float outerLeft = Math.max(0.0F, DETAIL_PAD - root.getStyle().padding(ScreenDirection.LEFT));
        float outerRight = Math.max(0.0F, DETAIL_PAD - root.getStyle().padding(ScreenDirection.RIGHT));
        float outerTop = Math.max(0.0F, DETAIL_PAD - root.getStyle().padding(ScreenDirection.UP));
        float outerBottom = Math.max(0.0F, DETAIL_PAD - root.getStyle().padding(ScreenDirection.DOWN));
        Vec2 size = new Vec2(jadeSize.x + outerLeft + outerRight, jadeSize.y + outerTop + outerBottom);
        float contentLeft = outerLeft + root.padding(ScreenDirection.LEFT);
        float contentTop = outerTop + root.padding(ScreenDirection.UP);
        float contentMaxX = outerLeft + jadeSize.x - root.padding(ScreenDirection.RIGHT);

        Vec2 iconTarget = null;
        float iconWidth = 0.0F;
        float iconHeight = 0.0F;
        IElement rootIcon = root.getIcon();
        if (rootIcon != null) {
            Vec2 iconSize = rootIcon.getCachedSize();
            Vec2 translation = rootIcon.getTranslation();
            float iconY = translation.y;
            float min = root.padding(ScreenDirection.UP) + root.padding(ScreenDirection.DOWN) + iconSize.y;
            IWailaConfig.IconMode iconMode = IWailaConfig.get().getOverlay().getIconMode();
            if (iconMode == IWailaConfig.IconMode.TOP && min < jadeSize.y) {
                iconY += root.padding(ScreenDirection.UP);
            } else {
                iconY += (jadeSize.y - iconSize.y) / 2.0F;
            }
            iconTarget = new Vec2(outerLeft + root.padding(ScreenDirection.LEFT) + translation.x,
                    outerTop + iconY);
            iconWidth = iconSize.x;
            iconHeight = iconSize.y;
            contentLeft += iconSize.x + JADE_ICON_GAP;
        } else if (inlineIconPlaceholder != null) {
            iconTarget = elementPosition(root.getTooltip(), inlineIconLine, inlineIconPlaceholder,
                    contentLeft, contentTop, contentMaxX);
            if (iconTarget != null) {
                Vec2 iconSize = inlineIconPlaceholder.getCachedSize();
                iconWidth = iconSize.x;
                iconHeight = iconSize.y;
            }
        }
        Vec2 titleTarget = null;
        if (titlePlaceholder != null) {
            titleTarget = elementPosition(root.getTooltip(), titleLine, titlePlaceholder,
                    contentLeft, contentTop, contentMaxX);
        }
        return new Layout(size, contentLeft, contentTop, contentMaxX, titleTarget, iconTarget,
                iconWidth, iconHeight);
    }

    /**
     * 计算某行中某个元素在 Jade 原始 Line.render 中的绘制位置。
     * 元素本身的大小、对齐、上下行距都由原 Tooltip 决定，因此其他模组添加的行不会改变这里的结果。
     */
    @Nullable
    private static Vec2 elementPosition(ITooltip tooltip, int lineIndex, IElement target,
                                        float contentLeft, float contentTop, float contentMaxX) {
        if (!(tooltip instanceof Tooltip jadeTooltip) || lineIndex < 0 || lineIndex >= jadeTooltip.lines.size()) {
            return null;
        }
        float lineTop = contentTop;
        for (int i = 0; i < lineIndex; i++) {
            Tooltip.Line line = jadeTooltip.lines.get(i);
            lineTop += line.size().y;
            if (i + 1 < jadeTooltip.lines.size()) {
                lineTop += lineMargin(line.marginBottom, jadeTooltip.lines.get(i + 1).marginTop);
            }
        }
        Tooltip.Line line = jadeTooltip.lines.get(lineIndex);
        List<IElement> elements = line.sortedElements();
        float[] widths = new float[3];
        for (IElement element : elements) {
            widths[element.getAlignment().ordinal()] += element.getCachedSize().x;
        }
        float left = contentLeft;
        float right = contentMaxX - widths[1];
        float center = left + widths[0] + (right - (left + widths[0]) - widths[2]) / 2.0F;
        float[] cursors = new float[]{left, right, center};
        for (IElement element : elements) {
            int align = element.getAlignment().ordinal();
            float x = cursors[align];
            if (element == target) {
                Vec2 translation = element.getTranslation();
                return new Vec2(x + translation.x, lineTop + translation.y);
            }
            cursors[align] += element.getCachedSize().x;
        }
        return null;
    }

    /**
     * 心形生命值使用客户端原有的 GUI 精灵和自己的绘制逻辑，资源包替换会正常生效，
     * 并沿用 Jade 的受伤闪烁状态。
     */
    private static void replaceHealthElement(ITooltip tooltip, Accessor<?> accessor) {
        if (!(accessor instanceof EntityAccessor entityAccessor)) {
            return;
        }
        if (!(entityAccessor.getEntity() instanceof LivingEntity living)) {
            return;
        }
        float health = living.getHealth();
        float maxHealth = living.getMaxHealth();
        tooltip.replace(JadeIds.MC_ENTITY_HEALTH, groups -> {
            List<List<IElement>> replaced = new ArrayList<>(groups.size());
            for (List<IElement> group : groups) {
                List<IElement> newGroup = new ArrayList<>(group.size());
                for (IElement element : group) {
                    IElement sourceElement = unwrap(element);
                    if (sourceElement instanceof HealthElement jadeHealth) {
                        // 生命值过高时 Jade 使用文字而不是心形，文字样式不需要替换。
                        if (jadeHealth.showText()) {
                            newGroup.add(element);
                        } else {
                            newGroup.add(JadeHealthElement.from(jadeHealth.getSize(), health, maxHealth));
                        }
                    } else if (sourceElement instanceof JadeHealthElement customHealth) {
                        newGroup.add(JadeHealthElement.from(customHealth.getSize(), health, maxHealth));
                    } else {
                        newGroup.add(element);
                    }
                }
                replaced.add(newGroup);
            }
            return replaced;
        });
    }

    /** Jade 处于 Lite 模式时，使用同一个目标的详细副本重新收集完整提示行。 */
    @Nullable
    private static Detail gatherFullDetail(Accessor<?> source) {
        try {
            if (source instanceof BlockAccessor block) {
                BlockAccessor detailed = WailaClientRegistration.instance().blockAccessor().from(block).showDetails(true).build();
                return gatherWithHandler(BlockAccessor.class, detailed);
            }
            if (source instanceof EntityAccessor entity) {
                EntityAccessor detailed = WailaClientRegistration.instance().entityAccessor().from(entity).showDetails(true).build();
                return gatherWithHandler(EntityAccessor.class, detailed);
            }
        } catch (Throwable e) {
            return null;
        }
        return null;
    }

    @Nullable
    private static <T extends Accessor<?>> Detail gatherWithHandler(Class<T> accessorType, T detailed) {
        try {
            AccessorClientHandler<?> rawHandler = WailaClientRegistration.instance().getAccessorHandler(accessorType);
            @SuppressWarnings("unchecked")
            AccessorClientHandler<T> handler = (AccessorClientHandler<T>) rawHandler;
            Tooltip full = new Tooltip();
            handler.gatherComponents(detailed, provider -> full);
            if (full.isEmpty()) {
                return null;
            }
            BoxElement detailRoot = new BoxElement(full, IThemeHelper.get().theme().tooltipStyle);
            detailRoot.tag(JadeIds.ROOT);
            return new Detail(detailRoot, full, detailed);
        } catch (Throwable e) {
            return null;
        }
    }

    private record Detail(BoxElement root, Tooltip tooltip, Accessor<?> accessor) {
    }

    /**
     * 为共享元素创建独立包装：复制布局所需的尺寸、对齐、平移和标签，渲染与每帧预处理仍委托给原元素。
     * 这样 Tooltip 的 append/replace 等写操作只作用于包装对象，不会修改 Jade 或其他模组持有的元素。
     */
    @Nullable
    private static IElement isolate(@Nullable IElement element) {
        return element == null ? null : new SnapshotElement(element);
    }

    /** 取出包装下的原始元素，用于识别物品/生命值等需要特殊处理的类型。 */
    @Nullable
    private static IElement unwrap(@Nullable IElement element) {
        IElement current = element;
        while (current instanceof SnapshotElement snapshot) {
            current = snapshot.source;
        }
        return current;
    }

    @Nullable
    private static IElement findElement(@Nullable Tooltip tooltip, ResourceLocation tag) {
        if (tooltip == null) {
            return null;
        }
        for (Tooltip.Line line : tooltip.lines) {
            for (IElement element : line.sortedElements()) {
                if (tag.equals(element.getTag())) {
                    return element;
                }
            }
        }
        return null;
    }

    private static String titleOf(ITooltip tooltip, Accessor<?> accessor) {
        List<IElement> names = tooltip.get(JadeIds.CORE_OBJECT_NAME);
        if (!names.isEmpty()) {
            String message = names.get(0).getCachedMessage();
            if (message != null && !message.isEmpty()) {
                return message;
            }
        }
        Component fallback;
        if (accessor instanceof BlockAccessor block) {
            fallback = block.isFakeBlock() ? block.getFakeBlock().getHoverName() : block.getBlock().getName();
        } else if (accessor instanceof EntityAccessor entity) {
            fallback = entity.getEntity().getDisplayName();
        } else {
            fallback = Component.empty();
        }
        return fallback.getString();
    }

    private static ItemStack fallbackIcon(Accessor<?> accessor) {
        if (accessor instanceof BlockAccessor block) {
            if (block.isFakeBlock()) {
                return block.getFakeBlock().copy();
            }
            ItemStack picked = block.getPickedResult();
            if (!picked.isEmpty()) {
                return picked.copy();
            }
            Block blockType = block.getBlockState().getBlock();
            if (blockType.asItem() != Items.AIR) {
                return new ItemStack(blockType);
            }
            Item item = block.getBlockState().getFluidState().getType().getBucket();
            if (item != Items.AIR) {
                return new ItemStack(item);
            }
        } else if (accessor instanceof EntityAccessor entity) {
            ItemStack picked = entity.getPickedResult();
            if (!picked.isEmpty()) {
                return picked.copy();
            }
            if (entity.getEntity() instanceof Player) {
                return new ItemStack(Items.PLAYER_HEAD);
            }
        }
        return ItemStack.EMPTY;
    }

    @Override
    public ResourceLocation id() {
        return ISLAND_ID;
    }

    @Override
    public AreaSize measure(AreaMeasureContext context) {
        Font font = context.font();
        if (context.expanded() && this.layout != null
                && this.layout.size().x > 0.0F && this.layout.size().y > 0.0F) {
            return new AreaSize(this.layout.size().x, this.layout.size().y);
        }
        Vec2 titleSize = this.titleSize(font);
        float width = COMPACT_PAD * 2.0F + COMPACT_ICON + COMPACT_GAP + titleSize.x;
        return new AreaSize(Math.max(64.0F, width), COMPACT_HEIGHT);
    }

    @Override
    public void render(AreaCanvas canvas) {
        GuiGraphics graphics = canvas.graphics();
        float alpha = AreaDraw.clamp(canvas.alpha(), 0.0F, 1.0F);
        if (alpha <= 0.001F) {
            return;
        }
        float e = AreaDraw.clamp(canvas.expandProgress(), 0.0F, 1.0F);
        Font font = canvas.font();
        Minecraft minecraft = Minecraft.getInstance();
        float partialTick = minecraft.getTimer().getGameTimeDeltaPartialTick(false);
        Layout currentLayout = this.layout;

        Vec2 titleSize = this.titleSize(font);
        float compactTitleY = (COMPACT_HEIGHT - titleSize.y) / 2.0F;
        float compactIconY = (COMPACT_HEIGHT - COMPACT_ICON) / 2.0F;

        float iconX = COMPACT_PAD;
        float iconY = compactIconY;
        float iconWidth = COMPACT_ICON;
        float iconHeight = COMPACT_ICON;
        float iconAlpha = alpha;
        boolean hasIconTarget = currentLayout != null && currentLayout.iconTarget() != null
                && (this.iconElement != null || !this.previewStack.isEmpty());
        if (hasIconTarget) {
            iconX = AreaDraw.lerp(COMPACT_PAD, currentLayout.iconTarget().x, e);
            iconY = AreaDraw.lerp(compactIconY, currentLayout.iconTarget().y, e);
            iconWidth = AreaDraw.lerp(COMPACT_ICON, currentLayout.iconWidth(), e);
            iconHeight = AreaDraw.lerp(COMPACT_ICON, currentLayout.iconHeight(), e);
        } else if (this.iconElement != null || !this.previewStack.isEmpty()) {
            // Jade 没有为这个目标保留图标位置时，展开过程中把预览淡出，避免压住 Jade 的原始内容。
            iconAlpha = alpha * Math.max(0.0F, 1.0F - e);
        }
        if (iconAlpha > 0.001F && (this.iconElement != null || !this.previewStack.isEmpty())) {
            float previousAlpha = OverlayRenderer.alpha;
            OverlayRenderer.alpha = AreaDraw.clamp(iconAlpha, 0.0F, 1.0F);
            try {
                if (this.iconElement != null) {
                    this.iconElement.beforeRender(
                            this.renderAccessor != null ? this.renderAccessor : this.accessor, partialTick);
                }
                this.renderIcon(graphics, iconX, iconY, iconWidth, iconHeight, iconAlpha);
            } finally {
                OverlayRenderer.alpha = previousAlpha;
            }
        }

        float titleX = COMPACT_TEXT_X;
        float titleY = compactTitleY;
        float titleAlpha = alpha;
        boolean hasTitleTarget = currentLayout != null && currentLayout.titleTarget() != null
                && this.titleElement != null;
        if (hasTitleTarget) {
            titleX = AreaDraw.lerp(COMPACT_TEXT_X, currentLayout.titleTarget().x, e);
            titleY = AreaDraw.lerp(compactTitleY, currentLayout.titleTarget().y, e);
        } else if (this.titleElement != null || !this.title.isEmpty()) {
            titleAlpha = alpha * Math.max(0.0F, 1.0F - e);
        }
        if (titleAlpha > 0.001F) {
            if (this.titleElement != null) {
                float previousAlpha = OverlayRenderer.alpha;
                OverlayRenderer.alpha = AreaDraw.clamp(titleAlpha, 0.0F, 1.0F);
                try {
                    Accessor<?> titleAccessor = this.renderAccessor != null ? this.renderAccessor : this.accessor;
                    this.titleElement.beforeRender(titleAccessor, partialTick);
                    this.titleElement.render(graphics, titleX, titleY, titleX + titleSize.x, titleY + titleSize.y);
                } finally {
                    OverlayRenderer.alpha = previousAlpha;
                }
            } else if (!this.title.isEmpty()) {
                graphics.drawString(font, this.title, titleX, titleY,
                        AreaDraw.withAlpha(TITLE_COLOR, titleAlpha), false);
            }
        }

        // 其余 Jade 内容按原始布局绘制；标题和图标占位元素不绘制，由上方带动画的元素代替。
        float detailAlpha = alpha * AreaDraw.smoothstep(AreaDraw.clamp((e - 0.35F) / 0.65F, 0.0F, 1.0F));
        if (detailAlpha > 0.001F && this.detailRoot != null && this.tooltip != null) {
            float previousAlpha = OverlayRenderer.alpha;
            OverlayRenderer.alpha = AreaDraw.clamp(detailAlpha, 0.0F, 1.0F);
            try {
                this.detailRoot.beforeRender(this.renderAccessor, partialTick);
                this.renderLines(graphics, currentLayout);
            } finally {
                OverlayRenderer.alpha = previousAlpha;
            }
        }
    }

    private Vec2 titleSize(Font font) {
        if (this.titleElement != null) {
            return this.titleElement.getCachedSize();
        }
        return new Vec2(font.width(this.title), font.lineHeight);
    }

    /** 以 Jade 原始 BoxElement 的坐标渲染所有提示行；标题和图标的占位元素不产生绘制。 */
    private void renderLines(GuiGraphics graphics, @Nullable Layout currentLayout) {
        Tooltip jadeTooltip = this.tooltip;
        if (currentLayout == null || jadeTooltip == null || jadeTooltip.lines.isEmpty()) {
            return;
        }
        float x = currentLayout.contentLeft();
        float lineTop = currentLayout.contentTop();
        float maxX = currentLayout.contentMaxX();

        // 让详细行左上角落在物理像素上：生命值/护甲等 HUD 精灵来自 GUI 图集，
        // 非整像素采样会从相邻精灵（例如空气气泡）带入边缘像素。按当前 Pose 矩阵计算偏移，
        // 这样即使整体缩放或展开动画中，细节行的首个精灵左缘也能对齐。
        Matrix4f pose = graphics.pose().last().pose();
        float localScaleX = pose.m00();
        float localScaleY = pose.m11();
        double guiScale = Minecraft.getInstance().getWindow().getGuiScale();
        float pixelCorrectionX = 0.0F;
        float pixelCorrectionY = 0.0F;
        if (guiScale > 0.0D && Math.abs(localScaleX) > 1.0E-4F && Math.abs(localScaleY) > 1.0E-4F) {
            float screenX = pose.m00() * x + pose.m01() * lineTop + pose.m03();
            float screenY = pose.m10() * x + pose.m11() * lineTop + pose.m13();
            float snappedX = (float) (Math.round(screenX * guiScale) / guiScale);
            float snappedY = (float) (Math.round(screenY * guiScale) / guiScale);
            pixelCorrectionX = (snappedX - screenX) / localScaleX;
            pixelCorrectionY = (snappedY - screenY) / localScaleY;
        }
        // Jade 自己的 HUD 是在 HUD 层之外用关闭深度测试的状态绘制的；这里保持同样的绘制条件，
        // 避免心形等 2D 图标与容器在同一 Z 上因为深度测试出现白色条纹。
        RenderSystem.disableDepthTest();
        graphics.pose().pushPose();
        try {
            graphics.pose().translate(pixelCorrectionX, pixelCorrectionY, 0.0F);
            List<Tooltip.Line> lines = jadeTooltip.lines;
            for (int i = 0; i < lines.size(); i++) {
                Tooltip.Line line = lines.get(i);
                Vec2 lineSize = line.size();
                line.render(graphics, x, lineTop, maxX, lineTop + lineSize.y);
                lineTop += lineSize.y;
                if (i + 1 < lines.size()) {
                    lineTop += lineMargin(line.marginBottom, lines.get(i + 1).marginTop);
                }
            }
        } finally {
            graphics.pose().popPose();
            RenderSystem.enableDepthTest();
        }
    }

    private void renderPreview(GuiGraphics graphics, float x, float y, float size, float alpha) {
        if (alpha <= 0.001F || size <= 0.1F) {
            return;
        }
        float previousAlpha = OverlayRenderer.alpha;
        OverlayRenderer.alpha = AreaDraw.clamp(alpha, 0.0F, 1.0F);
        try {
            if (this.iconElement != null) {
                this.iconElement.beforeRender(this.accessor,
                        Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(false));
            }
            this.renderIcon(graphics, x, y, size, size, alpha);
        } finally {
            OverlayRenderer.alpha = previousAlpha;
        }
    }

    /** 绘制图标；元素自身保留 Jade 的渲染方式（物品数量、耐久条、主题图标槽等）。 */
    private void renderIcon(GuiGraphics graphics, float x, float y, float width, float height, float alpha) {
        if (width <= 0.1F || height <= 0.1F) {
            return;
        }
        if (this.iconElement != null) {
            Vec2 iconSize = this.iconElement.getCachedSize();
            if (iconSize.x <= 0.001F || iconSize.y <= 0.001F) {
                return;
            }
            float scale = Math.min(width / iconSize.x, height / iconSize.y);
            float offsetX = (width - iconSize.x * scale) / 2.0F;
            float offsetY = (height - iconSize.y * scale) / 2.0F;
            graphics.pose().pushPose();
            try {
                graphics.pose().translate(x + offsetX, y + offsetY, 0.0F);
                graphics.pose().scale(scale, scale, 1.0F);
                this.iconElement.render(graphics, 0.0F, 0.0F, iconSize.x, iconSize.y);
            } finally {
                graphics.pose().popPose();
            }
            return;
        }
        if (!this.previewStack.isEmpty()) {
            graphics.pose().pushPose();
            try {
                graphics.pose().translate(x, y, 0.0F);
                graphics.pose().scale(width / 16.0F, height / 16.0F, 1.0F);
                graphics.setColor(1.0F, 1.0F, 1.0F, AreaDraw.clamp(alpha, 0.0F, 1.0F));
                graphics.renderFakeItem(this.previewStack, 0, 0);
            } finally {
                graphics.setColor(1.0F, 1.0F, 1.0F, 1.0F);
                graphics.pose().popPose();
            }
        }
    }

    /** 与 Jade 的 BoxElement 行间距算法保持一致。 */
    private static int lineMargin(int marginBottom, int marginTop) {
        if (marginBottom >= 0 && marginTop >= 0) {
            return Math.max(marginBottom, marginTop);
        }
        if (marginBottom < 0 && marginTop < 0) {
            return Math.min(marginBottom, marginTop);
        }
        return marginBottom + marginTop;
    }

    @Override
    public boolean canExpand() {
        return true;
    }

    @Override
    public int borderColor() {
        return 0;
    }

    @Override
    public AreaIcon subIslandIcon(long ageMs) {
        return this.subIslandIcon;
    }

    @Override
    public int subIslandAccentColor() {
        return 0xFFFFFFFF;
    }

    /** Jade 岛由 Jade 的目标存续驱动，不参与普通内容的自动收起计时。 */
    @Override
    public long displayDurationMs() {
        return 0L;
    }

    @Override
    public int progressRingColor() {
        this.updateMiningRing();
        return this.miningRingColor;
    }

    @Override
    public float progressRingPercent() {
        this.updateMiningRing();
        return this.miningRingPercent;
    }

    /**
     * 读取 Jade 当前的挖掘进度；颜色沿用 Jade 自身的进度条调色板
     * （正常工具/错误工具对应不同颜色）。没有在挖掘时返回 0，不显示进度环。
     */
    private void updateMiningRing() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || this.detailRoot == null || this.renderAccessor == null) {
            this.miningRingColor = 0;
            this.miningRingPercent = 0.0F;
            return;
        }
        long gameTime = minecraft.level.getGameTime();
        float partialTick = minecraft.getTimer().getGameTimeDeltaPartialTick(false);
        if (gameTime == this.miningRingGameTime && partialTick == this.miningRingPartialTick) {
            return;
        }
        this.miningRingGameTime = gameTime;
        this.miningRingPartialTick = partialTick;
        this.miningRingColor = 0;
        this.miningRingPercent = 0.0F;
        if (!(this.renderAccessor instanceof BlockAccessor)) {
            return;
        }
        BoxProgress progress = BreakingProgressProvider.INSTANCE.getProgress(this.detailRoot, this.renderAccessor,
                partialTick);
        if (progress == null || progress.progress() <= 0.0F) {
            return;
        }
        Integer customColor = progress.color();
        ColorPalette palette = this.detailRoot.getStyle().boxProgressColors;
        int color = customColor != null
                ? customColor
                : (palette != null ? palette : ColorPalette.DEFAULT).get(progress.type());
        this.miningRingColor = color;
        this.miningRingPercent = AreaDraw.clamp(progress.progress(), 0.0F, 1.0F) * 100.0F;
    }

    /**
     * 共享元素的只读隔离包装。布局元数据保存在包装自身，渲染和 beforeRender 委托原元素。
     * 无法通用地复制任意 {@link IElement} 的内部状态，因此渲染仍共享原元素，但本类不会对原元素调用任何修改方法。
     */
    private static final class SnapshotElement extends Element {
        private final IElement source;

        private SnapshotElement(IElement source) {
            this.source = source;
            this.size = source.getCachedSize();
            this.align = source.getAlignment();
            this.translation = source.getTranslation();
            this.tag = source.getTag();
        }

        @Override
        public Vec2 getSize() {
            return this.size != null ? this.size : this.source.getSize();
        }

        @Override
        public void beforeRender(@Nullable Accessor<?> accessor, float partialTicks) {
            this.source.beforeRender(accessor, partialTicks);
        }

        @Override
        public void render(GuiGraphics graphics, float x, float y, float maxX, float maxY) {
            this.source.render(graphics, x, y, maxX, maxY);
        }

        @Nullable
        @Override
        public String getMessage() {
            return this.source.getMessage();
        }
    }

    /** 保留元素尺寸、对齐和偏移但不绘制的占位元素，用于维持 Jade 原始布局。 */
    private static final class HiddenElement extends Element {
        private HiddenElement(IElement source) {
            this.size(source.getCachedSize());
            this.align(source.getAlignment());
            this.translate(source.getTranslation());
            ResourceLocation tag = source.getTag();
            if (tag != null) {
                this.tag(tag);
            }
        }

        @Override
        public Vec2 getSize() {
            return this.size == null ? Vec2.ZERO : this.size;
        }

        @Override
        public void render(GuiGraphics graphics, float x, float y, float maxX, float maxY) {
        }
    }

    private record Layout(Vec2 size, float contentLeft, float contentTop, float contentMaxX,
                          @Nullable Vec2 titleTarget, @Nullable Vec2 iconTarget,
                          float iconWidth, float iconHeight) {
    }
}
