package mg.nambs.instru;

import java.util.Arrays;

/**
 * Mode "tsotra" : Spleeter 2 stems (voix / accompagnement), traitement par blocs de 512 trames.
 * STFT 4096 / pas 1024 (fenêtre de Hann périodique), le modèle reçoit le module des 1024 premières bins,
 * masque de rapport appliqué au spectre complexe d'origine (phase conservée), bins hautes = moyenne du masque.
 * Sans dépendance Android (testable sur PC).
 */
public final class Spleeter {
    public static final int N = 4096, H = 1024, BINS = 1024, FRAMES = 512;
    private static final int PAD = N - H, CHUNK = FRAMES * H, BUF = CHUNK + PAD, K = N / 2 + 1;
    private static final float EPS = 1e-10f;

    /** in, voc, acc : [2][512][1024] aplatis (canal, trame, bin). */
    public interface Model { void run(float[] in, float[] voc, float[] acc) throws Exception; }

    public static boolean separate(Separator.Source src, long from, long length, Model model,
                                   Separator.Sink sink, Separator.Listener listener) throws Exception {
        FftPow2 fft = new FftPow2(N);
        float[] win = new float[N];
        for (int i = 0; i < N; i++) win[i] = (float) (0.5 - 0.5 * Math.cos(2 * Math.PI * i / N));
        float[] l = new float[BUF], r = new float[BUF];
        float[][] sRe = new float[2][FRAMES * K], sIm = new float[2][FRAMES * K];
        float[] in = new float[2 * FRAMES * BINS], voc = new float[in.length], acc = new float[in.length];
        float[] re = new float[N], im = new float[N];
        float[][] out = new float[4][BUF];   // voixG, voixD, instruG, instruD (avec report de chunk à chunk)
        float[] mvL = new float[K], maL = new float[K], mvR = new float[K], maR = new float[K];
        float[] oIl = new float[CHUNK], oIr = new float[CHUNK], oVl = new float[CHUNK], oVr = new float[CHUNK];
        final float scale = 1f / (N * 1.5f);

        long frames = (PAD + length - 1) / H + 1;
        int total = (int) ((frames + FRAMES - 1) / FRAMES);
        listener.progress(0, total);
        for (int c = 0; c < total; c++) {
            if (listener.cancelled()) return false;
            long o0 = (long) c * CHUNK - PAD;            // indice (relatif à `from`) du premier échantillon du tampon
            Arrays.fill(l, 0f);
            Arrays.fill(r, 0f);
            long first = Math.max(0, o0), last = Math.min(length, o0 + BUF);
            if (last > first) src.read(from + first, (int) (last - first), l, r, (int) (first - o0));
            int nf = (int) Math.min(FRAMES, frames - (long) c * FRAMES);
            Arrays.fill(in, 0f);

            for (int j = 0; j < nf; j++) {
                int base = j * H;
                for (int i = 0; i < N; i++) { re[i] = l[base + i] * win[i]; im[i] = r[base + i] * win[i]; }
                fft.transform(re, im, false);
                for (int k = 0; k < K; k++) {
                    int g = (N - k) & (N - 1);
                    float lr = 0.5f * (re[k] + re[g]), li = 0.5f * (im[k] - im[g]);
                    float rr = 0.5f * (im[k] + im[g]), ri = 0.5f * (re[g] - re[k]);
                    int p = j * K + k;
                    sRe[0][p] = lr; sIm[0][p] = li; sRe[1][p] = rr; sIm[1][p] = ri;
                    if (k < BINS) {
                        in[j * BINS + k] = (float) Math.sqrt(lr * lr + li * li);
                        in[(FRAMES + j) * BINS + k] = (float) Math.sqrt(rr * rr + ri * ri);
                    }
                }
            }

            model.run(in, voc, acc);

            for (int j = 0; j < nf; j++) {
                masks(voc, acc, j, mvL, maL);
                masks(voc, acc, FRAMES + j, mvR, maR);
                for (int stem = 0; stem < 2; stem++) {        // 0 = voix, 1 = instru
                    float[] mL = stem == 0 ? mvL : maL, mR = stem == 0 ? mvR : maR;
                    for (int k = 0; k < K; k++) {
                        int p = j * K + k;
                        float ar = mL[k] * sRe[0][p], ai = mL[k] * sIm[0][p];
                        float br = mR[k] * sRe[1][p], bi = mR[k] * sIm[1][p];
                        re[k] = ar - bi;
                        im[k] = ai + br;
                        if (k > 0 && k < N / 2) { re[N - k] = ar + bi; im[N - k] = br - ai; }
                    }
                    fft.transform(re, im, true);
                    float[] oL = out[2 * stem], oR = out[2 * stem + 1];
                    int base = j * H;
                    for (int i = 0; i < N; i++) { oL[base + i] += re[i] * win[i]; oR[base + i] += im[i] * win[i]; }
                }
            }

            int m0 = (int) Math.max(0, -o0), m1 = (int) Math.min(CHUNK, length - o0);
            int count = m1 - m0;
            if (count > 0) {
                for (int i = 0; i < count; i++) {
                    oVl[i] = out[0][m0 + i] * scale; oVr[i] = out[1][m0 + i] * scale;
                    oIl[i] = out[2][m0 + i] * scale; oIr[i] = out[3][m0 + i] * scale;
                }
                sink.write(oIl, oIr, oVl, oVr, count);
            }
            for (float[] o : out) {                          // report des PAD derniers échantillons
                System.arraycopy(o, CHUNK, o, 0, PAD);
                Arrays.fill(o, PAD, BUF, 0f);
            }
            listener.progress(c + 1, total);
        }
        return true;
    }

    /** Masques de rapport (voix, instru) d'une trame, étendus aux bins hautes par leur moyenne. */
    private static void masks(float[] voc, float[] acc, int row, float[] mv, float[] ma) {
        int base = row * BINS;
        double sv = 0, sa = 0;
        for (int k = 0; k < BINS; k++) {
            float v2 = voc[base + k] * voc[base + k], a2 = acc[base + k] * acc[base + k];
            float sum = v2 + a2 + EPS;
            mv[k] = (v2 + EPS / 2) / sum;
            ma[k] = (a2 + EPS / 2) / sum;
            sv += mv[k];
            sa += ma[k];
        }
        float av = (float) (sv / BINS), aa = (float) (sa / BINS);
        for (int k = BINS; k < K; k++) { mv[k] = av; ma[k] = aa; }
    }
}
