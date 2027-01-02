#!/bin/sh
# Diagnosis 502 Bad Gateway: hantar keseluruhan output ini kepada Claude.
cd "$(dirname "$0")"
echo "== Container =="; docker ps -a --format 'table {{.Names}}\t{{.Status}}\t{{.Ports}}\t{{.Networks}}' | grep -Ei 'isd|nginx|NAMES'
echo; echo "== Log app (60 baris terakhir) =="; docker logs --tail=60 anuar-isd-web 2>&1
echo; echo "== Port 8085 dari hos =="; curl -s --max-time 5 http://127.0.0.1:8085/health || echo "TIADA JAWAPAN"
echo; echo "== Konfigurasi nginx untuk isd =="
for c in $(docker ps --format '{{.Names}}' | grep -i nginx); do echo "[container $c]"; docker exec "$c" sh -c "grep -rn -A12 'isd.fhsbatwork' /etc/nginx 2>/dev/null | grep -Ei 'server_name|proxy_pass|listen'"; done
grep -rn -A12 'isd.fhsbatwork' /etc/nginx 2>/dev/null | grep -Ei 'server_name|proxy_pass|listen'
echo; echo "== Rangkaian Docker =="; docker network ls
