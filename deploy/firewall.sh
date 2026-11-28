#!/usr/bin/env bash
# MarketScout AI — Host & Container Egress Firewall (Phase 12)
# Configures UFW host ingress and iptables DOCKER-USER container egress controls.
set -euo pipefail

if [[ $EUID -ne 0 ]]; then
   echo "Error: This script must be run as root (e.g. sudo bash deploy/firewall.sh)" >&2
   exit 1
fi

echo "=== [1/3] Configuring UFW (Host Ingress Firewall) ==="
# Reset and set defaults
ufw --force reset
ufw default deny incoming
ufw default allow outgoing

# Allow only SSH, HTTP, and HTTPS ingress on the host
ufw allow 22/tcp comment 'SSH'
ufw allow 80/tcp comment 'HTTP (Caddy)'
ufw allow 443/tcp comment 'HTTPS (Caddy)'

# Enable UFW non-interactively
ufw --force enable
ufw status verbose

echo "=== [2/3] Configuring iptables DOCKER-USER (Container Egress Firewall) ==="
# Ensure DOCKER-USER chain exists (created by Docker daemon)
if ! iptables -L DOCKER-USER -n >/dev/null 2>&1; then
    echo "Creating DOCKER-USER chain..."
    iptables -N DOCKER-USER
fi

# Flush existing custom rules in DOCKER-USER
iptables -F DOCKER-USER

# 1. Allow inter-container traffic within the fixed bridge subnet (172.28.0.0/24) FIRST
iptables -A DOCKER-USER -d 172.28.0.0/24 -j ACCEPT

# 2. Allow established and related connections (return traffic)
iptables -A DOCKER-USER -m conntrack --ctstate ESTABLISHED,RELATED -j ACCEPT

# 3. Block container egress to Cloud Metadata services (AWS / GCP / Azure / OpenStack)
iptables -A DOCKER-USER -d 169.254.0.0/16 -j DROP

# 4. Block container egress to Private / Internal IPv4 ranges (RFC 1918)
iptables -A DOCKER-USER -d 10.0.0.0/8 -j DROP
iptables -A DOCKER-USER -d 172.16.0.0/12 -j DROP
iptables -A DOCKER-USER -d 192.168.0.0/16 -j DROP

# 5. Block container egress to Carrier-Grade NAT (RFC 6598)
iptables -A DOCKER-USER -d 100.64.0.0/10 -j DROP

# 6. Block container egress to Loopback, Broadcast, Testnets, and Special ranges
iptables -A DOCKER-USER -d 127.0.0.0/8 -j DROP
iptables -A DOCKER-USER -d 0.0.0.0/8 -j DROP
iptables -A DOCKER-USER -d 192.0.0.0/24 -j DROP
iptables -A DOCKER-USER -d 192.0.2.0/24 -j DROP
iptables -A DOCKER-USER -d 198.18.0.0/15 -j DROP
iptables -A DOCKER-USER -d 198.51.100.0/24 -j DROP
iptables -A DOCKER-USER -d 203.0.113.0/24 -j DROP
iptables -A DOCKER-USER -d 224.0.0.0/4 -j DROP
iptables -A DOCKER-USER -d 240.0.0.0/4 -j DROP

# 7. Return remaining outbound public internet traffic to standard Docker routing
iptables -A DOCKER-USER -j RETURN

echo "DOCKER-USER chain configured successfully:"
iptables -L DOCKER-USER -n -v

echo "=== [3/3] Persisting iptables rules across reboots ==="
if command -v netfilter-persistent >/dev/null 2>&1; then
    netfilter-persistent save
    echo "Saved via netfilter-persistent."
elif command -v iptables-save >/dev/null 2>&1; then
    mkdir -p /etc/iptables
    iptables-save > /etc/iptables/rules.v4
    echo "Saved to /etc/iptables/rules.v4."
else
    echo "Notice: Install 'iptables-persistent' to guarantee persistence across reboots:"
    echo "  sudo apt-get install -y iptables-persistent netfilter-persistent"
    echo "  sudo netfilter-persistent save"
fi

echo "=== Firewall setup completed successfully ==="
