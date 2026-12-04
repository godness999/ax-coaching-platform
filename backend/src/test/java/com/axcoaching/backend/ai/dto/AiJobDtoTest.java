package com.axcoaching.backend.ai.dto;

import com.axcoaching.backend.ai.entity.AiJob;
import com.axcoaching.backend.ai.entity.AiJobErrorCode;
import com.axcoaching.backend.ai.entity.AiJobPurpose;
import com.axcoaching.backend.ai.entity.AiJobStatus;
import com.axcoaching.backend.global.json.ApiJsonConfiguration;
import java.time.Instant;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.*;

/** AiJobAccepted / AiJob response serialization (API 4.4, 7.1). No Spring context or database. */
class AiJobDtoTest {
    private static final Instant T0 = Instant.parse("2026-11-23T06:00:00.123456789Z");
    private final JsonMapper mapper;

    AiJobDtoTest() {
        var builder = JsonMapper.builder();
        new ApiJsonConfiguration().strictApiJson().customize(builder);
        mapper = builder.build();
    }

    private static AiJob job(String provider) {
        AiJob job = AiJob.accept(1L, AiJobPurpose.DESIGN_ITEM, null, "019a52d0-0000-7000-8000-000000000101",
                "a".repeat(64), "{\"secret\":\"snapshot\"}", 1, "depth-template-v1", provider, "depth-template-v1", T0);
        ReflectionTestUtils.setField(job, "aiJobId", Long.MAX_VALUE);
        ReflectionTestUtils.setField(job, "version", 0L);
        return job;
    }

    private JsonNode json(Object value) {
        return mapper.readTree(mapper.writeValueAsString(value));
    }

    private static Set<String> names(JsonNode node) {
        Set<String> names = new HashSet<>();
        node.propertyNames().forEach(names::add);
        return names;
    }

    @Test void acceptedResponseHasPollingAndReplayFlag() {
        AiJob job = job(AiJob.MOCK_PROVIDER);
        var node = json(AiJobAcceptedResponse.from(job, false));
        assertThat(names(node)).containsExactlyInAnyOrder("aiJobId", "purpose", "status", "statusUrl", "pollAfterMs", "replayed");
        assertThat(node.get("aiJobId").asString()).isEqualTo("9223372036854775807");
        assertThat(node.get("purpose").asString()).isEqualTo("DESIGN_ITEM");
        assertThat(node.get("status").asString()).isEqualTo("PENDING");
        assertThat(node.get("statusUrl").asString()).isEqualTo("/api/ai-jobs/9223372036854775807");
        assertThat(node.get("pollAfterMs").asInt()).isEqualTo(2000);
        assertThat(node.get("replayed").asBoolean()).isFalse();

        job.requestCancellation(T0.plusSeconds(1));
        var replay = json(AiJobAcceptedResponse.from(job, true));
        assertThat(replay.get("status").asString()).as("replay returns the current state").isEqualTo("CANCELLED");
        assertThat(replay.get("pollAfterMs").asInt()).isZero();
        assertThat(replay.get("replayed").asBoolean()).isTrue();
    }

    @Test void pendingJobExposesEveryFieldButNoSnapshotKeyOrHash() {
        var node = json(AiJobResponse.from(job(AiJob.MOCK_PROVIDER), null, false));
        assertThat(names(node)).containsExactlyInAnyOrder("aiJobId", "productId", "purpose", "status", "simulated",
                "modelName", "errorCode", "errorMessage", "cancelRequestedAt", "startedAt", "finishedAt", "inputTokens",
                "outputTokens", "result", "pollAfterMs", "sourceChanged", "version", "createdAt", "updatedAt");
        assertThat(mapper.writeValueAsString(AiJobResponse.from(job(AiJob.MOCK_PROVIDER), null, false)))
                .doesNotContain("snapshot", "019a52d0", "aaaaaaaa", "depth-template-v1\",\"provider");
        assertThat(node.get("simulated").asBoolean()).isTrue();
        assertThat(node.get("productId").isNull()).isTrue();
        assertThat(node.get("result").isNull()).isTrue();
        assertThat(node.get("inputTokens").isNull()).isTrue();
        assertThat(node.get("errorCode").isNull()).isTrue();
        assertThat(node.get("pollAfterMs").asInt()).isEqualTo(2000);
        assertThat(node.get("version").asString()).isEqualTo("0");
        assertThat(node.get("createdAt").asString()).isEqualTo("2026-11-23T06:00:00.123456Z");
        assertThat(json(AiJobResponse.from(job("other-provider"), null, true)).get("simulated").asBoolean()).isFalse();
        assertThat(json(AiJobResponse.from(job("other-provider"), null, true)).get("sourceChanged").asBoolean()).isTrue();
    }

