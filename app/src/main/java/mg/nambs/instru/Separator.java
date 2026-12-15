package mg.nambs.instru;

import java.util.Arrays;

/** Découpage en blocs + appel du modèle. Sans dépendance Android (testable sur PC). */
public final class Separator {
    public static final float COMPENSATE = 1.022f;
    private static final int TRIM = Stft.N_FFT / 2;
    private static final int GEN = Stft.CHUNK - 2 * TRIM;

    public interface Model { void run(float[] input, float[] output) throws Exception; }
    public interface Source { void read(long start, int count, float[] l, float[] r, int offset) throws Exception; }
    public interface Sink { void write(float[] instL, float[] instR, float[] vocL, float[] vocR, int count) throws Exception; }
    public interface Listener {
        void progress(int done, int total);
        boolean cancelled();
    }

    /** Traite les échantillons [from, from + length[. Retourne false si annulé. */
    public static boolean separate(Source src, long from, long length, Model model, Sink sink, Listener listener)
            throws Exception {
        Stft stft = new Stft();
        float[] l = new float[Stft.CHUNK], r = new float[Stft.CHUNK];
        float[] outL = new float[Stft.CHUNK], outR = new float[Stft.CHUNK];
        float[] in = new float[Stft.TENSOR], out = new float[Stft.TENSOR];
        float[] instL = new float[GEN], instR = new float[GEN], vocL = new float[GEN], vocR = new float[GEN];
        int total = (int) ((length + GEN - 1) / GEN);
        listener.progress(0, total);
        for (int c = 0; c < total; c++) {
            if (listener.cancelled()) return false;
            long pos = (long) c * GEN;
            Arrays.fill(l, 0f);
            Arrays.fill(r, 0f);
            // bloc = [pos - TRIM, pos - TRIM + CHUNK[, complété par des zéros
            long first = Math.max(0, pos - TRIM);
            long last = Math.min(length, pos - TRIM + Stft.CHUNK);
            int offset = (int) (first - (pos - TRIM));
            src.read(from + first, (int) (last - first), l, r, offset);

            stft.forward(l, r, in);
            for (int ch = 0; ch < 4; ch++) {
                int base = ch * Stft.DIM_F * Stft.DIM_T;
                Arrays.fill(in, base, base + 3 * Stft.DIM_T, 0f); // 3 bins les plus graves, comme UVR
            }
            model.run(in, out);
            stft.inverse(out, outL, outR);

            int count = (int) Math.min(GEN, length - pos);
            for (int i = 0; i < count; i++) {
                instL[i] = outL[TRIM + i] * COMPENSATE;
                instR[i] = outR[TRIM + i] * COMPENSATE;
                vocL[i] = l[TRIM + i] - instL[i];
                vocR[i] = r[TRIM + i] - instR[i];
            }
            sink.write(instL, instR, vocL, vocR, count);
            listener.progress(c + 1, total);
        }
        return true;
    }
}
