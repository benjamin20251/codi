"""Prepara el motor (llama.cpp oficial para Android): lo baja, comprueba su huella y le quita los datos de depuración
y hace que cada biblioteca busque a las demás en su propia carpeta ($ORIGIN)."""
import hashlib, io, shutil, struct, subprocess, sys, tarfile, urllib.request
from pathlib import Path

AQUI = Path(__file__).resolve().parent
sys.path.insert(0, str(AQUI / "herramientas"))
try:
    import lief
except ImportError:                       # solo hace falta para fabricar la app
    subprocess.run([sys.executable, "-m", "pip", "install", "-q", "--target", str(AQUI / "herramientas"), "lief==1.0.0"], check=True)
    import lief

V = "b13792"
SHA = "18b2a88c56a07e60f04697478a1e1276194bbaf8d11e6c0248e5db6bf22212c2"
URL = f"https://github.com/ggml-org/llama.cpp/releases/download/{V}/llama-{V}-bin-android-arm64.tar.gz"
LIBS = ["libllama-server-impl.so", "libllama-common.so", "libllama.so", "libmtmd.so", "libggml.so", "libggml-base.so"]


def recortar(d: bytes) -> bytes:
    """Deja solo lo que Android carga en memoria, con una tabla de secciones válida."""
    sh, = struct.unpack_from("<Q", d, 0x28)
    n, si = struct.unpack_from("<HH", d, 0x3C)
    sec = [list(struct.unpack_from("<IIQQQQIIQQ", d, sh + 64 * i)) for i in range(n)]
    nom = lambda s: d[sec[si][4] + s[0]:d.index(b"\0", sec[si][4] + s[0])]
    quedan = [i for i, s in enumerate(sec) if i == 0 or s[2] & 2]
    nuevo = {v: k for k, v in enumerate(quedan)}
    ph, = struct.unpack_from("<Q", d, 0x20)
    pn, = struct.unpack_from("<H", d, 0x38)
    fin = max(struct.unpack_from("<Q", d, ph + 56 * i + 8)[0] + struct.unpack_from("<Q", d, ph + 56 * i + 32)[0] for i in range(pn))
    out = bytearray(d[:fin])
    textos, tabla = bytearray(b"\0"), []
    for i in quedan:
        s = sec[i][:]
        nombre = nom(s)
        s[0] = len(textos) if nombre else 0
        if nombre:
            textos += nombre + b"\0"
        s[6] = nuevo.get(s[6], 0)
        if s[2] & 0x40:
            s[7] = nuevo.get(s[7], 0)
        tabla.append(s)
    pos = len(textos)
    textos += b".shstrtab\0"
    tabla.append([pos, 3, 0, 0, len(out), len(textos), 0, 0, 1, 0])
    out += textos
    out += b"\0" * (-len(out) % 8)
    struct.pack_into("<Q", out, 0x28, len(out))
    struct.pack_into("<HH", out, 0x3C, len(tabla), len(tabla) - 1)
    for s in tabla:
        out += struct.pack("<IIQQQQIIQQ", *s)
    return bytes(out)


def main(destino: Path, local: str = "") -> None:
    datos = Path(local).read_bytes() if local else urllib.request.urlopen(URL, timeout=120).read()
    if hashlib.sha256(datos).hexdigest() != SHA:
        sys.exit("El motor descargado no coincide con el oficial.")
    shutil.rmtree(destino, ignore_errors=True)
    destino.mkdir(parents=True)
    with tarfile.open(fileobj=io.BytesIO(datos)) as t:
        for m in t.getmembers():
            n = m.name.rsplit("/", 1)[-1]
            if m.isfile() and (n in LIBS or n.startswith("libggml-cpu-") or n == "llama-server"):
                elf = lief.ELF.parse(list(recortar(t.extractfile(m).read())))
                elf.add(lief.ELF.DynamicEntryRunPath("$ORIGIN"))
                elf.write(str(destino / ("libmotor.so" if n == "llama-server" else n)))
    total = sum(f.stat().st_size for f in destino.iterdir())
    print(f"motor {V}: {len(list(destino.iterdir()))} archivos, {total / 1e6:.1f} MB")


if __name__ == "__main__":
    main(Path(sys.argv[1]), sys.argv[2] if len(sys.argv) > 2 else "")
