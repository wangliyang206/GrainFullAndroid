package com.zqw.mobile.grainfull.mvp.model.autoedit;

import android.content.Context;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.ShortBuffer;

/**
 * 将任意音轨解码为 44.1kHz 双声道 PCM(16bit)。
 * 重采样在完整 PCM 上执行并做线性插值，避免分块相位重置造成爆音和音画漂移。
 */
public final class AudioDecoder {
    public static final int OUT_RATE = 44100;
    public static final int OUT_CHANNELS = 2;

    private AudioDecoder() {
    }

    public static short[] decode(Context context, Uri uri, File file,
                                 long startMs, long endMs) {
        if (endMs <= startMs) {
            return new short[0];
        }
        MediaExtractor extractor = new MediaExtractor();
        MediaCodec decoder = null;
        try {
            if (file != null) {
                extractor.setDataSource(file.getAbsolutePath());
            } else {
                extractor.setDataSource(context, uri, null);
            }
            int audioTrack = -1;
            MediaFormat format = null;
            for (int i = 0; i < extractor.getTrackCount(); i++) {
                MediaFormat f = extractor.getTrackFormat(i);
                String mime = f.getString(MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("audio/")) {
                    audioTrack = i;
                    format = f;
                    break;
                }
            }
            if (audioTrack < 0 || format == null) {
                return new short[0];
            }
            extractor.selectTrack(audioTrack);
            String mime = format.getString(MediaFormat.KEY_MIME);
            format.setInteger(MediaFormat.KEY_PCM_ENCODING, android.media.AudioFormat.ENCODING_PCM_16BIT);
            decoder = MediaCodec.createDecoderByType(mime);
            decoder.configure(format, null, null, 0);
            decoder.start();

            long startUs = startMs * 1000L;
            long endUs = endMs * 1000L;
            extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
            int inRate = format.containsKey(MediaFormat.KEY_SAMPLE_RATE)
                    ? format.getInteger(MediaFormat.KEY_SAMPLE_RATE) : OUT_RATE;
            int inChannels = format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)
                    ? format.getInteger(MediaFormat.KEY_CHANNEL_COUNT) : OUT_CHANNELS;

            ByteArrayOutputStream raw = new ByteArrayOutputStream();
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            boolean inputDone = false;
            boolean outputDone = false;
            long deadline = System.currentTimeMillis() + 120000L;
            while (!outputDone && System.currentTimeMillis() < deadline) {
                if (!inputDone) {
                    int inIndex = decoder.dequeueInputBuffer(10000);
                    if (inIndex >= 0) {
                        ByteBuffer input = decoder.getInputBuffer(inIndex);
                        int size = -1;
                        long pts = 0;
                        if (input != null) {
                            input.clear();
                            size = extractor.readSampleData(input, 0);
                            pts = extractor.getSampleTime();
                        }
                        if (size < 0 || pts >= endUs) {
                            decoder.queueInputBuffer(inIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inputDone = true;
                        } else {
                            decoder.queueInputBuffer(inIndex, 0, size, pts, 0);
                            extractor.advance();
                        }
                    }
                }
                int outIndex = decoder.dequeueOutputBuffer(info, 10000);
                if (outIndex >= 0) {
                    ByteBuffer output = decoder.getOutputBuffer(outIndex);
                    if (output != null && info.size > 0 && info.presentationTimeUs >= startUs - 2000L
                            && info.presentationTimeUs < endUs) {
                        output.position(info.offset);
                        output.limit(info.offset + info.size);
                        byte[] chunk = new byte[info.size];
                        output.get(chunk);
                        raw.write(chunk, 0, chunk.length);
                    }
                    decoder.releaseOutputBuffer(outIndex, false);
                    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        outputDone = true;
                    }
                } else if (outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    MediaFormat outputFormat = decoder.getOutputFormat();
                    if (outputFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                        inRate = outputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE);
                    }
                    if (outputFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                        inChannels = outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
                    }
                }
            }

            byte[] bytes = raw.toByteArray();
            if (bytes.length < 2) {
                return new short[0];
            }
            ShortBuffer buffer = ByteBuffer.wrap(bytes).order(ByteOrder.nativeOrder()).asShortBuffer();
            short[] input = new short[buffer.remaining()];
            buffer.get(input);
            return resample(input, Math.max(1, inChannels), Math.max(1, inRate));
        } catch (Exception e) {
            return new short[0];
        } finally {
            try {
                extractor.release();
            } catch (Exception ignored) {
            }
            if (decoder != null) {
                try {
                    decoder.stop();
                } catch (Exception ignored) {
                }
                try {
                    decoder.release();
                } catch (Exception ignored) {
                }
            }
        }
    }

    /** 全曲重采样，跨片段保留相位，并使用线性插值降低量化噪声。 */
    static short[] resample(short[] input, int inChannels, int inRate) {
        if (input.length == 0) {
            return new short[0];
        }
        int inputFrames = input.length / inChannels;
        int outputFrames = (int) Math.round((long) inputFrames * OUT_RATE / inRate);
        short[] output = new short[outputFrames * OUT_CHANNELS];
        for (int i = 0; i < outputFrames; i++) {
            double source = (double) i * inRate / OUT_RATE;
            int index = (int) source;
            int next = Math.min(inputFrames - 1, index + 1);
            double fraction = source - index;
            for (int channel = 0; channel < OUT_CHANNELS; channel++) {
                int sourceChannel = inChannels == 1 ? 0 : Math.min(channel, inChannels - 1);
                int a = input[index * inChannels + sourceChannel];
                int b = input[next * inChannels + sourceChannel];
                int downmixedA = inChannels > 2 ? downmix(input, index, inChannels, sourceChannel) : a;
                int downmixedB = inChannels > 2 ? downmix(input, next, inChannels, sourceChannel) : b;
                output[i * OUT_CHANNELS + channel] = (short) Math.round(
                        downmixedA + (downmixedB - downmixedA) * fraction);
            }
        }
        return output;
    }

    private static int downmix(short[] input, int frame, int channels, int channel) {
        int sum = 0;
        int count = 0;
        for (int c = 0; c < channels; c++) {
            if ((c & 1) == (channel & 1)) {
                sum += input[frame * channels + c];
                count++;
            }
        }
        return count == 0 ? 0 : sum / count;
    }
}
