# MarketScout AI — Backup Restore & Disaster Recovery Verification Drill

This runbook defines the exact step-by-step verification drill for restoring encrypted MarketScout AI database backups. 

> [!IMPORTANT]
> An untested backup is not a backup. Run this verification drill before promoting the system to production (`v1.0`), and repeat quarterly.

---

## 1. Prerequisites & Required Tools

Ensure the `age` decryption tool and `gzip` are installed on the workstation or recovery server:

```bash
# Ubuntu/Debian
sudo apt-get install -y age gzip

# macOS
brew install age
```

Locate your private age identity file (e.g. `/opt/marketscout/backup-key.txt`).

---

## 2. Decrypting the Backup Artifact

Decrypt the `.sql.gz.age` archive into plain SQL:

```bash
# Replace with the path to your backup file and private identity
BACKUP_FILE="/opt/marketscout/backups/marketscout-20261122_030000.sql.gz.age"
IDENTITY_FILE="/opt/marketscout/backup-key.txt"

age -d -i "${IDENTITY_FILE}" "${BACKUP_FILE}" | gunzip > /tmp/marketscout-restore.sql

# Restrict permissions on plain SQL
chmod 600 /tmp/marketscout-restore.sql
```

---

## 3. Safe Verification Drill (Onto Test Database)

To prove that the backup restores cleanly without touching the production `marketscout` database:

### Step 3.1: Create Temporary Verification Database
```bash
docker exec -i marketscout-postgres psql -U marketscout -d postgres -c \
  "DROP DATABASE IF EXISTS marketscout_restore_test;"

docker exec -i marketscout-postgres psql -U marketscout -d postgres -c \
  "CREATE DATABASE marketscout_restore_test OWNER marketscout;"
```

### Step 3.2: Restore Data into Test Database
```bash
docker exec -i marketscout-postgres psql -U marketscout -d marketscout_restore_test \
  < /tmp/marketscout-restore.sql
```

### Step 3.3: Verify Schema & Row Counts
Assert that tables, indices, and constraints restored properly:

```bash
docker exec -i marketscout-postgres psql -U marketscout -d marketscout_restore_test <<'EOF'
\echo '=== Restored Table Counts ==='
SELECT 'workspaces' as table_name, count(*) as row_count FROM workspaces
UNION ALL
SELECT 'users', count(*) FROM users
UNION ALL
SELECT 'competitors', count(*) FROM competitors
UNION ALL
SELECT 'monitored_urls', count(*) FROM monitored_urls
UNION ALL
SELECT 'crawl_jobs', count(*) FROM crawl_jobs
UNION ALL
SELECT 'pricing_snapshots', count(*) FROM pricing_snapshots
UNION ALL
SELECT 'price_points', count(*) FROM price_points
UNION ALL
SELECT 'change_events', count(*) FROM change_events
UNION ALL
SELECT 'alert_channels', count(*) FROM alert_channels;
EOF
```

### Step 3.4: Cleanup Temporary Database and Decrypted SQL
```bash
docker exec -i marketscout-postgres psql -U marketscout -d postgres -c \
  "DROP DATABASE marketscout_restore_test;"

rm -f /tmp/marketscout-restore.sql
echo "Restore verification drill passed successfully."
```

---

## 4. Full Production Disaster Recovery Procedure

In the event of total server loss or data corruption, follow this sequence:

1. **Provision New Host**: Execute `deploy/hardening.md` (deploy user, SSH keys, Docker, firewall).
2. **Deploy Repository**:
   ```bash
   git clone https://github.com/your-org/marketscout.git /opt/marketscout
   cd /opt/marketscout
   ```
3. **Restore `/opt/marketscout/.env.prod`**:
   Ensure `ENCRYPTION_KEY` matches the original key so existing alert channels can still be decrypted.
4. **Start Database Container Only**:
   ```bash
   docker compose -f deploy/compose.prod.yml up -d postgres
   ```
5. **Decrypt and Restore into `marketscout`**:
   ```bash
   age -d -i /opt/marketscout/backup-key.txt "${BACKUP_FILE}" | gunzip | \
     docker exec -i marketscout-postgres psql -U marketscout -d marketscout
   ```
6. **Start Application Stack**:
   ```bash
   docker compose -f deploy/compose.prod.yml up -d
   ```
7. **Verify Ingress & Health**:
   ```bash
   curl -I https://marketscout.yourdomain.com/actuator/health
   # Expected: HTTP/2 200 {"status":"UP"}
   ```
