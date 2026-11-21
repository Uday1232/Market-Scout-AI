package com.marketscout.alert;

import com.marketscout.alert.dto.*;
import com.marketscout.common.audit.AuditLogger;
import com.marketscout.common.error.LimitExceededException;
import com.marketscout.common.error.ResourceNotFoundException;
import com.marketscout.fetch.SafeHttpClient;
import com.marketscout.fetch.WebhookUrlPolicy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
public class AlertChannelService {

    private final AlertChannelRepository channelRepository;
    private final CryptoService cryptoService;
    private final WebhookUrlPolicy webhookUrlPolicy;
    private final SafeHttpClient safeHttpClient;
    private final AlertMessageBuilder alertMessageBuilder;
    private final AlertChannelTestRateLimiter rateLimiter;
    private final AuditLogger auditLogger;
    private final String appOrigin;

    public AlertChannelService(
            AlertChannelRepository channelRepository,
            CryptoService cryptoService,
            WebhookUrlPolicy webhookUrlPolicy,
            SafeHttpClient safeHttpClient,
            AlertMessageBuilder alertMessageBuilder,
            AlertChannelTestRateLimiter rateLimiter,
            AuditLogger auditLogger,
            @Value("${app.origin}") String appOrigin
    ) {
        this.channelRepository = channelRepository;
        this.cryptoService = cryptoService;
        this.webhookUrlPolicy = webhookUrlPolicy;
        this.safeHttpClient = safeHttpClient;
        this.alertMessageBuilder = alertMessageBuilder;
        this.rateLimiter = rateLimiter;
        this.auditLogger = auditLogger;
        this.appOrigin = appOrigin;
    }

    @Transactional(readOnly = true)
    public List<AlertChannelResponse> getChannels(UUID workspaceId) {
        List<AlertChannel> channels = channelRepository.findAllByWorkspaceId(workspaceId);
        return channels.stream()
                .map(this::toResponse)
                .toList();
    }

    @Transactional
    public AlertChannelResponse createChannel(UUID workspaceId, CreateAlertChannelRequest request, UUID userId, String ip) {
        if (channelRepository.countByWorkspaceId(workspaceId) >= 5) {
            throw new LimitExceededException("Maximum 5 alert channels allowed per workspace");
        }

        if (request.type() == null || (!request.type().equalsIgnoreCase("SLACK") && !request.type().equalsIgnoreCase("DISCORD"))) {
            throw new IllegalArgumentException("Channel type must be SLACK or DISCORD");
        }
        String type = request.type().toUpperCase(Locale.ROOT);

        if (request.label() == null || request.label().isBlank() || request.label().length() > 80) {
            throw new IllegalArgumentException("Channel label is required and must not exceed 80 characters");
        }
        String label = request.label().trim();

        String minSeverity = request.minSeverity() != null && !request.minSeverity().isBlank()
                ? request.minSeverity().toUpperCase(Locale.ROOT)
                : "HIGH";
        if (!Set.of("HIGH", "MEDIUM", "LOW").contains(minSeverity)) {
            throw new IllegalArgumentException("minSeverity must be HIGH, MEDIUM, or LOW");
        }

        URI uri = webhookUrlPolicy.validate(request.webhookUrl());
        byte[] encrypted = cryptoService.encrypt(request.webhookUrl().trim());

        AlertChannel channel = new AlertChannel();
        channel.setWorkspaceId(workspaceId);
        channel.setType(type);
        channel.setLabel(label);
        channel.setWebhookUrlEnc(encrypted);
        channel.setWebhookHost(extractHost(uri));
        channel.setMinSeverity(minSeverity);
        channel.setEnabled(true);
        channel.setCreatedAt(Instant.now());
        channel.setUpdatedAt(Instant.now());
        channel = channelRepository.save(channel);

        auditLogger.log(workspaceId, userId, "CREATE", "ALERT_CHANNEL", channel.getId().toString(), ip,
                Map.of("type", type, "label", label, "minSeverity", minSeverity));

        return toResponse(channel, request.webhookUrl().trim());
    }

