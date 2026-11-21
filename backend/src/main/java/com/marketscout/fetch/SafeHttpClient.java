package com.marketscout.fetch;

import org.apache.hc.client5.http.classic.methods.HttpGet;
import org.apache.hc.client5.http.classic.methods.HttpPost;
import org.apache.hc.client5.http.config.RequestConfig;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.CloseableHttpResponse;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManager;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.core5.http.ContentType;
import org.apache.hc.core5.http.Header;
import org.apache.hc.core5.http.HttpEntity;
import org.apache.hc.core5.http.io.entity.StringEntity;
import org.apache.hc.core5.io.CloseMode;
import org.apache.hc.core5.util.Timeout;

import org.apache.hc.client5.http.ssl.NoopHostnameVerifier;
import org.apache.hc.client5.http.ssl.SSLConnectionSocketFactoryBuilder;
import javax.net.ssl.SSLContext;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.GZIPInputStream;
import java.util.zip.InflaterInputStream;

public class SafeHttpClient implements Closeable {

    public static final int MAX_DECODED_BODY_BYTES = 2 * 1024 * 1024; // 2 MB
    public static final int MAX_REDIRECT_HOPS = 3;
    public static final long TOTAL_TIMEOUT_MS = 15_000; // 15 seconds

    private final UrlPolicy urlPolicy;
    private final String userAgent;
    private final CloseableHttpClient httpClient;
    private final PoolingHttpClientConnectionManager connectionManager;
    private final WebhookUrlPolicy webhookUrlPolicy;

    public SafeHttpClient(UrlPolicy urlPolicy, ValidatingDnsResolver dnsResolver, String crawlerContactUrl) {
        this(urlPolicy, dnsResolver, crawlerContactUrl, null, null);
    }

    public SafeHttpClient(UrlPolicy urlPolicy, ValidatingDnsResolver dnsResolver, String crawlerContactUrl, SSLContext sslContext) {
        this(urlPolicy, dnsResolver, crawlerContactUrl, sslContext, null);
    }

    public SafeHttpClient(UrlPolicy urlPolicy, ValidatingDnsResolver dnsResolver, String crawlerContactUrl, SSLContext sslContext, WebhookUrlPolicy webhookUrlPolicy) {
        this.urlPolicy = urlPolicy;
        this.userAgent = "MarketScoutBot/1.0 (+" + (crawlerContactUrl != null ? crawlerContactUrl : "https://marketscout.local/bot") + ")";
        this.webhookUrlPolicy = webhookUrlPolicy != null ? webhookUrlPolicy : new WebhookUrlPolicy();

        var connBuilder = PoolingHttpClientConnectionManagerBuilder.create()
            .setDnsResolver(dnsResolver);

        if (sslContext != null) {
            connBuilder.setSSLSocketFactory(
                SSLConnectionSocketFactoryBuilder.create()
                    .setSslContext(sslContext)
                    .setHostnameVerifier(NoopHostnameVerifier.INSTANCE)
                    .build()
            );
        }

        this.connectionManager = connBuilder.build();

        RequestConfig defaultRequestConfig = RequestConfig.custom()
            .setRedirectsEnabled(false)
            .setConnectTimeout(Timeout.ofSeconds(5))
            .setResponseTimeout(Timeout.ofSeconds(15))
            .build();

        this.httpClient = HttpClients.custom()
            .setConnectionManager(connectionManager)
            .setDefaultRequestConfig(defaultRequestConfig)
            .disableRedirectHandling()
            .disableCookieManagement()
            .disableAutomaticRetries()
            .disableContentCompression() // We manually decompress to strictly bound decoded payload
            .build();
    }

