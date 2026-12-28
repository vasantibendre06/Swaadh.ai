#!/bin/sh
# Builds everything and starts Swaadh on http://localhost:8090
set -e
cd "$(dirname "$0")"
for tool in java mvn npm; do
  command -v $tool >/dev/null || { echo "Please install $tool first. See README.md."; exit 1; }
done
[ -d node_modules ] && [ node_modules -nt package-lock.json ] || { npm ci --no-fund --no-audit && touch node_modules; }
npm run build --silent
mvn -q -f backend/pom.xml package -DskipTests
echo "Starting Swaadh. Staff app: http://localhost:${PORT:-8090}/staff"
exec java -jar backend/target/swaadh.jar
