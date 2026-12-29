"""Web para bajar Codi, la IA de código que funciona dentro del teléfono.

    python web.py            abre la página en este PC con un código QR
    python web.py --puerto 9000 --sin-abrir

El teléfono tiene que estar en la misma wifi. La web solo entrega la página y el APK:
no muestra ningún otro archivo del PC. Se cierra con Ctrl+C o cerrando la ventana.
"""
import argparse
import hashlib
import io
import socket
import sys
import webbrowser
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

AQUI = Path(__file__).resolve().parent
sys.path.insert(0, str(AQUI / "libs"))
import segno  # noqa: E402  (códigos QR, incluido en libs/)

APK = AQUI / "codi.apk"
GITHUB = "https://github.com/benjamin20251/codi/releases/latest"

PAGINA = """<!DOCTYPE html><html lang="es"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>Codi · IA en tu teléfono</title><link rel="icon" href="/icono.png"><style>
*{box-sizing:border-box}body{margin:0;background:#0e1116;color:#e8edf4;font:17px/1.55 system-ui,"Segoe UI",Roboto,sans-serif}
main{max-width:920px;margin:auto;padding:44px 22px 60px}.arr{display:flex;gap:44px;align-items:center;justify-content:space-between}
img.ic{width:76px;height:76px;display:block;margin-bottom:18px}h1{font-size:clamp(30px,6vw,46px);line-height:1.12;margin:0 0 14px;letter-spacing:-.5px}
.arr p{color:#a9b5c5;margin:0 0 24px;max-width:480px}a.b{display:inline-block;background:#5ee0a0;color:#06251a;font-weight:650;font-size:19px;text-decoration:none;border-radius:16px;padding:15px 30px}
a.b:hover{background:#7debb4}small{display:block;color:#8793a5;margin-top:12px;font-size:14px}.qr{background:#fff;border-radius:22px;padding:16px;text-align:center;color:#26303d;flex:none;font-size:14px}.qr svg{display:block;width:210px;height:210px;margin-bottom:6px}
h2{font-size:23px;margin:52px 0 12px}ol,ul{margin:0;padding-left:24px}li{margin-bottom:9px}table{width:100%;border-collapse:collapse}td,th{text-align:left;padding:11px 14px 11px 0;border-bottom:1px solid #2a3240;vertical-align:top}th{color:#8793a5;font-weight:500;font-size:14px}
code{font-size:12.5px;color:#8793a5;overflow-wrap:anywhere}@media(max-width:720px){.qr{display:none}main{padding-top:28px}a.b{display:block;text-align:center}}
</style></head><body><main>
<div class="arr"><div><img class="ic" src="/icono.png" alt=""><h1>Una IA dentro de tu teléfono</h1>
<p>Codi programa, explica código y charla contigo. Funciona sin internet, gratis, y lo que escribes no sale del teléfono.</p>
<a class="b" href="/codi.apk" download="codi.apk">Descargar la app</a><small>Android 9 o más nuevo · __MB__ MB · __VER__</small></div>
<div class="qr">__QR__Escanéalo con el teléfono<br><b>__URL__</b></div></div>
<h2>Cómo se instala</h2><ol>
<li>Descarga la app desde el teléfono y toca el archivo <b>codi.apk</b>.</li>
<li>Android avisa porque no viene de Play Store. Toca <b>Ajustes</b>, permite instalar desde tu navegador y vuelve atrás.</li>
<li>Abre Codi y toca <b>Descargar</b> en la IA que quieras: una para programar o una para hablar rápido. Hazlo con wifi.</li>
<li>Cuando termine, ya puedes poner el modo avión y usarla.</li></ol><p style="color:#a9b5c5">Sin este PC también se puede bajar desde <a style="color:#5ee0a0" href="__GH__">GitHub</a>.</p>
<h2>Qué IA elegir</h2><table><tr><th>Para</th><th>Modelo</th><th>Descarga</th></tr>__FILAS__</table>
<h2>Qué esperar</h2><ul><li>Es una IA pequeña. Va bien con funciones, programas cortos, páginas web sencillas y explicaciones; en proyectos grandes se equivoca.</li>
<li>La primera respuesta tarda más, y el teléfono se calienta si la usas mucho rato.</li><li>Si Android la cierra, cierra otras apps: necesita casi toda la memoria libre.</li></ul>
<h2>Comprobar el archivo</h2><p style="margin:0;color:#a9b5c5">SHA-256 del APK:<br><code>__SHA__</code></p>
</main></body></html>"""

FILAS = [("Programar, con 6 GB o más", "Qwen 3.5 · 4B, el más listo", "2,7 GB"), ("Programar, con 4 GB", "Qwen 2.5 Coder · 1.5B, ligero", "1,1 GB"),
         ("Hablar rápido", "LFM 2.5 · 1.2B, el más rápido", "0,7 GB"), ("Hablar con más naturalidad", "LFM 3 · 1.7B", "1,1 GB")]


