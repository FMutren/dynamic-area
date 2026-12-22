package top.fmutren.dynamic_area.client;

import java.util.List;
import org.jetbrains.annotations.Nullable;

final class Transition {
    final boolean towardRight;
    final long startMs;
    final long durationMs;
    @Nullable
    final AreaEntry oldMain;
    final List<AreaEntry> oldSubIslands;
    /** 旧主岛在转场结束后进入的子岛槽位；-1 表示不成为可见子岛。 */
    final int oldMainSubIslandSlot;
    /** 主岛是否还需要在转场中绘制；为 false 时只借用 oldMain 的尺寸计算动画起点。 */
    final boolean oldMainDrawn;
    /** 新内容打断“子岛接主岛”转场时，从头接续的旧主岛起始画面。 */
    @Nullable
    final OldMainStart oldMainStart;
    /** 同上情况下的子岛起始画面，与 oldSubIslands 一一对应。 */
    @Nullable
    final List<SubIslandStart> oldSubIslandStarts;
    /** 向左切换时一次跨过的子岛槽数；点击右侧第 n 座子岛时直接跨过 n 个槽位。 */
    final int towardRightJumpSlots;

    Transition(boolean towardRight, long startMs, long durationMs, @Nullable AreaEntry oldMain,
               List<AreaEntry> oldSubIslands, int oldMainSubIslandSlot, boolean oldMainDrawn,
               @Nullable OldMainStart oldMainStart,
               @Nullable List<SubIslandStart> oldSubIslandStarts,
               int towardRightJumpSlots) {
        this.towardRight = towardRight;
        this.startMs = startMs;
        this.durationMs = durationMs;
        this.oldMain = oldMain;
        this.oldSubIslands = oldSubIslands;
        this.oldMainSubIslandSlot = oldMainSubIslandSlot;
        this.oldMainDrawn = oldMainDrawn;
        this.oldMainStart = oldMainStart;
        this.oldSubIslandStarts = oldSubIslandStarts;
        this.towardRightJumpSlots = Math.max(1, towardRightJumpSlots);
    }
}
