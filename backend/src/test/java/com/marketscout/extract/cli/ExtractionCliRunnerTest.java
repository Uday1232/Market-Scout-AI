package com.marketscout.extract.cli;

import com.marketscout.content.ContentPipeline;
import com.marketscout.content.ProcessedContent;
import com.marketscout.extract.*;
import com.marketscout.fetch.FetchResult;
import com.marketscout.fetch.SafeHttpClient;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ExtractionCliRunnerTest {

    @Mock
    private SafeHttpClient safeHttpClient;

    @Mock
    private ContentPipeline contentPipeline;

    @Mock
    private PricingExtractor pricingExtractor;

    @Test
    @DisplayName("Run with no arguments exits gracefully")
    void runWithNoArgsDoesNothing() {
        ExtractionCliRunner runner = new ExtractionCliRunner(safeHttpClient, contentPipeline, pricingExtractor);
        assertDoesNotThrow(() -> runner.run());
        verifyNoInteractions(safeHttpClient, contentPipeline, pricingExtractor);
    }

    @Test
    @DisplayName("Run with --extract-url fetches, processes and extracts pricing snapshot")
    void runWithExtractUrlExecutesPipeline() throws Exception {
        ExtractionCliRunner runner = new ExtractionCliRunner(safeHttpClient, contentPipeline, pricingExtractor);

        FetchResult fetchResult = new FetchResult(
            "https://example.com/pricing",
            200,
            "text/html",
            "<html><body><h1>Pricing</h1></body></html>",
            Map.of()
        );
        when(safeHttpClient.fetch("https://example.com/pricing")).thenReturn(fetchResult);

        ProcessedContent processedContent = new ProcessedContent(
            "markdown",
            "pricing-hash",
            false,
            false
        );
        when(contentPipeline.process(anyString())).thenReturn(processedContent);

        PricingSnapshot snapshot = new PricingSnapshot("USD", null, List.of(
            new PlanTier("Starter", BigDecimal.TEN, null, PricingModel.FLAT, "$10", List.of("Basic"))
        ));
        NormalizedSnapshot normalizedSnapshot = new NormalizedSnapshot("USD", null, List.of(
            new NormalizedTier("starter", 1, snapshot.tiers().get(0), Set.of("basic"))
        ));
        ExtractionOutcome outcome = new ExtractionOutcome(
            snapshot,
            normalizedSnapshot,
            ConsensusStatus.AGREED,
            150,
            50,
            2
        );
        when(pricingExtractor.extract(eq(processedContent), eq(false))).thenReturn(outcome);

        assertDoesNotThrow(() -> runner.run("--extract-url=https://example.com/pricing"));

        verify(safeHttpClient).fetch("https://example.com/pricing");
        verify(contentPipeline).process(anyString());
        verify(pricingExtractor).extract(processedContent, false);
    }

    @Test
    @DisplayName("Run handles fetch exceptions cleanly without crashing")
    void runHandlesFetchExceptionGracefully() throws Exception {
        ExtractionCliRunner runner = new ExtractionCliRunner(safeHttpClient, contentPipeline, pricingExtractor);

        when(safeHttpClient.fetch("https://example.com/pricing")).thenThrow(new RuntimeException("Network error"));

        assertDoesNotThrow(() -> runner.run("--extract-url=https://example.com/pricing"));
        verify(safeHttpClient).fetch("https://example.com/pricing");
        verifyNoInteractions(contentPipeline, pricingExtractor);
    }
}
