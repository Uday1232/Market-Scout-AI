package com.marketscout.content;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Comment;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.Node;
import org.jsoup.select.NodeVisitor;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

@Component
public class HtmlSanitizer {

    private static final Pattern DISPLAY_NONE =
            Pattern.compile("display\\s*:\\s*none", Pattern.CASE_INSENSITIVE);
    private static final Pattern VISIBILITY_HIDDEN =
            Pattern.compile("visibility\\s*:\\s*hidden", Pattern.CASE_INSENSITIVE);
    private static final Pattern OPACITY_ZERO =
            Pattern.compile("opacity\\s*:\\s*0(?:\\.0+)?(?:\\s|;|$|!)", Pattern.CASE_INSENSITIVE);
    private static final Pattern FONT_SIZE_ZERO =
            Pattern.compile("font-size\\s*:\\s*0(?:\\.0+)?(?:px|pt|em|rem|%)?(?:\\s|;|$|!)", Pattern.CASE_INSENSITIVE);
    private static final Pattern TEXT_INDENT =
            Pattern.compile("text-indent\\s*:\\s*-\\s*[0-9]{3,}", Pattern.CASE_INSENSITIVE);
    private static final Pattern POSITION =
            Pattern.compile("position\\s*:\\s*(?:absolute|fixed)", Pattern.CASE_INSENSITIVE);
    private static final Pattern OFFSCREEN_OFFSET =
            Pattern.compile("(?:left|top|right|bottom)\\s*:\\s*-\\s*[0-9]{3,}", Pattern.CASE_INSENSITIVE);

    public String sanitize(String html) {
        if (html == null || html.isBlank()) {
            return "";
        }

        // In-memory parse only (never fetch, Rule S1)
        Document doc = Jsoup.parse(html);

        // 1. Remove comments
        List<Node> comments = new ArrayList<>();
        doc.traverse(new NodeVisitor() {
            @Override
            public void head(Node node, int depth) {
                if (node instanceof Comment) {
                    comments.add(node);
                }
            }
        });
        for (Node comment : comments) {
            if (comment.parent() != null) {
                comment.remove();
            }
        }

        // 2. Remove forbidden structural elements and media
        doc.select("script, style, noscript, iframe, object, embed, svg, canvas, nav, footer, header, form, input, button, select, textarea, option, optgroup, fieldset, label, img, picture, source").remove();

        // 3. Remove header/navigation boilerplate
        doc.select("[role=banner], [role=navigation]").remove();
        doc.select("[class*='site-nav'], [class*='global-header'], [class*='main-nav'], [class*='nav-links'], [class*='navbar']").remove();

        // 4. Remove cookie and consent banner containers
        doc.select("[id*='cookie'], [class*='cookie'], [id*='consent'], [class*='consent'], [id*='gdpr'], [class*='gdpr'], [id*='onetrust'], [class*='onetrust'], [id*='privacy-banner'], [class*='privacy-banner']").remove();

        // 5. Remove hidden elements (attributes and inline CSS)
        List<Element> hiddenElements = new ArrayList<>();
        for (Element el : doc.getAllElements()) {
            if (isHidden(el)) {
                hiddenElements.add(el);
            }
        }
        for (Element el : hiddenElements) {
            if (el.parent() != null) {
                el.remove();
            }
        }

        // 6. Replace link targets with their inner text
        for (Element link : doc.select("a")) {
            link.unwrap();
        }

        // 7. Strip all attributes from remaining elements (alt, title, aria-label, data-*, etc.)
        for (Element el : doc.getAllElements()) {
            el.clearAttributes();
        }

        Element body = doc.body();
        return body != null ? body.html().trim() : "";
    }

    private boolean isHidden(Element el) {
        if (el.hasAttr("hidden")) {
            // Special case for Next.js / React streaming SSR:
            // React Suspense renders streamed segments as <div hidden id="S:0">...</div>
            // which are swapped into the DOM by runtime script $RC("B:0", "S:0").
            // Stripping id="S:*" would discard legitimate server-streamed content.
            String id = el.id();
            if (id != null && (id.startsWith("S:") || id.startsWith("s:"))) {
                return false;
            }
            return true;
        }
        if ("true".equalsIgnoreCase(el.attr("aria-hidden"))) {
            return true;
        }

        String style = el.attr("style");
        if (style.isBlank()) {
            return false;
        }

        if (DISPLAY_NONE.matcher(style).find()) {
            return true;
        }
        if (VISIBILITY_HIDDEN.matcher(style).find()) {
            return true;
        }
        if (OPACITY_ZERO.matcher(style).find()) {
            // In modern SSR hydration/animation libraries (e.g. Next.js / Tailwind / Framer Motion),
            // entire active content sections start at initial opacity:0 before client animation triggers.
            // Only strip leaf/text-only nodes or small snippets attempting prompt injection, not large container subtrees.
            if (el.childrenSize() == 0 || el.text().length() < 300) {
                return true;
            }
        }
        if (FONT_SIZE_ZERO.matcher(style).find()) {
            return true;
        }
        if (TEXT_INDENT.matcher(style).find()) {
            return true;
        }
        return POSITION.matcher(style).find() && OFFSCREEN_OFFSET.matcher(style).find();
    }
}
