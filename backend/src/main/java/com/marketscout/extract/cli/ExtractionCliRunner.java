package com.marketscout.extract.cli;

import com.marketscout.content.ContentPipeline;
import com.marketscout.content.ProcessedContent;
import com.marketscout.extract.ExtractionOutcome;
import com.marketscout.extract.PricingExtractor;
import com.marketscout.fetch.FetchResult;
import com.marketscout.fetch.SafeHttpClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

@Component
@Profile("dev")
public class ExtractionCliRunner implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(ExtractionCliRunner.class);

    private final SafeHttpClient safeHttpClient;
    private final ContentPipeline contentPipeline;
    private final PricingExtractor pricingExtractor;
    private final ObjectMapper objectMapper;

    @Value("${app.cli.extract-url:}")
    private String extractUrl;

    public ExtractionCliRunner(
        SafeHttpClient safeHttpClient,
        ContentPipeline contentPipeline,
        PricingExtractor pricingExtractor
    ) {
        this.safeHttpClient = safeHttpClient;
        this.contentPipeline = contentPipeline;
        this.pricingExtractor = pricingExtractor;
        this.objectMapper = JsonMapper.builder()
            .enable(SerializationFeature.INDENT_OUTPUT)
            .build();
    }

    @Override
    public void run(String... args) {
        String targetUrl = extractUrl;
        if (targetUrl == null || targetUrl.isBlank()) {
            for (String arg : args) {
                if (arg.startsWith("--extract-url=")) {
                    targetUrl = arg.substring("--extract-url=".length());
                    break;
                }
            }
        }

        if (targetUrl == null || targetUrl.isBlank()) {
            return;
        }

        log.info("[ExtractionCliRunner] Fetching and extracting pricing for: {}", targetUrl);
        try {
            FetchResult fetchResult = safeHttpClient.fetch(targetUrl);
            log.info("[ExtractionCliRunner] Fetched successfully (status: {}, bytes: {})",
                fetchResult.statusCode(), fetchResult.body().length());

            ProcessedContent processed = contentPipeline.process(fetchResult.body());
            log.info("[ExtractionCliRunner] Content processed (hash: {}, truncated: {}, injectionSuspected: {})",
                processed.hash(), processed.truncated(), processed.injectionSuspected());

            ExtractionOutcome outcome = pricingExtractor.extract(processed, false);
            log.info("[ExtractionCliRunner] Extraction completed with status: {} (calls: {}, promptTokens: {}, completionTokens: {})",
                outcome.consensusStatus(), outcome.llmCalls(), outcome.promptTokens(), outcome.completionTokens());

            String prettyJson = objectMapper.writeValueAsString(outcome.snapshot());
            System.out.println("=================== EXTRACTED PRICING SNAPSHOT ===================");
            System.out.println(prettyJson);
            System.out.println("==================================================================");
        } catch (Exception e) {
            log.error("[ExtractionCliRunner] Extraction failed: {}", e.getMessage(), e);
        }
    }
}
