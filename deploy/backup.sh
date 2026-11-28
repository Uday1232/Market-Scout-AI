#!/usr/bin/env bash
# MarketScout AI — Encrypted Nightly Database Backup (Phase 12)
# Dumps PostgreSQL, compresses with gzip, encrypts with age, and copies off-VM.
set -euo pipefail

# Configuration
BACKUP_DIR="${BACKUP_DIR:-/opt/marketscout/backups}"
AGE_RECIPIENT="${AGE_RECIPIENT:-}" # e.g. age1... public key
AGE_RECIPIENTS_FILE="${AGE_RECIPIENTS_FILE:-/opt/marketscout/.backup_recipients.txt}"
RETENTION_DAYS=14
CONTAINER_NAME="marketscout-postgres"
DB_USER="marketscout"
DB_NAME="marketscout"

TIMESTAMP="$(date +%Y%m%d_%H%M%S)"
TARGET_FILE="${BACKUP_DIR}/marketscout-${TIMESTAMP}.sql.gz.age"

mkdir -p "${BACKUP_DIR}"
chmod 700 "${BACKUP_DIR}"

echo "=== [$(date --iso-8601=seconds)] Starting MarketScout AI Database Backup ==="

# Check for age encryption recipient key
AGE_ARGS=()
if [[ -n "${AGE_RECIPIENT}" ]]; then
    AGE_ARGS+=("-r" "${AGE_RECIPIENT}")
elif [[ -f "${AGE_RECIPIENTS_FILE}" ]]; then
    AGE_ARGS+=("-R" "${AGE_RECIPIENTS_FILE}")
else
    echo "Error: Neither AGE_RECIPIENT nor AGE_RECIPIENTS_FILE is defined or present." >&2
    echo "Generate an age key with: age-keygen -o /opt/marketscout/backup-key.txt" >&2
    exit 1
fi

# Execute pg_dump inside container, stream through gzip, and encrypt with age
echo "Streaming pg_dump -> gzip -> age..."
docker exec "${CONTAINER_NAME}" pg_dump -U "${DB_USER}" -d "${DB_NAME}" --clean --if-exists --no-owner --no-privileges \
    | gzip -9 \
    | age "${AGE_ARGS[@]}" > "${TARGET_FILE}"

chmod 600 "${TARGET_FILE}"
echo "Encrypted backup created: ${TARGET_FILE} ($(du -h "${TARGET_FILE}" | cut -f1))"

# Copy backup off-VM using rclone (or scp if configured)
if command -v rclone >/dev/null 2>&1; then
    RCLONE_DEST="${RCLONE_DEST:-remote:marketscout-backups}"
    echo "Replicating backup off-VM via rclone to ${RCLONE_DEST}..."
    rclone copy "${TARGET_FILE}" "${RCLONE_DEST}/"
    echo "Off-VM replication completed."
elif [[ -n "${SCP_DEST:-}" ]]; then
    echo "Replicating backup off-VM via scp to ${SCP_DEST}..."
    scp -i /opt/marketscout/.ssh/backup_key "${TARGET_FILE}" "${SCP_DEST}/"
    echo "Off-VM SCP replication completed."
else
    echo "Notice: Neither rclone nor SCP_DEST configured. File stored locally."
fi

# Local Retention Prune (14 days)
echo "Pruning local backups older than ${RETENTION_DAYS} days..."
find "${BACKUP_DIR}" -type f -name "marketscout-*.sql.gz.age" -mtime +"${RETENTION_DAYS}" -delete

echo "=== [$(date --iso-8601=seconds)] Backup finished successfully ==="
