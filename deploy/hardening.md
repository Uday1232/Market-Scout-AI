# MarketScout AI — Production Server Hardening & Operations Guide (Ubuntu LTS)

This guide documents the step-by-step setup and operational runbook for deploying MarketScout AI on a single Ubuntu 22.04 / 24.04 LTS virtual machine (2 vCPU, 2–4 GB RAM, `linux/amd64` or `linux/arm64`).

---

## 1. Non-Root Deploy User Setup

Never run production applications or deployment tasks directly as `root`. Create a dedicated `deploy` administrative user:

```bash
# Log in as root on the fresh VM
adduser deploy
usermod -aG sudo deploy

# Copy root's authorized SSH keys to the deploy user
mkdir -p /home/deploy/.ssh
cp /root/.ssh/authorized_keys /home/deploy/.ssh/
chown -R deploy:deploy /home/deploy/.ssh
chmod 700 /home/deploy/.ssh
chmod 600 /home/deploy/.ssh/authorized_keys
```

Verify that you can log in as `deploy` with `ssh deploy@<YOUR_SERVER_IP>` in a separate terminal before continuing.

---

## 2. SSH Daemon Hardening

Lock down SSH to permit public-key authentication only and eliminate password guessing vectors:

```bash
sudo mkdir -p /etc/ssh/sshd_config.d
sudo tee /etc/ssh/sshd_config.d/99-marketscout-hardening.conf > /dev/null <<'EOF'
# MarketScout AI SSH Hardening
PermitRootLogin no
PasswordAuthentication no
PubkeyAuthentication yes
KbdInteractiveAuthentication no
X11Forwarding no
MaxAuthTries 3
ClientAliveInterval 300
ClientAliveCountMax 2
EOF

# Test configuration syntax and reload
sudo sshd -t
sudo systemctl restart ssh
```

---

## 3. Intrusion Prevention & Automatic Security Upgrades

Install and configure `fail2ban` for SSH brute-force defense and `unattended-upgrades` for daily automated security patches:

```bash
sudo apt-get update && sudo apt-get install -y fail2ban unattended-upgrades chrony

# Configure fail2ban jail
sudo tee /etc/fail2ban/jail.local > /dev/null <<'EOF'
[DEFAULT]
bantime  = 1h
findtime = 10m
maxretry = 3

[sshd]
enabled = true
port    = ssh
EOF

sudo systemctl enable --now fail2ban

# Enable automatic security updates
sudo dpkg-reconfigure -plow unattended-upgrades

# Verify chrony NTP time synchronization
sudo systemctl enable --now chrony
chronyc tracking
```

---

## 4. Swap Configuration & System Tuning

Ensure a 2 GB swapfile is active to protect against memory spikes under container load:

```bash
# Allocate 2 GB swapfile if none exists
if [ ! -f /swapfile ]; then
    sudo fallocate -l 2G /swapfile
    sudo chmod 600 /swapfile
    sudo mkswap /swapfile
    sudo swapon /swapfile
    echo '/swapfile none swap sw 0 0' | sudo tee -a /etc/fstab
fi

# Set conservative swappiness
sudo tee /etc/sysctl.d/99-marketscout.conf > /dev/null <<'EOF'
vm.swappiness=10
net.core.somaxconn=1024
EOF
sudo sysctl --system
```

---

## 5. Docker CE Installation & Daemon Hardening

Install the official Docker Engine and configure log rotation and security options:

```bash
sudo apt-get update
sudo apt-get install -y ca-certificates curl gnupg
sudo install -m 0755 -d /etc/apt/keyrings
curl -fsSL https://download.docker.com/linux/ubuntu/gpg | sudo gpg --dearmor -o /etc/apt/keyrings/docker.gpg
sudo chmod a+r /etc/apt/keyrings/docker.gpg

echo \
  "deb [arch=$(dpkg --print-architecture) signed-by=/etc/apt/keyrings/docker.gpg] https://download.docker.com/linux/ubuntu \
  $(. /etc/os-release && echo "$VERSION_CODENAME") stable" | \
  sudo tee /etc/apt/sources.list.d/docker.list > /dev/null

sudo apt-get update
sudo apt-get install -y docker-ce docker-ce-cli containerd.io docker-buildx-plugin docker-compose-plugin

# Grant deploy user permission to run docker
sudo usermod -aG docker deploy

# Docker daemon hardening
sudo tee /etc/docker/daemon.json > /dev/null <<'EOF'
{
  "log-driver": "json-file",
  "log-opts": {
    "max-size": "10m",
    "max-file": "3"
  },
  "no-new-privileges": true,
  "live-restore": true
}
EOF

sudo systemctl restart docker
```

---

## 6. Cryptographic Secret Generation

