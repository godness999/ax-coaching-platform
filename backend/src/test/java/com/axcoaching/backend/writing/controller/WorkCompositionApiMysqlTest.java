package com.axcoaching.backend.writing.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.axcoaching.backend.ai.service.AiJobExecution;
import com.axcoaching.backend.ai.service.AiProperties;
import com.axcoaching.backend.auth.service.AuthRequestLimits;
import com.axcoaching.backend.onboarding.service.OnboardingInitializer;
import com.axcoaching.backend.support.AuthMockMvc;
import com.axcoaching.backend.support.IsolatedMysqlInitializer;
import com.axcoaching.backend.support.IsolatedRows;
import com.axcoaching.backend.support.TestAccounts;
import com.axcoaching.backend.writing.dto.WorkCompositionGenerationRequest;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * W3-1 제작 3단계 AI 구성 제안 EP-WC-01~03과 공통 D-AI-01·02의 전체 경로(인증 필터 → 컨트롤러 → 서비스 → 격리 MySQL).
 * 작업자는 꺼져 있고 접수한 작업은 실제 {@link AiJobExecution}으로 시험 스레드에서 실행한다. 제공자는 mock과 루프백 BAZE
 * (127.0.0.1의 시험용 HTTP 서버)뿐이며 실제 외부 AI 호출은 없다. 계정 A는 프로필 1, 계정 B는 시험이 만든 프로필 2다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Tag("mysql")
@ContextConfiguration(initializers = IsolatedMysqlInitializer.class)
class WorkCompositionApiMysqlTest {
    private static final String STAMP = "2026-12-07 00:00:00.000000";
    private static final String KEY = "loopback-secret-key-0099";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired MockMvc mvc;
    @Autowired PasswordEncoder encoder;
    @Autowired AuthRequestLimits limits;
    @Autowired JdbcTemplate jdbc;
    @Autowired JsonMapper mapper;
    @Autowired AiJobExecution execution;
    @Autowired AiProperties properties;
    @Autowired OnboardingInitializer initializer;

    private AuthMockMvc a;
    private int keys;

    @BeforeEach void freshRowsAndLogin() throws Exception {
        resetToStartupRows();
        TestAccounts.resetLoginLimits(limits);
        a = AuthMockMvc.login(mvc, TestAccounts.bind(jdbc, encoder, 1L, TestAccounts.loginId("wc-a")), TestAccounts.PASSWORD);
    }

    @AfterEach void resetToStartupRows() {
        properties.setProvider("mock");
        properties.getBaze().setApiKey(null);
        properties.getBaze().setModel(null);
        properties.getBaze().setBaseUrl(AiProperties.Baze.DEFAULT_BASE_URL);
        IsolatedRows.deleteAll(jdbc);
        initializer.afterSingletonsInstantiated();
    }

    // ---- 정상 경로: 접수 → 상태 → 실행 → 조회 → 재생 → 선택 → 출처 변경 → 다시 제안 ---------------------------------

