#!/bin/bash
# Publica una versión nueva: los teléfonos que ya tienen Codi avisan solos la próxima vez que se abren con internet.
#   1) sube el número de app/VERSION   2) bash publicar.sh "• Qué cambió"
set -e; cd "$(dirname "$0")"; export PYTHONIOENCODING=utf-8
GH="$(command -v gh || ls "$LOCALAPPDATA"/Microsoft/WinGet/Packages/GitHub.cli_*/bin/gh.exe | head -1)"
N="$(tr -dc 0-9 < app/VERSION)"; V="1.$N"; [ -n "$1" ] || { echo 'Falta decir qué cambió: bash publicar.sh "• …"'; exit 1; }
[ -z "$(git status --porcelain)" ] || { echo "Hay cambios sin guardar en git."; exit 1; }
bash app/construir.sh
python - "$N" "$V" "$1" <<'P'
import hashlib, json, sys
d = open("codi.apk", "rb").read()
json.dump({"codigo": int(sys.argv[1]), "version": sys.argv[2], "sha256": hashlib.sha256(d).hexdigest(), "bytes": len(d), "novedades": sys.argv[3]}, open("version.json", "w", encoding="utf-8"), ensure_ascii=False)
P
git push -u origin main
"$GH" release create "v$V" codi.apk version.json --title "Codi $V" --notes "$1" --latest
