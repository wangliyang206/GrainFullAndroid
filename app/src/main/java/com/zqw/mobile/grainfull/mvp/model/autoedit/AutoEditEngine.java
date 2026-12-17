package com.zqw.mobile.grainfull.mvp.model.autoedit;

import com.zqw.mobile.grainfull.mvp.model.entity.AutoEditProject;

import com.zqw.mobile.grainfull.mvp.model.entity.AutoEditStyle;
import com.zqw.mobile.grainfull.mvp.model.entity.EditSegment;
import com.zqw.mobile.grainfull.mvp.model.entity.VideoClip;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * 自动编辑时间轴引擎。
 *
 * 逆向能确认的原 APK 约束只有“6 秒 moment、按音乐节拍重排、重新生成会换一种剪法”，
 * 业务算法本身被加固，拿不到实现。因此这里采用可解释的启发式规则：
 * 全片多窗口打分 -> 每条素材至少贡献一个镜头 -> 按方案加权抽取补充镜头 ->
 * 按叙事方案排序 -> 按节奏模板量化镜头时长。
 */
public final class AutoEditEngine {
    public static final int MAX_SEGMENTS = 40;
    public static final long MAX_TOTAL_MS = 60 * 1000L;
    private static final long MIN_TOTAL_MS = 12 * 1000L;
    private static final long MIN_SEGMENT_MS = 1200L;
    private static final long MAX_SEGMENT_MS = 6000L;
    /**
     * 目标镜头时长：成片总时长按它收敛段数，让每个高光片段落在约 4~5 秒。
     * 原来用 MIN_SEGMENT_MS(1.2s) 算容量，28 秒成片被切成约 14 段×2 秒——
     * 片段过短使预览切镜次数翻倍、转场占比升高、GOP seek 频繁落空，是切镜顿挫的放大器。
     * 改为按目标时长收敛后，28 秒约 6 段×4.7 秒，切镜次数与转场占比同步下降。
     * 仍保留 rhythm 权重起伏，段长在 [4.5s 上下] 有强弱变化，不退化成等长切片。
     */
    private static final long TARGET_SEGMENT_MS = 4500L;
    private static final long DURATION_QUANTUM_MS = 2000L;
    private static final double HIGHLIGHT_RATIO = 0.125;
    private static final long MIN_WINDOW_GAP_MS = 4500L;

    private static final int SCHEME_COUNT = RhythmTemplate.schemeCount();
    private static final String[] SCHEME_NAMES = {
            "原序顺剪 · 稳定节奏",
            "高潮开场 · 快切节奏",
            "交叉叙事 · 对比节奏",
            "情绪递进 · 慢燃节奏"
    };
    private static final String[] OPENING_TEXTS = {
            "旅行漫记", "途中光影", "此刻出发", "一路向前"
    };
    private static final int[] SCHEME_FILTER_COLORS = {
            0x22FFB74D, 0x2264B5F6, 0x22F4A642, 0x22A78BFA
    };
    private static final long[] SCHEME_TRANSITION_MS = {380L, 450L, 540L, 650L};
    private static final int[][] SCHEME_RHYTHMS = {
            {4, 2, 2, 4},
            {2, 2, 4, 2},
            {2, 4, 2, 2},
            {4, 2, 4, 2}
    };

    public static class BuildResult {
        public AutoEditProject project = new AutoEditProject();
        public int excluded;
        public int truncated;
    }

    private static class Candidate {
        final VideoClip clip;
        final long centerMs;
        final double score;
        double priority;
        long inMs;
        long outMs;

        Candidate(VideoClip clip, long centerMs, double score) {
            this.clip = clip;
            this.centerMs = centerMs;
            this.score = score;
            this.inMs = centerMs;
        }
    }

    private AutoEditEngine() {
    }

    /** 种子决定方案编号，保证同一组素材与种子可复现。 */
    public static int schemeOf(long seed) {
        return (int) Math.floorMod(seed, SCHEME_COUNT);
    }

    /** 重新生成时换一个方案种子，避免“摇一次还是同一版”。 */
    public static long nextSeed(long previousSeed, int previousScheme) {
        long candidate = Math.max(System.nanoTime(), previousSeed + 1L);
        for (int i = 0; i < 16; i++) {
            if (schemeOf(candidate) != previousScheme) return candidate;
            candidate += 37L;
        }
        return candidate + 1L;
    }

    public static BuildResult build(List<VideoClip> clips, AutoEditStyle style, long seed) {
        return build(clips, style, seed, null);
    }

    public static BuildResult build(List<VideoClip> clips, AutoEditStyle style, long seed,
                                    BeatAnalyzer.Result beat) {
        return build(clips, style, seed, beat, -1);
    }

