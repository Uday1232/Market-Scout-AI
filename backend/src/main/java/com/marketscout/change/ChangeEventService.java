package com.marketscout.change;

import com.marketscout.alert.AlertOutbox;
import com.marketscout.common.audit.AuditLogger;
import com.marketscout.common.error.ResourceNotFoundException;
import com.marketscout.competitor.MonitoredUrl;
import com.marketscout.competitor.MonitoredUrlRepository;
import com.marketscout.crawl.CrawlSnapshot;
import com.marketscout.crawl.CrawlSnapshotRepository;
import com.marketscout.change.dto.*;
import com.marketscout.dashboard.PricePoint;
import com.marketscout.dashboard.PricePointRepository;
import com.marketscout.extract.NormalizedSnapshot;
import com.marketscout.extract.NormalizedTier;
import com.marketscout.extract.PricingSnapshot;
import com.marketscout.extract.TierNormalizer;
import com.marketscout.security.AuthenticatedUser;
import com.marketscout.security.DemoWorkspaceReadOnlyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;

@Service
public class ChangeEventService {

    private final ChangeEventRepository changeEventRepository;
    private final MonitoredUrlRepository monitoredUrlRepository;
    private final CrawlSnapshotRepository crawlSnapshotRepository;
    private final PricePointRepository pricePointRepository;
    private final TierNormalizer tierNormalizer;
    private final AlertOutbox alertOutbox;
    private final AuditLogger auditLogger;
    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;

    public ChangeEventService(
            ChangeEventRepository changeEventRepository,
            MonitoredUrlRepository monitoredUrlRepository,
            CrawlSnapshotRepository crawlSnapshotRepository,
            PricePointRepository pricePointRepository,
            TierNormalizer tierNormalizer,
            AlertOutbox alertOutbox,
            AuditLogger auditLogger,
            JdbcTemplate jdbcTemplate,
            ObjectMapper objectMapper
    ) {
        this.changeEventRepository = changeEventRepository;
        this.monitoredUrlRepository = monitoredUrlRepository;
        this.crawlSnapshotRepository = crawlSnapshotRepository;
        this.pricePointRepository = pricePointRepository;
        this.tierNormalizer = tierNormalizer;
        this.alertOutbox = alertOutbox;
        this.auditLogger = auditLogger;
        this.jdbcTemplate = jdbcTemplate;
        this.objectMapper = objectMapper;
    }

    @Transactional(readOnly = true)
    public PagedChangeEventsResponse getFeed(
            UUID workspaceId,
            String severity,
            List<String> states,
            Boolean unreadOnly,
            String cursor,
            int limit
    ) {
        if (limit < 1 || limit > 50) {
            limit = 20;
        }

        List<String> effectiveStates = (states != null && !states.isEmpty())
                ? states
                : List.of("CONFIRMED", "NEEDS_REVIEW");

        Instant cursorTime = null;
        UUID cursorId = null;

        if (cursor != null && !cursor.isBlank()) {
            try {
                String decoded = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8);
                String[] parts = decoded.split("\\|");
                if (parts.length != 2) {
                    throw new InvalidCursorException("Malformed cursor");
                }
                cursorTime = Instant.parse(parts[0]);
                cursorId = UUID.fromString(parts[1]);
            } catch (Exception e) {
                throw new InvalidCursorException("Invalid pagination cursor: " + e.getMessage());
            }
        }

        StringBuilder sql = new StringBuilder("""
            SELECT ce.id, ce.monitored_url_id, u.url, c.name AS competitor_name, ce.severity, ce.state,
                   ce.anomaly_reasons, ce.summary_text, ce.is_read, ce.detected_at, ce.confirmed_at
            FROM change_events ce
            JOIN monitored_urls u ON ce.monitored_url_id = u.id AND u.workspace_id = ce.workspace_id
            JOIN competitors c ON u.competitor_id = c.id AND c.workspace_id = ce.workspace_id
            WHERE ce.workspace_id = ?
        """);
        List<Object> params = new ArrayList<>();
        params.add(workspaceId);

        if (severity != null && !severity.isBlank()) {
            sql.append(" AND ce.severity = ?");
            params.add(severity);
        }

        if (effectiveStates != null && !effectiveStates.isEmpty()) {
            String placeholders = String.join(",", Collections.nCopies(effectiveStates.size(), "?"));
            sql.append(" AND ce.state IN (").append(placeholders).append(")");
            params.addAll(effectiveStates);
        }

        if (Boolean.TRUE.equals(unreadOnly)) {
            sql.append(" AND ce.is_read = FALSE");
        }

        if (cursorTime != null && cursorId != null) {
            sql.append(" AND (ce.detected_at < ? OR (ce.detected_at = ? AND ce.id < ?))");
            params.add(Timestamp.from(cursorTime));
            params.add(Timestamp.from(cursorTime));
            params.add(cursorId);
        }

