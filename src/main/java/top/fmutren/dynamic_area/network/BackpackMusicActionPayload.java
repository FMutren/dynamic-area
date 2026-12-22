package top.fmutren.dynamic_area.network;

import io.netty.buffer.ByteBuf;
import java.util.UUID;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import top.fmutren.dynamic_area.DynamicArea;

/**
 * 可选的精妙背包唱片机操作包。仅在服务端安装本模组和精妙背包时注册；
 * 服务端没有该通道时，客户端退回本地预测显示，不发送此包。
 */
public record BackpackMusicActionPayload(UUID contentsUuid, int upgradeSlot, Action action)
        implements CustomPacketPayload {
    public enum Action {
        STOP, PLAY, PREVIOUS, NEXT
    }

    public static final Type<BackpackMusicActionPayload> TYPE =
            new Type<>(DynamicArea.id("backpack_music_action"));
    public static final StreamCodec<ByteBuf, BackpackMusicActionPayload> STREAM_CODEC = StreamCodec.composite(
            UUIDUtil.STREAM_CODEC, BackpackMusicActionPayload::contentsUuid,
            ByteBufCodecs.VAR_INT, BackpackMusicActionPayload::upgradeSlot,
            ByteBufCodecs.VAR_INT, payload -> payload.action.ordinal(),
            BackpackMusicActionPayload::new);

    private BackpackMusicActionPayload(UUID contentsUuid, int upgradeSlot, int actionOrdinal) {
        this(contentsUuid, upgradeSlot, Action.values()[Math.floorMod(actionOrdinal, Action.values().length)]);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(BackpackMusicActionPayload payload, IPayloadContext context) {
        if (context.player() instanceof ServerPlayer player) {
            BackpackMusicServerBridge.handle(player, payload.contentsUuid, payload.upgradeSlot, payload.action);
        }
    }
}
