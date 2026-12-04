# AUTH-2-3 프런트엔드 인증 통합 검증 기록

## 실제 브라우저 검증 도구

| 파일 | 내용 |
| --- | --- |
| `lib.cjs` | 공용 도구와 실행 절차(머리말). 화면 가입·로그인·로그아웃, 로그인 세션을 쓰는 페이지 내 하네스, V12 격리 스키마 읽기 전용 DB 조회, 서버의 인증 요청 제한(가입 IP당 5회/분, 로그인 10회/분) 계수 |
| `onboarding-fixture.cjs` | 로그인한 세션으로 문답을 서버 API 순서대로 끝내는 픽스처(인증·소유권 경계를 우회하지 않음) |
| `auth-basics.cjs` | 가입·로그인 오류 처리(11개 시나리오): 비인증 업무 URL, 입력 검증, 중복 제출, 중복 아이디, 네트워크·서버 오류, 틀린 비밀번호, 세션 ID 교체, 인증 페이지 재접근, 새로고침, 세션 무효화 401, CSRF 403, 로그아웃 뒤 뒤로 가기, 로그인 429 |
| `account-isolation.cjs` | 계정 A·B 격리(7개 시나리오): 문답·상품 사진·작업·소개글 생성·확정, 미저장 본문과 진행 중 AI 작업이 있는 채로 로그아웃, B 로그인 뒤 화면·저장소·폴링 격리, 지연 응답 취소, A 재로그인 복구 |

두 스크립트는 `--isolated`가 있어야 실행하고, 연결된 스키마가 `ax_coaching_auth_isolated_test`가 아니면 멈춘다. 저장소에는 `playwright-core`가 없어 저장소 밖에 설치해 `PW_CORE`로 지정한다(프로젝트 의존성은 바꾸지 않음).

## AUTH-FINAL이 판단할 기존 백엔드 시험 분류 (AUTH-2-3 실측)

AUTH-2-2가 목록으로만 남긴 시험 27개 클래스(181건)를 `ax_coaching_auth_isolated_test`에서 한 번 실행했다(수정하지 않음, `integrationTest`, 2026-12-04). 저장소에는 CI 설정이 없고 문서화된 기준은 `./gradlew test`·`./gradlew integrationTest`다.

**147건 실패, 34건 통과.** 실패는 모두 아래 둘 중 하나이며, 제품 결함으로 보이는 실패는 확인되지 않았다.

1. **인증 미적용 요청(401/403)** — `AuthMockMvc`(MockMvc) 또는 `AuthHttpSession`(실서버)로 바꾸면 된다. ChoiceApi(5), OnboardingApi(8), OnboardingResultsApi(2/4), OnboardingStateApi(4), StoryAnswerApi(4/11), CreatorProfileApi(6), WorkProjectApi(9), ProductDescriptionApi(5), ProductDescriptionGenerationApi(9/10), ProductDescriptionLockTimeout(3/4), ProductDescriptionRevisionApi(5), ReviewAppliedCompatibilityApi(2), ProductDescriptionReviewApplication(1/8), ProductDescriptionFinalFlowServer(1), ProductDescriptionRevisionLockTimeoutServer(9/10), ProductDescriptionRevisionServer(10/14), ProductDescriptionServer(4/5), ContentReviewApplyLockTimeoutServer(2/3). 이 중 ChoiceApi·WorkProjectApi의 `JsonNode.get` NPE 5건은 401 본문에서 `data`를 읽다 난 것으로 보이나 하나씩 확인하지는 않았다.
2. **V12 Fixture(`ai_job.creator_profile_id` 누락, MySQL 1364)** — 직접 INSERT에 소유 프로필을 넣으면 된다. OnboardingResultsApi(2), StoryAnswerApi(7), ProductDescriptionOnboardingConcurrency(6/7), ProductDescriptionRevisionServer(3), ChoiceRepository(8/10), OnboardingStateReads(2/6), OnboardingQueryService(5/7), OnboardingResults(8/12), OnboardingService(9/13), IsolatedRows(1/2), AiJobRepository(5/7). `AiJobRepositoryMysqlTest`는 `@BeforeEach`가 온보딩 목적 작업만 지우고 "작업이 없다"고 단언하므로 앞 클래스가 남긴 작업이 있으면 7건 모두 실패하는 순서 의존도 있다(단독 실행 시 5건 실패, 2건 통과).

**통과**: ContentReviewPersistence(3/3), ProductDescriptionReviewApplication 7/8 등 인증과 무관한 서비스 단위 시험.

**인증 변환 뒤 다시 확인할 시험(제품 변경의 영향 가능성)**: AUTH-2-2가 상품·작업·문서 쓰기 앞에 잠금 없는 소유 확인을 넣었으므로, 잠금 대기 위치를 단언하는 `ProductDescriptionRevisionLockTimeoutServerMysqlTest`("review never waited at …" 3건)·`ProductDescriptionServerMysqlTest`("only 0 of 2 requests reached the product share lock" 1건)는 인증 변환 뒤에도 통과하는지 봐야 한다(지금은 401로 잠금에 닿지 못해 실패).

