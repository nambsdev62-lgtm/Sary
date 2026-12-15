package mg.nambs.instru;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;
import android.os.SystemClock;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.Collections;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtSession;

public class SeparationService extends Service {
    private static final int ID = 1;
    private static final String CHANNEL = "work";
    private static volatile boolean busy = false;

    static boolean isBusy() { return busy; }

    private String tr(String mg, String fr, String en) {
        String l = getSharedPreferences("nambs", MODE_PRIVATE).getString("lang", "mg");
        return l.equals("fr") ? fr : l.equals("en") ? en : mg;
    }

    @Override
    public IBinder onBind(Intent i) { return null; }

    private Notification notification(String text) {
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class),
                PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.icon)
                .setContentTitle("Nambs Instru")
                .setContentText(text)
                .setContentIntent(open)
                .setOnlyAlertOnce(true)
                .setOngoing(true)
                .build();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(CHANNEL, tr("Fanamboarana", "Traitement", "Processing"), NotificationManager.IMPORTANCE_LOW));
        Notification n = notification(tr("Manomana…", "Préparation…", "Getting ready…"));
        if (Build.VERSION.SDK_INT >= 29) startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        else startForeground(ID, n);
        if (!busy) {
            busy = true;
            new Thread(this::work, "separation").start();
        }
        return START_NOT_STICKY;
    }

    private File modelFile(String asset) throws Exception {
        File f = new File(getFilesDir(), asset);
        long size;
        try (android.content.res.AssetFileDescriptor fd = getAssets().openFd(asset)) {
            size = fd.getLength();
        }
        if (f.length() != size) {
            File tmp = new File(getFilesDir(), "model.tmp");
            try (InputStream in = getAssets().open(asset); OutputStream out = new FileOutputStream(tmp)) {
                byte[] buf = new byte[1 << 16];
                int k;
                while ((k = in.read(buf)) > 0) out.write(buf, 0, k);
            }
            if (!tmp.renameTo(f)) throw new Exception("errModel");
        }
        return f;
    }

    private static Separator.Source reader(RandomAccessFile in) {
        return (start, count, l, r, offset) -> {
            byte[] raw = new byte[count * 8];
            in.seek(start * 8);
            in.readFully(raw);
            ByteBuffer b = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN);
            for (int i = 0; i < count; i++) {
                l[offset + i] = b.getFloat();
                r[offset + i] = b.getFloat();
            }
        };
    }

    private Separator.Listener listener(NotificationManager nm) {
        return new Separator.Listener() {
            public void progress(int done, int total) {
                Job.done = done;
                Job.total = total;
                nm.notify(ID, notification(tr("Manasaraka… ", "Séparation… ", "Separating… ") + (100 * done / Math.max(1, total)) + " %"));
            }
            public boolean cancelled() { return Job.cancel; }
        };
    }

    private void work() {
        PowerManager.WakeLock lock = getSystemService(PowerManager.class)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "nambs:separation");
        lock.acquire(3 * 60 * 60 * 1000L);
        File pcm = new File(getCacheDir(), "input.pcm");
        NotificationManager nm = getSystemService(NotificationManager.class);
        try {
            Job.phase = "read";
            long frames = AudioDecoder.decode(this, Job.uri, pcm);
            if (Job.cancel) { Job.state = "ready"; return; }
            long from = 0, length = frames;
            if (Job.preview) {
                length = Math.min(frames, 30 * 44100L);
                from = Math.min(frames - length, frames / 3); // passage où la voix est probable
            }

            if (Job.mode.equals("fast")) {
                Job.phase = "model";
                OrtEnvironment fenv = OrtEnvironment.getEnvironment();
                try (OrtSession.SessionOptions options = new OrtSession.SessionOptions()) {
                    options.setIntraOpNumThreads(Math.max(1, Math.min(4, Runtime.getRuntime().availableProcessors())));
                    try (OrtSession sv = fenv.createSession(modelFile("spleeter_vocals.onnx").getAbsolutePath(), options);
                         OrtSession sa = fenv.createSession(modelFile("spleeter_acc.onnx").getAbsolutePath(), options);
                         RandomAccessFile in = new RandomAccessFile(pcm, "r");
                         Wav inst = new Wav(new File(getCacheDir(), "instru.wav"));
                         Wav voc = new Wav(new File(getCacheDir(), "voix.wav"))) {
                        String nv = sv.getInputNames().iterator().next(), na = sa.getInputNames().iterator().next();
                        FloatBuffer buf = ByteBuffer.allocateDirect(2 * Spleeter.FRAMES * Spleeter.BINS * 4)
                                .order(ByteOrder.nativeOrder()).asFloatBuffer();
                        long[] shape = {2, 1, Spleeter.FRAMES, Spleeter.BINS};
                        Spleeter.Model model = (input, outV, outA) -> {
                            buf.rewind();
                            buf.put(input);
                            buf.rewind();
                            try (OnnxTensor t = OnnxTensor.createTensor(fenv, buf, shape)) {
                                try (OrtSession.Result res = sv.run(Collections.singletonMap(nv, t))) {
                                    ((OnnxTensor) res.get(0)).getFloatBuffer().get(outV);
                                }
                                try (OrtSession.Result res = sa.run(Collections.singletonMap(na, t))) {
                                    ((OnnxTensor) res.get(0)).getFloatBuffer().get(outA);
                                }
                            }
                        };
                        Job.phase = "sep";
                        Job.inferStart = SystemClock.elapsedRealtime();
                        boolean ok = Spleeter.separate(reader(in), from, length, model,
                                (il, ir, vl, vr, c) -> { inst.write(il, ir, c); voc.write(vl, vr, c); },
                                listener(nm));
                        Job.inferMs = SystemClock.elapsedRealtime() - Job.inferStart;
                        Job.elapsedMs = SystemClock.elapsedRealtime() - Job.startedAt;
                        if (!ok) { Job.state = "ready"; return; }
                    }
                }
                Job.state = "done";
                return;
            }

            Job.phase = "model";
            OrtEnvironment env = OrtEnvironment.getEnvironment();
            try (OrtSession.SessionOptions options = new OrtSession.SessionOptions()) {
                options.setIntraOpNumThreads(Math.max(1, Math.min(4, Runtime.getRuntime().availableProcessors())));
                options.setCPUArenaAllocator(false);
                try (OrtSession session = env.createSession(modelFile("model.onnx").getAbsolutePath(), options);
                     RandomAccessFile in = new RandomAccessFile(pcm, "r");
                     Wav inst = new Wav(new File(getCacheDir(), "instru.wav"));
                     Wav voc = new Wav(new File(getCacheDir(), "voix.wav"))) {
                    String inputName = session.getInputNames().iterator().next();
                    FloatBuffer tensorBuf = ByteBuffer.allocateDirect(Stft.TENSOR * 4)
                            .order(ByteOrder.nativeOrder()).asFloatBuffer();
                    long[] shape = {1, 4, Stft.DIM_F, Stft.DIM_T};

                    Separator.Source source = reader(in);
                    Separator.Model model = (input, output) -> {
                        tensorBuf.rewind();
                        tensorBuf.put(input);
                        tensorBuf.rewind();
                        try (OnnxTensor t = OnnxTensor.createTensor(env, tensorBuf, shape);
                             OrtSession.Result res = session.run(Collections.singletonMap(inputName, t))) {
                            ((OnnxTensor) res.get(0)).getFloatBuffer().get(output);
                        }
                    };

                    Job.phase = "sep";
                    Job.inferStart = SystemClock.elapsedRealtime();
                    boolean ok = Separator.separate(source, from, length, model,
                            (il, ir, vl, vr, c) -> {
                                inst.write(il, ir, c);
                                voc.write(vl, vr, c);
                            },
                            listener(nm));
                    Job.elapsedMs = SystemClock.elapsedRealtime() - Job.startedAt;
                    Job.inferMs = SystemClock.elapsedRealtime() - Job.inferStart;
                    if (!ok) { Job.state = "ready"; return; }
                }
            }
            Job.state = "done"; // après fermeture des WAV
        } catch (Throwable e) {
            Job.message = e instanceof OutOfMemoryError
                    ? "errMem"
                    : String.valueOf(e.getMessage());
            Job.state = "error";
        } finally {
            pcm.delete();
            if (lock.isHeld()) lock.release();
            busy = false;
            stopForeground(true);
            stopSelf();
        }
    }
}
