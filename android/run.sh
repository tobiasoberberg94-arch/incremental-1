#!/data/data/com.termux/files/usr/bin/bash
# Startet den Server und startet ihn bei einem Absturz neu.
cd "$(dirname "$0")/.."
while true; do
  node server/index.js >> data/server.log 2>&1
  echo "$(date) – Server beendet, Neustart in 5 s" >> data/server.log
  sleep 5
done
