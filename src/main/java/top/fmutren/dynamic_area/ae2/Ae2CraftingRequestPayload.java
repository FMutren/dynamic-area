package top.fmutren.dynamic_area.ae2;

import java.util.UUID;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.jetbrains.annotations.Nullable;
import top.fmutren.dynamic_area.DynamicArea;

/**
 * 客户端向服务端查询 AE2 合成任务进度（以及可选的当前打开详细界面的步骤）。
 * 该通道只在服务端同时安装本模组与 AE2 时注册。
 */
public record Ae2CraftingRequestPayload(@Nullable UUID detailJobId) implements CustomPacketPayload {
    public static final Type<Ae2CraftingRequestPayload> TYPE =
            new Type<>(DynamicArea.id("ae2_crafting_request"));
    public static final StreamCodec<RegistryFriendlyByteBuf, Ae2CraftingRequestPayload> STREAM_CODEC =
            StreamCodec.of(Ae2CraftingRequestPayload::write, Ae2CraftingRequestPayload::read);

    private static void write(RegistryFriendlyByteBuf buffer, Ae2CraftingRequestPayload payload) {
        buffer.writeBoolean(payload.detailJobId != null);
        if (payload.detailJobId != null) {
            buffer.writeUUID(payload.detailJobId);
        }
    }

    private static Ae2CraftingRequestPayload read(RegistryFriendlyByteBuf buffer) {
        UUID detailJobId = buffer.readBoolean() ? buffer.readUUID() : null;
        return new Ae2CraftingRequestPayload(detailJobId);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(Ae2CraftingRequestPayload payload, IPayloadContext context) {
        if (context.player() instanceof ServerPlayer player) {
            Ae2CraftingServerBridge.handleRequest(player, payload);
        }
    }
}
