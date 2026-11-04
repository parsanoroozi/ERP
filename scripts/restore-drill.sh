#!/usr/bin/env bash
# Proves a backup can really be restored, without touching the live database. Run it monthly.
# Usage: scripts/restore-drill.sh <backup-folder> [--keep]
# Restores the newest backup into a throwaway database, checks it, and drops it (--keep leaves erp_restore_drill for trying the app on it).
set -eu
FOLDER="${1:?backup folder is required}"
KEEP="${2:-}"
. "$(dirname "$0")/pg-env.sh"
HERE="$(dirname "$0")"
DRILL=erp_restore_drill
LIVE="$PGDATABASE"

newest() { find "$FOLDER" -maxdepth 1 -name "$1" -type f | sort | tail -1; }
DUMP="$(newest 'erp-*.dump')"
[ -n "$DUMP" ] || { echo "No backups found in $FOLDER" >&2; exit 1; }
echo "Backup: $DUMP"

query() { psql -X -q -v ON_ERROR_STOP=1 -d "$1" -tAc "$2"; }
query postgres "DROP DATABASE IF EXISTS $DRILL"
"$HERE/restore.sh" "$DUMP" "$DRILL" >/dev/null

FAILED=0
pass() { echo "  OK    $1"; }
fail() { echo "  FAIL  $1"; FAILED=1; }

MIGRATIONS="$(query "$DRILL" "SELECT count(*) FILTER (WHERE success) || '/' || count(*) FROM flyway_schema_history")"
[ "${MIGRATIONS%%/*}" = "${MIGRATIONS##*/}" ] && [ "${MIGRATIONS%%/*}" -gt 0 ] && pass "migrations $MIGRATIONS" || fail "migrations $MIGRATIONS"

USERS="$(query "$DRILL" "SELECT count(*) FROM app_user")"
[ "$USERS" -gt 0 ] && pass "$USERS users" || fail "no users"

UNBALANCED="$(query "$DRILL" "SELECT count(*) FROM (SELECT voucher_id FROM voucher_line GROUP BY voucher_id HAVING SUM(debit) <> SUM(credit)) x")"
[ "$UNBALANCED" = 0 ] && pass "every voucher balances" || fail "$UNBALANCED vouchers do not balance"

# Row counts differ from the live database when people have worked since the backup, so this part only informs.
COUNTS="SELECT t.table_name, (xpath('/row/c/text()', query_to_xml(format('SELECT count(*) AS c FROM %I', t.table_name), false, true, '')))[1]::text FROM information_schema.tables t WHERE t.table_schema = 'public' AND t.table_type = 'BASE TABLE' ORDER BY 1"
TABLES="$(query "$DRILL" "$COUNTS" | wc -l | tr -d ' ')"
DIFF="$(diff <(query "$DRILL" "$COUNTS") <(query "$LIVE" "$COUNTS") | grep -c '^[<>]' || true)"
if [ "$DIFF" = 0 ]; then pass "all $TABLES tables have the same row counts as $LIVE"
else echo "  NOTE  $((DIFF / 2)) of $TABLES tables differ from $LIVE; normal if work has happened since this backup"; fi

FILES="$(newest 'uploads-*.tar.gz')"
if [ -n "$FILES" ]; then
  COUNT="$(tar -tzf "$FILES" | grep -vc '/$' || true)"
  pass "uploads archive reads, $COUNT files"
else
  echo "  NOTE  no uploads archive in this folder"
fi

if [ "$KEEP" != "--keep" ]; then query postgres "DROP DATABASE $DRILL"; fi
[ "$FAILED" = 0 ] && echo "Restore drill passed" || { echo "Restore drill FAILED" >&2; exit 1; }
