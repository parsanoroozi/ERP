#!/usr/bin/env bash
# Local development database on port 5544 (separate from any system PostgreSQL). Usage: scripts/db.sh start|stop|status
set -e
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
PGBIN="${PGBIN:-/c/Program Files/PostgreSQL/15/bin}"
DATA="$ROOT/.local/pgdata"
case "$1" in
  start)
    if [ ! -d "$DATA" ]; then
      mkdir -p "$ROOT/.local"
      "$PGBIN/initdb.exe" -D "$DATA" -U erp --auth=trust -E UTF8 --locale=C >/dev/null
    fi
    "$PGBIN/pg_ctl.exe" -D "$DATA" -o "-p 5544 -c listen_addresses=localhost" -l "$ROOT/.local/pg.log" -w start
    "$PGBIN/psql.exe" -h localhost -p 5544 -U erp -d postgres -tc "select 1 from pg_database where datname='erp'" | grep -q 1 || "$PGBIN/createdb.exe" -h localhost -p 5544 -U erp erp
    "$PGBIN/psql.exe" -h localhost -p 5544 -U erp -d postgres -tc "select 1 from pg_database where datname='erp_test'" | grep -q 1 || "$PGBIN/createdb.exe" -h localhost -p 5544 -U erp erp_test
    ;;
  stop) "$PGBIN/pg_ctl.exe" -D "$DATA" -m fast stop ;;
  status) "$PGBIN/pg_ctl.exe" -D "$DATA" status ;;
  *) echo "usage: $0 start|stop|status"; exit 1 ;;
esac
