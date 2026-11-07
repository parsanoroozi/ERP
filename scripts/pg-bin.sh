# Shared by db.sh and pg-env.sh: sets PGBIN to the folder holding the PostgreSQL tools.
# Order: PGBIN already set (or in .env) > tools on PATH > newest version under C:\Program Files\PostgreSQL.
if [ -z "$PGBIN" ]; then
  if command -v pg_ctl >/dev/null 2>&1; then
    PGBIN="$(dirname "$(command -v pg_ctl)")"
  else
    for d in $(ls -d "/c/Program Files/PostgreSQL/"*/bin 2>/dev/null | sed 's#.*/PostgreSQL/\([0-9]*\)/bin#\1#' | sort -rn); do
      PGBIN="/c/Program Files/PostgreSQL/$d/bin"
      break
    done
  fi
fi
export PGBIN
