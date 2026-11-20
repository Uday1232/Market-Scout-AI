package com.marketscout.content;

import org.springframework.stereotype.Component;

@Component
public class ContentPipeline {

    private final HtmlSanitizer htmlSanitizer;
    private final MarkdownConverter markdownConverter;
    private final ContentNormalizer contentNormalizer;
    private final DelimiterGuard delimiterGuard;
    private final InjectionDetector injectionDetector;
    private final TruncationPolicy truncationPolicy;

    public ContentPipeline(
            HtmlSanitizer htmlSanitizer,
            MarkdownConverter markdownConverter,
            ContentNormalizer contentNormalizer,
            DelimiterGuard delimiterGuard,
            InjectionDetector injectionDetector,
            TruncationPolicy truncationPolicy) {
        this.htmlSanitizer = htmlSanitizer;
        this.markdownConverter = markdownConverter;
        this.contentNormalizer = contentNormalizer;
        this.delimiterGuard = delimiterGuard;
        this.injectionDetector = injectionDetector;
        this.truncationPolicy = truncationPolicy;
    }

    public ProcessedContent process(String html) {
        if (html == null || html.isBlank()) {
            return new ProcessedContent("", Hasher.hash(""), false, false);
        }

        String sanitizedHtml = htmlSanitizer.sanitize(html);
        String markdown = markdownConverter.toMarkdown(sanitizedHtml);
        String normalized = contentNormalizer.normalize(markdown);
        String guarded = delimiterGuard.sanitize(normalized);
        InjectionDetectionResult injectionResult = injectionDetector.detect(guarded);
        TruncationResult truncationResult = truncationPolicy.apply(guarded);
        String finalMarkdown = truncationResult.content();
        String hash = Hasher.hash(finalMarkdown);

        return new ProcessedContent(
                finalMarkdown,
                hash,
                truncationResult.truncated(),
                injectionResult.detected()
        );
    }
}
