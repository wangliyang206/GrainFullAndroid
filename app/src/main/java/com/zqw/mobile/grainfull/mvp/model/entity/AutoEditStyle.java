package com.zqw.mobile.grainfull.mvp.model.entity;

import com.zqw.mobile.grainfull.R;

/**
 * Description:自动编辑风格(对应 DJI "影片-自动编辑" 的 7 种音乐风格)
 * 每种风格拥有不同的节拍速度与镜头时长模板, 决定自动卡点的节奏。
 */
public enum AutoEditStyle {
    RECOMMEND("推荐", 90, new int[]{4, 2, 2, 4}, 0x22FFB74D, R.raw.demo_1),
    FASHION("时尚", 100, new int[]{2, 2, 4, 2}, 0x22F48FB1, R.raw.one_line_to_end),
    EPIC("史诗", 78, new int[]{4, 4, 2, 4}, 0x223F51B5, R.raw.demo_1),
    SPORTS("运动", 128, new int[]{2, 2, 2, 4}, 0x22FF7043, R.raw.one_line_to_end),
    AGGRESSIVE("积极", 118, new int[]{2, 4, 2, 2}, 0x22FFC107, R.raw.demo_1),
    GENTLE("温和", 72, new int[]{4, 4, 4, 2}, 0x2280CBC4, R.raw.demo_1),
    CHEERFUL("振奋", 112, new int[]{2, 2, 4, 4}, 0x22FF5252, R.raw.one_line_to_end);

    public final String label;
    public final int bpm;
    private final int[] beats;
    public final int filterColor;
    public final int musicResId;

    AutoEditStyle(String label, int bpm, int[] beats, int filterColor, int musicResId) {
        this.label = label;
        this.bpm = bpm;
        this.beats = beats;
        this.filterColor = filterColor;
        this.musicResId = musicResId;
    }

    /** 第 index 个镜头的目标时长(毫秒), 按节拍模板计算 */
    public long segmentMs(int index) {
        return segmentMs(index, bpm);
    }

    public long segmentMs(int index, int actualBpm) {
        return segmentMs(index, actualBpm, beats);
    }

    /** 按指定节奏模板计算第 index 个镜头时长；用于“重新生成”切换节奏。 */
    public long segmentMs(int index, int actualBpm, int[] pattern) {
        int[] source = pattern != null && pattern.length > 0 ? pattern : beats;
        int beat = source[index % source.length];
        long ms = (long) beat * 60000L / Math.max(40, actualBpm);
        return Math.max(1200L, Math.min(6000L, ms));
    }
}
