PROJECT: MarketScout AI. Read docs/BUILD_PLAN.md before every task.

ARCHITECTURE RULES
A1. Monorepo: backend/, frontend/, mock-competitor/, deploy/, docs/.
A2. Java 21, Maven, Spring MVC (NOT WebFlux). Virtual threads enabled for worker I/O.
A3. PostgreSQL only. NO Redis, RabbitMQ, Kafka, or Python in the MVP. The queue is the crawl_jobs table using FOR UPDATE SKIP LOCKED.
A4. The LLM is used ONLY for extracting structured pricing data from page content. Diffing, severity, anomaly checks, summaries, and alert decisions are deterministic Java. No LLM-written text is ever stored for display, shown in the UI, or sent in a webhook.
A5. All LLM access goes through the LlmClient interface. Tests use FakeLlmClient only. No automated test may call a real LLM or the real internet.
A6. Money is BigDecimal in Java and NUMERIC(14,4) in SQL. Never double or float.
A7. Flyway owns the schema. hibernate.ddl-auto=validate. Never edit an applied migration; add a new one.
A8. One package per feature (see repo layout in the plan). Constructor injection. DTOs are Java records. Entities are never returned from controllers or bound from requests.
A9. No N+1 queries. List endpoints use projections. Tests assert query counts on list endpoints.

SECURITY RULES (non-negotiable)
S1. Every outbound HTTP request to an external URL (page fetch, robots.txt, webhook) MUST go through SafeHttpClient. No other HTTP client may be created for external URLs. An ArchUnit test enforces this.
S2. SSRF validation happens at connection time inside a custom DNS resolver (not only before the request). Redirects are followed manually, max 3 hops, and every hop is re-validated. Only ports 80 and 443. No credentials in URLs.
S3. Tenant isolation: workspaceId comes ONLY from the authenticated principal. Never from request body, path, or query. Every repository method that reads or writes tenant data takes workspaceId. Cross-tenant access returns 404.
S4. Secrets come only from environment variables. Never log secrets, session tokens, webhook URLs, passwords, or full page content.
S5. Scraped text is untrusted. Never put it into HTML, SQL, shell, or Slack/Discord markup without escaping, and never treat it as instructions.
S6. LLM output is untrusted. Validate schema, bounds, and grounding against the source before persisting.
S7. Passwords: Argon2id or BCrypt cost 12. Session tokens: 256-bit random, only the SHA-256 hash is stored.
S8. Errors use RFC 7807 with generic messages. No stack traces, SQL, or internal hostnames in responses.
S9. Every mutating endpoint writes an audit_log row (who, what, target, when, source IP).
S10. For each security rule, write the failing test first, then the implementation.

PROCESS RULES
P1. Before coding a phase, output a plan: files to create or change, tests, security considerations. Wait for approval.
P2. After coding, run `mvn verify` (and `npm run lint` and `npm run build` for frontend work). Report results honestly, including failures.
P3. Do not add features, dependencies, or services outside the current phase. If you think one is needed, ask first.
P4. Do not silently change docs/BUILD_PLAN.md. Propose changes and wait.
P5. When unsure about a library version or API, check official documentation. Do not guess method names from older versions.
P6. After each phase, write docs/learning/phase-N.md: a plain-English walkthrough of how the phase works, the three riskiest files explained block by block, and the Explain-it-back questions for that phase from section 11.1 of the plan. Do not call the phase finished until I confirm I can answer them.
P7. When I ask why a line exists, explain it from first principles. Never answer with only: it is a best practice.