    @Test void succeededJobCarriesTheCandidateResultAndTokens() {
        AiJob job = job(AiJob.MOCK_PROVIDER);
        job.start(T0.plusSeconds(1));
        job.succeed(T0.plusSeconds(2), 0L, 12L);
        var node = json(AiJobResponse.from(job, AiJobResultResponse.choiceCandidates(12L, 2), false));
        assertThat(node.get("status").asString()).isEqualTo("SUCCEEDED");
        assertThat(node.get("pollAfterMs").asInt()).isZero();
        assertThat(node.get("result").get("type").asString()).isEqualTo("CHOICE_CANDIDATES");
        assertThat(node.get("result").get("resourceIds").get("choiceItemId").asString()).isEqualTo("12");
        assertThat(node.get("result").get("resourceIds").get("generationNo").isInt()).isTrue();
        assertThat(node.get("result").get("resourceIds").get("generationNo").asInt()).isEqualTo(2);
        assertThat(node.get("result").get("url").asString()).isEqualTo("/api/onboarding");
        assertThat(node.get("inputTokens").isNumber()).isTrue();
        assertThat(node.get("outputTokens").asLong()).isEqualTo(12L);
        assertThat(node.get("finishedAt").asString()).as("truncated to microseconds")
                .isEqualTo("2026-11-23T06:00:02.123456Z");
    }

    @Test void failedAndCancelledJobs() {
        AiJob failed = job(AiJob.MOCK_PROVIDER);
        failed.start(T0);
        failed.finishWithoutResult(AiJobErrorCode.SOURCE_CHANGED, "입력이 바뀌어 결과를 적용하지 않았어요.", T0);
        var f = json(AiJobResponse.from(failed, null, true));
        assertThat(f.get("status").asString()).isEqualTo("FAILED");
        assertThat(f.get("errorCode").asString()).isEqualTo("SOURCE_CHANGED");
        assertThat(f.get("errorMessage").asString()).isEqualTo("입력이 바뀌어 결과를 적용하지 않았어요.");

        AiJob cancelled = job(AiJob.MOCK_PROVIDER);
        cancelled.requestCancellation(T0);
        var c = json(AiJobResponse.from(cancelled, null, false));
        assertThat(c.get("status").asString()).isEqualTo("CANCELLED");
        assertThat(c.get("errorCode").isNull()).as("cancellation is not an error").isTrue();
        assertThat(c.get("cancelRequestedAt").asString()).isEqualTo("2026-11-23T06:00:00.123456Z");
    }

    @Test void resultMustMatchTheStatus() {
        AiJob pending = job(AiJob.MOCK_PROVIDER);
        assertThatIllegalArgumentException().isThrownBy(() ->
                AiJobResponse.from(pending, AiJobResultResponse.choiceCandidates(1L, 1), false));
        AiJob succeeded = job(AiJob.MOCK_PROVIDER);
        succeeded.start(T0);
        succeeded.succeed(T0, null, null);
        assertThatIllegalArgumentException().isThrownBy(() -> AiJobResponse.from(succeeded, null, false));
        assertThatIllegalArgumentException().isThrownBy(() -> AiJobResultResponse.choiceCandidates(1L, 0));
        assertThat(AiJobPolling.pollAfterMs(AiJobStatus.RUNNING)).isEqualTo(2000);
        assertThat(AiJobPolling.pollAfterMs(AiJobStatus.FAILED)).isZero();
    }
}
