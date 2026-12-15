import mg.nambs.instru.*;

/** Tests du traitement audio : java CoreTest */
public class CoreTest {
    static void check(boolean ok, String name) {
        System.out.println((ok ? "OK    " : "ECHEC ") + name);
        if (!ok) System.exit(1);
    }

    public static void main(String[] args) throws Exception {
        // 1. FFT contre DFT directe
        int n = 96;
        float[] re = new float[n], im = new float[n];
        double[] a = new double[n], b = new double[n];
        java.util.Random rnd = new java.util.Random(1);
        for (int i = 0; i < n; i++) { a[i] = re[i] = rnd.nextFloat() - .5f; b[i] = im[i] = rnd.nextFloat() - .5f; }
        new Fft(n).transform(re, im, false);
        double err = 0;
        for (int k = 0; k < n; k++) {
            double sr = 0, si = 0;
            for (int i = 0; i < n; i++) {
                double p = -2 * Math.PI * i * k / n;
                sr += a[i] * Math.cos(p) - b[i] * Math.sin(p);
                si += a[i] * Math.sin(p) + b[i] * Math.cos(p);
            }
            err = Math.max(err, Math.abs(sr - re[k]) + Math.abs(si - im[k]));
        }
        check(err < 1e-4, "FFT, erreur " + err);

        // 2. Découpage complet avec un modèle "identité" : instru = mix, voix = 0
        final int len = 44100 * 14 + 123;
        final float[] l = new float[len], r = new float[len];
        for (int i = 0; i < len; i++) {
            l[i] = (float) (0.4 * Math.sin(2 * Math.PI * 440 * i / 44100.0));
            r[i] = (float) (0.3 * Math.sin(2 * Math.PI * 1000 * i / 44100.0));
        }
        final int[] pos = {0};
        final double[] max = {0, 0};
        Separator.separate(
            (s, c, dl, dr, o) -> { System.arraycopy(l, (int) s, dl, o, c); System.arraycopy(r, (int) s, dr, o, c); },
            0, len,
            (in, out) -> System.arraycopy(in, 0, out, 0, in.length),
            (il, ir, vl, vr, c) -> {
                for (int i = 0; i < c; i++) {
                    int p = pos[0] + i;
                    double e = Math.max(Math.abs(il[i] / Separator.COMPENSATE - l[p]), Math.abs(ir[i] / Separator.COMPENSATE - r[p]));
                    if (p > 4000 && p < len - 4000) max[0] = Math.max(max[0], e);
                    max[1] = Math.max(max[1], Math.abs(il[i] + vl[i] - l[p]));
                }
                pos[0] += c;
            },
            new Separator.Listener() {
                public void progress(int d, int t) {}
                public boolean cancelled() { return false; }
            });
        check(pos[0] == len, "longueur conservée " + pos[0]);
        check(max[0] < 2e-3, "reconstruction STFT, erreur " + max[0]);
        check(max[1] < 1e-5, "instru + voix = original");

        // 3. Rééchantillonnage 48000 -> 44100
        final int[] m = {0};
        final double[] e = {0};
        Resampler rs = new Resampler(48000, 44100, (x, y) -> {
            if (m[0] > 200 && m[0] < 43900) e[0] = Math.max(e[0], Math.abs(x - Math.sin(2 * Math.PI * 1000 * m[0] / 44100.0)));
            m[0]++;
        });
        for (int i = 0; i < 48000; i++) { float v = (float) Math.sin(2 * Math.PI * 1000 * i / 48000.0); rs.push(v, v); }
        rs.finish();
        check(m[0] == 44100, "nombre d'échantillons " + m[0]);
        check(e[0] < 3e-3, "rééchantillonnage, erreur " + e[0]);
    }
}
