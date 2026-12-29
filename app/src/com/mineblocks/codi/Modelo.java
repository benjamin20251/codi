package com.mineblocks.codi;

import android.app.ActivityManager;
import android.content.Context;
import java.io.File;

/** Modelos que se pueden bajar. La dirección apunta a una versión fija y se comprueba su huella SHA-256. */
final class Modelo {
    final String id, nombre, nota, url, sha;
    final long bytes;
    final double ramMin;          // GB que dice tener el teléfono para ir cómodo
    final boolean piensa;         // admite el modo «Pensar»
    final boolean charla;         // para hablar rápido; los demás son para programar

    Modelo(String id, String nombre, String nota, String url, long bytes, String sha, double ramMin, boolean piensa, boolean charla) {
        this.id = id; this.nombre = nombre; this.nota = nota; this.url = url; this.bytes = bytes; this.sha = sha; this.ramMin = ramMin; this.piensa = piensa; this.charla = charla;
    }

    static final Modelo[] TODOS = {
        // de más listo a más ligero; se recomienda el primero que cabe
        new Modelo("qwen35-4b", "Qwen 3.5 · 4B", "El más listo. Para teléfonos de 6 GB o más. Responde más despacio.",
            "https://huggingface.co/unsloth/Qwen3.5-4B-GGUF/resolve/e87f176479d0855a907a41277aca2f8ee7a09523/Qwen3.5-4B-Q4_K_M.gguf",
            2740937888L, "00fe7986ff5f6b463e62455821146049db6f9313603938a70800d1fb69ef11a4", 5.0, true, false),
        new Modelo("coder-1b", "Qwen 2.5 Coder · 1.5B", "Ligero y rápido, hecho para código. Para teléfonos de 4 GB. Se equivoca más con lo difícil.",
            "https://huggingface.co/Qwen/Qwen2.5-Coder-1.5B-Instruct-GGUF/resolve/f86cb2c1fa58255f8052cc32aeede1b7482d4361/qwen2.5-coder-1.5b-instruct-q4_k_m.gguf",
            1117320768L, "cc324af070c2ecbfd324a30884d2f951a7ff756aba85cb811a6ec436933bb046", 0, false, false),
        // para hablar rápido; el primero sale en la pantalla de bienvenida
        new Modelo("charla-1b", "LFM 2.5 · 1.2B", "El más rápido. Respuestas cortas y claras para charlar, ideas y traducciones. Va en cualquier teléfono.",
            "https://huggingface.co/LiquidAI/LFM2.5-1.2B-Instruct-GGUF/resolve/8ed288026e23958ad9dfa92d53ed773a8eee7125/LFM2.5-1.2B-Instruct-Q4_K_M.gguf",
            730895168L, "b1b3de114215d9507409a662a501a631095a479a419584e8a2ded6304b19b4f5", 0, false, true),
        new Modelo("charla-2b", "LFM 3 · 1.7B", "Conversa más natural, algo más despacio. A veces se equivoca en datos.",
            "https://huggingface.co/LiquidAI/LFM3-1.7B-GGUF/resolve/cd0c74c575b5c416f3011b5b4c298077f26ca8c2/LFM3-1.7B-Q4_K_M.gguf",
            1099627808L, "3793e1e6e2266919d6e015287221b41100175a98eddaba92e111aed3b05c93c4", 3.0, false, true),
    };

    static Modelo buscar(String id) { for (Modelo m : TODOS) if (m.id.equals(id)) return m; return null; }

    static double ramGb(Context c) {
        ActivityManager.MemoryInfo i = new ActivityManager.MemoryInfo();
        ((ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE)).getMemoryInfo(i);
        return i.totalMem / 1073741824.0;      // un teléfono «de 6 GB» dice unos 5,5
    }

    static Modelo recomendado(Context c) {
        double ram = ramGb(c);
        Modelo ultimo = TODOS[0];
        for (Modelo m : TODOS) if (!m.charla) { if (ram >= m.ramMin) return m; ultimo = m; }
        return ultimo;
    }

    File archivo(Context c) { return new File(carpeta(c), id + ".gguf"); }
    File parcial(Context c) { return new File(carpeta(c), id + ".parte"); }
    boolean listo(Context c) { return archivo(c).length() == bytes; }
    static File carpeta(Context c) { File f = new File(c.getFilesDir(), "modelos"); f.mkdirs(); return f; }
}
