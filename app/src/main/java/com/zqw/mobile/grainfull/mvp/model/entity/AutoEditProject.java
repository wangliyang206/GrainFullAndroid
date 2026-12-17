package com.zqw.mobile.grainfull.mvp.model.entity;

import java.util.ArrayList;
import java.util.List;

/**
 * Description:自动编辑工程(片段序列 + 音乐 + 效果开关), 对应 DJI 的 AutoEditProject
 */
public class AutoEditProject {
    public final List<EditSegment> segments = new ArrayList<>();
    public AutoEditStyle style = AutoEditStyle.RECOMMEND;

    /** 内置音乐资源, 0 表示无 */
    public int musicResId;
    /** 用户选择的本地音乐(优先于内置音乐) */
    public String musicUri;

    public boolean originalVoice = true;
    public boolean filterOn = true;
    public boolean openingOn = true;
    public boolean transitionOn = true;
    public boolean watermarkOn = false;
    public String openingText = "旅行漫记";

    public long seed;

    /** 重新生成的方案编号，0=原序、1=高潮开场、2=交叉叙事、3=情绪递进。 */
    public int scheme;
    /** 当前方案名称，供界面反馈使用。 */
    public String schemeName;
    /** 当前节奏模板名称。 */
    public String rhythmName;
    /** 当前方案使用的调色值；0 表示沿用旧工程里的风格色。 */
    public int filterColor;
    /** 调色滤镜预设索引（AutoEditFilter），默认 0=原色；由引擎按方案选择。 */
    public int filterStyle;
    /** 转场预设索引（AutoEditTransition），默认 0=溶解；由引擎按方案选择。 */
    public int transitionType;

    public int width;
    public int height;
    public int rotation;

    /** 真实音乐分析得到的节拍参数；分析失败时回退到风格 BPM。 */
    public int bpm;
    public long beatOffsetMs;
    public final long openingMs = 1200L;
    /** 不同方案使用不同叠化时长，单位毫秒。 */
    public long transitionMs = 450L;

    public long clipsDurationMs() {
        long total = 0;
        for (EditSegment s : segments) {
            total += s.durationMs();
        }
        return total;
    }

    public long totalDurationMs() {
        // 片头是叠加在首镜头上的标题动画，不额外增加成片时长。
        return clipsDurationMs();
    }

    public int effectiveBpm() {
        return bpm > 0 ? bpm : style.bpm;
    }

    /** 旧工程没有 filterColor 字段，读取时回退到风格默认色。 */
    public int effectiveFilterColor() {
        if (filterColor != 0) return filterColor;
        return style != null ? style.filterColor : 0x22FFB74D;
    }

    /** 旧工程没有 transitionMs 字段时，保持原来的 450ms 叠化。 */
    public long effectiveTransitionMs() {
        return transitionMs > 0 ? transitionMs : 450L;
    }

    public long beatPeriodMs() {
        return 60000L / Math.max(40, effectiveBpm());
    }

    public long startTimeMs(int segmentIndex) {
        long time = 0;
        for (int i = 0; i < segmentIndex && i < segments.size(); i++) {
            time += segments.get(i).durationMs();
        }
        return time;
    }

    public String durationText() {
        long s = totalDurationMs() / 1000;
        return String.format("%d:%02d", s / 60, s % 60);
    }

    public String musicName() {
        if (musicUri != null && !musicUri.isEmpty()) {
            return "本地音乐";
        }
        return style.label + " · 内置音乐";
    }

    /** 供测试与去重比较时间轴是否真的发生了变化。 */
    public String signature() {
        StringBuilder builder = new StringBuilder();
        for (EditSegment segment : segments) {
            builder.append(segment.clip.uri).append('@')
                    .append(segment.inMs).append('-').append(segment.outMs).append(';');
        }
        return builder.toString();
    }

    public void remove(int index) {
        if (index >= 0 && index < segments.size() && segments.size() > 1) {
            segments.remove(index);
        }
    }
}