    /**
     * @param rhythmScheme 节奏模板覆盖（>=0 时按曲目绑定的节奏模板卡点），-1 表示用叙事方案。
     *                     切曲时只改变卡点节奏，保留叙事方案/文案/滤镜。
     */
    public static BuildResult build(List<VideoClip> clips, AutoEditStyle style, long seed,
                                    BeatAnalyzer.Result beat, int rhythmScheme) {
        BuildResult result = new BuildResult();
        AutoEditProject project = result.project;
        int scheme = schemeOf(seed);
        final int beatScheme = rhythmScheme >= 0 ? rhythmScheme : scheme;
        project.style = style;
        project.seed = seed;
        project.scheme = scheme;
        project.schemeName = SCHEME_NAMES[scheme];
        project.rhythmName = RhythmTemplate.nameOf(beatScheme);
        project.openingText = OPENING_TEXTS[scheme];
        project.filterColor = scheme == 0 ? style.filterColor : SCHEME_FILTER_COLORS[scheme];
        // 8 款调色滤镜 / 8 款转场由 seed 的不同位段派生，覆盖全部预设（方案只有 4 种，
        // 若直接用 scheme%8 则后 4 款永远用不上）。用低位与商数两段，配合 nextSeed 的
        // 递增步长，让"重新生成"每次能看到不同的滤镜+转场组合。
        project.filterStyle = Math.floorMod((int) seed, AutoEditFilter.values().length);
        project.transitionType = Math.floorMod((int) seed / AutoEditTransition.values().length,
                AutoEditTransition.values().length);
        project.transitionMs = SCHEME_TRANSITION_MS[scheme];
        project.musicResId = style.musicResId;
        if (beat != null && beat.confidence > 0.08 && beat.bpm >= 60 && beat.bpm <= 180) {
            project.bpm = beat.bpm;
            project.beatOffsetMs = Math.max(0, beat.offsetMs);
        }
        if (clips == null || clips.isEmpty()) return result;

        List<VideoClip> valid = new ArrayList<>();
        long sourceDuration = 0;
        for (VideoClip clip : clips) {
            if (clip != null && clip.durationMs >= VideoRepository.MIN_CLIP_MS && clip.bestInMs >= 0) {
                valid.add(clip);
                sourceDuration += clip.durationMs;
            } else {
                result.excluded++;
            }
        }
        if (valid.isEmpty()) return result;

        long targetTotal = Math.round(sourceDuration * HIGHLIGHT_RATIO / DURATION_QUANTUM_MS)
                * DURATION_QUANTUM_MS;
        // 多素材时给每条素材留出至少一个镜头，避免高分素材把其他素材全部挤掉。
        long perClipBaseline = Math.min(MAX_SEGMENTS, valid.size()) * MAX_SEGMENT_MS;
        targetTotal = Math.max(targetTotal, perClipBaseline);
        targetTotal = Math.max(MIN_TOTAL_MS, Math.min(MAX_TOTAL_MS, targetTotal));
        targetTotal = Math.min(targetTotal, sourceDuration);
        if (valid.size() > MAX_SEGMENTS) {
            result.truncated += valid.size() - MAX_SEGMENTS;
        }

        Random random = new Random(seed);
        long beatMs = project.beatPeriodMs();
        List<Candidate> pool = new ArrayList<>();
        for (VideoClip clip : valid) {
            if (clip.highlights.isEmpty()) {
                pool.add(new Candidate(clip, clip.bestInMs + 1500L, clip.score));
            } else {
                for (VideoClip.HighlightWindow window : clip.highlights) {
                    pool.add(new Candidate(clip, window.centerMs, window.score));
                }
            }
        }
        for (Candidate candidate : pool) {
            candidate.priority = priority(candidate, scheme, random.nextDouble());
        }
        List<Candidate> ranked = new ArrayList<>(pool);
        Collections.sort(ranked, (a, b) -> {
            int order = Double.compare(b.priority, a.priority);
            return order != 0 ? order : chronology(a.clip, b.clip, a.centerMs, b.centerMs);
        });

        List<Candidate> chosen = new ArrayList<>();
        boolean[] used = new boolean[ranked.size()];
        Set<VideoClip> covered = Collections.newSetFromMap(new IdentityHashMap<VideoClip, Boolean>());
        int maxClips = Math.min(valid.size(), MAX_SEGMENTS);
        for (int i = 0; i < ranked.size() && chosen.size() < maxClips; i++) {
            Candidate candidate = ranked.get(i);
            if (covered.contains(candidate.clip)) continue;
            used[i] = true;
            covered.add(candidate.clip);
            chosen.add(candidate);
        }

        // 补充镜头仍按方案优先级取，但同一素材内必须拉开窗口，避免连续重复画面。
        int bpm = project.effectiveBpm();
        for (int i = 0; i < ranked.size() && chosen.size() < MAX_SEGMENTS; i++) {
            if (used[i]) continue;
            Candidate candidate = ranked.get(i);
            if (!canUse(chosen, candidate)) continue;
            used[i] = true;
            chosen.add(candidate);
            if (roughTotal(chosen, style, bpm, scheme) >= targetTotal) break;
        }

        List<Candidate> ordered = orderForScheme(chosen, scheme);
        boolean tinySource = valid.size() == 1 && sourceDuration <= MIN_TOTAL_MS && ordered.size() == 1;

        // 卡点换源（对齐 APK 的 short_template 查表式卡点）：
        // 按预置节奏切点表把目标总时长分配到各镜头，区间长度随节奏强弱起伏，
        // 不再用"实时猜 BPM -> 均匀拍点量化"那种每镜头等长的做法。
        // 按目标镜头时长收敛段数（28s / 4.5s ≈ 6 段），让每段落在约 4~5 秒，
        // 从源头减少预览切镜次数、转场占比与 GOP seek 落空概率，减轻切镜顿挫。
        // 截断必须带覆盖保护：先给每个素材保底一个镜头，再按叙事顺序补足，
        // 否则直接取前 N 个会让镜头集中在少数素材上，破坏"每个素材至少一个镜头"。
        int capacity = Math.max(1, (int) (targetTotal / TARGET_SEGMENT_MS));
        capacity = Math.max(capacity, Math.min(valid.size(), MAX_SEGMENTS));
        List<Candidate> selected = capWithCoverage(ordered, capacity);
        int usable = selected.size();
        long[] lengths = RhythmTemplate.allocate(usable, targetTotal, beatScheme,
                MIN_SEGMENT_MS, MAX_SEGMENT_MS);
        boolean beatValid = beat != null && beat.confidence > 0.08
                && beat.bpm >= 60 && beat.bpm <= 180;

        long total = 0;
        EditSegment previous = null;
        for (int i = 0; i < usable; i++) {
            Candidate candidate = selected.get(i);
            long length = lengths[i];
            // 仅在拿到真实音乐节拍分析时，把切点温和吸附到半拍网格（对齐音乐重音）；
            // 无分析时直接用预置模板的节奏点，不做均匀量化。
            if (beatValid && beatMs > 0) {
                long halfBeat = Math.max(1L, beatMs / 2);
                long snapped = Math.round((double) length / halfBeat) * halfBeat;
                length = Math.max(MIN_SEGMENT_MS, Math.min(MAX_SEGMENT_MS, snapped));
            }
            length = Math.min(length, Math.max(MIN_SEGMENT_MS, candidate.clip.durationMs));
            if (tinySource) length = Math.max(MIN_SEGMENT_MS, candidate.clip.durationMs - 100L);

            long jitter = (long) ((random.nextDouble() - 0.5) * beatMs * 0.3);
            long in = candidate.centerMs + jitter - length / 2;
            long latestIn = Math.max(0, candidate.clip.durationMs - length);
            in = Math.max(0, Math.min(in, latestIn));
            if (previous != null && previous.clip == candidate.clip
                    && in < previous.outMs + 250L) {
                long earliest = previous.outMs + 250L;
                if (earliest > latestIn) continue;
                in = Math.max(in, earliest);
                length = Math.min(length, candidate.clip.durationMs - in);
            }
            if (length < MIN_SEGMENT_MS) continue;
            long remaining = targetTotal - total;
            if (remaining < MIN_SEGMENT_MS) {
                result.truncated++;
                break;
            }
            length = Math.min(length, remaining);
            long out = in + length;
            if (out <= in || out > candidate.clip.durationMs) continue;
            candidate.inMs = in;
            candidate.outMs = out;
            previous = new EditSegment(candidate.clip, in, out);
            project.segments.add(previous);
            total += length;
        }

        VideoClip reference = valid.get(0);
        project.width = reference.width;
        project.height = reference.height;
        project.rotation = reference.rotation;
        project.originalVoice = true;
        project.filterOn = true;
        project.openingOn = true;
        project.transitionOn = true;
        return result;
    }

