package com.mineblocks.codi;

import android.Manifest;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.ConnectivityManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import java.io.*;
import java.net.HttpURLConnection;
import java.nio.charset.StandardCharsets;
import org.json.JSONObject;

/** La pantalla: una página local (assets/index.html) sin acceso a internet. */
public class MainActivity extends Activity {
    static volatile boolean visible;
    private WebView w;
    private String porGuardar = "";
    private volatile HttpURLConnection actual;
    private volatile int turno;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        w = new WebView(this); w.setBackgroundColor(0xff0e1116); setContentView(w);
        w.getSettings().setJavaScriptEnabled(true); w.getSettings().setBlockNetworkLoads(true); w.getSettings().setAllowContentAccess(false);
        w.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) { return true; }   // no sale de aquí
        });
        w.addJavascriptInterface(new Puente(), "Codi");
        w.loadUrl("file:///android_asset/index.html");
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
    }
    @Override protected void onStart() { super.onStart(); visible = true; Actualizar.mirar(this, false); }
    @Override protected void onResume() { super.onResume(); if ("permiso".equals(Actualizar.fase) && getPackageManager().canRequestPackageInstalls()) Actualizar.instalar(this); }
    @Override protected void onStop() { visible = false; Motor.ultimoUso = System.currentTimeMillis(); super.onStop(); }
    @Override protected void onDestroy() { parar(); w.destroy(); super.onDestroy(); }
    @Override public void onBackPressed() { w.evaluateJavascript("atras()", r -> { if (!"true".equals(r)) moveTaskToBack(true); }); }

    private void js(String fn, Object... args) {
        StringBuilder s = new StringBuilder(fn).append('(');
        for (int i = 0; i < args.length; i++) s.append(i > 0 ? "," : "").append(args[i] instanceof String ? JSONObject.quote((String) args[i]) : String.valueOf(args[i]));
        String t = s.append(')').toString(); runOnUiThread(() -> { if (!isDestroyed()) w.evaluateJavascript(t, null); });
    }
    private void parar() { turno++; HttpURLConnection c = actual; actual = null; if (c != null) new Thread(c::disconnect).start(); }

    /** Lo que la página puede pedir. */
    private final class Puente {
        @JavascriptInterface public String estado() { return Motor.resumen(MainActivity.this); }
        @JavascriptInterface public boolean conDatos() { return getSystemService(ConnectivityManager.class).isActiveNetworkMetered(); }
        @JavascriptInterface public void bajar(String id) { elegir(id); Motor.pedir(MainActivity.this, Motor.BAJAR, id); }
        @JavascriptInterface public void encender(String id) { elegir(id); Motor.pedir(MainActivity.this, Motor.ENCENDER, id); }
        @JavascriptInterface public void medir(String id) { Motor.pedir(MainActivity.this, Motor.MEDIR, id); }
        @JavascriptInterface public void apagar() { parar(); Motor.pedir(MainActivity.this, Motor.APAGAR, ""); }
        @JavascriptInterface public void borrar(String id) { Modelo m = Modelo.buscar(id); if (m != null && !(id.equals(Motor.modeloActivo) && "listo".equals(Motor.estado))) { m.archivo(MainActivity.this).delete(); m.parcial(MainActivity.this).delete(); } }
        @JavascriptInterface public void ligero(boolean si) { Motor.prefs(MainActivity.this).edit().putBoolean("ligero", si).apply(); }
        @JavascriptInterface public void buscarVersion() { Actualizar.mensaje = ""; Actualizar.mirar(MainActivity.this, true); }
        @JavascriptInterface public void actualizar() {
            if ("permiso".equals(Actualizar.fase) && !getPackageManager().canRequestPackageInstalls()) startActivity(Actualizar.permiso(MainActivity.this)); else Actualizar.instalar(MainActivity.this);
        }
        private void elegir(String id) { if (Modelo.buscar(id) != null) Motor.prefs(MainActivity.this).edit().putString("modelo", id).apply(); }

        @JavascriptInterface public String cargar() { try (InputStream in = new FileInputStream(new File(getFilesDir(), "charlas.json"))) { return Motor.leer(in); } catch (IOException e) { return ""; } }
        @JavascriptInterface public synchronized void guardarTodo(String t) {
            File f = new File(getFilesDir(), "charlas.json"), n = new File(getFilesDir(), "charlas.nuevo");
            try (FileOutputStream o = new FileOutputStream(n)) { o.write(t.getBytes(StandardCharsets.UTF_8)); o.getFD().sync(); } catch (IOException e) { return; }
            n.renameTo(f);
        }
        @JavascriptInterface public void copiar(String t) { getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("código", t)); }
        @JavascriptInterface public void probar(String html) { PruebaActivity.pagina = html; startActivity(new Intent(MainActivity.this, PruebaActivity.class)); }
        @JavascriptInterface public void compartir(String t) { startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, t), "Compartir código")); }
        @JavascriptInterface public void guardar(String nombre, String t) {
            porGuardar = t;
            startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/octet-stream").putExtra(Intent.EXTRA_TITLE, nombre), 2);
        }
        @JavascriptInterface public void abrir() { startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), 3); }
        @JavascriptInterface public void parar() { MainActivity.this.parar(); }

        /** Pregunta a la IA; la respuesta llega poco a poco a trozo(), y al final fin() o fallo(). */
        @JavascriptInterface public void preguntar(String cuerpo) {
            MainActivity.this.parar(); final int yo = turno;
            new Thread(() -> {
                Motor.respondiendo++;
                HttpURLConnection c = null;
                try {
                    runOnUiThread(() -> getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON));
                    c = Motor.conexion("POST", "/v1/chat/completions", cuerpo, 600_000); actual = c;
                    int cod = c.getResponseCode();
                    if (cod >= 400) { js("fallo", yo, cod, Motor.leer(c.getErrorStream())); return; }
                    try (BufferedReader r = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8))) {
                        String l; while (yo == turno && (l = r.readLine()) != null) if (l.startsWith("data: ") && !l.equals("data: [DONE]")) js("trozo", yo, l.substring(6));
                    }
                    js("fin", yo);
                } catch (Exception e) {
                    if (yo != turno) js("fin", yo); else js("fallo", yo, 0, "" + e.getMessage());
                } finally {
                    Motor.respondiendo--; if (c != null) c.disconnect(); if (actual == c) actual = null;
                    runOnUiThread(() -> { if (Motor.respondiendo == 0) getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); });
                }
            }, "codi-respuesta").start();
            js("empieza", yo);
        }
    }

    @Override protected void onActivityResult(int que, int res, Intent d) {
        super.onActivityResult(que, res, d);
        if (res != RESULT_OK || d == null || d.getData() == null) return;
        Uri u = d.getData();
        new Thread(() -> {
            try {
                if (que == 2) { try (OutputStream o = getContentResolver().openOutputStream(u, "wt")) { o.write(porGuardar.getBytes(StandardCharsets.UTF_8)); } js("aviso", "Guardado"); return; }
                String nombre = "archivo"; try (Cursor c = getContentResolver().query(u, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) { if (c != null && c.moveToFirst() && c.getString(0) != null) nombre = c.getString(0); }
                byte[] b = new byte[200_001]; int n = 0, k;
                try (InputStream in = getContentResolver().openInputStream(u)) { while (n < b.length && (k = in.read(b, n, b.length - n)) > 0) n += k; }
                for (int i = 0; i < Math.min(n, 4000); i++) if (b[i] == 0) { js("aviso", "Ese archivo no es de texto."); return; }
                js("archivo", nombre, new String(b, 0, n, StandardCharsets.UTF_8));
            } catch (Exception e) { js("aviso", "No se pudo: " + e.getMessage()); }
        }).start();
    }
}
