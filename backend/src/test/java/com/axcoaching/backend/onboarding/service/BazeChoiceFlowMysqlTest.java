package com.axcoaching.backend.onboarding.service;

import com.axcoaching.backend.ai.service.AiJobExecution;
import com.axcoaching.backend.ai.service.AiJobService;
import com.axcoaching.backend.ai.service.AiProperties;
import com.axcoaching.backend.onboarding.dto.CandidateEditCommand;
import com.axcoaching.backend.onboarding.dto.ChoiceGenerationCommand;
import com.axcoaching.backend.onboarding.dto.ChoiceGenerationRequest;
import com.axcoaching.backend.onboarding.dto.SelectionCommand;
import com.axcoaching.backend.onboarding.entity.ChoiceItemKey;
import com.axcoaching.backend.support.IsolatedMysqlInitializer;
import com.axcoaching.backend.support.IsolatedRows;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.*;

/**
 * Isolated MySQL + the real BAZE client against a loopback gateway stub (127.0.0.1, no external network, no
 * billing). The shared {@link AiProperties} bean is switched to {@code baze} for each test and restored to
 * mock afterwards. Covers acceptance fixing provider/model, success with token counts, and failures that keep
 * the stored bundle, selection and edit.
 */
@SpringBootTest
@Tag("mysql")
@ContextConfiguration(initializers = IsolatedMysqlInitializer.class)
class BazeChoiceFlowMysqlTest {
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired ChoiceGenerationService generation;
    @Autowired ChoiceItemService choices;
    @Autowired AiJobService aiJobs;
    @Autowired AiJobExecution execution;
    @Autowired OnboardingInitializer initializer;
    @Autowired AiProperties properties;
    @Autowired JdbcTemplate jdbc;

    private HttpServer gateway;
    private final List<String> requests = new CopyOnWriteArrayList<>();
    private volatile int status = 200;
    private volatile String content = BazeChoiceOutputTest.directionAnswer();

    @BeforeEach void setUp() throws IOException {
        gateway = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        gateway.createContext("/v1/gateway/chat/completions/", exchange -> {
            requests.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            String body = status == 200
                    ? JSON.writeValueAsString(Map.of("choices", List.of(Map.of("finish_reason", "stop",
                    "message", Map.of("role", "assistant", "content", content))),
                    "usage", Map.of("prompt_tokens", 1200, "completion_tokens", 450)))
                    : "{\"detail\":{\"code\":" + status + ",\"message\":\"x\"}}";
            byte[] out = body.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, out.length);
            exchange.getResponseBody().write(out);
            exchange.close();
        });
        gateway.start();