def mi_ip() -> str:
    """Dirección de este PC en la wifi (no envía nada: solo pregunta al sistema qué salida usaría)."""
    with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as s:
        try:
            s.connect(("192.168.1.1", 9))
            return s.getsockname()[0]
        except OSError:
            return "127.0.0.1"


def pagina(url: str) -> bytes:
    datos = APK.read_bytes()
    qr = io.BytesIO()
    segno.make(url, error="m").save(qr, kind="svg", xmldecl=False, svgns=True, border=0, omitsize=True)
    filas = "".join(f"<tr><td>{a}</td><td>{b}</td><td>{c}</td></tr>" for a, b, c in FILAS)
    cambios = {"__MB__": f"{len(datos) / 1e6:.0f}", "__SHA__": hashlib.sha256(datos).hexdigest(), "__QR__": qr.getvalue().decode(),
               "__URL__": url, "__FILAS__": filas, "__GH__": GITHUB, "__VER__": "solo ARM de 64 bits"}
    t = PAGINA
    for k, v in cambios.items():
        t = t.replace(k, v)
    return t.encode("utf-8")


class Web(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"
    server_version, sys_version = "Codi", ""
    url = ""

    def do_HEAD(self):
        self.responder(False)

    def do_GET(self):
        self.responder(True)

    def responder(self, cuerpo: bool):
        ruta = self.path.split("?")[0]
        if ruta == "/":
            return self.enviar(pagina(self.url), "text/html; charset=utf-8", cuerpo)
        if ruta == "/icono.png":
            return self.enviar((AQUI / "icono.png").read_bytes(), "image/png", cuerpo)
        if ruta == "/codi.apk":
            return self.enviar(APK.read_bytes(), "application/vnd.android.package-archive", cuerpo, "codi.apk")
        self.enviar("No existe esa página.".encode(), "text/plain; charset=utf-8", cuerpo, codigo=404)

    def enviar(self, datos: bytes, tipo: str, cuerpo: bool, nombre: str = "", codigo: int = 200):
        total, desde, hasta = len(datos), 0, len(datos) - 1
        rango = self.headers.get("Range", "")
        if nombre and rango.startswith("bytes=") and "," not in rango:      # el navegador reanuda una descarga cortada
            a, _, b = rango[6:].partition("-")
            try:
                desde, hasta = (int(a), int(b) if b else total - 1) if a else (max(0, total - int(b)), total - 1)
                hasta = min(hasta, total - 1)
                codigo = 206
            except ValueError:
                desde, hasta = 0, total - 1
            if desde > hasta or desde < 0:
                self.send_response(416)
                self.send_header("Content-Range", f"bytes */{total}")
                self.send_header("Content-Length", "0")
                return self.end_headers()
        self.send_response(codigo)
        self.send_header("Content-Type", tipo)
        self.send_header("Content-Length", str(hasta - desde + 1))
        self.send_header("Cache-Control", "no-cache")
        self.send_header("X-Content-Type-Options", "nosniff")
        if nombre:
            self.send_header("Accept-Ranges", "bytes")
            self.send_header("Content-Disposition", f'attachment; filename="{nombre}"')
        if codigo == 206:
            self.send_header("Content-Range", f"bytes {desde}-{hasta}/{total}")
        self.end_headers()
        if cuerpo:
            try:
                self.wfile.write(datos[desde:hasta + 1])
            except (ConnectionError, TimeoutError):
                pass
            if nombre and codigo == 200:
                print(f"  {self.client_address[0]} descargó la app", flush=True)

    def log_message(self, *a):
        pass


def main() -> None:
    p = argparse.ArgumentParser(description="Web para descargar Codi en el teléfono")
    p.add_argument("--puerto", type=int, default=8090)
    p.add_argument("--sin-abrir", action="store_true", help="no abrir el navegador")
    o = p.parse_args()
    if not APK.exists():
        sys.exit(f"Falta codi.apk. Bájalo de {GITHUB} y ponlo en esta carpeta, o fabrícalo con app/construir.sh")
    Web.url = f"http://{mi_ip()}:{o.puerto}"
    try:
        servidor = ThreadingHTTPServer(("0.0.0.0", o.puerto), Web)
    except OSError:
        sys.exit(f"El puerto {o.puerto} está ocupado. ¿Ya está abierta esta web? Prueba: python web.py --puerto {o.puerto + 1}")
    print(f"\n  Codi está en  {Web.url}\n\n  Ábrelo en el teléfono (misma wifi) o escanea el QR de la página.\n  Para cerrar la web: Ctrl+C o cierra esta ventana.\n", flush=True)
    if not o.sin_abrir:
        webbrowser.open(f"http://127.0.0.1:{o.puerto}")
    try:
        servidor.serve_forever()
    except KeyboardInterrupt:
        pass


if __name__ == "__main__":
    main()
