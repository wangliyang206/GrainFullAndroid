package com.zqw.mobile.grainfull.mvp.model.autoedit;

import com.zqw.mobile.grainfull.mvp.model.entity.AutoEditStyle;
import com.zqw.mobile.grainfull.mvp.model.entity.EditSegment;
import com.zqw.mobile.grainfull.mvp.model.entity.VideoClip;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class AutoEditAlgorithmsTest {
    @Test
    public void detectsClickTrackTempoAndPhase() {
        int rate = 44100;
        int seconds = 20;
        short[] pcm = new short[rate * seconds * 2];
        int beatFrames = rate * 60 / 120;
        for (int beat = 0; beat * beatFrames < rate * seconds; beat++) {
            int start = beat * beatFrames;
            for (int i = 0; i < 1800 && start + i < rate * seconds; i++) {
                short value = (short) (24000 * Math.exp(-i / 180.0));
                pcm[(start + i) * 2] = value;
                pcm[(start + i) * 2 + 1] = value;
            }
        }
        BeatAnalyzer.Result result = BeatAnalyzer.analyze(pcm, 2, rate);
        assertTrue("BPM should be close to 120 but was " + result.bpm,
                result.bpm >= 118 && result.bpm <= 122);
        assertTrue("Phase should stay within one analysis hop", result.offsetMs < 30);
        assertTrue("Click track should have positive confidence", result.confidence > 0);
    }

    @Test
    public void silenceFallsBackWithoutFakeBeat() {
        BeatAnalyzer.Result result = BeatAnalyzer.analyze(new short[44100 * 2], 2, 44100);
        assertEquals(120, result.bpm);
        assertEquals(0.0, result.confidence, 0.0);
    }

    @Test
    public void longVideoProducesMultipleHighlightsInsteadOfOneShortClip() {
        VideoClip clip = new VideoClip((String) null);
        clip.uri = "content://video/1";
        clip.durationMs = 226000L;
        clip.width = 1920;
        clip.height = 1080;
        clip.bestInMs = 1000L;
        clip.dateAdded = 100L;
        for (long time = 1500; time < clip.durationMs; time += 3000) {
            double score = 0.2 + 0.8 * Math.abs(Math.sin(time / 17000.0));
            clip.highlights.add(new VideoClip.HighlightWindow(time, score));
        }
        AutoEditEngine.BuildResult result = AutoEditEngine.build(
                Collections.singletonList(clip), AutoEditStyle.RECOMMEND, 4L);
        assertTrue("A 226s source should yield several highlights", result.project.segments.size() >= 4);
        long duration = result.project.totalDurationMs();
        assertTrue("Expected about 28s but was " + duration, duration >= 26000 && duration <= 30000);
        long previousIn = -1;
        long previousOut = -1;
        for (EditSegment segment : result.project.segments) {
            assertTrue("Windows must not overlap", segment.inMs >= previousOut);
            assertTrue("Windows must follow source chronology", segment.inMs >= previousIn);
            assertTrue("Each window must be at least 1.2s", segment.durationMs() >= 1200);
            previousIn = segment.inMs;
            previousOut = segment.outMs;
        }
    }

    @Test
    public void longVideoUsesLongerShotsToReduceCutFrequency() {
        // 3分45秒级别的源视频，片段应落在约 4~5 秒，镜头数收敛到个位数，
        // 以减少预览切镜次数/转场占比/GOP seek 落空导致的顿挫。
        VideoClip clip = new VideoClip((String) null);
        clip.uri = "content://video/longshot/1";
        clip.durationMs = 225000L;
        clip.width = 1920;
        clip.height = 1080;
        clip.bestInMs = 1000L;
        clip.dateAdded = 100L;
        for (long time = 1500; time < clip.durationMs; time += 3000) {
            double score = 0.2 + 0.8 * Math.abs(Math.sin(time / 17000.0));
            clip.highlights.add(new VideoClip.HighlightWindow(time, score));
        }
        AutoEditEngine.BuildResult result = AutoEditEngine.build(
                Collections.singletonList(clip), AutoEditStyle.RECOMMEND, 4L);
        int shots = result.project.segments.size();
        assertTrue("Long source should use few, long shots (got " + shots + ")", shots <= 8);
        double avg = result.project.totalDurationMs() / (double) shots;
        assertTrue("Average shot should be ~4-5s (got " + avg + "ms)",
                avg >= 3500 && avg <= 5800);
        for (EditSegment segment : result.project.segments) {
            assertTrue("Each shot should be at least ~3s", segment.durationMs() >= 3000);
        }
    }

    @Test
    public void shortVideoFallsBackToAvailableDuration() {
        VideoClip clip = new VideoClip((String) null);
        clip.uri = "content://video/2";
        clip.durationMs = 6000L;
        clip.bestInMs = 0L;
        AutoEditEngine.BuildResult result = AutoEditEngine.build(
                Collections.singletonList(clip), AutoEditStyle.RECOMMEND, 4L);
        assertEquals(1, result.project.segments.size());
        assertTrue(result.project.totalDurationMs() >= 5000);
        assertTrue(result.project.totalDurationMs() <= 6000);
    }

    @Test
    public void multipleVideosEachContributeAtLeastOneHighlight() {
        List<VideoClip> clips = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            VideoClip clip = new VideoClip((String) null);
            clip.uri = "content://video/multi/" + i;
            clip.durationMs = 60000L;
            clip.bestInMs = 1000L;
            clip.dateAdded = 100L + i;
            for (long time = 1500; time < clip.durationMs; time += 3000L) {
                clip.highlights.add(new VideoClip.HighlightWindow(
                        time, 0.2 + 0.8 * Math.abs(Math.sin(time / 7000.0 + i))));
            }
            clips.add(clip);
        }
        AutoEditEngine.BuildResult result = AutoEditEngine.build(
                clips, AutoEditStyle.RECOMMEND, 4L);
        Set<String> usedUris = new HashSet<>();
        for (EditSegment segment : result.project.segments) usedUris.add(segment.clip.uri);
        assertEquals("Every selected video should contribute a shot", 3, usedUris.size());
        assertTrue(result.project.totalDurationMs() >= 18000L);
        assertTrue(result.project.totalDurationMs() <= 60000L);
    }

    @Test
    public void regenerateChangesHighlightsOrderRhythmAndStyle() {
        List<VideoClip> clips = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            VideoClip clip = new VideoClip((String) null);
            clip.uri = "content://video/scheme/" + i;
            clip.durationMs = 90000L;
            clip.bestInMs = 1000L;
            clip.dateAdded = 200L + i;
            clip.motion = 0.3 + i * 0.1;
            for (long time = 1500; time < clip.durationMs; time += 3000L) {
                clip.highlights.add(new VideoClip.HighlightWindow(
                        time, 0.2 + 0.8 * Math.abs(Math.sin(time / 9000.0 + i))));
            }
            clips.add(clip);
        }
        AutoEditEngine.BuildResult first = AutoEditEngine.build(
                clips, AutoEditStyle.RECOMMEND, 4L);
        AutoEditEngine.BuildResult second = AutoEditEngine.build(
                clips, AutoEditStyle.RECOMMEND, 5L);
        assertFalse(first.project.scheme == second.project.scheme);
        assertFalse(first.project.signature().equals(second.project.signature()));
        assertFalse(first.project.openingText.equals(second.project.openingText));
        assertFalse(first.project.filterColor == second.project.filterColor);
        assertFalse(first.project.transitionMs == second.project.transitionMs);
        assertFalse(first.project.rhythmName.equals(second.project.rhythmName));
        long nextSeed = AutoEditEngine.nextSeed(4L, first.project.scheme);
        assertFalse(AutoEditEngine.schemeOf(nextSeed) == first.project.scheme);
    }

    @Test
    public void rhythmTemplateAllocatesUnevenNonUniformShotLengths() {
        // 对齐 APK short_template：镜头时长随节奏强弱起伏，而不是每镜头等长。
        long[] lengths = RhythmTemplate.allocate(12, 28000L, 1, 1200L, 6000L);
        long sum = 0;
        double min = Double.MAX_VALUE, max = 0;
        for (long len : lengths) {
            assertTrue("Shot within [1.2s,6s]", len >= 1200 && len <= 6000);
            sum += len;
            min = Math.min(min, len);
            max = Math.max(max, len);
        }
        assertTrue("Total close to target", Math.abs(sum - 28000L) < 200);
        assertTrue("Shots must be non-uniform (max/min > 1.3)", max / min > 1.3);
    }

    @Test
    public void filterAndTransitionPresetsHaveEightVariants() {
        assertEquals(8, AutoEditFilter.values().length);
        assertEquals(8, AutoEditTransition.count());
        // 每个预设都能按索引安全取到（循环回绕）。
        assertEquals(AutoEditFilter.values()[0], AutoEditFilter.get(8));
        assertEquals(AutoEditTransition.DISSOLVE, AutoEditTransition.get(8));
    }

    @Test
    public void resamplingPreservesDurationAndConvertsMonoToStereo() {
        short[] mono = new short[48000];
        for (int i = 0; i < mono.length; i++) mono[i] = (short) (i % 1000);
        short[] output = AudioDecoder.resample(mono, 1, 48000);
        assertEquals(44100 * 2, output.length);
        assertEquals(output[0], output[1]);
        assertEquals(output[200], output[201]);
    }
}
