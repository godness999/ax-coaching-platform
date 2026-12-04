package com.axcoaching.backend.work.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.axcoaching.backend.onboarding.service.OnboardingInitializer;
import com.axcoaching.backend.support.IsolatedMysqlInitializer;
import com.axcoaching.backend.support.IsolatedRows;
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
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import com.axcoaching.backend.auth.service.AuthRequestLimits;
import com.axcoaching.backend.support.AuthMockMvc;
import com.axcoaching.backend.support.TestAccounts;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.RequestBuilder;

/**
 * D-WK-01~04 full stack (servlet filter → controller → service → MySQL) against the isolated
 * {@code ax_coaching_isolated_test} schema only. Every save is checked by a later GET (committed state).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Tag("mysql")
@ContextConfiguration(initializers = IsolatedMysqlInitializer.class)
class WorkProjectApiMysqlTest {
    private static final String PATH = "/api/work-projects";

    @Autowired MockMvc mvc;

    /** AUTH-FINAL: 시작 초기화가 만든 프로필 1에 붙인 시험 계정의 실제 로그인 세션. 모든 업무 요청에 세션·문맥·CSRF를 붙인다. */
    @Autowired PasswordEncoder encoder;
    @Autowired AuthRequestLimits limits;
    private AuthMockMvc auth;

    /** 행 초기화 뒤 프로필 1에 새 시험 계정을 붙이고 실제 인증 API(CSRF → 로그인 → CSRF 재조회)로 로그인한다. */
    private void loginAsProfileOne() throws Exception {
        TestAccounts.resetLoginLimits(limits);
        auth = AuthMockMvc.login(mvc, TestAccounts.bind(jdbc, encoder, 1L, TestAccounts.loginId("m1")),
                TestAccounts.PASSWORD);
    }

    /** 이 시험의 로그인 세션으로 요청한다(인증·CSRF 검사를 그대로 거친다). */
    private ResultActions authed(RequestBuilder request) throws Exception {
        return mvc.perform(auth.on(request));
    }
    @Autowired JdbcTemplate jdbc;
    @Autowired JsonMapper mapper;
    @Autowired OnboardingInitializer initializer;

    @BeforeEach void freshRowsAndLogin() throws Exception {
        resetToStartupRows();
        loginAsProfileOne();
    }

    @AfterEach void resetToStartupRows() {
        IsolatedRows.deleteAll(jdbc);
        initializer.afterSingletonsInstantiated();
    }

    @Test void createdDraftIsServedAtItsLocationAndListedNewestFirst() throws Exception {
        long product = product("work-api-product-0001", "놋쇠", "120000");
        var created = create("work-api-create-00001",
                "{\"workType\":\"DETAIL_PAGE\",\"productId\":\"" + product + "\",\"title\":\"예시 상품 상세페이지\"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.meta.replayed").value(false))
                .andReturn();
        JsonNode first = data(created.getResponse().getContentAsString());
        String location = created.getResponse().getHeader(HttpHeaders.LOCATION);
        assertThat(location).isEqualTo(PATH + "/" + first.get("workProjectId").asString());
        assertThat(first.get("version").asString()).isEqualTo("0");
        assertThat(first.get("step").asInt()).isZero();
        assertThat(first.get("productAvailable").asBoolean()).isTrue();

        JsonNode second = data(create("work-api-create-00002", "{\"workType\":\"PRINT\"}")
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());

        assertThat(getData(location)).as("re-read equals the creation response").isEqualTo(first);
        JsonNode page = getData(PATH);
        assertThat(page.get("items").get(0)).isEqualTo(second);
        assertThat(page.get("items").get(1)).isEqualTo(first);
        assertThat(page.get("totalElements").asString()).isEqualTo("2");
        assertThat(getData(PATH + "?page=1&size=1").get("items").get(0)).isEqualTo(first);
    }

    @Test void resendReplaysTheCurrentStateAndKeyReuseIs409() throws Exception {
        String body = "{\"workType\":\"SNS_IMAGE\",\"title\":\"한 장\"}";
        JsonNode created = data(create("work-api-replay-00001", body).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString());
        String id = created.get("workProjectId").asString();
        patchJson(id, "{\"expectedVersion\":\"0\",\"context\":\"이야기\"}").andExpect(status().isOk());

        create("work-api-replay-00001", body).andExpect(status().isOk())
                .andExpect(header().doesNotExist(HttpHeaders.LOCATION))
                .andExpect(jsonPath("$.meta.replayed").value(true))
                .andExpect(jsonPath("$.data.workProjectId").value(id))
                .andExpect(jsonPath("$.data.version").value("1"))
                .andExpect(jsonPath("$.data.context").value("이야기"));
        create("work-api-replay-00001", "{\"workType\":\"SNS_IMAGE\",\"title\":\"다른 이름\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("IDEMPOTENCY_KEY_REUSED"));
        authed(post(PATH).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest());
        assertThat(rows()).isOne();
    }

    /**
     * AUTH-2-2 계약(API 머리말 계정 전환 범위): 없는(또는 남의) 상품은 존재하지 않는 자원과 같은 404이고, 내 숨긴 상품은
     * 기존대로 422 {@code productId}다. 어느 쪽도 아무것도 저장하지 않는다.
     */
    @Test void productRelationErrorsAre404Or422AndStoreNothing() throws Exception {
        long archived = product("work-api-product-0002", "놋쇠", "1000");
        jdbc.update("UPDATE product SET archived_at = '2026-11-23 06:00:00.000000' WHERE product_id = ?", archived);

        create("work-api-relation-0001", "{\"workType\":\"PRINT\",\"productId\":\"999999999\"}")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("RESOURCE_NOT_FOUND"));
        create("work-api-relation-0002", "{\"workType\":\"PRINT\",\"productId\":\"" + archived + "\"}")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.error.fieldErrors[0].field").value("productId"));
        assertThat(rows()).isZero();

        String id = data(create("work-api-relation-0003", "{\"workType\":\"PRINT\"}")
                .andReturn().getResponse().getContentAsString()).get("workProjectId").asString();
        patchJson(id, "{\"expectedVersion\":\"0\",\"productId\":\"999999999\"}")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("RESOURCE_NOT_FOUND"));
        patchJson(id, "{\"expectedVersion\":\"0\",\"productId\":\"" + archived + "\"}")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.error.fieldErrors[0].field").value("productId"));
        assertThat(getData(PATH + "/" + id).get("version").asString()).isEqualTo("0");
    }

    /** Archived after linking: omitted keeps it, the same ID sent explicitly is checked, null clears it. */
    @Test void archivedLinkedProductOmittedExplicitAndNull() throws Exception {
        long product = product("work-api-product-0004", "놋쇠", "1000");
        String id = data(create("work-api-archived-0001",
                "{\"workType\":\"DETAIL_PAGE\",\"productId\":\"" + product + "\",\"title\":\"처음 이름\"}")
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString())
                .get("workProjectId").asString();
        jdbc.update("UPDATE product SET archived_at = '2026-11-23 06:00:00.000000' WHERE product_id = ?", product);

        // a. productId omitted + title: saved, still linked, not available
        patchJson(id, "{\"expectedVersion\":\"0\",\"title\":\"생략 저장\"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.productId").value(Long.toString(product)))
                .andExpect(jsonPath("$.data.productAvailable").value(false))
                .andExpect(jsonPath("$.data.version").value("1"));

        // b. the same productId sent explicitly + title: 422, nothing stored
        patchJson(id, "{\"expectedVersion\":\"1\",\"productId\":\"" + product + "\",\"title\":\"명시 저장\"}")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.error.fieldErrors[0].field").value("productId"));
        JsonNode afterExplicit = getData(PATH + "/" + id);
        assertThat(afterExplicit.get("title").asString()).isEqualTo("생략 저장");
        assertThat(afterExplicit.get("version").asString()).isEqualTo("1");

        // c. productId omitted + step advance: 422 PRODUCT_NOT_READY
        patchJson(id, "{\"expectedVersion\":\"1\",\"step\":1}").andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.error.code").value("PRODUCT_NOT_READY"));
        assertThat(getData(PATH + "/" + id).get("step").asInt()).isZero();

        // d. productId null without step advance: link cleared
        patchJson(id, "{\"expectedVersion\":\"1\",\"productId\":null}").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.productId").isEmpty())
                .andExpect(jsonPath("$.data.productAvailable").value(false))
                .andExpect(jsonPath("$.data.version").value("2"));
        JsonNode cleared = getData(PATH + "/" + id);
        assertThat(cleared.get("productId").isNull()).isTrue();
        assertThat(cleared.get("title").asString()).isEqualTo("생략 저장");
    }

    @Test void staleVersionIs409AndTheFirstSaveIsKept() throws Exception {
        String id = data(create("work-api-version-0001", "{\"workType\":\"PRINT\"}")
                .andReturn().getResponse().getContentAsString()).get("workProjectId").asString();
        JsonNode saved = data(patchJson(id, "{\"expectedVersion\":\"0\",\"title\":\"먼저 저장\"}")
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());

        patchJson(id, "{\"expectedVersion\":\"0\",\"title\":\"늦은 저장\"}").andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("VERSION_CONFLICT"))
                .andExpect(jsonPath("$.error.details.resourceType").value("WORK_PROJECT"))
                .andExpect(jsonPath("$.error.details.resourceId").value(id))
                .andExpect(jsonPath("$.error.details.currentVersion").value("1"));
        assertThat(getData(PATH + "/" + id)).isEqualTo(saved);

        patchJson(id, "{\"expectedVersion\":\"1\",\"title\":\"먼저 저장\"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.version").value("1"));
        assertThat(getData(PATH + "/" + id)).as("no-op keeps version and updatedAt").isEqualTo(saved);
    }

    @Test void invalidStepsAreRejectedAndRolledBack() throws Exception {
        long product = product("work-api-product-0003", null, "1000");
        String id = data(create("work-api-step-000001",
                "{\"workType\":\"DETAIL_PAGE\",\"productId\":\"" + product + "\"}")
                .andReturn().getResponse().getContentAsString()).get("workProjectId").asString();

        patchJson(id, "{\"expectedVersion\":\"0\",\"step\":4}").andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.error.fieldErrors[0].field").value("step"));
        patchJson(id, "{\"expectedVersion\":\"0\",\"step\":\"1\"}").andExpect(status().isBadRequest());
        patchJson(id, "{\"expectedVersion\":\"0\",\"title\":\"함께 보낸 이름\",\"step\":1}")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.error.code").value("PRODUCT_NOT_READY"));
        JsonNode unchanged = getData(PATH + "/" + id);
        assertThat(unchanged.get("title").isNull()).isTrue();
        assertThat(unchanged.get("step").asInt()).isZero();
        assertThat(unchanged.get("version").asString()).isEqualTo("0");

        jdbc.update("UPDATE product SET material = '놋쇠' WHERE product_id = ?", product);
        patchJson(id, "{\"expectedVersion\":\"0\",\"step\":3}").andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.error.code").value("WORK_STEP_INCOMPLETE"))
                .andExpect(jsonPath("$.error.fieldErrors[0].field").value("title"))
                .andExpect(jsonPath("$.error.fieldErrors[1].field").value("context"));
        patchJson(id, "{\"expectedVersion\":\"0\",\"title\":\"이름\",\"context\":\"이야기\",\"step\":3}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.step").value(3));
        patchJson(id, "{\"expectedVersion\":\"1\",\"title\":null,\"step\":0}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.step").value(0))
                .andExpect(jsonPath("$.data.title").isEmpty());
        assertThat(getData(PATH + "/" + id).get("version").asString()).isEqualTo("2");
    }

    /**
     * API 3.3 offset rule over the real JPA query: the largest supported start offset is a normal page past the
     * last one, a larger one is 422 (it used to be 500: Spring Data JPA rejects an offset beyond int before SQL).
     * The 422 comes from the query parser, before the service: with the profile row gone a request that reaches
     * the service is 503, while the offset overflow is still 422.
     */
    @Test void offsetBoundaryIsAnEmptyPageAndOffsetOverflowIs422BeforeTheDatabase() throws Exception {
        create("work-api-offset-00001", "{\"workType\":\"PRINT\"}").andExpect(status().isCreated());
        create("work-api-offset-00002", "{\"workType\":\"DETAIL_PAGE\"}").andExpect(status().isCreated());

        JsonNode boundary = getData(PATH + "?page=21474836&size=100");
        assertThat(boundary.get("items")).isEmpty();
        assertThat(boundary.get("page").asInt()).isEqualTo(21474836);
        assertThat(boundary.get("size").asInt()).isEqualTo(100);
        assertThat(boundary.get("totalElements").asString()).isEqualTo("2");
        assertThat(boundary.get("totalPages").asInt()).isEqualTo(1);
        assertThat(boundary.get("hasNext").asBoolean()).isFalse();
        assertThat(getData(PATH + "?page=2147483647&size=1").get("totalElements").asString())
                .as("offset exactly Integer.MAX_VALUE").isEqualTo("2");

        for (String query : new String[] {"?page=21474837&size=100", "?page=21474837", "?page=2147483647&size=100"}) {
            offset422(authed(get(PATH + query)));
        }
        authed(get(PATH + "?page=2147483648&size=1")).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.error.fieldErrors[0].message").value("0 이상의 페이지 번호를 입력해 주세요."));
        authed(get(PATH + "?page=21474837&size=1.0")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));

        JsonNode first = getData(PATH);
        assertThat(first.get("items")).hasSize(2);
        assertThat(first.get("totalElements").asString()).as("rejected requests changed nothing").isEqualTo("2");
        assertThat(rows()).isEqualTo(2);

        IsolatedRows.deleteAll(jdbc);
        authed(get(PATH + "?page=21474836&size=100")).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.error.code").value("INITIALIZATION_REQUIRED"));
        offset422(authed(get(PATH + "?page=21474837&size=100")));
    }

    @Test void readErrorsAndMissingProfile() throws Exception {
        authed(get(PATH)).andExpect(status().isOk()).andExpect(jsonPath("$.data.items").isEmpty());
        authed(get(PATH + "/999999999")).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("RESOURCE_NOT_FOUND"));
        authed(get(PATH + "/abc")).andExpect(status().isBadRequest());
        authed(get(PATH + "?size=0")).andExpect(status().isUnprocessableContent());
        authed(get(PATH + "?sort=createdAt")).andExpect(status().isBadRequest());

        IsolatedRows.deleteAll(jdbc);
        authed(get(PATH)).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.error.code").value("INITIALIZATION_REQUIRED"));
        create("work-api-noprofile-01", "{\"workType\":\"PRINT\"}").andExpect(status().isServiceUnavailable());
        assertThat(rows()).isZero();
    }

    @Test void oversizedBodyIs413BeforeValidation() throws Exception {
        String id = data(create("work-api-large-000001", "{\"workType\":\"PRINT\"}")
                .andReturn().getResponse().getContentAsString()).get("workProjectId").asString();
        String huge = "a".repeat(1_100_000);
        patchJson(id, "{\"expectedVersion\":\"0\",\"context\":\"" + huge + "\"}")
                .andExpect(status().isContentTooLarge())
                .andExpect(jsonPath("$.error.code").value("REQUEST_TOO_LARGE"));
        patchJson(id, "{\"expectedVersion\":\"0\",\"context\":\"" + "가".repeat(5_001) + "\"}")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.error.fieldErrors[0].field").value("context"));
        assertThat(getData(PATH + "/" + id).get("version").asString()).isEqualTo("0");
    }

    // ---- helpers ------------------------------------------------------------------------------------

    private ResultActions create(String key, String body) throws Exception {
        return authed(post(PATH).header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions patchJson(String id, String body) throws Exception {
        return authed(patch(PATH + "/" + id).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private JsonNode getData(String url) throws Exception {
        return data(authed(get(url)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    private JsonNode data(String body) {
        return mapper.readTree(body).get("data");
    }

    private long product(String key, String material, String price) {
        jdbc.update("INSERT INTO product (creator_profile_id, name, material, price, creation_idempotency_key, "
                + "creation_request_hash, created_at, updated_at) VALUES (1, '유기 그릇', ?, ?, ?, REPEAT('a', 64), "
                + "'2026-11-23 00:00:00.000000', '2026-11-23 00:00:00.000000')", material, price, key);
        return jdbc.queryForObject("SELECT product_id FROM product WHERE creation_idempotency_key = ?", Long.class, key);
    }

    private static void offset422(ResultActions actions) throws Exception {
        actions.andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.error.fieldErrors.length()").value(1))
                .andExpect(jsonPath("$.error.fieldErrors[0].field").value("page"))
                .andExpect(jsonPath("$.error.fieldErrors[0].code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.error.fieldErrors[0].message").value("조회할 수 없는 페이지 번호예요. 더 작은 페이지 번호를 입력해 주세요."))
                .andExpect(jsonPath("$.error.details").isEmpty())
                .andExpect(jsonPath("$.data").doesNotExist());
    }

    private int rows() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM work_project", Integer.class);
    }
}
