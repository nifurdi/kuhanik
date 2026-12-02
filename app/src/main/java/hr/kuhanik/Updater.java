package hr.kuhanik;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.ProgressDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;

import androidx.core.content.FileProvider;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/** Ažuriranje aplikacije izravno s GitHuba (kao nikamp): provjeri, preuzmi, pokreni instalaciju. */
final class Updater {
    private static final String API = "https://api.github.com/repos/nifurdi/kuhanik/releases/latest";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private Updater() { }

    static void check(Activity a) {
        new Thread(() -> {
            try {
                HttpURLConnection c = (HttpURLConnection) new URL(API).openConnection();
                c.setConnectTimeout(8000);
                c.setReadTimeout(12000);
                c.setRequestProperty("Accept", "application/vnd.github+json");
                c.setRequestProperty("User-Agent", "kuhanik");
                if (c.getResponseCode() != 200) return;
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                try (InputStream in = c.getInputStream()) { copy(in, out, -1, null); }
                c.disconnect();
                JSONObject o = new JSONObject(out.toString("UTF-8"));
                String tag = o.optString("tag_name");
                long v = Long.parseLong(tag.substring(tag.lastIndexOf('.') + 1).replaceAll("[^0-9]", ""));
                String url = null;
                JSONArray as = o.optJSONArray("assets");
                if (as != null) for (int i = 0; i < as.length(); i++) {
                    JSONObject x = as.getJSONObject(i);
                    if (x.optString("name").endsWith(".apk")) url = x.optString("browser_download_url");
                }
                if (url == null || v <= BuildConfig.VERSION_CODE) return;
                final String apk = url, name = o.optString("name", tag);
                MAIN.post(() -> {
                    if (a.isFinishing()) return;
                    new AlertDialog.Builder(a)
                        .setTitle("Nova verzija KuhaNika")
                        .setMessage(name + " je spremna. Ažurirati sada? Tvoji recepti ostaju.")
                        .setPositiveButton("Ažuriraj", (d, w) -> download(a, apk, v))
                        .setNegativeButton("Kasnije", null)
                        .show();
                });
            } catch (Exception ignored) { }
        }).start();
    }

    @SuppressWarnings("deprecation")
    private static void download(Activity a, String url, long v) {
        ProgressDialog pd = new ProgressDialog(a);
        pd.setTitle("Preuzimam novu verziju");
        pd.setProgressStyle(ProgressDialog.STYLE_HORIZONTAL);
        pd.setMax(100);
        pd.setCancelable(false);
        pd.show();
        new Thread(() -> {
            try {
                File dir = new File(a.getCacheDir(), "updates");
                dir.mkdirs();
                File[] old = dir.listFiles();
                if (old != null) for (File f : old) f.delete();
                File f = new File(dir, "kuhanik-" + v + ".apk");
                URL u = new URL(url);
                HttpURLConnection c = (HttpURLConnection) u.openConnection();
                for (int i = 0; i < 6; i++) {
                    c.setConnectTimeout(15000);
                    c.setReadTimeout(30000);
                    c.setInstanceFollowRedirects(false);
                    c.setRequestProperty("User-Agent", "kuhanik");
                    int code = c.getResponseCode();
                    if (code >= 300 && code < 400) {
                        String loc = c.getHeaderField("Location");
                        c.disconnect();
                        if (loc == null) break;
                        u = new URL(u, loc);
                        c = (HttpURLConnection) u.openConnection();
                    } else break;
                }
                if (c.getResponseCode() != 200) throw new IOException("HTTP " + c.getResponseCode());
                long total = c.getContentLengthLong();
                try (InputStream in = c.getInputStream(); FileOutputStream out = new FileOutputStream(f)) {
                    copy(in, out, total, p -> MAIN.post(() -> pd.setProgress(p)));
                }
                c.disconnect();
                MAIN.post(() -> { pd.dismiss(); install(a, f); });
            } catch (Exception e) {
                MAIN.post(() -> {
                    pd.dismiss();
                    new AlertDialog.Builder(a).setMessage("Preuzimanje nije uspjelo. Pokušaj ponovno kasnije.")
                        .setPositiveButton("U redu", null).show();
                });
            }
        }).start();
    }

    private static void install(Activity a, File f) {
        if (!a.getPackageManager().canRequestPackageInstalls()) {
            new AlertDialog.Builder(a)
                .setMessage("Za ažuriranje dopusti KuhaNiku instaliranje aplikacija (samo jednom), pa se vrati i stisni Ažuriraj ponovno.")
                .setPositiveButton("Otvori postavke", (d, w) -> a.startActivity(
                    new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + a.getPackageName()))))
                .setNegativeButton("Odustani", null).show();
            return;
        }
        Uri uri = FileProvider.getUriForFile(a, "hr.kuhanik.files", f);
        Intent i = new Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
        a.startActivity(i);
    }

    interface Progress { void at(int p); }

    private static void copy(InputStream in, java.io.OutputStream out, long total, Progress pr) throws IOException {
        byte[] b = new byte[65536];
        long done = 0;
        int n, last = -1;
        while ((n = in.read(b)) > 0) {
            out.write(b, 0, n);
            done += n;
            if (pr != null && total > 0) {
                int p = (int) (done * 100 / total);
                if (p != last) { last = p; pr.at(p); }
            }
        }
    }
}
