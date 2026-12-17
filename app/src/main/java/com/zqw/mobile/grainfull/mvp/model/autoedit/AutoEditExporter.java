package com.zqw.mobile.grainfull.mvp.model.autoedit;

import android.content.Context;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMetadataRetriever;
import android.media.MediaMuxer;
import android.net.Uri;
import android.util.Log;

import com.zqw.mobile.grainfull.mvp.model.entity.AutoEditProject;
import com.zqw.mobile.grainfull.mvp.model.entity.EditSegment;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;

/**
 * 自动编辑导出器：统一视频转码 + PCM 混音 + AAC 编码 + 最终 MP4 封装。
 * 所有方法均在后台线程调用，页面销毁时可 cancel()。
 */
public final class AutoEditExporter {
    public interface Listener {
        void onProgress(int percent, String message);
        void onSuccess(File file);
        void onError(String message);
    }

    private static final class Packet {
        byte[] data;
        long ptsUs;
        int flags;
    }

    private static final class EncodedAudio {
        MediaFormat format;
        final List<Packet> packets = new ArrayList<>();
    }

    private final VideoTranscoder mTranscoder = new VideoTranscoder();

    public void cancel() {
        mTranscoder.cancel();
    }

    public void export(Context context, AutoEditProject project, File output, Listener listener) {
        File videoTemp = new File(output.getParentFile(), output.getName() + ".video.mp4");
        File pcmFile = new File(context.getCacheDir(), "autoedit_mix_" + System.currentTimeMillis() + ".pcm");
        try {
            if (project == null || project.segments.isEmpty()) {
                throw new IllegalArgumentException("没有可导出的片段");
            }
            File parent = output.getParentFile();
            if (parent != null && !parent.exists() && !parent.mkdirs()) {
                throw new IllegalStateException("无法创建输出目录");
            }
            if (output.exists() && !output.delete()) {
                throw new IllegalStateException("无法替换旧文件");
            }

            mTranscoder.transcode(context, project, videoTemp, (percent, message) ->
                    listener.onProgress(Math.min(74, percent), message));

            long totalMs = readDuration(videoTemp);
            if (totalMs <= 0) totalMs = project.clipsDurationMs();
            listener.onProgress(76, "正在解码音频…");
            File musicFile = resolveMusicFile(context, project);
            Uri musicUri = project.musicUri != null && !project.musicUri.isEmpty()
                    ? Uri.parse(project.musicUri) : null;
            short[] music = new short[0];
            if (musicFile != null || musicUri != null) {
                music = AudioDecoder.decode(context, musicUri, musicFile, 0, totalMs);
            }
            mixAudio(context, project, pcmFile, music, totalMs, listener);

            listener.onProgress(86, "正在编码音轨…");
            EncodedAudio audio = encodeAac(pcmFile);
            listener.onProgress(92, "正在封装影片…");
            mux(videoTemp, audio, output);
            listener.onProgress(99, "正在写入文件…");
            listener.onSuccess(output);
        } catch (Throwable t) {
            if (output.exists()) output.delete();
            // 完整堆栈打到 logcat（筛 tag=AutoEditExporter），便于定位被吞掉的底层异常。
            Log.e("AutoEditExporter", "导出失败", t);
            // NPE 等异常 getMessage() 为 null，旧逻辑统一显示"导出失败"无法定位；
            // 这里带上异常类名与首个业务堆栈帧，用户截图即可判断是哪一步出错。
            String detail = describeError(t);
            listener.onError(detail);
        } finally {
            if (videoTemp.exists()) videoTemp.delete();
            if (pcmFile.exists()) pcmFile.delete();
        }
    }

