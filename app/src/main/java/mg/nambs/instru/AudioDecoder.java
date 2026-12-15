package mg.nambs.instru;

import android.content.Context;
import android.media.AudioFormat;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Décode n'importe quel audio en PCM float 32 bits, stéréo, 44,1 kHz, dans un fichier. */
final class AudioDecoder {
    /** Retourne le nombre d'échantillons par canal. */
    static long decode(Context ctx, Uri uri, File dest) throws Exception {
        MediaExtractor ex = new MediaExtractor();
        MediaCodec codec = null;
        try (OutputStream os = new BufferedOutputStream(new FileOutputStream(dest), 1 << 16)) {
            ex.setDataSource(ctx, uri, null);
            MediaFormat format = null;
            for (int i = 0; i < ex.getTrackCount(); i++) {
                MediaFormat f = ex.getTrackFormat(i);
                String mime = f.getString(MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("audio/")) {
                    ex.selectTrack(i);
                    format = f;
                    break;
                }
            }
            if (format == null) throw new IOException("Tsy misy audio ao amin'io fichier io.");
            codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME));
            codec.configure(format, null, null, 0);
            codec.start();

            int rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE);
            int channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
            boolean isFloat = false;
            final long[] frames = {0};
            final byte[] two = new byte[8];
            final ByteBuffer pack = ByteBuffer.wrap(two).order(ByteOrder.LITTLE_ENDIAN);
            Resampler.Out write = (l, r) -> {
                pack.putFloat(0, l).putFloat(4, r);
                os.write(two);
                frames[0]++;
            };
            Resampler resampler = null;

            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            boolean inputDone = false;
            while (true) {
                if (Job.cancel) return 0;
                if (!inputDone) {
                    int in = codec.dequeueInputBuffer(10000);
                    if (in >= 0) {
                        int size = ex.readSampleData(codec.getInputBuffer(in), 0);
                        if (size < 0) {
                            codec.queueInputBuffer(in, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inputDone = true;
                        } else {
                            codec.queueInputBuffer(in, 0, size, ex.getSampleTime(), 0);
                            ex.advance();
                        }
                    }
                }
                int out = codec.dequeueOutputBuffer(info, 10000);
                if (out == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    MediaFormat f = codec.getOutputFormat();
                    rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE);
                    channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
                    isFloat = f.containsKey(MediaFormat.KEY_PCM_ENCODING)
                            && f.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT;
                } else if (out >= 0) {
                    if (info.size > 0) {
                        ByteBuffer b = codec.getOutputBuffer(out);
                        b.position(info.offset);
                        b.limit(info.offset + info.size);
                        b.order(ByteOrder.nativeOrder());
                        if (resampler == null) resampler = new Resampler(rate, 44100, write);
                        int bytes = isFloat ? 4 : 2;
                        while (b.remaining() >= bytes * channels) {
                            float l = isFloat ? b.getFloat() : b.getShort() / 32768f;
                            float r = l;
                            if (channels > 1) r = isFloat ? b.getFloat() : b.getShort() / 32768f;
                            for (int c = 2; c < channels; c++) b.position(b.position() + bytes);
                            resampler.push(l, r);
                        }
                    }
                    codec.releaseOutputBuffer(out, false);
                    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break;
                }
            }
            if (resampler != null) resampler.finish();
            if (frames[0] == 0) throw new IOException("Tsy voavaky ilay audio.");
            return frames[0];
        } finally {
            if (codec != null) codec.release();
            ex.release();
        }
    }
}