    @Transactional
    public AlertChannelResponse updateChannel(UUID workspaceId, UUID channelId, UpdateAlertChannelRequest request, UUID userId, String ip) {
        AlertChannel channel = channelRepository.findByIdAndWorkspaceId(channelId, workspaceId)
                .orElseThrow(() -> new ResourceNotFoundException("Alert channel not found"));

        if (request.label() != null) {
            if (request.label().isBlank() || request.label().length() > 80) {
                throw new IllegalArgumentException("Channel label must not be blank or exceed 80 characters");
            }
            channel.setLabel(request.label().trim());
        }

        if (request.minSeverity() != null) {
            String sev = request.minSeverity().toUpperCase(Locale.ROOT);
            if (!Set.of("HIGH", "MEDIUM", "LOW").contains(sev)) {
                throw new IllegalArgumentException("minSeverity must be HIGH, MEDIUM, or LOW");
            }
            channel.setMinSeverity(sev);
        }

        if (request.enabled() != null) {
            channel.setEnabled(request.enabled());
        }

        String rawUrl = null;
        if (request.webhookUrl() != null && !request.webhookUrl().isBlank()) {
            URI uri = webhookUrlPolicy.validate(request.webhookUrl());
            rawUrl = request.webhookUrl().trim();
            channel.setWebhookUrlEnc(cryptoService.encrypt(rawUrl));
            channel.setWebhookHost(extractHost(uri));
        }

        channel.setUpdatedAt(Instant.now());
        channel = channelRepository.save(channel);

        auditLogger.log(workspaceId, userId, "UPDATE", "ALERT_CHANNEL", channel.getId().toString(), ip,
                Map.of("label", channel.getLabel(), "enabled", channel.isEnabled()));

        return rawUrl != null ? toResponse(channel, rawUrl) : toResponse(channel);
    }

    @Transactional
    public void deleteChannel(UUID workspaceId, UUID channelId, UUID userId, String ip) {
        AlertChannel channel = channelRepository.findByIdAndWorkspaceId(channelId, workspaceId)
                .orElseThrow(() -> new ResourceNotFoundException("Alert channel not found"));

        channelRepository.delete(channel);

        auditLogger.log(workspaceId, userId, "DELETE", "ALERT_CHANNEL", channel.getId().toString(), ip,
                Map.of("label", channel.getLabel()));
    }

    public TestAlertChannelResponse testChannel(UUID workspaceId, UUID channelId, UUID userId, String ip) {
        rateLimiter.checkRateLimit(workspaceId);

        AlertChannel channel = channelRepository.findByIdAndWorkspaceId(channelId, workspaceId)
                .orElseThrow(() -> new ResourceNotFoundException("Alert channel not found"));

        String decryptedUrl = cryptoService.decrypt(channel.getWebhookUrlEnc());
        webhookUrlPolicy.validate(decryptedUrl);

        String payload = "SLACK".equalsIgnoreCase(channel.getType())
                ? alertMessageBuilder.buildSampleSlackPayload(appOrigin)
                : alertMessageBuilder.buildSampleDiscordPayload(appOrigin);

        int statusCode;
        try {
            statusCode = safeHttpClient.postJson(decryptedUrl, payload);
        } catch (Exception e) {
            statusCode = 500;
        }

        boolean success = statusCode >= 200 && statusCode < 300;

        auditLogger.log(workspaceId, userId, "TEST", "ALERT_CHANNEL", channel.getId().toString(), ip,
                Map.of("statusCode", statusCode, "success", success));

        return new TestAlertChannelResponse(success ? "SUCCESS" : "FAILED", statusCode);
    }

    private AlertChannelResponse toResponse(AlertChannel channel) {
        String decryptedUrl;
        try {
            decryptedUrl = cryptoService.decrypt(channel.getWebhookUrlEnc());
        } catch (Exception e) {
            decryptedUrl = "https://" + channel.getWebhookHost() + "/invalid";
        }
        return toResponse(channel, decryptedUrl);
    }

    private AlertChannelResponse toResponse(AlertChannel channel, String rawUrl) {
        String masked = MaskedWebhookHelper.mask(channel.getWebhookHost(), rawUrl);
        return new AlertChannelResponse(
                channel.getId(),
                channel.getType(),
                channel.getLabel(),
                channel.getWebhookHost(),
                masked,
                channel.getMinSeverity(),
                channel.isEnabled(),
                channel.getCreatedAt(),
                channel.getUpdatedAt()
        );
    }

    private String extractHost(URI uri) {
        int port = uri.getPort();
        if (port != -1 && port != 443) {
            return uri.getHost() + ":" + port;
        }
        return uri.getHost();
    }
}
