#!/usr/bin/env bash
# Snapshot reproducible del árbol 1.1.1 (B11): lista de archivos + SHA-256
# de todo el código propio (sin builds, sin .git, sin EU-work de 192 MB),
# más el estado (HEAD + diff --stat) de cada submódulo. No es un commit:
# el árbol superior no es un repo git; este manifiesto es el baseline para
# la próxima comparación.
set -euo pipefail
PROJ=~/workspace/sssv-recompilado-apk
OUT=$PROJ/work/snapshot_1.1.1_MANIFEST.txt
{
echo "# Snapshot SSSV arm64 1.1.1 — $(date -u +%Y-%m-%dT%H:%M:%SZ)"
echo "# versionCode 14 / versionName 1.1.1, paquete com.cristhiantey.sssvrecompiled"
echo "# Generado por work/make_snapshot_1.1.1.sh (find + sha256sum)."
echo "# Alcance: código propio + scripts + informes. Excluidos: work/build/,"
echo "# work/tmp/, work/rea-eu-100/, upstream/.git y .git de submódulos,"
echo "# upstream/lib/ (submódulos: solo su HEAD + diff --stat, abajo)."
echo ""
echo "## Submódulos (upstream/.git + lib/*)"
for d in upstream upstream/lib/rt64 upstream/lib/N64ModernRuntime upstream/lib/RecompFrontend; do
  echo "### $d"
  git -C "$PROJ/$d" rev-parse HEAD 2>&1 | sed 's/^/HEAD: /'
  git -C "$PROJ/$d" status --short 2>&1 | head -n 40 | sed 's/^/  /'
  git -C "$PROJ/$d" diff --stat 2>&1 | tail -n 5 | sed 's/^/  /'
  echo ""
done
echo "## Archivos (sha256sum, ruta relativa al proyecto)"
} > "$OUT"
cd "$PROJ"
{ find upstream/src upstream/include upstream/*.toml upstream/*.md android-port/app android-port/host work -type f \
  -not -path "work/build/*" -not -path "work/tmp/*" -not -path "work/rea-eu-100/*" \
  -not -name "*.log" -not -name "*.apk"
  find . -maxdepth 1 -name "*.md" -type f
} | LC_ALL=C sort -u | xargs sha256sum >> "$OUT"
wc -l "$OUT"
echo "SNAPSHOT_OK $OUT"
