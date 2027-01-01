#!/usr/bin/env bash
# Server-side deploy script. Install ONCE on the server as a root-owned file:
#   sudo install -o root -g root -m 755 deploy.sh /usr/local/bin/erp-deploy
# GitHub Actions uploads the jar to ~/erp-upload/ and then runs: sudo /usr/local/bin/erp-deploy
# It must live outside /tmp and be root-owned, because it is allowed to run through sudo.

set -euo pipefail

UPLOAD_JAR="${ERP_UPLOAD_JAR:-/home/mnm/erp-upload/erp-backend-1.0.0.jar}"
DEPLOY_DIR="/opt/erp"
CURRENT_JAR="$DEPLOY_DIR/erp-backend-1.0.0.jar"
BACKUP_JAR="$DEPLOY_DIR/erp-backend-1.0.0.jar.backup"
STAGED_JAR="$DEPLOY_DIR/erp-backend-1.0.0.jar.new"
SERVICE="erp"
HEALTH_URL="http://127.0.0.1:8081/"
HEALTH_TIMEOUT=90   # seconds to wait for the app to answer

wait_healthy() {
    local i
    for ((i = 0; i < HEALTH_TIMEOUT; i += 3)); do
        if systemctl is-active --quiet "$SERVICE" && curl -sf -m 5 -o /dev/null "$HEALTH_URL"; then
            return 0
        fi
        sleep 3
    done
    return 1
}

echo "=== ERP deploy ==="

[[ -f "$UPLOAD_JAR" ]] || { echo "ERROR: $UPLOAD_JAR not found"; exit 1; }

# Copy first so the uploader cannot swap the file after the checks below.
cp "$UPLOAD_JAR" "$STAGED_JAR"
if command -v unzip >/dev/null 2>&1 && ! unzip -tq "$STAGED_JAR" >/dev/null 2>&1; then
    rm -f "$STAGED_JAR"
    echo "ERROR: uploaded file is not a valid jar"
    exit 1
fi

# Keep the same owner and mode as the jar that is running now.
if [[ -f "$CURRENT_JAR" ]]; then
    cp -p "$CURRENT_JAR" "$BACKUP_JAR"
    chown --reference="$CURRENT_JAR" "$STAGED_JAR"
    chmod --reference="$CURRENT_JAR" "$STAGED_JAR"
fi
mv "$STAGED_JAR" "$CURRENT_JAR"
rm -f "$UPLOAD_JAR"

echo "Restarting $SERVICE..."
systemctl restart "$SERVICE"

if wait_healthy; then
    echo "OK: deploy succeeded"
    rm -f "$BACKUP_JAR"
    exit 0
fi

echo "FAILED: app did not become healthy within ${HEALTH_TIMEOUT}s"
if [[ -f "$BACKUP_JAR" ]]; then
    echo "Rolling back to the previous jar..."
    mv "$BACKUP_JAR" "$CURRENT_JAR"
    systemctl restart "$SERVICE"
    if wait_healthy; then
        echo "Rollback OK (old version is running)"
    else
        echo "Rollback FAILED: check 'journalctl -u $SERVICE -n 80'"
    fi
else
    echo "No backup jar to roll back to."
fi
exit 1
