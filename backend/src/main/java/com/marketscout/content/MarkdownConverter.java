package com.marketscout.content;

import com.vladsch.flexmark.html2md.converter.FlexmarkHtmlConverter;
import com.vladsch.flexmark.util.data.MutableDataSet;
import org.springframework.stereotype.Component;

@Component
public class MarkdownConverter {

    private final FlexmarkHtmlConverter converter;

    public MarkdownConverter() {
        MutableDataSet options = new MutableDataSet();
        options.set(FlexmarkHtmlConverter.SETEXT_HEADINGS, false);
        options.set(FlexmarkHtmlConverter.TABLE_LEAD_TRAIL_PIPES, true);
        options.set(FlexmarkHtmlConverter.TABLE_SPACE_AROUND_PIPES, true);
        options.set(FlexmarkHtmlConverter.RENDER_COMMENTS, false);
        options.set(FlexmarkHtmlConverter.OUTPUT_ATTRIBUTES_ID, false);
        this.converter = FlexmarkHtmlConverter.builder(options).build();
    }

    public String toMarkdown(String html) {
        if (html == null || html.isBlank()) {
            return "";
        }
        return converter.convert(html).trim();
    }
}
