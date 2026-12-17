package com.zqw.mobile.grainfull.mvp.model.autoedit;

/**
 * 轻量级节拍分析器：PCM 能量包络 -> 正向通量 -> 自相关估计 BPM -> 搜索最佳相位。
 * 不使用网络和模型，适合在换本地音乐后快速重建卡点时间轴。
 */
public final class BeatAnalyzer {
    public static final int DEFAULT_RATE = 44100;
    private static final int FRAME = 1024;
    private static final int HOP = 512;

    public static class Result {
        public int bpm;
        public long offsetMs;
        public double confidence;

        public Result(int bpm, long offsetMs, double confidence) {
            this.bpm = bpm;
            this.offsetMs = offsetMs;
            this.confidence = confidence;
        }
    }

    private BeatAnalyzer() {
    }

    public static Result analyze(short[] pcm, int channels, int sampleRate) {
        if (pcm == null || pcm.length < FRAME * 2 || channels <= 0 || sampleRate <= 0) {
            return fallback();
        }
        int frames = pcm.length / channels;
        int envelopeSize = Math.max(1, (frames - FRAME) / HOP + 1);
        double[] energy = new double[envelopeSize];
        for (int i = 0; i < envelopeSize; i++) {
            int start = i * HOP * channels;
            int end = Math.min(pcm.length, start + FRAME * channels);
            double sum = 0;
            int count = 0;
            for (int p = start; p + channels <= end; p += channels) {
                double v = pcm[p] / 32768.0;
                sum += v * v;
                count++;
            }
            energy[i] = count == 0 ? 0 : Math.sqrt(sum / count);
        }

        double[] onset = new double[energy.length];
        double mean = 0;
        for (int i = 1; i < energy.length; i++) {
            onset[i] = Math.max(0, energy[i] - energy[i - 1]);
            mean += onset[i];
        }
        mean /= Math.max(1, onset.length);
        for (int i = 0; i < onset.length; i++) {
            onset[i] = Math.max(0, onset[i] - mean);
        }

        double frameRate = (double) sampleRate / HOP;
        int minLag = Math.max(2, (int) Math.round(frameRate * 60.0 / 180.0));
        int maxLag = Math.min(onset.length / 2, (int) Math.round(frameRate * 60.0 / 60.0));
        double bestScore = -1;
        int bestLag = Math.max(minLag, (int) Math.round(frameRate * 60.0 / 120.0));
        double scoreSum = 0;
        for (int lag = minLag; lag <= maxLag; lag++) {
            double score = 0;
            for (int i = lag; i < onset.length; i++) {
                score += onset[i] * onset[i - lag];
            }
            score /= (onset.length - lag);
            scoreSum += Math.max(0, score);
            // 轻微偏好 90~140 BPM，避免把半速/倍速误判为主节拍。
            double bpm = 60.0 * frameRate / lag;
            double preference = bpm >= 85 && bpm <= 145 ? 1.08 : 1.0;
            score *= preference;
            if (score > bestScore) {
                bestScore = score;
                bestLag = lag;
            }
        }
        if (bestScore <= 0 || scoreSum <= 0) {
            return fallback();
        }

        double bpm = 60.0 * frameRate / bestLag;
        while (bpm < 70) {
            bestLag = Math.max(2, bestLag / 2);
            bpm = 60.0 * frameRate / bestLag;
        }
        while (bpm > 180) {
            bestLag++;
            bpm = 60.0 * frameRate / bestLag;
        }

        int bestPhase = 0;
        double phaseScore = -1;
        for (int phase = 0; phase < bestLag; phase++) {
            double score = 0;
            for (int i = phase; i < onset.length; i += bestLag) {
                score += onset[i];
            }
            if (score > phaseScore) {
                phaseScore = score;
                bestPhase = phase;
            }
        }
        double confidence = Math.min(1.0, bestScore / (scoreSum / Math.max(1, maxLag - minLag + 1)) / 8.0);
        return new Result((int) Math.round(bpm), Math.round(bestPhase * 1000.0 / frameRate), confidence);
    }

    public static Result fallback() {
        return new Result(120, 0, 0);
    }
}
