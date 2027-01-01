#!/usr/bin/env bash
# Builds one runnable jar with the React app inside: backend/target/erp-backend-1.0.0.jar
# Pass "hr" to build the personnel-only front end: scripts/build.sh hr
set -e
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
(cd "$ROOT/frontend" && npm ci && npm run build -- ${1:+--mode "$1"})
rm -rf "$ROOT/backend/src/main/resources/static"
mkdir -p "$ROOT/backend/src/main/resources/static"
cp -r "$ROOT/frontend/dist/." "$ROOT/backend/src/main/resources/static/"
MVN=./mvnw
[ -x "$ROOT/backend/mvnw" ] || MVN=mvn   # no Maven wrapper in the repo: use the installed Maven
(cd "$ROOT/backend" && $MVN -q -DskipTests package)
echo "Built: backend/target/erp-backend-1.0.0.jar"