    @Test void acceptRunReadSelectAndRegenerate() throws Exception {
        String work = readyWork(a, product(1, "wc-p-000000000001"), "wc-work-0000000001");
        Map<String, Object> workBefore = workRow(work);

        String key = key();
        MvcResult accepted = generate(a, work, key, "1").andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data.purpose").value("WORK_COMPOSITION"))
                .andExpect(jsonPath("$.data.status").value("PENDING"))
                .andExpect(jsonPath("$.data.replayed").value(false)).andReturn();
        String jobId = data(accepted).get("aiJobId").asString();
        assertThat(accepted.getResponse().getHeader(HttpHeaders.LOCATION)).isEqualTo("/api/ai-jobs/" + jobId);
        Map<String, Object> job = jdbc.queryForMap("SELECT * FROM ai_job WHERE ai_job_id = ?", Long.parseLong(jobId));
        assertThat(job).containsEntry("purpose", "WORK_COMPOSITION").containsEntry("status", "PENDING")
                .containsEntry("provider", "mock").containsEntry("prompt_version", "work-composition-template-v1")
                .containsEntry("request_hash", WorkCompositionGenerationRequest.requestHash(Long.parseLong(work), 1));
        assertThat(((Number) job.get("creator_profile_id")).longValue()).isEqualTo(1L);
        JsonNode snapshot = mapper.readTree((String) job.get("input_snapshot"));
        assertThat(snapshot.get("target").get("workProjectId").asString()).isEqualTo(work);
        assertThat(snapshot.get("sources").get("workProject").get("values").get("context").asString()).isEqualTo("손으로 두드린 결");
        assertThat(snapshot.get("sources").get("workProject").get("values").get("concept").isNull()).isTrue();
        assertThat(workRow(work)).as("접수는 작업을 바꾸지 않는다").isEqualTo(workBefore);
        assertThat(count("work_composition_candidate")).isZero();

        authed(a, get("/api/ai-jobs/" + jobId)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PENDING")).andExpect(jsonPath("$.data.result").doesNotExist());
        authed(a, get(suggestionsPath(work))).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.aiJobId").doesNotExist())
                .andExpect(jsonPath("$.data.candidates.length()").value(0));

        assertThat(execution.run(Long.parseLong(jobId))).isTrue();
        JsonNode done = data(authed(a, get("/api/ai-jobs/" + jobId)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("SUCCEEDED"))
                .andExpect(jsonPath("$.data.simulated").value(true))
                .andExpect(jsonPath("$.data.sourceChanged").value(false))
                .andExpect(jsonPath("$.data.result.type").value("WORK_COMPOSITION")).andReturn());
        assertThat(done.get("result").get("resourceIds").get("workProjectId").asString()).isEqualTo(work);
        assertThat(done.get("result").get("url").asString()).isEqualTo(suggestionsPath(work));

        JsonNode suggestions = data(authed(a, get(suggestionsPath(work))).andExpect(status().isOk()).andReturn());
        assertThat(suggestions.get("aiJobId").asString()).isEqualTo(jobId);
        assertThat(suggestions.get("workVersion").asString()).isEqualTo("1");
        assertThat(suggestions.get("sourceChanged").asBoolean()).isFalse();
        assertThat(suggestions.get("simulated").asBoolean()).isTrue();
        JsonNode candidates = suggestions.get("candidates");
        assertThat(candidates).hasSize(3);
        for (int i = 0; i < 3; i++) {
            assertThat(candidates.get(i).get("candidateNo").asInt()).isEqualTo(i);
            assertThat(candidates.get(i).get("title").asString()).isNotBlank();
            assertThat(candidates.get(i).get("text").asString()).contains("손으로 두드린 결");
            assertThat(candidates.get(i).get("selected").asBoolean()).isFalse();
        }
        assertThat(workRow(work)).as("결과 저장도 작업을 바꾸지 않는다").isEqualTo(workBefore);

        // 같은 키·같은 본문 재전송: 같은 작업(이제 SUCCEEDED), 새 작업·새 후보 없음
        generate(a, work, key, "1").andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data.aiJobId").value(jobId))
                .andExpect(jsonPath("$.data.status").value("SUCCEEDED"))
                .andExpect(jsonPath("$.data.replayed").value(true))
                .andExpect(jsonPath("$.meta.replayed").value(true));
        assertThat(count("ai_job")).isOne();
        assertThat(count("work_composition_candidate")).isEqualTo(3);

        // 선택: concept = 후보 본문, version +1, 다른 값·단계 그대로
        String chosen = candidates.get(1).get("candidateId").asString();
        String chosenText = candidates.get(1).get("text").asString();
        JsonNode selected = data(select(a, work, "1", chosen).andExpect(status().isOk()).andReturn());
        assertThat(selected.get("concept").asString()).isEqualTo(chosenText);
        assertThat(selected.get("version").asString()).isEqualTo("2");
        assertThat(selected.get("step").asInt()).isEqualTo(3);
        assertThat(selected.get("context").asString()).isEqualTo("손으로 두드린 결");
        assertThat(data(authed(a, get("/api/work-projects/" + work)).andReturn()).get("concept").asString()).isEqualTo(chosenText);
        JsonNode reread = data(authed(a, get(suggestionsPath(work))).andReturn());
        assertThat(reread.get("candidates").get(1).get("selected").asBoolean()).isTrue();
        assertThat(reread.get("candidates").get(0).get("selected").asBoolean()).isFalse();
        assertThat(reread.get("sourceChanged").asBoolean()).as("선택(concept 변경)은 출처 변경이 아니다").isFalse();
        // 같은 후보 다시 선택: 무변경 200, version 그대로 / 오래된 version은 409
        select(a, work, "2", chosen).andExpect(status().isOk()).andExpect(jsonPath("$.data.version").value("2"));
        error(select(a, work, "1", chosen), 409, "VERSION_CONFLICT");

        // 작업 배경을 바꾸면 sourceChanged, 다시 제안하면 새 묶음, 이전 후보는 409
        patchWork(a, work, "{\"expectedVersion\":\"2\",\"context\":\"선물하기 좋은 그릇\"}").andExpect(status().isOk());
        assertThat(data(authed(a, get(suggestionsPath(work))).andReturn()).get("sourceChanged").asBoolean()).isTrue();
        shiftJobsBack();
        String second = data(generate(a, work, key(), "3").andExpect(status().isAccepted()).andReturn()).get("aiJobId").asString();
        assertThat(execution.run(Long.parseLong(second))).isTrue();
        JsonNode latest = data(authed(a, get(suggestionsPath(work))).andReturn());
        assertThat(latest.get("aiJobId").asString()).isEqualTo(second);
        assertThat(latest.get("sourceChanged").asBoolean()).isFalse();
        assertThat(latest.get("candidates").get(0).get("text").asString()).contains("선물하기 좋은 그릇");
        assertThat(count("work_composition_candidate")).as("이전 묶음 보존").isEqualTo(6);
        error(select(a, work, "3", chosen), 409, "CANDIDATE_NOT_CURRENT");
        select(a, work, "3", latest.get("candidates").get(2).get("candidateId").asString()).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.version").value("4"));
    }

    // ---- 실패 경로 ----------------------------------------------------------------------------------------------

    @Test void rejectsBadRequestsUnreadyWorkAndLimits() throws Exception {
        String work = readyWork(a, product(1, "wc-p-000000000002"), "wc-work-0000000002");
        error(generate(a, "abc", key(), "1"), 400, "INVALID_REQUEST");
        error(authed(a, post(generationsPath(work)).contentType(MediaType.APPLICATION_JSON).content("{\"expectedVersion\":\"1\"}")),
                400, "INVALID_REQUEST");                                           // Idempotency-Key 없음
        error(generate(a, work, key(), null), 422, "VALIDATION_FAILED");
        error(authed(a, post(generationsPath(work)).header("Idempotency-Key", key()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"expectedVersion\":\"1\",\"modelName\":\"x\"}")), 400, "INVALID_REQUEST");
        error(generate(a, "999999999", key(), "1"), 404, "RESOURCE_NOT_FOUND");
        error(generate(a, work, key(), "0"), 409, "VERSION_CONFLICT");
        error(authed(a, get(suggestionsPath("999999999"))), 404, "RESOURCE_NOT_FOUND");

        // 0~2단계 미완료: 이야기 없음 → 422 WORK_STEP_INCOMPLETE, 상품 없음 → 422 PRODUCT_NOT_READY
        String bare = createWork(a, product(1, "wc-p-000000000003"), "wc-work-0000000003");
        error(generate(a, bare, key(), "0"), 422, "WORK_STEP_INCOMPLETE");
        patchWork(a, bare, "{\"expectedVersion\":\"0\",\"productId\":null}").andExpect(status().isOk());
        error(generate(a, bare, key(), "1"), 422, "PRODUCT_NOT_READY");

        // 같은 키로 다른 요청 → 409
        String reused = key();
        generate(a, work, reused, "1").andExpect(status().isAccepted());
        error(generate(a, bare, reused, "1"), 409, "IDEMPOTENCY_KEY_REUSED");

        // 제공자 미설정 → 503, 대기열 가득 → 503, 속도 제한 → 429
        properties.setProvider("none");
        error(generate(a, work, key(), "1"), 503, "AI_NOT_CONFIGURED");
        properties.setProvider("mock");
        shiftJobsBack();
        for (int i = count("ai_job WHERE status IN ('PENDING','RUNNING')"); i < properties.getMaxUnfinished(); i++) {
            otherJob("PENDING", "UTC_TIMESTAMP(6) - INTERVAL 1 HOUR");
        }
        error(generate(a, work, key(), "1"), 503, "AI_QUEUE_FULL");
        jdbc.update("UPDATE ai_job SET status = 'FAILED', error_code = 'QUEUE_EXPIRED', finished_at = UTC_TIMESTAMP(6) "
                + "WHERE status = 'PENDING'");
        for (int i = 0; i < properties.getRateLimit(); i++) otherJob("FAILED", "UTC_TIMESTAMP(6)");
        generate(a, work, key(), "1").andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.error.code").value("AI_RATE_LIMITED"))
                .andExpect(header().exists(HttpHeaders.RETRY_AFTER));
        assertThat(count("ai_job WHERE purpose = 'WORK_COMPOSITION'")).as("거절된 요청은 작업을 만들지 않는다").isOne();
        assertThat(count("work_composition_candidate")).isZero();
    }

    @Test void selectionRejectsUnknownAndMalformedCandidates() throws Exception {
        String work = readyWork(a, product(1, "wc-p-000000000004"), "wc-work-0000000004");
        String jobId = data(generate(a, work, key(), "1").andReturn()).get("aiJobId").asString();
        execution.run(Long.parseLong(jobId));
        error(select(a, work, "1", "999999999"), 404, "RESOURCE_NOT_FOUND");
        error(authed(a, put(selectionPath(work)).contentType(MediaType.APPLICATION_JSON).content("{\"expectedVersion\":\"1\"}")),
                422, "VALIDATION_FAILED");
        error(authed(a, put(selectionPath(work)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"expectedVersion\":\"1\",\"candidateId\":\"x1\"}")), 400, "INVALID_REQUEST");
        assertThat(workRow(work).get("concept")).isNull();
    }

    // ---- 루프백 BAZE: 성공(토큰 기록)·호출 실패·잘못된 응답 ---------------------------------------------------------

    @Test void bazeLoopbackSuccessProviderFailureAndInvalidOutput() throws Exception {
        String work = readyWork(a, product(1, "wc-p-000000000005"), "wc-work-0000000005");
        AtomicInteger calls = new AtomicInteger();
        List<String> bodies = new java.util.concurrent.CopyOnWriteArrayList<>();
        String[] reply = new String[1];
        int[] code = {200};
        HttpServer gateway = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        gateway.createContext("/v1/gateway/chat/completions/", exchange -> {
            calls.incrementAndGet();
            bodies.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            respond(exchange, code[0], reply[0]);
        });
        gateway.start();
        boolean structured = properties.getBaze().isStructuredOutput();
        try {
            properties.getBaze().setStructuredOutput(true);
            properties.setProvider("baze");
            properties.getBaze().setApiKey(KEY);
            properties.getBaze().setModel("loopback-model");
            properties.getBaze().setBaseUrl("http://127.0.0.1:" + gateway.getAddress().getPort() + "/v1/gateway");

            // 1. 성공: 후보 3개 저장, 보고 토큰 기록, 요청에 작가 자료 포함·concept 미포함
            reply[0] = envelope(Map.of("candidates", List.of(
                    candidate("소재 중심", "소재 → 쓰임 → 관리\n놋쇠의 결을 먼저 보여줍니다.", "사실을 먼저 전하는 방향"),
                    candidate("과정 중심", "작업 과정 → 이야기 → 상품\n두드리는 과정을 먼저 들려줍니다.", ""),
                    candidate("장면 중심", "사용 장면 → 상품 → 선물\n식탁 위 장면을 먼저 보여줍니다.", "쓰임을 보여주는 방향"))));
            String ok = acceptAndRun(work, "1");
            assertThat(jobRow(ok)).containsEntry("status", "SUCCEEDED").containsEntry("provider", "baze")
                    .containsEntry("model_name", "loopback-model").containsEntry("prompt_version", "work-composition-baze-v1");
            assertThat(((Number) jobRow(ok).get("input_tokens")).longValue()).isEqualTo(321L);
            JsonNode s = data(authed(a, get(suggestionsPath(work))).andReturn());
            assertThat(s.get("simulated").asBoolean()).isFalse();
            assertThat(s.get("candidates").get(1).get("title").asString()).isEqualTo("과정 중심");
            assertThat(s.get("candidates").get(1).get("reason").isNull()).as("빈 이유는 null").isTrue();
            assertThat(bodies.getFirst()).contains("손으로 두드린 결").contains("work_composition").doesNotContain(KEY);

            // 2. 호출 실패(HTTP 500) → FAILED PROVIDER_UNAVAILABLE, 후보 없음, 이전 묶음 그대로
            code[0] = 500;
            reply[0] = "{\"detail\":{\"code\":500,\"message\":\"boom\"}}";
            String failed = acceptAndRun(work, "1");
            assertThat(jobRow(failed)).containsEntry("status", "FAILED").containsEntry("error_code", "PROVIDER_UNAVAILABLE");

            // 3. 잘못된 응답(후보 2개, 남는 키) → FAILED INVALID_AI_OUTPUT
            code[0] = 200;
            reply[0] = envelope(Map.of("candidates", List.of(candidate("a", "b", "c"), candidate("d", "e", "f"))));
            String two = acceptAndRun(work, "1");
            assertThat(jobRow(two)).containsEntry("status", "FAILED").containsEntry("error_code", "INVALID_AI_OUTPUT");
            reply[0] = envelope(Map.of("candidates", List.of(candidate("a", "b", "c"), candidate("d", "e", "f"),
                    candidate("g", "h", "i")), "extra", "x"));
            assertThat(jobRow(acceptAndRun(work, "1"))).containsEntry("error_code", "INVALID_AI_OUTPUT");
            // 근거 없는 금지 표현 → INVALID_AI_OUTPUT
            reply[0] = envelope(Map.of("candidates", List.of(candidate("명장의 그릇", "b", "c"), candidate("d", "e", "f"),
                    candidate("g", "h", "i"))));
            assertThat(jobRow(acceptAndRun(work, "1"))).containsEntry("error_code", "INVALID_AI_OUTPUT");

            assertThat(calls.get()).isEqualTo(5);
            assertThat(count("work_composition_candidate")).as("실패한 응답은 저장하지 않는다").isEqualTo(3);
            assertThat(data(authed(a, get(suggestionsPath(work))).andReturn()).get("aiJobId").asString()).isEqualTo(ok);
            authed(a, get("/api/ai-jobs/" + failed)).andExpect(jsonPath("$.data.status").value("FAILED"))
                    .andExpect(jsonPath("$.data.errorCode").value("PROVIDER_UNAVAILABLE"))
                    .andExpect(jsonPath("$.data.result").doesNotExist());
        } finally {
            properties.getBaze().setStructuredOutput(structured);
            gateway.stop(0);
        }
    }

    // ---- 인증·계정 격리 -----------------------------------------------------------------------------------------

    @Test void anonymousAndOtherAccountCannotReachWorkJobsOrCandidates() throws Exception {
        String work = readyWork(a, product(1, "wc-p-000000000006"), "wc-work-0000000006");
        String jobId = data(generate(a, work, key(), "1").andReturn()).get("aiJobId").asString();
        execution.run(Long.parseLong(jobId));
        String candidateA = data(authed(a, get(suggestionsPath(work))).andReturn()).get("candidates").get(0)
                .get("candidateId").asString();

        // 미인증
        mvc.perform(get(suggestionsPath(work))).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("AUTHENTICATION_REQUIRED"));
        assertThat(mvc.perform(post(generationsPath(work)).header("Idempotency-Key", key())
                .contentType(MediaType.APPLICATION_JSON).content("{\"expectedVersion\":\"1\"}")).andReturn()
                .getResponse().getStatus()).isIn(401, 403);
        assertThat(mvc.perform(put(selectionPath(work)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"expectedVersion\":\"1\",\"candidateId\":\"" + candidateA + "\"}")).andReturn()
                .getResponse().getStatus()).isIn(401, 403);

        // 계정 B(프로필 2): A의 작업·작업 상태·후보 모두 없는 자료와 같은 404
        jdbc.update("INSERT INTO creator_profile (creator_profile_id, version, created_at, updated_at) VALUES (2, 0, ?, ?)",
                STAMP, STAMP);
        AuthMockMvc b = AuthMockMvc.login(mvc, TestAccounts.bind(jdbc, encoder, 2L, TestAccounts.loginId("wc-b")),
                TestAccounts.PASSWORD);
        error(authed(b, get(suggestionsPath(work))), 404, "RESOURCE_NOT_FOUND");
        error(generate(b, work, key(), "1"), 404, "RESOURCE_NOT_FOUND");
        error(select(b, work, "1", candidateA), 404, "RESOURCE_NOT_FOUND");
        error(authed(b, get("/api/ai-jobs/" + jobId)), 404, "RESOURCE_NOT_FOUND");
        error(authed(b, post("/api/ai-jobs/" + jobId + "/cancellation")), 404, "RESOURCE_NOT_FOUND");

        // B 자신의 준비된 작업에 A의 후보를 고를 수 없고, B의 접수 스냅샷에는 B의 자료만 들어간다
        String workB = readyWork(b, product(2, "wc-p-000000000007"), "wc-work-0000000007");
        error(select(b, workB, "1", candidateA), 404, "RESOURCE_NOT_FOUND");
        String jobB = data(generate(b, workB, key(), "1").andExpect(status().isAccepted()).andReturn()).get("aiJobId").asString();
        assertThat(jdbc.queryForObject("SELECT creator_profile_id FROM ai_job WHERE ai_job_id = ?", Long.class,
                Long.parseLong(jobB))).isEqualTo(2L);
        JsonNode snapshotB = mapper.readTree(jdbc.queryForObject("SELECT input_snapshot FROM ai_job WHERE ai_job_id = ?",
                String.class, Long.parseLong(jobB)));
        assertThat(snapshotB.get("sources").get("creatorProfile").get("id").asString()).isEqualTo("2");
        assertThat(snapshotB.get("sources").get("product").get("id").asString())
                .isEqualTo(data(authed(b, get("/api/work-projects/" + workB)).andReturn()).get("productId").asString());
        // A는 B의 작업 상태·후보를 볼 수 없다
        error(authed(a, get("/api/ai-jobs/" + jobB)), 404, "RESOURCE_NOT_FOUND");
        error(authed(a, get(suggestionsPath(workB))), 404, "RESOURCE_NOT_FOUND");
        assertThat(workRow(work).get("concept")).as("A의 작업은 그대로").isNull();
    }

