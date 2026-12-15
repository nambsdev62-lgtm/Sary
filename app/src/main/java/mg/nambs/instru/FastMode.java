package mg.nambs.instru;

/**
 * Mode "tsotra / vetivety" : annulation de phase (côtés L-R) + basses du centre conservées.
 * Qualité inférieure au modèle IA, mais traitement en quelques secondes. Sans dépendance Android.
 */
public final class FastMode {
    private static final double CROSS = 150.0, FS = 44100.0;
    private static final int BLOCK = 1 << 17;

    /** Filtre biquad Butterworth (Q = 0,7071). */
    private static final class Biquad {
        final double b0, b1, b2, a1, a2;
        double x1, x2, y1, y2;

        Biquad(boolean high) {
            double w = 2 * Math.PI * CROSS / FS, c = Math.cos(w), al = Math.sin(w) / (2 * Math.sqrt(0.5));
            double a0 = 1 + al;
            double k = high ? (1 + c) / 2 : (1 - c) / 2;
            b0 = k / a0;
            b1 = (high ? -(1 + c) : (1 - c)) / a0;
            b2 = k / a0;
            a1 = -2 * c / a0;
            a2 = (1 - al) / a0;
        }

        double run(double x) {
            double y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2;
            x2 = x1; x1 = x; y2 = y1; y1 = y;
            return y;
        }
    }

    public static boolean separate(Separator.Source src, long from, long length, Separator.Sink sink,
                                   Separator.Listener listener) throws Exception {
        // Linkwitz-Riley 4e ordre = deux Butterworth en cascade
        Biquad hpM1 = new Biquad(true), hpM2 = new Biquad(true), hpS1 = new Biquad(true), hpS2 = new Biquad(true);
        Biquad lpM1 = new Biquad(false), lpM2 = new Biquad(false);
        float[] l = new float[BLOCK], r = new float[BLOCK];
        float[] il = new float[BLOCK], vl = new float[BLOCK];
        int total = (int) ((length + BLOCK - 1) / BLOCK);
        listener.progress(0, total);
        for (int c = 0; c < total; c++) {
            if (listener.cancelled()) return false;
            long pos = (long) c * BLOCK;
            int count = (int) Math.min(BLOCK, length - pos);
            src.read(from + pos, count, l, r, 0);
            for (int i = 0; i < count; i++) {
                double m = (l[i] + r[i]) * 0.5, s = (l[i] - r[i]) * 0.5;
                double voice = hpM2.run(hpM1.run(m));        // centre sans les basses
                double bass = lpM2.run(lpM1.run(m));         // basses du centre
                double side = hpS2.run(hpS1.run(s));         // instruments hors centre
                il[i] = (float) (side + bass);
                vl[i] = (float) voice;
            }
            sink.write(il, il, vl, vl, count);
            listener.progress(c + 1, total);
        }
        return true;
    }
}
