package com.zqw.mobile.grainfull.mvp.model.autoedit;

/**
 * Description:转场预设（导出层 GLES shader 实现）。
 *
 * 逆向依据：DJI APK 的 libvideoLib.so 含 8 款 quick_movie 转场与 CCrosszoomFilter
 * 等 GPU Filter 类。本项目当前只有一种 smoothstep 溶解，此处扩展为 8 种转场类型，
 * 通过 uniform uTransitionType 在 COMPOSITE shader 中选择，做到类型集合对齐。
 *
 * 注意：预览层用 MediaPlayer+SurfaceView 交叉溶解，无法逐帧复现全部转场；
 * 转场在导出成片中完整呈现。这是播放器架构限制，非算法缺失。
 */
public enum AutoEditTransition {
    DISSOLVE(0, "溶解"),
    FADE_BLACK(1, "淡入黑"),
    SLIDE_LEFT(2, "左推入"),
    SLIDE_UP(3, "上推入"),
    ZOOM_IN(4, "推近"),
    ZOOM_OUT(5, "拉远"),
    WHITE_FLASH(6, "闪白"),
    GRAY_FADE(7, "灰度淡入");

    public final int shaderType;
    public final String name;

    AutoEditTransition(int shaderType, String name) {
        this.shaderType = shaderType;
        this.name = name;
    }

    public static AutoEditTransition get(int index) {
        AutoEditTransition[] values = values();
        return values[((index % values.length) + values.length) % values.length];
    }

    public static int count() {
        return values().length;
    }
}
