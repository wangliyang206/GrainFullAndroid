package com.zqw.mobile.grainfull.mvp.model.autoedit;

/**
 * Description:预置节奏切点表（查表式卡点）。
 *
 * 逆向依据：DJI APK 的 assets/expansion/internal/editor/music/cfg/music.cfg 中，
 * 每首配乐都带 short_template 字段，形如 "00:00-00:18;00:18-00:52;..."，
 * 是一组人工预标注的镜头切点区间。39 首曲只有 35 个唯一模板、多首共用同一序列，
 * 且 libvideoLib.so 内有 "-> select:%f select_out:%d" 按节奏点索引选镜头的日志，
 * 证明 APK 是「查预置节奏表」驱动卡点，而非实时分析音频猜 BPM。
 *
 * 本类把 short_template 的区间特征抽象为「相对权重序列」：区间长度不相等、有强有弱，
 * 镜头跟着节奏起伏走。引擎按将目标时长依权重分配到各镜头，得到与 APK 同构的
 * "切点即卡点"行为。权重序列取 6~8 个为一个循环，映射到 4 种叙事方案。
 *
 * 注意：APK 逐曲的精确切点秒数属于其自有曲库，本项目不能搬运；这里抽象其节奏模式，
 * 做到行为对齐。节奏点真实秒数仍可用真机校时后再标定权重。
 */
public final class RhythmTemplate {

    /** 4 种叙事方案的节奏权重（相对镜头时长），对应 AutoEditEngine 的 scheme 0~3。 */
    private static final int[][] PATTERN_WEIGHTS = {
            {10, 7, 7, 10, 9, 8},       // 0 原序顺剪 · 稳定
            {7, 6, 11, 6, 8, 6},        // 1 高潮开场 · 快切
            {11, 6, 11, 6, 9, 7},       // 2 交叉叙事 · 对比
            {13, 11, 9, 8, 7, 6}        // 3 情绪递进 · 慢燃
    };

    /** 节奏模板名称，与 AutoEditEngine.RHYTHM_NAMES 语义一致，供界面显示。 */
    private static final String[] PATTERN_NAMES = {
            "稳定 4-2-2-4", "快切 2-2-4-2", "对比 2-4-2-2", "慢燃 4-2-4-2"
    };

    private RhythmTemplate() {
    }

    public static int schemeCount() {
        return PATTERN_WEIGHTS.length;
    }

    public static String nameOf(int scheme) {
        int index = ((scheme % PATTERN_NAMES.length) + PATTERN_NAMES.length) % PATTERN_NAMES.length;
        return PATTERN_NAMES[index];
    }

    /** 取第 index 个镜头在给定方案下的节奏权重（循环填充）。 */
    public static double weightAt(int index, int scheme) {
        int safe = ((scheme % PATTERN_WEIGHTS.length) + PATTERN_WEIGHTS.length) % PATTERN_WEIGHTS.length;
        int[] w = PATTERN_WEIGHTS[safe];
        return w[index % w.length];
    }

    /**
     * 把目标总时长按节奏权重分配到 count 个镜头。
     * 每个结果被钳制在 [minMs, maxMs]，并修正取整误差使总和尽量等于 totalMs。
     * 这就是 APK "short_template 切点区间" 的相对时长版本。
     */
    public static long[] allocate(int count, long totalMs, int scheme, long minMs, long maxMs) {
        long[] result = new long[count];
        if (count <= 0) return result;
        if (minMs < 0) minMs = 0;
        if (maxMs < minMs) maxMs = minMs;

        double sum = 0;
        for (int i = 0; i < count; i++) sum += weightAt(i, scheme);
        if (sum <= 0) {
            for (int i = 0; i < count; i++) result[i] = Math.max(minMs, Math.min(maxMs, totalMs / count));
            return result;
        }

        long assigned = 0;
        for (int i = 0; i < count; i++) {
            long v = Math.round(totalMs * weightAt(i, scheme) / sum);
            v = Math.max(minMs, Math.min(maxMs, v));
            result[i] = v;
            assigned += v;
        }

        // 分摊取整/钳制带来的误差，优先调整离目标最近的镜头，保证总和贴近 totalMs。
        long diff = totalMs - assigned;
        int guard = 0;
        int maxGuard = count * 8 + 16;
        while (diff != 0 && guard++ < maxGuard) {
            boolean changed = false;
            for (int i = 0; i < count && diff != 0; i++) {
                long room = diff > 0 ? (maxMs - result[i]) : (result[i] - minMs);
                if (room <= 0) continue;
                long step = Math.min(Math.abs(diff), Math.min(room, 120L));
                if (step <= 0) continue;
                if (diff > 0) {
                    result[i] += step;
                    diff -= step;
                } else {
                    result[i] -= step;
                    diff += step;
                }
                changed = true;
            }
            if (!changed) break;
        }
        return result;
    }
}
