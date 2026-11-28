# Phase 12 Learning Walkthrough: Deployment, Hardening, and Operations

Phase 12 transitions MarketScout AI from a local development environment to an enterprise-grade, defense-in-depth production architecture designed for a single small Ubuntu LTS virtual machine.

---

## 1. How Phase 12 Works

The production architecture is built on the principle of **concentric defense layers**:

1. **Edge & Ingress (Caddy)**:
   A single reverse proxy container (`caddy:2.9.1-alpine`) is the **only service that binds to public host network ports** (`80` and `443`). It terminates TLS automatically, enforces strict HTTP security headers (HSTS, nosniff, framing policies), caps inbound request bodies at 1 MB, and routes traffic internally: `/api/*` goes to the Spring Boot backend (`8080`), and all other requests route to the Next.js standalone runner (`3000`).
2. **Fixed Internal Bridge Network (`172.28.0.0/24`)**:
   PostgreSQL, backend, frontend, and mock competitor share an isolated bridge network with an immutable, fixed subnet. No database or internal application port is published on the host. The backend only accepts forwarded headers from reverse proxies residing within `172.28.0.0/24`.
3. **Container-Level Principle of Least Privilege**:
   Every container runs with:
   - A dedicated non-root user and group (`UID/GID 10001` for backend/caddy, `1001` for frontend, `1000` for mock, `70` for postgres).
   - `read_only: true` root filesystem to prevent runtime file alterations, script drops, or persistence.
   - `cap_drop: [ALL]` with `no-new-privileges: true` to neutralize privilege escalation vectors.
   - Strictly bounded memory limits (`backend: 700m`, `postgres: 400m`, `frontend: 250m`, `mock: 64m`, `caddy: 64m`) to prevent Denial-of-Service / out-of-memory cascades.
4. **Kernel-Level Egress Firewalling (`iptables DOCKER-USER`)**:
   Even though the application code validates URLs with `SafeHttpClient` and `ValidatingDnsResolver`, the host Linux kernel enforces an independent egress filter: any packet originating from Docker containers destined for `169.254.0.0/16` (cloud metadata service) or RFC 1918 private subnets is dropped immediately.
5. **Supply Chain & Automated Operations**:
   Continuous integration validates both backend (`mvn verify`) and frontend (`npm ci`, `npm run lint`, `npm test`, `npm run build`, `npm audit --audit-level=high`), while automated weekly OWASP dependency scans and Dependabot monitor dependencies. Nightly backups stream encrypted `pg_dump` snapshots through `gzip` and `age` before copying off-VM.

---

## 2. The Three Riskiest Files Explained Block-by-Block

### File 1: `deploy/compose.prod.yml`
This file defines the orchestrator configuration that turns individual container images into an isolated production cluster.

#### Block 1: Service Sandboxing & Network Isolation
```yaml
  backend:
    build:
      context: ../backend
      dockerfile: Dockerfile
    container_name: marketscout-backend
    restart: unless-stopped
    networks:
      - marketscout-net
    read_only: true
    tmpfs:
      - /tmp
    cap_drop:
      - ALL
    security_opt:
      - no-new-privileges:true
    user: "10001:10001"
```
- `read_only: true`: Renders the root filesystem immutable. If an attacker discovers an arbitrary file upload or template vulnerability, they cannot write executable scripts or replace application binaries.
- `tmpfs: [/tmp]`: Provides an in-memory, non-persistent scratch area required by Java temporary file handlers.
- `cap_drop: [ALL]`: Strips all Linux kernel capabilities (such as `CAP_SYS_ADMIN`, `CAP_NET_RAW`), preventing raw socket creation or kernel tampering.
- `security_opt: [no-new-privileges:true]`: Disallows setuid binaries from escalating privileges within the container.
- `user: "10001:10001"`: Ensures the process runs as an unprivileged system user with no host root mapping.

