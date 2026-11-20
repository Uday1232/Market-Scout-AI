package com.marketscout.fetch;

import crawlercommons.robots.BaseRobotRules;
import crawlercommons.robots.SimpleRobotRules;
import crawlercommons.robots.SimpleRobotRulesParser;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class RobotsService {

    private static final String USER_AGENT = "MarketScoutBot";
    private static final Duration SUCCESS_CACHE_DURATION = Duration.ofHours(24);
    private static final Duration FAILURE_CACHE_DURATION = Duration.ofHours(1);

    private record CacheEntry(BaseRobotRules rules, Instant expiresAt) {}

    private final SafeHttpClient client;
    private final Clock clock;
    private final SimpleRobotRulesParser parser = new SimpleRobotRulesParser();
    private final Map<String, CacheEntry> cache = new ConcurrentHashMap<>();

    public RobotsService(SafeHttpClient client, Clock clock) {
        this.client = client;
        this.clock = clock;
    }

    public boolean isAllowed(String url) {
        if (url == null || url.isBlank()) {
            return false;
        }

        URI uri;
        try {
            uri = URI.create(url);
        } catch (IllegalArgumentException e) {
            return false;
        }

        String scheme = uri.getScheme();
        String host = uri.getHost();
        int port = uri.getPort();

        if (scheme == null || host == null) {
            return false;
        }

        boolean isDefaultPort = (scheme.equalsIgnoreCase("http") && (port == -1 || port == 80)) ||
            (scheme.equalsIgnoreCase("https") && (port == -1 || port == 443));
        String origin = scheme + "://" + host + (isDefaultPort ? "" : ":" + port);

        Instant now = clock.instant();
        CacheEntry cached = cache.get(origin);
        if (cached != null && now.isBefore(cached.expiresAt())) {
            return cached.rules().isAllowed(url);
        }

        String robotsUrl = origin + "/robots.txt";
        BaseRobotRules rules;
        Duration cacheDuration;

        try {
            FetchResult result = client.fetch(robotsUrl);
            if (result.statusCode() == 404) {
                // 404 Not Found -> completely allowed
                rules = new SimpleRobotRules(SimpleRobotRules.RobotRulesMode.ALLOW_ALL);
                cacheDuration = SUCCESS_CACHE_DURATION;
            } else if (result.statusCode() >= 500) {
                // 5xx Server Error -> treated as disallowed for 1 hour
                rules = new SimpleRobotRules(SimpleRobotRules.RobotRulesMode.ALLOW_NONE);
                cacheDuration = FAILURE_CACHE_DURATION;
            } else if (result.statusCode() >= 200 && result.statusCode() < 300) {
                byte[] content = result.body().getBytes(StandardCharsets.UTF_8);
                rules = parser.parseContent(robotsUrl, content, result.contentType(), USER_AGENT);
                cacheDuration = SUCCESS_CACHE_DURATION;
            } else {
                rules = new SimpleRobotRules(SimpleRobotRules.RobotRulesMode.ALLOW_ALL);
                cacheDuration = SUCCESS_CACHE_DURATION;
            }
        } catch (Exception e) {
            // Network timeout / connection error -> disallowed for 1 hour
            rules = new SimpleRobotRules(SimpleRobotRules.RobotRulesMode.ALLOW_NONE);
            cacheDuration = FAILURE_CACHE_DURATION;
        }

        cache.put(origin, new CacheEntry(rules, now.plus(cacheDuration)));
        return rules.isAllowed(url);
    }
}
