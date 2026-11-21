package com.marketscout.dashboard;

import com.marketscout.dashboard.dto.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;

@Service
public class DashboardService {

    private final JdbcTemplate jdbcTemplate;

    public DashboardService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Transactional(readOnly = true)
    public DashboardSummaryResponse getSummary(UUID workspaceId) {
        String sql = """
            SELECT
                (SELECT COUNT(*) FROM monitored_urls WHERE workspace_id = ?) AS monitored_urls,
                (SELECT COUNT(*) FROM competitors WHERE workspace_id = ?) AS competitors,
                (SELECT COUNT(*) FROM change_events WHERE workspace_id = ? AND severity = 'HIGH' AND state = 'CONFIRMED' AND detected_at >= (NOW() - INTERVAL '30 days')) AS confirmed_high_changes_30d,
                (SELECT COUNT(*) FROM change_events WHERE workspace_id = ? AND state = 'NEEDS_REVIEW') AS needs_review,
                (SELECT COUNT(*) FROM crawl_jobs WHERE workspace_id = ? AND status = 'DONE' AND created_at >= date_trunc('month', NOW())) AS crawls_this_month,
                (SELECT GREATEST(0,
                    (SELECT COUNT(*) FROM crawl_jobs WHERE workspace_id = ? AND status = 'DONE' AND created_at >= date_trunc('month', NOW()))
                    -
                    (SELECT COUNT(*) FROM crawl_snapshots WHERE workspace_id = ? AND crawled_at >= date_trunc('month', NOW()))
                )) AS unchanged_crawls
        """;

        return jdbcTemplate.queryForObject(sql, (rs, rowNum) -> new DashboardSummaryResponse(
                rs.getLong("monitored_urls"),
                rs.getLong("competitors"),
                rs.getLong("confirmed_high_changes_30d"),
                rs.getLong("needs_review"),
                rs.getLong("crawls_this_month"),
                rs.getLong("unchanged_crawls")
        ), workspaceId, workspaceId, workspaceId, workspaceId, workspaceId, workspaceId, workspaceId);
    }

    @Transactional(readOnly = true)
    public PricingMatrixResponse getPricingMatrix(UUID workspaceId) {
        String sql = """
            SELECT 
                c.id AS competitor_id,
                c.name AS competitor_name,
                c.domain AS competitor_domain,
                u.id AS url_id,
                u.url AS url_str,
                pp.id AS price_point_id,
                pp.tier_key,
                pp.tier_name,
                pp.tier_rank,
                pp.monthly_price,
                pp.annual_monthly_price,
                pp.currency,
                pp.pricing_model,
                pp.price_text,
                latest_ce.id AS latest_change_id,
                latest_ce.severity AS latest_change_severity,
                latest_ce.summary_text AS latest_change_summary,
                latest_ce.detected_at AS latest_change_detected_at
            FROM competitors c
            JOIN monitored_urls u ON u.competitor_id = c.id AND u.workspace_id = c.workspace_id
            JOIN price_points pp ON pp.snapshot_id = u.baseline_snapshot_id AND pp.monitored_url_id = u.id AND pp.workspace_id = c.workspace_id
            LEFT JOIN LATERAL (
                SELECT ce.id, ce.severity, ce.summary_text, ce.detected_at
                FROM change_events ce
                WHERE ce.monitored_url_id = u.id AND ce.workspace_id = c.workspace_id AND ce.state = 'CONFIRMED'
                ORDER BY ce.detected_at DESC, ce.id DESC
                LIMIT 1
            ) latest_ce ON true
            WHERE c.workspace_id = ?
            ORDER BY c.name ASC, pp.tier_rank ASC, pp.monthly_price ASC NULLS LAST
        """;

        Map<UUID, CompetitorPricingMatrix> compMap = new LinkedHashMap<>();

        jdbcTemplate.query(sql, rs -> {
            UUID compId = (UUID) rs.getObject("competitor_id");
            if (compId == null) return;

            CompetitorPricingMatrix comp = compMap.get(compId);
            if (comp == null) {
                String compName = rs.getString("competitor_name");
                String domain = rs.getString("competitor_domain");
                UUID urlId = (UUID) rs.getObject("url_id");
                String urlStr = rs.getString("url_str");

                UUID changeId = (UUID) rs.getObject("latest_change_id");
                LatestChangeSummary changeSummary = null;
                if (changeId != null) {
                    String sev = rs.getString("latest_change_severity");
                    String summary = rs.getString("latest_change_summary");
                    Timestamp ts = rs.getTimestamp("latest_change_detected_at");
                    changeSummary = new LatestChangeSummary(changeId, sev, summary, ts != null ? ts.toInstant() : null);
                }

                comp = new CompetitorPricingMatrix(
                        compId, compName, domain, urlId, urlStr, new ArrayList<>(), changeSummary
                );
                compMap.put(compId, comp);
            }

            UUID ppId = (UUID) rs.getObject("price_point_id");
            if (ppId != null) {
                String tierKey = rs.getString("tier_key");
                String tierName = rs.getString("tier_name");
                short tierRank = rs.getShort("tier_rank");
                BigDecimal monthly = rs.getBigDecimal("monthly_price");
                BigDecimal annual = rs.getBigDecimal("annual_monthly_price");
                String currency = rs.getString("currency");
                String pricingModel = rs.getString("pricing_model");
                String priceText = rs.getString("price_text");

                comp.tiers().add(new PricingTierMatrixItem(
                        ppId, tierKey, tierName, tierRank, monthly, annual, currency, pricingModel, priceText
                ));
            }
        }, workspaceId);

        return new PricingMatrixResponse(new ArrayList<>(compMap.values()));
    }

