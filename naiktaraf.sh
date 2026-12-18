#!/bin/bash
# =====================================================================
#  Naik taraf AnuarJohari_TestLAB ke versi terkini dari GitHub.
#  Jalankan dalam folder pemasangan (yang mengandungi docker-compose.yml):
#    curl -fsSL https://raw.githubusercontent.com/anuarjohari1977/claude/testlab-portal/naiktaraf.sh | bash
#  Dikekalkan: .env, secrets/, workspace/, data pangkalan data & sejarah ujian (volume Docker).
# =====================================================================
set -euo pipefail

DIR="${TESTLAB_DIR:-$PWD}"
BRANCH="${TESTLAB_BRANCH:-testlab-portal}"
URL="https://github.com/anuarjohari1977/claude/archive/refs/heads/${BRANCH}.tar.gz"

cd "$DIR"
if [ ! -f docker-compose.yml ] || [ ! -d portal ]; then
  echo "✘ Folder ini bukan pemasangan TestLAB: $DIR"
  echo "  Pergi ke folder yang mengandungi docker-compose.yml dahulu, atau tetapkan TESTLAB_DIR=/laluan/folder"
  exit 1
fi
for c in curl tar docker; do command -v "$c" >/dev/null || { echo "✘ Perlukan '$c'"; exit 1; }; done

TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT

echo "» Memuat turun versi terkini ($BRANCH)…"
curl -fsSL "$URL" | tar xz -C "$TMP"
SRC="$(find "$TMP" -mindepth 1 -maxdepth 1 -type d | head -1)"
[ -f "$SRC/docker-compose.yml" ] || { echo "✘ Muat turun tidak lengkap"; exit 1; }

BK="backup-$(date +%Y%m%d-%H%M%S)"
echo "» Sandaran kod lama → $BK/"
mkdir -p "$BK"
tar czf "$BK/kod-lama.tgz" --exclude=./workspace --exclude='./backup-*' --exclude=./secrets . 2>/dev/null || true
[ -f .env ] && cp -a .env "$BK/.env"

echo "» Mengemas kini kod (mengekalkan .env, secrets/, workspace/)…"
( cd "$SRC" && tar cf - --exclude=./.env --exclude=./secrets --exclude=./workspace --exclude=./.git . ) | tar xf -
mkdir -p workspace secrets
chmod +x pasang.sh naiktaraf.sh 2>/dev/null || true

if [ ! -f .env ]; then
  echo "✘ Fail .env tiada. Salin .env.example ke .env dan isi nilai, kemudian jalankan semula."
  exit 1
fi
# Tambah pembolehubah baharu (jika belum ada) tanpa mengubah nilai sedia ada
add_var() { grep -q "^$1=" .env || printf '%s=%s\n' "$1" "$2" >> .env; }
if ! grep -q '^STORAGE=' .env; then
  printf '\n# ---- Storan Box (ditambah oleh naiktaraf.sh) — tetapkan dari portal/app: Tetapan Box ----\n' >> .env
fi
add_var STORAGE ""
add_var BOX_SHARE_URL ""
add_var BOX_PASSWORD ""

echo "» Membina & memulakan semula perkhidmatan…"
docker compose up -d --build

PORT="$(grep -E '^PORTAL_PORT=' .env | cut -d= -f2)"; PORT="${PORT:-8080}"
echo
echo "✔ AnuarJohari_TestLAB telah dinaik taraf."
echo "  Seterusnya: buka portal › Tetapan & Panduan › Tetapan Box (atau app Android › menu ⋮ › Tetapan Box)"
echo "  dan tampal pautan kongsi Box. Kemudian tekan ⇄ Pindah Google Drive → Box."
echo "  Kod lama disimpan dalam $BK/ (padam jika tidak perlu)."
echo "  Portal setempat: http://localhost:${PORT}"
