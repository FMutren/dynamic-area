package top.fmutren.dynamic_area.ae2;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;
import top.fmutren.dynamic_area.DynamicArea;

/**
 * 服务端同步给客户端的 AE2 合成任务状态。
 * <p>
 * 每次都包含当前正在运行的进度；步骤详情只在客户端打开详细界面并请求了某个任务时才附带，
 * 避免在普通缩略状态下传输大量步骤数据。
 */
public record Ae2CraftingProgressPayload(List<Task> tasks, List<Result> results, @Nullable Detail detail)
        implements CustomPacketPayload {
    public static final Type<Ae2CraftingProgressPayload> TYPE =
            new Type<>(DynamicArea.id("ae2_crafting_progress"));
    public static final StreamCodec<RegistryFriendlyByteBuf, Ae2CraftingProgressPayload> STREAM_CODEC =
            StreamCodec.of(Ae2CraftingProgressPayload::write, Ae2CraftingProgressPayload::read);

    /** 一个正在运行的合成任务；icon 是 AE2 目标物品的图标（非物品键时为空）。 */
    public record Task(UUID jobId, ItemStack icon, String itemId, String itemName,
                       long requestedAmount, float progress, boolean suspended) {
    }

    /** 一个已经结束的合成任务；finished 为 true 表示完成，false 表示取消。 */
    public record Result(UUID jobId, ItemStack icon, String itemId, String itemName,
                         long requestedAmount, boolean finished) {
    }

    /** AE2 合成任务中的一个步骤物品及其在 CPU 中的数量状态。 */
    public record Step(ItemStack icon, String itemId, String itemName,
                       long stored, long active, long pending) {
    }

    /** 某个任务的详细步骤（仅在打开详细界面时按需返回）。 */
    public record Detail(UUID jobId, int totalSteps, List<Step> steps) {
    }

    private static void write(RegistryFriendlyByteBuf buffer, Ae2CraftingProgressPayload payload) {
        buffer.writeVarInt(payload.tasks.size());
        for (Task task : payload.tasks) {
            buffer.writeUUID(task.jobId);
            ItemStack.OPTIONAL_STREAM_CODEC.encode(buffer, task.icon);
            buffer.writeUtf(task.itemId);
            buffer.writeUtf(task.itemName);
            buffer.writeLong(task.requestedAmount);
            buffer.writeFloat(task.progress);
            buffer.writeBoolean(task.suspended);
        }
        buffer.writeVarInt(payload.results.size());
        for (Result result : payload.results) {
            buffer.writeUUID(result.jobId);
            ItemStack.OPTIONAL_STREAM_CODEC.encode(buffer, result.icon);
            buffer.writeUtf(result.itemId);
            buffer.writeUtf(result.itemName);
            buffer.writeLong(result.requestedAmount);
            buffer.writeBoolean(result.finished);
        }
        buffer.writeBoolean(payload.detail != null);
        if (payload.detail != null) {
            Detail detail = payload.detail;
            buffer.writeUUID(detail.jobId);
            buffer.writeVarInt(detail.totalSteps);
            buffer.writeVarInt(detail.steps.size());
            for (Step step : detail.steps) {
                ItemStack.OPTIONAL_STREAM_CODEC.encode(buffer, step.icon);
                buffer.writeUtf(step.itemId);
                buffer.writeUtf(step.itemName);
                buffer.writeLong(step.stored);
                buffer.writeLong(step.active);
                buffer.writeLong(step.pending);
            }
        }
    }

    private static Ae2CraftingProgressPayload read(RegistryFriendlyByteBuf buffer) {
        int taskCount = buffer.readVarInt();
        List<Task> tasks = new ArrayList<>(Math.max(0, taskCount));
        for (int i = 0; i < taskCount; i++) {
            tasks.add(new Task(
                    buffer.readUUID(),
                    ItemStack.OPTIONAL_STREAM_CODEC.decode(buffer),
                    buffer.readUtf(),
                    buffer.readUtf(),
                    buffer.readLong(),
                    buffer.readFloat(),
                    buffer.readBoolean()));
        }
        int resultCount = buffer.readVarInt();
        List<Result> results = new ArrayList<>(Math.max(0, resultCount));
        for (int i = 0; i < resultCount; i++) {
            results.add(new Result(
                    buffer.readUUID(),
                    ItemStack.OPTIONAL_STREAM_CODEC.decode(buffer),
                    buffer.readUtf(),
                    buffer.readUtf(),
                    buffer.readLong(),
                    buffer.readBoolean()));
        }
        Detail detail = null;
        if (buffer.readBoolean()) {
            UUID jobId = buffer.readUUID();
            int totalSteps = buffer.readVarInt();
            int stepCount = buffer.readVarInt();
            List<Step> steps = new ArrayList<>(Math.max(0, stepCount));
            for (int i = 0; i < stepCount; i++) {
                steps.add(new Step(
                        ItemStack.OPTIONAL_STREAM_CODEC.decode(buffer),
                        buffer.readUtf(),
                        buffer.readUtf(),
                        buffer.readLong(),
                        buffer.readLong(),
                        buffer.readLong()));
            }
            detail = new Detail(jobId, totalSteps, List.copyOf(steps));
        }
        return new Ae2CraftingProgressPayload(List.copyOf(tasks), List.copyOf(results), detail);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(Ae2CraftingProgressPayload payload, net.neoforged.neoforge.network.handling.IPayloadContext context) {
        Ae2ClientBridge.handleProgress(payload);
    }
}
