#!/bin/sh
# Kemas kini ANUAR ISD web: bina image dahulu (portal lama masih jalan), kemudian tukar container.
cd "$(dirname "$0")"
echo "== Bina image baharu (portal lama masih berjalan) =="
docker compose build --no-cache || { echo "BINA GAGAL - portal lama dibiarkan berjalan."; exit 1; }
echo "== Tukar container =="
docker compose up -d --force-recreate --remove-orphans
for i in 1 2 3 4 5 6 7 8 9 10; do
  sleep 3
  v=$(curl -s --max-time 3 http://127.0.0.1:8085/health) && [ -n "$v" ] && break
done
if [ -n "$v" ]; then echo "OK - versi berjalan: $v"; echo "Semakan Box:"; curl -s --max-time 30 http://127.0.0.1:8085/diag; echo
else echo "APP TIDAK MENJAWAB di port 8085. Log container:"; docker compose ps; docker compose logs --tail=60; fi
