package top.fmutren.dynamic_area.client.ftb;

import dev.ftb.mods.ftblibrary.icon.Icon;
import dev.ftb.mods.ftbquests.client.gui.ToastQuestObject;
import dev.ftb.mods.ftbquests.quest.Quest;
import dev.ftb.mods.ftbquests.quest.QuestObject;
import dev.ftb.mods.ftbquests.util.component.QuestDescriptionLine;
import dev.ftb.mods.ftbquests.util.component.TextContentLine;
import java.lang.reflect.Field;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ToastAddEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import top.fmutren.dynamic_area.Config;
import top.fmutren.dynamic_area.DynamicArea;
import top.fmutren.dynamic_area.api.AreaIcon;
import top.fmutren.dynamic_area.api.DynamicAreaApi;

/**
 * 拦截 FTB Quests 的任务完成 Toast，改为在灵动领域上以任务通知显示。
 * <p>
 * 只处理 {@link Quest} 完成任务；章节完成或其他 {@link QuestObject} 提示保持 FTB 原样。
 * 通过反射读取 {@link ToastQuestObject} 的任务对象，本类仅在安装 FTB Quests 时由
 * {@link FtbQuestsIntegration} 反射加载。
 */
@OnlyIn(Dist.CLIENT)
public final class FtbQuestsClientHandler {
    private static final Logger LOGGER = LoggerFactory.getLogger("DynamicArea/FTBQuests");
    private static final Field TOAST_OBJECT_FIELD = findToastObjectField();
    private static FtbQuestsClientHandler instance;

    private FtbQuestsClientHandler() {
    }

    public static void init() {
        if (instance != null) {
            return;
        }
        if (TOAST_OBJECT_FIELD == null) {
            LOGGER.error("无法读取 FTB Quests 完成 Toast 的任务字段，任务岛兼容未启用");
            return;
        }
        instance = new FtbQuestsClientHandler();
        NeoForge.EVENT_BUS.register(instance);
        LOGGER.info("FTB Quests 任务岛兼容已启用");
    }

    @SubscribeEvent
    public void onToastAdd(ToastAddEvent event) {
        try {
            this.intercept(event);
        } catch (RuntimeException | LinkageError e) {
            LOGGER.error("拦截 FTB Quests 任务完成提示失败", e);
        }
    }

    private void intercept(ToastAddEvent event) {
        if (!Config.values().enabled || !Config.values().ftbQuestsIntegration) {
            return;
        }
        if (!(event.getToast() instanceof ToastQuestObject toast)) {
            return;
        }
        QuestObject object = this.toastObject(toast);
        if (!(object instanceof Quest quest)) {
            return;
        }
        event.setCanceled(true);
        Component title = quest.getTitle();
        String description = descriptionOf(quest);
        AreaIcon icon = questIcon(quest);
        ResourceLocation id = DynamicArea.id("ftbquest/" + Long.toHexString(quest.getId()));
        DynamicAreaApi.show(new FtbQuestAreaContent(id, title, description, icon));
        if (Config.values().achievementSound) {
            Minecraft minecraft = Minecraft.getInstance();
            minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_TOAST_IN, 1.0F, 1.0F));
        }
    }

    private QuestObject toastObject(ToastQuestObject toast) {
        try {
            Object value = TOAST_OBJECT_FIELD.get(toast);
            return value instanceof QuestObject object ? object : null;
        } catch (IllegalAccessException e) {
            LOGGER.error("读取 FTB Quests 完成提示的任务对象失败", e);
            return null;
        }
    }

    private static AreaIcon questIcon(Quest quest) {
        try {
            Icon icon = quest.getIcon();
            if (icon != null && !icon.isEmpty()) {
                return new FtbQuestIcon(icon);
            }
        } catch (RuntimeException e) {
            LOGGER.warn("读取 FTB 任务图标失败：{}", quest.getTitle().getString(), e);
        }
        return FtbQuestAreaContent.completionIcon();
    }

    private static String descriptionOf(Quest quest) {
        StringBuilder builder = new StringBuilder();
        try {
            for (QuestDescriptionLine line : quest.getDescription()) {
                if (!(line instanceof TextContentLine textLine)) {
                    continue;
                }
                Component component = textLine.getComponent();
                if (component != null) {
                    appendDescription(builder, component.getString());
                }
            }
        } catch (RuntimeException e) {
            LOGGER.warn("读取 FTB 任务简介失败：{}", quest.getTitle().getString(), e);
        }
        if (builder.isEmpty()) {
            try {
                for (String raw : quest.getRawDescription()) {
                    appendDescription(builder, raw);
                }
            } catch (RuntimeException ignored) {
                // 简介不可用时只显示任务名称
            }
        }
        if (builder.length() > 1000) {
            builder.setLength(1000);
        }
        return builder.toString();
    }

    private static void appendDescription(StringBuilder builder, String raw) {
        if (raw == null) {
            return;
        }
        String text = raw.replaceAll("\\s+", " ").trim();
        if (text.isEmpty()) {
            return;
        }
        if (!builder.isEmpty()) {
            builder.append(' ');
        }
        builder.append(text);
    }

    private static Field findToastObjectField() {
        try {
            Field field = ToastQuestObject.class.getDeclaredField("object");
            field.setAccessible(true);
            return field;
        } catch (ReflectiveOperationException | RuntimeException e) {
            try {
                for (Field candidate : ToastQuestObject.class.getDeclaredFields()) {
                    if (QuestObject.class.isAssignableFrom(candidate.getType())) {
                        candidate.setAccessible(true);
                        return candidate;
                    }
                }
            } catch (RuntimeException ignored) {
                // 继续使用下面的错误日志
            }
            LOGGER.error("无法定位 FTB Quests 完成 Toast 的任务字段", e);
            return null;
        }
    }
}
