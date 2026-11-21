package com.marketscout.alert;

import com.marketscout.change.ChangeEvent;
import com.marketscout.change.ChangeEventRepository;
import com.marketscout.competitor.Competitor;
import com.marketscout.competitor.CompetitorRepository;
import com.marketscout.competitor.MonitoredUrl;
import com.marketscout.competitor.MonitoredUrlRepository;
import com.marketscout.fetch.SafeHttpClient;
import com.marketscout.fetch.WebhookUrlPolicy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Component
public class AlertDispatcher {

    private static final Logger log = LoggerFactory.getLogger(AlertDispatcher.class);

    private final JdbcTemplate jdbcTemplate;
    private final AlertDeliveryRepository deliveryRepository;
    private final AlertChannelRepository channelRepository;
    private final ChangeEventRepository changeEventRepository;
    private final MonitoredUrlRepository monitoredUrlRepository;
    private final CompetitorRepository competitorRepository;
    private final CryptoService cryptoService;
    private final WebhookUrlPolicy webhookUrlPolicy;
    private final SafeHttpClient safeHttpClient;
    private final AlertMessageBuilder alertMessageBuilder;
    private final Clock clock;
    private final TransactionTemplate transactionTemplate;
    private final String appOrigin;

    public AlertDispatcher(
            JdbcTemplate jdbcTemplate,
            AlertDeliveryRepository deliveryRepository,
            AlertChannelRepository channelRepository,
            ChangeEventRepository changeEventRepository,
            MonitoredUrlRepository monitoredUrlRepository,
            CompetitorRepository competitorRepository,
            CryptoService cryptoService,
            WebhookUrlPolicy webhookUrlPolicy,
            SafeHttpClient safeHttpClient,
            AlertMessageBuilder alertMessageBuilder,
            Clock clock,
            PlatformTransactionManager transactionManager,
            @Value("${app.origin}") String appOrigin
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.deliveryRepository = deliveryRepository;
        this.channelRepository = channelRepository;
        this.changeEventRepository = changeEventRepository;
        this.monitoredUrlRepository = monitoredUrlRepository;
        this.competitorRepository = competitorRepository;
        this.cryptoService = cryptoService;
        this.webhookUrlPolicy = webhookUrlPolicy;
        this.safeHttpClient = safeHttpClient;
        this.alertMessageBuilder = alertMessageBuilder;
        this.clock = clock;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.appOrigin = appOrigin;
    }

    @Scheduled(fixedDelayString = "${app.alert.dispatch-interval-ms:5000}")
    public void dispatchDueDeliveries() {
        Instant now = clock.instant();

        List<UUID> dueIds = transactionTemplate.execute(status -> {
            String sql = """
                    SELECT id FROM alert_deliveries
                    WHERE status = 'PENDING' AND next_attempt_at <= ?
                    ORDER BY next_attempt_at ASC
                    LIMIT 20
                    FOR UPDATE SKIP LOCKED
                    """;
            return jdbcTemplate.query(
                    sql,
                    (rs, rowNum) -> rs.getObject("id", UUID.class),
                    Timestamp.from(now)
            );
        });

        if (dueIds == null || dueIds.isEmpty()) {
            return;
        }

        for (UUID deliveryId : dueIds) {
            dispatchSingleDelivery(deliveryId);
        }
    }

    private void dispatchSingleDelivery(UUID deliveryId) {
        transactionTemplate.executeWithoutResult(txStatus -> {
            AlertDelivery delivery = deliveryRepository.findById(deliveryId).orElse(null);
            if (delivery == null || !"PENDING".equals(delivery.getStatus())) {
                return;
            }

            int attempts = delivery.getAttempts() + 1;
            delivery.setAttempts(attempts);

            AlertChannel channel = channelRepository.findById(delivery.getChannelId()).orElse(null);
            if (channel == null || !channel.isEnabled()) {
                delivery.setStatus("FAILED");
                delivery.setLastErrorCode("CHANNEL_INACTIVE");
                deliveryRepository.save(delivery);
                log.info("Alert delivery processed: deliveryId={}, status={}", delivery.getId(), 0);
                return;
            }

            ChangeEvent event = changeEventRepository.findById(delivery.getChangeEventId()).orElse(null);
            if (event == null) {
                delivery.setStatus("FAILED");
                delivery.setLastErrorCode("EVENT_NOT_FOUND");
                deliveryRepository.save(delivery);
                log.info("Alert delivery processed: deliveryId={}, status={}", delivery.getId(), 0);
                return;
            }

            String competitorName = "Competitor";
            if (event.getMonitoredUrlId() != null) {
                var urlOpt = monitoredUrlRepository.findById(event.getMonitoredUrlId());
                if (urlOpt.isPresent() && urlOpt.get().getCompetitorId() != null) {
                    var compOpt = competitorRepository.findById(urlOpt.get().getCompetitorId());
                    if (compOpt.isPresent()) {
                        competitorName = compOpt.get().getName();
                    }
                }
            }

            String decryptedUrl;
            try {
                decryptedUrl = cryptoService.decrypt(channel.getWebhookUrlEnc());
                webhookUrlPolicy.validate(decryptedUrl);
            } catch (Exception e) {
                delivery.setStatus("FAILED");
                delivery.setLastErrorCode("URL_BLOCKED");
                deliveryRepository.save(delivery);
                log.info("Alert delivery processed: deliveryId={}, status={}", delivery.getId(), 422);
                return;
            }

            String payload = "SLACK".equalsIgnoreCase(channel.getType())
                    ? alertMessageBuilder.buildSlackPayload(event, competitorName, appOrigin)
                    : alertMessageBuilder.buildDiscordPayload(event, competitorName, appOrigin);

            int statusCode;
            try {
                statusCode = safeHttpClient.postJson(decryptedUrl, payload);
            } catch (Exception e) {
                statusCode = -1;
            }

            if (statusCode >= 200 && statusCode < 300) {
                delivery.setStatus("SENT");
                delivery.setSentAt(clock.instant());
                delivery.setLastErrorCode(null);
            } else if (statusCode >= 300 && statusCode < 500 && statusCode != 429) {
                delivery.setStatus("FAILED");
                delivery.setLastErrorCode("HTTP_" + statusCode);
            } else {
                // 429, 5xx, or network/timeout (-1)
                String errorCode = statusCode == -1 ? "TIMEOUT" : "HTTP_" + statusCode;
                if (attempts >= 5) {
                    delivery.setStatus("FAILED");
                    delivery.setLastErrorCode(errorCode);
                } else {
                    delivery.setStatus("PENDING");
                    delivery.setNextAttemptAt(clock.instant().plus(getBackoffDuration(attempts)));
                    delivery.setLastErrorCode(errorCode);
                }
            }

            deliveryRepository.save(delivery);
            log.info("Alert delivery processed: deliveryId={}, status={}", delivery.getId(), statusCode);
        });
    }

    private Duration getBackoffDuration(int attempts) {
        return switch (attempts) {
            case 1 -> Duration.ofSeconds(30);
            case 2 -> Duration.ofMinutes(2);
            case 3 -> Duration.ofMinutes(10);
            default -> Duration.ofHours(1);
        };
    }
}
