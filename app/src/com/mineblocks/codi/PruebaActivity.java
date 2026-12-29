package com.mineblocks.codi;

import android.app.Activity;
import android.os.Bundle;
import android.view.Gravity;
import android.webkit.ConsoleMessage;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Ejecuta el código web que escribió la IA, aislado: sin internet, sin archivos y sin acceso al resto de la app. */
public class PruebaActivity extends Activity {
    static volatile String pagina = "";
    private WebView w;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout l = new LinearLayout(this); l.setOrientation(LinearLayout.VERTICAL);
        Button x = new Button(this); x.setText("✕  Cerrar la prueba"); x.setAllCaps(false); x.setOnClickListener(v -> finish()); l.addView(x);
        w = new WebView(this); w.getSettings().setJavaScriptEnabled(true); w.getSettings().setDomStorageEnabled(true); w.getSettings().setBlockNetworkLoads(true);
        w.getSettings().setAllowFileAccess(false); w.getSettings().setAllowContentAccess(false);
        TextView t = new TextView(this); t.setTextSize(12); t.setPadding(20, 8, 20, 8); t.setTypeface(android.graphics.Typeface.MONOSPACE); t.setTextIsSelectable(true); t.setGravity(Gravity.TOP);
        ScrollView s = new ScrollView(this); s.addView(t); s.setVisibility(ScrollView.GONE);
        w.setWebViewClient(new WebViewClient() { @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) { return true; } });
        w.setWebChromeClient(new WebChromeClient() {
            @Override public boolean onConsoleMessage(ConsoleMessage m) {
                if (t.length() < 20000) { t.append((m.messageLevel() == ConsoleMessage.MessageLevel.ERROR ? "✖ línea " + m.lineNumber() + ": " : "› ") + m.message() + "\n"); s.setVisibility(ScrollView.VISIBLE); s.post(() -> s.fullScroll(ScrollView.FOCUS_DOWN)); }
                return true;
            }
        });
        l.addView(w, new LinearLayout.LayoutParams(-1, 0, 3)); l.addView(s, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(l);
        w.loadDataWithBaseURL("https://prueba.invalid/", pagina, "text/html", "UTF-8", null);
    }
    @Override protected void onDestroy() { w.destroy(); super.onDestroy(); }
}