#### Block 2: Memory Limits & Log Rotation
```yaml
    deploy:
      resources:
        limits:
          memory: 700m
    mem_limit: 700m
    logging:
      driver: json-file
      options:
        max-size: "10m"
        max-file: "3"
```
- `mem_limit: 700m`: Combined with JVM `-Xmx384m` and `-XX:+ExitOnOutOfMemoryError`, this ensures the backend container cannot exhaust host RAM and trigger Linux kernel OOM kills against PostgreSQL or Caddy.
- `logging`: Docker containers logging to standard output can silently fill the host disk over months. Limiting log size to 10 MB with 3 rotated files guarantees log storage never exceeds 30 MB per container.

#### Block 3: Fixed Subnet Definition
```yaml
networks:
  marketscout-net:
    driver: bridge
    ipam:
      driver: default
      config:
        - subnet: 172.28.0.0/24
```
- A fixed subnet allows `iptables` and Spring Security's `ClientIpResolver` to rely on deterministic CIDR boundaries rather than dynamically assigned Docker subnets that might overlap with other networks.

---

### File 2: `deploy/Caddyfile`
This configuration file manages all incoming public traffic, terminates TLS, enforces body size limits, and routes between backend and frontend.

#### Block 1: Global Security Directives & Limits
```caddy
{$APP_DOMAIN} {
    request_body {
        max_size 1MB
    }

    header {
        Strict-Transport-Security "max-age=63072000; includeSubDomains; preload"
        X-Content-Type-Options "nosniff"
        X-Frame-Options "DENY"
        Referrer-Policy "no-referrer"
        Permissions-Policy "camera=(), microphone=(), geolocation=(), payment=()"
        Cross-Origin-Opener-Policy "same-origin"
    }
```
- `request_body { max_size 1MB }`: Rejects HTTP request bomb attacks (e.g., massive multi-megabyte payloads intended to exhaust server memory or CPU during parsing) before they reach Node.js or Spring Boot.
- `header`: Injects standard A+ grade browser security headers: HSTS forces HTTPS for 2 years, `nosniff` prevents MIME confusion attacks, and `Permissions-Policy` disables hardware sensor access.

#### Block 2: Reverse Proxy Routing & Header Propagation
```caddy
    handle /api/* {
        reverse_proxy backend:8080 {
            header_up Host {host}
            header_up X-Real-IP {remote_host}
            header_up X-Forwarded-For {remote_host}
            header_up X-Forwarded-Proto {scheme}
        }
    }

    handle {
        reverse_proxy frontend:3000
    }
```
- Routes all `/api/*` calls directly to Spring Boot while serving frontend SSR/assets from Next.js.
- Explicit `header_up` directives pass the actual client IP (`remote_host`) to `X-Forwarded-For`. Because backend's `ClientIpResolver` only trusts the Caddy container within `172.28.0.0/24`, external clients cannot spoof their IP address by injecting raw `X-Forwarded-For` headers.

---

### File 3: `deploy/firewall.sh`
This shell script configures the Linux kernel packet filtering rules that isolate the host and contain outbound network requests.

#### Block 1: UFW Host Ingress Lockdown
```bash
ufw --force reset
ufw default deny incoming
ufw default allow outgoing

ufw allow 22/tcp comment 'SSH'
ufw allow 80/tcp comment 'HTTP (Caddy)'
ufw allow 443/tcp comment 'HTTPS (Caddy)'
ufw --force enable
```
- Drops all unsolicited inbound traffic on all ports except SSH, HTTP, and HTTPS. Internal PostgreSQL port 5432 is not exposed to the public internet.

