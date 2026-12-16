package mg.nambs.instru;

import java.util.function.BooleanSupplier;

/** Alterne échantillons vidéo (copiés) et audio (encodés) par ordre de temps. Sans dépendance Android. */
public final class Interleaver {
    public interface Video {
        /** Temps (µs) du prochain échantillon vidéo, ou -1 s'il n'y en a plus. */
        long time() throws Exception;
        void copy() throws Exception;
    }

    public interface Audio {
        /** Écrit un échantillon audio et retourne son temps (µs), ou -1 quand l'audio est terminé. */
        long pump() throws Exception;
    }

    public static boolean run(Video v, Audio a, long leadUs, BooleanSupplier cancelled) throws Exception {
        long audioPts = 0, vt = v.time();
        boolean audioDone = false;
        while (vt >= 0 || !audioDone) {
            if (cancelled.getAsBoolean()) return false;
            if (vt >= 0 && (audioDone || vt <= audioPts + leadUs)) {
                v.copy();
                vt = v.time();
            } else {
                long p = a.pump();
                if (p < 0) audioDone = true; else audioPts = Math.max(audioPts, p);
            }
        }
        return true;
    }
}