    public FetchResult fetch(String initialUrl) {
        long startTime = System.currentTimeMillis();
        int hops = 0;
        String currentUrl = initialUrl;
        String prevScheme = null;

        while (true) {
            if (System.currentTimeMillis() - startTime > TOTAL_TIMEOUT_MS) {
                throw new FetchTimeoutException("Total fetch timeout of " + TOTAL_TIMEOUT_MS + "ms exceeded");
            }

            if (hops > MAX_REDIRECT_HOPS) {
                throw new TooManyRedirectsException("Maximum redirect hops (" + MAX_REDIRECT_HOPS + ") exceeded");
            }

            UrlPolicy.ValidatedUrl validated = urlPolicy.validate(currentUrl);

            // Recheck HTTPS to HTTP downgrade
            if (prevScheme != null && prevScheme.equalsIgnoreCase("https") && validated.scheme().equalsIgnoreCase("http")) {
                throw new UrlBlockedException("HTTPS to HTTP redirect downgrade forbidden: " + currentUrl);
            }
            prevScheme = validated.scheme();

            HttpGet request = new HttpGet(validated.normalizedUrl());
            request.setHeader("User-Agent", userAgent);
            request.setHeader("Accept", "text/html, application/xhtml+xml");

            // Calculate remaining budget for response timeout
            long elapsed = System.currentTimeMillis() - startTime;
            long remaining = Math.max(1000, TOTAL_TIMEOUT_MS - elapsed);
            RequestConfig requestConfig = RequestConfig.custom()
                .setRedirectsEnabled(false)
                .setConnectTimeout(Timeout.ofSeconds(5))
                .setResponseTimeout(Timeout.ofMilliseconds(remaining))
                .build();
            request.setConfig(requestConfig);

            try (CloseableHttpResponse response = httpClient.execute(request)) {
                int statusCode = response.getCode();

                // Handle Redirects
                if (statusCode == 301 || statusCode == 302 || statusCode == 303 || statusCode == 307 || statusCode == 308) {
                    Header locationHeader = response.getFirstHeader("Location");
                    if (locationHeader == null || locationHeader.getValue().isBlank()) {
                        throw new FetchException("Redirect status " + statusCode + " without Location header");
                    }
                    String rawLocation = locationHeader.getValue().trim();
                    URI targetUri = URI.create(validated.normalizedUrl()).resolve(rawLocation);
                    currentUrl = targetUri.toString();
                    hops++;
                    continue;
                }

                // Collect headers
                Map<String, List<String>> headersMap = new LinkedHashMap<>();
                for (Header header : response.getHeaders()) {
                    headersMap.computeIfAbsent(header.getName(), k -> new ArrayList<>()).add(header.getValue());
                }

                Header ctHeader = response.getFirstHeader("Content-Type");
                String contentType = ctHeader != null ? ctHeader.getValue() : "";

                // Validate Content-Type: only text/html and application/xhtml+xml (or text/plain for robots.txt)
                boolean isRobots = validated.normalizedUrl().endsWith("/robots.txt");
                if (!isValidContentType(contentType, isRobots)) {
                    throw new UnsupportedContentTypeException("Unsupported Content-Type: " + contentType);
                }

                // Read and decompress body with 2 MB cap
                HttpEntity entity = response.getEntity();
                String body = "";
                if (entity != null) {
                    Header encHeader = response.getFirstHeader("Content-Encoding");
                    String encoding = encHeader != null ? encHeader.getValue().trim().toLowerCase(Locale.ROOT) : "";

                    try (InputStream rawStream = entity.getContent();
                         InputStream decodedStream = wrapDecompressionStream(rawStream, encoding)) {
                        body = readBoundedString(decodedStream, contentType, startTime);
                    }
                }

                return new FetchResult(validated.normalizedUrl(), statusCode, contentType, body, headersMap);
            } catch (SocketTimeoutException e) {
                throw new FetchTimeoutException("Request timed out: " + e.getMessage(), e);
            } catch (FetchException e) {
                throw e;
            } catch (IOException e) {
                if (System.currentTimeMillis() - startTime >= TOTAL_TIMEOUT_MS) {
                    throw new FetchTimeoutException("Request timed out: " + e.getMessage(), e);
                }
                throw new FetchException("Network I/O error fetching URL: " + e.getMessage(), e);
            }
        }
    }