Generate cryptographically secure 256-bit random keys using OpenSSL:

```bash
# 1. AES-256 GCM encryption key for alert webhook URLs (Base64 of 32 bytes)
ENCRYPTION_KEY=$(openssl rand -base64 32)
echo "Generated ENCRYPTION_KEY: $ENCRYPTION_KEY"

# 2. Mock competitor scenario control token (Base64 of 32 bytes)
MOCK_TOGGLE_TOKEN=$(openssl rand -base64 32)
echo "Generated MOCK_TOGGLE_TOKEN: $MOCK_TOGGLE_TOKEN"

# 3. High-entropy random passwords for PostgreSQL and Bootstrap Admin
POSTGRES_PASSWORD=$(openssl rand -hex 24)
BOOTSTRAP_ADMIN_PASSWORD=$(openssl rand -base64 24)
```

---

## 7. Production Environment Configuration (`/opt/marketscout/.env.prod`)

Create the application directory, set permissions to `0750` for `deploy:docker`, and write the environment file with strict `chmod 600` permissions:

```bash
sudo mkdir -p /opt/marketscout
sudo chown -R deploy:docker /opt/marketscout
sudo chmod 750 /opt/marketscout
```

Create `/opt/marketscout/.env.prod` with exact production settings:

```bash
tee /opt/marketscout/.env.prod <<EOF
# ==========================================
# MarketScout AI — Production Environment
# Permissions: chmod 600, owned by deploy
# ==========================================

# Core Profiles & Runtime
SPRING_PROFILES_ACTIVE=prod
APP_DOMAIN=marketscout.yourdomain.com
MOCK_DOMAIN=mock.yourdomain.com
APP_ORIGIN=https://marketscout.yourdomain.com

# PostgreSQL Connection
POSTGRES_DB=marketscout
POSTGRES_USER=marketscout
POSTGRES_PASSWORD=${POSTGRES_PASSWORD}
DB_URL=jdbc:postgresql://postgres:5432/marketscout
DB_USER=marketscout
DB_PASSWORD=${POSTGRES_PASSWORD}

# Security & Sessions
SESSION_COOKIE_SECURE=true
REGISTRATION_ENABLED=false
DEMO_ENABLED=true
TRUSTED_PROXIES=172.28.0.0/24,127.0.0.1
SSRF_ALLOWED_PRIVATE_HOSTS=

# Webhook Encryption (AES-256-GCM)
ENCRYPTION_KEY=${ENCRYPTION_KEY}
ENCRYPTION_KEY_ID=k1

# Bootstrap Administrator (Used on first boot only)
BOOTSTRAP_ADMIN_EMAIL=admin@yourdomain.com
BOOTSTRAP_ADMIN_PASSWORD=${BOOTSTRAP_ADMIN_PASSWORD}

# LLM Production Configuration (Gemini Flash)
LLM_PROVIDER=gemini
GEMINI_API_KEY=YOUR_GEMINI_API_KEY
GEMINI_MODEL=gemini-1.5-flash
EXTRACTION_CONSENSUS_RUNS=2
LLM_TIMEOUT_SECONDS=60
GLOBAL_LLM_DAILY_CAP=300

# Crawler & Worker Settings
CRAWLER_CONTACT_URL=https://marketscout.yourdomain.com/security
CONFIRM_DELAY_MINUTES=15
CRAWL_WORKERS=2
CRAWL_POLL_INTERVAL_MS=2000

# Mock Competitor Control
MOCK_BASE_URL=https://mock.yourdomain.com
MOCK_TOGGLE_TOKEN=${MOCK_TOGGLE_TOKEN}
EOF

chmod 600 /opt/marketscout/.env.prod
```

> [!CAUTION]
> In production, `SSRF_ALLOWED_PRIVATE_HOSTS` **MUST** remain empty and `SESSION_COOKIE_SECURE` **MUST** be `true`. The backend `StartupGuard` will abort initialization immediately if either invariant is violated.

---

## 8. Host & Container Firewall Execution

Run the provided firewall script to activate UFW and container egress restrictions:

```bash
cd /opt/marketscout
sudo bash deploy/firewall.sh
```

---

## 9. Manual Continuous Deployment (CD) Commands

To deploy initially or update the application with zero Git secret leakage:

```bash
cd /opt/marketscout

# 1. Fetch latest changes
git pull origin main

# 2. Build multi-arch hardened container images
docker compose -f deploy/compose.prod.yml build

# 3. Start services in background
docker compose -f deploy/compose.prod.yml up -d --remove-orphans

# 4. Verify service health
docker compose -f deploy/compose.prod.yml ps

# 5. Inspect container logs
docker compose -f deploy/compose.prod.yml logs -f --tail=50
```
