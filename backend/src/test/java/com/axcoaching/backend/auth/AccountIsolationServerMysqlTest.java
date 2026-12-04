package com.axcoaching.backend.auth;

import static org.assertj.core.api.Assertions.assertThat;

import com.axcoaching.backend.ai.service.AiJobExecution;
import com.axcoaching.backend.auth.service.AuthRequestLimits;
import com.axcoaching.backend.support.AuthHttpSession;
import com.axcoaching.backend.support.IsolatedMysqlInitializer;
import com.axcoaching.backend.support.ReviewMysqlTestSupport;
import com.axcoaching.backend.support.TestAccounts;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * AUTH-2-2: 실제 가입 API로 만든 두 계정 A·B의 업무 자료가 완전히 분리되는지 실제 서버(127.0.0.1, 세션·CSRF)와 V12 격리
 * MySQL에서 확인한다. 프로필 1에 붙인 시험 계정을 쓰지 않는다. 범위: 가입·로그인·로그아웃·요청 제한, 프로필·문답·후보·
 * 정리 확인·결과물, 상품·사진 파일, 제작 작업·상품 소개글·버전, AI 작업, 경로 ID 형식 오류, 남의 잠긴 행을 기다리지 않는 차단.
 * 제공자는 mock이고 작업은 시험 스레드의 운영 {@link AiJobExecution}이 실행한다(외부 호출 없음). 사진 파일은 저장소 밖 임시
 * 디렉터리에 쓰고 시험 뒤 지운다.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "server.address=127.0.0.1")
@Tag("mysql")
@ContextConfiguration(initializers = IsolatedMysqlInitializer.class)
class AccountIsolationServerMysqlTest extends ReviewMysqlTestSupport {
    private static final String PASSWORD = "isolation-test-password";
    private static final long NO_WAIT_SECONDS = 5;
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Path IMAGE_ROOT = createImageRoot();

    @LocalServerPort int port;
    @Autowired AuthRequestLimits limits;
    @Autowired AiJobExecution execution;
    @Autowired PlatformTransactionManager transactionManager;

    private Account a;
    private Account b;
    private ExecutorService pool;

    record Account(String loginId, long profileId, AuthHttpSession session) {}

    @DynamicPropertySource
    static void imageRoot(DynamicPropertyRegistry registry) {
        registry.add("product.images.storage-root", IMAGE_ROOT::toString);
    }

