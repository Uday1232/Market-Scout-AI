package com.marketscout.fetch;

import java.util.List;
import java.util.Map;

public record FetchResult(
    String finalUrl,
    int statusCode,
    String contentType,
    String body,
    Map<String, List<String>> headers
) {}
