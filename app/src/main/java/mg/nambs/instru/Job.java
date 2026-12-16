package mg.nambs.instru;

import android.net.Uri;

/** État partagé entre l'écran et le service. */
final class Job {
    static volatile String mode = "deep", toast = "";
    static volatile String state = "idle";   // idle, ready, running, done, error
    static volatile String name = "", message = "", phase = "";
    static volatile long durationMs = 0, startedAt = 0, inferStart = 0, elapsedMs = 0, inferMs = 0;
    static volatile int done = 0, total = 0;
    static volatile boolean preview = false, cancel = false, isVideo = false, exporting = false;
    static volatile int exportPct = 0;
    static volatile Uri uri = null;
}
