package com.zqw.mobile.grainfull.mvp.model.autoedit;

import android.content.Context;
import android.media.MediaMetadataRetriever;
import android.net.Uri;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;

/** 读取本地/内置音乐并分析真实节拍。 */
public final class MusicAnalyzer {
    private MusicAnalyzer() {
    }

    public static BeatAnalyzer.Result analyze(Context context, Uri uri, int rawResId) {
        File rawFile = null;
        MediaMetadataRetriever retriever = new MediaMetadataRetriever();
        try {
            if (uri != null) {
                retriever.setDataSource(context, uri);
            } else if (rawResId != 0) {
                rawFile = new File(context.getCacheDir(), "autoedit_analysis_" + rawResId + ".dat");
                if (!rawFile.exists() || rawFile.length() == 0) {
                    try (InputStream input = context.getResources().openRawResource(rawResId);
                         FileOutputStream output = new FileOutputStream(rawFile)) {
                        byte[] buffer = new byte[16384];
                        int length;
                        while ((length = input.read(buffer)) > 0) output.write(buffer, 0, length);
                    }
                }
                retriever.setDataSource(rawFile.getAbsolutePath());
            } else {
                return BeatAnalyzer.fallback();
            }
            String duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            long endMs = duration == null ? 45000L : Math.min(45000L, Long.parseLong(duration));
            short[] pcm = AudioDecoder.decode(context, uri, rawFile, 0, endMs);
            return BeatAnalyzer.analyze(pcm, AudioDecoder.OUT_CHANNELS, AudioDecoder.OUT_RATE);
        } catch (Exception e) {
            return BeatAnalyzer.fallback();
        } finally {
            try { retriever.release(); } catch (Exception ignored) { }
        }
    }
}
