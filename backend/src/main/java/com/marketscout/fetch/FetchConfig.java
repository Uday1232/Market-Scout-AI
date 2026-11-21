package com.marketscout.fetch;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

import java.time.Clock;
import java.time.Duration;
import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

@Configuration
public class FetchConfig {

    @Bean
    public UrlPolicy urlPolicy(
        Environment env,
        @Value("${app.ssrf.allowed-private-hosts:}") String allowedHostsStr
    ) {
        boolean prodProfile = Arrays.asList(env.getActiveProfiles()).contains("prod");
        Set<String> allowedHosts = Arrays.stream(allowedHostsStr.split(","))
            .map(String::trim)
            .filter(s -> !s.isEmpty())
            .collect(Collectors.toSet());
        return new UrlPolicy(prodProfile, allowedHosts);
    }

    @Bean
    public ValidatingDnsResolver validatingDnsResolver(
        @Value("${app.ssrf.allowed-private-hosts:}") String allowedHostsStr
    ) {
        Set<String> allowedHosts = Arrays.stream(allowedHostsStr.split(","))
            .map(String::trim)
            .filter(s -> !s.isEmpty())
            .collect(Collectors.toSet());
        return new ValidatingDnsResolver(new IpBlocklist(), allowedHosts, null);
    }

    @Bean
    public WebhookUrlPolicy webhookUrlPolicy(
        @Value("${app.ssrf.allowed-private-hosts:}") String allowedHostsStr
    ) {
        Set<String> allowedHosts = Arrays.stream(allowedHostsStr.split(","))
            .map(String::trim)
            .filter(s -> !s.isEmpty())
            .collect(Collectors.toSet());
        return allowedHosts.isEmpty() ? new WebhookUrlPolicy() : new WebhookUrlPolicy(allowedHosts);
    }

    @Bean
    public SafeHttpClient safeHttpClient(
        UrlPolicy urlPolicy,
        ValidatingDnsResolver dnsResolver,
        WebhookUrlPolicy webhookUrlPolicy,
        java.util.Optional<javax.net.ssl.SSLContext> sslContextOpt,
        @Value("${app.fetch.crawler-contact-url:https://marketscout.ai/bot}") String crawlerContactUrl
    ) {
        return new SafeHttpClient(urlPolicy, dnsResolver, crawlerContactUrl, sslContextOpt.orElse(null), webhookUrlPolicy);
    }

    @Bean
    public RobotsService robotsService(SafeHttpClient safeHttpClient, Clock clock) {
        return new RobotsService(safeHttpClient, clock);
    }

    @Bean
    public DomainRateLimiter domainRateLimiter(
        Clock clock,
        @Value("${app.crawl.rate-limit-seconds:5}") int rateLimitSeconds
    ) {
        return new DomainRateLimiter(clock, Duration.ofSeconds(rateLimitSeconds));
    }
}
