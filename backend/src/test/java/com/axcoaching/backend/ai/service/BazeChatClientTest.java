package com.axcoaching.backend.ai.service;

import com.axcoaching.backend.ai.entity.AiJobErrorCode;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.*;

/**
 * BAZE Gateway client against a loopback HTTP server (127.0.0.1, ephemeral port): request shape and auth,
 * status → job code mapping, whole-call timeout, body limit, and no secret/user text in logs. No external
 * network is used: the base URL always points at the local server (or a closed local port).
 */
@ExtendWith(OutputCaptureExtension.class)
class BazeChatClientTest {
    private static final String KEY = "test-key-0123456789-secret";
    private static final String USER_TEXT = "작가 원문 비밀 문장";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private HttpServer server;
    private AiProperties properties;
    private final AtomicReference<Exchange> last = new AtomicReference<>();
    private final AtomicInteger calls = new AtomicInteger();
    private volatile int status = 200;
    private volatile String responseBody = ok("{\"candidates\":[]}");
    private volatile long delayMillis = 0;
    private final CountDownLatch release = new CountDownLatch(1);

    record Exchange(String method, String path, String authorization, String contentType, String body) {}

    @BeforeEach void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/v1/gateway/", exchange -> {
            calls.incrementAndGet();
            byte[] request = exchange.getRequestBody().readAllBytes();
            last.set(new Exchange(exchange.getRequestMethod(), exchange.getRequestURI().getPath(),
                    exchange.getRequestHeaders().getFirst("Authorization"),
                    exchange.getRequestHeaders().getFirst("Content-Type"), new String(request, StandardCharsets.UTF_8)));
            if (delayMillis > 0) {
                try { release.await(delayMillis, TimeUnit.MILLISECONDS); } catch (InterruptedException ignored) { }
            }
            byte[] out = responseBody.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, out.length);
            exchange.getResponseBody().write(out);
            exchange.close();
        });
        server.start();
        properties = new AiProperties();
        properties.setProvider("baze");
        properties.getBaze().setBaseUrl("http://127.0.0.1:" + server.getAddress().getPort() + "/v1/gateway");
        properties.getBaze().setApiKey(KEY);
        properties.getBaze().setModel("configured-model");
        properties.getBaze().setRequestTimeout(Duration.ofSeconds(5));
        properties.getBaze().setConnectTimeout(Duration.ofSeconds(2));
    }

    @AfterEach void stop() {
        release.countDown();
        server.stop(0);
    }

    private static String ok(String content) {
        return JSON.writeValueAsString(Map.of(
                "id", "chatcmpl-1", "object", "chat.completion",
                "choices", java.util.List.of(Map.of("index", 0, "finish_reason", "stop",
                        "message", Map.of("role", "assistant", "content", content))),
                "usage", Map.of("prompt_tokens", 812, "completion_tokens", 345, "total_tokens", 1157)));
    }

    private BazeChatClient client() {
        return new BazeChatClient(properties);
    }

    private static BazeChatClient.Request request() {
        return new BazeChatClient.Request("job-model", "시스템 규칙", "<작가자료>" + USER_TEXT + "</작가자료>",
                "choice_candidates", Map.of("type", "object", "properties", Map.of(), "required", java.util.List.of(),
                "additionalProperties", false));
    }

    private static AiJobFailure failure(Runnable call) {
        Throwable thrown = catchThrowable(call::run);
        assertThat(thrown).isInstanceOf(AiJobFailure.class);
        return (AiJobFailure) thrown;
    }

    @Test void sendsAnAuthenticatedStrictJsonSchemaRequestAndReadsContentAndUsage() {
        responseBody = ok("{\"candidates\":[1]}");
        var response = client().complete(request());

        assertThat(response.content()).isEqualTo("{\"candidates\":[1]}");
        assertThat(response.usage()).isEqualTo(new AiJobUsage(812L, 345L));
        Exchange sent = last.get();
        assertThat(sent.method()).isEqualTo("POST");
        assertThat(sent.path()).isEqualTo("/v1/gateway/chat/completions/");
        assertThat(sent.authorization()).isEqualTo("Bearer " + KEY);
        assertThat(sent.contentType()).isEqualTo("application/json");
        JsonNode body = JSON.readTree(sent.body());
        assertThat(body.path("model").asString()).as("the job's model, not the configured one").isEqualTo("job-model");
        assertThat(body.path("stream").asBoolean()).isFalse();
        assertThat(body.path("max_tokens").asInt()).isEqualTo(4096);
        assertThat(body.path("messages").get(0).path("role").asString()).isEqualTo("system");
        assertThat(body.path("messages").get(1).path("content").asString()).contains(USER_TEXT);
        assertThat(body.path("response_format").path("type").asString()).isEqualTo("json_schema");
        assertThat(body.path("response_format").path("json_schema").path("strict").asBoolean()).isTrue();
        assertThat(body.path("response_format").path("json_schema").path("name").asString()).isEqualTo("choice_candidates");
        assertThat(body.has("temperature")).as("some gateway models accept only the default").isFalse();
        assertThat(calls.get()).isEqualTo(1);
    }

    @Test void structuredOutputCanBeTurnedOff() {
        properties.getBaze().setStructuredOutput(false);
        client().complete(request());
        assertThat(JSON.readTree(last.get().body()).has("response_format")).isFalse();
    }

    @Test void missingUsageIsNull() {
        responseBody = "{\"choices\":[{\"message\":{\"content\":\"x\"},\"finish_reason\":\"stop\"}]}";
        assertThat(client().complete(request()).usage()).isEqualTo(AiJobUsage.NONE);
    }

    @ParameterizedTest
    @CsvSource({
            "401, PROVIDER_UNAVAILABLE", "403, PROVIDER_UNAVAILABLE", "402, PROVIDER_UNAVAILABLE",
            "400, PROVIDER_UNAVAILABLE", "404, PROVIDER_UNAVAILABLE", "429, PROVIDER_RATE_LIMITED",
            "408, PROVIDER_TIMEOUT", "504, PROVIDER_TIMEOUT", "500, PROVIDER_UNAVAILABLE",
            "502, PROVIDER_UNAVAILABLE", "503, PROVIDER_UNAVAILABLE"})
    void statusCodesMapToJobCodesWithoutRetry(int code, AiJobErrorCode expected, CapturedOutput output) {
        status = code;
        responseBody = "{\"detail\":{\"code\":" + code + ",\"message\":\"Authentication Error " + KEY + "\"}}";
        AiJobFailure failure = failure(() -> client().complete(request()));
        assertThat(failure.code()).isEqualTo(expected);
        assertThat(failure.getMessage()).doesNotContain(KEY).doesNotContain("Authentication");
        assertThat(calls.get()).as("no automatic retry").isEqualTo(1);
        assertThat(output).doesNotContain(KEY).doesNotContain(USER_TEXT).doesNotContain("Authentication Error")
                .contains("status=" + code);
    }

    @Test void slowResponseIsCancelledAsTimeout() {
        properties.getBaze().setRequestTimeout(Duration.ofMillis(300));
        properties.getBaze().setConnectTimeout(Duration.ofMillis(300));
        delayMillis = 5_000;
        long started = System.nanoTime();
        AiJobFailure failure = failure(() -> client().complete(request()));
        assertThat(failure.code()).isEqualTo(AiJobErrorCode.PROVIDER_TIMEOUT);
        assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(3));
    }

    @Test void connectionFailureIsUnavailable() throws IOException {
        int closedPort;
        try (var socket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            closedPort = socket.getLocalPort();
        }
        properties.getBaze().setBaseUrl("http://127.0.0.1:" + closedPort + "/v1/gateway");
        assertThat(failure(() -> client().complete(request())).code()).isEqualTo(AiJobErrorCode.PROVIDER_UNAVAILABLE);
    }

    @Test void missingKeyFailsWithoutAnyCall() {
        properties.getBaze().setApiKey(" ");
        assertThat(failure(() -> client().complete(request())).code()).isEqualTo(AiJobErrorCode.PROVIDER_UNAVAILABLE);
        properties.getBaze().setApiKey(KEY);
        properties.getBaze().setBaseUrl("http://example.invalid/v1/gateway");
        assertThat(failure(() -> client().complete(request())).code())
                .as("plain http only to loopback").isEqualTo(AiJobErrorCode.PROVIDER_UNAVAILABLE);
        assertThat(calls.get()).isZero();
    }

    @Test void unusableSuccessBodiesAreInvalidOutput() {
        for (String body : new String[]{"not json", "{}", "{\"choices\":[]}",
                "{\"choices\":[{\"message\":{\"content\":null}}]}",
                "{\"choices\":[{\"message\":{\"content\":\"  \"}}]}",
                "{\"choices\":[{\"message\":{\"content\":\"x\",\"refusal\":\"no\"}}]}",
                "{\"choices\":[{\"message\":{\"content\":\"{\\\"a\\\":1\"},\"finish_reason\":\"length\"}]}",
                "{\"choices\":[],\"choices\":[]}"}) {
            responseBody = body;
            assertThat(failure(() -> client().complete(request())).code()).as(body).isEqualTo(AiJobErrorCode.INVALID_AI_OUTPUT);
        }
    }

    @Test void oversizedBodyIsInvalidOutput() {
        properties.getBaze().setMaxResponseBytes(1_000);
        responseBody = ok("x".repeat(5_000));
        assertThat(failure(() -> client().complete(request())).code()).isEqualTo(AiJobErrorCode.INVALID_AI_OUTPUT);
    }

    @Test void endpointJoinsTheBaseUrl() {
        assertThat(BazeChatClient.endpoint("https://factchat-cloud.mindlogic.ai/v1/gateway").toString())
                .isEqualTo("https://factchat-cloud.mindlogic.ai/v1/gateway/chat/completions/");
        assertThat(BazeChatClient.endpoint("https://factchat-cloud.mindlogic.ai/v1/gateway/").toString())
                .isEqualTo("https://factchat-cloud.mindlogic.ai/v1/gateway/chat/completions/");
    }
}
