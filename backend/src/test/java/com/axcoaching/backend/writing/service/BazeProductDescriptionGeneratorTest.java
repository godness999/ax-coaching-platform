package com.axcoaching.backend.writing.service;

import static com.axcoaching.backend.writing.service.ProductDescriptionGenerationFixtures.inputs;
import static com.axcoaching.backend.writing.service.ProductDescriptionGenerationFixtures.job;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.axcoaching.backend.ai.entity.AiJob;
import com.axcoaching.backend.ai.entity.AiJobErrorCode;
import com.axcoaching.backend.ai.service.AiJobFailure;
import com.axcoaching.backend.ai.service.AiJobUsage;
import com.axcoaching.backend.ai.service.AiProperties;
import com.axcoaching.backend.ai.service.BazeChatClient;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * A BAZE {@code PRODUCT_DESCRIPTION} job end to end through {@link ProductDescriptionGenerators#generate}, the real
 * {@link BazeChatClient} and a loopback HTTP server (127.0.0.1, ephemeral port) standing in for the gateway — no
 * external network. Covers the request (job model, prompts, strict schema), parsing with token counts, the shared
 * final rules, and every provider failure: one call per job, never retried, never answered by the mock.
 */
@ExtendWith(OutputCaptureExtension.class)
class BazeProductDescriptionGeneratorTest {
    private static final String KEY = "test-key-product-description-secret";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private HttpServer server;
    private AiProperties properties;
    private final AtomicReference<String> lastBody = new AtomicReference<>();
    private final AtomicInteger calls = new AtomicInteger();
    private volatile int status = 200;
    private volatile String responseBody = ok("{\"title\":\"유기 반상기\",\"body\":\"놋쇠로 만든 반상기입니다.\"}");
    private volatile long delayMillis = 0;
    private final CountDownLatch release = new CountDownLatch(1);

    @BeforeEach void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/v1/gateway/", exchange -> {
            calls.incrementAndGet();
            lastBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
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
        return response(content, "stop", null);
    }

    private static String response(String content, String finishReason, String refusal) {
        Map<String, Object> message = new LinkedHashMap<>();
        message.put("role", "assistant");
        message.put("content", content);
        if (refusal != null) message.put("refusal", refusal);
        return JSON.writeValueAsString(Map.of("id", "chatcmpl-1", "object", "chat.completion",
                "choices", List.of(Map.of("index", 0, "finish_reason", finishReason, "message", message)),
                "usage", Map.of("prompt_tokens", 1200, "completion_tokens", 480, "total_tokens", 1680)));
    }

    private ProductDescriptionGenerators generators() {
        var client = new BazeChatClient(properties);
        return new ProductDescriptionGenerators(List.of(new MockProductDescriptionGenerator(properties),
                new BazeProductDescriptionGenerator(client, properties)), properties);
    }

    private static AiJob bazeJob() {
        return job(inputs(), "baze", "product-description-baze-v1", "job-model");
    }

    private AiJobFailure failure() {
        Throwable thrown = catchThrowable(() -> generators().generate(bazeJob()));
        assertThat(thrown).isInstanceOf(AiJobFailure.class);
        return (AiJobFailure) thrown;
    }

    @Test void sendsOneStrictRequestWithTheJobModelAndReturnsTheDraftWithUsage(CapturedOutput output) {
        GeneratedProductDescription draft = generators().generate(bazeJob());

        assertThat(draft.title()).isEqualTo("유기 반상기");
        assertThat(draft.body()).isEqualTo("놋쇠로 만든 반상기입니다.");
        assertThat(draft.usage()).isEqualTo(new AiJobUsage(1200L, 480L));
        assertThat(calls.get()).isEqualTo(1);

        JsonNode body = JSON.readTree(lastBody.get());
        assertThat(body.path("model").asString()).as("the job's model, not the configured one").isEqualTo("job-model");
        assertThat(body.path("messages").get(0).path("content").asString()).isEqualTo(BazeProductDescriptionPrompts.SYSTEM);
        assertThat(body.path("messages").get(1).path("content").asString())
                .isEqualTo(BazeProductDescriptionPrompts.user(inputs()));
        JsonNode format = body.path("response_format");
        assertThat(format.path("type").asString()).isEqualTo("json_schema");
        assertThat(format.path("json_schema").path("name").asString()).isEqualTo("product_description");
        assertThat(format.path("json_schema").path("strict").asBoolean()).isTrue();
        assertThat(format.path("json_schema").path("schema").path("additionalProperties").asBoolean(true)).isFalse();
        assertThat(output.getAll()).doesNotContain(KEY, "유기 반상기", "놋쇠");
    }

    @Test void structuredOutputOffSendsNoSchema() {
        properties.getBaze().setStructuredOutput(false);
        responseBody = ok("```json\n{\"title\":\"유기 반상기\",\"body\":\"반상기입니다.\"}\n```");
        assertThat(generators().generate(bazeJob()).title()).isEqualTo("유기 반상기");
        assertThat(JSON.readTree(lastBody.get()).has("response_format")).isFalse();
    }

    @Test void ungroundedGuardedTermFromTheModelIsInvalidOutput() {
        responseBody = ok("{\"title\":\"명장의 유기 반상기\",\"body\":\"놋쇠로 만든 반상기입니다.\"}");
        assertThat(failure().code()).isEqualTo(AiJobErrorCode.INVALID_AI_OUTPUT);
        responseBody = ok("{\"title\":\"유기 반상기\",\"body\":\"구리 함량 78%의 반상기입니다.\"}");
        assertThat(failure().code()).isEqualTo(AiJobErrorCode.INVALID_AI_OUTPUT);
    }

    @Test void lengthAndShapeViolationsAreInvalidOutput() {
        responseBody = ok("{\"title\":\"" + "가".repeat(101) + "\",\"body\":\"본문\"}");
        assertThat(failure().getMessage()).isEqualTo("소개글 제목이 너무 길어요.");
        responseBody = ok("{\"title\":\"제목\",\"body\":\"" + "가".repeat(3_001) + "\"}");
        assertThat(failure().getMessage()).isEqualTo("소개글 본문이 너무 길어요.");
        responseBody = ok("{\"title\":\"  \",\"body\":\"본문\"}");
        assertThat(failure().getMessage()).isEqualTo("소개글 제목이 비어 있어요.");
        responseBody = ok("{\"title\":\"제목\",\"body\":\"본문\",\"tags\":\"x\"}");
        assertThat(failure().code()).isEqualTo(AiJobErrorCode.INVALID_AI_OUTPUT);
        responseBody = ok("제목: 유기 반상기");
        assertThat(failure().code()).isEqualTo(AiJobErrorCode.INVALID_AI_OUTPUT);
    }

    @Test void truncatedRefusedEmptyAndOversizedResponsesAreInvalidOutput() {
        responseBody = response("{\"title\":\"유기 반상기\",\"body\":\"놋쇠", "length", null);
        assertThat(failure().code()).isEqualTo(AiJobErrorCode.INVALID_AI_OUTPUT);
        responseBody = response(null, "stop", "요청을 처리할 수 없습니다.");
        assertThat(failure().code()).isEqualTo(AiJobErrorCode.INVALID_AI_OUTPUT);
        responseBody = ok("   ");
        assertThat(failure().code()).isEqualTo(AiJobErrorCode.INVALID_AI_OUTPUT);
        responseBody = "{\"choices\":[]}";
        assertThat(failure().code()).isEqualTo(AiJobErrorCode.INVALID_AI_OUTPUT);
        responseBody = ok("{\"title\":\"a\",\"body\":\"" + "가".repeat(400_000) + "\"}");   // > 1 MiB of UTF-8
        assertThat(failure().code()).isEqualTo(AiJobErrorCode.INVALID_AI_OUTPUT);
        assertThat(calls.get()).isEqualTo(5);
    }

    @Test void providerErrorsKeepTheirCodesAndAreNotRetried() {
        status = 500;
        assertThat(failure().code()).isEqualTo(AiJobErrorCode.PROVIDER_UNAVAILABLE);
        assertThat(calls.get()).as("no automatic retry").isEqualTo(1);
        status = 429;
        assertThat(failure().code()).isEqualTo(AiJobErrorCode.PROVIDER_RATE_LIMITED);
        status = 401;
        assertThat(failure().code()).isEqualTo(AiJobErrorCode.PROVIDER_UNAVAILABLE);
        status = 504;
        assertThat(failure().code()).isEqualTo(AiJobErrorCode.PROVIDER_TIMEOUT);
        assertThat(calls.get()).isEqualTo(4);
    }

    @Test void wholeCallTimeoutIsProviderTimeout() {
        properties.getBaze().setRequestTimeout(Duration.ofMillis(300));
        properties.getBaze().setConnectTimeout(Duration.ofMillis(300));
        delayMillis = 3_000;
        AiJobFailure failure = failure();
        assertThat(failure.code()).isEqualTo(AiJobErrorCode.PROVIDER_TIMEOUT);
        assertThat(calls.get()).isEqualTo(1);
    }

    @Test void connectionFailureIsProviderUnavailableAndNeverFallsBackToMock() throws IOException {
        int closedPort;
        try (var socket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            closedPort = socket.getLocalPort();
        }
        properties.getBaze().setBaseUrl("http://127.0.0.1:" + closedPort + "/v1/gateway");
        AiJobFailure failure = failure();
        assertThat(failure.code()).isEqualTo(AiJobErrorCode.PROVIDER_UNAVAILABLE);
        assertThat(failure.getMessage()).doesNotContain(KEY, "127.0.0.1", String.valueOf(closedPort));
    }

    @Test void keyRemovedAfterAcceptanceFailsWithoutAnyCall() {
        properties.getBaze().setApiKey("");
        AiJobFailure failure = failure();
        assertThat(failure.code()).isEqualTo(AiJobErrorCode.PROVIDER_UNAVAILABLE);
        assertThat(failure.getMessage()).isEqualTo("AI 서비스 설정이 없어 만들지 못했어요.");
        assertThat(calls.get()).isZero();
    }
}
