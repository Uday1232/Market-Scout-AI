package com.marketscout.fetch;

import com.github.tomakehurst.wiremock.client.WireMock;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.apache.hc.client5.http.DnsResolver;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.util.Set;
import java.util.zip.GZIPOutputStream;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SafeHttpClientWireMockTest {

    @RegisterExtension
    static WireMockExtension wiremock = WireMockExtension.newInstance()
        .options(WireMockConfiguration.wireMockConfig().dynamicPort().dynamicHttpsPort())
        .build();

    private SafeHttpClient client;

    @BeforeEach
    void setUp() throws Exception {
        int httpPort = wiremock.getPort();
        int httpsPort = wiremock.getHttpsPort();
        Set<String> allowedHosts = Set.of(
            "localhost:" + httpPort,
            "127.0.0.1:" + httpPort,
            "localhost:" + httpsPort,
            "127.0.0.1:" + httpsPort,
            "localhost",
            "127.0.0.1"
        );
        UrlPolicy urlPolicy = new UrlPolicy(false, allowedHosts);
        IpBlocklist ipBlocklist = new IpBlocklist();

        DnsResolver stubDns = new DnsResolver() {
            @Override
            public InetAddress[] resolve(String host) {
                return new InetAddress[] { InetAddress.getLoopbackAddress() };
            }

            @Override
            public String resolveCanonicalHostname(String host) {
                return host;
            }
        };
        ValidatingDnsResolver resolver = new ValidatingDnsResolver(ipBlocklist, allowedHosts, stubDns);

        javax.net.ssl.SSLContext sslContext = org.apache.hc.core5.ssl.SSLContexts.custom()
            .loadTrustMaterial((chain, authType) -> true)
            .build();

        WebhookUrlPolicy webhookUrlPolicy = new WebhookUrlPolicy(allowedHosts);

        client = new SafeHttpClient(urlPolicy, resolver, "https://marketscout.local/bot", sslContext, webhookUrlPolicy);
    }

    @AfterEach
    void tearDown() {
        if (client != null) {
            client.close();
        }
    }

    @Test
    @DisplayName("Should fetch standard HTML page with User-Agent header")
    void shouldFetchHtmlPage() {
        wiremock.stubFor(get(urlEqualTo("/pricing"))
            .willReturn(aResponse()
                .withStatus(200)
                .withHeader("Content-Type", "text/html; charset=UTF-8")
                .withBody("<html><body><h1>Pricing</h1></body></html>")));

        String targetUrl = "http://localhost:" + wiremock.getPort() + "/pricing";
        FetchResult result = client.fetch(targetUrl);

        assertThat(result.statusCode()).isEqualTo(200);
        assertThat(result.contentType()).contains("text/html");
        assertThat(result.body()).contains("<h1>Pricing</h1>");

        wiremock.verify(getRequestedFor(urlEqualTo("/pricing"))
            .withHeader("User-Agent", containing("MarketScoutBot/1.0 (+https://marketscout.local/bot)")));
    }

    @Test
    @DisplayName("Should block redirect to private AWS/cloud metadata address")
    void shouldBlockRedirectToInternalIp() {
        wiremock.stubFor(get(urlEqualTo("/redirect-meta"))
            .willReturn(aResponse()
                .withStatus(302)
                .withHeader("Location", "http://169.254.169.254/latest/meta-data/")));

        String targetUrl = "http://localhost:" + wiremock.getPort() + "/redirect-meta";
        assertThatThrownBy(() -> client.fetch(targetUrl))
            .isInstanceOf(UrlBlockedException.class);
    }

    @Test
    @DisplayName("Should reject redirect chain exceeding 3 hops")
    void shouldRejectRedirectChainExceeding3Hops() {
        int port = wiremock.getPort();
        wiremock.stubFor(get(urlEqualTo("/hop1"))
            .willReturn(aResponse().withStatus(302).withHeader("Location", "http://localhost:" + port + "/hop2")));
        wiremock.stubFor(get(urlEqualTo("/hop2"))
            .willReturn(aResponse().withStatus(302).withHeader("Location", "http://localhost:" + port + "/hop3")));
        wiremock.stubFor(get(urlEqualTo("/hop3"))
            .willReturn(aResponse().withStatus(302).withHeader("Location", "http://localhost:" + port + "/hop4")));
        wiremock.stubFor(get(urlEqualTo("/hop4"))
            .willReturn(aResponse().withStatus(302).withHeader("Location", "http://localhost:" + port + "/hop5")));

        String targetUrl = "http://localhost:" + port + "/hop1";
        assertThatThrownBy(() -> client.fetch(targetUrl))
            .isInstanceOf(TooManyRedirectsException.class)
            .hasMessageContaining("hops");
    }

    @Test
    @DisplayName("Should reject HTTPS to HTTP redirect downgrade")
    void shouldRejectHttpsToHttpDowngrade() {
        wiremock.stubFor(get(urlEqualTo("/downgrade"))
            .willReturn(aResponse()
                .withStatus(302)
                .withHeader("Location", "http://localhost:" + wiremock.getPort() + "/insecure")));

        String targetUrl = "https://localhost:" + wiremock.getHttpsPort() + "/downgrade";
        assertThatThrownBy(() -> client.fetch(targetUrl))
            .isInstanceOf(UrlBlockedException.class)
            .hasMessageContaining("downgrade");
    }

    @Test
    @DisplayName("Should abort when uncompressed body exceeds 2 MB")
    void shouldAbortWhenBodyExceeds2Mb() {
        String largeBody = "x".repeat(2 * 1024 * 1024 + 100);
        wiremock.stubFor(get(urlEqualTo("/oversized"))
            .willReturn(aResponse()
                .withStatus(200)
                .withHeader("Content-Type", "text/html")
                .withBody(largeBody)));

        String targetUrl = "http://localhost:" + wiremock.getPort() + "/oversized";
        assertThatThrownBy(() -> client.fetch(targetUrl))
            .isInstanceOf(ResponseTooLargeException.class);
    }

    @Test
    @DisplayName("Should abort gzip bomb when decoded body exceeds 2 MB")
    void shouldAbortGzipBomb() throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (GZIPOutputStream gzos = new GZIPOutputStream(baos)) {
            // Write 3 MB of zeroes which compress to just a few KB
            byte[] chunk = new byte[64 * 1024];
            for (int i = 0; i < 48; i++) {
                gzos.write(chunk);
            }
        }
        byte[] gzippedBomb = baos.toByteArray();

        wiremock.stubFor(get(urlEqualTo("/gzip-bomb"))
            .willReturn(aResponse()
                .withStatus(200)
                .withHeader("Content-Type", "text/html")
                .withHeader("Content-Encoding", "gzip")
                .withBody(gzippedBomb)));

        String targetUrl = "http://localhost:" + wiremock.getPort() + "/gzip-bomb";
        assertThatThrownBy(() -> client.fetch(targetUrl))
            .isInstanceOf(ResponseTooLargeException.class);
    }

    @Test
    @DisplayName("Should reject unsupported Content-Type like application/zip or image/png")
    void shouldRejectUnsupportedContentType() {
        wiremock.stubFor(get(urlEqualTo("/file.zip"))
            .willReturn(aResponse()
                .withStatus(200)
                .withHeader("Content-Type", "application/zip")
                .withBody("binary-content")));

        String targetUrl = "http://localhost:" + wiremock.getPort() + "/file.zip";
        assertThatThrownBy(() -> client.fetch(targetUrl))
            .isInstanceOf(UnsupportedContentTypeException.class);
    }

    @Test
    @DisplayName("Should timeout when server drip is too slow")
    void shouldTimeoutOnSlowResponse() {
        wiremock.stubFor(get(urlEqualTo("/slow"))
            .willReturn(aResponse()
                .withStatus(200)
                .withHeader("Content-Type", "text/html")
                .withFixedDelay(16_000)
                .withBody("<html>too late</html>")));

        String targetUrl = "http://localhost:" + wiremock.getPort() + "/slow";
        assertThatThrownBy(() -> client.fetch(targetUrl))
            .isInstanceOf(FetchTimeoutException.class);
    }

    @Test
    @DisplayName("Should post json to webhook without following redirects")
    void shouldPostJsonToWebhook() {
        int httpsPort = wiremock.getHttpsPort();
        wiremock.stubFor(post(urlEqualTo("/api/webhooks/alerts"))
            .willReturn(aResponse()
                .withStatus(204)));

        String webhookUrl = "https://localhost:" + httpsPort + "/api/webhooks/alerts";
        int status = client.postJson(webhookUrl, "{\"content\":\"test alert\"}");

        assertThat(status).isEqualTo(204);
        wiremock.verify(postRequestedFor(urlEqualTo("/api/webhooks/alerts"))
            .withHeader("Content-Type", containing("application/json"))
            .withRequestBody(equalTo("{\"content\":\"test alert\"}")));
    }

    @Test
    @DisplayName("Should decode deflate encoded response")
    void shouldDecodeDeflate() throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (java.util.zip.DeflaterOutputStream dos = new java.util.zip.DeflaterOutputStream(baos)) {
            dos.write("<html><body>Deflate content</body></html>".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }

        wiremock.stubFor(get(urlEqualTo("/deflate-page"))
            .willReturn(aResponse()
                .withStatus(200)
                .withHeader("Content-Type", "text/html")
                .withHeader("Content-Encoding", "deflate")
                .withBody(baos.toByteArray())));

        FetchResult result = client.fetch("http://localhost:" + wiremock.getPort() + "/deflate-page");
        assertThat(result.body()).contains("Deflate content");
    }

    @Test
    @DisplayName("Should fail when redirect has no Location header")
    void shouldFailOnMissingLocationHeader() {
        wiremock.stubFor(get(urlEqualTo("/bad-redirect"))
            .willReturn(aResponse().withStatus(302)));

        assertThatThrownBy(() -> client.fetch("http://localhost:" + wiremock.getPort() + "/bad-redirect"))
            .isInstanceOf(FetchException.class)
            .hasMessageContaining("without Location header");
    }

    @Test
    @DisplayName("Should allow text/plain for robots.txt")
    void shouldAllowTextPlainForRobots() {
        wiremock.stubFor(get(urlEqualTo("/robots.txt"))
            .willReturn(aResponse()
                .withStatus(200)
                .withHeader("Content-Type", "text/plain")
                .withBody("User-agent: *\nDisallow:")));

        FetchResult result = client.fetch("http://localhost:" + wiremock.getPort() + "/robots.txt");
        assertThat(result.statusCode()).isEqualTo(200);
        assertThat(result.body()).contains("User-agent");
    }

    @Test
    @DisplayName("Should instantiate SafeHttpClient with default constructors")
    void shouldInstantiateWithOverloads() {
        UrlPolicy policy = new UrlPolicy(false, Set.of());
        ValidatingDnsResolver resolver = new ValidatingDnsResolver(new IpBlocklist(), Set.of(), null);
        try (SafeHttpClient c1 = new SafeHttpClient(policy, resolver, null);
             SafeHttpClient c2 = new SafeHttpClient(policy, resolver, "https://test.com", null)) {
            assertThat(c1).isNotNull();
            assertThat(c2).isNotNull();
        }
    }
}
