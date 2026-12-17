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
    private static final long DURATION_QUANTUM_MS = 2000L;
    private static final double HIGHLIGHT_RATIO = 0.125;
    private static final long MIN_WINDOW_GAP_MS = 4500L;

    private static final int SCHEME_COUNT = 4;
    private static final String[] SCHEME_NAMES = {
            "原序顺剪 · 稳定节奏",
            "高潮开场 · 快切节奏",
            "交叉叙事 · 对比节奏",
            "情绪递进 · 慢燃节奏"
    };
    private static final String[] RHYTHM_NAMES = {
            "稳定 4-2-2-4", "快切 2-2-4-2", "对比 2-4-2-2", "慢燃 4-2-4-2"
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
        BuildResult result = new BuildResult();
        AutoEditProject project = result.project;
        int scheme = schemeOf(seed);
        project.style = style;
        project.seed = seed;
        project.scheme = scheme;
        project.schemeName = SCHEME_NAMES[scheme];
        project.rhythmName = RHYTHM_NAMES[scheme];
        project.openingText = OPENING_TEXTS[scheme];
        project.filterColor = scheme == 0 ? style.filterColor : SCHEME_FILTER_COLORS[scheme];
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
        long total = 0;
        EditSegment previous = null;
        boolean tinySource = valid.size() == 1 && sourceDuration <= MIN_TOTAL_MS && ordered.size() == 1;
        for (int i = 0; i < ordered.size(); i++) {
            long remaining = targetTotal - total;
            if (remaining < MIN_SEGMENT_MS) {
                result.truncated++;
                break;
            }
            Candidate candidate = ordered.get(i);
            long length = style.segmentMs(i, bpm, SCHEME_RHYTHMS[scheme]);
            length = snapToBeat(length, beatMs, project.beatOffsetMs);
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
