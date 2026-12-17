package com.zqw.mobile.grainfull.mvp.model.autoedit;

import android.content.Context;
import android.graphics.Bitmap;
import android.media.MediaMetadataRetriever;
import android.net.Uri;

import com.zqw.mobile.grainfull.mvp.model.entity.VideoClip;

import java.io.File;
import java.io.FileOutputStream;
import java.security.MessageDigest;
import java.util.Locale;

/**
 * Description:片段"精华"分析。
 * 采样若干帧, 综合 清晰度(Laplacian 方差) / 运动量(帧间差) / 曝光 打分,
 * 得分最高的时间窗口即为该片段的精华区间。
 */
public class VideoAnalyzer {

    private static final int MIN_SAMPLE_COUNT = 16;
    private static final int MAX_SAMPLE_COUNT = 80;
    private static final long SAMPLE_INTERVAL_MS = 3000L;
    private static final int GRAY_SIZE = 48;

    public static class Result {
        public boolean ok;
        public String error;
    }

    public static Result analyze(Context context, VideoClip clip) {
        Result result = new Result();
        MediaMetadataRetriever retriever = new MediaMetadataRetriever();
        try {
            retriever.setDataSource(context, clip.getUri());

            String duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            if (duration != null) {
                clip.durationMs = Long.parseLong(duration);
            }
            String w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH);
            String h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT);
            String r = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION);
            if (w != null) clip.width = Integer.parseInt(w);
            if (h != null) clip.height = Integer.parseInt(h);
            if (r != null) clip.rotation = Integer.parseInt(r);

            if (clip.durationMs < VideoRepository.MIN_CLIP_MS) {
                result.error = "片段时长不足 6 秒";
                return result;
            }

            clip.mime = readVideoMime(context, clip.getUri());

            clip.highlights.clear();
            // 长素材必须保留多个候选窗口，不能只取全片最高分的一个点。
            int n = (int) Math.max(MIN_SAMPLE_COUNT,
                    Math.min(MAX_SAMPLE_COUNT, Math.ceil(clip.durationMs / (double) SAMPLE_INTERVAL_MS)));
            double[] sampleScore = new double[n];
            long[] sampleTime = new long[n];
            byte[][] grays = new byte[n][];
            int valid = 0;
            for (int i = 0; i < n; i++) {
                long t = (long) ((i + 0.5) * clip.durationMs / n);
                sampleTime[i] = t;
                Bitmap frame = retriever.getFrameAtTime(t * 1000L,
                        MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
                if (frame == null) {
                    continue;
                }
                grays[i] = gray(frame);
                frame.recycle();
                valid++;
            }
            if (valid == 0) {
                result.error = "无法解析视频帧";
                return result;
            }

            double sharpSum = 0, motionSum = 0, expoSum = 0;
            int counted = 0;
            byte[] prev = null;
            for (int i = 0; i < n; i++) {
                if (grays[i] == null) {
                    continue;
                }
                double sharp = clamp(laplacianVariance(grays[i]) / 400.0);
                double motion = prev == null ? 0.35 : clamp(meanDiff(prev, grays[i]) / 55.0);
                double expo = 1.0 - Math.abs(mean(grays[i]) / 255.0 - 0.5) * 2.0;
                sampleScore[i] = 0.5 * sharp + 0.35 * motion + 0.15 * Math.max(0, expo);
                sharpSum += sharp;
                motionSum += motion;
                expoSum += Math.max(0, expo);
                counted++;
                prev = grays[i];
            }
            if (counted == 0) {
                result.error = "无法解析视频帧";
                return result;
            }

            clip.sharpness = sharpSum / counted;
            clip.motion = motionSum / counted;
            clip.exposure = expoSum / counted;

            int best = -1;
            for (int i = 0; i < n; i++) {
                if (grays[i] != null && (best < 0 || sampleScore[i] > sampleScore[best])) {
                    best = i;
                }
            }
            if (best < 0) {
                result.error = "无法解析视频帧";
                return result;
            }
            for (int i = 0; i < n; i++) {
                if (grays[i] != null) {
                    clip.highlights.add(new VideoClip.HighlightWindow(sampleTime[i], sampleScore[i]));
                }
            }
            clip.score = sampleScore[best];
            // 精华起点: 取最高分采样点作为镜头的中心位置
            clip.bestInMs = Math.max(500L, sampleTime[best] - 1500L);
            result.ok = true;
            return result;
        } catch (Exception e) {
            result.error = e.getMessage() == null ? "分析失败" : e.getMessage();
            return result;
        } finally {
            try {
                retriever.release();
            } catch (Exception ignored) {
            }
        }
    }

    /** 读取视频编码格式 */
    private static String readVideoMime(Context context, Uri uri) {
        android.media.MediaExtractor extractor = new android.media.MediaExtractor();
        try {
            extractor.setDataSource(context, uri, null);
            for (int i = 0; i < extractor.getTrackCount(); i++) {
                android.media.MediaFormat format = extractor.getTrackFormat(i);
                String mime = format.getString(android.media.MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("video/")) {
                    return mime;
                }
            }
        } catch (Exception ignored) {
        } finally {
            try {
                extractor.release();
            } catch (Exception ignored) {
            }
        }
        return null;
    }

    /** 生成时间轴缩略图, 返回本地文件路径 */
    public static String buildThumbnail(Context context, VideoClip clip) {
        if (clip.thumbPath != null && new File(clip.thumbPath).exists()) {
            return clip.thumbPath;
        }
        MediaMetadataRetriever retriever = new MediaMetadataRetriever();
        try {
            retriever.setDataSource(context, clip.getUri());
            Bitmap frame = retriever.getFrameAtTime(
                    Math.max(0, clip.bestInMs) * 1000L,
                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
            if (frame == null) {
                return null;
            }
            int w = 320;
            int h = Math.max(1, frame.getHeight() * w / Math.max(1, frame.getWidth()));
            Bitmap small = Bitmap.createScaledBitmap(frame, w, h, true);
            if (small != frame) {
                frame.recycle();
            }
            File dir = new File(context.getCacheDir(), "autoedit_thumbs");
            if (!dir.exists()) {
                dir.mkdirs();
            }
            File file = new File(dir, md5(clip.uri) + ".jpg");
            FileOutputStream fos = new FileOutputStream(file);
            small.compress(Bitmap.CompressFormat.JPEG, 80, fos);
            fos.close();
            small.recycle();
            clip.thumbPath = file.getAbsolutePath();
            return clip.thumbPath;
        } catch (Exception e) {
            return null;
        } finally {
            try {
                retriever.release();
            } catch (Exception ignored) {
            }
        }
    }

    private static byte[] gray(Bitmap src) {
        Bitmap bmp = Bitmap.createScaledBitmap(src, GRAY_SIZE, GRAY_SIZE, true);
        int[] pixels = new int[GRAY_SIZE * GRAY_SIZE];
        bmp.getPixels(pixels, 0, GRAY_SIZE, 0, 0, GRAY_SIZE, GRAY_SIZE);
        if (bmp != src) {
            bmp.recycle();
        }
        byte[] out = new byte[pixels.length];
        for (int i = 0; i < pixels.length; i++) {
            int p = pixels[i];
            int r = (p >> 16) & 0xff;
            int g = (p >> 8) & 0xff;
            int b = p & 0xff;
            out[i] = (byte) ((r * 299 + g * 587 + b * 114) / 1000);
        }
        return out;
    }

    private static double laplacianVariance(byte[] gray) {
        double sum = 0, sumSq = 0;
        int count = 0;
        for (int y = 1; y < GRAY_SIZE - 1; y++) {
            for (int x = 1; x < GRAY_SIZE - 1; x++) {
                int i = y * GRAY_SIZE + x;
                int lap = 4 * (gray[i] & 0xff)
                        - (gray[i - 1] & 0xff)
                        - (gray[i + 1] & 0xff)
                        - (gray[i - GRAY_SIZE] & 0xff)
                        - (gray[i + GRAY_SIZE] & 0xff);
                sum += lap;
                sumSq += (double) lap * lap;
                count++;
            }
        }
        if (count == 0) return 0;
        double mean = sum / count;
        return sumSq / count - mean * mean;
    }

    private static double meanDiff(byte[] a, byte[] b) {
        long diff = 0;
        for (int i = 0; i < a.length; i++) {
            diff += Math.abs((a[i] & 0xff) - (b[i] & 0xff));
        }
        return (double) diff / a.length;
    }

    private static double mean(byte[] a) {
        long sum = 0;
        for (byte value : a) {
            sum += value & 0xff;
        }
        return (double) sum / a.length;
    }

    private static double clamp(double v) {
        return Math.max(0, Math.min(1, v));
    }

    private static String md5(String s) {
        try {
            MessageDigest md = MessageDigest.getInstance("MD5");
            byte[] digest = md.digest(s.getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (byte b : digest) {
                sb.append(String.format(Locale.US, "%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            return String.valueOf(s.hashCode());
        }
    }
}
