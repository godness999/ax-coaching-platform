package com.axcoaching.backend.profile.service;

import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.global.json.PatchValue;
import com.axcoaching.backend.onboarding.service.OnboardingInitializer;
import com.axcoaching.backend.profile.dto.CreatorProfileResponse;
import com.axcoaching.backend.profile.dto.ProfilePatchCommand;
import com.axcoaching.backend.profile.dto.ProfilePatchRequest;
import com.axcoaching.backend.support.IsolatedMysqlInitializer;
import com.axcoaching.backend.support.IsolatedRows;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.*;

/**
 * Service against the isolated {@code ax_coaching_isolated_test} schema (run with {@code integrationTest}).
 * Each test resets rows by DELETE + the real startup initializer ({@link OnboardingInitializer}: profile, then the
 * onboarding root that D-PF-02 locks first, API 8.9); allowed only in the dedicated test schema (see
 * CreatorProfileRepositoryMysqlTest). Lock order and races with onboarding writes: ProfileOnboardingLockMysqlTest.
 */
@SpringBootTest
@Tag("mysql")
@ContextConfiguration(initializers = IsolatedMysqlInitializer.class)
class CreatorProfileServiceMysqlTest {
    @Autowired CreatorProfileService service;
    @Autowired OnboardingInitializer initializer;
    @Autowired JdbcTemplate jdbc;
    @Autowired JsonMapper mapper;

    @BeforeEach void reset() {
        IsolatedRows.deleteAll(jdbc);
        initializer.afterSingletonsInstantiated();
    }

    private ProfilePatchCommand command(String json) {
        return mapper.readValue(json, ProfilePatchRequest.class).toCommand();
    }

    private ApiException apiError(Runnable call) {
        var thrown = catchThrowable(call::run);
        assertThat(thrown).isInstanceOf(ApiException.class);
        return (ApiException) thrown;
    }

    @Test void startupInitializedRowAndRerunPreservesInput() {
        var saved = service.update(1L, command("""
                {"expectedVersion":"0","creatorName":"유기","activityYears":30,"regionCode":"C"}"""));
        service.ensureInitialRow();
        service.ensureInitialRow();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM creator_profile", Integer.class)).isEqualTo(1);
        assertThat(service.get(1L)).isEqualTo(saved);
    }

    @Test void missingRowIs503ForReadAndWriteAndNothingIsCreated() {
        IsolatedRows.deleteAll(jdbc);
        assertThat(apiError(() -> service.get(1L)).code()).isEqualTo(ErrorCode.INITIALIZATION_REQUIRED);
        assertThat(apiError(() -> service.update(1L, command("{\"expectedVersion\":\"0\",\"creatorName\":\"유기\"}")))
                .code()).isEqualTo(ErrorCode.INITIALIZATION_REQUIRED);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM creator_profile", Integer.class)).isZero();
    }

    @Test void missingOnboardingRootIs503AndTheProfileIsNotWritten() {
        var saved = service.update(1L, command("{\"expectedVersion\":\"0\",\"creatorName\":\"유기\"}"));
        IsolatedRows.deleteOnboarding(jdbc);
        var error = apiError(() -> service.update(1L, command(
                "{\"expectedVersion\":\"1\",\"creatorName\":\"바뀌면 안 됨\",\"activityYears\":20}")));
        assertThat(error.code()).isEqualTo(ErrorCode.INITIALIZATION_REQUIRED);
        assertThat(service.get(1L)).as("no partial save; D-PF-01 still reads the profile").isEqualTo(saved);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM onboarding_progress", Integer.class))
                .as("the write never creates the root").isZero();

        initializer.afterSingletonsInstantiated();
        assertThat(service.update(1L, command("{\"expectedVersion\":\"1\",\"creatorName\":\"고친 이름\"}")).version())
                .isEqualTo("2");
    }

