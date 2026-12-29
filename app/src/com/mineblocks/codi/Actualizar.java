package com.mineblocks.codi;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.*;
import org.json.JSONObject;

/** Mira en GitHub si hay una versión más nueva, la baja, la comprueba y la instala. Los modelos y las conversaciones se conservan. */
public class Actualizar extends BroadcastReceiver {
    static final String REPO = "https://github.com/benjamin20251/codi/releases/";
    static volatile String fase = "", mensaje = "", nombre = "", novedades = "";     // fase: "" · hay · bajando · permiso · instalando · error
    static volatile long hecho, total;
    private static volatile int sesion = -1;
    private static volatile String sha = "";
    private static volatile long mirado;
    private static volatile boolean ocupado;

    static PackageInfo mia(Context c) { try { return c.getPackageManager().getPackageInfo(c.getPackageName(), 0); } catch (PackageManager.NameNotFoundException e) { throw new IllegalStateException(e); } }
    private static File archivo(Context c) { return new File(c.getCacheDir(), "nueva.apk"); }

    /** Pregunta por la última versión. Sin internet no pasa nada: la app sigue funcionando. */
    static void mirar(Context ctx, boolean ya) {
        final Context c = ctx.getApplicationContext();
        if (ocupado || !fase.isEmpty() && !fase.equals("error") || !ya && System.currentTimeMillis() - mirado < 1800_000) return;
        ocupado = true;
        new Thread(() -> {
            try {
                HttpURLConnection x = abrir(REPO + "latest/download/version.json");
                JSONObject j; try { j = new JSONObject(Motor.leer(x.getInputStream())); } finally { x.disconnect(); }
                mirado = System.currentTimeMillis();
                if (j.getInt("codigo") > mia(c).getLongVersionCode()) {
                    nombre = j.getString("version"); novedades = j.optString("novedades"); sha = j.getString("sha256"); total = j.getLong("bytes"); hecho = 0;
                    if (!nombre.matches("[0-9.]+") || total <= 0 || total > 300_000_000L) throw new IOException("datos raros");
                    fase = "hay";
                } else { fase = ""; archivo(c).delete(); if (ya) mensaje = "Ya tienes la última versión."; }
            } catch (Exception e) { if (ya) mensaje = "No pude mirar: revisa tu conexión a internet."; }
            finally { ocupado = false; }
        }, "codi-version").start();
    }

    private static HttpURLConnection abrir(String u) throws IOException {
        HttpURLConnection x = (HttpURLConnection) new URL(u).openConnection();
        x.setConnectTimeout(8000); x.setReadTimeout(20000); x.setUseCaches(false); x.setRequestProperty("User-Agent", "Codi-Android");
        int cod = x.getResponseCode(); if (cod != 200) { x.disconnect(); throw new IOException("HTTP " + cod); } return x;
    }

    static void instalar(Context ctx) {
        final Context c = ctx.getApplicationContext();
        if (ocupado || nombre.isEmpty()) return;
        ocupado = true;
        new Thread(() -> {
            try {
                File f = archivo(c);
                if (!f.exists() || !huella(f).equals(sha)) { fase = "bajando"; hecho = 0; bajar(f); }
                revisar(c, f);
                if (!c.getPackageManager().canRequestPackageInstalls()) { fase = "permiso"; return; }
                fase = "instalando"; entregar(c, f);
            } catch (Exception e) { archivo(c).delete(); mal(e instanceof SecurityException ? e.getMessage() : "No se pudo descargar. Revisa tu conexión y vuelve a intentarlo."); }
            finally { ocupado = false; }
        }, "codi-actualizar").start();
    }
    private static void mal(String t) { mensaje = t; fase = "error"; }

    /** Pantalla de Android donde se permite que Codi instale su propia actualización. */
    static Intent permiso(Context c) { return new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + c.getPackageName())); }

    private static void bajar(File f) throws Exception {
        HttpURLConnection x = abrir(REPO + "download/v" + nombre + "/codi.apk");
        try (InputStream in = x.getInputStream(); FileOutputStream out = new FileOutputStream(f)) {
            byte[] b = new byte[1 << 16]; int n; while ((n = in.read(b)) > 0) { out.write(b, 0, n); hecho += n; if (hecho > total) break; }
        } finally { x.disconnect(); }
        if (f.length() != total || !huella(f).equals(sha)) throw new IOException("incompleto");
    }
    private static String huella(File f) throws Exception {
        MessageDigest d = MessageDigest.getInstance("SHA-256"); try (InputStream in = new FileInputStream(f)) { byte[] b = new byte[1 << 16]; int n; while ((n = in.read(b)) > 0) d.update(b, 0, n); }
        StringBuilder s = new StringBuilder(); for (byte x : d.digest()) s.append(String.format("%02x", x)); return s.toString();
    }
    /** Tiene que ser Codi, más nueva y firmada con la misma firma. Android lo vuelve a comprobar al instalar. */
    private static void revisar(Context c, File f) throws Exception {
        PackageManager p = c.getPackageManager(); int q = PackageManager.GET_SIGNING_CERTIFICATES;
        PackageInfo n = p.getPackageArchiveInfo(f.getPath(), q), yo = p.getPackageInfo(c.getPackageName(), q);
        if (n == null || n.signingInfo == null || !n.packageName.equals(yo.packageName) || n.getLongVersionCode() <= yo.getLongVersionCode()
            || !firmas(n).equals(firmas(yo))) throw new SecurityException("La actualización no es de Codi y no se instaló.");
    }
    private static Set<Signature> firmas(PackageInfo i) { return new HashSet<>(Arrays.asList(i.signingInfo.getApkContentsSigners())); }

    private static void entregar(Context c, File f) throws IOException {
        PackageInstaller pi = c.getPackageManager().getPackageInstaller();
        for (PackageInstaller.SessionInfo s : pi.getMySessions()) try { pi.abandonSession(s.getSessionId()); } catch (RuntimeException e) { /* ya no estaba */ }
        PackageInstaller.SessionParams sp = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        sp.setAppPackageName(c.getPackageName()); sp.setSize(f.length());
        int id = pi.createSession(sp); sesion = id;
        try (PackageInstaller.Session s = pi.openSession(id)) {
            try (OutputStream o = s.openWrite("codi", 0, f.length()); InputStream in = new FileInputStream(f)) { byte[] b = new byte[1 << 16]; int n; while ((n = in.read(b)) > 0) o.write(b, 0, n); s.fsync(o); }
            int m = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
            s.commit(PendingIntent.getBroadcast(c, 7, new Intent(c, Actualizar.class).setPackage(c.getPackageName()), m).getIntentSender());
        }
    }

    /** Android contesta aquí: primero pide que la persona confirme; después dice cómo fue. */
    @Override public void onReceive(Context c, Intent i) {
        int id = i.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1); if (sesion >= 0 && id != sesion) return;     // aviso de un intento anterior
        int r = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        if (r == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent q = i.getParcelableExtra(Intent.EXTRA_INTENT);
            if (q != null) c.startActivity(q.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } else if (r != PackageInstaller.STATUS_SUCCESS)
            mal(r == PackageInstaller.STATUS_FAILURE_ABORTED ? "Cancelaste la instalación." : r == PackageInstaller.STATUS_FAILURE_STORAGE ? "Falta espacio en el teléfono." : "Android no pudo instalarla (" + r + ").");
    }

    static JSONObject resumen(Context c) throws org.json.JSONException {
        return new JSONObject().put("mia", mia(c).versionName).put("fase", fase).put("mensaje", mensaje).put("version", nombre).put("novedades", novedades).put("hecho", hecho).put("total", total);
    }
}