    private void mixAudio(Context context, AutoEditProject project, File pcmFile,
                          short[] music, long totalMs, Listener listener) throws Exception {
        int musicFrames = music.length / AudioDecoder.OUT_CHANNELS;
        long musicPositionFrames = 0;
        try (BufferedOutputStream output = new BufferedOutputStream(new FileOutputStream(pcmFile))) {
            for (int i = 0; i < project.segments.size(); i++) {
                if (Thread.currentThread().isInterrupted()) throw new IllegalStateException("已取消导出");
                EditSegment segment = project.segments.get(i);
                short[] original = project.originalVoice
                        ? AudioDecoder.decode(context, segment.clip.getUri(), null, segment.inMs, segment.outMs)
                        : new short[0];
                int frames = (int) (segment.durationMs() * AudioDecoder.OUT_RATE / 1000L);
                short[] mix = new short[frames * AudioDecoder.OUT_CHANNELS];
                float originalWeight = project.originalVoice ? 1f : 0f;
                float musicWeight = project.originalVoice ? 0.42f : 0.9f;
                for (int frame = 0; frame < frames; frame++) {
                    for (int channel = 0; channel < AudioDecoder.OUT_CHANNELS; channel++) {
                        int sourceIndex = frame * AudioDecoder.OUT_CHANNELS + channel;
                        int originalSample = sourceIndex < original.length ? original[sourceIndex] : 0;
                        int musicSample = 0;
                        if (musicFrames > 0) {
                            int musicIndex = (int) ((musicPositionFrames + frame) % musicFrames)
                                    * AudioDecoder.OUT_CHANNELS + channel;
                            musicSample = music[musicIndex];
                        }
                        int value = Math.round(originalSample * originalWeight + musicSample * musicWeight);
                        mix[sourceIndex] = (short) Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE, value));
                    }
                }
                musicPositionFrames += frames;
                writeShorts(output, mix);
                listener.onProgress(76 + (int) (10.0 * (i + 1) / project.segments.size()), "正在混合音频…");
            }
        }
    }

    private static void mux(File videoFile, EncodedAudio audio, File output) throws Exception {
        MediaExtractor extractor = new MediaExtractor();
        MediaMuxer muxer = new MediaMuxer(output.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
        boolean started = false;
        boolean stopped = false;
        try {
            extractor.setDataSource(videoFile.getAbsolutePath());
            int videoTrackIndex = -1;
            for (int i = 0; i < extractor.getTrackCount(); i++) {
                String mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("video/")) {
                    videoTrackIndex = i;
                    break;
                }
            }
            if (videoTrackIndex < 0) throw new IllegalStateException("视频轨道丢失");
            extractor.selectTrack(videoTrackIndex);
            int videoTrack = muxer.addTrack(extractor.getTrackFormat(videoTrackIndex));
            int audioTrack = audio != null && audio.format != null ? muxer.addTrack(audio.format) : -1;
            muxer.start();
            started = true;

            ByteBuffer buffer = ByteBuffer.allocateDirect(2 * 1024 * 1024);
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            int audioIndex = 0;
            while (true) {
                buffer.clear();
                int size = extractor.readSampleData(buffer, 0);
                if (size < 0) break;
                long pts = extractor.getSampleTime();
                while (audioTrack >= 0 && audioIndex < audio.packets.size()
                        && audio.packets.get(audioIndex).ptsUs <= pts) {
                    writePacket(muxer, audioTrack, audio.packets.get(audioIndex++));
                }
                info.set(0, size, pts, extractor.getSampleFlags());
                buffer.position(0);
                buffer.limit(size);
                muxer.writeSampleData(videoTrack, buffer, info);
                extractor.advance();
            }
            while (audioTrack >= 0 && audioIndex < audio.packets.size()) {
                writePacket(muxer, audioTrack, audio.packets.get(audioIndex++));
            }
            muxer.stop();
            stopped = true;
        } finally {
            extractor.release();
            if (started && !stopped) {
                try { muxer.stop(); } catch (Exception ignored) { }
            }
            muxer.release();
        }
    }

    private static void writePacket(MediaMuxer muxer, int track, Packet packet) throws Exception {
        ByteBuffer buffer = ByteBuffer.allocateDirect(packet.data.length);
        buffer.put(packet.data);
        buffer.position(0);
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        info.set(0, packet.data.length, packet.ptsUs, packet.flags);
        muxer.writeSampleData(track, buffer, info);
    }

    private static void writeShorts(BufferedOutputStream output, short[] data) throws Exception {
        ByteBuffer buffer = ByteBuffer.allocate(data.length * 2).order(ByteOrder.LITTLE_ENDIAN);
        buffer.asShortBuffer().put(data);
        output.write(buffer.array());
    }

    private static long readDuration(File file) {
        MediaMetadataRetriever retriever = new MediaMetadataRetriever();
        try {
            retriever.setDataSource(file.getAbsolutePath());
            return Long.parseLong(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));
        } catch (Exception e) {
            return 0;
        } finally {
            retriever.release();
        }
    }

    private static File resolveMusicFile(Context context, AutoEditProject project) throws Exception {
        if (project.musicUri != null && !project.musicUri.isEmpty()) return null;
        if (project.musicResId == 0) return null;
        File file = new File(context.getCacheDir(), "autoedit_bgm_" + project.musicResId + ".dat");
        if (file.exists() && file.length() > 0) return file;
        try (InputStream input = context.getResources().openRawResource(project.musicResId);
             FileOutputStream output = new FileOutputStream(file)) {
            byte[] buffer = new byte[16384];
            int length;
            while ((length = input.read(buffer)) > 0) output.write(buffer, 0, length);
        }
        return file;
    }

    private static EncodedAudio encodeAac(File pcmFile) throws Exception {
        EncodedAudio result = new EncodedAudio();
        MediaCodec encoder = MediaCodec.createEncoderByType("audio/mp4a-latm");
        MediaFormat format = MediaFormat.createAudioFormat("audio/mp4a-latm", AudioDecoder.OUT_RATE, AudioDecoder.OUT_CHANNELS);
        format.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC);
        format.setInteger(MediaFormat.KEY_BIT_RATE, 128000);
        format.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384);
        encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
        encoder.start();
        boolean inputDone = false;
        boolean outputDone = false;
        long frames = 0;
        long deadline = System.currentTimeMillis() + 300000L;
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        try (BufferedInputStream input = new BufferedInputStream(new FileInputStream(pcmFile))) {
            byte[] chunk = new byte[16384];
            while (!outputDone && System.currentTimeMillis() < deadline) {
                if (!inputDone) {
                    int index = encoder.dequeueInputBuffer(10000);
                    if (index >= 0) {
                        ByteBuffer inputBuffer = encoder.getInputBuffer(index);
                        int read = input.read(chunk);
                        long pts = frames * 1000000L / AudioDecoder.OUT_RATE;
                        if (read < 0) {
                            encoder.queueInputBuffer(index, 0, 0, pts, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inputDone = true;
                        } else {
                            inputBuffer.clear();
                            inputBuffer.put(chunk, 0, read);
                            encoder.queueInputBuffer(index, 0, read, pts, 0);
                            frames += read / (2 * AudioDecoder.OUT_CHANNELS);
                        }
                    }
                }
                int index = encoder.dequeueOutputBuffer(info, 10000);
                if (index >= 0) {
                    if (info.size > 0) {
                        ByteBuffer outputBuffer = encoder.getOutputBuffer(index);
                        byte[] data = new byte[info.size];
                        outputBuffer.position(info.offset);
                        outputBuffer.limit(info.offset + info.size);
                        outputBuffer.get(data);
                        Packet packet = new Packet();
                        packet.data = data;
                        packet.ptsUs = info.presentationTimeUs;
                        packet.flags = info.flags;
                        result.packets.add(packet);
                    }
                    encoder.releaseOutputBuffer(index, false);
                    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outputDone = true;
                } else if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    result.format = encoder.getOutputFormat();
                }
            }
        } finally {
            try { encoder.stop(); } catch (Exception ignored) { }
            encoder.release();
        }
        if (result.packets.isEmpty() || result.format == null) throw new IllegalStateException("音轨编码失败");
        return result;
    }

    /**
     * 把 Throwable 转成可定位的短文案：优先具体 message；无 message（如 NPE）时
     * 用类名 + 首个属于本包的堆栈帧，避免用户只看到"导出失败"而无法排查。
     */
    private static String describeError(Throwable t) {
        String msg = t.getMessage();
        String type = t.getClass().getSimpleName();
        if (msg != null && !msg.trim().isEmpty()) {
            return type + "：" + msg;
        }
        StackTraceElement[] trace = t.getStackTrace();
        if (trace != null) {
            for (StackTraceElement e : trace) {
                if (e.getClassName().contains("autoedit")) {
                    return type + " @" + e.getMethodName() + ":" + e.getLineNumber();
                }
            }
            if (trace.length > 0) {
                StackTraceElement e = trace[0];
                return type + " @" + e.getClassName() + "." + e.getMethodName()
                        + ":" + e.getLineNumber();
            }
        }
        return type;
    }
}
