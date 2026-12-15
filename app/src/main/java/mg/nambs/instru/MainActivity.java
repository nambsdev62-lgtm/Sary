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
    private String pendingSave = null;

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
        MediaMetadataRetriever m = new MediaMetadataRetriever();
        try {
            m.setDataSource(this, uri);
            duration = Long.parseLong(m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));
        } catch (Exception ignored) {
        } finally {
            try { m.release(); } catch (Exception ignored) { }
        }
        Job.uri = uri;
        Job.name = name;
        Job.durationMs = duration;
        Job.state = "ready";
    }

    @Override
    public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        if (request == 3 && results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED
                && pendingSave != null) save(pendingSave);
    }

    private void save(String which) {
        if (Build.VERSION.SDK_INT < 29
                && checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            pendingSave = which;
            requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, 3);
            return;
        }
        pendingSave = null;
        new Thread(() -> {
            try {
                String base = Job.name.replaceAll("\\.[^.]*$", "").replaceAll("[\\\\/:*?\"<>|]", " ").trim();
                if (base.isEmpty()) base = "audio";
                for (String track : which.split(",")) {
                    if (!track.equals("instru") && !track.equals("voix")) continue;
                    export(new File(getCacheDir(), track + ".wav"),
                            base + " - " + track + (Job.preview ? " 30s" : "") + ".wav");
                }
                toast("Voatahiry ao amin'ny Music/NambsInstru");
            } catch (Exception e) {
                toast("Tsy voatahiry : " + e.getMessage());
            }
        }).start();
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
                i.setType("audio/*");
                startActivityForResult(i, PICK);
            });
        }

        @JavascriptInterface
        public void start(boolean preview) {
            if (Job.uri == null || SeparationService.isBusy()) return;
            stopPlayer();
            Job.preview = preview;
            Job.cancel = false;
            Job.done = 0;
            Job.total = 0;
            Job.phase = "Manomana…";
            Job.startedAt = SystemClock.elapsedRealtime();
            Job.state = "running";
            runOnUiThread(() -> startForegroundService(new Intent(MainActivity.this, SeparationService.class)));
        }

        @JavascriptInterface
        public void cancel() { Job.cancel = true; }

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
                    stopPlayer();
                    player = new MediaPlayer();
                    player.setDataSource(new File(getCacheDir(), track + ".wav").getPath());
                    player.prepare();
                    player.start();
                    playing = track;
                } catch (Exception e) {
                    stopPlayer();
                    toast("Tsy azo henoina : " + e.getMessage());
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
        public void save(String which) { runOnUiThread(() -> MainActivity.this.save(which)); }

        @JavascriptInterface
        public String state() {
            try {
                JSONObject o = new JSONObject();
                String state = Job.state;
                // un nouveau lancement est refusé tant que l'ancien n'a pas fini
                if (state.equals("ready") && SeparationService.isBusy()) state = "running";
                o.put("state", state).put("name", Job.name).put("duration", Job.durationMs)
                        .put("phase", Job.cancel ? "Mampitsahatra…" : Job.phase)
                        .put("done", Job.done).put("total", Job.total)
                        .put("preview", Job.preview).put("message", Job.message);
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
