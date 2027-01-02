#!/bin/sh
# Kemas kini ANUAR ISD web: bina semula tanpa cache dan semak versi yang sedang berjalan.
set -e
cd "$(dirname "$0")"
docker compose down
docker compose build --no-cache
docker compose up -d --force-recreate
sleep 4
echo "Versi berjalan:"; curl -s http://localhost:8085/health; echo
echo "Semakan Box:"; curl -s http://localhost:8085/diag; echo
