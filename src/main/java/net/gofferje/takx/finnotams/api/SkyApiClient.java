package net.gofferje.takx.finnotams.api;

import net.gofferje.takx.finnotams.FinNotamsConstants;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;

/**
 * Shared HTTP client for the Sky API: timeouts, retries with exponential backoff, Retry-After handling,
 * conditional GETs and POST JSON support.
 */
public class SkyApiClient
{
    private static final Logger LOG = LoggerFactory.getLogger(SkyApiClient.class);
    private static final int MAX_RETRIES = 2;
    private static final long MAX_RETRY_AFTER_MS = 300_000L;

    /** Injectable sleeper for tests. */
    public interface Sleeper
    {
        void sleep(long millis) throws InterruptedException;
    }

    public record Response(int status, String body, String etag, String lastModified)
    {
        public boolean notModified()
        {
            return status == 304;
        }
    }

    private final HttpClient http;
    private final String userAgent;
    private final Duration requestTimeout;
    private final Sleeper sleeper;
    private final long[] retryDelaysMs;

    public SkyApiClient()
    {
        this(FinNotamsConstants.USER_AGENT, Duration.ofSeconds(5), Duration.ofSeconds(15),
            Thread::sleep, new long[] {1000L, 3000L});
    }

    public SkyApiClient(String userAgent, Duration connectTimeout, Duration requestTimeout,
                        Sleeper sleeper, long[] retryDelaysMs)
    {
        this.userAgent = userAgent;
        this.requestTimeout = requestTimeout;
        this.sleeper = sleeper;
        this.retryDelaysMs = retryDelaysMs;
        this.http = HttpClient.newBuilder()
            .connectTimeout(connectTimeout)
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();
    }

    public Response get(String url) throws SkyApiException
    {
        return get(url, Map.of());
    }

    /** Conditional GET; optional headers If-None-Match / If-Modified-Since. 304 is returned, not thrown. */
    public Response get(String url, Map<String, String> headers) throws SkyApiException
    {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(url))
            .timeout(requestTimeout)
            .header("User-Agent", userAgent)
            .header("Accept", "application/json")
            .GET();
        if (headers != null)
        {
            headers.forEach(b::header);
        }
        return executeWithRetry(b.build());
    }

    /** POST with a JSON body (used by detailbypoint, body {@code {}}). */
    public Response postJson(String url, String jsonBody) throws SkyApiException
    {
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
            .timeout(requestTimeout)
            .header("User-Agent", userAgent)
            .header("Accept", "application/json")
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(jsonBody == null ? "{}" : jsonBody))
            .build();
        return executeWithRetry(request);
    }

    private Response executeWithRetry(HttpRequest request) throws SkyApiException
    {
        SkyApiException lastError = null;
        for (int attempt = 0; attempt <= MAX_RETRIES; attempt++)
        {
            long retryAfterMs = -1L;
            try
            {
                HttpResponse<String> resp = http.send(request, HttpResponse.BodyHandlers.ofString());
                int status = resp.statusCode();
                if (status == 304)
                {
                    return new Response(304, "",
                        resp.headers().firstValue("ETag").orElse(null),
                        resp.headers().firstValue("Last-Modified").orElse(null));
                }
                if (status >= 200 && status < 300)
                {
                    return new Response(status, resp.body(),
                        resp.headers().firstValue("ETag").orElse(null),
                        resp.headers().firstValue("Last-Modified").orElse(null));
                }
                String msg = "HTTP " + status + " for " + request.uri();
                if (isRetryable(status) && attempt < MAX_RETRIES)
                {
                    lastError = new SkyApiException(msg);
                    retryAfterMs = parseRetryAfter(resp.headers().firstValue("Retry-After").orElse(null));
                    LOG.debug("{}; retrying (attempt {})", msg, attempt + 1);
                }
                else
                {
                    throw new SkyApiException(msg);
                }
            }
            catch (IOException e)
            {
                lastError = new SkyApiException("Network error for " + request.uri() + ": " + e.getMessage(), e);
                if (attempt >= MAX_RETRIES)
                {
                    throw lastError;
                }
                LOG.debug("Network error; retrying (attempt {})", attempt + 1);
            }
            catch (InterruptedException e)
            {
                Thread.currentThread().interrupt();
                throw new SkyApiException("Interrupted while requesting " + request.uri(), e);
            }

            long delay = retryAfterMs >= 0 ? Math.min(retryAfterMs, MAX_RETRY_AFTER_MS)
                : retryDelaysMs[Math.min(attempt, retryDelaysMs.length - 1)];
            try
            {
                sleeper.sleep(delay);
            }
            catch (InterruptedException e)
            {
                Thread.currentThread().interrupt();
                throw new SkyApiException("Interrupted during retry backoff", e);
            }
        }
        throw lastError != null ? lastError : new SkyApiException("Request failed: " + request.uri());
    }

    private static boolean isRetryable(int status)
    {
        return status == 429 || status == 500 || status == 502 || status == 503 || status == 504;
    }

    private static long parseRetryAfter(String value)
    {
        if (value == null || value.isBlank())
        {
            return -1L;
        }
        try
        {
            long seconds = Long.parseLong(value.trim());
            return Math.max(0L, seconds * 1000L);
        }
        catch (NumberFormatException e)
        {
            return -1L;
        }
    }
}
