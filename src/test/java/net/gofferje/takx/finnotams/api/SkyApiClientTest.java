package net.gofferje.takx.finnotams.api;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SkyApiClientTest
{
    private HttpServer server;
    private String base;

    @BeforeEach
    void setUp() throws Exception
    {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.start();
        base = "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @AfterEach
    void tearDown()
    {
        server.stop(0);
    }

    private static void respond(com.sun.net.httpserver.HttpExchange ex, int status, String body,
                                Map<String, String> headers) throws java.io.IOException
    {
        headers.forEach((k, v) -> ex.getResponseHeaders().add(k, v));
        byte[] bytes = body == null ? new byte[0] : body.getBytes(StandardCharsets.UTF_8);
        ex.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
        if (bytes.length > 0)
        {
            try (OutputStream out = ex.getResponseBody())
            {
                out.write(bytes);
            }
        }
        else
        {
            ex.close();
        }
    }

    private SkyApiClient client(List<Long> sleeps)
    {
        return new SkyApiClient("TestAgent/1.0", Duration.ofSeconds(2), Duration.ofSeconds(5),
            sleeps::add, new long[] {5L, 10L});
    }

    @Test
    void sendsUserAgentAcceptAndConditionalHeaders() throws Exception
    {
        AtomicReference<String> ua = new AtomicReference<>();
        AtomicReference<String> accept = new AtomicReference<>();
        AtomicReference<String> inm = new AtomicReference<>();
        AtomicReference<String> ims = new AtomicReference<>();
        server.createContext("/ok", ex ->
        {
            ua.set(ex.getRequestHeaders().getFirst("User-Agent"));
            accept.set(ex.getRequestHeaders().getFirst("Accept"));
            inm.set(ex.getRequestHeaders().getFirst("If-None-Match"));
            ims.set(ex.getRequestHeaders().getFirst("If-Modified-Since"));
            respond(ex, 200, "{\"ok\":true}", Map.of("ETag", "\"v1\"", "Last-Modified", "Thu, 25 Dec 2026 00:00:00 GMT"));
        });
        SkyApiClient.Response resp = client(new ArrayList<>()).get(base + "/ok",
            Map.of("If-None-Match", "\"v0\"", "If-Modified-Since", "Wed, 24 Dec 2026 00:00:00 GMT"));
        assertThat(resp.status()).isEqualTo(200);
        assertThat(resp.body()).contains("ok");
        assertThat(resp.etag()).isEqualTo("\"v1\"");
        assertThat(resp.lastModified()).contains("25 Dec 2026");
        assertThat(ua.get()).isEqualTo("TestAgent/1.0");
        assertThat(accept.get()).isEqualTo("application/json");
        assertThat(inm.get()).isEqualTo("\"v0\"");
        assertThat(ims.get()).contains("24 Dec 2026");
    }

    @Test
    void notModifiedIsReturnedNotThrown() throws Exception
    {
        server.createContext("/cached", ex -> respond(ex, 304, null, Map.of("ETag", "\"v1\"")));
        SkyApiClient.Response resp = client(new ArrayList<>()).get(base + "/cached");
        assertThat(resp.notModified()).isTrue();
        assertThat(resp.status()).isEqualTo(304);
    }

    @Test
    void retries503ThenSucceeds() throws Exception
    {
        AtomicInteger calls = new AtomicInteger();
        server.createContext("/flaky", ex ->
        {
            if (calls.incrementAndGet() < 3)
            {
                respond(ex, 503, "unavailable", Map.of());
            }
            else
            {
                respond(ex, 200, "{\"ok\":true}", Map.of());
            }
        });
        List<Long> sleeps = new ArrayList<>();
        SkyApiClient.Response resp = client(sleeps).get(base + "/flaky");
        assertThat(resp.status()).isEqualTo(200);
        assertThat(calls.get()).isEqualTo(3);
        assertThat(sleeps).containsExactly(5L, 10L);
    }

    @Test
    void retries429UsingRetryAfter() throws Exception
    {
        AtomicInteger calls = new AtomicInteger();
        server.createContext("/limited", ex ->
        {
            if (calls.incrementAndGet() == 1)
            {
                respond(ex, 429, "slow down", Map.of("Retry-After", "2"));
            }
            else
            {
                respond(ex, 200, "{\"ok\":true}", Map.of());
            }
        });
        List<Long> sleeps = new ArrayList<>();
        SkyApiClient.Response resp = client(sleeps).get(base + "/limited");
        assertThat(resp.status()).isEqualTo(200);
        assertThat(sleeps).containsExactly(2000L);
    }

    @Test
    void doesNotRetry400()
    {
        AtomicInteger calls = new AtomicInteger();
        server.createContext("/bad", ex ->
        {
            calls.incrementAndGet();
            respond(ex, 400, "bad request", Map.of());
        });
        List<Long> sleeps = new ArrayList<>();
        assertThatThrownBy(() -> client(sleeps).get(base + "/bad"))
            .isInstanceOf(SkyApiException.class)
            .hasMessageContaining("400");
        assertThat(calls.get()).isEqualTo(1);
        assertThat(sleeps).isEmpty();
    }

    @Test
    void postJsonSendsBodyAndContentType() throws Exception
    {
        AtomicReference<String> method = new AtomicReference<>();
        AtomicReference<String> contentType = new AtomicReference<>();
        AtomicReference<String> body = new AtomicReference<>();
        server.createContext("/detail", ex ->
        {
            method.set(ex.getRequestMethod());
            contentType.set(ex.getRequestHeaders().getFirst("Content-Type"));
            body.set(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            respond(ex, 200, "{\"data\":{}}", Map.of());
        });
        SkyApiClient.Response resp = client(new ArrayList<>()).postJson(base + "/detail", "{}");
        assertThat(resp.status()).isEqualTo(200);
        assertThat(method.get()).isEqualTo("POST");
        assertThat(contentType.get()).startsWith("application/json");
        assertThat(body.get()).isEqualTo("{}");
    }
}
