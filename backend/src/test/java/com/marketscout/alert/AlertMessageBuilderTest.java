package com.marketscout.alert;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import com.marketscout.change.ChangeEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class AlertMessageBuilderTest {

    private AlertMessageBuilder messageBuilder;
    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper();
        messageBuilder = new AlertMessageBuilder(new MessageSanitizer(), objectMapper);
    }

    @Test
    @DisplayName("Should build valid Slack Block Kit payload with APP_ORIGIN link and sanitized text")
    void buildSlackPayload() throws Exception {
        ChangeEvent event = new ChangeEvent();
        event.setId(UUID.fromString("11111111-1111-1111-1111-111111111111"));
        event.setSeverity("HIGH");
        event.setSummaryText("Starter: monthly price USD 10.00 to USD 20.00 (+100.00%)");

        String payload = messageBuilder.buildSlackPayload(event, "Acme <Corp> @everyone", "http://localhost:3000");

        JsonNode root = objectMapper.readTree(payload);
        assertThat(root.has("blocks")).isTrue();
        assertThat(root.get("blocks").isArray()).isTrue();

        // Verify link built solely from APP_ORIGIN
        assertThat(payload).contains("http://localhost:3000/changes/11111111-1111-1111-1111-111111111111");

        // Verify mention neutralized
        assertThat(payload).doesNotContain("@everyone");
        assertThat(payload).contains("&lt;Corp&gt;");
    }

    @Test
    @DisplayName("Should build valid Discord embed payload with mandatory allowed_mentions: { parse: [] }")
    void buildDiscordPayload() throws Exception {
        ChangeEvent event = new ChangeEvent();
        event.setId(UUID.fromString("22222222-2222-2222-2222-222222222222"));
        event.setSeverity("HIGH");
        event.setSummaryText("Pro: annual monthly price USD 50.00 to USD 40.00 (-20.00%)");

        String payload = messageBuilder.buildDiscordPayload(event, "Beta SaaS @here", "http://localhost:3000");

        JsonNode root = objectMapper.readTree(payload);
        assertThat(root.has("embeds")).isTrue();

        // Must always include empty allowed_mentions
        assertThat(root.has("allowed_mentions")).isTrue();
        JsonNode allowedMentions = root.get("allowed_mentions");
        assertThat(allowedMentions.has("parse")).isTrue();
        assertThat(allowedMentions.get("parse").isArray()).isTrue();
        assertThat(allowedMentions.get("parse").isEmpty()).isTrue();

        // Verify embed contains link and sanitized content
        assertThat(payload).contains("http://localhost:3000/changes/22222222-2222-2222-2222-222222222222");
        assertThat(payload).doesNotContain("@here");
    }
}