    @Transactional(readOnly = true)
    public PriceTrendsResponse getPriceTrends(UUID workspaceId, String rawRank, int months) {
        String rank = (rawRank != null && !rawRank.isBlank()) ? rawRank.toUpperCase(Locale.ROOT) : "ENTRY";
        if (!List.of("ENTRY", "MID", "TOP").contains(rank)) {
            rank = "ENTRY";
        }
        if (months < 1 || months > 24) {
            months = 6;
        }

        String sql = """
            SELECT 
                c.id AS competitor_id,
                c.name AS competitor_name,
                pp.snapshot_id,
                pp.tier_key,
                pp.tier_name,
                pp.tier_rank,
                pp.monthly_price,
                pp.currency,
                pp.recorded_at
            FROM price_points pp
            JOIN monitored_urls u ON pp.monitored_url_id = u.id AND u.workspace_id = pp.workspace_id
            JOIN competitors c ON u.competitor_id = c.id AND c.workspace_id = pp.workspace_id
            WHERE pp.workspace_id = ?
              AND pp.recorded_at >= (NOW() - (? || ' months')::interval)
            ORDER BY c.id ASC, pp.recorded_at ASC, pp.tier_rank ASC
        """;

        record RawTrendRow(
                UUID compId,
                String compName,
                UUID snapshotId,
                String tierName,
                short tierRank,
                BigDecimal monthlyPrice,
                String currency,
                Instant recordedAt
        ) {}

        List<RawTrendRow> rows = jdbcTemplate.query(sql, (rs, rowNum) -> {
            Timestamp ts = rs.getTimestamp("recorded_at");
            return new RawTrendRow(
                    (UUID) rs.getObject("competitor_id"),
                    rs.getString("competitor_name"),
                    (UUID) rs.getObject("snapshot_id"),
                    rs.getString("tier_name"),
                    rs.getShort("tier_rank"),
                    rs.getBigDecimal("monthly_price"),
                    rs.getString("currency"),
                    ts != null ? ts.toInstant() : Instant.now()
            );
        }, workspaceId, String.valueOf(months));

        // Group rows by competitor
        Map<UUID, String> compNames = new LinkedHashMap<>();
        Map<UUID, Map<UUID, List<RawTrendRow>>> compSnapshots = new LinkedHashMap<>();

        for (RawTrendRow r : rows) {
            compNames.put(r.compId(), r.compName());
            compSnapshots
                    .computeIfAbsent(r.compId(), k -> new LinkedHashMap<>())
                    .computeIfAbsent(r.snapshotId(), k -> new ArrayList<>())
                    .add(r);
        }

        List<CompetitorTrendSeries> seriesList = new ArrayList<>();
        final String targetRank = rank;

        for (Map.Entry<UUID, Map<UUID, List<RawTrendRow>>> compEntry : compSnapshots.entrySet()) {
            UUID compId = compEntry.getKey();
            String compName = compNames.get(compId);
            String seriesCurrency = null;
            List<PriceTrendPoint> points = new ArrayList<>();

            for (Map.Entry<UUID, List<RawTrendRow>> snapEntry : compEntry.getValue().entrySet()) {
                List<RawTrendRow> snapTiers = snapEntry.getValue();
                if (snapTiers.isEmpty()) continue;

                if (seriesCurrency == null && snapTiers.get(0).currency() != null) {
                    seriesCurrency = snapTiers.get(0).currency().trim();
                }

                // Filter tiers with valid monthly price
                List<RawTrendRow> ranked = snapTiers.stream()
                        .filter(t -> t.monthlyPrice() != null && t.tierRank() > 0)
                        .sorted(Comparator.comparingInt(RawTrendRow::tierRank))
                        .toList();

                if (ranked.isEmpty()) continue;

                RawTrendRow chosen;
                if ("TOP".equals(targetRank)) {
                    chosen = ranked.get(ranked.size() - 1);
                } else if ("MID".equals(targetRank)) {
                    int midIndex = (ranked.size() >= 3) ? (ranked.size() - 1) / 2 : 0;
                    chosen = ranked.get(midIndex);
                } else {
                    // ENTRY
                    chosen = ranked.get(0);
                }

                points.add(new PriceTrendPoint(chosen.recordedAt(), chosen.monthlyPrice(), chosen.tierName()));
            }

            seriesList.add(new CompetitorTrendSeries(compId, compName, seriesCurrency != null ? seriesCurrency : "USD", points));
        }

        return new PriceTrendsResponse(rank, months, seriesList);
    }
}
