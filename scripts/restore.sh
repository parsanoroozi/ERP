#!/usr/bin/env bash
# Restores a backup. Usage: scripts/restore.sh <file.dump> <database> [--replace] [--uploads <uploads.tar.gz> <folder>]
# Without --replace the database must not exist yet. With --replace, stop the ERP server first: the backup goes into a new
# database, and only once that has fully succeeded is the current one renamed to <database>_before_<time>, never dropped.
set -eu
DUMP="${1:?backup file is required}"
TARGET="${2:?database name is required}"
shift 2
REPLACE=no
UPLOAD_FILE=""
UPLOAD_DIR=""
while [ $# -gt 0 ]; do
  case "$1" in
    --replace) REPLACE=yes; shift ;;
    --uploads) UPLOAD_FILE="${2:?uploads backup is required}"; UPLOAD_DIR="${3:?uploads folder is required}"; shift 3 ;;
    *) echo "Unknown option: $1" >&2; exit 1 ;;
  esac
done
. "$(dirname "$0")/pg-env.sh"

case "$TARGET" in
  *[!a-z0-9_]*) echo "Database name may only contain lowercase letters, digits and _" >&2; exit 1 ;;
esac
[ -f "$DUMP" ] || { echo "No such backup: $DUMP" >&2; exit 1; }
pg_restore --list "$DUMP" >/dev/null

sql() { psql -X -q -v ON_ERROR_STOP=1 -d postgres -tAc "$1"; }
exists() { [ -n "$(sql "SELECT 1 FROM pg_database WHERE datname = '$1'")" ]; }

if exists "$TARGET" && [ "$REPLACE" = no ]; then
  echo "Database $TARGET already exists. Add --replace to swap it for this backup." >&2
  exit 1
fi

STAMP="$(date +%Y%m%d_%H%M%S)"
WORK="${TARGET}_restoring_$STAMP"
sql "CREATE DATABASE $WORK"
if ! pg_restore --no-owner --exit-on-error -d "$WORK" "$DUMP"; then
  sql "DROP DATABASE $WORK"
  echo "Restore failed; nothing was changed." >&2
  exit 1
fi

if exists "$TARGET"; then
  # Fails while the server is still connected, which leaves the current database in place.
  if ! sql "ALTER DATABASE $TARGET RENAME TO ${TARGET}_before_$STAMP"; then
    sql "DROP DATABASE $WORK"
    echo "Could not replace $TARGET; stop the ERP server and try again. Nothing was changed." >&2
    exit 1
  fi
  echo "Previous database kept as ${TARGET}_before_$STAMP"
fi
sql "ALTER DATABASE $WORK RENAME TO $TARGET"

if [ -n "$UPLOAD_FILE" ]; then
  mkdir -p "$UPLOAD_DIR"
  ABS_FILE="$(cd "$(dirname "$UPLOAD_FILE")" && pwd)/$(basename "$UPLOAD_FILE")"
  (cd "$UPLOAD_DIR" && tar -xzf - < "$ABS_FILE")
fi
echo "Restored $DUMP into $TARGET"
