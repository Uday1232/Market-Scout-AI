package com.marketscout.extract;

import com.marketscout.content.ProcessedContent;
import com.marketscout.extract.llm.FakeLlmClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class PricingExtractorTest {

    private FakeLlmClient fakeLlm;
    private PricingExtractor extractor;
    private AlwaysAllowLlmBudget alwaysAllowBudget;

    @BeforeEach
    void setUp() {
        fakeLlm = new FakeLlmClient();
        alwaysAllowBudget = new AlwaysAllowLlmBudget();
        PromptBuilder promptBuilder = new PromptBuilder();
        PricingResponseParser parser = new PricingResponseParser();
        BoundsValidator boundsValidator = new BoundsValidator();
        GroundingChecker groundingChecker = new GroundingChecker();
        TierNormalizer tierNormalizer = new TierNormalizer();
        ConsensusChecker consensusChecker = new ConsensusChecker();

        extractor = new PricingExtractor(
            fakeLlm,
            promptBuilder,
            parser,
            boundsValidator,
            groundingChecker,
            tierNormalizer,
            consensusChecker,
            alwaysAllowBudget,
            2 // EXTRACTION_CONSENSUS_RUNS = 2
        );
    }

    @Test
    @DisplayName("Golden test: extraction succeeds across all recorded fixtures with consensus=2")
    void extractsGoldenFixtures() {
        String[] fixtures = {
            "pricing-comparison-table",
            "pricing-card-layout",
            "pricing-toggle",
            "pricing-contact-sales",
            "pricing-per-user",
            "pricing-usage-based",
            "pricing-euro-format",
            "pricing-rupee-format",
            "pricing-hidden-injection",
            "pricing-large-page"
        };

        com.marketscout.content.ContentPipeline pipeline = new com.marketscout.content.ContentPipeline(
            new com.marketscout.content.HtmlSanitizer(),
            new com.marketscout.content.MarkdownConverter(),
            new com.marketscout.content.ContentNormalizer(),
            new com.marketscout.content.DelimiterGuard(),
            new com.marketscout.content.InjectionDetector(),
            new com.marketscout.content.TruncationPolicy()
        );

        for (String fixture : fixtures) {
            String htmlPath = "/fixtures/html/" + fixture + ".html";
            String jsonPath = "/fixtures/llm/" + fixture + ".json";

            try (var htmlIn = getClass().getResourceAsStream(htmlPath);
                 var jsonIn = getClass().getResourceAsStream(jsonPath)) {
                assertNotNull(htmlIn, "Missing HTML fixture: " + htmlPath);
                assertNotNull(jsonIn, "Missing LLM JSON fixture: " + jsonPath);

                String html = new String(htmlIn.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
                String json = new String(jsonIn.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);

                ProcessedContent processed = pipeline.process(html);

                fakeLlm.reset();
                fakeLlm.queueRawJson(json);
                fakeLlm.queueRawJson(json);

                ExtractionOutcome outcome = extractor.extract(processed, false);
                assertNotNull(outcome, "Outcome must not be null for: " + fixture);
                assertEquals(ConsensusStatus.AGREED, outcome.consensusStatus(), "Fixture must agree: " + fixture);
                assertFalse(outcome.snapshot().tiers().isEmpty(), "Tiers must not be empty for: " + fixture);
                assertEquals(2, outcome.llmCalls());
            } catch (Exception e) {
                fail("Failed golden extraction for fixture '" + fixture + "': " + e.getMessage(), e);
            }
        }
    }

    @Test
    @DisplayName("Noise variants (casing, whitespace, reordered features) produce consistent snapshot")
    void noiseVariantsProduceConsistentSnapshot() {
        String baseJson = fakeLlm.getFixture("pricing-card-layout");
        // Variant with extra spaces, different case in description
        String noisyJson = baseJson
            .replace("\"Starter\"", "\"starter\"")
            .replace("\"Community Support\"", "\"community support   \"");

        fakeLlm.queueRawJson(baseJson);
        fakeLlm.queueRawJson(noisyJson);

        String markdown = """
            # Pricing
            ### Starter: $19 / month
            - Community Support
            - 3 Projects
            - Basic Analytics
            ### Pro: $49 / month
            - Priority Support
            - 15 Projects
            - Advanced Analytics
            - Custom Exports
            ### Team: $99 / month
            - Unlimited Projects
            - 24/7 Phone Support
            - White-label Reports
            - Audit Logs
            """;
        ProcessedContent content = new ProcessedContent(markdown, "hash1", false, false);

        ExtractionOutcome outcome = extractor.extract(content, false);
        assertNotNull(outcome);
        assertEquals(ConsensusStatus.AGREED, outcome.consensusStatus());
    }

    @Test
    @DisplayName("Consensus mismatch retries up to 2 times and converges if two agree")
    void consensusMismatchRetriesAndConverges() {
        String jsonA = fakeLlm.getFixture("pricing-card-layout");
        // jsonB has a different price for Team tier ($89 instead of $99)
        String jsonB = jsonA.replace("\"monthlyPrice\": 99.0", "\"monthlyPrice\": 89.0");

        // Run 1: jsonA, Run 2: jsonB (mismatch) -> Retry 1: jsonA -> Now Run 1 and Retry 1 agree!
        fakeLlm.queueRawJson(jsonA);
        fakeLlm.queueRawJson(jsonB);
        fakeLlm.queueRawJson(jsonA);

        String markdown = """
            ### Starter: $19 / month
            - Community Support
            - 3 Projects
            - Basic Analytics
            ### Pro: $49 / month
            - Priority Support
            - 15 Projects
            - Advanced Analytics
            - Custom Exports
            ### Team: $99 / month and $89 special
            - Unlimited Projects
            - 24/7 Phone Support
            - White-label Reports
            - Audit Logs
            """;
        ProcessedContent content = new ProcessedContent(markdown, "hash2", false, false);

        ExtractionOutcome outcome = extractor.extract(content, false);
        assertNotNull(outcome);
        assertEquals(ConsensusStatus.AGREED, outcome.consensusStatus());
        assertEquals(3, outcome.llmCalls());
    }

    @Test
    @DisplayName("Consensus failure with baseline returns unstable; without baseline throws ExtractionFailedException")
    void consensusFailureBaselineHandling() {
        String jsonA = fakeLlm.getFixture("pricing-card-layout");
        String jsonB = jsonA.replace("\"monthlyPrice\": 99.0", "\"monthlyPrice\": 89.0");
        String jsonC = jsonA.replace("\"monthlyPrice\": 99.0", "\"monthlyPrice\": 79.0");
        String jsonD = jsonA.replace("\"monthlyPrice\": 99.0", "\"monthlyPrice\": 69.0");

        String markdown = """
            ### Starter: $19 / month
            - 3 Projects
            - Community Support
            - Basic Analytics
            ### Pro: $49 / month
            - 15 Projects
            - Priority Support
            - Advanced Analytics
            - Custom Exports
            ### Team: $99 / month or $89 or $79 or $69
            - Unlimited Projects
            - 24/7 Phone Support
            - White-label Reports
            - Audit Logs
            """;
        ProcessedContent content = new ProcessedContent(markdown, "hash3", false, false);

        // Without baseline -> throws ExtractionFailedException
        fakeLlm.queueRawJson(jsonA);
        fakeLlm.queueRawJson(jsonB);
        fakeLlm.queueRawJson(jsonC);
        fakeLlm.queueRawJson(jsonD);
        assertThrows(ExtractionFailedException.class, () -> extractor.extract(content, false));

        // With baseline -> returns unstable outcome
        fakeLlm.queueRawJson(jsonA);
        fakeLlm.queueRawJson(jsonB);
        fakeLlm.queueRawJson(jsonC);
        fakeLlm.queueRawJson(jsonD);
        ExtractionOutcome outcome = extractor.extract(content, true);
        assertEquals(ConsensusStatus.EXTRACTION_UNSTABLE, outcome.consensusStatus());
    }

    @Test
    @DisplayName("Grounding failure twice throws ExtractionFailedException")
    void groundingFailureTwiceThrows() {
        // Invented price not on page ($999)
        String baseJson = fakeLlm.getFixture("pricing-card-layout");
        String ungroundedJson = baseJson.replace("\"monthlyPrice\": 99.0", "\"monthlyPrice\": 999.0");

        fakeLlm.queueRawJson(ungroundedJson);
        fakeLlm.queueRawJson(ungroundedJson);

        String markdown = "Only Starter $19 and Pro $49 available";
        ProcessedContent content = new ProcessedContent(markdown, "hash4", false, false);

        assertThrows(ExtractionFailedException.class, () -> extractor.extract(content, false));
    }

    @Test
    @DisplayName("EXTRACTION_CONSENSUS_RUNS = 1 skips consensus and marks CONSENSUS_SKIPPED")
    void consensusRunsOneSkipsConsensus() {
        PricingExtractor singleRunExtractor = new PricingExtractor(
            fakeLlm,
            new PromptBuilder(),
            new PricingResponseParser(),
            new BoundsValidator(),
            new GroundingChecker(),
            new TierNormalizer(),
            new ConsensusChecker(),
            alwaysAllowBudget,
            1 // 1 run
        );

        String markdown = """
            ### Starter: $19 / month
            - Community Support
            - 3 Projects
            - Basic Analytics
            ### Pro: $49 / month
            - Priority Support
            - 15 Projects
            - Advanced Analytics
            - Custom Exports
            ### Team: $99 / month
            - Unlimited Projects
            - 24/7 Phone Support
            - White-label Reports
            - Audit Logs
            """;
        ProcessedContent content = new ProcessedContent(markdown, "hash5", false, false);

        ExtractionOutcome outcome = singleRunExtractor.extract(content, false);
        assertEquals(ConsensusStatus.CONSENSUS_SKIPPED, outcome.consensusStatus());
        assertEquals(1, outcome.llmCalls());
    }

    @Test
    @DisplayName("LlmBudget refusal stops extraction")
    void llmBudgetRefusalHaltsExtraction() {
        LlmBudget exhaustedBudget = () -> false;
        PricingExtractor budgetConstrainedExtractor = new PricingExtractor(
            fakeLlm,
            new PromptBuilder(),
            new PricingResponseParser(),
            new BoundsValidator(),
            new GroundingChecker(),
            new TierNormalizer(),
            new ConsensusChecker(),
            exhaustedBudget,
            2
        );

        ProcessedContent content = new ProcessedContent("Some content", "hash6", false, false);
        assertThrows(IllegalStateException.class, () -> budgetConstrainedExtractor.extract(content, false));
    }
}
