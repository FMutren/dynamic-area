package top.fmutren.dynamic_area.client.music;

/**
 * 音乐岛对播放源的操作句柄。由各兼容播放源实现，按钮和详细界面的方向键通过它发送操作。
 */
public interface MusicPlaybackControl {
    /** 暂停当前播放。精妙背包与随身播放器没有真正的暂停能力，这里按各自“停止”处理。 */
    void pause();

    /** 从暂停状态重新开始播放。 */
    void play();

    void previous();

    void next();
}