    public int postJson(String url, String jsonBody) {
        URI validatedUri = webhookUrlPolicy.validate(url);

        HttpPost request = new HttpPost(validatedUri);
        request.setHeader("Content-Type", "application/json");
        request.setHeader("User-Agent", userAgent);
        request.setEntity(new StringEntity(jsonBody != null ? jsonBody : "{}", ContentType.APPLICATION_JSON));

        RequestConfig requestConfig = RequestConfig.custom()
            .setRedirectsEnabled(false)
            .setConnectTimeout(Timeout.ofSeconds(5))
            .setResponseTimeout(Timeout.ofSeconds(10))
            .build();
        request.setConfig(requestConfig);

        try (CloseableHttpResponse response = httpClient.execute(request)) {
            return response.getCode();
        } catch (SocketTimeoutException e) {
            throw new FetchTimeoutException("Webhook POST timed out: " + e.getMessage(), e);
        } catch (IOException e) {
            throw new FetchException("Network error during webhook POST: " + e.getMessage(), e);
        }
    }

    public int postControlJson(String url, String jsonBody, Map<String, String> headers) {
        UrlPolicy.ValidatedUrl validated = urlPolicy.validate(url);

        HttpPost request = new HttpPost(validated.uri());
        request.setHeader("Content-Type", "application/json");
        request.setHeader("User-Agent", userAgent);
        if (headers != null) {
            headers.forEach(request::setHeader);
        }
        request.setEntity(new StringEntity(jsonBody != null ? jsonBody : "{}", ContentType.APPLICATION_JSON));

        RequestConfig requestConfig = RequestConfig.custom()
            .setRedirectsEnabled(false)
            .setConnectTimeout(Timeout.ofSeconds(5))
            .setResponseTimeout(Timeout.ofSeconds(10))
            .build();
        request.setConfig(requestConfig);

        try (CloseableHttpResponse response = httpClient.execute(request)) {
            return response.getCode();
        } catch (SocketTimeoutException e) {
            throw new FetchTimeoutException("Control POST timed out: " + e.getMessage(), e);
        } catch (IOException e) {
            throw new FetchException("Network error during control POST: " + e.getMessage(), e);
        }
    }

    private boolean isValidContentType(String contentType, boolean isRobots) {
        if (contentType == null || contentType.isBlank()) {
            return false;
        }
        String lower = contentType.toLowerCase(Locale.ROOT);
        if (lower.contains("text/html") || lower.contains("application/xhtml+xml")) {
            return true;
        }
        return isRobots && lower.contains("text/plain");
    }

    private InputStream wrapDecompressionStream(InputStream in, String encoding) throws IOException {
        if (encoding.contains("gzip")) {
            return new GZIPInputStream(in);
        } else if (encoding.contains("deflate")) {
            return new InflaterInputStream(in);
        }
        return in;
    }

    private String readBoundedString(InputStream in, String contentType, long startTime) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int bytesRead;
        long totalBytes = 0;

        while ((bytesRead = in.read(buffer)) != -1) {
            if (System.currentTimeMillis() - startTime > TOTAL_TIMEOUT_MS) {
                throw new FetchTimeoutException("Timeout reading response body");
            }
            totalBytes += bytesRead;
            if (totalBytes > MAX_DECODED_BODY_BYTES) {
                throw new ResponseTooLargeException("Decoded response body exceeds " + MAX_DECODED_BODY_BYTES + " bytes");
            }
            baos.write(buffer, 0, bytesRead);
        }

        Charset charset = StandardCharsets.UTF_8;
        if (contentType != null && contentType.toLowerCase(Locale.ROOT).contains("charset=")) {
            try {
                String[] parts = contentType.split(";");
                for (String part : parts) {
                    String trimmed = part.trim().toLowerCase(Locale.ROOT);
                    if (trimmed.startsWith("charset=")) {
                        String charsetName = trimmed.substring(8).trim().replace("\"", "");
                        charset = Charset.forName(charsetName);
                        break;
                    }
                }
            } catch (Exception ignored) {
                charset = StandardCharsets.UTF_8;
            }
        }

        return baos.toString(charset);
    }

    @Override
    public void close() {
        httpClient.close(CloseMode.GRACEFUL);
        connectionManager.close();
    }
}
