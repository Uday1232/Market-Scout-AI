package com.marketscout.crawl;

import com.marketscout.extract.LlmBudget;
import com.marketscout.tenancy.Workspace;
import com.marketscout.tenancy.WorkspaceRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Date;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;

@Service
@Primary
public class UsageService implements LlmBudget {

    public static final ThreadLocal<UUID> CURRENT_WORKSPACE = new ThreadLocal<>();

    private final JdbcTemplate jdbcTemplate;
    private final WorkspaceRepository workspaceRepository;
    private final Clock clock;

    @Value("${app.crawl.global-llm-daily-cap:300}")
    private int globalLlmDailyCap;

    public UsageService(
        JdbcTemplate jdbcTemplate,
        WorkspaceRepository workspaceRepository,
        Clock clock
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.workspaceRepository = workspaceRepository;
        this.clock = clock;
    }

    @Transactional
    public boolean tryConsumeScan(UUID workspaceId) {
        Workspace ws = workspaceRepository.findById(workspaceId)
            .orElseThrow(() -> new IllegalArgumentException("Workspace not found: " + workspaceId));
        int limit = ws.getDailyScanLimit();

        LocalDate today = LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC);

        String sql = """
            INSERT INTO usage_daily (workspace_id, day, scans, llm_calls, prompt_tokens, completion_tokens)
            VALUES (?, ?, 1, 0, 0, 0)
            ON CONFLICT (workspace_id, day) DO UPDATE
            SET scans = usage_daily.scans + 1
            WHERE usage_daily.scans < ?
            """;

        int rows = jdbcTemplate.update(sql, workspaceId, Date.valueOf(today), limit);
        return rows > 0;
    }

    @Transactional
    public boolean tryConsumeLlmCall(UUID workspaceId) {
        LocalDate today = LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC);

        // Check global daily cap
        String globalSumSql = "SELECT COALESCE(SUM(llm_calls), 0) FROM usage_daily WHERE day = ?";
        Integer globalTotal = jdbcTemplate.queryForObject(globalSumSql, Integer.class, Date.valueOf(today));
        if (globalTotal != null && globalTotal >= globalLlmDailyCap) {
            return false;
        }

        Workspace ws = workspaceRepository.findById(workspaceId)
            .orElseThrow(() -> new IllegalArgumentException("Workspace not found: " + workspaceId));
        int limit = ws.getDailyLlmCallLimit();

        String sql = """
            INSERT INTO usage_daily (workspace_id, day, scans, llm_calls, prompt_tokens, completion_tokens)
            VALUES (?, ?, 0, 1, 0, 0)
            ON CONFLICT (workspace_id, day) DO UPDATE
            SET llm_calls = usage_daily.llm_calls + 1
            WHERE usage_daily.llm_calls < ?
            """;

        int rows = jdbcTemplate.update(sql, workspaceId, Date.valueOf(today), limit);
        return rows > 0;
    }

    @Transactional(readOnly = true)
    public boolean hasAvailableLlmBudget(UUID workspaceId) {
        LocalDate today = LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC);

        // Check global daily cap
        String globalSumSql = "SELECT COALESCE(SUM(llm_calls), 0) FROM usage_daily WHERE day = ?";
        Integer globalTotal = jdbcTemplate.queryForObject(globalSumSql, Integer.class, Date.valueOf(today));
        if (globalTotal != null && globalTotal >= globalLlmDailyCap) {
            return false;
        }

        Workspace ws = workspaceRepository.findById(workspaceId)
            .orElseThrow(() -> new IllegalArgumentException("Workspace not found: " + workspaceId));
        int limit = ws.getDailyLlmCallLimit();

        String wsSql = "SELECT COALESCE(llm_calls, 0) FROM usage_daily WHERE workspace_id = ? AND day = ?";
        var list = jdbcTemplate.query(wsSql, (rs, rowNum) -> rs.getInt(1), workspaceId, Date.valueOf(today));
        int wsTotal = list.isEmpty() ? 0 : list.get(0);
        return wsTotal < limit;
    }

    @Transactional
    public void recordTokens(UUID workspaceId, long promptTokens, long completionTokens) {
        LocalDate today = LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC);

        String sql = """
            UPDATE usage_daily
            SET prompt_tokens = prompt_tokens + ?, completion_tokens = completion_tokens + ?
            WHERE workspace_id = ? AND day = ?
            """;
        jdbcTemplate.update(sql, promptTokens, completionTokens, workspaceId, Date.valueOf(today));
    }

    @Override
    public boolean tryConsume() {
        UUID wsId = CURRENT_WORKSPACE.get();
        if (wsId != null) {
            return tryConsumeLlmCall(wsId);
        }
        return true;
    }
}