        sql.append(" ORDER BY ce.detected_at DESC, ce.id DESC LIMIT ?");
        params.add(limit + 1);

        List<ChangeEventSummaryResponse> rows = jdbcTemplate.query(
                sql.toString(),
                (rs, rowNum) -> {
                    UUID id = (UUID) rs.getObject("id");
                    UUID urlId = (UUID) rs.getObject("monitored_url_id");
                    String url = rs.getString("url");
                    String competitorName = rs.getString("competitor_name");
                    String sev = rs.getString("severity");
                    String state = rs.getString("state");
                    String anomalyReasonsRaw = rs.getString("anomaly_reasons");
                    List<String> anomalyReasons = parseJsonList(anomalyReasonsRaw);
                    String summary = rs.getString("summary_text");
                    boolean read = rs.getBoolean("is_read");
                    Timestamp detTs = rs.getTimestamp("detected_at");
                    Instant detectedAt = detTs != null ? detTs.toInstant() : Instant.now();
                    Timestamp confTs = rs.getTimestamp("confirmed_at");
                    Instant confirmedAt = confTs != null ? confTs.toInstant() : null;

                    return new ChangeEventSummaryResponse(
                            id, urlId, url, competitorName, sev, state, anomalyReasons, summary, read, detectedAt, confirmedAt
                    );
                },
                params.toArray()
        );

        boolean hasMore = rows.size() > limit;
        List<ChangeEventSummaryResponse> items = hasMore ? rows.subList(0, limit) : rows;

        String nextCursor = null;
        if (hasMore && !items.isEmpty()) {
            ChangeEventSummaryResponse last = items.get(items.size() - 1);
            String raw = last.detectedAt().toString() + "|" + last.id().toString();
            nextCursor = Base64.getUrlEncoder().withoutPadding().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
        }

