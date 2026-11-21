package com.marketscout.alert;

import com.marketscout.change.ChangeEvent;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;

@Component
@Primary
public class DatabaseAlertOutbox implements AlertOutbox {

    private final JdbcTemplate jdbcTemplate;

    public DatabaseAlertOutbox(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    @Transactional
    public void enqueue(ChangeEvent changeEvent) {
        if (changeEvent == null || changeEvent.getId() == null || changeEvent.getWorkspaceId() == null) {
            return;
        }

        String severity = changeEvent.getSeverity() != null
                ? changeEvent.getSeverity().toUpperCase(Locale.ROOT)
                : "LOW";

        String sql = """
            INSERT INTO alert_deliveries (change_event_id, channel_id, status, attempts, next_attempt_at)
            SELECT ?, id, 'PENDING', 0, NOW()
            FROM alert_channels
            WHERE workspace_id = ?
              AND enabled = TRUE
              AND (
                  (? = 'HIGH')
                  OR (? = 'MEDIUM' AND min_severity IN ('MEDIUM', 'LOW'))
                  OR (? = 'LOW' AND min_severity = 'LOW')
              )
            ON CONFLICT (change_event_id, channel_id) DO NOTHING
        """;

        jdbcTemplate.update(sql, changeEvent.getId(), changeEvent.getWorkspaceId(), severity, severity, severity);
    }
}
