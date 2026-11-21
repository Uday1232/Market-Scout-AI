package com.marketscout.alert;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class MessageSanitizerTest {

    private MessageSanitizer sanitizer;

    @BeforeEach
    void setUp() {
        sanitizer = new MessageSanitizer();
    }

    @Test
    @DisplayName("Should strip ASCII control characters and truncate to maxLength")
    void stripControlCharsAndTruncate() {
        String input = "Hello\u0000\u0007World\r\nTest";
        String sanitized = sanitizer.sanitizeForSlack(input, 10);

        assertThat(sanitized).doesNotContain("\u0000").doesNotContain("\u0007");
        assertThat(sanitized.length()).isLessThanOrEqualTo(10);
    }

    @Test
    @DisplayName("Should neutralize @everyone and @here mentions")
    void neutralizeMassMentions() {
        String input = "Check @everyone and @here immediately!";
        String slack = sanitizer.sanitizeForSlack(input, 100);
        String discord = sanitizer.sanitizeForDiscord(input, 100);

        assertThat(slack).doesNotContain("@everyone").doesNotContain("@here");
        assertThat(discord).doesNotContain("@everyone").doesNotContain("@here");
    }

    @Test
    @DisplayName("Should neutralize Slack <!channel>, <!here>, and <@U12345> syntax")
    void neutralizeSlackMentions() {
        String input = "Alert <!channel> attention <!here> and user <@U12345> on channel <#C98765>";
        String slack = sanitizer.sanitizeForSlack(input, 200);

        assertThat(slack).doesNotContain("<!channel>")
                .doesNotContain("<!here>")
                .doesNotContain("<@U12345>")
                .doesNotContain("<#C98765>");
    }

    @Test
    @DisplayName("Should neutralize markdown links and raw URLs inside scraped text")
    void neutralizeMarkdownLinksAndRawUrls() {
        String input = "Visit [click here](http://evil.example/phish) or go to https://attacker.com/malware";
        String slack = sanitizer.sanitizeForSlack(input, 200);
        String discord = sanitizer.sanitizeForDiscord(input, 200);

        assertThat(slack).doesNotContain("[click here](http://evil.example/phish)")
                .doesNotContain("http://evil.example")
                .doesNotContain("https://attacker.com");

        assertThat(discord).doesNotContain("[click here](http://evil.example/phish)")
                .doesNotContain("http://evil.example")
                .doesNotContain("https://attacker.com");
    }

    @Test
    @DisplayName("Should escape &, <, > for Slack mrkdwn")
    void escapeSlackSpecialCharacters() {
        String input = "Tom & Jerry <Pro> tier";
        String slack = sanitizer.sanitizeForSlack(input, 100);

        assertThat(slack).contains("Tom &amp; Jerry");
        assertThat(slack).contains("&lt;Pro&gt;");
        assertThat(slack).doesNotContain("<Pro>");
    }
}