    private static double priority(Candidate candidate, int scheme, double randomValue) {
        double jitter = (randomValue - 0.5) * 0.4;
        double position = candidate.clip.durationMs > 0
                ? (double) candidate.centerMs / candidate.clip.durationMs : 0.5;
        switch (scheme) {
            case 1:
                return candidate.score + candidate.clip.motion * 0.22 + jitter * 0.55;
            case 2:
                return candidate.score + Math.abs(position - 0.5) * 0.14 + jitter * 0.5;
            case 3:
                return candidate.score + position * 0.12 + jitter * 0.32;
            case 0:
            default:
                return candidate.score + jitter * 0.12;
        }
    }

    /**
     * 将镜头列表收敛到 limit 个，同时保证每个素材至少保留一个镜头。
     * 第一轮按叙事顺序遍历，把每个首次出现的素材保底选入；第二轮再按叙事顺序
     * 补足剩余名额。这样既控制了总段数（拉长单段时长），又不丢失素材覆盖。
     */
    private static List<Candidate> capWithCoverage(List<Candidate> ordered, int limit) {
        if (limit <= 0 || ordered.isEmpty()) return new ArrayList<>();
        if (ordered.size() <= limit) return new ArrayList<>(ordered);
        List<Candidate> result = new ArrayList<>(limit);
        Set<VideoClip> covered = Collections.newSetFromMap(new IdentityHashMap<VideoClip, Boolean>());
        Set<Candidate> taken = Collections.newSetFromMap(new IdentityHashMap<Candidate, Boolean>());
        // 第一轮：每个素材保底一个
        for (Candidate c : ordered) {
            if (result.size() >= limit) break;
            if (covered.add(c.clip)) {
                result.add(c);
                taken.add(c);
            }
        }
        // 第二轮：按叙事顺序补足剩余名额
        if (result.size() < limit) {
            for (Candidate c : ordered) {
                if (result.size() >= limit) break;
                if (!taken.contains(c)) {
                    result.add(c);
                    taken.add(c);
                }
            }
        }
        // 保持叙事顺序（保底轮可能改变了相对次序）
        Collections.sort(result, (a, b) -> ordered.indexOf(a) - ordered.indexOf(b));
        return result;
    }

