package com.axcoaching.backend.support;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * W2-3-7A-R1-3: a BAZE-compatible Chat Completions stub on 127.0.0.1 only (no external network, no key of a real
 * environment, no billing). Every request is recorded as a {@link Call} (purpose from the strict schema name,
 * caller from the synthetic {@code Authorization} key, the request body) and, while {@link #hold} is on, waits until
 * the test releases it. The answer per purpose reuses the success contents the existing loopback tests verified
 * (W1 {@code ProductDescriptionBazeFlowMysqlTest}, W2 {@code ContentReviewJobsMysqlTest}, onboarding
 * {@code BazeChoiceFlowMysqlTest}); a call can also be answered with an HTTP error status.
 *
 * <p>It counts handlers in progress (request received, answer not yet written) and records whether writing the answer
 * failed because the client connection was gone (a killed JVM). A handler in progress is a loopback request the server
 * side has not finished; it says nothing about what a real provider does after its client disappears.
 */
public final class LoopbackGateway implements AutoCloseable {
    /** Sentence every W2 test body contains exactly once; the review suggestion points at it. */
    public static final String REVIEW_SENTENCE = "작가가  직접 만든 그릇입니다.";
    public static final String REVIEW_REPLACEMENT = "작가가 직접 만든 그릇입니다.";
    public static final String DRAFT_TITLE = "놋 그릇 한 벌";
    public static final String DRAFT_BODY = "손으로 두드린 결이 살아 있는 놋쇠 그릇이에요.";
    public static final long DRAFT_INPUT_TOKENS = 1200;
    public static final long DRAFT_OUTPUT_TOKENS = 480;
    public static final long REVIEW_INPUT_TOKENS = 29;
    public static final long REVIEW_OUTPUT_TOKENS = 31;
    public static final long CHOICE_INPUT_TOKENS = 1200;
    public static final long CHOICE_OUTPUT_TOKENS = 450;

    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** One received request. {@link #release} lets its handler answer (success or the given status). */
    public static final class Call {
        public final int index;
        public final String purpose;
        public final String authorization;
        public final String body;
        public final long receivedNanos = System.nanoTime();
        private final CountDownLatch release = new CountDownLatch(1);
        private volatile int status = 200;
        private volatile boolean answered;
        private volatile boolean clientGone;
        private final CountDownLatch finished = new CountDownLatch(1);

        Call(int index, String purpose, String authorization, String body) {
            this.index = index;
            this.purpose = purpose;
            this.authorization = authorization;
            this.body = body;
        }

        /** Answers with the purpose's success content. */
        public void release() {
            release.countDown();
        }

        /** Answers with an error status instead (no content). */
        public void fail(int httpStatus) {
            status = httpStatus;
            release.countDown();
        }

        public boolean answered() { return answered; }
        public boolean clientGone() { return clientGone; }
        public boolean finished() { return finished.getCount() == 0; }
        public boolean contains(String marker) { return body.contains(marker); }

        public void awaitFinished(long seconds) throws InterruptedException {
            if (!finished.await(seconds, TimeUnit.SECONDS)) throw new AssertionError("loopback call " + index + " not finished");
        }

        @Override public String toString() {
            return "call#" + index + "(" + purpose + ", " + authorization + ")";
        }
    }

    private final HttpServer server;
    private final ExecutorService threads = Executors.newCachedThreadPool(runnable -> {
        Thread thread = new Thread(runnable, "loopback-gateway");
        thread.setDaemon(true);
        return thread;
    });
    private final List<Call> calls = new CopyOnWriteArrayList<>();
    private final AtomicInteger received = new AtomicInteger();
    private final AtomicInteger inProgress = new AtomicInteger();
    private final AtomicInteger maxInProgress = new AtomicInteger();
    private volatile boolean hold = true;
    private volatile int waitSeconds = 60;

    public LoopbackGateway() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(threads);
        server.createContext("/v1/gateway/chat/completions/", this::handle);
        server.start();
    }

    /** Base URL for {@code ai.baze.base-url} ({@code http} is accepted for the loopback address only). */
    public String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/v1/gateway";
    }

    /** While on, every new request waits for {@link Call#release}; off answers new requests at once. */
    public void hold(boolean on) {
        hold = on;
    }

    /** Longest time a held handler waits before giving up without an answer. */
    public void waitSeconds(int seconds) {
        waitSeconds = seconds;
    }

    private void handle(HttpExchange exchange) throws IOException {
        int now = inProgress.incrementAndGet();
        maxInProgress.accumulateAndGet(now, Math::max);
        Call call = null;
        try (exchange) {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            JsonNode request = JSON.readTree(body);
            String purpose = request.at("/response_format/json_schema/name").asString("");
            call = new Call(received.incrementAndGet(), purpose,
                    String.valueOf(exchange.getRequestHeaders().getFirst("Authorization")), body);
            calls.add(call);
            if (hold && !call.release.await(waitSeconds, TimeUnit.SECONDS)) return;
            byte[] out = call.status == 200 ? success(purpose) : ("{\"detail\":{\"code\":" + call.status
                    + ",\"message\":\"loopback\"}}").getBytes(StandardCharsets.UTF_8);
            try {
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(call.status, out.length);
                exchange.getResponseBody().write(out);
                exchange.getResponseBody().flush();
                call.answered = true;
            } catch (IOException gone) {
                call.clientGone = true;
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            inProgress.decrementAndGet();
            if (call != null) call.finished.countDown();
        }
    }

    /** The verified success contents of the three purposes, with reported token counts. */
    static byte[] success(String purpose) {
        String content;
        long input;
        long output;
        switch (purpose) {
            case "product_description" -> {
                content = JSON.writeValueAsString(Map.of("title", DRAFT_TITLE, "body", DRAFT_BODY));
                input = DRAFT_INPUT_TOKENS;
                output = DRAFT_OUTPUT_TOKENS;
            }
            case "content_review" -> {
                content = JSON.writeValueAsString(Map.of("summary", "검토 요약", "missingInformation", "보완 정보",
                        "factsToVerify", "확인할 사실", "suggestions", List.of(Map.of("originalText", REVIEW_SENTENCE,
                                "replacementText", REVIEW_REPLACEMENT, "reason", "공백을 줄여요."))));
                input = REVIEW_INPUT_TOKENS;
                output = REVIEW_OUTPUT_TOKENS;
            }
            case "choice_candidates" -> {
                List<Map<String, Object>> candidates = new ArrayList<>();
                for (String title : List.of("시작한 이야기", "지키는 기준", "만나는 사람")) {
                    candidates.add(Map.of("title", title, "summary", "한 줄 요약", "text", title + " 방향으로 소개하는 문장입니다.",
                            "reason", "", "evidence", ""));
                }
                content = JSON.writeValueAsString(Map.of("candidates", candidates));
                input = CHOICE_INPUT_TOKENS;
                output = CHOICE_OUTPUT_TOKENS;
            }
            default -> throw new IllegalStateException("unknown loopback purpose " + purpose);
        }
        return JSON.writeValueAsString(Map.of("choices", List.of(Map.of("finish_reason", "stop",
                "message", Map.of("role", "assistant", "content", content))),
                "usage", Map.of("prompt_tokens", input, "completion_tokens", output))).getBytes(StandardCharsets.UTF_8);
    }

    public List<Call> calls() { return List.copyOf(calls); }
    public int count() { return calls.size(); }
    public int inProgress() { return inProgress.get(); }
    public int maxInProgress() { return maxInProgress.get(); }
    public void resetMaxInProgress() { maxInProgress.set(inProgress.get()); }

    /** Calls whose handler has not answered yet (held or still writing). */
    public List<Call> open() {
        return calls.stream().filter(call -> !call.finished()).toList();
    }

    public List<Call> matching(Predicate<Call> filter) {
        return calls.stream().filter(filter).toList();
    }

    /** Waits until {@code n} requests were received; fails otherwise. */
    public void awaitCount(int n, long seconds) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds);
        while (calls.size() < n && System.nanoTime() < deadline) TimeUnit.MILLISECONDS.sleep(5);
        if (calls.size() < n) throw new AssertionError("loopback received " + calls.size() + " of " + n + " requests");
    }

    /** Releases every open call (answers success unless a status was set). */
    public void releaseAll() {
        calls.forEach(Call::release);
    }

    @Override public void close() throws InterruptedException {
        hold = false;
        releaseAll();
        server.stop(0);
        threads.shutdownNow();
        if (!threads.awaitTermination(10, TimeUnit.SECONDS)) throw new IllegalStateException("gateway threads still running");
    }
}
