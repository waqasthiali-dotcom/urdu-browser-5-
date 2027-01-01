package com.example.urdubrowser5;

import android.app.AlertDialog;
import android.app.DownloadManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends AppCompatActivity {

    private static final String PREFS = "urdu_browser_5_prefs";
    private static final String KEY_GEMINI = "gemini_api_key";
    private static final String KEY_RECENTS = "recent_sites";
    private static final String DESKTOP_UA =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";

    private WebView webView;
    private View homeContainer;
    private EditText etUrl, etHomeSearch;
    private ProgressBar progressBar;
    private LinearLayout shortcutsRow;

    private boolean isDesktopMode = false;
    private String mobileUserAgent;

    private final HashMap<String, String> aiCache = new HashMap<>();
    private final ExecutorService aiExecutor = Executors.newCachedThreadPool();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        webView = findViewById(R.id.webView);
        homeContainer = findViewById(R.id.homeContainer);
        etUrl = findViewById(R.id.etUrl);
        etHomeSearch = findViewById(R.id.etHomeSearch);
        progressBar = findViewById(R.id.progressBar);
        shortcutsRow = findViewById(R.id.shortcutsRow);

        setupWebView();
        setupNavigation();
        renderRecentShortcuts();
    }

    private void setupWebView() {
        WebSettings s = webView.getSettings();
        mobileUserAgent = s.getUserAgentString();

        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setCacheMode(WebSettings.LOAD_DEFAULT);

        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);
        s.setSupportZoom(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);

        webView.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        webView.addJavascriptInterface(new AiBridge(), "UrduAI");

        CookieManager.getInstance().setAcceptCookie(true);

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView view, int newProgress) {
                progressBar.setVisibility(newProgress < 100 ? View.VISIBLE : View.GONE);
                progressBar.setProgress(newProgress);
            }
        });

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return false;
            }

            @Override
            public void onPageStarted(WebView view, String url, Bitmap favicon) {
                etUrl.setText(url);
                saveRecentSite(url);
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                injectParagraphControls();
            }
        });

        webView.setOnLongClickListener(v -> {
            WebView.HitTestResult result = webView.getHitTestResult();
            if (result.getType() == WebView.HitTestResult.IMAGE_TYPE
                    || result.getType() == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE) {
                String imageUrl = result.getExtra();
                if (imageUrl != null) {
                    promptImageDownload(imageUrl);
                    return true;
                }
            }
            return false;
        });
    }

    private void setupNavigation() {
        etUrl.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_DONE) {
                openUrlOrSearch(etUrl.getText().toString().trim());
                return true;
            }
            return false;
        });

        etHomeSearch.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_DONE) {
                openUrlOrSearch(etHomeSearch.getText().toString().trim());
                return true;
            }
            return false;
        });

        findViewById(R.id.btnHomeApi).setOnClickListener(v -> showApiKeyDialog());
        findViewById(R.id.btnHomeDesktop).setOnClickListener(v -> toggleDesktopMode());
        findViewById(R.id.btnReader).setOnClickListener(v -> injectParagraphControls());

        View.OnClickListener openMenu = this::showPopupMenu;
        findViewById(R.id.btnMenu).setOnClickListener(openMenu);
        findViewById(R.id.navMenu).setOnClickListener(openMenu);

        findViewById(R.id.navHome).setOnClickListener(v -> showHome());
        findViewById(R.id.navBack).setOnClickListener(v -> {
            if (webView.canGoBack()) webView.goBack();
            else showHome();
        });
        findViewById(R.id.navForward).setOnClickListener(v -> {
            if (webView.canGoForward()) webView.goForward();
        });
    }

    private void showPopupMenu(View anchor) {
        PopupMenu popup = new PopupMenu(this, anchor);
        popup.getMenuInflater().inflate(R.menu.menu_browser, popup.getMenu());
        popup.getMenu().findItem(R.id.action_desktop).setChecked(isDesktopMode);

        popup.setOnMenuItemClickListener(item -> {
            int id = item.getItemId();
            if (id == R.id.action_desktop) {
                toggleDesktopMode();
                return true;
            } else if (id == R.id.action_api_key) {
                showApiKeyDialog();
                return true;
            } else if (id == R.id.action_reload) {
                webView.reload();
                return true;
            } else if (id == R.id.action_google_translate) {
                openCurrentInGoogleTranslate();
                return true;
            }
            return false;
        });
        popup.show();
    }

    private void toggleDesktopMode() {
        isDesktopMode = !isDesktopMode;
        WebSettings s = webView.getSettings();
        s.setUserAgentString(isDesktopMode ? DESKTOP_UA : mobileUserAgent);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);
        Toast.makeText(this, isDesktopMode ? "Desktop Mode ON" : "Mobile Mode ON", Toast.LENGTH_SHORT).show();
        if (webView.getVisibility() == View.VISIBLE) {
            webView.reload();
        }
    }

    private void openUrlOrSearch(String input) {
        if (input.isEmpty()) return;
        String target;
        if (input.startsWith("http://") || input.startsWith("https://")) {
            target = input;
        } else if (input.contains(".") && !input.contains(" ")) {
            target = "https://" + input;
        } else {
            try {
                target = "https://www.google.com/search?q=" + URLEncoder.encode(input, "UTF-8");
            } catch (Exception e) {
                target = "https://www.google.com";
            }
        }
        homeContainer.setVisibility(View.GONE);
        webView.setVisibility(View.VISIBLE);
        etUrl.setText(target);
        webView.loadUrl(target);
    }

    private void showHome() {
        webView.setVisibility(View.GONE);
        homeContainer.setVisibility(View.VISIBLE);
        etUrl.setText("");
        renderRecentShortcuts();
    }

    private void openCurrentInGoogleTranslate() {
        String currentUrl = webView.getUrl();
        if (currentUrl == null || currentUrl.isEmpty()) return;
        try {
            String gtUrl = "https://translate.google.com/translate?sl=auto&tl=ur&u="
                    + URLEncoder.encode(currentUrl, "UTF-8");
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(gtUrl)));
        } catch (Exception ignored) {
        }
    }

    private void promptImageDownload(String imageUrl) {
        new AlertDialog.Builder(this)
                .setTitle("Download Image")
                .setMessage("Save this image to Downloads?")
                .setPositiveButton("Download", (d, w) -> {
                    DownloadManager.Request req = new DownloadManager.Request(Uri.parse(imageUrl));
                    req.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
                    req.setDestinationInExternalPublicDir(
                            Environment.DIRECTORY_DOWNLOADS,
                            "urdu_browser5_" + System.currentTimeMillis() + ".jpg"
                    );
                    DownloadManager dm = (DownloadManager) getSystemService(DOWNLOAD_SERVICE);
                    if (dm != null) dm.enqueue(req);
                    Toast.makeText(this, "Downloading image...", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showApiKeyDialog() {
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        input.setText(prefs.getString(KEY_GEMINI, ""));

        new AlertDialog.Builder(this)
                .setTitle("Gemini API Key")
                .setView(input)
                .setPositiveButton("Save", (d, w) -> {
                    prefs.edit().putString(KEY_GEMINI, input.getText().toString().trim()).apply();
                    Toast.makeText(this, "Saved", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void saveRecentSite(String url) {
        if (url == null || url.startsWith("about:") || url.contains("translate.google.com")) return;
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        List<String> list = getRecentSites();
        list.remove(url);
        list.add(0, url);
        if (list.size() > 4) list = list.subList(0, 4);
        prefs.edit().putString(KEY_RECENTS, String.join("\n", list)).apply();
    }

    private List<String> getRecentSites() {
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        String raw = prefs.getString(KEY_RECENTS, "");
        List<String> out = new ArrayList<>();
        if (!raw.isEmpty()) {
            for (String s : raw.split("\n")) {
                if (!s.trim().isEmpty()) out.add(s.trim());
            }
        }
        return out;
    }

    private void renderRecentShortcuts() {
        shortcutsRow.removeAllViews();
        List<String> sites = getRecentSites();
        if (sites.isEmpty()) {
            TextView tv = new TextView(this);
            tv.setText("Opened sites will appear here");
            tv.setTextColor(0xFF5A6B60);
            shortcutsRow.addView(tv);
            return;
        }
        for (String url : sites) {
            Button chip = new Button(this);
            String host = Uri.parse(url).getHost();
            chip.setText(host != null ? host.replace("www.", "") : url);
            chip.setTextSize(11sp);
            chip.setAllCaps(false);
            chip.setBackgroundTintList(ColorStateList.valueOf(0xFFE8F0EA));
            chip.setTextColor(0xFF16211A);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
            );
            lp.setMargins(4, 0, 4, 0);
            chip.setLayoutParams(lp);
            chip.setGravity(Gravity.CENTER);
            chip.setOnClickListener(v -> openUrlOrSearch(url));
            shortcutsRow.addView(chip);
        }
    }

    private void injectParagraphControls() {
        String js = "(function(){" +
                "if(window.__urduInjected) return; window.__urduInjected=true;" +
                "const style=document.createElement('style');" +
                "style.textContent=`" +
                ".ub-bar{display:flex;gap:6px;margin:6px 0 4px 0;user-select:none;-webkit-user-select:none;}" +
                ".ub-btn{border:none;background:#e8f0ea;color:#16211a;padding:5px 10px;border-radius:14px;font-size:12px;}" +
                ".ub-panel{margin:6px 0 12px 0;padding:10px 12px;border-radius:12px;background:#f3f7f4;color:#16211a;font-size:14px;line-height:1.6;}" +
                ".ub-orig{color:#555;font-size:13px;margin-bottom:6px;}" +
                "`;" +
                "document.head.appendChild(style);" +
                "document.querySelectorAll('p').forEach((p,idx)=>{" +
                "  const txt=(p.innerText||'').trim(); if(txt.length<35) return;" +
                "  const id='ub_'+idx;" +
                "  const bar=document.createElement('div'); bar.className='ub-bar';" +
                "  const b1=document.createElement('button'); b1.className='ub-btn'; b1.textContent='Gemini';" +
                "  const b2=document.createElement('button'); b2.className='ub-btn'; b2.textContent='Compare';" +
                "  const b3=document.createElement('button'); b3.className='ub-btn'; b3.textContent='Summary';" +
                "  const panel=document.createElement('div'); panel.className='ub-panel'; panel.id=id; panel.style.display='none';" +
                "  b1.onclick=()=>UrduAI.runAction('gemini',id,txt);" +
                "  b2.onclick=()=>UrduAI.runAction('compare',id,txt);" +
                "  b3.onclick=()=>UrduAI.runAction('summary',id,txt);" +
                "  bar.append(b1,b2,b3);" +
                "  p.insertAdjacentElement('afterend',panel);" +
                "  p.insertAdjacentElement('afterend',bar);" +
                "});" +
                "})();";
        webView.evaluateJavascript(js, null);
    }

    private void setPanelHtml(String panelId, String html) {
        String escaped = JSONObject.quote(html);
        runOnUiThread(() -> webView.evaluateJavascript(
                "var el=document.getElementById(" + JSONObject.quote(panelId) + ");" +
                        "if(el){el.style.display='block';el.innerHTML=" + escaped + ";}",
                null
        ));
    }

    private class AiBridge {
        @JavascriptInterface
        public void runAction(String mode, String panelId, String originalText) {
            String cacheKey = mode + "::" + originalText.hashCode();
            if (aiCache.containsKey(cacheKey)) {
                renderCached(mode, panelId, originalText, aiCache.get(cacheKey));
                return;
            }

            if ("compare".equals(mode)) {
                String transKey = "gemini::" + originalText.hashCode();
                if (aiCache.containsKey(transKey)) {
                    String urdu = aiCache.get(transKey);
                    aiCache.put(cacheKey, urdu);
                    renderCached(mode, panelId, originalText, urdu);
                    return;
                }
            }

            String apiKey = getSharedPreferences(PREFS, MODE_PRIVATE).getString(KEY_GEMINI, "");
            if (apiKey.isEmpty()) {
                setPanelHtml(panelId, "پہلے <b>Gemini API key</b> محفوظ کریں۔");
                return;
            }

            setPanelHtml(panelId, "لوڈ ہو رہا ہے...");

            aiExecutor.execute(() -> {
                String prompt = "summary".equals(mode)
                        ? "Summarize this paragraph briefly in simple Urdu:\n" + originalText
                        : "Translate this paragraph into natural, easy Urdu only:\n" + originalText;

                String result = callGemini(apiKey, prompt);
                aiCache.put(cacheKey, result);
                if ("gemini".equals(mode)) {
                    aiCache.put("compare::" + originalText.hashCode(), result);
                }
                renderCached(mode, panelId, originalText, result);
            });
        }

        private void renderCached(String mode, String panelId, String originalText, String result) {
            if ("compare".equals(mode)) {
                String html = "<div class='ub-orig'>" + escapeHtml(originalText) + "</div>"
                        + "<div dir='rtl'>" + escapeHtml(result) + "</div>";
                setPanelHtml(panelId, html);
            } else {
                setPanelHtml(panelId, "<div dir='rtl'>" + escapeHtml(result) + "</div>");
            }
        }

        private String callGemini(String apiKey, String prompt) {
            HttpURLConnection conn = null;
            try {
                URL url = new URL(
                        "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent?key="
                                + apiKey
                );
                conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod("POST");
                conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
                conn.setDoOutput(true);

                JSONObject part = new JSONObject().put("text", prompt);
                JSONObject content = new JSONObject().put("parts", new JSONArray().put(part));
                JSONObject body = new JSONObject().put("contents", new JSONArray().put(content));

                try (OutputStream os = conn.getOutputStream()) {
                    os.write(body.toString().getBytes(StandardCharsets.UTF_8));
                }

                BufferedReader br = new BufferedReader(new InputStreamReader(
                        conn.getResponseCode() < 400 ? conn.getInputStream() : conn.getErrorStream(),
                        StandardCharsets.UTF_8
                ));
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = br.readLine()) != null) sb.append(line);

                JSONObject resp = new JSONObject(sb.toString());
                JSONArray candidates = resp.optJSONArray("candidates");
                if (candidates != null && candidates.length() > 0) {
                    return candidates.getJSONObject(0)
                            .getJSONObject("content")
                            .getJSONArray("parts")
                            .getJSONObject(0)
                            .optString("text", "");
                }
                return "جواب نہیں مل سکا۔";
            } catch (Exception e) {
                return "خرابی: " + e.getMessage();
            } finally {
                if (conn != null) conn.disconnect();
            }
        }

        private String escapeHtml(String s) {
            return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
        }
    }
}