    @Test void temporarySaveThenReadBackMatchesExactly() {
        var saved = service.update(1L, command("""
                {"expectedVersion":"0","creatorName":null,"workField":"  칠보 공예 ","representativeWorks":"팔찌\\n반지",
                 "productionMethod":"   ","workshopName":"유기공방","activityYears":12,"region":"경기도 안성시",
                 "regionCode":"C","referenceLink":"@yugi","careerDescription":"😀 경력","introduction":"\\u00a0"}"""));
        assertThat(saved.version()).isEqualTo("1");
        assertThat(saved.creatorName()).isNull();
        assertThat(saved.workField()).isEqualTo("  칠보 공예 ");
        assertThat(saved.productionMethod()).isNull();
        assertThat(saved.introduction()).isNull();
        assertThat(service.get(1L)).as("committed values, version and microsecond timestamps").isEqualTo(saved);

        var partial = service.update(1L, command("{\"expectedVersion\":\"1\",\"workshopName\":null,\"activityYears\":13}"));
        assertThat(partial.version()).isEqualTo("2");
        assertThat(partial.workshopName()).isNull();
        assertThat(partial.region()).as("omitted field kept").isEqualTo("경기도 안성시");
        assertThat(service.get(1L)).isEqualTo(partial);
    }

    @Test void noOpKeepsVersionAndUpdatedAt() {
        var saved = service.update(1L, command("{\"expectedVersion\":\"0\",\"creatorName\":\"유기\"}"));
        var again = service.update(1L, command("{\"expectedVersion\":\"1\",\"creatorName\":\"유기\",\"workField\":\" \"}"));
        assertThat(again).isEqualTo(saved);
        assertThat(service.get(1L)).isEqualTo(saved);
    }

    @Test void resentRequestAfterSuccessIs409AndDoesNotApplyTwice() {
        var request = "{\"expectedVersion\":\"0\",\"creatorName\":\"유기\"}";
        var saved = service.update(1L, command(request));
        var error = apiError(() -> service.update(1L, command(request)));
        assertThat(error.code()).isEqualTo(ErrorCode.VERSION_CONFLICT);
        assertThat(error.details()).containsEntry("currentVersion", "1");
        assertThat(service.get(1L)).isEqualTo(saved);
    }

    @Test void concurrentSameVersionWritesOneWinsOneGets409() throws Exception {
        var start = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(2);
        try {
            List<Future<CreatorProfileResponse>> results = new ArrayList<>();
            for (String name : new String[]{"첫째 탭", "둘째 탭"}) {
                Callable<CreatorProfileResponse> write = () -> {
                    start.await(10, TimeUnit.SECONDS);
                    return service.update(1L, command("{\"expectedVersion\":\"0\",\"creatorName\":\"" + name + "\"}"));
                };
                results.add(pool.submit(write));
            }
            start.countDown();
            int ok = 0;
            int conflicts = 0;
            CreatorProfileResponse winner = null;
            for (var result : results) {
                try {
                    winner = result.get(20, TimeUnit.SECONDS);
                    ok++;
                } catch (java.util.concurrent.ExecutionException e) {
                    assertThat(e.getCause()).isInstanceOf(ApiException.class);
                    assertThat(((ApiException) e.getCause()).code()).isEqualTo(ErrorCode.VERSION_CONFLICT);
                    assertThat(((ApiException) e.getCause()).details()).containsEntry("currentVersion", "1");
                    conflicts++;
                }
            }
            assertThat(ok).isEqualTo(1);
            assertThat(conflicts).isEqualTo(1);
            assertThat(service.get(1L)).isEqualTo(winner);
            assertThat(service.get(1L).version()).isEqualTo("1");
        } finally {
            pool.shutdownNow();
        }
    }

    @Test void databaseFailureRollsBackAndPreservesStoredValues() {
        var saved = service.update(1L, command("{\"expectedVersion\":\"0\",\"creatorName\":\"유기\"}"));
        // Bypasses DTO validation on purpose: the DB CHECK (activity_years 1~99) is the last guard.
        PatchValue<String> keep = PatchValue.absent();
        var invalid = new ProfilePatchCommand(1, PatchValue.supplied("바뀌면 안 됨"), keep, keep, keep, keep,
                PatchValue.supplied(0), keep, keep, keep, keep, keep);
        assertThatThrownBy(() -> service.update(1L, invalid)).isInstanceOf(DataIntegrityViolationException.class);
        assertThat(service.get(1L)).isEqualTo(saved);
    }
}
