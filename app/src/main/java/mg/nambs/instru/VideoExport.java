package mg.nambs.instru;

import android.content.Context;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMetadataRetriever;
import android.media.MediaMuxer;
import android.net.Uri;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;

/** Remplace la piste audio d'une vidéo : l'image est copiée telle quelle, le nouvel audio est encodé en AAC. */
final class VideoExport {
    interface Progress { void set(int pct); }

    static void export(Context ctx, Uri src, File wav, File out, Progress progress) throws Exception {
        MediaExtractor ex = new MediaExtractor();
        MediaCodec enc = null;
        MediaMuxer mux = null;
        RandomAccessFile in = null;
        boolean started = false;
        try {
            ex.setDataSource(ctx, src, null);
            int vi = -1;
            MediaFormat vf = null;
            for (int i = 0; i < ex.getTrackCount(); i++) {
                MediaFormat f = ex.getTrackFormat(i);
                String mime = f.getString(MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("video/")) { vi = i; vf = f; break; }
            }
            if (vi < 0) throw new IOException("errNoVideo");
            ex.selectTrack(vi);

            int rotation = 0;
            MediaMetadataRetriever m = new MediaMetadataRetriever();
            try {
                m.setDataSource(ctx, src);
                String r = m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION);
                if (r != null) rotation = Integer.parseInt(r);
            } catch (Exception ignored) {
            } finally {
                try { m.release(); } catch (Exception ignored) { }
            }

            mux = new MediaMuxer(out.getPath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            mux.setOrientationHint(rotation);
            final int videoTrack;
            try {
                videoTrack = mux.addTrack(vf);
            } catch (Exception e) {
                throw new IOException("errVideoCodec");
            }

            MediaFormat af = MediaFormat.createAudioFormat("audio/mp4a-latm", 44100, 2);
            af.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC);
            af.setInteger(MediaFormat.KEY_BIT_RATE, 128000);
            af.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 1 << 16);
            enc = MediaCodec.createEncoderByType("audio/mp4a-latm");
            enc.configure(af, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            enc.start();

            in = new RandomAccessFile(wav, "r");
            in.seek(44);
            final long total = Math.max(1, in.length() - 44);
            final MediaCodec e = enc;
            final RandomAccessFile pcm = in;
            final MediaMuxer mx = mux;
            final MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            final long[] fed = {0};
            final boolean[] eosIn = {false}, finished = {false};
            final int[] audioTrack = {-1};

            // 1. attendre le format de sortie de l'encodeur, puis démarrer le muxer
            while (audioTrack[0] < 0) {
                feed(e, pcm, total, fed, eosIn);
                int ob = e.dequeueOutputBuffer(info, 10000);
                if (ob == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    audioTrack[0] = mx.addTrack(e.getOutputFormat());
                    mx.start();
                    started = true;
                } else if (ob >= 0) {
                    e.releaseOutputBuffer(ob, false);   // données de configuration éventuelles
                }
            }

            // 2. alterner image et son
            int maxIn = vf.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE) ? vf.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE) : 0;
            final ByteBuffer vb = ByteBuffer.allocate(Math.max(maxIn, 4 << 20));
            final MediaCodec.BufferInfo vinfo = new MediaCodec.BufferInfo();
            final MediaExtractor vx = ex;
            boolean ok = Interleaver.run(new Interleaver.Video() {
                public long time() { return vx.getSampleTime(); }
                public void copy() {
                    vb.clear();
                    int n = vx.readSampleData(vb, 0);
                    if (n < 0) { vx.advance(); return; }
                    vinfo.set(0, n, vx.getSampleTime(),
                            (vx.getSampleFlags() & MediaExtractor.SAMPLE_FLAG_SYNC) != 0 ? MediaCodec.BUFFER_FLAG_KEY_FRAME : 0);
                    mx.writeSampleData(videoTrack, vb, vinfo);
                    vx.advance();
                }
            }, new Interleaver.Audio() {
                public long pump() throws Exception {
                    while (true) {
                        if (finished[0]) return -1;
                        feed(e, pcm, total, fed, eosIn);
                        int ob = e.dequeueOutputBuffer(info, 10000);
                        if (ob < 0) continue;
                        long pts = -2;
                        boolean eos = (info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                        boolean cfg = (info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0;
                        if (info.size > 0 && !cfg) {
                            ByteBuffer d = e.getOutputBuffer(ob);
                            d.position(info.offset);
                            d.limit(info.offset + info.size);
                            mx.writeSampleData(audioTrack[0], d, info);
                            pts = info.presentationTimeUs;
                        }
                        e.releaseOutputBuffer(ob, false);
                        progress.set((int) Math.min(99, 100 * fed[0] / total));
                        if (eos) { finished[0] = true; return pts >= 0 ? pts : -1; }
                        if (pts >= 0) return pts;
                    }
                }
            }, 1_000_000L, () -> Job.cancel);
            if (!ok) throw new IOException("cancelled");
            progress.set(100);
        } finally {
            try { if (enc != null) { enc.stop(); enc.release(); } } catch (Exception ignored) { }
            try { if (mux != null) { if (started) mux.stop(); mux.release(); } } catch (Exception ignored) { }
            try { if (in != null) in.close(); } catch (Exception ignored) { }
            ex.release();
        }
    }

    /** Donne un bloc de PCM à l'encodeur (sans bloquer). */
    private static void feed(MediaCodec e, RandomAccessFile pcm, long total, long[] fed, boolean[] eos) throws IOException {
        if (eos[0]) return;
        int ib = e.dequeueInputBuffer(0);
        if (ib < 0) return;
        ByteBuffer b = e.getInputBuffer(ib);
        b.clear();
        int n = (int) Math.min(b.remaining(), total - fed[0]);
        n -= n % 4;
        long pts = fed[0] * 1_000_000L / (44100L * 4);
        if (n > 0) {
            byte[] tmp = new byte[n];
            pcm.readFully(tmp);
            b.put(tmp, 0, n);
        }
        fed[0] += n;
        boolean last = n <= 0 || fed[0] >= total;
        e.queueInputBuffer(ib, 0, n, pts, last ? MediaCodec.BUFFER_FLAG_END_OF_STREAM : 0);
        if (last) eos[0] = true;
    }
}
