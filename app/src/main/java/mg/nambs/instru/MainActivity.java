package mg.nambs.instru;

import android.Manifest;
import android.app.Activity;
import android.content.ContentValues;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.media.MediaMetadataRetriever;
import android.media.MediaPlayer;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;

public class MainActivity extends Activity {
    private static final int PICK = 1;
    private WebView web;
    private MediaPlayer player;
    private String playing = "";
    private String pendingSave = null, pendingVideo = null;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        web = new WebView(this);
        web.setBackgroundColor(0xFF0B0B14);
        web.getSettings().setJavaScriptEnabled(true);
        web.addJavascriptInterface(new Bridge(), "Android");
        web.loadUrl("file:///android_asset/index.html");
        setContentView(web);
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 2);
        }
    }

    @Override
    protected void onDestroy() {
        stopPlayer();
        web.destroy();
        super.onDestroy();
    }

    private void toast(String s) {
        runOnUiThread(() -> Toast.makeText(this, s, Toast.LENGTH_LONG).show());
    }

    private synchronized void stopPlayer() {
        if (player != null) player.release();
        player = null;
        playing = "";
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        if (request != PICK || result != RESULT_OK || data == null || data.getData() == null) return;
        if (SeparationService.isBusy()) return;
        Uri uri = data.getData();
        stopPlayer();
        String name = "audio";
        long duration = 0;
        try (Cursor c = getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) name = c.getString(0);
        } catch (Exception ignored) { }
        boolean video = false;
        MediaMetadataRetriever m = new MediaMetadataRetriever();
        try {
            m.setDataSource(this, uri);
            video = "yes".equals(m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO));
            duration = Long.parseLong(m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));
        } catch (Exception ignored) {
        } finally {
            try { m.release(); } catch (Exception ignored) { }
        }
        Job.isVideo = video;
        Job.uri = uri;
        Job.name = name;
        Job.durationMs = duration;
        Job.state = "ready";
    }

    @Override
    public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        boolean granted = results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED;
        if (request == 3 && granted && pendingSave != null) save(pendingSave);
        if (request == 4 && granted && pendingVideo != null) startVideo(pendingVideo);
    }

    /** Les résultats ont disparu (nettoyage du téléphone, données effacées) : on revient à l'accueil. */
    private boolean gone() {
        if (new File(getFilesDir(), "instru.wav").exists() && new File(getFilesDir(), "voix.wav").exists()) return false;
        stopPlayer();
        Job.state = "idle";
        Job.toast = "errGone";
        return true;
    }

    private void save(String which) {
        if (gone()) return;
        if (Build.VERSION.SDK_INT < 29
                && checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            pendingSave = which;
            requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, 3);
            return;
        }
        pendingSave = null;
        new Thread(() -> {
            try {
                String base = baseName();
                for (String track : which.split(",")) {
                    if (!track.equals("instru") && !track.equals("voix")) continue;
                    export(new File(getFilesDir(), track + ".wav"),
                            base + " - " + track + (Job.mode.equals("fast") ? " vetivety" : "") + (Job.preview ? " 30s" : "") + ".wav");
                }
                Job.toast = "saved";
            } catch (Exception e) {
                Job.toast = "saveFail:" + e.getMessage();
            }
        }).start();
    }

    private String baseName() {
        String base = Job.name.replaceAll("\\.[^.]*$", "").replaceAll("[\\\\/:*?\"<>|]", " ").trim();
        return base.isEmpty() ? "audio" : base;
    }

    private void startVideo(String track) {
        if (!Job.isVideo || Job.preview || Job.exporting || !Job.state.equals("done")) return;
        if (gone()) return;
        if (!track.equals("instru") && !track.equals("voix")) return;
        if (Build.VERSION.SDK_INT < 29
                && checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            pendingVideo = track;
            requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, 4);
            return;
        }
        pendingVideo = null;
        Job.exporting = true;
        Job.exportPct = 0;
        Job.cancel = false;
        web.setKeepScreenOn(true);
        final Uri source = Job.uri;
        new Thread(() -> {
            File tmp = new File(getCacheDir(), "export.mp4");
            try {
                tmp.delete();
                VideoExport.export(this, source, new File(getFilesDir(), track + ".wav"), tmp, p -> Job.exportPct = p);
                exportVideo(tmp, baseName() + " - " + (track.equals("voix") ? "voix" : "instru") + ".mp4");
                Job.toast = "savedVideo";
            } catch (Throwable e) {
                String msg = e.getMessage();
                Job.toast = "videoFail:" + (msg == null ? e.getClass().getSimpleName() : msg);
            } finally {
                tmp.delete();
                Job.exporting = false;
                runOnUiThread(() -> web.setKeepScreenOn(false));
            }
        }).start();
    }

    private void exportVideo(File src, String name) throws Exception {
        if (Build.VERSION.SDK_INT >= 29) {
            ContentValues v = new ContentValues();
            v.put(MediaStore.Video.Media.DISPLAY_NAME, name);
            v.put(MediaStore.Video.Media.MIME_TYPE, "video/mp4");
            v.put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/NambsInstru");
            Uri dest = getContentResolver().insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, v);
            if (dest == null) throw new Exception("MediaStore");
            try (InputStream in = new FileInputStream(src); OutputStream out = getContentResolver().openOutputStream(dest)) {
                copy(in, out);
            }
        } else {
            File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "NambsInstru");
            dir.mkdirs();
            File dest = new File(dir, name);
            try (InputStream in = new FileInputStream(src); OutputStream out = new FileOutputStream(dest)) {
                copy(in, out);
            }
            MediaScannerConnection.scanFile(this, new String[]{dest.getPath()}, null, null);
        }
    }

    private void export(File src, String name) throws Exception {
        if (Build.VERSION.SDK_INT >= 29) {
            ContentValues v = new ContentValues();
            v.put(MediaStore.Audio.Media.DISPLAY_NAME, name);
            v.put(MediaStore.Audio.Media.MIME_TYPE, "audio/x-wav");
            v.put(MediaStore.Audio.Media.RELATIVE_PATH, Environment.DIRECTORY_MUSIC + "/NambsInstru");
            Uri dest = getContentResolver().insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, v);
            if (dest == null) throw new Exception("MediaStore");
            try (InputStream in = new FileInputStream(src); OutputStream out = getContentResolver().openOutputStream(dest)) {
                copy(in, out);
            }
        } else {
            File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), "NambsInstru");
            dir.mkdirs();
            File dest = new File(dir, name);
            try (InputStream in = new FileInputStream(src); OutputStream out = new FileOutputStream(dest)) {
                copy(in, out);
            }
            MediaScannerConnection.scanFile(this, new String[]{dest.getPath()}, null, null);
        }
    }

    private static void copy(InputStream in, OutputStream out) throws Exception {
        byte[] buf = new byte[1 << 16];
        int k;
        while ((k = in.read(buf)) > 0) out.write(buf, 0, k);
    }

    private class Bridge {
        @JavascriptInterface
        public void pick() {
            runOnUiThread(() -> {
                Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType("*/*");
                i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"audio/*", "video/*"});
                startActivityForResult(i, PICK);
            });
        }

        @JavascriptInterface
        public void start(String mode, boolean preview) {
            if (Job.uri == null || SeparationService.isBusy()) return;
            stopPlayer();
            Job.mode = mode.equals("fast") ? "fast" : "deep";
            Job.preview = preview && Job.mode.equals("deep");
            Job.cancel = false;
            Job.done = 0;
            Job.total = 0;
            Job.phase = "wait";
            Job.startedAt = SystemClock.elapsedRealtime();
            Job.state = "running";
            runOnUiThread(() -> startForegroundService(new Intent(MainActivity.this, SeparationService.class)));
        }

        @JavascriptInterface
        public void cancel() { Job.cancel = true; }

        @JavascriptInterface
        public String lang() { return getSharedPreferences("nambs", MODE_PRIVATE).getString("lang", ""); }

        @JavascriptInterface
        public void setLang(String l) {
            if (l.equals("mg") || l.equals("fr") || l.equals("en"))
                getSharedPreferences("nambs", MODE_PRIVATE).edit().putString("lang", l).apply();
        }

        @JavascriptInterface
        public void ackToast() { Job.toast = ""; }

        @JavascriptInterface
        public void play(String track) {
            synchronized (MainActivity.this) {
                try {
                    if (player != null && playing.equals(track)) {
                        if (player.isPlaying()) player.pause();
                        else player.start();
                        return;
                    }
                    if (!track.equals("instru") && !track.equals("voix")) return;
                    if (gone()) return;
                    stopPlayer();
                    player = new MediaPlayer();
                    player.setDataSource(new File(getFilesDir(), track + ".wav").getPath());
                    player.prepare();
                    player.start();
                    playing = track;
                } catch (Exception e) {
                    stopPlayer();
                    Job.toast = "playFail:" + e.getMessage();
                }
            }
        }

        @JavascriptInterface
        public void seek(double ratio) {
            synchronized (MainActivity.this) {
                if (player != null) player.seekTo((int) (ratio * player.getDuration()));
            }
        }

        @JavascriptInterface
        public void saveVideo(String track) { runOnUiThread(() -> startVideo(track)); }

        @JavascriptInterface
        public void save(String which) { runOnUiThread(() -> MainActivity.this.save(which)); }

        @JavascriptInterface
        public String state() {
            try {
                JSONObject o = new JSONObject();
                String state = Job.state;
                // un nouveau lancement est refusé tant que l'ancien n'a pas fini
                if (state.equals("ready") && SeparationService.isBusy()) state = "running";
                o.put("state", state).put("name", Job.name).put("duration", Job.durationMs)
                        .put("phase", Job.cancel ? "cancel" : Job.phase)
                        .put("done", Job.done).put("total", Job.total)
                        .put("preview", Job.preview).put("mode", Job.mode).put("toast", Job.toast).put("video", Job.isVideo).put("exporting", Job.exporting).put("exportPct", Job.exportPct).put("message", Job.message);
                long now = SystemClock.elapsedRealtime();
                o.put("infer", Job.inferMs);
                o.put("elapsed", state.equals("running") ? now - Job.startedAt : Job.elapsedMs);
                o.put("remaining", Job.done > 0 && Job.total > Job.done
                        ? (now - Job.inferStart) / Job.done * (Job.total - Job.done) : -1);
                synchronized (MainActivity.this) {
                    o.put("playing", player != null && player.isPlaying() ? playing : "");
                    o.put("current", playing);
                    o.put("position", player != null && player.getDuration() > 0
                            ? (double) player.getCurrentPosition() / player.getDuration() : 0);
                }
                return o.toString();
            } catch (Exception e) {
                return "{}";
            }
        }
    }
}
