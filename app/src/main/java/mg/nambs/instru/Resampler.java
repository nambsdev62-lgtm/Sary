package mg.nambs.instru;

/** Rééchantillonnage stéréo en flux (sinc fenêtré). Sans dépendance Android. */
public final class Resampler {
    public interface Out { void frame(float l, float r) throws Exception; }

    private static final int ZEROS = 24, RES = 512, SIZE = 1 << 12, MASK = SIZE - 1;
    private final double step, cutoff;
    private final int half;
    private final float[] table = new float[ZEROS * RES + 2];
    private final float[] bufL = new float[SIZE], bufR = new float[SIZE];
    private final Out out;
    private final boolean same;
    private long count = 0, produced = 0;

    public Resampler(int inRate, int outRate, Out out) {
        this.out = out;
        same = inRate == outRate;
        step = (double) inRate / outRate;
        cutoff = Math.min(1.0, (double) outRate / inRate) * 0.95;
        half = (int) Math.ceil(ZEROS / cutoff);
        for (int i = 0; i <= ZEROS * RES; i++) {
            double x = (double) i / RES;
            double s = x == 0 ? 1 : Math.sin(Math.PI * x) / (Math.PI * x);
            double w = 0.42 + 0.5 * Math.cos(Math.PI * x / ZEROS) + 0.08 * Math.cos(2 * Math.PI * x / ZEROS);
            table[i] = (float) (s * w);
        }
    }

    public void push(float l, float r) throws Exception {
        if (same) { out.frame(l, r); return; }
        bufL[(int) (count & MASK)] = l;
        bufR[(int) (count & MASK)] = r;
        count++;
        while (produced * step + half < count) emit();
    }

    public void finish() throws Exception {
        if (same) return;
        long n = count;
        while (produced * step < n) {
            while (produced * step + half >= count) {
                bufL[(int) (count & MASK)] = 0;
                bufR[(int) (count & MASK)] = 0;
                count++;
            }
            emit();
        }
    }

    private void emit() throws Exception {
        double t = produced * step;
        long center = (long) t;
        float l = 0, r = 0;
        for (long i = center - half + 1; i <= center + half; i++) {
            if (i < 0) continue;
            double x = Math.abs(t - i) * cutoff * RES;
            int k = (int) x;
            if (k >= ZEROS * RES) continue;
            float w = table[k] + (float) (x - k) * (table[k + 1] - table[k]);
            l += bufL[(int) (i & MASK)] * w;
            r += bufR[(int) (i & MASK)] * w;
        }
        produced++;
        out.frame((float) (l * cutoff), (float) (r * cutoff));
    }
}
