package hr.kuhanik;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.provider.MediaStore;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.core.content.FileProvider;
import androidx.appcompat.app.AppCompatActivity;
import androidx.webkit.WebViewAssetLoader;

public class MainActivity extends AppCompatActivity {
    private static final String HOST = "appassets.androidplatform.net";
    // Stranica se pri svakom pokretanju povlači s GitHuba, pa se aplikacija ažurira bez nove instalacije.
    private static final String REMOTE = "https://raw.githubusercontent.com/nifurdi/kuhanik/main/app/src/main/assets/www/";
    private static final String START = "https://" + HOST + "/assets/www/index.html";
    private WebView web;
    private ValueCallback<Uri[]> fileCb;
    private Uri camUri;

    // Odabir fotografije: kamera ili galerija (za pretvaranje fotografije recepta u recept).
    private final ActivityResultLauncher<Intent> pick = registerForActivityResult(
        new ActivityResultContracts.StartActivityForResult(), res -> {
            if (fileCb == null) return;
            Uri[] out = null;
            if (res.getResultCode() == RESULT_OK) {
                Intent d = res.getData();
                if (d != null && d.getClipData() != null) {
                    out = new Uri[d.getClipData().getItemCount()];
                    for (int i = 0; i < out.length; i++) out[i] = d.getClipData().getItemAt(i).getUri();
                } else if (d != null && d.getData() != null) out = new Uri[] { d.getData() };
                else if (camUri != null) out = new Uri[] { camUri };
            }
            fileCb.onReceiveValue(out);
            fileCb = null;
        });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        final WebViewAssetLoader loader = new WebViewAssetLoader.Builder()
                .addPathHandler("/assets/", new WebViewAssetLoader.AssetsPathHandler(this))
                .build();

        web = new WebView(this);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);   // recepti koje mijenjaš spremaju se na uređaj
        s.setDatabaseEnabled(true);
        s.setSupportMultipleWindows(false);

        web.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                Uri u = r.getUrl();
                if (HOST.equals(u.getHost()) && "/assets/www/index.html".equals(u.getPath())) {
                    WebResourceResponse live = liveIndex();
                    if (live != null) return live;
                }
                return loader.shouldInterceptRequest(u);
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                Uri u = r.getUrl();
                if (HOST.equals(u.getHost())) return false;
                // Izvorni recepti i ostale poveznice otvaraju se u pregledniku.
                try { startActivity(new Intent(Intent.ACTION_VIEW, u)); } catch (Exception ignored) { }
                return true;
            }
        });

        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) {
                if (fileCb != null) fileCb.onReceiveValue(null);
                fileCb = cb;
                camUri = null;
                Intent cam = null;
                try {
                    File dir = new File(getCacheDir(), "photos");
                    dir.mkdirs();
                    File f = new File(dir, "recept-" + System.currentTimeMillis() + ".jpg");
                    camUri = FileProvider.getUriForFile(MainActivity.this, "hr.kuhanik.files", f);
                    cam = new Intent(MediaStore.ACTION_IMAGE_CAPTURE)
                        .putExtra(MediaStore.EXTRA_OUTPUT, camUri)
                        .addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);
                } catch (Exception ignored) { }
                try {
                    if (p.isCaptureEnabled() && cam != null) { pick.launch(cam); return true; }
                    Intent chooser = Intent.createChooser(p.createIntent(), "Odaberi fotografiju");
                    if (cam != null) chooser.putExtra(Intent.EXTRA_INITIAL_INTENTS, new Intent[] { cam });
                    pick.launch(chooser);
                } catch (Exception e) {
                    fileCb = null;
                    cb.onReceiveValue(null);
                    return false;
                }
                return true;
            }
        });

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                web.evaluateJavascript(
                    "(function(){var d=document.getElementById('dlg');" +
                    "if(d&&d.classList.contains('on')){d.classList.remove('on');document.body.style.overflow='';return 1}" +
                    "if(location.hash){history.replaceState(null,'',location.pathname);" +
                    "window.dispatchEvent(new HashChangeEvent('hashchange'));return 1}return 0})()",
                    res -> { if ("0".equals(res)) finish(); });
            }
        });

        setContentView(web);
        if (savedInstanceState != null) web.restoreState(savedInstanceState);
        else web.loadUrl(START + "?v=" + BuildConfig.VERSION_CODE);
        Updater.check(this);
    }

    /** Najnovija stranica s interneta; bez interneta zadnja spremljena, a ako je nema, ona iz aplikacije. */
    private WebResourceResponse liveIndex() {
        File cache = new File(getFilesDir(), "index.html");
        byte[] data = null;
        try {
            HttpURLConnection c = (HttpURLConnection) new URL(REMOTE + "index.html").openConnection();
            c.setConnectTimeout(3000);
            c.setReadTimeout(6000);
            c.setUseCaches(false);
            if (c.getResponseCode() == 200) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                try (InputStream in = c.getInputStream()) {
                    byte[] b = new byte[16384];
                    int n;
                    while ((n = in.read(b)) > 0) out.write(b, 0, n);
                }
                byte[] d = out.toByteArray();
                String text = new String(d, StandardCharsets.UTF_8).trim().toLowerCase();
                if (text.startsWith("<!doctype html") && text.contains("id=\"data\"")) {
                    data = d;
                    try (FileOutputStream f = new FileOutputStream(cache)) { f.write(d); }
                }
            }
            c.disconnect();
        } catch (Exception ignored) { }
        if (data == null && cache.exists()) {
            try { data = Files.readAllBytes(cache.toPath()); } catch (Exception ignored) { }
        }
        if (data == null) return null;
        return new WebResourceResponse("text/html", "utf-8", new ByteArrayInputStream(data));
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        web.saveState(out);
    }
}