#### Block 2: iptables `DOCKER-USER` Container Egress Hardening
```bash
# Allow internal bridge traffic first
iptables -A DOCKER-USER -d 172.28.0.0/24 -j ACCEPT
iptables -A DOCKER-USER -m conntrack --ctstate ESTABLISHED,RELATED -j ACCEPT

# Block metadata & private RFC 1918 ranges
iptables -A DOCKER-USER -d 169.254.0.0/16 -j DROP
iptables -A DOCKER-USER -d 10.0.0.0/8 -j DROP
iptables -A DOCKER-USER -d 172.16.0.0/12 -j DROP
iptables -A DOCKER-USER -d 192.168.0.0/16 -j DROP
iptables -A DOCKER-USER -d 100.64.0.0/10 -j DROP

# Allow remaining outbound internet traffic
iptables -A DOCKER-USER -j RETURN
```
- Docker bypasses standard `INPUT` / `FORWARD` chains by inserting its own `PREROUTING` rules. The official mechanism to filter container traffic is the `DOCKER-USER` chain.
- The first rule permits containers on `172.28.0.0/24` to communicate with one another (e.g., Caddy talking to Backend, Backend talking to Postgres).
- Subsequent rules drop packets to `169.254.0.0/16` (Cloud instance metadata) and private IP ranges. If application-level SSRF filters were ever bypassed or compromised, the Linux kernel drops the outbound packet before it reaches the cloud network interface.

---

## 3. Explain-It-Back Questions & Answers (Section 11.1)

### Q1: Why firewall rules when the app already blocks SSRF?
> **Answer**: **Defense in depth**. Application-level controls (`UrlPolicy`, `IpBlocklist`, custom `ValidatingDnsResolver`) operate within the JVM memory space and depend on Java networking libraries. If a third-party dependency introduces an unexpected outbound HTTP client (bypassing `SafeHttpClient`), or if a zero-day vulnerability affects the JVM socket implementation or DNS resolution, the application might attempt to contact `169.254.169.254` (cloud metadata service) or an internal database. The kernel-level `iptables DOCKER-USER` firewall rules operate at layer 3/4 outside the container, ensuring that regardless of application logic bugs, packets addressed to metadata or private IP ranges are unconditionally dropped by the operating system.

### Q2: Why read-only containers?
> **Answer**: Read-only container root filesystems (`read_only: true`) prevent runtime modification of binaries, configuration files, and libraries. In the event an adversary discovers a Remote Code Execution (RCE) or file-write vulnerability, they cannot write malware to `/bin` or `/usr`, install unauthorized packages, inject persistent backdoors into startup scripts, or create executable shell scripts on disk. Writable areas are restricted strictly to volatile memory (`tmpfs` for `/tmp`) and dedicated named volumes (`postgres_data`, `caddy_data`).

### Q3: Why restore a backup before launch?
> **Answer**: **An untested backup is not a backup; it is merely an assumption**. Writing a backup script that outputs `.sql.gz.age` files does not prove that:
> 1. The `pg_dump` options included all necessary schema definitions, sequences, and extensions (`pgcrypto`).
> 2. The encryption key matches the decryption key stored on the disaster recovery workstation.
> 3. Foreign key constraints and unique indices restore without ordering conflicts.
> 4. The restore time and procedures are realistic for meeting Recovery Time Objectives (RTO).
> Performing a restore drill into a temporary database (`marketscout_restore_test`) verifies that the dump file is intact and can be restored from cold storage.

---

## 4. Break-It-On-Purpose Drill

To prove that the container egress firewall and metadata defenses function properly:

1. **Attempt metadata fetch from inside the backend container**:
   ```bash
   docker exec -it marketscout-backend wget -T 3 -qO- http://169.254.169.254/latest/meta-data/
   ```
   **Expected Outcome**: The command times out and fails. Packets are dropped at the kernel level by `iptables -A DOCKER-USER -d 169.254.0.0/16 -j DROP`.

2. **Verify container filesystem immutability**:
   ```bash
   docker exec -it marketscout-backend touch /app/malware.sh
   ```
   **Expected Outcome**: Returns `touch: /app/malware.sh: Read-only file system`.
