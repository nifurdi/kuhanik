package hr.kuhanik;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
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
import androidx.appcompat.app.AppCompatActivity;
import androidx.webkit.WebViewAssetLoader;

public class MainActivity extends AppCompatActivity {
    private static final String HOST = "appassets.androidplatform.net";
    // Stranica se pri svakom pokretanju povlači s GitHuba, pa se aplikacija ažurira bez nove instalacije.
    private static final String REMOTE = "https://raw.githubusercontent.com/nifurdi/kuhanik/main/app/src/main/assets/www/";
    private static final String START = "https://" + HOST + "/assets/www/index.html";
    private WebView web;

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