        IsolatedRows.deleteAll(jdbc);
        initializer.afterSingletonsInstantiated();
        jdbc.update("UPDATE creator_profile SET creator_name = '작가', work_field = '도자', workshop_name = '새벽공방' "
                + "WHERE creator_profile_id = 1");
        jdbc.update("UPDATE story_answer SET answer_text = ?, version = version + 1 WHERE question_key = 'ORIGIN'",
                "처음 배운 날의 기억이에요");
        jdbc.update("UPDATE story_answer SET answer_text = ?, version = version + 1 WHERE question_key = 'PRINCIPLE'",
                "좋은 재료만 고릅니다");
        useBaze("test-model-a");
    }

    @AfterEach void restore() {
        properties.setProvider("mock");
        properties.getBaze().setApiKey(null);
        properties.getBaze().setModel(null);
        properties.getBaze().setBaseUrl(AiProperties.Baze.DEFAULT_BASE_URL);
        gateway.stop(0);
        IsolatedRows.deleteAll(jdbc);
        initializer.afterSingletonsInstantiated();
    }

    private void useBaze(String model) {
        properties.setProvider("baze");
        properties.getBaze().setApiKey("loopback-test-key");
        properties.getBaze().setModel(model);
        properties.getBaze().setBaseUrl("http://127.0.0.1:" + gateway.getAddress().getPort() + "/v1/gateway");
    }

    private long version() {
        return jdbc.queryForObject("SELECT version FROM choice_item WHERE item_key = 'DIRECTION'", Long.class);
    }

    private long generate(String idempotencyKey) {
        long v = version();
        long id = Long.parseLong(generation.accept(1L, new ChoiceGenerationCommand(ChoiceItemKey.DIRECTION, v, idempotencyKey,
                ChoiceGenerationRequest.requestHash(ChoiceItemKey.DIRECTION, v))).aiJobId());
        assertThat(execution.run(id)).isTrue();
        return id;
    }

    private Map<String, Object> job(long id) {
        return jdbc.queryForMap("SELECT status, error_code, provider, model_name, prompt_version, input_tokens, output_tokens "
                + "FROM ai_job WHERE ai_job_id = ?", id);
    }

    private List<Long> currentCandidates() {
        return jdbc.queryForList("SELECT c.choice_candidate_id FROM choice_candidate c JOIN choice_item i "
                + "ON i.choice_item_id = c.choice_item_id AND c.generation_no = i.current_generation_no "
                + "WHERE i.item_key = 'DIRECTION' ORDER BY c.candidate_no", Long.class);
    }

    @Test void bazeJobKeepsItsAcceptedModelAndStoresCandidatesWithTokens() {
        long v = version();
        long id = Long.parseLong(generation.accept(1L, new ChoiceGenerationCommand(ChoiceItemKey.DIRECTION, v,
                "baze-flow-key-000001", ChoiceGenerationRequest.requestHash(ChoiceItemKey.DIRECTION, v))).aiJobId());
        useBaze("test-model-b");   // settings change while the job waits

        assertThat(execution.run(id)).isTrue();

        assertThat(job(id)).containsEntry("status", "SUCCEEDED").containsEntry("provider", "baze")
                .containsEntry("model_name", "test-model-a").containsEntry("prompt_version", BazeChoicePrompts.PROMPT_VERSION)
                .containsEntry("input_tokens", 1200L).containsEntry("output_tokens", 450L);
        assertThat(requests).singleElement().satisfies(body ->
                assertThat(JSON.readTree(body).path("model").asString()).isEqualTo("test-model-a"));
        assertThat(currentCandidates()).hasSize(3);
        var status = aiJobs.get(1L, id);
        assertThat(status.simulated()).isFalse();
        assertThat(status.modelName()).isEqualTo("test-model-a");
    }

    @Test void failuresKeepTheBundleSelectionAndEdit() {
        properties.setProvider("mock");
        generate("baze-flow-mock-00001");
        List<Long> bundle = currentCandidates();
        choices.select(1L, new SelectionCommand(ChoiceItemKey.DIRECTION, version(), bundle.get(1)));
        choices.edit(1L, new CandidateEditCommand(ChoiceItemKey.DIRECTION, bundle.get(1), version(), "작가가 고친 문장"));
        long versionBefore = version();
        useBaze("test-model-a");

        content = BazeChoiceOutputTest.answer(List.of(BazeChoiceOutputTest.candidate("가", "", null),
                BazeChoiceOutputTest.candidate("나", "", null)));
        long invalid = generate("baze-flow-invalid-01");
        status = 429;
        long limited = generate("baze-flow-limited-01");

        assertThat(job(invalid)).containsEntry("status", "FAILED").containsEntry("error_code", "INVALID_AI_OUTPUT");
        assertThat(job(invalid).get("input_tokens")).isNull();
        assertThat(job(limited)).containsEntry("status", "FAILED").containsEntry("error_code", "PROVIDER_RATE_LIMITED");
        assertThat(requests).as("one call per job, no retry").hasSize(2);
        assertThat(currentCandidates()).isEqualTo(bundle);
        assertThat(jdbc.queryForObject("SELECT selected_candidate_id FROM choice_item WHERE item_key = 'DIRECTION'",
                Long.class)).isEqualTo(bundle.get(1));
        assertThat(jdbc.queryForObject("SELECT edited_text FROM choice_candidate WHERE choice_candidate_id = ?",
                String.class, bundle.get(1))).isEqualTo("작가가 고친 문장");
        assertThat(jdbc.queryForObject("SELECT pending_ai_job_id FROM choice_item WHERE item_key = 'DIRECTION'",
                Long.class)).isNull();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM choice_candidate", Integer.class)).as("nothing stored").isEqualTo(3);
        assertThat(version()).as("accept + release per failed job").isEqualTo(versionBefore + 4);
    }
}
