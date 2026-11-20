package com.marketscout.content;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class MarkdownConverterTest {

    private MarkdownConverter converter;

    @BeforeEach
    void setUp() {
        converter = new MarkdownConverter();
    }

    @Test
    @DisplayName("Preserves HTML table as an intact Markdown table")
    void convertsTableToMarkdownTable() {
        String html = """
            <table>
                <thead>
                    <tr>
                        <th>Tier</th>
                        <th>Price</th>
                        <th>Features</th>
                    </tr>
                </thead>
                <tbody>
                    <tr>
                        <td>Starter</td>
                        <td>$0 / mo</td>
                        <td>1 Tracker</td>
                    </tr>
                    <tr>
                        <td>Pro</td>
                        <td>$49 / mo</td>
                        <td>10 Trackers</td>
                    </tr>
                </tbody>
            </table>
            """;

        String markdown = converter.toMarkdown(html);

        assertThat(markdown)
            .matches("(?s).*\\|\\s+Tier\\s+\\|\\s+Price\\s+\\|\\s+Features\\s+\\|.*")
            .matches("(?s).*\\|\\s+Starter\\s+\\|\\s+\\$0 / mo\\s+\\|\\s+1 Tracker\\s+\\|.*")
            .matches("(?s).*\\|\\s+Pro\\s+\\|\\s+\\$49 / mo\\s+\\|\\s+10 Trackers\\s+\\|.*");

        // Asserts markdown table separator exists
        assertThat(markdown).contains("|---");
    }

    @Test
    @DisplayName("Converts headings, lists, and paragraphs cleanly")
    void convertsHeadingsAndLists() {
        String html = """
            <h1>Pricing Plans</h1>
            <p>Choose the plan that fits your growth.</p>
            <ul>
                <li>Free tier</li>
                <li>Pro tier</li>
            </ul>
            """;

        String markdown = converter.toMarkdown(html);

        assertThat(markdown)
            .contains("# Pricing Plans")
            .contains("Choose the plan that fits your growth.")
            .contains("Free tier")
            .contains("Pro tier");
    }

    @Test
    @DisplayName("Handles null and blank input safely")
    void handlesNullAndBlank() {
        assertThat(converter.toMarkdown(null)).isEmpty();
        assertThat(converter.toMarkdown("")).isEmpty();
        assertThat(converter.toMarkdown("   ")).isEmpty();
    }
}