    private static boolean canUse(List<Candidate> chosen, Candidate candidate) {
        for (Candidate other : chosen) {
            if (other.clip == candidate.clip
                    && Math.abs(other.centerMs - candidate.centerMs) < MIN_WINDOW_GAP_MS) {
                return false;
            }
        }
        return true;
    }

    private static long roughTotal(List<Candidate> chosen, AutoEditStyle style, int bpm, int scheme) {
        long total = 0;
        for (int i = 0; i < chosen.size(); i++) {
            total += style.segmentMs(i, bpm, SCHEME_RHYTHMS[scheme]);
        }
        return total;
    }

    private static List<Candidate> orderForScheme(List<Candidate> chosen, int scheme) {
        List<Candidate> chronological = new ArrayList<>(chosen);
        Collections.sort(chronological, (a, b) ->
                chronology(a.clip, b.clip, a.inMs, b.inMs));
        if (scheme == 1) {
            int peak = 0;
            for (int i = 1; i < chronological.size(); i++) {
                if (chronological.get(i).score > chronological.get(peak).score) peak = i;
            }
            List<Candidate> result = new ArrayList<>();
            result.add(chronological.get(peak));
            for (int i = 0; i < chronological.size(); i++) {
                if (i != peak) result.add(chronological.get(i));
            }
            return result;
        }
        if (scheme == 2) {
            Map<VideoClip, List<Candidate>> groups = new LinkedHashMap<>();
            for (Candidate candidate : chronological) {
                List<Candidate> group = groups.get(candidate.clip);
                if (group == null) {
                    group = new ArrayList<>();
                    groups.put(candidate.clip, group);
                }
                group.add(candidate);
            }
            List<Candidate> result = new ArrayList<>();
            boolean added;
            do {
                added = false;
                for (List<Candidate> group : groups.values()) {
                    if (!group.isEmpty()) {
                        result.add(group.remove(0));
                        added = true;
                    }
                }
            } while (added);
            return result;
        }
        if (scheme == 3) {
            List<Candidate> result = new ArrayList<>(chronological);
            Collections.sort(result, (a, b) -> {
                int order = Double.compare(a.score, b.score);
                return order != 0 ? order : chronology(a.clip, b.clip, a.inMs, b.inMs);
            });
            return result;
        }
        return chronological;
    }

    private static int chronology(VideoClip a, VideoClip b, long timeA, long timeB) {
        int date = Long.compare(a.dateAdded, b.dateAdded);
        if (date != 0) return date;
        int uri = a.uri.compareTo(b.uri);
        return uri != 0 ? uri : Long.compare(timeA, timeB);
    }

    private static long snapToBeat(long value, long beatMs, long offsetMs) {
        if (beatMs <= 0) return value;
        long beats = Math.max(1L, Math.round((double) (value - offsetMs) / beatMs));
        long snapped = offsetMs + beats * beatMs;
        return Math.max(MIN_SEGMENT_MS, Math.min(MAX_SEGMENT_MS, snapped));
    }
}
