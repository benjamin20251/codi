package com.mineblocks.codi;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import java.io.*;
import java.net.HttpURLConnection;
import java.net.ServerSocket;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.*;
import org.json.JSONArray;
import org.json.JSONObject;

/** Baja el modelo y mantiene encendido el motor (llama.cpp), que solo escucha dentro del teléfono. */
public class Motor extends Service {
    static final String BAJAR = "bajar", ENCENDER = "encender", MEDIR = "medir", APAGAR = "apagar";
    // Lo que ve la pantalla
    static volatile String estado = "apagado", mensaje = "";
    static volatile long hecho, total;
    static volatile int puerto;
    static volatile String modeloActivo = "";
    static final String CLAVE = clave();
    static volatile boolean cancelar;
    static volatile long ultimoUso = System.currentTimeMillis();
    static volatile int respondiendo;

    private static volatile Process proceso;
    private static final Object candado = new Object();
    private static final ArrayDeque<String> registro = new ArrayDeque<>();
    private final Handler h = new Handler(Looper.getMainLooper());
    private static volatile Thread trabajo;
    private PowerManager.WakeLock despierto;

    private static String clave() {
        byte[] b = new byte[24]; new SecureRandom().nextBytes(b); StringBuilder s = new StringBuilder();
        for (byte x : b) s.append(String.format("%02x", x)); return s.toString();
    }
    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("codi", MODE_PRIVATE); }
    static void pedir(Context c, String que, String id) {
        c.startForegroundService(new Intent(c, Motor.class).setAction(que).putExtra("id", id));
    }

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public void onCreate() {
        super.onCreate();
        NotificationChannel ch = new NotificationChannel("motor", "Codi encendido", NotificationManager.IMPORTANCE_LOW);
        getSystemService(NotificationManager.class).createNotificationChannel(ch);
        despierto = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "codi:trabajo");
        despierto.setReferenceCounted(false);
        h.postDelayed(vigilar, 5000);
    }

    @Override public int onStartCommand(Intent i, int flags, int id) {
        avisar("Codi");
        String que = i == null ? APAGAR : i.getAction(); final String mid = i == null ? "" : i.getStringExtra("id");
        if (APAGAR.equals(que)) { cancelar = true; matar(); estado = "apagado"; quitar(); return START_NOT_STICKY; }
        synchronized (candado) {
            if (trabajo != null && trabajo.isAlive()) return START_NOT_STICKY;
            final Modelo m = Modelo.buscar(mid);
            if (m == null) { quitar(); return START_NOT_STICKY; }
            cancelar = false; ultimoUso = System.currentTimeMillis();
            final String q = que;
            trabajo = new Thread(() -> {
                despierto.acquire(3 * 3600_000L);
                try {
                    if (BAJAR.equals(q)) { bajar(m); if (!cancelar) encender(m, hilos(this)); }
                    else if (MEDIR.equals(q)) medir(m);
                    else encender(m, hilos(this));
                    if (cancelar) { matar(); estado = "apagado"; }
                } catch (Throwable e) {
                    if (cancelar) { estado = "apagado"; mensaje = ""; }
                    else { estado = "error"; mensaje = e.getMessage() == null ? e.toString() : e.getMessage(); }
                    matar();
                } finally {
                    despierto.release();
                    if (!"listo".equals(estado)) h.post(this::quitar);
                }
            }, "codi-trabajo");
            trabajo.start();
        }
        return START_NOT_STICKY;
    }

    /** Suelta la memoria si nadie lo usa: 10 minutos con la app fuera de la pantalla. */
    private final Runnable vigilar = new Runnable() {
        @Override public void run() {
            if (respondiendo > 0 || MainActivity.visible) ultimoUso = System.currentTimeMillis();
            if ("listo".equals(estado) && System.currentTimeMillis() - ultimoUso > 600_000) { matar(); estado = "apagado"; quitar(); return; }
            if ("listo".equals(estado) && (proceso == null || !proceso.isAlive())) { estado = "error"; mensaje = "Android cerró la IA para liberar memoria. Cierra otras apps y vuelve a encenderla."; quitar(); return; }
            if ("bajando".equals(estado)) avisar("Bajando el modelo: " + (total > 0 ? hecho * 100 / total : 0) + " %");
            h.postDelayed(this, 3000);
        }
    };

    private void quitar() { h.removeCallbacks(vigilar); stopForeground(STOP_FOREGROUND_REMOVE); stopSelf(); }
    @Override public void onDestroy() { h.removeCallbacksAndMessages(null); if (trabajo == null || !trabajo.isAlive()) matar(); super.onDestroy(); }
    @Override public void onTaskRemoved(Intent i) { if (!"bajando".equals(estado)) { cancelar = true; matar(); estado = "apagado"; quitar(); } }

    private void avisar(String texto) {
        PendingIntent abrir = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent fin = PendingIntent.getService(this, 1, new Intent(this, Motor.class).setAction(APAGAR), PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(this, "motor").setSmallIcon(android.R.drawable.stat_notify_chat).setContentTitle(texto)
            .setContentText("Funciona dentro de tu teléfono").setContentIntent(abrir).setOngoing(true).setOnlyAlertOnce(true)
            .addAction(new Notification.Action.Builder(null, "Apagar", fin).build()).build();
        if (Build.VERSION.SDK_INT >= 34) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE); else startForeground(1, n);
    }

    // ------------------------------------------------------------ descarga
    private void bajar(Modelo m) throws Exception {
        File fin = m.archivo(this), parte = m.parcial(this);
        if (m.listo(this)) return;
        estado = "bajando"; mensaje = m.nombre; total = m.bytes; hecho = parte.length();
        if (hecho > m.bytes) { parte.delete(); hecho = 0; }
        long falta = m.bytes - hecho + 300_000_000L;
        if (Modelo.carpeta(this).getUsableSpace() < falta) throw new IOException("Falta espacio: libera unos " + (falta / 1_000_000_000L + 1) + " GB y vuelve a intentarlo.");
        int fallos = 0;
        while (hecho < m.bytes && !cancelar) {
            long antes = hecho;
            try { tramo(m, parte); fallos = 0; }
            catch (IOException e) {                       // corte de wifi: sigue donde iba
                if (hecho > antes) fallos = 0;
                if (++fallos > 8) throw new IOException("Se cortó internet. Pulsa otra vez y sigue por donde iba.");
                for (int k = 0; k < Math.min(30, fallos * 4) && !cancelar; k++) Thread.sleep(1000);
            }
        }
        if (cancelar) return;
        estado = "comprobando";
        if (!huella(parte).equals(m.sha)) { parte.delete(); throw new IOException("El archivo bajó dañado. Vuelve a descargarlo."); }
        if (!parte.renameTo(fin)) throw new IOException("No se pudo guardar el modelo.");
    }

    private void tramo(Modelo m, File parte) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(m.url).openConnection();
        c.setConnectTimeout(20000); c.setReadTimeout(30000); c.setRequestProperty("User-Agent", "Codi-Android");
        if (hecho > 0) c.setRequestProperty("Range", "bytes=" + hecho + "-");
        try {
            int cod = c.getResponseCode();
            if (cod != 200 && cod != 206) throw new IOException("HTTP " + cod);
            boolean sigue = cod == 206 && hecho > 0;
            if (!sigue) hecho = 0;
            try (InputStream in = c.getInputStream(); FileOutputStream out = new FileOutputStream(parte, sigue)) {
                byte[] b = new byte[1 << 17]; int n;
                while (!cancelar && hecho < m.bytes && (n = in.read(b)) > 0) { n = (int) Math.min(n, m.bytes - hecho); out.write(b, 0, n); hecho += n; }
            }
        } finally { c.disconnect(); }
    }

    private String huella(File f) throws Exception {
        MessageDigest d = MessageDigest.getInstance("SHA-256"); hecho = 0;
        try (InputStream in = new FileInputStream(f)) { byte[] b = new byte[1 << 20]; int n; while ((n = in.read(b)) > 0) { d.update(b, 0, n); hecho += n; if (cancelar) throw new IOException("cancelado"); } }
        StringBuilder s = new StringBuilder(); for (byte x : d.digest()) s.append(String.format("%02x", x)); return s.toString();
    }

    // ------------------------------------------------------------ motor
    /** Hilos: los núcleos rápidos del procesador, y 4 como mínimo. El botón «Medir» busca el mejor de verdad. */
    static int hilos(Context c) {
        int guardado = prefs(c).getInt("hilos", 0), n = Runtime.getRuntime().availableProcessors();
        if (guardado > 0) return Math.min(guardado, n);
        long max = 0; long[] f = new long[n];
        for (int k = 0; k < n; k++) try (BufferedReader r = new BufferedReader(new FileReader("/sys/devices/system/cpu/cpu" + k + "/cpufreq/cpuinfo_max_freq"))) { f[k] = Long.parseLong(r.readLine().trim()); max = Math.max(max, f[k]); } catch (Exception e) { /* sin dato */ }
        int rapidos = 0; for (long x : f) if (max > 0 && x >= max * 0.95) rapidos++;
        return Math.min(n, Math.max(4, rapidos));
    }
    /** Ahorrar memoria: Android puede soltar partes del modelo y volver a leerlas. De fábrica, si el modelo pasa del 40 % de la memoria. */
    static boolean ligero(Context c) {
        SharedPreferences p = prefs(c); if (p.contains("ligero")) return p.getBoolean("ligero", true);
        Modelo m = Modelo.buscar(p.getString("modelo", "")); if (m == null) m = Modelo.recomendado(c);
        return m.bytes / 1e9 > Modelo.ramGb(c) * 0.4;
    }
    static int contexto(Context c) { return Modelo.ramGb(c) < 4.5 ? 4096 : 8192; }

    private void encender(Modelo m, int hilos) throws Exception {
        matar(); if (!m.listo(this)) throw new IOException("Primero hay que descargar el modelo.");
        estado = "cargando"; mensaje = m.nombre; modeloActivo = m.id; avisar("Codi: preparando la IA");
        int p; try (ServerSocket s = new ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1"))) { p = s.getLocalPort(); }
        String dir = getApplicationInfo().nativeLibraryDir;
        List<String> a = new ArrayList<>(Arrays.asList(dir + "/libmotor.so", "-m", m.archivo(this).getPath(), "--host", "127.0.0.1", "--port", "" + p,
            "-c", "" + contexto(this), "-np", "1", "-t", "" + hilos, "-tb", "" + Math.max(hilos, Math.min(6, Runtime.getRuntime().availableProcessors())), "-ub", "256", "--no-webui", "-cram", "0", "-ctxcp", "6"));
        if (ligero(this)) a.add("--no-repack");
        ProcessBuilder b = new ProcessBuilder(a).redirectErrorStream(true).directory(getFilesDir());
        Map<String, String> e = b.environment();
        e.put("LD_LIBRARY_PATH", dir); e.put("LLAMA_API_KEY", CLAVE); e.put("HOME", getFilesDir().getPath()); e.put("LLAMA_CACHE", getCacheDir().getPath()); e.put("TMPDIR", getCacheDir().getPath());
        synchronized (registro) { registro.clear(); }
        final Process pr = b.start(); proceso = pr; puerto = p;
        Thread lector = new Thread(() -> {
            try (BufferedReader r = new BufferedReader(new InputStreamReader(pr.getInputStream(), StandardCharsets.UTF_8))) {
                String l; while ((l = r.readLine()) != null) synchronized (registro) { registro.add(l); if (registro.size() > 60) registro.poll(); }
            } catch (IOException x) { /* se cerró */ }
        }); lector.setDaemon(true); lector.start();
        long t0 = System.currentTimeMillis();
        while (!cancelar) {
            if (!pr.isAlive()) { int cod = pr.exitValue(); Thread.sleep(200); throw new IOException(cod == 137 || cod == 9 ? "No alcanza la memoria: cierra otras apps o elige un modelo más pequeño." : "La IA no arrancó (" + cod + "). " + ultimas(3)); }
            if (System.currentTimeMillis() - t0 > 240_000) throw new IOException("La IA tarda demasiado en abrir. Prueba un modelo más pequeño.");
            try { if (http("GET", "/health", null, 2000).contains("ok")) break; } catch (IOException x) { /* todavía no */ }
            Thread.sleep(300);
        }
        if (!cancelar) { estado = "listo"; ultimoUso = System.currentTimeMillis(); avisar("Codi está listo"); }
    }

    static String ultimas(int n) {
        synchronized (registro) { List<String> l = new ArrayList<>(registro); return String.join(" | ", l.subList(Math.max(0, l.size() - n), l.size())); }
    }

    static void matar() {
        Process p = proceso; proceso = null;
        if (p != null) { p.destroyForcibly(); try { p.waitFor(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); } }
    }

    /** Prueba varias cantidades de hilos y se queda con la más rápida en este teléfono. */
    private void medir(Modelo m) throws Exception {
        int n = Runtime.getRuntime().availableProcessors(), mejor = 0; double max = 0; StringBuilder res = new StringBuilder();
        for (int t : new int[]{2, 4, 6, 8}) {
            if (t > n || cancelar) break;
            encender(m, t); if (cancelar) return;
            estado = "midiendo"; mensaje = "Probando con " + t + " núcleos…";
            JSONObject q = new JSONObject().put("prompt", "def fibonacci(n):").put("n_predict", 32).put("ignore_eos", true).put("temperature", 0).put("cache_prompt", false);
            double v = new JSONObject(http("POST", "/completion", q.toString(), 180_000)).getJSONObject("timings").getDouble("predicted_per_second");
            res.append(t).append(" núcleos: ").append(String.format(Locale.US, "%.1f", v)).append(" · ");
            if (v > max * 1.03) { max = v; mejor = t; }
        }
        prefs(this).edit().putInt("hilos", mejor).putString("medida", res + "mejor: " + mejor).apply();
        encender(m, mejor);
    }

    static HttpURLConnection conexion(String metodo, String ruta, String cuerpo, int espera) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL("http://127.0.0.1:" + puerto + ruta).openConnection(java.net.Proxy.NO_PROXY);
        c.setRequestMethod(metodo); c.setConnectTimeout(2000); c.setReadTimeout(espera); c.setRequestProperty("Authorization", "Bearer " + CLAVE);
        if (cuerpo != null) { c.setDoOutput(true); c.setRequestProperty("Content-Type", "application/json"); try (OutputStream o = c.getOutputStream()) { o.write(cuerpo.getBytes(StandardCharsets.UTF_8)); } }
        return c;
    }
    static String leer(InputStream in) throws IOException {
        if (in == null) return ""; ByteArrayOutputStream o = new ByteArrayOutputStream(); byte[] b = new byte[8192]; int n;
        while ((n = in.read(b)) > 0) o.write(b, 0, n); return o.toString("UTF-8");
    }
    static String http(String metodo, String ruta, String cuerpo, int espera) throws IOException {
        HttpURLConnection c = conexion(metodo, ruta, cuerpo, espera);
        try { int cod = c.getResponseCode(); String r = leer(cod < 400 ? c.getInputStream() : c.getErrorStream()); if (cod >= 400) throw new IOException("HTTP " + cod + " " + r); return r; } finally { c.disconnect(); }
    }

    static String resumen(Context c) {
        try {
            JSONArray l = new JSONArray(); String rec = Modelo.recomendado(c).id;
            for (Modelo m : Modelo.TODOS) l.put(new JSONObject().put("id", m.id).put("nombre", m.nombre).put("nota", m.nota).put("bytes", m.bytes).put("listo", m.listo(c))
                .put("parte", m.parcial(c).length()).put("recomendado", m.id.equals(rec)).put("cabe", Modelo.ramGb(c) >= m.ramMin).put("piensa", m.piensa).put("charla", m.charla));
            return new JSONObject().put("estado", estado).put("mensaje", mensaje).put("hecho", hecho).put("total", total).put("activo", modeloActivo)
                .put("elegido", prefs(c).getString("modelo", "")).put("modelos", l).put("ram", Modelo.ramGb(c)).put("hilos", hilos(c)).put("medida", prefs(c).getString("medida", ""))
                .put("ligero", ligero(c)).put("contexto", contexto(c)).put("act", Actualizar.resumen(c)).toString();
        } catch (Exception e) { return "{}"; }
    }
}
