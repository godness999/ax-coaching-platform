package com.axcoaching.backend.ai.service;

import com.axcoaching.backend.ai.entity.AiJob;
import com.axcoaching.backend.ai.entity.AiJobErrorCode;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Flow;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * BAZE Gateway Chat Completions ({@code POST {base-url}/chat/completions/}, OpenAI-compatible, Bearer key).
 * One call per job, no automatic retry (API 4.2), always outside any DB transaction (the caller is
 * {@link AiJobTarget#execute}).
 *
 * <p>The whole call — connect, request, response headers and body — is bounded by
 * {@code ai.baze.request-timeout}; on expiry the exchange is cancelled and the job fails PROVIDER_TIMEOUT. The
 * body is read up to {@code ai.baze.max-response-bytes}. HTTP failures map to the sanitized job codes:
 * 429 → PROVIDER_RATE_LIMITED; 408/504 and timeouts → PROVIDER_TIMEOUT; 401/402/403, other 4xx, 5xx and
 * connection errors → PROVIDER_UNAVAILABLE; a 2xx body without usable message content → INVALID_AI_OUTPUT.
 *
 * <p>Nothing secret or user-authored is logged: no key, no Authorization header, no prompt, no user input and
 * no provider body — only the HTTP status and the gateway's numeric {@code detail.code}.
 */
@Component
public class BazeChatClient {
    private static final Logger log = LoggerFactory.getLogger(BazeChatClient.class);
    private static final String PATH = "/chat/completions/";
    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .build();

    /**
     * One chat call. {@code schema} (a JSON Schema as plain maps/lists) is sent as a strict
     * {@code response_format: json_schema} when structured output is enabled; null sends none.
     */
    public record Request(String model, String systemPrompt, String userPrompt, String schemaName,
                          Map<String, Object> schema) {
        public Request {
            Objects.requireNonNull(model, "model");
            Objects.requireNonNull(systemPrompt, "systemPrompt");
            Objects.requireNonNull(userPrompt, "userPrompt");
        }
    }

    /** The first choice's message content and the reported token counts. */
    public record Response(String content, AiJobUsage usage) {}

    private final AiProperties properties;
    private final HttpClient http;

    public BazeChatClient(AiProperties properties) {
        this.properties = properties;
        this.http = HttpClient.newBuilder()
                .connectTimeout(properties.getBaze().getConnectTimeout())
                .followRedirects(HttpClient.Redirect.NEVER)
                .version(HttpClient.Version.HTTP_1_1)
                .build();
        if (AiJob.BAZE_PROVIDER.equals(properties.getProvider())) {
            List<String> problems = properties.bazeProblems();
            if (problems.isEmpty()) {
                log.info("AI provider baze selected (model {})", properties.getBaze().getModel());
            } else {
                log.warn("AI provider baze is not configured; new generations answer AI_NOT_CONFIGURED: {}", problems);
            }
        }
    }

    public Response complete(Request request) {
        AiProperties.Baze baze = properties.getBaze();
        if (baze.getApiKey() == null || baze.getApiKey().isBlank() || !AiProperties.Baze.validBaseUrl(baze.getBaseUrl())) {
            // Settings were removed after this job was accepted: fail, never fall back to mock.
            throw new AiJobFailure(AiJobErrorCode.PROVIDER_UNAVAILABLE, "AI 서비스 설정이 없어 후보를 만들지 못했어요.");
        }
        Duration timeout = baze.getRequestTimeout();
        HttpRequest httpRequest = HttpRequest.newBuilder(endpoint(baze.getBaseUrl()))
                .timeout(timeout)
                .header("Authorization", "Bearer " + baze.getApiKey())
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body(request, baze), StandardCharsets.UTF_8))
                .build();

        CompletableFuture<HttpResponse<byte[]>> call = http.sendAsync(httpRequest,
                info -> new LimitedBody(baze.getMaxResponseBytes()));
        HttpResponse<byte[]> response;
        try {
            response = call.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            call.cancel(true);
            throw timeout();
        } catch (InterruptedException e) {
            call.cancel(true);
            Thread.currentThread().interrupt();
            throw new AiJobFailure(AiJobErrorCode.WORKER_INTERRUPTED, "준비가 중단되었어요. 다시 시도해 주세요.");
        } catch (ExecutionException e) {
            throw callFailure(e);
        }
        return read(response);
    }

    static URI endpoint(String baseUrl) {
        String base = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        return URI.create(base + PATH);
    }

    static String body(Request request, AiProperties.Baze baze) {
        var body = new LinkedHashMap<String, Object>();
        body.put("model", request.model());
        body.put("messages", List.of(
                Map.of("role", "system", "content", request.systemPrompt()),
                Map.of("role", "user", "content", request.userPrompt())));
        body.put("max_tokens", baze.getMaxTokens());
        body.put("stream", false);
        if (baze.isStructuredOutput() && request.schema() != null) {
            var jsonSchema = new LinkedHashMap<String, Object>();
            jsonSchema.put("name", request.schemaName());
            jsonSchema.put("strict", true);
            jsonSchema.put("schema", request.schema());
            body.put("response_format", Map.of("type", "json_schema", "json_schema", jsonSchema));
        }
        return JSON.writeValueAsString(body);
    }

    private Response read(HttpResponse<byte[]> response) {
        int status = response.statusCode();
        if (status < 200 || status >= 300) throw statusFailure(status, response.body());
        JsonNode root;
        try {
            root = JSON.readTree(response.body());
        } catch (JacksonException e) {
            throw invalid();
        }
        JsonNode choices = root == null ? null : root.get("choices");
        if (choices == null || !choices.isArray() || choices.isEmpty()) throw invalid();
        JsonNode choice = choices.get(0);
        JsonNode message = choice.path("message");
        JsonNode refusal = message.get("refusal");
        if (refusal != null && !refusal.isNull()) throw invalid();
        if ("length".equals(choice.path("finish_reason").asString(""))) {
            throw new AiJobFailure(AiJobErrorCode.INVALID_AI_OUTPUT, "AI 응답이 길이 제한에서 끊겼어요.");
        }
        JsonNode content = message.get("content");
        if (content == null || !content.isString() || content.asString().isBlank()) throw invalid();
        JsonNode usage = root.path("usage");
        return new Response(content.asString(), new AiJobUsage(tokens(usage.get("prompt_tokens")),
                tokens(usage.get("completion_tokens"))));
    }

    private static Long tokens(JsonNode node) {
        if (node == null || !node.isIntegralNumber() || !node.canConvertToLong()) return null;
        long value = node.longValue();
        return value < 0 ? null : value;
    }

    private static AiJobFailure statusFailure(int status, byte[] body) {
        log.warn("BAZE chat call failed: status={} code={}", status, detailCode(body));
        return switch (status) {
            case 429 -> new AiJobFailure(AiJobErrorCode.PROVIDER_RATE_LIMITED,
                    "AI 서비스 요청이 많아요. 잠시 뒤 다시 시도해 주세요.");
            case 408, 504 -> timeout();
            case 401, 403 -> new AiJobFailure(AiJobErrorCode.PROVIDER_UNAVAILABLE,
                    "AI 서비스 인증에 실패했어요. 서버 설정을 확인해 주세요.");
            case 402 -> new AiJobFailure(AiJobErrorCode.PROVIDER_UNAVAILABLE, "AI 서비스 사용 한도가 부족해요.");
            default -> status >= 500
                    ? new AiJobFailure(AiJobErrorCode.PROVIDER_UNAVAILABLE,
                    "AI 서비스에 일시적인 문제가 있어요. 잠시 뒤 다시 시도해 주세요.")
                    : new AiJobFailure(AiJobErrorCode.PROVIDER_UNAVAILABLE,
                    "AI 서비스가 요청을 받지 않았어요. 서버 설정을 확인해 주세요.");
        };
    }

    /** The gateway's numeric {@code detail.code} (e.g. 6004), or "-"; never the message text. */
    private static String detailCode(byte[] body) {
        try {
            JsonNode code = JSON.readTree(body).path("detail").path("code");
            return code.isIntegralNumber() ? Long.toString(code.longValue()) : "-";
        } catch (JacksonException | IllegalArgumentException e) {
            return "-";
        }
    }

    private static AiJobFailure callFailure(ExecutionException e) {
        Throwable cause = e.getCause();
        while ((cause instanceof CompletionException || cause instanceof ExecutionException) && cause.getCause() != null) {
            cause = cause.getCause();
        }
        if (cause instanceof HttpTimeoutException) return timeout();
        if (cause instanceof ResponseTooLargeException) {
            return new AiJobFailure(AiJobErrorCode.INVALID_AI_OUTPUT, "AI 응답이 너무 커요.");
        }
        log.warn("BAZE chat call failed: {}", cause == null ? "unknown" : cause.getClass().getSimpleName());
        return new AiJobFailure(AiJobErrorCode.PROVIDER_UNAVAILABLE, "AI 서비스에 연결하지 못했어요. 잠시 뒤 다시 시도해 주세요.");
    }

    private static AiJobFailure timeout() {
        return new AiJobFailure(AiJobErrorCode.PROVIDER_TIMEOUT, "AI 응답이 늦어 중단했어요. 다시 시도해 주세요.");
    }

    private static AiJobFailure invalid() {
        return new AiJobFailure(AiJobErrorCode.INVALID_AI_OUTPUT, "AI 응답 형식이 맞지 않아요.");
    }

    static final class ResponseTooLargeException extends IOException {
        ResponseTooLargeException() {
            super("response body too large");
        }
    }

    /** Collects the body up to {@code max} bytes; cancels the exchange once it is exceeded. */
    static final class LimitedBody implements HttpResponse.BodySubscriber<byte[]> {
        private final int max;
        private final ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        private final CompletableFuture<byte[]> result = new CompletableFuture<>();
        private Flow.Subscription subscription;

        LimitedBody(int max) {
            this.max = max;
        }

        @Override public CompletionStage<byte[]> getBody() { return result; }

        @Override public void onSubscribe(Flow.Subscription subscription) {
            this.subscription = subscription;
            subscription.request(Long.MAX_VALUE);
        }

        @Override public void onNext(List<ByteBuffer> items) {
            if (result.isDone()) return;
            for (ByteBuffer item : items) {
                if (buffer.size() + item.remaining() > max) {
                    subscription.cancel();
                    result.completeExceptionally(new ResponseTooLargeException());
                    return;
                }
                byte[] chunk = new byte[item.remaining()];
                item.get(chunk);
                buffer.writeBytes(chunk);
            }
        }

        @Override public void onError(Throwable throwable) { result.completeExceptionally(throwable); }

        @Override public void onComplete() { result.complete(buffer.toByteArray()); }
    }
}