        return new PagedChangeEventsResponse(items, nextCursor, hasMore);
    }

    @Transactional(readOnly = true)
    public ChangeEventDetailResponse getDetail(UUID workspaceId, UUID eventId) {
        ChangeEvent event = changeEventRepository.findByIdAndWorkspaceId(eventId, workspaceId)
                .orElseThrow(() -> new ResourceNotFoundException("Change event not found"));

        MonitoredUrl url = monitoredUrlRepository.findByIdAndWorkspaceId(event.getMonitoredUrlId(), workspaceId)
                .orElseThrow(() -> new ResourceNotFoundException("Monitored URL not found"));

        String competitorName = jdbcTemplate.queryForObject(
                "SELECT name FROM competitors WHERE id = ? AND workspace_id = ?",
                String.class,
                url.getCompetitorId(), workspaceId
        );

        Instant prevTime = null;
        if (event.getPreviousSnapshotId() != null) {
            prevTime = crawlSnapshotRepository.findById(event.getPreviousSnapshotId())
                    .map(CrawlSnapshot::getCrawledAt)
                    .orElse(null);
        }

        Instant currTime = crawlSnapshotRepository.findById(event.getCurrentSnapshotId())
                .map(CrawlSnapshot::getCrawledAt)
                .orElse(null);

        Object diffPayloadObj = null;
        try {
            if (event.getDiffPayload() != null && !event.getDiffPayload().isBlank()) {
                diffPayloadObj = objectMapper.readValue(event.getDiffPayload(), Object.class);
            }
        } catch (Exception e) {
            diffPayloadObj = event.getDiffPayload();
        }

        return new ChangeEventDetailResponse(
                event.getId(),
                event.getMonitoredUrlId(),
                url.getUrl(),
                competitorName != null ? competitorName : "Unknown",
                event.getPreviousSnapshotId(),
                prevTime,
                event.getCurrentSnapshotId(),
                currTime,
                event.getSeverity(),
                event.getState(),
                parseJsonList(event.getAnomalyReasons()),
                event.getSummaryText(),
                diffPayloadObj,
                event.isRead(),
                event.getDetectedAt(),
                event.getConfirmedAt(),
                event.getReviewedBy(),
                event.getReviewedAt()
        );
    }

    @Transactional
    public void markAsRead(UUID workspaceId, UUID eventId, boolean isDemo) {
        if (isDemo) {
            throw new DemoWorkspaceReadOnlyException("Demo workspace users cannot modify change events");
        }

        ChangeEvent event = changeEventRepository.findByIdAndWorkspaceId(eventId, workspaceId)
                .orElseThrow(() -> new ResourceNotFoundException("Change event not found"));

        event.setRead(true);
        changeEventRepository.save(event);
    }

    @Transactional
    public ChangeEventDetailResponse reviewEvent(
            UUID workspaceId,
            UUID eventId,
            ReviewDecisionRequest request,
            AuthenticatedUser caller,
            String ip
    ) {
        if (caller.demoWorkspace()) {
            throw new DemoWorkspaceReadOnlyException("Demo workspace users cannot review change events");
        }

        ChangeEvent event = changeEventRepository.findByIdAndWorkspaceId(eventId, workspaceId)
                .orElseThrow(() -> new ResourceNotFoundException("Change event not found"));

        if (!"NEEDS_REVIEW".equals(event.getState())) {
            throw new StaleEventException("Event is not in NEEDS_REVIEW state: " + event.getState());
        }

        String decision = request.decision() != null ? request.decision().toUpperCase(Locale.ROOT) : "";
        if (!"ACCEPT".equals(decision) && !"DISMISS".equals(decision)) {
            throw new IllegalArgumentException("Decision must be ACCEPT or DISMISS");
        }

        MonitoredUrl url = monitoredUrlRepository.findByIdAndWorkspaceId(event.getMonitoredUrlId(), workspaceId)
                .orElseThrow(() -> new ResourceNotFoundException("Monitored URL not found"));

        // Stale baseline check: URL's current baseline must still equal event's previous snapshot
        if (!Objects.equals(url.getBaselineSnapshotId(), event.getPreviousSnapshotId())) {
            throw new StaleEventException("Baseline snapshot has changed since event was detected");
        }

        CrawlSnapshot currentSnap = crawlSnapshotRepository.findById(event.getCurrentSnapshotId())
                .orElseThrow(() -> new ResourceNotFoundException("Current snapshot not found: " + event.getCurrentSnapshotId()));

        Instant now = Instant.now();

        if ("ACCEPT".equals(decision)) {
            // 1. Advance baseline
            url.setBaselineSnapshotId(event.getCurrentSnapshotId());
            url.setStatus("SUCCESS");
            monitoredUrlRepository.save(url);

            // 2. Write price points
            try {
                PricingSnapshot pricingSnapshot = objectMapper.readValue(currentSnap.getExtractedData(), PricingSnapshot.class);
                NormalizedSnapshot normalized = tierNormalizer.normalize(pricingSnapshot);

                if (normalized != null && normalized.tiers() != null) {
                    List<PricePoint> pricePoints = new ArrayList<>();
                    for (NormalizedTier tier : normalized.tiers()) {
                        PricePoint pp = new PricePoint();
                        pp.setSnapshotId(currentSnap.getId());
                        pp.setMonitoredUrlId(url.getId());
                        pp.setWorkspaceId(workspaceId);
                        pp.setTierKey(tier.tierKey());
                        pp.setTierName(tier.rawTier().name());
                        pp.setTierRank((short) (tier.tierRank() != null ? tier.tierRank() : 0));
                        pp.setMonthlyPrice(tier.rawTier().monthlyPrice());
                        pp.setAnnualMonthlyPrice(tier.rawTier().annualMonthlyPrice());
                        pp.setCurrency(pricingSnapshot.currency());
                        pp.setPricingModel(tier.rawTier().pricingModel() != null ? tier.rawTier().pricingModel().name() : "FLAT");
                        pp.setPriceText(tier.rawTier().priceText());
                        pp.setRecordedAt(now);
                        pricePoints.add(pp);
                    }
                    pricePointRepository.saveAll(pricePoints);
                }
            } catch (Exception e) {
                throw new IllegalStateException("Failed to parse extracted data from snapshot: " + e.getMessage(), e);
            }

            // 3. Mark event confirmed
            event.setState("CONFIRMED");
            event.setConfirmedAt(now);
            event.setReviewedBy(caller.userId());
            event.setReviewedAt(now);
            changeEventRepository.save(event);

            // 4. Alert outbox
            alertOutbox.enqueue(event);

            // 5. Audit log
            auditLogger.log(workspaceId, caller.userId(), "CHANGE_EVENT_ACCEPT", "CHANGE_EVENT", event.getId().toString(), ip,
                    Map.of("decision", "ACCEPT", "urlId", url.getId().toString()));
        } else {
            // DISMISS
            event.setState("DISMISSED");
            event.setReviewedBy(caller.userId());
            event.setReviewedAt(now);
            changeEventRepository.save(event);

            url.setDismissedContentHash(currentSnap.getContentHash());
            url.setStatus("SUCCESS");
            monitoredUrlRepository.save(url);

            auditLogger.log(workspaceId, caller.userId(), "CHANGE_EVENT_DISMISS", "CHANGE_EVENT", event.getId().toString(), ip,
                    Map.of("decision", "DISMISS", "urlId", url.getId().toString()));
        }

        return getDetail(workspaceId, eventId);
    }

    @SuppressWarnings("unchecked")
    private List<String> parseJsonList(String json) {
        if (json == null || json.isBlank()) return List.of();
        try {
            return objectMapper.readValue(json, List.class);
        } catch (Exception e) {
            return List.of();
        }
    }
}