    private static Path createImageRoot() {
        try {
            return Files.createTempDirectory("auth22-images-").toRealPath();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @AfterAll static void removeImageRoot() throws Exception {
        try (var files = Files.walk(IMAGE_ROOT)) {
            files.sorted((x, y) -> y.getNameCount() - x.getNameCount()).forEach(path -> path.toFile().delete());
        }
    }

    @BeforeEach void signUpTwoAccounts() throws Exception {
        pool = Executors.newFixedThreadPool(8);
        TestAccounts.resetLoginLimits(limits);   // 시험 사이 상태 격리(요청 제한 시험 도중에는 하지 않는다)
        a = signUpAndLogin("iso-a");
        b = signUpAndLogin("iso-b");
        assertThat(a.profileId()).isNotEqualTo(b.profileId()).isNotEqualTo(1L);
        assertThat(b.profileId()).isNotEqualTo(1L);
    }

    @AfterEach void stopPool() throws InterruptedException {
        pool.shutdownNow();
        assertThat(pool.awaitTermination(30, TimeUnit.SECONDS)).isTrue();
    }

    // ==== 가입·로그인·로그아웃 ===========================================================================================

    @Test void signupLoginAndLogoutKeepAccountsSeparateAndSecretsHidden() throws Exception {
        // 가입 결과: Argon2id 해시만 저장, 계정 ↔ 새 프로필, 문답 기본 행
        for (Account account : List.of(a, b)) {
            Map<String, Object> row = jdbc.queryForMap("SELECT password_hash, creator_profile_id FROM user_account WHERE login_id = ?",
                    account.loginId());
            assertThat((String) row.get("password_hash")).startsWith("$argon2id$").doesNotContain(PASSWORD);
            assertThat(((Number) row.get("creator_profile_id")).longValue()).isEqualTo(account.profileId());
            for (String[] table : List.of(new String[] {"onboarding_progress", "1"}, new String[] {"story_answer", "5"},
                    new String[] {"choice_item", "13"}, new String[] {"onboarding_checkpoint", "5"})) {
                assertThat(count(table[0] + " WHERE creator_profile_id = " + account.profileId())).as(table[0])
                        .isEqualTo(Long.parseLong(table[1]));
            }
            assertThat(account.session().sessionIdBeforeLogin()).as("로그인은 세션 ID를 바꾼다").isNotNull()
                    .isNotEqualTo(account.session().sessionId());
        }
        // 실패한 가입은 아무 행도 남기지 않는다
        long accounts = count("user_account");
        long profiles = count("creator_profile");
        long answers = count("story_answer");
        var anonymous = AuthHttpSession.anonymous(port);
        // 가입 요청은 IP당 분당 5회다(@BeforeEach가 2회 사용). 이 시험은 중간에 횟수를 지우지 않으므로 실패 가입은 3회만
        // 보낸다. 길이·재확인 불일치 등 나머지 입력 규칙은 SignupServiceTest가 저장 전 거절을 검증한다.
        // 대문자는 소문자로 저장하는 계약이라 허용되며, 허용 문자 밖(기호)은 422다.
        assertError(anonymous.send(signup(a.loginId(), PASSWORD, PASSWORD)), 409, "LOGIN_ID_TAKEN");
        assertError(anonymous.send(signup("bad*id", PASSWORD, PASSWORD)), 422, "VALIDATION_FAILED");
        assertError(anonymous.send(signup(TestAccounts.loginId("iso-c"), "too-short-pw", "too-short-pw")), 422, "VALIDATION_FAILED");
        assertThat(List.of(count("user_account"), count("creator_profile"), count("story_answer")))
                .as("실패한 가입 뒤 계정·프로필·문답 행").containsExactly(accounts, profiles, answers);
        // 로그인 실패: 틀린 비밀번호와 없는 아이디가 같은 오류이며 계정 정보를 싣지 않는다
        HttpResponse<String> wrong = AuthHttpSession.anonymous(port).send(login(a.loginId(), PASSWORD + "-wrong"));
        HttpResponse<String> absent = AuthHttpSession.anonymous(port).send(login("iso-absent-user", PASSWORD));
        assertError(wrong, 401, "INVALID_CREDENTIALS");
        assertThat(error(wrong)).isEqualTo(error(absent));
        assertThat(wrong.body()).doesNotContain(a.loginId()).doesNotContain("accountId").doesNotContain("creatorProfileId");
        // CSRF: 없거나 틀린 토큰은 403, 로그인한 세션은 다시 가입할 수 없다
        HttpRequest patch = json("PATCH", "/api/creator-profile", null, "{\"expectedVersion\":\"0\",\"creatorName\":\"B\"}");
        assertError(b.session().sendUnsigned(HttpRequest.newBuilder(patch, (n, v) -> true)
                .header(AuthHttpSession.CONTEXT_HEADER, b.session().sessionContext()).build()), 403, "CSRF_INVALID");
        assertError(b.session().sendUnsigned(HttpRequest.newBuilder(patch, (n, v) -> true)
                .header(AuthHttpSession.CONTEXT_HEADER, b.session().sessionContext())
                .header(AuthHttpSession.CSRF_HEADER, a.session().csrfToken()).build()), 403, "CSRF_INVALID");
        assertError(a.session().send(signup(TestAccounts.loginId("iso-c"), PASSWORD, PASSWORD)), 409, "ALREADY_AUTHENTICATED");
        // 로그아웃은 그 세션만 끝낸다
        assertThat(a.session().logout().statusCode()).isEqualTo(200);
        assertError(a.session().send(get("/api/creator-profile")), 401, "AUTHENTICATION_REQUIRED");
        assertError(a.session().send(get("/api/onboarding")), 401, "AUTHENTICATION_REQUIRED");
        assertThat(b.session().send(get("/api/creator-profile")).statusCode()).as("B 세션은 그대로").isEqualTo(200);
        assertError(AuthHttpSession.anonymous(port).send(get("/api/work-projects")), 401, "AUTHENTICATION_REQUIRED");
    }

    /**
     * 실제 요청 제한(JVM 메모리, 고정 1분 창): 계정당 5회 뒤에는 맞는 비밀번호도 429, IP당 로그인 10회와 가입 5회를 넘으면
     * 429와 {@code Retry-After}. 이 시험 안에서는 횟수를 초기화하지 않는다(시작 전 한 번만 이전 시험의 횟수를 비운다).
     */
    @Test void loginAndSignupLimitsBlockRequestsBeyondTheWindowQuota() throws Exception {
        long second = (System.currentTimeMillis() / 1000) % 60;
        if (second > 40) TimeUnit.SECONDS.sleep(61 - second);   // 한 창 안에서 끝나도록 창 시작 쪽으로 맞춘다
        TestAccounts.resetLoginLimits(limits);
        for (int i = 1; i <= 5; i++) {
            assertError(AuthHttpSession.anonymous(port).send(login(a.loginId(), PASSWORD + "-wrong")), 401, "INVALID_CREDENTIALS");
        }
        HttpResponse<String> locked = AuthHttpSession.anonymous(port).send(login(a.loginId(), PASSWORD));
        assertError(locked, 429, "AUTH_RATE_LIMITED");
        assertThat(locked.headers().firstValue("Retry-After")).isPresent();
        for (int i = 1; i <= 4; i++) {   // IP 횟수 7~10번째(계정 제한에 걸린 6번째 시도도 IP 횟수에 든다)
            assertError(AuthHttpSession.anonymous(port).send(login("iso-nobody-" + i, PASSWORD)), 401, "INVALID_CREDENTIALS");
        }
        HttpResponse<String> ipLimited = AuthHttpSession.anonymous(port).send(login(b.loginId(), PASSWORD));
        assertError(ipLimited, 429, "AUTH_RATE_LIMITED");
        assertThat(ipLimited.headers().firstValue("Retry-After")).isPresent();

        long accounts = count("user_account");
        for (int i = 1; i <= 5; i++) {
            assertThat(AuthHttpSession.anonymous(port).send(signup(TestAccounts.loginId("iso-q"), PASSWORD, PASSWORD))
                    .statusCode()).as("signup " + i).isEqualTo(201);
        }
        assertError(AuthHttpSession.anonymous(port).send(signup(TestAccounts.loginId("iso-q"), PASSWORD, PASSWORD)), 429,
                "AUTH_RATE_LIMITED");
        assertThat(count("user_account")).as("제한된 가입은 계정을 만들지 않는다").isEqualTo(accounts + 5);
        assertThat(b.session().send(get("/api/creator-profile")).statusCode()).as("이미 로그인한 세션은 영향 없음").isEqualTo(200);
    }

    // ==== 프로필·문답·결과물 =============================================================================================

    @Test void profileOnboardingCandidatesCheckpointsAndResultsAreSeparated() throws Exception {
        String bBefore = onboardingRows(b.profileId());
        JsonNode profile = ok(a.session().send(json("PATCH", "/api/creator-profile", null,
                "{\"expectedVersion\":\"0\",\"creatorName\":\"작가 에이\",\"workField\":\"유기\",\"workshopName\":\"에이 공방\"}")));
        assertThat(profile.path("creatorName").asString()).isEqualTo("작가 에이");
        assertThat(ok(b.session().send(get("/api/creator-profile"))).path("creatorName").isNull()).isTrue();
        ok(a.session().send(json("PUT", "/api/onboarding/progress", null,
                "{\"lastQuestionPath\":\"/questions/story\",\"brandIntroSeen\":true}")));
        JsonNode onboarding = ok(a.session().send(get("/api/onboarding")));
        assertThat(onboarding.toString()).contains("/questions/story");
        assertThat(ok(b.session().send(get("/api/onboarding"))).toString()).doesNotContain("/questions/story")
                .doesNotContain("작가 에이");
        long originVersion = jdbc.queryForObject("SELECT version FROM story_answer WHERE creator_profile_id = ? "
                + "AND question_key = 'ORIGIN'", Long.class, a.profileId());
        ok(a.session().send(json("PATCH", "/api/onboarding/story-answers/ORIGIN", null, "{\"expectedVersion\":\"" + originVersion
                + "\",\"answerText\":\"처음 두드린 날의 기억이에요\"}")));

        // 후보 생성(mock) → 선택 → 편집 → 승인. B는 A의 후보 ID를 자기 항목에 쓸 수 없다.
        long[] candidates = generateDirection(a);
        long directionVersion = itemVersion(a.profileId(), "DIRECTION");
        JsonNode selected = ok(a.session().send(json("PUT", "/api/onboarding/choice-items/DIRECTION/selection", null,
                "{\"expectedVersion\":\"" + directionVersion + "\",\"candidateId\":\"" + candidates[1] + "\"}")));
        assertThat(selected.toString()).contains(Long.toString(candidates[1]));
        ok(a.session().send(json("PUT", "/api/onboarding/choice-items/DIRECTION/candidates/" + candidates[1] + "/edit", null,
                "{\"expectedVersion\":\"" + itemVersion(a.profileId(), "DIRECTION") + "\",\"editedText\":\"고친 방향\"}")));
        String aCandidates = jdbc.queryForList("SELECT * FROM choice_candidate ORDER BY choice_candidate_id").toString();
        long bDirection = itemVersion(b.profileId(), "DIRECTION");
        assertNotFound(b.session().send(json("PUT", "/api/onboarding/choice-items/DIRECTION/selection", null,
                "{\"expectedVersion\":\"" + bDirection + "\",\"candidateId\":\"" + candidates[0] + "\"}")));
        assertNotFound(b.session().send(json("PUT", "/api/onboarding/choice-items/DIRECTION/candidates/" + candidates[0]
                + "/edit", null, "{\"expectedVersion\":\"" + bDirection + "\",\"editedText\":\"남의 후보\"}")));
        assertThat(jdbc.queryForList("SELECT * FROM choice_candidate ORDER BY choice_candidate_id").toString()).isEqualTo(aCandidates);
        ok(a.session().send(json("POST", "/api/onboarding/choice-items/DIRECTION/approval", null,
                "{\"expectedVersion\":\"" + itemVersion(a.profileId(), "DIRECTION") + "\"}")));

        // 정리 확인(ABOUT) → 확정 결과물은 A에게만 보인다
        JsonNode built = ok(a.session().send(json("POST", "/api/onboarding/checkpoints/ABOUT/build", null, null)));
        String hash = built.findValue("inputHash").asString();
        String version = built.findValue("version").asString();
        ok(a.session().send(json("POST", "/api/onboarding/checkpoints/ABOUT/acceptance", null,
                "{\"expectedVersion\":\"" + version + "\",\"inputHash\":\"" + hash + "\"}")));
        JsonNode aResults = ok(a.session().send(get("/api/results")));
        JsonNode bResults = ok(b.session().send(get("/api/results")));
        long aResultRows = count("content_document WHERE result_source IS NOT NULL AND creator_profile_id = " + a.profileId());
        assertThat(aResultRows).as("A의 확정 결과물 문서").isPositive();
        assertThat(aResults.toString()).contains("에이 공방");
        assertThat(bResults.toString()).doesNotContain("에이 공방").doesNotContain("작가 에이");
        assertThat(totalOf(bResults)).as("B의 결과물 합계").isZero();
        assertThat(totalOf(aResults)).isPositive();

        assertThat(onboardingRows(b.profileId())).as("A의 변경 뒤 B의 프로필·문답·항목·정리 확인 행").isEqualTo(bBefore);
    }

    // ==== 상품·사진 =====================================================================================================

    @Test void productsAndImageFilesAreOwnedPerAccount() throws Exception {
        String sharedKey = UUID.randomUUID().toString();
        long pa = Long.parseLong(ok(a.session().send(product(sharedKey, "에이 그릇"))).path("productId").asString());
        long pb = Long.parseLong(ok(b.session().send(product(sharedKey, "비 그릇"))).path("productId").asString());
        assertThat(pb).as("같은 생성 키라도 프로필이 다르면 새 상품").isNotEqualTo(pa);
        byte[] red = png(Color.RED);
        String imageKey = UUID.randomUUID().toString();
        JsonNode uploaded = ok(a.session().send(upload(pa, imageKey, "0", red)));
        long ia = Long.parseLong(uploaded.at("/image/productImageId").asString());
        long pa2 = Long.parseLong(ok(a.session().send(product(UUID.randomUUID().toString(), "에이 수저"))).path("productId").asString());
        assertThat(Long.parseLong(ok(a.session().send(upload(pa2, imageKey, "0", red))).at("/image/productImageId").asString()))
                .as("사진 생성 키는 상품 범위").isNotEqualTo(ia);
        HttpResponse<byte[]> file = a.session().sendBytes(get("/api/products/" + pa + "/images/" + ia + "/file"));
        assertThat(file.statusCode()).isEqualTo(200);
        assertThat(file.body()).isEqualTo(red);
        String before = productRows(pa);

        long productVersion = productVersion(pa);
        long imageVersion = imageVersion(ia);
        List<HttpRequest> foreign = List.of(
                get("/api/products/" + pa + "/images/" + ia + "/file"),
                get("/api/products/" + pb + "/images/" + ia + "/file"),
                json("PATCH", "/api/products/" + pa, null, "{\"expectedVersion\":\"" + productVersion + "\",\"name\":\"뺏은 이름\"}"),
                upload(pa, UUID.randomUUID().toString(), Long.toString(productVersion), png(Color.BLUE)),
                replace(pa, ia, imageVersion, productVersion, png(Color.BLUE)),
                replace(pb, ia, imageVersion, productVersion(pb), png(Color.BLUE)),
                json("PATCH", "/api/products/" + pa + "/images/" + ia, null,
                        "{\"expectedVersion\":\"" + imageVersion + "\",\"requestPrompt\":\"남의 요청\"}"),
                json("PATCH", "/api/products/" + pb + "/images/" + ia, null,
                        "{\"expectedVersion\":\"" + imageVersion + "\",\"requestPrompt\":\"섞은 ID\"}"),
                json("POST", "/api/products/" + pa + "/images/" + ia + "/cutout-request", null,
                        "{\"expectedVersion\":\"" + imageVersion + "\"}"),
                json("POST", "/api/products/" + pb + "/images/" + ia + "/review-approval", null,
                        "{\"expectedVersion\":\"" + imageVersion + "\"}"));
        for (HttpRequest request : foreign) {
            HttpResponse<byte[]> response = b.session().sendBytes(request);
            assertThat(response.statusCode()).as(request.method() + " " + request.uri().getPath()).isEqualTo(404);
            assertThat(new String(response.body(), StandardCharsets.UTF_8)).contains("RESOURCE_NOT_FOUND");
            assertThat(response.headers().firstValue("Content-Type").orElse("")).as("파일이 아니라 JSON 오류")
                    .startsWith("application/json");
            assertThat(new String(response.body(), StandardCharsets.ISO_8859_1)).as("PNG 서명이 섞여 나오지 않는다")
                    .doesNotContain("\u0089PNG");
        }
        assertThat(productRows(pa)).as("B의 요청 뒤 A의 상품·사진 행").isEqualTo(before);
        assertThat(a.session().sendBytes(get("/api/products/" + pa + "/images/" + ia + "/file")).body()).isEqualTo(red);

        // A 자신의 사진 작업: 메타데이터 → 교체 → 잘라내기 요청
        JsonNode patched = ok(a.session().send(json("PATCH", "/api/products/" + pa + "/images/" + ia, null,
                "{\"expectedVersion\":\"" + imageVersion + "\",\"requestPrompt\":\"흰 배경\"}")));
        assertThat(patched.at("/image/requestPrompt").asString()).isEqualTo("흰 배경");
        byte[] green = png(Color.GREEN);
        ok(a.session().send(replace(pa, ia, imageVersion(ia), productVersion(pa), green)));
        assertThat(a.session().sendBytes(get("/api/products/" + pa + "/images/" + ia + "/file")).body()).isEqualTo(green);
        ok(a.session().send(json("POST", "/api/products/" + pa + "/images/" + ia + "/cutout-request", null,
                "{\"expectedVersion\":\"" + imageVersion(ia) + "\"}")));
        assertThat(count("product WHERE creator_profile_id = " + b.profileId())).isOne();
    }

    // ==== 제작 작업·상품 소개글·AI 작업 ===================================================================================

    @Test void worksDocumentsRevisionsAndJobsAreSeparated() throws Exception {
        long pa = Long.parseLong(ok(a.session().send(product(UUID.randomUUID().toString(), "에이 그릇"))).path("productId").asString());
        long pb = Long.parseLong(ok(b.session().send(product(UUID.randomUUID().toString(), "비 그릇"))).path("productId").asString());
        long wa = readyWork(a, pa);
        long wb = readyWork(b, pb);
        long da = Long.parseLong(ok(a.session().send(json("POST", "/api/work-projects/" + wa + "/document", null, null)))
                .at("/document/contentDocumentId").asString());
        long db = Long.parseLong(ok(b.session().send(json("POST", "/api/work-projects/" + wb + "/document", null, null)))
                .at("/document/contentDocumentId").asString());
        long manual = Long.parseLong(ok(a.session().send(json("POST", "/api/documents/" + da + "/revisions", null,
                "{\"expectedVersion\":\"0\",\"title\":\"에이 제목\",\"body\":\"에이 본문\"}"))).at("/revision/contentRevisionId").asString());
        JsonNode accepted = ok(a.session().send(json("POST", "/api/documents/" + da + "/generations", UUID.randomUUID().toString(),
                "{\"expectedVersion\":\"1\"}")));
        long job = Long.parseLong(accepted.path("aiJobId").asString());
        assertThat(execution.run(job)).isTrue();
        JsonNode jobView = ok(a.session().send(get("/api/ai-jobs/" + job)));
        assertThat(jobView.path("status").asString()).isEqualTo("SUCCEEDED");
        long generated = Long.parseLong(jobView.at("/result/resourceIds/contentRevisionId").asString());
        assertThat(ok(a.session().send(get("/api/documents/" + da + "/revisions"))).path("items")).hasSize(2);
        ok(a.session().send(get("/api/documents/" + da + "/revisions/" + generated)));
        // EP-WR-09는 AI 초안만 고를 수 있다: 직접 쓴 글은 422, AI 초안은 현재 글이 된다(이미 현재면 no-op 200).
        assertError(a.session().send(json("PUT", "/api/documents/" + da + "/current-revision", null,
                "{\"expectedVersion\":\"" + documentVersion(da) + "\",\"contentRevisionId\":\"" + manual + "\"}")), 422,
                "REVISION_NOT_AI_GENERATED");
        ok(a.session().send(json("PUT", "/api/documents/" + da + "/current-revision", null,
                "{\"expectedVersion\":\"" + documentVersion(da) + "\",\"contentRevisionId\":\"" + generated + "\"}")));
        assertThat(jdbc.queryForObject("SELECT current_revision_id FROM content_document WHERE content_document_id = ?",
                Long.class, da)).isEqualTo(generated);
        ok(a.session().send(json("PUT", "/api/documents/" + da + "/confirmation", null,
                "{\"expectedVersion\":\"" + documentVersion(da) + "\",\"contentRevisionId\":\"" + generated + "\"}")));
        String before = writingRows(wa, da);

        long dbVersion = documentVersion(db);
        List<HttpRequest> foreign = List.of(
                get("/api/work-projects/" + wa), get("/api/work-projects/" + wa + "/document"),
                get("/api/documents/" + da), get("/api/documents/" + da + "/revisions"),
                get("/api/documents/" + da + "/revisions/" + manual),
                get("/api/documents/" + db + "/revisions/" + manual),
                get("/api/ai-jobs/" + job), json("POST", "/api/ai-jobs/" + job + "/cancellation", null, null),
                json("PATCH", "/api/work-projects/" + wa, null, "{\"expectedVersion\":\"" + workVersion(wa) + "\",\"title\":\"뺏은 작업\"}"),
                json("PATCH", "/api/work-projects/" + wb, null, "{\"expectedVersion\":\"" + workVersion(wb) + "\",\"productId\":\"" + pa + "\"}"),
                json("POST", "/api/work-projects", UUID.randomUUID().toString(),
                        "{\"workType\":\"DETAIL_PAGE\",\"productId\":\"" + pa + "\",\"title\":\"남의 상품\"}"),
                json("POST", "/api/work-projects/" + wa + "/document", null, null),
                json("POST", "/api/documents/" + da + "/revisions", null,
                        "{\"expectedVersion\":\"" + documentVersion(da) + "\",\"title\":\"남\",\"body\":\"남의 글\"}"),
                json("POST", "/api/documents/" + da + "/generations", UUID.randomUUID().toString(),
                        "{\"expectedVersion\":\"" + documentVersion(da) + "\"}"),
                json("PUT", "/api/documents/" + da + "/confirmation", null,
                        "{\"expectedVersion\":\"" + documentVersion(da) + "\",\"contentRevisionId\":\"" + manual + "\"}"),
                json("PUT", "/api/documents/" + db + "/current-revision", null,
                        "{\"expectedVersion\":\"" + dbVersion + "\",\"contentRevisionId\":\"" + generated + "\"}"),
                json("PUT", "/api/documents/" + db + "/confirmation", null,
                        "{\"expectedVersion\":\"" + dbVersion + "\",\"contentRevisionId\":\"" + manual + "\"}"));
        long jobsBefore = count("ai_job");
        for (HttpRequest request : foreign) {
            HttpResponse<String> response = b.session().send(request);
            assertThat(response.statusCode()).as(request.method() + " " + request.uri().getPath() + " " + response.body())
                    .isEqualTo(404);
            assertThat(error(response).path("code").asString()).isEqualTo("RESOURCE_NOT_FOUND");
            assertThat(response.body()).doesNotContain("에이 제목").doesNotContain("에이 본문");
        }
        assertThat(writingRows(wa, da)).as("B의 요청 뒤 A의 작업·문서·버전·작업 행").isEqualTo(before);
        assertThat(count("ai_job")).as("B의 요청이 작업을 만들지 않음").isEqualTo(jobsBefore);
        assertThat(ok(b.session().send(get("/api/work-projects"))).toString()).doesNotContain("\"" + wa + "\"")
                .contains("\"" + wb + "\"");
        assertThat(count("content_revision WHERE content_document_id = " + db)).as("B의 문서에 남의 버전이 붙지 않음").isZero();
    }

    // ==== 경로 ID 형식 =================================================================================================

    /** API 3.4: 등록된 업무 경로의 잘못된 ID·경로 코드는 인증된 요청에서 400, 미등록 경로는 403, 비인증은 401. */
    @Test void malformedPathIdsAre400WhileUnregisteredPathsStay403() throws Exception {
        var s = a.session();
        for (HttpRequest request : List.of(get("/api/work-projects/abc"), get("/api/ai-jobs/-1"), get("/api/documents/01"),
                get("/api/documents/abc/revisions/1"), get("/api/documents/1/revisions/x"),
                json("PATCH", "/api/products/abc", null, "{\"expectedVersion\":\"0\",\"name\":\"x\"}"),
                json("PATCH", "/api/onboarding/story-answers/origin", null, "{\"expectedVersion\":\"0\",\"answerText\":\"x\"}"),
                json("POST", "/api/onboarding/checkpoints/about/build", null, null),
                json("PUT", "/api/onboarding/choice-items/direction/selection", null, "{\"expectedVersion\":\"0\",\"candidateId\":\"1\"}"),
                get("/api/products/1/images/abc/file"))) {
            HttpResponse<String> response = s.send(request);
            assertThat(response.statusCode()).as(request.method() + " " + request.uri().getPath() + " " + response.body()).isEqualTo(400);
            assertThat(error(response).path("code").asString()).isEqualTo("INVALID_REQUEST");
        }
        for (HttpRequest request : List.of(get("/api/products/1/images"), get("/api/products/1"), get("/api/work-projects/1/x"),
                json("DELETE", "/api/work-projects/1", null, null), get("/api/onboarding/story-answers/ORIGIN"))) {
            assertError(s.send(request), 403, "OWNERSHIP_CHECK_REQUIRED");
        }
        assertError(AuthHttpSession.anonymous(port).send(get("/api/work-projects/abc")), 401, "AUTHENTICATION_REQUIRED");
        assertError(s.sendUnsigned(HttpRequest.newBuilder(json("PATCH", "/api/products/abc", null, "{}"), (n, v) -> true)
                .header(AuthHttpSession.CONTEXT_HEADER, s.sessionContext()).build()), 403, "CSRF_INVALID");
    }

    // ==== 남의 잠긴 행을 기다리지 않는 차단 =================================================================================

    /**
     * A의 상품·사진·작업·후보 행을 시험 트랜잭션이 {@code FOR UPDATE}로 쥔 동안 B의 쓰기 요청이 그 잠금을 기다리지 않고
     * 404로 끝나는지 본다(소유 확인이 잠금 조회 앞에 있어야 한다). 기다린 요청은 모두 모아 마지막에 실패로 알린다.
     */
    @Test void foreignWritesNeverWaitForTheOwnersLockedRows() throws Exception {
        long pa = Long.parseLong(ok(a.session().send(product(UUID.randomUUID().toString(), "에이 그릇"))).path("productId").asString());
        long ia = Long.parseLong(ok(a.session().send(upload(pa, UUID.randomUUID().toString(), "0", png(Color.RED))))
                .at("/image/productImageId").asString());
        long wa = readyWork(a, pa);
        long[] candidates = generateDirection(a);
        long pb = Long.parseLong(ok(b.session().send(product(UUID.randomUUID().toString(), "비 그릇"))).path("productId").asString());
        long wb = readyWork(b, pb);
        long bDirection = itemVersion(b.profileId(), "DIRECTION");
        String before = productRows(pa) + writingRows(wa, -1)
                + jdbc.queryForList("SELECT * FROM choice_candidate ORDER BY choice_candidate_id");
        List<HttpRequest> writes = List.of(
                json("PATCH", "/api/products/" + pa, null, "{\"expectedVersion\":\"0\",\"name\":\"x\"}"),
                json("PATCH", "/api/products/" + pb + "/images/" + ia, null, "{\"expectedVersion\":\"0\",\"requestPrompt\":\"x\"}"),
                json("POST", "/api/products/" + pb + "/images/" + ia + "/cutout-request", null, "{\"expectedVersion\":\"0\"}"),
                json("PATCH", "/api/work-projects/" + wa, null, "{\"expectedVersion\":\"0\",\"title\":\"x\"}"),
                json("POST", "/api/work-projects", UUID.randomUUID().toString(),
                        "{\"workType\":\"DETAIL_PAGE\",\"productId\":\"" + pa + "\",\"title\":\"x\"}"),
                json("PATCH", "/api/work-projects/" + wb, null, "{\"expectedVersion\":\"" + workVersion(wb) + "\",\"productId\":\"" + pa + "\"}"),
                json("POST", "/api/work-projects/" + wa + "/document", null, null),
                json("PUT", "/api/onboarding/choice-items/DIRECTION/selection", null,
                        "{\"expectedVersion\":\"" + bDirection + "\",\"candidateId\":\"" + candidates[0] + "\"}"),
                json("PUT", "/api/onboarding/choice-items/DIRECTION/candidates/" + candidates[0] + "/edit", null,
                        "{\"expectedVersion\":\"" + bDirection + "\",\"editedText\":\"x\"}"));
        var held = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        Future<?> holder = pool.submit(() -> new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            jdbc.queryForList("SELECT product_id FROM product WHERE product_id = ? FOR UPDATE", pa);
            jdbc.queryForList("SELECT product_image_id FROM product_image WHERE product_image_id = ? FOR UPDATE", ia);
            jdbc.queryForList("SELECT work_project_id FROM work_project WHERE work_project_id = ? FOR UPDATE", wa);
            jdbc.queryForList("SELECT choice_candidate_id FROM choice_candidate WHERE choice_candidate_id = ? FOR UPDATE",
                    candidates[0]);
            held.countDown();
            try {
                release.await(120, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }));
        List<String> waited = new ArrayList<>();
        List<String> outcomes = new ArrayList<>();
        List<CompletableFuture<HttpResponse<String>>> pending = new ArrayList<>();
        try {
            assertThat(held.await(30, TimeUnit.SECONDS)).isTrue();
            for (HttpRequest write : writes) {
                String name = write.method() + " " + write.uri().getPath();
                long began = System.nanoTime();
                CompletableFuture<HttpResponse<String>> sent = b.session().sendAsync(write);
                try {
                    HttpResponse<String> response = sent.get(NO_WAIT_SECONDS, TimeUnit.SECONDS);
                    outcomes.add(name + " " + response.statusCode() + " " + (System.nanoTime() - began) / 1_000_000 + "ms");
                    assertThat(response.statusCode()).as(name + " " + response.body()).isEqualTo(404);
                } catch (TimeoutException waiting) {
                    waited.add(name);
                    pending.add(sent);
                }
            }
            assertThat(holder.isDone()).isFalse();
        } finally {
            release.countDown();
            holder.get(60, TimeUnit.SECONDS);
        }
        for (CompletableFuture<HttpResponse<String>> late : pending) {
            assertThat(late.get(60, TimeUnit.SECONDS).statusCode()).as("기다린 요청도 결국 404").isEqualTo(404);
        }
        System.out.println("AUTH-2-2 foreign writes while owner rows locked: " + outcomes + " waited=" + waited);
        assertThat(waited).as("남의 잠긴 행을 기다린 요청").isEmpty();
        assertThat(productRows(pa) + writingRows(wa, -1) + jdbc.queryForList("SELECT * FROM choice_candidate ORDER BY "
                + "choice_candidate_id")).isEqualTo(before);
    }

    // ==== helpers ======================================================================================================

    private Account signUpAndLogin(String prefix) throws Exception {
        String loginId = TestAccounts.loginId(prefix);
        HttpResponse<String> created = AuthHttpSession.anonymous(port).send(signup(loginId, PASSWORD, PASSWORD));
        assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
        JsonNode data = JSON.readTree(created.body()).path("data");
        assertThat(data.path("loginId").asString()).isEqualTo(loginId);
        assertThat(created.body()).doesNotContain(PASSWORD).doesNotContain("password");
        long profile = Long.parseLong(data.path("creatorProfileId").asString());
        AuthHttpSession session = AuthHttpSession.login(port, loginId, PASSWORD);
        assertThat(session.profileId()).isEqualTo(profile);
        return new Account(loginId, profile, session);
    }

    /** DIRECTION 후보 생성 접수 → 운영 실행기로 mock 실행 → 현재 묶음 후보 ID 세 개. */
    private long[] generateDirection(Account account) throws Exception {
        if (jdbc.queryForObject("SELECT creator_name FROM creator_profile WHERE creator_profile_id = ?", String.class,
                account.profileId()) == null) {
            ok(account.session().send(json("PATCH", "/api/creator-profile", null, "{\"expectedVersion\":\""
                    + jdbc.queryForObject("SELECT version FROM creator_profile WHERE creator_profile_id = ?", Long.class,
                    account.profileId()) + "\",\"creatorName\":\"작가\",\"workField\":\"유기\"}")));
            long origin = jdbc.queryForObject("SELECT version FROM story_answer WHERE creator_profile_id = ? "
                    + "AND question_key = 'ORIGIN'", Long.class, account.profileId());
            ok(account.session().send(json("PATCH", "/api/onboarding/story-answers/ORIGIN", null, "{\"expectedVersion\":\""
                    + origin + "\",\"answerText\":\"처음 두드린 날의 기억이에요\"}")));
        }
        JsonNode accepted = ok(account.session().send(json("POST", "/api/onboarding/choice-items/DIRECTION/generations",
                UUID.randomUUID().toString(), "{\"expectedVersion\":\"" + itemVersion(account.profileId(), "DIRECTION") + "\"}")));
        long job = Long.parseLong(accepted.path("aiJobId").asString());
        assertThat(execution.run(job)).isTrue();
        assertThat(jdbc.queryForObject("SELECT creator_profile_id FROM ai_job WHERE ai_job_id = ?", Long.class, job))
                .isEqualTo(account.profileId());
        return jdbc.queryForList("SELECT c.choice_candidate_id FROM choice_candidate c JOIN choice_item i "
                + "ON i.choice_item_id = c.choice_item_id WHERE c.ai_job_id = ? ORDER BY c.candidate_no", Long.class, job)
                .stream().mapToLong(Long::longValue).toArray();
    }

    /** 상품을 붙이고 문서를 준비할 수 있는 단계(3)까지 채운 작업. */
    private long readyWork(Account account, long product) throws Exception {
        JsonNode work = ok(account.session().send(json("POST", "/api/work-projects", UUID.randomUUID().toString(),
                "{\"workType\":\"DETAIL_PAGE\",\"productId\":\"" + product + "\",\"title\":\"상세페이지\"}")));
        long id = Long.parseLong(work.path("workProjectId").asString());
        ok(account.session().send(json("PATCH", "/api/work-projects/" + id, null, "{\"expectedVersion\":\""
                + work.path("version").asString() + "\",\"context\":\"손으로 두드린 결\",\"concept\":\"사용 장면\",\"step\":3}")));
        return id;
    }

    private HttpRequest product(String key, String name) {
        return json("POST", "/api/products", key, "{\"name\":\"" + name + "\",\"material\":\"놋쇠\",\"price\":\"38000\"}");
    }

    private HttpRequest upload(long product, String key, String productVersion, byte[] image) {
        return multipart("POST", "/api/products/" + product + "/images", key,
                Map.of("expectedProductVersion", productVersion), image);
    }

    private HttpRequest replace(long product, long image, long imageVersion, long productVersion, byte[] bytes) {
        return multipart("PUT", "/api/products/" + product + "/images/" + image + "/file", null,
                Map.of("expectedVersion", Long.toString(imageVersion), "expectedProductVersion", Long.toString(productVersion)), bytes);
    }

    private HttpRequest multipart(String method, String path, String key, Map<String, String> fields, byte[] file) {
        String boundary = "auth22" + UUID.randomUUID().toString().replace("-", "");
        var body = new ByteArrayOutputStream();
        fields.forEach((name, value) -> body.writeBytes(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"" + name
                + "\"\r\n\r\n" + value + "\r\n").getBytes(StandardCharsets.UTF_8)));
        body.writeBytes(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"photo.png\"\r\n"
                + "Content-Type: image/png\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        body.writeBytes(file);
        body.writeBytes(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
        HttpRequest.Builder builder = HttpRequest.newBuilder(uri(path)).timeout(Duration.ofSeconds(60))
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .method(method, HttpRequest.BodyPublishers.ofByteArray(body.toByteArray()));
        if (key != null) builder.header("Idempotency-Key", key);
        return builder.build();
    }

    private static byte[] png(Color color) throws Exception {
        var image = new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB);
        for (int x = 0; x < 2; x++) for (int y = 0; y < 2; y++) image.setRGB(x, y, color.getRGB());
        var out = new ByteArrayOutputStream();
        assertThat(ImageIO.write(image, "png", out)).isTrue();
        return out.toByteArray();
    }

    private HttpRequest signup(String loginId, String password, String confirmation) {
        return json("POST", "/api/auth/signup", null, "{\"loginId\":\"" + loginId + "\",\"password\":\"" + password
                + "\",\"passwordConfirmation\":\"" + confirmation + "\"}");
    }

    private HttpRequest login(String loginId, String password) {
        return json("POST", "/api/auth/login", null, "{\"loginId\":\"" + loginId + "\",\"password\":\"" + password + "\"}");
    }

    private HttpRequest get(String path) {
        return HttpRequest.newBuilder(uri(path)).timeout(Duration.ofSeconds(60)).GET().build();
    }

    private HttpRequest json(String method, String path, String key, String body) {
        HttpRequest.Builder builder = HttpRequest.newBuilder(uri(path))
                .timeout(Duration.ofSeconds(60))
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        if (body != null) builder.header("Content-Type", "application/json");
        if (key != null) builder.header("Idempotency-Key", key);
        return builder.build();
    }

    private java.net.URI uri(String path) {
        return java.net.URI.create("http://127.0.0.1:" + port + path);
    }

    private JsonNode ok(HttpResponse<String> response) {
        assertThat(response.statusCode()).as(response.request().method() + " " + response.request().uri().getPath() + " → "
                + response.body()).isBetween(200, 299);
        return JSON.readTree(response.body()).path("data");
    }

    private static JsonNode error(HttpResponse<String> response) {
        return JSON.readTree(response.body()).path("error");
    }

    private static void assertError(HttpResponse<String> response, int status, String code) {
        assertThat(response.statusCode()).as(response.request().method() + " " + response.request().uri().getPath() + " "
                + response.body()).isEqualTo(status);
        assertThat(error(response).path("code").asString()).isEqualTo(code);
    }

    private static void assertNotFound(HttpResponse<String> response) {
        assertError(response, 404, "RESOURCE_NOT_FOUND");
    }

    private static long totalOf(JsonNode page) {
        JsonNode total = page.findValue("totalElements");
        assertThat(total).as("결과물 응답의 합계 필드: " + page).isNotNull();
        return Long.parseLong(total.asString());
    }

    private long count(String from) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + from, Long.class);
    }

