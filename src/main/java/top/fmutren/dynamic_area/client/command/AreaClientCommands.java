package top.fmutren.dynamic_area.client.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import java.util.Locale;
import net.minecraft.ChatFormatting;
import net.minecraft.advancements.AdvancementType;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import top.fmutren.dynamic_area.DynamicArea;
import top.fmutren.dynamic_area.api.AreaContent;
import top.fmutren.dynamic_area.api.DynamicAreaApi;
import top.fmutren.dynamic_area.client.DynamicAreaClient;
import top.fmutren.dynamic_area.client.AreaDefinitions;
import top.fmutren.dynamic_area.client.achievement.AchievementAreaContent;

/**
 * 客户端调试命令：{@code /dynamic_area reload|hide|toggle|show <id>|demo [task|goal|challenge|progress|tutorial]}。
 */
@OnlyIn(Dist.CLIENT)
public final class AreaClientCommands {
    private static final SuggestionProvider<CommandSourceStack> DEFINITION_SUGGESTIONS = (context, builder) -> {
        for (ResourceLocation id : AreaDefinitions.definitions().keySet()) {
            builder.suggest(id.toString());
        }
        return builder.buildFuture();
    };

    private AreaClientCommands() {
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("dynamic_area")
                .then(Commands.literal("reload").executes(AreaClientCommands::reload))
                .then(Commands.literal("hide").executes(AreaClientCommands::hide))
                .then(Commands.literal("toggle").executes(AreaClientCommands::toggle))
                .then(Commands.literal("demo")
                        .executes(context -> demo(context, null))
                        .then(Commands.literal("task").executes(context -> demo(context, AdvancementType.TASK)))
                        .then(Commands.literal("goal").executes(context -> demo(context, AdvancementType.GOAL)))
                        .then(Commands.literal("challenge").executes(context -> demo(context, AdvancementType.CHALLENGE)))
                        .then(Commands.literal("progress").executes(AreaClientCommands::demoProgress))
                        .then(Commands.literal("tutorial").executes(AreaClientCommands::demoTutorial)))
                .then(Commands.literal("show")
                        .then(Commands.argument("id", ResourceLocationArgument.id())
                                .suggests(DEFINITION_SUGGESTIONS)
                                .executes(AreaClientCommands::show))));
    }

    private static int reload(CommandContext<CommandSourceStack> context) {
        int count = DynamicAreaApi.reload();
        context.getSource().sendSuccess(() -> Component.translatable("dynamic_area.command.reload", count), false);
        return count;
    }

    private static int hide(CommandContext<CommandSourceStack> context) {
        if (!DynamicAreaApi.isShowing()) {
            context.getSource().sendFailure(Component.translatable("dynamic_area.command.nothing_showing"));
            return 0;
        }
        DynamicAreaApi.hide();
        context.getSource().sendSuccess(() -> Component.translatable("dynamic_area.command.hidden"), false);
        return 1;
    }

    private static int toggle(CommandContext<CommandSourceStack> context) {
        if (!DynamicAreaApi.toggleExpanded()) {
            context.getSource().sendFailure(Component.translatable("dynamic_area.command.nothing_to_expand"));
            return 0;
        }
        boolean expanded = DynamicAreaApi.isExpanded();
        context.getSource().sendSuccess(() -> Component.translatable(expanded
                ? "dynamic_area.command.expanded" : "dynamic_area.command.collapsed"), false);
        return 1;
    }

    private static int demo(CommandContext<CommandSourceStack> context, AdvancementType requested) {
        AdvancementType type = requested == null ? DynamicAreaClient.nextDemoType() : requested;
        DynamicAreaApi.show(AchievementAreaContent.demo(type));
        context.getSource().sendSuccess(() -> Component.translatable("dynamic_area.command.demo",
                type.getSerializedName()), false);
        return 1;
    }

    private static int demoProgress(CommandContext<CommandSourceStack> context) {
        DynamicAreaClient.showProgressDemo();
        context.getSource().sendSuccess(() -> Component.translatable("dynamic_area.command.progress_demo"), false);
        return 1;
    }

    private static int demoTutorial(CommandContext<CommandSourceStack> context) {
        DynamicAreaClient.showTutorialDemo();
        context.getSource().sendSuccess(() -> Component.translatable("dynamic_area.command.tutorial_demo"), false);
        return 1;
    }

    private static int show(CommandContext<CommandSourceStack> context) {
        ResourceLocation requested = ResourceLocationArgument.getId(context, "id");
        AreaContent content = findDefinition(requested);
        if (content == null) {
            context.getSource().sendFailure(Component.translatable("dynamic_area.command.unknown_id",
                    requested.toString()).withStyle(ChatFormatting.RED));
            context.getSource().sendFailure(Component.translatable("dynamic_area.command.available_ids",
                    availableIds()));
            return 0;
        }
        DynamicAreaApi.show(content);
        context.getSource().sendSuccess(() -> Component.translatable("dynamic_area.command.showing",
                requested.toString()), false);
        return 1;
    }

    private static AreaContent findDefinition(ResourceLocation requested) {
        AreaContent content = AreaDefinitions.get(requested);
        if (content != null) {
            return content;
        }
        // 允许只写名字（会被解析为 minecraft:<name>）：再按 dynamic_area:<name> 查找
        if (!"minecraft".equals(requested.getNamespace())) {
            return null;
        }
        ResourceLocation modDefault = DynamicArea.id(requested.getPath().toLowerCase(Locale.ROOT));
        return AreaDefinitions.get(modDefault);
    }

    private static String availableIds() {
        if (AreaDefinitions.definitions().isEmpty()) {
            return "(none)";
        }
        StringBuilder builder = new StringBuilder();
        for (ResourceLocation id : AreaDefinitions.definitions().keySet()) {
            if (!builder.isEmpty()) {
                builder.append(", ");
            }
            builder.append(id);
        }
        return builder.toString();
    }
}
