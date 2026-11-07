#!/usr/bin/env bash
# Builds one runnable jar with the React app inside: backend/target/erp-backend-1.0.0.jar
set -e
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
(cd "$ROOT/frontend" && npm ci && npm run build)
rm -rf "$ROOT/backend/src/main/resources/static"
mkdir -p "$ROOT/backend/src/main/resources/static"
cp -r "$ROOT/frontend/dist/." "$ROOT/backend/src/main/resources/static/"
(cd "$ROOT/backend" && ./mvnw -q -DskipTests package)
echo "Built: backend/target/erp-backend-1.0.0.jar"
