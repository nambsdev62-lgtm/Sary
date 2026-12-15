package mg.nambs.instru;

/**
 * STFT / iSTFT au format des modèles MDX-Net (équivalent torch.stft, center=True).
 * Tenseur [4, dimF, dimT] : canaux L réel, L imaginaire, R réel, R imaginaire.
 */
public final class Stft {
    public static final int N_FFT = 6144, HOP = 1024, DIM_F = 3072, DIM_T = 256;
    public static final int CHUNK = HOP * (DIM_T - 1);
    public static final int TENSOR = 4 * DIM_F * DIM_T;
    private static final int PAD = N_FFT / 2;

    private final Fft fft = new Fft(N_FFT);
    private final float[] window = new float[N_FFT];
    private final float[] re = new float[N_FFT], im = new float[N_FFT];
    private final float[] norm = new float[CHUNK + 2 * PAD];
    private final float[] addL = new float[CHUNK + 2 * PAD], addR = new float[CHUNK + 2 * PAD];

    public Stft() {
        for (int i = 0; i < N_FFT; i++)
            window[i] = (float) (0.5 - 0.5 * Math.cos(2 * Math.PI * i / N_FFT));
        for (int t = 0; t < DIM_T; t++)
            for (int i = 0; i < N_FFT; i++)
                norm[t * HOP + i] += window[i] * window[i];
    }

    private static int reflect(int i) {
        if (i < 0) return -i;
        if (i >= CHUNK) return 2 * (CHUNK - 1) - i;
        return i;
    }

    /** l et r : CHUNK échantillons. */
    public void forward(float[] l, float[] r, float[] out) {
        for (int t = 0; t < DIM_T; t++) {
            int start = t * HOP - PAD;
            // deux signaux réels dans une seule FFT complexe
            for (int i = 0; i < N_FFT; i++) {
                int s = reflect(start + i);
                re[i] = l[s] * window[i];
                im[i] = r[s] * window[i];
            }
            fft.transform(re, im, false);
            for (int f = 0; f < DIM_F; f++) {
                int g = (N_FFT - f) % N_FFT;
                int p = f * DIM_T + t;
                out[p] = 0.5f * (re[f] + re[g]);
                out[DIM_F * DIM_T + p] = 0.5f * (im[f] - im[g]);
                out[2 * DIM_F * DIM_T + p] = 0.5f * (im[f] + im[g]);
                out[3 * DIM_F * DIM_T + p] = 0.5f * (re[g] - re[f]);
            }
        }
    }

    public void inverse(float[] spec, float[] l, float[] r) {
        java.util.Arrays.fill(addL, 0f);
        java.util.Arrays.fill(addR, 0f);
        int plane = DIM_F * DIM_T;
        for (int t = 0; t < DIM_T; t++) {
            java.util.Arrays.fill(re, 0f);
            java.util.Arrays.fill(im, 0f);
            for (int f = 0; f < DIM_F; f++) {
                int p = f * DIM_T + t;
                float lr = spec[p], li = f == 0 ? 0 : spec[plane + p];
                float rr = spec[2 * plane + p], ri = f == 0 ? 0 : spec[3 * plane + p];
                re[f] = lr - ri;
                im[f] = li + rr;
                if (f > 0) {
                    re[N_FFT - f] = lr + ri;
                    im[N_FFT - f] = rr - li;
                }
            }
            fft.transform(re, im, true);
            int start = t * HOP;
            for (int i = 0; i < N_FFT; i++) {
                addL[start + i] += re[i] / N_FFT * window[i];
                addR[start + i] += im[i] / N_FFT * window[i];
            }
        }
        for (int i = 0; i < CHUNK; i++) {
            float d = norm[PAD + i];
            l[i] = addL[PAD + i] / d;
            r[i] = addR[PAD + i] / d;
        }
    }
}
