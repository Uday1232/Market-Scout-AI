package com.marketscout.extract;

import com.marketscout.content.ProcessedContent;
import com.marketscout.extract.llm.ExtractionRequest;
import com.marketscout.extract.llm.ExtractionResponse;
import com.marketscout.extract.llm.LlmClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

@Component
public class PricingExtractor {

    private final LlmClient llmClient;
    private final PromptBuilder promptBuilder;
    private final PricingResponseParser parser;
    private final BoundsValidator boundsValidator;
    private final GroundingChecker groundingChecker;
    private final TierNormalizer tierNormalizer;
    private final ConsensusChecker consensusChecker;
    private final LlmBudget llmBudget;
    private final int consensusRuns;

    private static final int MAX_OUTPUT_TOKENS = 2048;
    private static final int MAX_CONSENSUS_RETRIES = 2;

    public PricingExtractor(
        LlmClient llmClient,
        PromptBuilder promptBuilder,
        PricingResponseParser parser,
        BoundsValidator boundsValidator,
        GroundingChecker groundingChecker,
        TierNormalizer tierNormalizer,
        ConsensusChecker consensusChecker,
        LlmBudget llmBudget,
        @Value("${app.extraction.consensus-runs:2}") int consensusRuns
    ) {
        this.llmClient = llmClient;
        this.promptBuilder = promptBuilder;
        this.parser = parser;
        this.boundsValidator = boundsValidator;
        this.groundingChecker = groundingChecker;
        this.tierNormalizer = tierNormalizer;
        this.consensusChecker = consensusChecker;
        this.llmBudget = llmBudget;
        this.consensusRuns = consensusRuns;
    }

    public ExtractionOutcome extract(ProcessedContent content, boolean hasBaseline) {
        if (content == null || content.markdown() == null) {
            throw new IllegalArgumentException("ProcessedContent and its markdown must not be null");
        }

        int totalPromptTokens = 0;
        int totalCompletionTokens = 0;
        int totalCalls = 0;
        int groundingFailures = 0;

        List<ExtractedCandidate> validCandidates = new ArrayList<>();

        int runsToExecute = Math.max(1, consensusRuns);

        // Single run case (e.g. dev profile or consensusRuns=1)
        if (runsToExecute == 1) {
            consumeBudget();
            totalCalls++;
            ExtractionRequest req = promptBuilder.buildRequest(content.markdown(), MAX_OUTPUT_TOKENS);
            ExtractionResponse resp = llmClient.extract(req);
            totalPromptTokens += resp.promptTokens();
            totalCompletionTokens += resp.completionTokens();

            PricingSnapshot snapshot = parser.parse(resp.rawJson());
            boundsValidator.validate(snapshot);
            groundingChecker.checkGrounding(snapshot, content.markdown());
            NormalizedSnapshot normalized = tierNormalizer.normalize(snapshot);

            return new ExtractionOutcome(
                snapshot,
                normalized,
                ConsensusStatus.CONSENSUS_SKIPPED,
                totalPromptTokens,
                totalCompletionTokens,
                totalCalls
            );
        }

        // Multi-run consensus loop
        int maxTotalRuns = runsToExecute + MAX_CONSENSUS_RETRIES;

        for (int i = 0; i < maxTotalRuns; i++) {
            consumeBudget();
            totalCalls++;

            ExtractionRequest req = promptBuilder.buildRequest(content.markdown(), MAX_OUTPUT_TOKENS);
            ExtractionResponse resp = llmClient.extract(req);
            totalPromptTokens += resp.promptTokens();
            totalCompletionTokens += resp.completionTokens();

            PricingSnapshot snapshot;
            try {
                snapshot = parser.parse(resp.rawJson());
                boundsValidator.validate(snapshot);
            } catch (Exception e) {
                throw new ExtractionFailedException("Extraction validation error: " + e.getMessage(), e);
            }

            try {
                groundingChecker.checkGrounding(snapshot, content.markdown());
            } catch (UngroundedContentException uce) {
                groundingFailures++;
                if (groundingFailures >= 2) {
                    throw new ExtractionFailedException("Grounding check failed twice: " + uce.getMessage(), uce);
                }
                continue;
            }

            NormalizedSnapshot normalized = tierNormalizer.normalize(snapshot);
            ExtractedCandidate current = new ExtractedCandidate(snapshot, normalized);

            // Check if current agrees with any existing valid candidate
            for (ExtractedCandidate prev : validCandidates) {
                if (consensusChecker.agree(prev.normalized(), current.normalized())) {
                    return new ExtractionOutcome(
                        current.snapshot(),
                        current.normalized(),
                        ConsensusStatus.AGREED,
                        totalPromptTokens,
                        totalCompletionTokens,
                        totalCalls
                    );
                }
            }

            validCandidates.add(current);

            // If we've completed initial consensusRuns and haven't found agreement yet, we continue retrying
            // up to MAX_CONSENSUS_RETRIES additional times.
        }

        // If none agree after all retries:
        if (!validCandidates.isEmpty()) {
            if (hasBaseline) {
                ExtractedCandidate first = validCandidates.getFirst();
                return new ExtractionOutcome(
                    first.snapshot(),
                    first.normalized(),
                    ConsensusStatus.EXTRACTION_UNSTABLE,
                    totalPromptTokens,
                    totalCompletionTokens,
                    totalCalls
                );
            } else {
                throw new ExtractionFailedException("Extraction failed: consensus not reached and no baseline snapshot exists");
            }
        }

        throw new ExtractionFailedException("Extraction failed: no valid grounded extractions produced");
    }

    private void consumeBudget() {
        if (!llmBudget.tryConsume()) {
            throw new IllegalStateException("Daily LLM budget exhausted");
        }
    }

    private record ExtractedCandidate(PricingSnapshot snapshot, NormalizedSnapshot normalized) {}
}
