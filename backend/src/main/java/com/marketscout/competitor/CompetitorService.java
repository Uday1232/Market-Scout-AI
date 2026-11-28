package com.marketscout.competitor;

import com.marketscout.common.audit.AuditLogger;
import com.marketscout.common.error.LimitExceededException;
import com.marketscout.common.error.ResourceNotFoundException;
import com.marketscout.competitor.dto.*;
import com.marketscout.fetch.UrlBlockedException;
import com.marketscout.fetch.UrlPolicy;
import com.marketscout.fetch.ValidatingDnsResolver;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.UnknownHostException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;

@Service
public class CompetitorService {

    private static final int MAX_COMPETITORS_PER_WORKSPACE = 10;
    private static final int MAX_URLS_PER_WORKSPACE = 20;

    private final CompetitorRepository competitorRepository;
    private final MonitoredUrlRepository monitoredUrlRepository;
    private final UrlPolicy urlPolicy;
    private final ValidatingDnsResolver validatingDnsResolver;
    private final AuditLogger auditLogger;
    private final JdbcTemplate jdbcTemplate;

    public CompetitorService(
            CompetitorRepository competitorRepository,
            MonitoredUrlRepository monitoredUrlRepository,
            UrlPolicy urlPolicy,
            ValidatingDnsResolver validatingDnsResolver,
            AuditLogger auditLogger,
            JdbcTemplate jdbcTemplate
    ) {
        this.competitorRepository = competitorRepository;
        this.monitoredUrlRepository = monitoredUrlRepository;
        this.urlPolicy = urlPolicy;
        this.validatingDnsResolver = validatingDnsResolver;
        this.auditLogger = auditLogger;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Transactional
    public CompetitorResponse createCompetitor(UUID workspaceId, CreateCompetitorRequest request, UUID userId, String ip) {
        if (request.name() == null || request.name().isBlank()) {
            throw new IllegalArgumentException("Competitor name is required");
        }
        if (request.domain() == null || request.domain().isBlank()) {
            throw new IllegalArgumentException("Competitor domain is required");
        }

        long count = competitorRepository.countByWorkspaceId(workspaceId);
        if (count >= MAX_COMPETITORS_PER_WORKSPACE) {
            throw new LimitExceededException("Competitor limit reached (maximum " + MAX_COMPETITORS_PER_WORKSPACE + " per workspace)");
        }

        String domain = request.domain().toLowerCase(Locale.ROOT).trim();
        if (domain.startsWith("http://") || domain.startsWith("https://")) {
            domain = domain.replaceFirst("^https?://", "");
        }
        if (domain.contains("/")) {
            domain = domain.substring(0, domain.indexOf('/'));
        }

        if (competitorRepository.findByWorkspaceIdAndDomain(workspaceId, domain).isPresent()) {
            throw new IllegalArgumentException("Competitor with domain " + domain + " already exists in this workspace");
        }

        Competitor competitor = new Competitor(workspaceId, request.name().trim(), domain);
        competitor = competitorRepository.save(competitor);

        auditLogger.log(workspaceId, userId, "COMPETITOR_CREATE", "COMPETITOR", competitor.getId().toString(), ip,
                Map.of("name", competitor.getName(), "domain", competitor.getDomain()));

        return new CompetitorResponse(competitor.getId(), competitor.getName(), competitor.getDomain(), competitor.getCreatedAt());
    }

    @Transactional
    public void deleteCompetitor(UUID workspaceId, UUID competitorId, UUID userId, String ip) {
        Competitor competitor = competitorRepository.findByIdAndWorkspaceId(competitorId, workspaceId)
                .orElseThrow(() -> new ResourceNotFoundException("Competitor not found"));

        competitorRepository.delete(competitor);

        auditLogger.log(workspaceId, userId, "COMPETITOR_DELETE", "COMPETITOR", competitorId.toString(), ip,
                Map.of("name", competitor.getName(), "domain", competitor.getDomain()));
    }

    @Transactional
    public MonitoredUrlResponse createUrl(UUID workspaceId, UUID competitorId, CreateMonitoredUrlRequest request, UUID userId, String ip) {
        Competitor competitor = competitorRepository.findByIdAndWorkspaceId(competitorId, workspaceId)
                .orElseThrow(() -> new ResourceNotFoundException("Competitor not found"));

        if (request.url() == null || request.url().isBlank()) {
            throw new IllegalArgumentException("URL is required");
        }

        long urlCount = monitoredUrlRepository.countByWorkspaceId(workspaceId);
        if (urlCount >= MAX_URLS_PER_WORKSPACE) {
            throw new LimitExceededException("Monitored URL limit reached (maximum " + MAX_URLS_PER_WORKSPACE + " per workspace)");
        }

        // 1. SSRF & URL Policy validation
        UrlPolicy.ValidatedUrl validated = urlPolicy.validate(request.url());

        // 2. DNS resolution check
        try {
            validatingDnsResolver.resolve(validated.host());
        } catch (UnknownHostException e) {
            throw new UrlBlockedException("Unable to resolve host: " + validated.host());
        }

        // 3. Domain match check (URL host must equal competitor domain or be a subdomain of it)
        String compDomain = competitor.getDomain().toLowerCase(Locale.ROOT).trim();
        if (compDomain.contains(":")) {
            compDomain = compDomain.substring(0, compDomain.indexOf(':'));
        }
        String urlHost = validated.host().toLowerCase(Locale.ROOT).trim();
        if (!urlHost.equals(compDomain) && !urlHost.endsWith("." + compDomain)) {
            throw new UrlBlockedException("URL host [" + urlHost + "] does not match competitor domain [" + compDomain + "]");
        }

        // 4. Duplicate check
        if (monitoredUrlRepository.findByCompetitorIdAndUrl(competitorId, validated.normalizedUrl()).isPresent()) {
            throw new IllegalArgumentException("URL is already monitored for this competitor");
        }

        String scanFreq = (request.scanFrequency() != null && !request.scanFrequency().isBlank())
                ? request.scanFrequency().toUpperCase(Locale.ROOT)
                : "DAILY";
        if (!List.of("DAILY", "WEEKLY", "ON_DEMAND").contains(scanFreq)) {
            throw new IllegalArgumentException("Invalid scan frequency: " + scanFreq);
        }

        MonitoredUrl monitoredUrl = new MonitoredUrl();
        monitoredUrl.setCompetitorId(competitorId);
        monitoredUrl.setWorkspaceId(workspaceId);
        monitoredUrl.setUrl(validated.normalizedUrl());
        monitoredUrl.setPageType("PRICING");
        monitoredUrl.setScanFrequency(scanFreq);
        monitoredUrl.setActive(true);
        monitoredUrl.setStatus("PENDING");

        monitoredUrl = monitoredUrlRepository.save(monitoredUrl);

        auditLogger.log(workspaceId, userId, "URL_CREATE", "MONITORED_URL", monitoredUrl.getId().toString(), ip,
                Map.of("competitorId", competitorId.toString(), "url", monitoredUrl.getUrl()));

        return toUrlResponse(monitoredUrl);
    }

    @Transactional
    public MonitoredUrlResponse updateUrl(UUID workspaceId, UUID urlId, UpdateMonitoredUrlRequest request, UUID userId, String ip) {
        MonitoredUrl monitoredUrl = monitoredUrlRepository.findByIdAndWorkspaceId(urlId, workspaceId)
                .orElseThrow(() -> new ResourceNotFoundException("Monitored URL not found"));

        if (request.scanFrequency() != null && !request.scanFrequency().isBlank()) {
            String freq = request.scanFrequency().toUpperCase(Locale.ROOT);
            if (!List.of("DAILY", "WEEKLY", "ON_DEMAND").contains(freq)) {
                throw new IllegalArgumentException("Invalid scan frequency: " + freq);
            }
            monitoredUrl.setScanFrequency(freq);
        }

        if (request.isActive() != null) {
            monitoredUrl.setActive(request.isActive());
        }

        monitoredUrl = monitoredUrlRepository.save(monitoredUrl);

        auditLogger.log(workspaceId, userId, "URL_UPDATE", "MONITORED_URL", urlId.toString(), ip,
                Map.of("scanFrequency", monitoredUrl.getScanFrequency(), "isActive", String.valueOf(monitoredUrl.isActive())));

        return toUrlResponse(monitoredUrl);
    }

    @Transactional
    public void deleteUrl(UUID workspaceId, UUID urlId, UUID userId, String ip) {
        MonitoredUrl monitoredUrl = monitoredUrlRepository.findByIdAndWorkspaceId(urlId, workspaceId)
                .orElseThrow(() -> new ResourceNotFoundException("Monitored URL not found"));

        monitoredUrlRepository.delete(monitoredUrl);

        auditLogger.log(workspaceId, userId, "URL_DELETE", "MONITORED_URL", urlId.toString(), ip,
                Map.of("url", monitoredUrl.getUrl()));
    }

    @Transactional(readOnly = true)
    public List<CompetitorWithUrlsResponse> getCompetitorsWithUrls(UUID workspaceId) {
        String sql = """
            SELECT c.id AS comp_id, c.name AS comp_name, c.domain AS comp_domain, c.created_at AS comp_created_at,
                   u.id AS url_id, u.url AS url_val, u.scan_frequency AS url_freq, u.is_active AS url_active,
                   u.status AS url_status, u.last_crawled_at AS url_last_crawled, u.next_scan_at AS url_next_scan
            FROM competitors c
            LEFT JOIN monitored_urls u ON c.id = u.competitor_id AND u.workspace_id = c.workspace_id
            WHERE c.workspace_id = ?
            ORDER BY c.created_at ASC, u.created_at ASC
        """;

        Map<UUID, CompetitorWithUrlsResponse> compMap = new LinkedHashMap<>();

        jdbcTemplate.query(sql, rs -> {
            UUID compId = (UUID) rs.getObject("comp_id");
            if (compId == null) return;

            CompetitorWithUrlsResponse comp = compMap.get(compId);
            if (comp == null) {
                String name = rs.getString("comp_name");
                String domain = rs.getString("comp_domain");
                Timestamp createdAtTs = rs.getTimestamp("comp_created_at");
                Instant createdAt = createdAtTs != null ? createdAtTs.toInstant() : Instant.now();
                comp = new CompetitorWithUrlsResponse(compId, name, domain, createdAt, new ArrayList<>());
                compMap.put(compId, comp);
            }

            UUID urlId = (UUID) rs.getObject("url_id");
            if (urlId != null) {
                String urlVal = rs.getString("url_val");
                String urlFreq = rs.getString("url_freq");
                boolean urlActive = rs.getBoolean("url_active");
                String urlStatus = rs.getString("url_status");
                Timestamp lastCrawledTs = rs.getTimestamp("url_last_crawled");
                Instant lastCrawled = lastCrawledTs != null ? lastCrawledTs.toInstant() : null;
                Timestamp nextScanTs = rs.getTimestamp("url_next_scan");
                Instant nextScan = nextScanTs != null ? nextScanTs.toInstant() : null;

                comp.urls().add(new MonitoredUrlSummaryResponse(
                        urlId, urlVal, urlFreq, urlActive, urlStatus, lastCrawled, nextScan
                ));
            }
        }, workspaceId);

        return new ArrayList<>(compMap.values());
    }

    private MonitoredUrlResponse toUrlResponse(MonitoredUrl url) {
        return new MonitoredUrlResponse(
                url.getId(),
                url.getCompetitorId(),
                url.getUrl(),
                url.getPageType(),
                url.getScanFrequency(),
                url.isActive(),
                url.getStatus(),
                url.getLastCrawledAt(),
                url.getNextScanAt(),
                url.getCreatedAt()
        );
    }
}
