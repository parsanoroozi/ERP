#!/usr/bin/env bash
# Local development database on port 5544 (separate from any system PostgreSQL; any installed version works, see pg-bin.sh). Usage: scripts/db.sh start|stop|status|reset
# reset empties the erp database (stop the backend first); the backend recreates the tables on its next start.
set -e
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
[ -f "$ROOT/.env" ] && PGBIN="${PGBIN:-$(grep -E "^PGBIN=" "$ROOT/.env" | cut -d= -f2-)}"
. "$ROOT/scripts/pg-bin.sh"
[ -x "$PGBIN/pg_ctl.exe" ] || [ -x "$PGBIN/pg_ctl" ] || { echo "PostgreSQL tools not found; set PGBIN to their folder" >&2; exit 1; }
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
  reset)
    "$PGBIN/dropdb.exe" -h localhost -p 5544 -U erp --if-exists --force erp
    "$PGBIN/createdb.exe" -h localhost -p 5544 -U erp erp
    echo "erp database emptied; start the backend to recreate the tables"
    ;;
  *) echo "usage: $0 start|stop|status|reset"; exit 1 ;;
esac
