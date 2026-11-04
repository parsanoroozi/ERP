# Shared by backup.sh, restore.sh and restore-drill.sh: reads connection details from .env and finds the PostgreSQL tools.
# PG* variables already set in the environment win over .env.
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
if [ -f "$ROOT/.env" ]; then
  set -a
  # shellcheck disable=SC1091
  . "$ROOT/.env"
  set +a
fi

# jdbc:postgresql://host:port/db?options
JDBC="${ERP_DB_URL:-jdbc:postgresql://localhost:5544/erp}"
JDBC_REST="${JDBC#jdbc:postgresql://}"
JDBC_REST="${JDBC_REST%%\?*}"
JDBC_HOSTPORT="${JDBC_REST%%/*}"
export PGHOST="${PGHOST:-${JDBC_HOSTPORT%%:*}}"
case "$JDBC_HOSTPORT" in
  *:*) export PGPORT="${PGPORT:-${JDBC_HOSTPORT##*:}}" ;;
  *) export PGPORT="${PGPORT:-5432}" ;;
esac
export PGDATABASE="${PGDATABASE:-${JDBC_REST#*/}}"
export PGUSER="${PGUSER:-${ERP_DB_USER:-erp}}"
export PGPASSWORD="${PGPASSWORD:-${ERP_DB_PASSWORD:-}}"

# A relative upload folder is relative to where the server runs: backend/ during development. Use an absolute path on a real server.
case "${ERP_UPLOAD_DIR:-./uploads}" in
  /*|[A-Za-z]:*) UPLOADS="$ERP_UPLOAD_DIR" ;;
  *) UPLOADS="$ROOT/backend/${ERP_UPLOAD_DIR:-./uploads}" ;;
esac

if ! command -v pg_dump >/dev/null 2>&1; then
  export PATH="${PGBIN:-/c/Program Files/PostgreSQL/15/bin}:$PATH"
fi
command -v pg_dump >/dev/null 2>&1 || { echo "PostgreSQL tools not found; set PGBIN to their folder" >&2; exit 1; }
