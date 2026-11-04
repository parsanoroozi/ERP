#!/usr/bin/env bash
# Daily database and uploads backup. The client has no backup of their own, so schedule this on the server (cron, or Task Scheduler on Windows).
# Usage: scripts/backup.sh /path/to/backups [days-to-keep]
# Reads PGHOST, PGPORT, PGUSER, PGPASSWORD, PGDATABASE and ERP_UPLOAD_DIR from the environment.
set -e
DEST="${1:?backup folder is required}"
KEEP="${2:-30}"
mkdir -p "$DEST"
STAMP="$(date +%Y%m%d-%H%M%S)"
pg_dump -Fc -f "$DEST/erp-$STAMP.dump" "${PGDATABASE:-erp}"
[ -d "${ERP_UPLOAD_DIR:-./uploads}" ] && tar -czf "$DEST/uploads-$STAMP.tar.gz" -C "${ERP_UPLOAD_DIR:-./uploads}" .
find "$DEST" -name 'erp-*.dump' -mtime "+$KEEP" -delete
find "$DEST" -name 'uploads-*.tar.gz' -mtime "+$KEEP" -delete
echo "Backup written to $DEST"
