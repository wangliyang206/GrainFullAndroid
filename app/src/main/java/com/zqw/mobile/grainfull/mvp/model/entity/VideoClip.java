package com.zqw.mobile.grainfull.mvp.model.entity;

import android.net.Uri;

import java.util.ArrayList;
import java.util.List;

/**
 * Description:自动编辑素材(视频片段)
 */
public class VideoClip {
    public String uri;
    public String name;
    public long durationMs;
    public int width;
    public int height;
    public int rotation;
    public long dateAdded;
    /** 视频编码格式(avc/hevc), 混流拼接要求一致 */
    public String mime;

    // 以下为"精华识别"结果
    public double sharpness;
    public double motion;
    public double exposure;
    /** 噪声水平（0~1，越高越差），对齐 APK libVision.so 的 BaselineNoise 信号。 */
    public double noise;
    /** 场景评分（帧间直方图变化，0~1），对齐 APK 的 get_scene_score / lavfi.scene_score。 */
    public double sceneScore;
    /** 色彩丰富度（饱和度+对比度，0~1），对齐 APK 的 BestQualityScale 类色彩信号。 */
    public double colorfulness;
    public double score;
    public long bestInMs;
    public String thumbPath;

    /** 全片采样得到的高光候选中心，按时间排列；不要在工程文件中持久化分析缓存。 */
    public final List<HighlightWindow> highlights = new ArrayList<>();

    public static class HighlightWindow {
        public final long centerMs;
        public final double score;

        public HighlightWindow(long centerMs, double score) {
            this.centerMs = centerMs;
            this.score = score;
        }
    }

    public VideoClip(Uri uri) {
        this.uri = uri.toString();
    }

    /** 供反序列化和纯 JVM 算法测试使用。 */
    public VideoClip(String uri) {
        this.uri = uri;
    }

    public Uri getUri() {
        return Uri.parse(uri);
    }

    public String durationText() {
        long s = durationMs / 1000;
        return String.format("%d:%02d", s / 60, s % 60);
    }
}
