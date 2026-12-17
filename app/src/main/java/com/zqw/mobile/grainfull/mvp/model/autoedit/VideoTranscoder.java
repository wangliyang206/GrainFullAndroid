package com.zqw.mobile.grainfull.mvp.model.autoedit;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.SurfaceTexture;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.net.Uri;
import android.view.Surface;

import com.zqw.mobile.grainfull.mvp.model.entity.AutoEditProject;
import com.zqw.mobile.grainfull.mvp.model.entity.EditSegment;

import java.io.File;
import java.nio.ByteBuffer;

/**
 * 统一转码管线：兼容混合分辨率、横竖屏、H.264/HEVC，并真正合成滤镜、片头与转场。
 */
final class VideoTranscoder {
    interface Listener {
        void onProgress(int percent, String message);
    }

    private static final class MuxerState {
        int track = -1;
        boolean started;
    }

    private volatile boolean mCancelled;

    void cancel() {
        mCancelled = true;
    }

    void transcode(Context context, AutoEditProject project, File output, Listener listener) throws Exception {
        if (project == null || project.segments.isEmpty()) {
            throw new IllegalArgumentException("没有可导出的片段");
        }
        MediaExtractor probe = new MediaExtractor();
        MediaFormat sourceFormat;
        try {
            probe.setDataSource(context, project.segments.get(0).clip.getUri(), null);
            sourceFormat = findVideoFormat(probe);
        } finally {
            probe.release();
        }
        if (sourceFormat == null) {
            throw new IllegalArgumentException("素材中没有视频轨道");
        }
        int rotation = project.rotation;
        int rawWidth = sourceFormat.getInteger(MediaFormat.KEY_WIDTH);
        int rawHeight = sourceFormat.getInteger(MediaFormat.KEY_HEIGHT);
        int outputWidth = rotation == 90 || rotation == 270 ? rawHeight : rawWidth;
        int outputHeight = rotation == 90 || rotation == 270 ? rawWidth : rawHeight;
        int maxEdge = Math.max(outputWidth, outputHeight);
        if (maxEdge > 1920) {
            double scale = 1920.0 / maxEdge;
            outputWidth = even((int) Math.round(outputWidth * scale));
            outputHeight = even((int) Math.round(outputHeight * scale));
        }
        outputWidth = Math.max(2, even(outputWidth));
        outputHeight = Math.max(2, even(outputHeight));

        Bitmap title = createTextBitmap(project.openingText, 1024, 256, 82);
        Bitmap watermark = createTextBitmap("小满 · 自动编辑", 512, 128, 38);
        MediaCodec encoder = null;
        MediaMuxer muxer = null;
        SurfaceTexture surfaceTexture = null;
        Surface decoderSurface = null;
        VideoRenderer renderer = null;
        boolean outputCreated = false;
        try {
            listener.onProgress(5, "正在初始化视频引擎…");
            MediaFormat encodeFormat = MediaFormat.createVideoFormat("video/avc", outputWidth, outputHeight);
            encodeFormat.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
            encodeFormat.setInteger(MediaFormat.KEY_BIT_RATE, outputWidth * outputHeight >= 1920 * 1080 ? 10_000_000 : 6_000_000);
            encodeFormat.setInteger(MediaFormat.KEY_FRAME_RATE, 30);
            encodeFormat.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1);
            encoder = MediaCodec.createEncoderByType("video/avc");
            encoder.configure(encodeFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            Surface inputSurface = encoder.createInputSurface();
            encoder.start();

            renderer = new VideoRenderer();
            renderer.setSize(outputWidth, outputHeight);
            renderer.create(inputSurface, outputWidth, outputHeight, title, watermark);
            surfaceTexture = new SurfaceTexture(renderer.getExternalTextureId());
            surfaceTexture.setDefaultBufferSize(outputWidth, outputHeight);
            decoderSurface = new Surface(surfaceTexture);

            File parent = output.getParentFile();
            if (parent != null && !parent.exists() && !parent.mkdirs()) {
                throw new IllegalStateException("无法创建输出目录");
            }
            muxer = new MediaMuxer(output.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            MuxerState muxerState = new MuxerState();
            long[] globalBaseUs = {0};
            MediaCodec.BufferInfo encoderInfo = new MediaCodec.BufferInfo();

            for (int i = 0; i < project.segments.size(); i++) {
                checkCancelled();
                EditSegment segment = project.segments.get(i);
                listener.onProgress(5 + (int) (65.0 * i / project.segments.size()), "正在渲染片段 " + (i + 1) + "/" + project.segments.size() + "…");
                transcodeSegment(context, segment, i, project, outputWidth, outputHeight,
                        decoderSurface, surfaceTexture, renderer, encoder, muxer,
                        muxerState, globalBaseUs, encoderInfo);
            }

            checkCancelled();
            signalEncoderEnd(encoder);
            drainEncoder(encoder, muxer, muxerState, true, encoderInfo);
            if (!muxerState.started || muxerState.track < 0) {
                throw new IllegalStateException("视频编码失败");
            }
            outputCreated = true;
            listener.onProgress(75, "视频渲染完成");
        } finally {
            if (surfaceTexture != null) surfaceTexture.release();
            if (decoderSurface != null) decoderSurface.release();
            if (renderer != null) renderer.release();
            if (encoder != null) {
                try { encoder.stop(); } catch (Exception ignored) { }
                encoder.release();
            }
            if (muxer != null) {
                if (outputCreated) {
                    try { muxer.stop(); } catch (Exception ignored) { }
                }
                muxer.release();
            }
            title.recycle();
            watermark.recycle();
        }
    }

    private void transcodeSegment(Context context, EditSegment segment, int index,
                                  AutoEditProject project, int width, int height,
                                  Surface decoderSurface, SurfaceTexture surfaceTexture,
                                  VideoRenderer renderer, MediaCodec encoder, MediaMuxer muxer,
                                  MuxerState muxerState, long[] globalBaseUs,
                                  MediaCodec.BufferInfo encoderInfo) throws Exception {
        MediaExtractor extractor = new MediaExtractor();
        MediaCodec decoder = null;
        boolean inputDone = false;
        boolean outputDone = false;
        try {
            extractor.setDataSource(context, segment.clip.getUri(), null);
            int track = findVideoTrack(extractor);
            if (track < 0) throw new IllegalArgumentException("片段没有视频轨道: " + segment.clip.name);
            extractor.selectTrack(track);
            MediaFormat format = extractor.getTrackFormat(track);
            decoder = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME));
            decoder.configure(format, decoderSurface, null, 0);
            decoder.start();
            long inUs = segment.inMs * 1000L;
            long outUs = segment.outMs * 1000L;
            extractor.seekTo(inUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            long deadline = System.currentTimeMillis() + 180000L;
            int rendered = 0;
            while (!outputDone && System.currentTimeMillis() < deadline) {
                checkCancelled();
                if (!inputDone) {
                    int inputIndex = decoder.dequeueInputBuffer(10000);
                    if (inputIndex >= 0) {
                        ByteBuffer input = decoder.getInputBuffer(inputIndex);
                        int size = -1;
                        long pts = 0;
                        if (input != null) {
                            input.clear();
                            size = extractor.readSampleData(input, 0);
                            pts = extractor.getSampleTime();
                        }
                        if (size < 0 || pts > outUs) {
                            decoder.queueInputBuffer(inputIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inputDone = true;
                        } else {
                            decoder.queueInputBuffer(inputIndex, 0, size, pts, 0);
                            extractor.advance();
                        }
                    }
                }
                int outputIndex = decoder.dequeueOutputBuffer(info, 10000);
                if (outputIndex >= 0) {
                    boolean eos = (info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                    if (info.size > 0) {
                        decoder.releaseOutputBuffer(outputIndex, true);
                        if (info.presentationTimeUs >= inUs && info.presentationTimeUs <= outUs) {
                            surfaceTexture.updateTexImage();
                            long relativeUs = Math.max(0, info.presentationTimeUs - inUs);
                            long ptsUs = globalBaseUs[0] + relativeUs;
                            float[] matrix = new float[16];
                            surfaceTexture.getTransformMatrix(matrix);
                            float fade = 1f;
                            // 只在每个镜头开头与上一镜头最后一帧叠化，镜头结尾不再淡出到黑。
                            if (index > 0 && project.transitionOn
                                    && project.effectiveTransitionMs() > 0) {
                                fade = Math.min(1f,
                                        relativeUs / (project.effectiveTransitionMs() * 1000f));
                            }
                            boolean showTitle = index == 0 && project.openingOn
                                    && relativeUs <= project.openingMs * 1000L;
                            float titleAlpha = showTitle
                                    ? Math.min(1f, relativeUs / 180000f)
                                    * Math.min(1f, (project.openingMs * 1000L - relativeUs) / 220000f) : 0f;
                            AutoEditFilter filter = AutoEditFilter.get(project.filterStyle);
                            AutoEditTransition transition = AutoEditTransition.get(project.transitionType);
                            renderer.draw(matrix, format.getInteger(MediaFormat.KEY_WIDTH),
                                    format.getInteger(MediaFormat.KEY_HEIGHT), segment.clip.rotation,
                                    project.filterOn, filter.tint, filter.params(),
                                    fade, transition.shaderType,
                                    showTitle, Math.max(0f, titleAlpha), project.watermarkOn,
                                    ptsUs * 1000L);
                            rendered++;
                        }
                    } else {
                        decoder.releaseOutputBuffer(outputIndex, false);
                    }
                    if (eos) outputDone = true;
                    drainEncoder(encoder, muxer, muxerState, false, encoderInfo);
                } else if (outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    // 解码格式变化无需处理，尺寸/旋转使用工程元数据。
                }
            }
            if (outputDone && rendered == 0) {
                throw new IllegalStateException("片段解码失败: " + segment.clip.name);
            }
            globalBaseUs[0] += Math.max(0, outUs - inUs);
        } finally {
            if (decoder != null) {
                try { decoder.stop(); } catch (Exception ignored) { }
                decoder.release();
            }
            extractor.release();
        }
    }

    private static void signalEncoderEnd(MediaCodec encoder) throws Exception {
        // 编码器通过 createInputSurface() 输入画面，输入端口没有 ByteBuffer，
        // 只能调用 signalEndOfInputStream() 通知 EOS；dequeueInputBuffer 会抛 IllegalStateException。
        encoder.signalEndOfInputStream();
    }

    private static void drainEncoder(MediaCodec encoder, MediaMuxer muxer, MuxerState state,
                                     boolean endOfStream, MediaCodec.BufferInfo info) {
        long deadline = System.currentTimeMillis() + 120000L;
        while (System.currentTimeMillis() < deadline) {
            int index = encoder.dequeueOutputBuffer(info, endOfStream ? 10000 : 0);
            if (index == MediaCodec.INFO_TRY_AGAIN_LATER) {
                if (!endOfStream) return;
                continue;
            }
            if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                if (!state.started) {
                    state.track = muxer.addTrack(encoder.getOutputFormat());
                    muxer.start();
                    state.started = true;
                }
                continue;
            }
            if (index < 0) continue;
            ByteBuffer output = encoder.getOutputBuffer(index);
            if (output != null && info.size > 0 && state.started) {
                output.position(info.offset);
                output.limit(info.offset + info.size);
                muxer.writeSampleData(state.track, output, info);
            }
            boolean eos = (info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
            encoder.releaseOutputBuffer(index, false);
            if (eos) return;
            if (!endOfStream && info.size <= 0) return;
        }
        if (endOfStream) throw new IllegalStateException("视频编码器输出超时");
    }

    private static int findVideoTrack(MediaExtractor extractor) {
        for (int i = 0; i < extractor.getTrackCount(); i++) {
            MediaFormat format = extractor.getTrackFormat(i);
            String mime = format.getString(MediaFormat.KEY_MIME);
            if (mime != null && mime.startsWith("video/")) return i;
        }
        return -1;
    }

    private static MediaFormat findVideoFormat(MediaExtractor extractor) {
        int track = findVideoTrack(extractor);
        return track < 0 ? null : extractor.getTrackFormat(track);
    }

    private static Bitmap createTextBitmap(String text, int width, int height, int textSize) {
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(Color.WHITE);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTextSize(textSize);
        paint.setFakeBoldText(true);
        paint.setShadowLayer(10, 2, 3, Color.argb(180, 0, 0, 0));
        String value = text == null || text.trim().isEmpty() ? "旅行漫记" : text.trim();
        float y = height / 2f - (paint.descent() + paint.ascent()) / 2f;
        canvas.drawText(value, width / 2f, y, paint);
        return bitmap;
    }

    private static int even(int value) {
        return value % 2 == 0 ? value : value + 1;
    }

    private void checkCancelled() {
        if (mCancelled) throw new IllegalStateException("已取消导出");
    }
}
