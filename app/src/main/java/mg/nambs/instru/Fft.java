package mg.nambs.instru;

/** FFT complexe de taille 3 * 2^k (6144 = 3 * 2048). Sans dépendance Android. */
public final class Fft {
    public final int n;
    private final int m;
    private final float[] cos, sin, subRe, subIm;
    private final int[] rev;

    public Fft(int n) {
        this.n = n;
        this.m = n / 3;
        if (n % 3 != 0 || Integer.bitCount(m) != 1) throw new IllegalArgumentException("n = 3 * 2^k");
        cos = new float[n];
        sin = new float[n];
        for (int i = 0; i < n; i++) {
            cos[i] = (float) Math.cos(2 * Math.PI * i / n);
            sin[i] = (float) Math.sin(2 * Math.PI * i / n);
        }
        int bits = Integer.numberOfTrailingZeros(m);
        rev = new int[m];
        for (int i = 0; i < m; i++) rev[i] = Integer.reverse(i) >>> (32 - bits);
        subRe = new float[3 * m];
        subIm = new float[3 * m];
    }

    /** Transformée en place. inverse = true : sans la division par n. */
    public void transform(float[] re, float[] im, boolean inverse) {
        float sign = inverse ? 1f : -1f;
        for (int r = 0; r < 3; r++) {
            int base = r * m;
            for (int i = 0; i < m; i++) {
                subRe[base + rev[i]] = re[3 * i + r];
                subIm[base + rev[i]] = im[3 * i + r];
            }
            for (int len = 2; len <= m; len <<= 1) {
                int half = len >> 1;
                int step = n / len;
                for (int s = 0; s < m; s += len) {
                    for (int k = 0; k < half; k++) {
                        float wr = cos[k * step], wi = sign * sin[k * step];
                        int a = base + s + k, b = a + half;
                        float tr = subRe[b] * wr - subIm[b] * wi;
                        float ti = subRe[b] * wi + subIm[b] * wr;
                        subRe[b] = subRe[a] - tr;
                        subIm[b] = subIm[a] - ti;
                        subRe[a] += tr;
                        subIm[a] += ti;
                    }
                }
            }
        }
        for (int k = 0; k < n; k++) {
            int j = k % m;
            float sr = subRe[j], si = subIm[j];
            for (int r = 1; r < 3; r++) {
                int w = (int) (((long) r * k) % n);
                float wr = cos[w], wi = sign * sin[w];
                float xr = subRe[r * m + j], xi = subIm[r * m + j];
                sr += xr * wr - xi * wi;
                si += xr * wi + xi * wr;
            }
            re[k] = sr;
            im[k] = si;
        }
    }
}
