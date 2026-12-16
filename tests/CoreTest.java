import mg.nambs.instru.*;

/** Tests du traitement audio : java CoreTest */
public class CoreTest {
    static void check(boolean ok, String name) {
        System.out.println((ok ? "OK    " : "ECHEC ") + name);
        if (!ok) System.exit(1);
    }

    /** Amplitude d'une fréquence (sur la 2e moitié du signal, après stabilisation des filtres). */
    static double amp(float[] x, double f) {
        double sc = 0, ss = 0; int n = 0;
        for (int i = x.length / 2; i < x.length; i++, n++) {
            double w = 2 * Math.PI * f * i / 44100.0;
            sc += x[i] * Math.cos(w); ss += x[i] * Math.sin(w);
        }
        return 2 * Math.hypot(sc, ss) / n;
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

        // 3. FFT radix-2 contre DFT directe
        int n4 = 64; float[] qr = new float[n4], qi = new float[n4]; double[] qa = new double[n4], qb = new double[n4];
        for (int i = 0; i < n4; i++) { qa[i] = qr[i] = rnd.nextFloat() - .5f; qb[i] = qi[i] = rnd.nextFloat() - .5f; }
        new FftPow2(n4).transform(qr, qi, false);
        double e4 = 0;
        for (int k = 0; k < n4; k++) {
            double sr = 0, si = 0;
            for (int i = 0; i < n4; i++) {
                double p = -2 * Math.PI * i * k / n4;
                sr += qa[i] * Math.cos(p) - qb[i] * Math.sin(p);
                si += qa[i] * Math.sin(p) + qb[i] * Math.cos(p);
            }
            e4 = Math.max(e4, Math.abs(sr - qr[k]) + Math.abs(si - qi[k]));
        }
        check(e4 < 1e-4, "FFT radix-2, erreur " + e4);

        // 4. Mode tsotra (Spleeter) avec un faux modèle : voix = 0,3 x, instru = 0,9 x  =>  masques 0,1 / 0,9
        //    Doit reconstruire 0,1 x (voix) et 0,9 x (instru) sur tout le signal, y compris 15 kHz (bins hautes) et au-delà d'un bloc.
        final int n2 = 44100 * 30 + 77;
        final float[] fl = new float[n2], fr = new float[n2];
        for (int i = 0; i < n2; i++) {
            double t = i / 44100.0;
            fl[i] = (float) (0.3 * Math.sin(2 * Math.PI * 440 * t) + 0.2 * Math.sin(2 * Math.PI * 15000 * t) + 0.1 * (rnd.nextFloat() - .5f));
            fr[i] = (float) (0.3 * Math.sin(2 * Math.PI * 660 * t) + 0.2 * Math.sin(2 * Math.PI * 9000 * t) + 0.1 * (rnd.nextFloat() - .5f));
        }
        final int[] q = {0};
        final double[] worst = {0, 0};
        Spleeter.separate((s, c, dl, dr, o) -> { System.arraycopy(fl, (int) s, dl, o, c); System.arraycopy(fr, (int) s, dr, o, c); },
            0, n2,
            (in, voc, acc) -> { for (int i = 0; i < in.length; i++) { voc[i] = 0.3f * in[i]; acc[i] = 0.9f * in[i]; } },
            (il, ir, vl, vr, c) -> {
                for (int i = 0; i < c; i++) {
                    int p = q[0] + i;
                    worst[0] = Math.max(worst[0], Math.abs(il[i] - 0.9 * fl[p]));
                    worst[0] = Math.max(worst[0], Math.abs(ir[i] - 0.9 * fr[p]));
                    worst[1] = Math.max(worst[1], Math.abs(vl[i] - 0.1 * fl[p]));
                    worst[1] = Math.max(worst[1], Math.abs(vr[i] - 0.1 * fr[p]));
                }
                q[0] += c;
            },
            new Separator.Listener() { public void progress(int d, int t) {} public boolean cancelled() { return false; } });
        check(q[0] == n2, "tsotra : longueur conservée " + q[0]);
        System.out.printf("      erreur max instru %.2e, voix %.2e%n", worst[0], worst[1]);
        check(worst[0] < 2e-4 && worst[1] < 2e-4, "tsotra : reconstruction des deux pistes (3 blocs)");

        // 4b. Alternance image / son : ordre croissant et tout est écrit
        final java.util.List<String> order = new java.util.ArrayList<>();
        final int[] vi = {0}, au = {0};
        final long[] lastV = {-1}, lastA = {-1};
        boolean fine = Interleaver.run(new Interleaver.Video() {
            public long time() { return vi[0] < 300 ? vi[0] * 33_333L : -1; }
            public void copy() { lastV[0] = vi[0] * 33_333L; order.add("v"); vi[0]++; }
        }, new Interleaver.Audio() {
            public long pump() { if (au[0] >= 430) return -1; long p = au[0] * 23_220L; lastA[0] = p; order.add("a"); au[0]++; return p; }
        }, 1_000_000L, () -> false);
        boolean sorted = true;
        long av = 0, aa = 0;   // contrôle : l'écart entre les deux pistes reste <= ~1 s + 1 trame
        int iv = 0, ia = 0; double drift = 0;
        for (String o : order) { if (o.equals("v")) av = iv++ * 33_333L; else aa = ia++ * 23_220L; drift = Math.max(drift, Math.abs(av - aa)); }
        check(fine && vi[0] == 300 && au[0] == 430, "alternance : 300 images et 430 blocs audio écrits");
        check(drift <= 1_100_000, "alternance : écart image/son " + (long) drift + " us");

        // 5. Rééchantillonnage 48000 -> 44100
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