    private long itemVersion(long profile, String key) {
        return jdbc.queryForObject("SELECT version FROM choice_item WHERE creator_profile_id = ? AND item_key = ?", Long.class,
                profile, key);
    }

    private long productVersion(long product) {
        return jdbc.queryForObject("SELECT version FROM product WHERE product_id = ?", Long.class, product);
    }

    private long imageVersion(long image) {
        return jdbc.queryForObject("SELECT version FROM product_image WHERE product_image_id = ?", Long.class, image);
    }

    private long workVersion(long work) {
        return jdbc.queryForObject("SELECT version FROM work_project WHERE work_project_id = ?", Long.class, work);
    }

    private long documentVersion(long document) {
        return jdbc.queryForObject("SELECT version FROM content_document WHERE content_document_id = ?", Long.class, document);
    }

    private String onboardingRows(long profile) {
        return String.join("\n", Arrays.stream(new String[] {"creator_profile", "onboarding_progress", "story_answer",
                "choice_item", "onboarding_checkpoint"}).map(table -> jdbc.queryForList("SELECT * FROM " + table
                + " WHERE creator_profile_id = ? ORDER BY 1", profile).toString()).toList());
    }

    private String productRows(long product) {
        return jdbc.queryForList("SELECT * FROM product WHERE product_id = ?", product).toString()
                + jdbc.queryForList("SELECT * FROM product_image WHERE product_id = ? ORDER BY 1", product)
                + jdbc.queryForList("SELECT o.* FROM product_image_original o JOIN product_image i "
                + "ON i.product_image_id = o.product_image_id WHERE i.product_id = ? ORDER BY 1", product);
    }

    private String writingRows(long work, long document) {
        return jdbc.queryForList("SELECT * FROM work_project WHERE work_project_id = ?", work).toString()
                + jdbc.queryForList("SELECT * FROM content_document WHERE content_document_id = ?", document)
                + jdbc.queryForList("SELECT * FROM content_revision WHERE content_document_id = ? ORDER BY 1", document)
                + jdbc.queryForList("SELECT ai_job_id, status, version, cancel_requested_at FROM ai_job ORDER BY 1");
    }
}
