package com.zqw.mobile.grainfull.mvp.model.autoedit;

/**
 * Description:调色滤镜预设（导出层 GLES 参数化调色）。
 *
 * 逆向依据：DJI APK 的 libvideoLib.so 内嵌 CLutFilter / CCrosszoomFilter /
 * CFadegrayscale 等 GPU Filter 类，assets 编辑器目录含 14 款滤镜与 LUT 资源。
 * 本项目不能搬运 APK 的 LUT 图片，因此把其"具名调色预设"抽象为一组
 * 可解释的调色参数（饱和度/对比度/色温/褪色/叠加色），在导出 shader 里执行，
 * 做到观感行为对齐而非像素级搬运。
 *
 * 每个预设的 tint 同时供预览层纯色叠加使用（MediaPlayer 无法逐像素 LUT）。
 */
public enum AutoEditFilter {
    ORIGINAL("原色", 0x00000000, 1.00f, 1.00f, 0.00f, 0.00f),
    WARM("暖阳", 0x22FFB74D, 1.12f, 1.06f, 0.35f, 0.04f),
    COLD("冷调", 0x2264B5F6, 1.05f, 1.08f, -0.35f, 0.03f),
    VINTAGE("复古", 0x22F4A642, 0.82f, 1.12f, 0.28f, 0.18f),
    MONO("黑白", 0x22000000, 0.00f, 1.20f, 0.00f, 0.05f),
    FRESH("清新", 0x2280CBC4, 1.18f, 1.05f, -0.15f, 0.10f),
    FILM("胶片", 0x223F51B5, 0.92f, 1.14f, 0.12f, 0.20f),
    VIVID("鲜明", 0x22FF5252, 1.35f, 1.10f, 0.08f, 0.00f);

    public final String name;
    /** 预览层纯色叠加色（A/R/G/B），0 表示不加色。 */
    public final int tint;
    /** 饱和度倍率，0=黑白，1=原色，>1=增艳。 */
    public final float saturation;
    /** 对比度倍率。 */
    public final float contrast;
    /** 色温：-1 冷 ~ +1 暖。 */
    public final float warmth;
    /** 褪色/雾化强度 0~1（lift 暗部）。 */
    public final float fade;

    AutoEditFilter(String name, int tint, float saturation, float contrast,
                   float warmth, float fade) {
        this.name = name;
        this.tint = tint;
        this.saturation = saturation;
        this.contrast = contrast;
        this.warmth = warmth;
        this.fade = fade;
    }

    public static AutoEditFilter get(int index) {
        AutoEditFilter[] values = values();
        return values[((index % values.length) + values.length) % values.length];
    }

    /** 导出 shader 需要的 4 个调色参数，顺序：饱和度/对比度/色温/褪色。 */
    public float[] params() {
        return new float[]{saturation, contrast, warmth, fade};
    }
}