**별도 환경이 필요한 시험(이번에도 실행하지 않음)**: `FlywayEmptySchemaServerMysqlTest`(빈 신규 설치 스키마), `FlywayV9UpgradeMysqlTest`(`V8_UPGRADE_TEST_DB_URL`).

**이미 다른 필수 시험으로 검증한 중복 계약**: 위 1·2의 소유권·격리 계약은 `AccountIsolationServerMysqlTest`·`ContentReviewOwnershipServerMysqlTest`·실제 브라우저 검증이 다룬다. 다만 각 시험 고유의 세부 계약(오류 우선순위·동시성·SQL 순서)은 인증 변환 전까지 실행되지 않는다.

알려진 필수 실패를 남긴 채 develop 병합 가능 판정을 내리지 않는다.

## AUTH-FINAL 결과 (2026-12-04, 위 AUTH-2-3 기록은 그대로 둔다)

위 27개 클래스를 고친 뒤 같은 범위를 `ax_coaching_auth_isolated_test`에서 다시 실행했다(`integrationTest --rerun --no-daemon`, `--tests` 27개, mock 제공자, 실제 외부 AI 호출 0회). **182건 182 PASS·0 FAIL·0 SKIP**(181건 + `IsolatedRowsMysqlTest`의 새 사례 1건). 제품 코드·마이그레이션·보안 설정·프런트 변경은 없다.

| 원인(147건) | 조치 |
| --- | --- |
| 인증 미적용 MockMvc(14개 클래스) | 행 초기화 뒤 `TestAccounts.bind`로 프로필 1에 계정을 붙이고 `AuthMockMvc.login`(CSRF → 로그인 → CSRF 재조회)으로 얻은 세션을 모든 요청에 `auth.on(...)`으로 붙인다. 시험 중간에 행을 초기화하는 곳은 초기화마다 다시 로그인한다. |
| 인증 미적용 실서버(5개 클래스) | 원시 `HttpClient` 대신 서버별 `AuthHttpSession`(쿠키 저장소·세션 문맥·변경 요청의 CSRF)으로 보낸다. MockMvc로 바꾸지 않았다. |
| V12 `ai_job.creator_profile_id` 누락(14개 파일, INSERT 15곳) | 직접 INSERT에 자료의 소유 프로필(프로필 1)을 넣었다. 업그레이드 시험의 `legacyJob()`은 그대로다. |
| `AiJobRepositoryMysqlTest` 순서 의존 | 새 `IsolatedRows.deleteAiJobs`(결과·후보 → 모든 목적의 작업)로 매 시험 "작업 없음"에서 시작한다(실행 순서 강제 없음). |

인증 변환 뒤 드러난 기존 기대값 6건은 현재 계약에 맞췄다(검증 강도는 그대로, DB 불변 단언 유지): 등록되지 않은 메서드·경로는 로그인한 요청도 `403 OWNERSHIP_CHECK_REQUIRED`(전에는 핸들러 없음 404; 4건), 제작 작업의 없는 상품은 `404 RESOURCE_NOT_FOUND`(전에는 422, 숨긴 내 상품은 그대로 422; 1건), EP-RV-01 시간 초과 시험의 세 번째 잠금은 `creator_profile` 1행에서 현재 공통 게이트 `ai_job_acceptance_gate`로(1건). 잠금 대기 위치를 단언하는 `ProductDescriptionRevisionLockTimeoutServerMysqlTest`의 `work_project`·`content_document` 사례와 `ProductDescriptionServerMysqlTest`의 상품 공유 잠금 관문 시험은 인증 변환 뒤에도 그대로 통과했다(잠금 전 소유 확인은 일반 조회라 잠금 대기를 바꾸지 않음).

같은 작업에서 전체 단위 `test`의 실패 2건(`ContentReviewAcceptanceServiceTest`, 병합으로 `AiJobAcceptance.accept`에 프로필 인자가 앞에 붙었는데 대역이 콜백을 옛 색인 2에서 꺼냄)을 색인 3으로 고쳐 **1,275건 1,274 PASS·0 FAIL·1 기존 SKIP**이다.

이번에도 실행하지 않은 시험: `FlywayEmptySchemaServerMysqlTest`(빈 신규 설치 스키마 필요), `FlywayV9UpgradeMysqlTest`(`V8_UPGRADE_TEST_DB_URL` 필요). 두 시험의 파일은 이번에 바꾸지 않았고 컴파일만 확인했다. 근거는 AUTH-1-2A-R1의 V1~V12 신규 설치·AUTH-2-1의 V9 → V12 업그레이드 검증이다.
