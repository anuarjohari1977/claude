#!/bin/bash
# Pemasangan pantas AnuarJohari_TestLAB (Ubuntu). Jalankan: bash pasang.sh
set -e
cd "$(dirname "$0")"
if ! command -v docker >/dev/null; then
  echo "» Memasang Docker…"; curl -fsSL https://get.docker.com | sh
fi
if [ ! -f .env ]; then
  cp .env.example .env
  rnd() { openssl rand -hex "${1:-16}"; }
  sed -i "s/^PORTAL_PASSWORD=.*/PORTAL_PASSWORD=$(rnd 8)/; s/^SECRET_KEY=.*/SECRET_KEY=$(rnd 32)/; s/^RUNNER_TOKEN=.*/RUNNER_TOKEN=$(rnd 24)/" .env
  sed -i "s/^MYSQL_ROOT_PASSWORD=.*/MYSQL_ROOT_PASSWORD=$(rnd 12)/; s/^MYSQL_PASSWORD=.*/MYSQL_PASSWORD=$(rnd 12)/; s/^PGPASSWORD=.*/PGPASSWORD=$(rnd 12)/" .env
  echo "» .env dicipta dengan kata laluan rawak."
fi
mkdir -p workspace secrets
docker compose up -d --build
echo
echo "✔ AnuarJohari_TestLAB berjalan:  http://$(hostname -I | awk '{print $1}'):$(grep ^PORTAL_PORT .env | cut -d= -f2)"
echo "  Pengguna: $(grep ^PORTAL_USER .env | cut -d= -f2)   Kata laluan: $(grep ^PORTAL_PASSWORD .env | cut -d= -f2)"
[ -f secrets/service-account.json ] || echo "  ⚠ Letak kunci Google Drive di secrets/service-account.json (lihat README §3)"
