package com.zqw.mobile.grainfull.mvp.model.entity;

/**
 * Description:自动编辑时间轴上的一个镜头
 */
public class EditSegment {
    public VideoClip clip;
    public long inMs;
    public long outMs;

    public EditSegment(VideoClip clip, long inMs, long outMs) {
        this.clip = clip;
        this.inMs = inMs;
        this.outMs = outMs;
    }

    public long durationMs() {
        return Math.max(0, outMs - inMs);
    }
}