    // ---- helpers ----------------------------------------------------------------------------------------------

    private String acceptAndRun(String work, String version) throws Exception {
        shiftJobsBack();
        String id = data(generate(a, work, key(), version).andExpect(status().isAccepted()).andReturn()).get("aiJobId").asString();
        assertThat(execution.run(Long.parseLong(id))).isTrue();
        return id;
    }

    private static Map<String, Object> candidate(String title, String text, String reason) {
        return Map.of("title", title, "text", text, "reason", reason);
    }

    private static String envelope(Object content) {
        var message = new java.util.LinkedHashMap<String, Object>();
        message.put("role", "assistant");
        message.put("content", JSON.writeValueAsString(content));
        message.put("refusal", null);
        return JSON.writeValueAsString(Map.of(
                "choices", List.of(Map.of("finish_reason", "stop", "message", message)),
                "usage", Map.of("prompt_tokens", 321, "completion_tokens", 123)));
    }

    private static void respond(HttpExchange exchange, int code, String body) throws IOException {
        byte[] out = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(code, out.length);
        exchange.getResponseBody().write(out);
        exchange.close();
    }

    private ResultActions authed(AuthMockMvc session, RequestBuilder request) throws Exception {
        return mvc.perform(session.on(request));
    }

    private ResultActions generate(AuthMockMvc session, String work, String key, String version) throws Exception {
        String body = version == null ? "{}" : "{\"expectedVersion\":\"" + version + "\"}";
        return authed(session, post(generationsPath(work)).header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions select(AuthMockMvc session, String work, String version, String candidate) throws Exception {
        return authed(session, put(selectionPath(work)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"expectedVersion\":\"" + version + "\",\"candidateId\":\"" + candidate + "\"}"));
    }

    private ResultActions patchWork(AuthMockMvc session, String id, String body) throws Exception {
        return authed(session, patch("/api/work-projects/" + id).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    /** D-WK-02로 만든 DETAIL_PAGE 작업(version 0). */
    private String createWork(AuthMockMvc session, long product, String key) throws Exception {
        return data(authed(session, post("/api/work-projects").header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"workType\":\"DETAIL_PAGE\",\"productId\":\"" + product + "\",\"title\":\"유기 그릇 상세페이지\"}"))
                .andExpect(status().isCreated()).andReturn()).get("workProjectId").asString();
    }

    /** 0~2단계를 마치고 3단계에 저장한 작업(version 1, concept 없음). */
    private String readyWork(AuthMockMvc session, long product, String key) throws Exception {
        String id = createWork(session, product, key);
        patchWork(session, id, "{\"expectedVersion\":\"0\",\"context\":\"손으로 두드린 결\",\"step\":3}").andExpect(status().isOk());
        return id;
    }

    private long product(long profile, String key) {
        jdbc.update("INSERT INTO product (creator_profile_id, name, material, price, creation_idempotency_key, "
                + "creation_request_hash, created_at, updated_at) VALUES (?, '유기 그릇', '놋쇠', 120000, ?, REPEAT('a', 64), ?, ?)",
                profile, key, STAMP, STAMP);
        return jdbc.queryForObject("SELECT product_id FROM product WHERE creation_idempotency_key = ?", Long.class, key);
    }

    private void otherJob(String status, String createdAt) {
        String finished = status.equals("PENDING") ? "NULL" : "UTC_TIMESTAMP(6)";
        String error = status.equals("FAILED") ? "'QUEUE_EXPIRED'" : "NULL";
        jdbc.update("INSERT INTO ai_job (creator_profile_id, purpose, idempotency_key, request_hash, input_snapshot, "
                + "prompt_version, provider, model_name, status, error_code, finished_at, created_at, updated_at) "
                + "VALUES (1, 'ONBOARDING_DIRECTION', ?, REPEAT('d', 64), '{}', 'depth-template-v1', 'mock', "
                + "'depth-template-v1', ?, " + error + ", " + finished + ", " + createdAt + ", " + createdAt + ")", key(), status);
    }

    /** 60초 속도 창을 다음 접수에 비워 둔다(created_at만 옮긴다). */
    private void shiftJobsBack() {
        jdbc.update("UPDATE ai_job SET created_at = created_at - INTERVAL 1 HOUR");
    }

    private Map<String, Object> workRow(String id) {
        return jdbc.queryForMap("SELECT title, product_id, context, concept, step, version, updated_at FROM work_project "
                + "WHERE work_project_id = ?", Long.parseLong(id));
    }

    private Map<String, Object> jobRow(String id) {
        return jdbc.queryForMap("SELECT status, error_code, provider, model_name, prompt_version, input_tokens "
                + "FROM ai_job WHERE ai_job_id = ?", Long.parseLong(id));
    }

    private int count(String fromWhere) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + fromWhere, Integer.class);
    }

    private String key() {
        return "wc-key-" + System.nanoTime() + "-" + (++keys);
    }

    private static String generationsPath(String work) { return "/api/work-projects/" + work + "/composition-generations"; }

    private static String suggestionsPath(String work) { return "/api/work-projects/" + work + "/composition-suggestions"; }

    private static String selectionPath(String work) { return "/api/work-projects/" + work + "/composition-selection"; }

    private JsonNode data(MvcResult result) throws Exception {
        return mapper.readTree(result.getResponse().getContentAsString()).get("data");
    }

    private static ResultActions error(ResultActions actions, int status, String code) throws Exception {
        return actions.andExpect(status().is(status)).andExpect(jsonPath("$.error.code").value(code))
                .andExpect(jsonPath("$.data").doesNotExist());
    }
}
