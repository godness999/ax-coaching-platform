# AX Coaching Platform — API 명세

개정: 2026-12-04 · 상태: **A부 서버 29개 구현, 프론트 연결 develop 병합(PR #25), B부 W1(상품 소개글) 서버·프론트 develop 병합(PR #28·#29·#31·#32), W2(AI 검토·개선 제안) 계약 develop 병합(PR #33)·W2-1 저장 기반(V9·Entity·Repository) develop 병합(PR #34), W2-2(W1 서버 응답의 `REVIEW_APPLIED` 호환·검토 조회 EP-RV-02·03) develop 병합(PR #35, `b52577e`), W2-5A 프론트 응답 호환 develop 병합(PR #36, `1f0c59b`), W2-3(검토 처리 기반·제공자·결과 저장·EP-RV-01 접수) develop 병합(PR #37, `aa5ec3d`), W2-4(EP-RV-04 보류·미결정 복원, EP-RV-05 선택 제안 반영, `REVIEW_APPLIED` 생성) develop 병합(PR #38, `ac63618`), W2-5B 프론트 검토 화면 연동 develop 병합(PR #42, `8b4957b`), W2-6 실제 BAZE 검토 검증 PASS(B14.15절), W2-7 확정 상품 소개글의 결과물 목록 연동(D-RS-01에 `PRODUCT_DESCRIPTION` 포함, WU-03 결정 변경, B16장; 작업 브랜치 구현·미커밋)**(계약 내용은 아래 그대로). `origin/develop` `7723e07` 기준 A부 API 29개의 라우트가 모두 등록돼 있다: D-ON-01·02, D-PF-01·02, D-ST-01~03, D-CH-02~05, D-CP-01·02, D-PD-02·04, D-IM-02~08, D-AI-01·02, D-WK-01~04, D-RS-01(D-CH-05·D-CP-01·02·D-RS-01은 PR #20, D-ST-01의 DIRECTION 확정 해제 통합은 PR #21, D-PF-02의 문답 루트 선행 잠금(6.2절, 8.9절)은 PR #22, D-ON-01(9.1절 6단위)은 PR #23으로 develop 병합). 프론트 화면 연결(29개 전부)은 `feat/frontend-server-integration`에서 구현해 PR #25로 develop에 병합했다(병합 커밋 `15047c5`, 2026-11-25; 병합 전 격리 MySQL·서버 mock 제공자로 최종 검증). 실제 AI 제공자(BAZE Gateway, 4.1절)는 `feat/ai-provider-foundation`에서 추가해 PR #26으로 develop에 병합했다(병합 커밋 `1427a5a`, 기본 설정은 mock; 2026-11-26 격리 MySQL·합성 자료로 실호출 3회 검증: `claude-sonnet-5-5`, `https://api.baze.co/v1/gateway`, ONBOARDING_DIRECTION·BRAND_LAYER(BRAND_MISSION)·DESIGN_ITEM(DESIGN_PALETTE) 모두 SUCCEEDED, 엄격 JSON Schema 구조화 출력 사용. 나머지 BRAND 6영역·DESIGN 4항목은 자동 테스트로만 검증). 새 테이블·컬럼 없이 기존 V1~V7을 읽기 전용 REPEATABLE READ 한 스냅샷으로 읽고 잠그지 않는다. 스키마는 `db/migration`의 Flyway V1~V9이다(V8은 W1의 `content_document.work_project_id`, V9는 W2-1의 `content_review`·`content_review_suggestion`으로 PR #34로 develop 병합, B14.15절). 공통부(오류·JSON·성공 envelope·시각 형식·공백 정규화·1 MiB 본문 상한)가 있다. **B부 Writing 1차(W1, 제작 작업의 상품 소개글)** 계약은 2026-11-26 `origin/develop` `1427a5a`의 코드·V1~V7을 읽어 B13장에 정했다. W1-1(V8과 EP-WR-12·13·03 세 라우트)은 `feat/api-writing-document`에서 구현해 PR #28로 develop에 병합했다(병합 커밋 `1d0a8a9`, B13.10절 구현 상태). W1-2(직접 수정·확정)는 `feat/api-writing-revision`에서 Entity·Repository·DTO·Service·Controller 전체를 작성하고 W1-2-6 최종 통합 검증을 마친 뒤 PR #29로 develop에 병합했다(병합 커밋 `fe1c7df`, 2026-11-26, B13.10절). 목록 query의 시작 위치 상한(`page × size` ≤ 2147483647, 넘으면 422; 3.3절 목록 query 공통 규칙)은 `fix/pagination-offset-overflow`에서 D-WK-01·D-RS-01·EP-WR-06 공통으로 보완해 PR #30으로 develop에 병합했다(병합 커밋 `eabafd2`). **W1-3(AI 초안 생성 접수 EP-WR-05·이력 초안 선택 EP-WR-09, `PRODUCT_DESCRIPTION` 작업 실행·결과 적용, mock·BAZE 생성, 입력 스냅샷·`sourceChanged`, 공통 AI 접수 게이트)은 `feat/api-writing-ai-generation`에서 구현하고 W1-3-6B 최종 통합 검증을 마친 뒤 PR #31로 develop에 병합했다(병합 커밋 `a68f3ba`, B13.10절).** develop에 W1 서버 라우트 9개(EP-WR-03·05·06·07·08·09·10·12·13)가 모두 등록돼 있고 작업 상태·중단은 A부 D-AI-01·02를 그대로 쓴다. 새 마이그레이션은 없다(V1~V8 그대로). W1-4(프론트 연결)는 `feat/frontend-writing-api-integration`에서 W1-4-4까지 구현했다(develop 병합 전: 3→4 진입·재개, 4단계 본문 직접 저장, AI 초안 받기·추적·결과 반영, 기록에만 남은 초안 보기·고르기, 전체 버전 기록·과거 버전 보기, 4→5 내용 확인·5단계 확정, 6단계 활용·7단계 완료와 확정본 브라우저 내보내기·복사; 연결한 API는 EP-WR-03·05·06·07·08·09·10·12·13과 D-AI-01·02). W1-4-5-A 최종 통합·회귀 검증(mock 제공자, 실제 AI 호출 0건)은 같은 브랜치에서 마쳤고(프론트 결함 2건 수정), 상품 소개글의 실제 BAZE 생성 검증(W1-4-5-B)은 2026-11-27 같은 브랜치에서 사용자 승인 아래 실제 외부 요청 1회로 마쳤다(`claude-sonnet-5-5`, SUCCEEDED, 생성 글의 수정·확정·내보내기까지 화면으로 확인, 코드 변경 없음; B13.10절). (위 W1-4 문장은 작성 시점 기록이다.) **W1-4 전체는 PR #32로 develop에 병합됐다(병합 커밋 `00e17e6`, 2026-11-27 fetch로 확인).** **B부 Writing 2차(W2, 제작 5단계의 상품 소개글 AI 검토·개선 제안: EP-RV-01~05, `CONTENT_REVIEW` 작업, `REVIEW_APPLIED` 버전, coaching의 `content_review`·`content_review_suggestion`, Flyway V9)** 계약은 2026-11-27 `origin/develop` `00e17e6`의 코드·V1~V8을 읽어 B14장에 정했다(W2-0, `docs/align-content-review-contract`, PR #33으로 develop 병합 `2dfa86e`). W2-1(Flyway V9, coaching Entity·Repository, writing의 `REVIEW_APPLIED` 팩터리·현재·확정 포인터 확장)은 `feat/api-content-review-foundation`에서 구현·검증해 PR #34로 develop에 병합했다(`90eaf14`, B14.15절). **W2-2**(W1 서버 응답의 `REVIEW_APPLIED` 호환, coaching 검토 조회 DTO·서비스·스냅샷 읽기, **EP-RV-02 `GET /api/documents/{documentId}/reviews`·EP-RV-03 `GET /api/reviews/{reviewId}`**)는 `feat/api-content-review-query`에서 구현하고 W2-2-5 최종 통합·W1 브라우저 회귀를 거쳐 PR #35로 develop에 병합됐다(2026-12-01, `b52577e`, 스키마 변경 없음, B14.15절). **W2-5A**의 프론트 `REVIEW_APPLIED` 응답 호환·출처 표시는 PR #36으로 develop에 병합됐다(`1f0c59b`, B14.15절). W2-3은 EP-RV-01 접수·정규 스냅샷 256 KiB 초과 422 `INPUT_TOO_LARGE`·`CONTENT_REVIEW` 작업 실행·mock/BAZE 제공자·결과 검증 및 저장을 맡는다. W2-3-1~6에서 요청 DTO·스냅샷, 출력 검증, Mock·BAZE 제공자, 공통 실행기의 검토 저장과 EP-RV-01 접수를 구현했다(B14.15절). 복합 접수 경합·전역 RUNNING 한도 보정(W2-3-7A, 조정된 완료 기준에서 PASS)과 브라우저 전체 회귀·최종 통합(W2-3-7B, PASS)을 마쳤다(B14.15절). W2-3은 PR #37로 develop에 병합됐다(`aa5ec3d`, 2026-12-04 fetch로 확인; 이 문단의 W2-3 ‘병합 전’ 표현은 작성 시점 기록). **W2-4는 `feat/api-content-review-application`에서 구현해 W2-4-7 최종 검증을 마쳤고(W2-4-1~7, B14.15절 ‘W2-4 구현 및 최종 검증’) develop 병합 전·미커밋이며 병합은 사용자가 요청할 때만 한다.** 프론트 검토 화면 실제 연동(W2-5B), 최종 통합 및 승인 범위 실제 BAZE 검증(W2-6)이 남았다. W2-4 병합 시 선행 응답 호환 규칙은 B14.14절을 따른다.

## 0. 문서 구성과 기준

| 구분 | 내용 |
| --- | --- |
| 기준 코드 | `origin/develop` `7a15d8d94786b40ce45213c7a81466d16ce2951a`(2026-11-22 fetch, PR #12 병합). 작업 브랜치 `docs/align-depth-api-erd`의 HEAD와 같다. |
| 조사 방법 | 위 커밋의 `frontend/src` 소스를 정적으로 추적했다. 앱·백엔드·DB·AI를 실행하지 않았다. 당시 백엔드는 `BackendApplication.java`와 빈 `db/migration`뿐이며 업무 컨트롤러가 없었다(현재 구현 현황은 머리말). |
| A부(0~10장) | **DEPTH 1차 연결 계약.** 현재 React가 브라우저에 저장하며 실제로 동작하는 기능과 모의 생성 기능을 서버로 옮기기 위한 계약이다. |
| B부(B1~B14장) | **후속 계약.** 2026-11-03 작성한 상품 소개글·진단·검토·펀딩·SNS·고객 반응 계약을 보존한다. A부와 겹치는 프로필·상품·사진·AI 계약은 A부로 대체했고 해당 위치에 표시했다. A부와 즉시 호환되지 않는 부분은 B1절에 표시했다. 첫 구현 범위인 상품 소개글(W1)은 B13장에서 실제 코드 기준으로 다시 정했고 W1 범위에서는 B13장이 B4~B9장보다 우선한다. 두 번째 범위인 상품 소개글 AI 검토·개선 제안(W2)은 B14장에서 정했고 W2 범위에서는 B14장이 B3·B5~B9장의 검토 계약보다 우선한다(W1 계약은 B14.9절의 호환 확장만). |
| 저장 구조 | [ERD.md](ERD.md). 화면 기준은 [frontend/DESIGN.md](../frontend/DESIGN.md). |

우선순위: 사용자 확정 요구사항 → 현재 develop의 실제 동작 → `docs/reference/depth-2026-11-19/`(화면·흐름 참고) → 기존 문서. 참고 원본에만 있고 React에서 비활성인 기능은 A부에 넣지 않았다(2.3절).

# A부. DEPTH 1차 연결 계약

### feat/auth 계정 기반 전환 범위

- A부의 ID=1 설명은 기존 단일 창작자 구현의 기준이다. 계정 전환 업무 경로는 `OwnedApiRoutes`의 메서드·경로 허용 목록을 따른다. 미인증은 `401 AUTHENTICATION_REQUIRED`, 세션 문맥 불일치는 `409 SESSION_CONTEXT_CHANGED`, 인증된 미전환 경로는 `403 OWNERSHIP_CHECK_REQUIRED`다. 격리 MySQL 통합 검증 전 외부 공개·배포를 금지한다.
- ID는 10진 문자열이며 인증 성공과 실패는 공통 JSON envelope 및 `Cache-Control: no-store`를 사용한다. 아이디는 앞뒤 공백 제거 후 ASCII 영문·숫자·밑줄·하이픈 4~32자로 검사하여 소문자로 정규화한다. 비밀번호는 공백을 유지하고 유니코드 코드 포인트 15~128자로 검사한다. 가입에만 비밀번호 재확인을 받고 Argon2id 해시를 저장한다.

| 인증 경로 | 요청과 성공 `data` | 업무 오류 |
| --- | --- | --- |
| `GET /api/auth/csrf` | 익명 허용. `200`, `headerName`·`token` | |
| `POST /api/auth/signup` | `loginId`·`password`·`passwordConfirmation`. `201`, `accountId`·`loginId`·`creatorProfileId`. 로그인 세션은 별도 발급 | `422 VALIDATION_FAILED`, `409 LOGIN_ID_TAKEN`, `409 ALREADY_AUTHENTICATED` |
| `POST /api/auth/login` | `loginId`·`password`. `200`, 가입 응답 필드 및 `sessionContext` | `401 INVALID_CREDENTIALS`, `409 ALREADY_AUTHENTICATED` |
| `GET /api/auth/me` | 세션으로 조회. `200`, 로그인과 같은 `data` | `401 AUTHENTICATION_REQUIRED` |
| `POST /api/auth/logout` | 세션과 `X-Session-Context`. `200`, `loggedOut: true` | `401 AUTHENTICATION_REQUIRED`, `409 SESSION_CONTEXT_CHANGED` |

Spring Security의 서버 세션은 30분 유휴 만료다. 로그인 시 세션 ID를 교체하고 로그아웃 시 세션과 인증을 폐기한다. 변경 요청은 JSON·multipart 모두 발급된 CSRF 헤더를 사용한다. 토큰 누락·불일치는 `403 CSRF_INVALID`다. 로그인·로그아웃 직후에는 CSRF를 다시 조회한다. `/me`는 문맥 복구에 사용할 수 있고 로그아웃과 업무 API는 `X-Session-Context`를 검증한다. 가입·로그인은 프로세스 내 60초 창에서 접속원별 각각 5·10회, 로그인 아이디별 5회, 전역 합계 60회를 허용한다. 제한 오류는 `429 AUTH_RATE_LIMITED`와 `Retry-After`를 반환한다.

업무 API는 인증 주체의 프로필로 조회·잠금·변경 범위를 제한한다. 다른 소유자의 자원 ID는 존재하지 않는 ID와 같이 404이며, 제작 작업에서 선택한 상품이 없거나 현재 프로필 소속이 아니어도 같은 404다. 유효한 업무 URL과 응답 DTO는 기존과 같다. 사진 파일은 `Cache-Control: no-store`로 응답한다. 상품·제작·AI 멱등 조회는 프로필별, 사진 업로드는 상품별이다.

AI 접수의 전역 게이트는 `ai_job_acceptance_gate`의 한 행을 잠근다. 문답 루트 또는 제작 작업·문서 잠금을 먼저 얻는 기존 순서와 전역 한도를 유지한다. AUTH-1-2A부터 실행 예약(4.2절 전역 실행 한도)도 같은 행을 잠그며(작업 행 → 게이트), 특정 계정의 `creator_profile` 행을 전역 게이트로 쓰지 않는다. 멱등 키는 프로필 범위, 미완료·60초·RUNNING 한도는 모든 계정의 합산이다. 비동기 실행·적용에는 저장된 `ai_job.creator_profile_id`를 전달하고 대상 소속을 확인한다. 진단·구성 제안은 통합 시 같은 규칙으로 검증하고 해당 메서드·경로를 개별 등록한다.

기존 V9 설치의 업그레이드(AUTH-2-1): V10~V12는 기존 프로필 ID와 업무 자료를 보존하고 AI 작업에 소유 프로필을 채우지만, 기존 프로필에 로그인 계정을 만들지 않는다. 따라서 업그레이드 직후 기존 자료(프로필 1)는 어떤 계정으로도 보이지 않고, 새 가입은 새 프로필(AUTO_INCREMENT)로 시작하며 기존 상품·문서·검토·결과물이 보이지 않는다(대표 V9 자료로 실서버 확인). 기존 자료를 어느 계정에 귀속할지는 정해지지 않았다. 운영 DB 적용 전에는 쓰기를 멈추고 백업한 뒤 읽기 전용 사전 검사(`docs/verification/auth-upgrade/v9-to-v12-preflight.sql`)가 0행인지 확인한다. V10은 문장마다 커밋되는 DDL이라 이후 단계가 실패하면 부분 적용 상태로 남으며, 복구는 백업 복원이다(Flyway repair·clean·이력 수정을 쓰지 않는다).

계정별 격리(AUTH-2-2, 실제 가입 계정 A·B, 실서버·세션·CSRF, V12 격리 MySQL): 소유 판단은 항상 세션 주체의 프로필이며 요청 본문의 프로필 값을 받지 않는다. 프로필·문답·후보·정리 확인·결과물, 상품·사진 파일, 제작 작업·상품 소개글·버전, AI 작업에서 남의 ID(혼합 ID 포함)는 없는 ID와 같은 404이고 남의 행·파일을 바꾸거나 내용을 보이지 않는다. 쓰기 경로는 잠금 조회 전에 소유를 확인한다: 프로필 조건을 붙인 `FOR UPDATE`·`FOR SHARE`만으로는 InnoDB가 PK 행 잠금을 먼저 기다리므로, 남의 행이 잠겨 있으면 남의 요청이 기다렸다(D-AI-02는 AUTH-1-2B, D-PD-04 상품 수정·사진 변경(자기 상품+남의 사진)·D-WK-02/04의 남의 상품·D-WK-04 작업 수정·EP-WR-12 문서 준비·D-CH-03/04 후보 선택·편집은 AUTH-2-2에서 확인·수정). 소유 확인은 별도 읽기 전용 트랜잭션의 일반 조회이고(소유자는 바뀌지 않으므로 낡지 않음), 쓰기 트랜잭션은 기존 잠금 순서와 같은 조건의 잠금 조회로 다시 확인한다. 항목이 없는 프로필의 후보 요청은 기존대로 503 `INITIALIZATION_REQUIRED`다. 인증 요청 제한은 JVM 메모리의 고정 1분 창이다(IP당 가입 5회·로그인 10회, 로그인 아이디당 5회, JVM 전체 60회; 초과 429 `AUTH_RATE_LIMITED`와 `Retry-After`). 서버 프로세스마다 따로 세므로 여러 JVM을 띄우면 실제 허용 횟수는 JVM 수만큼 늘어난다. 프로필 1·문답 기본 행을 만드는 서버 시작 초기화(`CreatorProfileInitializer`·`OnboardingInitializer`)는 Spring 프로필 `isolated`(통합 시험)에서만 실행된다(AUTH-2-3 확인: 일반 기동 로그 `No active profile set`, develop에서는 항상 실행되던 것을 AUTH-1-1 병합이 제한했다). 일반 개발·배포 기동은 계정 없는 프로필을 만들지 않으며, 신규 프로필은 가입(`SignupOnboardingInitializer`)만 만든다. 업그레이드한 V9 DB의 기존 프로필 1은 그대로 남고 어느 계정에도 연결되지 않는다(AUTH-2-1: 기존 자료의 계정 귀속 미정).

인증 통합 최종 정합화(AUTH-FINAL, 2026-12-04, `feat/auth-integration` 미커밋 병합 위, 제품 코드·스키마·보안 설정·프런트 변경 없음): AUTH-2-3에서 147건이 실패한 기존 백엔드 시험 27개 클래스를 실제 로그인 세션(MockMvc `AuthMockMvc`, 실서버 `AuthHttpSession`)과 V12 소유 프로필 픽스처로 고쳐 같은 범위가 V12 격리 스키마에서 182건 모두 통과했다(새 사례 1건 포함). 전체 단위 `test` 1,275건 1,274 PASS·1 기존 SKIP이다. 인증 체인에서 확인된 계약은 다음과 같다: 로그인한 요청이라도 `OwnedApiRoutes`에 없는 메서드·경로는 디스패처 전에 `403 OWNERSHIP_CHECK_REQUIRED`이고(인증 전의 핸들러 없음 404를 대신함), 제작 작업에서 없거나 남의 상품은 `404 RESOURCE_NOT_FOUND`, 숨긴 내 상품은 422다. 전체 `integrationTest`는 다시 실행하지 않았고, `FlywayEmptySchemaServerMysqlTest`(빈 신규 설치 스키마)·`FlywayV9UpgradeMysqlTest`(V8 업그레이드 스키마)는 별도 환경이 없어 실행하지 않았다(근거: AUTH-1-2A-R1 신규 설치, AUTH-2-1 V9 → V12 업그레이드). 기록은 `docs/verification/auth-frontend/README.md`에 있다.

W2 검토(AUTH-1-2B): EP-RV-01~05의 다섯 메서드·경로(`POST`·`GET /api/documents/{documentId}/reviews`, `GET /api/reviews/{reviewId}`, `PATCH /api/reviews/{reviewId}/suggestions/{suggestionId}`, `POST /api/reviews/{reviewId}/apply`)를 `OwnedApiRoutes`에 개별 등록했다(세션·`X-Session-Context` 필수, 변경 요청은 CSRF 필수, `permitAll`·하위 경로 허용 없음). 이 다섯 경로는 경로 변수에 숫자 정규식을 두지 않아, 형식이 잘못된 경로 ID(`abc`, `-1`, `01`, 범위 밖)는 B14 계약대로 컨트롤러의 400 `INVALID_REQUEST`다. AUTH-2-2부터 A부·W1 경로도 같은 방식으로 등록해(숫자·코드 정규식 제거) 형식이 잘못된 ID·경로 코드는 3.4절대로 400이다. 소유 확인은 모두 잠금 전에 한다: EP-RV-01은 별도 읽기 전용 트랜잭션의 프로필 범위 W1 문서 조회(타인·없는 문서 404) 뒤 기존 잠금 순서(`work_project` 공유 → `content_document` → 게이트)이고, EP-RV-03·04·05는 검토 → 원문 버전의 문서를 프로필 범위로 확인(EP-RV-04·05는 별도 읽기 전용 트랜잭션, EP-RV-05는 고른 제안 전부가 그 검토 소속인지도 확인)한 뒤에만 제안·문서를 잠근다. 따라서 다른 계정의 문서·검토·제안 ID, 다른 계정의 제안을 섞은 반영은 그 행이 잠겨 있어도 기다리지 않고 없는 ID와 같은 404이며 어떤 행도 바꾸지 않는다. 검토 상세·반영은 검토 작업의 소유 프로필이 문서 소유 프로필과 다르면 데이터 불일치(500)로 멈춘다. 워커는 HTTP 주체가 아니라 저장된 작업 소유 프로필로 대상 문서를 다시 찾으므로, 소유자가 어긋난 작업의 결과는 저장되지 않는다(`RESULT_SAVE_FAILED`).

## 1. 서비스 범위와 기본 규칙

- 공방 한 곳·창작자 한 명의 전용 서비스다. 회원가입·로그인·JWT·관리자·권한·공방 전환 API는 없다. 서버가 `creatorProfileId="1"`을 사용하며 요청에서 창작자 ID를 받지 않는다.
- React/JavaScript/Vite/BrowserRouter 프론트, Java 21/Spring Boot/JPA/MySQL 백엔드를 유지한다. 기준 경로는 `/api`이며 `/api/v1`을 쓰지 않는다. Vite가 `/api`를 백엔드로 프록시한다.
- 저장 완료는 DB 커밋 성공이다. 커밋 전에 성공 응답을 보내지 않는다. localStorage·IndexedDB 저장을 서버 저장으로 대신하지 않는다.
- 로그인 부재가 쓰기 API의 무제한 공개를 뜻하지 않는다. 배포 접근 범위(전용 기기·허용 네트워크)는 배포 계층에서 정한다.
- 구현하지 않은 라우트는 등록하지 않고 404다. 성공 더미 응답을 만들지 않는다.
- 완료 사용자의 루트(`/`) 진입은 항상 `/work`다. 서버는 완료 여부(`status.complete`)만 판정하고 프론트 경로를 저장·반환하지 않는다. **마지막 관리 주소를 저장·복원하는 API는 만들지 않는다.** 관리 주소의 직접 접근·새로고침 유지, 미완료 사용자의 관리 주소 차단은 프론트 가드 규칙(DESIGN.md)을 그대로 따른다.

## 2. 화면 → API → 테이블 대응

<a id="depth-impact"></a>

구분: **동작**(현재 브라우저 저장으로 동작, 서버 연결 대상) · **모의 생성**(현재 `services/mock`의 템플릿, 서버에서 결정적 조합 또는 AI 작업으로 대체) · **계산**(저장하지 않고 조회 때 계산) · **비활성**(버튼만 있고 동작 없음, 후속). 소스 경로는 `frontend/src/` 기준이다.

### 2.1 문답

| 화면·동작 | 구분 | 근거 소스 | API | 테이블 |
| --- | --- | --- | --- | --- |
| 루트 진입·완료 판정·관리 가드·재개 | 계산 | `app/questionRoutes.js`(`getEntryPath`, `resolveQuestionLocation`, `getResumePath`), `app/onboardingModel.js`(`flowComplete`, `stageReady`, `checkpointAccepted`) | D-ON-01의 `status` | 영속 컬럼 없음(8.2절) |
| 마지막 문답 주소·단계별 세부 위치·브랜드 안내 확인 | 동작 | `app/onboardingState.js`(`rememberQuestionPath`), `pages/questions/ChoiceItemsPage.jsx`(`BrandIntro` `introSeen`) | D-ON-02 | `onboarding_progress` |
| 작가 소개 필수 2·선택 6화면, 지도 지역 코드 | 동작 | `pages/questions/AboutQuestionPage.jsx`, `app/questionContent.js`(`aboutRequiredFields`, `aboutOptionalSteps`), `components/questions/RegionMap.jsx` | D-PF-02 | `creator_profile` |
| 처음 이야기 5문답의 답·추가 설명·건너뛰기 | 동작 | `pages/questions/StoryQuestionPage.jsx`, `onboardingState.js`(`updateAnswers`: 답이 바뀌면 첫 방향 확정 해제) | D-ST-01 | `story_answer`, `choice_item`(DIRECTION 확정 해제) |
| 답변 정리(‘내용 정리하기’) | 모의 생성 → 결정적 조합 | `services/mock/onboardingMockService.js`(`storySummary`) | D-ST-02 | `story_answer.summary_text` |
| 생각을 꺼내는 질문(‘무엇부터 적을지 모르겠어요’, 1~3번) | 모의 생성 → 고정 문구 | `onboardingMockService.js`(`storyFollowup`) | D-ST-03 | `story_answer.followup_text` |
| 첫 방향 3안·브랜드 7영역 3안·디자인 5항목 3안 생성, 다시 준비 | 모의 생성 → AI 작업(서버 mock 또는 BAZE 제공자, 4.1절) | `onboardingMockService.js`(`firstDirections`, `brandCandidates`, `designCandidates`), `app/MockJobProvider.jsx`, `services/mock/mockJobRunner.js`, `components/questions/JobDialog.jsx` | D-CH-02, D-AI-01, D-AI-02 | `ai_job`, `choice_candidate`, `choice_item` |
| 후보 선택·후보별 편집·확정 | 동작 | `components/questions/ChoiceStep.jsx`, `onboardingModel.js`(`selectChoice`, `editChoice`, `choiceText`), `ChoiceItemsPage.jsx`(`confirm`), `StoryQuestionPage.jsx`(`onConfirm`) | D-CH-03, D-CH-04, D-CH-05 | `choice_item`, `choice_candidate`, `content_document`, `content_revision` |
| 다섯 단계 정리 생성·확인, 답 변경 후 다시 확인 | 모의 생성 → 결정적 조합 + 동작 | `pages/questions/CheckpointPage.jsx`, `onboardingMockService.js`(`buildCheckpointSections`), `onboardingModel.js`(`checkpointSignature`) | D-CP-01, D-CP-02 | `onboarding_checkpoint`, `content_document`, `content_revision` |
| 완료 화면 요약·견본 | 계산 | `pages/questions/CompletePage.jsx`, `components/questions/BrandSample.jsx` | D-ON-01 | 위 테이블 읽기 |

### 2.2 상품·사진·제작·결과물

| 화면·동작 | 구분 | 근거 소스 | API | 테이블 |
| --- | --- | --- | --- | --- |
| 새 상품 준비(작품·재료 답으로 이름·소재 미리 채움) | 동작 | `pages/questions/ProductQuestionPage.jsx`(`ProductStart.onCreate`) | D-PD-02 | `product` |
| 상품 기본(이름·소재·가격)·선택 상세(크기·제작 방식·소개) 임시 저장 | 동작 | `ProductQuestionPage.jsx`(`ProductBasic`, `ProductDetail`) | D-PD-04 | `product` |
| 상품 순서·대표 상품 | 계산 | `onboardingModel.js`(`primaryProduct`: 만든 순서에서 기본 정보가 준비된 첫 상품, 없으면 첫 상품) | D-ON-01 `primaryProductId` | `product.created_at` |
| 사진 선택(한 번에 최대 5장, 일부 실패 허용) | 동작 | `ProductQuestionPage.jsx`(`ProductPhotos.upload`), `app/photoAssetStorage.js`(`storePhotoFiles`) | D-IM-02(파일마다 1회, 상품당 현재 사진 10장) | `product_image`, 파일 저장소 |
| 사진 보기 | 동작 | `photoAssetStorage.js`(`usePhotoUrl`), `components/questions/PhotoImage.jsx` | D-IM-03 | `product_image` |
| 사진 바꾸기(같은 사진 칸 유지, 검수 초기화) | 동작 | `pages/questions/ProductPhotoPage.jsx`(`replace`) | D-IM-04 | `product_image`, `product_image_original`(교체 전 원본 기록) |
| 바꾸고 싶은 분위기·배경 분리 요청·합성 요청안 3개·요청안 선택 | 모의 생성(요청안 미리보기) | `ProductPhotoPage.jsx`(`view === 'request'`), `onboardingMockService.js`(`photoCutoutRequest`, `photoComposeRequests`) | D-IM-05, D-IM-06, D-IM-07 | `product_image` |
| 원본 검수 5항목·검수한 원본 저장 | 동작 | `ProductPhotoPage.jsx`(`view === 'review'`), `questionContent.js`(`photoChecks`) | D-IM-05, D-IM-08 | `product_image` |
| 대표 사진 | 계산 | `onboardingModel.js`(`productPhoto`: 검수한 사진 우선, 없으면 첫 사진) | `Product.primaryImageId` | 계산 |
| 제작 새 작업(결과물 4종) 최초 저장·중복 방지 | 동작 | `pages/work/WorkNewPage.jsx`, `app/workDraftModel.js`(`createWorkDraft`, `sameWorkCreation`), `app/workDraftState.js`(`create`) | D-WK-02 | `work_project` |
| 0~3단계 저장·단계 검증·재개·충돌 | 동작 | `pages/work/WorkProjectPage.jsx`(`persist`, `goNext`, `goBack`, `saveNow`), `workDraftModel.js`(`workStepError`), `workDraftState.js`(`save`) | D-WK-03, D-WK-04 | `work_project` |
| 제작 목록·모든 작업(만든 순서의 역순) | 동작 | `pages/WorkPage.jsx`, `pages/WorkLibraryPage.jsx`, `workDraftModel.js`(`sortWorkDrafts`) | D-WK-01 | `work_project` |
| 미저장 입력의 탭별 임시 보관 | 동작(브라우저 유지) | `app/workDraftRecovery.js` | 없음 | 없음(sessionStorage) |
| 확정 결과물·출처별 버전·같은 본문 반복 확정 | 동작 | `onboardingModel.js`(`recordResult`, `latestResult`: 출처 `source`로 버전을 잇고 `type`은 목록 분류 라벨), `pages/management/ResultsPage.jsx`(`type` 필터), `pages/management/WorkshopPage.jsx`, `app/studioModel.js`(`brandStatus`) | D-RS-01(기록은 D-CH-05·D-CP-02) | `content_document`(출처 8종, 8.5절), `content_revision` |
| 버전별 TXT·HTML·SVG·PNG·ZIP·PDF 인쇄·복사 | 동작(브라우저) | `services/exportService.js`, `components/questions/ExportDialog.jsx` | 없음(D-RS-01 본문 사용) | 없음 |
| 관리 화면 읽기(공방 보드·제작 첫 화면·상품) | 계산 | `app/studioModel.js`, `WorkshopPage.jsx`, `pages/WorkPage.jsx`, `pages/management/AssetProductsPage.jsx` | D-ON-01, D-WK-01, D-RS-01 | 위 테이블 읽기 |

삭제·재정렬: 현재 화면에는 상품·사진·제작 작업·결과물의 삭제, 숨김, 순서 변경 동작이 없다(`grep` 기준 해당 핸들러 없음). 따라서 A부는 삭제·재정렬 API를 두지 않는다. 기존 사진 순서 변경·제거(B부 EP-IM-04·05)와 상품 숨김(EP-PD-06)은 후속이다.

### 2.3 비활성 화면(계약 없음, 후속)

| 비활성 동작 | 근거 소스 |
| --- | --- |
| 제작 ‘구성 제안 받기’, 4~7단계(본문 작성·확인·활용·완료), ‘상품 정보 보완하기’, ‘상품 등록하기’. 4~5단계의 상품 소개글은 B13장에 계약(서버 W1-1~3 구현, 화면 연결은 W1-4-2-3까지 4단계 본문·초안 받기·결과 반영·이력 초안 고르기 구현, 5~7단계 확인·확정·활용은 미구현) | `pages/work/WorkProjectPage.jsx`, `pages/management/AssetProductsPage.jsx` |
| 발행 캘린더 일정 등록·게시물·문자 작성·승인 | `pages/management/PublishingPage.jsx`, `ApprovalsPage.jsx` |
| 판매·채널 연결·고객 반응 정리 | `SalesPage.jsx`, `ChannelsPage.jsx` |
| 공고·사업 서류 | `OpportunitiesPage.jsx`, `DocumentsPage.jsx` |
| 공방 자료 백업, 게시물 만들기 | `WorkshopPage.jsx` |
| 선택 결과물 ZIP·내보내기 이력 | `ResultsPage.jsx` |
| 상세·편집·요금·문의·펀딩 준비 중 화면 | `StudioPreparationPage.jsx`, `app/navigation.js`(`preparationPages`) |

<a id="depth-onboarding"></a>

### 2.4 브라우저 저장소의 역할 변화

| 현재 저장 | 내용 | 서버 연결 후 |
| --- | --- | --- |
| localStorage `ax-coaching-platform:depth:onboarding` v2 | 문답 단계·답·후보·편집·확정·정리 확인·위치·결과 기록, `mode`·`managementPath` | 성공 저장본은 서버(A부)가 소유한다. 키는 지우거나 덮어쓰지 않고 업무 자료로 읽지 않는다(1차 반입 없음, 10장). `mode`·`managementPath`는 서버로 옮기지 않는다. |
| IndexedDB `ax-coaching-platform-depth` `photo-assets` | 사진 원본 Blob | 서버 파일 저장소(D-IM-02)가 소유한다. 브라우저 DB는 지우지 않는다. |
| IndexedDB `ax-coaching-platform-depth-work` | 제작 초안 `{ version: 1, works }` | `work_project`가 소유한다. 브라우저 DB는 지우지 않는다. |
| sessionStorage `…:work-draft-recovery:<작업 ID>` | 저장하지 않은 제작 입력(탭별) | **유지한다.** 키의 작업 ID는 서버 ID, `baseRevision`은 서버 `version`으로 바꾼다. 문답 입력도 저장 대기 중인 값은 같은 방식(탭별 임시 보관)으로 다룬다(DESIGN.md). |
| BroadcastChannel `…:work-drafts` | 다른 탭에 다시 읽기 신호 | 유지할 수 있다. 서버 409가 최종 충돌 판정이다. |

## 3. 공통 요청·응답 계약

### 3.1 자료형과 필드 이름

| 항목 | 계약 |
| --- | --- |
| JSON | UTF-8, `application/json`. 필드명 camelCase, 코드값은 대문자 문자열 |
| ID·version | 10진 문자열. ID는 1~9223372036854775807, version은 0~9223372036854775807. 선행 0·부호·소수·지수 표기 금지 |
| 금액 | 원화 정수 10진 문자열(`Money12`: 0~999999999999). 콤마·₩·음수·소수점 금지. null은 미입력 |
| 정수 | `sortOrder`, `step`, `candidateNo`, `activityYears`, `version`(결과물 버전 번호) 등은 JSON integer |
| 시각 | UTC ISO 8601, 예: `2026-11-22T05:10:00.000000Z`. 서버 시각(createdAt 등)은 요청에서 받지 않는다. 화면은 Asia/Seoul로 표시 |
| null·공백 | nullable 텍스트는 공백만 있으면 null로 정규화한다. 그 밖의 앞뒤 공백·줄바꿈은 저장·조회·내보내기에서 바꾸지 않는다. 예외: 후보 편집문(`editedText`)은 빈 문자열을 ‘비운 편집’으로 보존한다(3.7절) |
| Boolean | true/false만 허용 |

요청에 허용하지 않은 필드, 읽기 전용 필드, 중복 JSON 키는 400 `INVALID_REQUEST`다. PATCH는 **생략=유지, null=nullable 필드 비우기**이며 `expectedVersion`만 보낸 빈 변경은 422 `EMPTY_PATCH`다. 최종 병합 상태를 검증한다.

### 3.2 길이·크기 상한

| 값 | 상한 |
| --- | --- |
| VARCHAR(n) 대응 입력 | n UTF-16 코드 단위 이하(DTO 표에 명시) |
| 일반 TEXT 입력(답변·설명·작업 이야기 등) | 5,000 UTF-16 코드 단위, UTF-8 60,000바이트 이하 |
| JSON 요청 본문 | UTF-8 1 MiB 이하, 초과는 413 `REQUEST_TOO_LARGE` |
| AI `inputSnapshot` | UTF-8 256 KiB 이하, 초과는 422 `INPUT_TOO_LARGE` |
| 사진 파일 | 요청당 1개, 5 MiB 이하, JPEG/PNG/WebP. 서버가 실제 형식·디코딩(최대 40메가픽셀, 각 변 10,000px)을 검사. SVG/GIF 제외 |
| 사진 multipart 전체 | 6 MiB 이하 |
| 사진 수 | **상품당 현재 사진 최대 10장**(`product_image` 행 수, U-02 결정). 파일 선택 1회 최대 5장은 프론트 화면 제한이며 서버는 요청당 1장을 받는다(5장 선택 = 최대 5회 전송). 교체 전 보관 원본(`product_image_original`)은 10장에 세지 않고, 교체는 현재 사진 수를 늘리지 않는다. 동시 업로드의 상한 보장은 6.7절 |

긴 입력은 조용히 잘라 저장하지 않는다. 현재 프론트 입력에는 길이 상한이 없으므로 연결 작업에서 같은 상한을 입력 필드에 적용한다(12장 U-04, 결정).

### 3.3 성공 envelope와 목록

```json
{
  "data": {"workProjectId": "31", "version": "0"},
  "meta": {"requestId": "req_01J_EXAMPLE", "replayed": false}
}
```

위 data는 축약 예시다. 실제 응답은 7장 DTO의 모든 필드를 포함하며 nullable 필드는 null로 내려보낸다. `meta.replayed`는 멱등 키 재전송 응답에서만 true이고 나머지는 false다. 201은 `Location`에 만든 자원의 `/api/...` 경로, 202는 `/api/ai-jobs/{jobId}`를 담는다. 이미지 파일 응답은 envelope를 쓰지 않는다.

`Page<T>`는 `{ items, page, size, totalElements(10진 문자열), totalPages, hasNext }`다. page 기본 0, size는 엔드포인트별 기본·상한을 따른다. 정렬은 엔드포인트마다 고정하며 임의 sort 필드를 받지 않는다.

<a id="list-query"></a>

**목록 query 공통 규칙**(D-WK-01·D-RS-01·EP-WR-06, 공통 파서 `global/web/ListQueryParameters`). 앞 단계에서 오류가 나면 뒤 단계는 판정하지 않는다.

1. 엔드포인트에 없는 파라미터(`sort` 등)·같은 파라미터 반복, 엔드포인트별 코드·불리언 값의 형식 오류 → 400 `INVALID_REQUEST`.
2. `page`·`size`가 정수 형식이 아님(`+1`·`01`·`-0`·`1.0`·`1e2`·빈 값·앞뒤 공백) → 400 `INVALID_REQUEST`.
3. 각 값의 범위: `page` 0~2147483647, `size` 1~엔드포인트 상한. 벗어난 값을 모두 모아 422 `VALIDATION_FAILED`(`fieldErrors[].field`=`page`·`size`, 메시지 ‘0 이상의 페이지 번호를 입력해 주세요.’·‘1~{상한} 사이의 개수를 입력해 주세요.’).
4. `page`·`size`가 각각 유효할 때만 시작 위치 `page × size`(64비트 정수로 계산해 곱셈 오버플로 없음)가 2147483647(`Integer.MAX_VALUE`) 이하인지 본다. 넘으면 422 `VALIDATION_FAILED`, `fieldErrors`는 `[{"field": "page", "code": "VALIDATION_FAILED", "message": "조회할 수 없는 페이지 번호예요. 더 작은 페이지 번호를 입력해 주세요."}]` 하나, `details: {}`이며 DB를 조회하지 않는다(프로필 행이 없어도 503보다 이 422가 먼저다).

상한 안에서 데이터가 없는 페이지(마지막 페이지 뒤 포함)는 200 `items: []`이고 `page`·`size`는 요청값, `totalElements`·`totalPages`·`hasNext`는 실제 값이다. 예: size 100이면 page 21474836(시작 위치 2147483600)까지 200, 21474837부터 422; size 20이면 107374182까지; size 1이면 2147483647까지. 서버는 page·size를 상한값으로 바꾸거나 줄이지 않는다. 엔드포인트별로 다른 시작 위치 규칙을 두지 않는다. (보완 전에는 이 경우 Spring Data JPA가 쿼리를 만들 때 시작 위치를 int로 바꾸지 못해 SQL 실행 전에 500 `INTERNAL_ERROR`였다. 2026-11-26 보완)

**빈 목록과 조회 실패를 구분한다.** 정상 빈 목록은 200과 `items: []`다. DB 장애·초기화 누락은 503(`SERVICE_UNAVAILABLE`, `INITIALIZATION_REQUIRED`), 그 밖은 500이다. 프론트는 오류 응답·네트워크 실패를 빈 목록이나 신규 사용자로 해석하지 않는다(DESIGN.md).

### 3.4 오류 envelope와 상태 코드

```json
{
  "error": {
    "code": "VERSION_CONFLICT",
    "message": "다른 곳에서 먼저 저장했어요. 최신 내용을 확인해 주세요.",
    "fieldErrors": [],
    "details": {"resourceType": "WORK_PROJECT", "resourceId": "31", "currentVersion": "4"}
  },
  "meta": {"requestId": "req_error_example", "replayed": false}
}
```

`fieldErrors` 항목은 `{field, code, message}`다. SQL·스택·파일 저장 키·외부 AI 오류 원문·비밀키를 응답하지 않는다. 해당 없으면 `fieldErrors: []`, `details: {}`다.

| HTTP | code | 상황 |
| --- | --- | --- |
| 400 | INVALID_REQUEST | 파싱·자료형 오류, 알 수 없는·읽기 전용 필드, 중복 키, 잘못된 ID·경로 코드, 멱등 키 누락·형식 오류, JSON을 받지 않는 `Accept`(406 대신. 오류 본문은 항상 JSON) |
| 404 | RESOURCE_NOT_FOUND | 자원 없음, 부모·자식 관계 불일치(다른 상품의 사진, 다른 항목의 후보), 등록하지 않은 경로와 경로에 구현하지 않은 메서드(405 대신, 1장 ‘구현하지 않은 라우트는 404’) |
| 409 | VERSION_CONFLICT | `expectedVersion`·`expectedProductVersion` 불일치 |
| 409 | IDEMPOTENCY_KEY_REUSED | 같은 멱등 키로 다른 요청 |
| 409 | AI_JOB_IN_PROGRESS | 같은 후보 항목에 진행 중인 생성 작업이 있음(`details.aiJobId`) |
| 409 | CANDIDATE_NOT_CURRENT | 지금 보이는 후보 묶음이 아닌 과거 후보를 선택·편집 |
| 409 | CHECKPOINT_INPUT_CHANGED | 정리를 만든 뒤 입력이 바뀌어 확인할 수 없음(`details.currentInputHash`) |
| 409 | CHECKPOINT_NOT_BUILT | 정리가 아직 없음 |
| 409 | RESOURCE_ARCHIVED | 숨긴 상품에 쓰기(후속 숨김 기능 도입 후) |
| 413 | FILE_TOO_LARGE, REQUEST_TOO_LARGE | 파일·요청 크기 초과 |
| 415 | UNSUPPORTED_MEDIA_TYPE | JSON/multipart 불일치, 허용하지 않은 이미지 형식 |
| 422 | VALIDATION_FAILED, EMPTY_PATCH | 범위·형식·최종 상태 오류(`fieldErrors`) |
| 422 | STAGE_NOT_READY | 단계 준비 조건 미충족으로 정리를 만들거나 확인할 수 없음(`details.stageKey`) |
| 422 | PREREQUISITE_NOT_READY | 앞 단계·앞 항목이 준비·확정되지 않음 |
| 422 | CHOICE_NOT_SELECTED, CANDIDATE_NOT_SELECTED | 선택 없이 확정, 선택하지 않은 후보 편집 |
| 422 | PHOTO_REVIEW_INCOMPLETE | 검수 5항목을 모두 확인하지 않고 확정 |
| 422 | PRODUCT_NOT_READY | 제작 0단계 진행 시 상품 미선택 또는 소재·양수 가격 누락 |
| 422 | WORK_STEP_INCOMPLETE | 제작 단계 진행 시 앞 단계 필수값 누락(`fieldErrors`) |
| 422 | INVALID_IMAGE, IMAGE_LIMIT_EXCEEDED | 손상·해상도 초과 이미지, 상품당 현재 사진 10장 초과 |
| 422 | INPUT_TOO_LARGE | AI 입력 스냅샷 상한 초과 |
| 429 | AI_RATE_LIMITED | AI 신규 작업 제한, `Retry-After`(초) |
| 503 | AI_NOT_CONFIGURED, AI_QUEUE_FULL, INITIALIZATION_REQUIRED, SERVICE_UNAVAILABLE | AI 설정 없음·대기 한도·초기 행 없음·일시 장애 |
| 500 | INTERNAL_ERROR | 예상하지 못한 오류 |

업무 규칙 미충족 유효 JSON은 422, 최신 상태와 충돌한 요청은 409다. 인증을 가정한 401은 없다.

### 3.5 동시 수정

- 버전이 있는 자원의 변경은 `expectedVersion`을 검사한다. 실제로 바뀌면 version이 1 증가하고, 완전히 같은 상태의 no-op은 증가하지 않는다. **버전 검사를 no-op 판정보다 먼저** 한다. 예외: 이미 끝난 확정·확인·검수 확정의 반복 요청은 같은 결과를 200으로 돌려준다(각 API에 명시).
- 다른 탭·기기의 변경을 조용히 덮어쓰지 않는다. 409 응답의 `details.currentVersion`으로 재조회를 안내하며, 프론트는 화면 입력을 지우지 않고 ‘이전 입력’으로 남긴다(현재 제작 초안 동작과 같음).
- **예외(명시적 결정): 문답 위치(D-ON-02)는 버전 없이 마지막 쓰기가 이긴다.** 업무 자료가 아니라 이어하기 힌트이고, 서버는 완료 판정에 쓰지 않으며, 프론트가 읽을 때 선행 조건으로 다시 맞추기 때문이다.

### 3.6 멱등 키(생성 요청 재전송)

**저장 방식(결정): 자원별 컬럼.** 공통 요청 테이블을 두지 않는다. A부의 생성 자원은 삭제 기능이 없어 행이 곧 영구 처리 기록이 되고, 키 컬럼의 UNIQUE와 InnoDB 행 잠금만으로 아래 규칙을 모두 보장할 수 있기 때문이다. 별도 테이블은 응답 원문·만료·삭제 후 재시도 차단이 필요해질 때(B부 삭제 기능 등) 검토한다.

| 엔드포인트 | 키 적용 범위 | 키·해시·자원 ID 저장 위치 | 처리 상태 표현 |
| --- | --- | --- | --- |
| D-PD-02 상품 만들기 | `product` 테이블 전체에서 유일 | `product.creation_idempotency_key`·`creation_request_hash`, 자원 ID는 그 행의 PK | 커밋된 행 있음 = 완료, 없음 = 미처리·롤백. 처리 중 = 커밋 전 행이 UNIQUE 키를 잠근 상태 |
| D-IM-02 사진 올리기 | `product_image` 테이블 전체 | `product_image.creation_idempotency_key`·`creation_request_hash` | 위와 같음 |
| D-WK-02 제작 작업 만들기 | `work_project` 테이블 전체 | `work_project.creation_idempotency_key`·`creation_request_hash` | 위와 같음 |
| D-CH-02 후보 생성(AI) | `ai_job` 테이블 전체 | 기존 `ai_job.idempotency_key`·`request_hash`, 자원 ID는 `ai_job_id` | `ai_job.status`(PENDING·RUNNING·SUCCEEDED·FAILED·CANCELLED) |
| EP-WR-05 상품 소개글 AI 초안(B13.4절) | `ai_job` 테이블 전체(D-CH-02와 같은 키 공간) | D-CH-02와 같음 | D-CH-02와 같음 |
| EP-RV-01 상품 소개글 AI 검토(B14.3절, W2 계약·미구현) | `ai_job` 테이블 전체(같은 키 공간) | D-CH-02와 같음 | D-CH-02와 같음 |

- 헤더 `Idempotency-Key`는 필수다. 16~64자 `[A-Za-z0-9_-]`, 대소문자 구분(ASCII bin 비교), UUID 허용. 범위는 위 표의 테이블 단위다. 같은 키를 다른 상품 경로에 쓰면 경로가 해시에 들어가므로 409다.
- **요청 해시**(`requestHash`): 아래 정규 JSON(키 사전순, 공백 없음, UTF-8)의 SHA-256 소문자 16진. 헤더·multipart 경계 문자열·파트 순서·`Content-Type`의 경계 매개변수처럼 전송마다 달라질 수 있는 값은 넣지 않는다.

| 엔드포인트 | 해시 입력 |
| --- | --- |
| D-PD-02 | `{"method":"POST","path":"/api/products","body":{name, material, price, sizeDescription, productionMethod, description}}`. 6개 필드를 모두 넣고 생략은 null, 텍스트는 3.7절 정규화(공백만 → null) 뒤 값, `price`는 정규 10진 문자열 |
| D-WK-02 | `{"method":"POST","path":"/api/work-projects","body":{workType, productId, title}}`. 생략은 null, `title`은 정규화 뒤 값 |
| D-IM-02 | `{"method":"POST","path":"/api/products/{productId}/images","body":{expectedProductVersion, cutCode, file:{sha256, byteSize, detectedType, originalFilename}}}`. `sha256`은 파일 바이트 전체의 해시, `detectedType`은 서버가 디코딩해 판정한 형식(선언된 파트 `Content-Type` 아님), `originalFilename`은 파트의 파일명 그대로, `cutCode` 생략은 null(서버가 배정한 값 아님) |
| D-CH-02 | `{"method":"POST","path":"/api/onboarding/choice-items/{itemKey}/generations","body":{expectedVersion}}` |
| EP-WR-05 | `{"method":"POST","path":"/api/documents/{documentId}/generations","body":{expectedVersion}}`(경로가 들어가므로 같은 키를 다른 문서·D-CH-02에 쓰면 409) |
| EP-RV-01(W2) | `{"method":"POST","path":"/api/documents/{documentId}/reviews","body":{contentRevisionId, expectedVersion}}`(B14.3절) |

| 상황 | 응답 |
| --- | --- |
| 같은 키·같은 해시, 이미 커밋됨 | 기존 자원을 **현재 상태**로 반환(상품·사진·작업 200, 후보 생성 202), `meta.replayed=true`. 버전·업무 검증·상한 검사를 다시 하지 않는다. 최초 응답 원문은 저장하지 않으므로 그 뒤 자원이 수정됐으면 수정된 상태가 온다 |
| 같은 키·다른 해시 | 409 `IDEMPOTENCY_KEY_REUSED`. 아무것도 만들지 않는다 |
| 같은 키 요청이 처리 중 | 뒤 요청은 앞 트랜잭션의 UNIQUE 키 잠금(AI 작업 접수 D-CH-02·EP-WR-05는 4.2절 공통 접수 게이트)에서 기다렸다가 앞 요청이 커밋되면 위 ‘이미 커밋됨’ 규칙, 롤백되면 정상 처리한다. 잠금 대기 시간 초과는 503 `SERVICE_UNAVAILABLE`이며 같은 키로 다시 보낸다. 후보 생성은 접수 커밋이 짧고, 커밋 뒤의 재요청은 PENDING·RUNNING 작업을 202로 돌려받는다 |
| 앞 요청이 실패·롤백됨(4xx 검증 오류, 409 버전, 5xx, 파일 저장 실패) | 키를 저장하지 않았으므로 같은 키 재요청은 처음부터 다시 판정·실행한다. 오류 응답은 저장하지 않는다 |
| AI 작업이 커밋 뒤 FAILED·CANCELLED로 끝남 | 같은 키는 그 종료된 작업을 202로 돌려준다. 사용자의 ‘다시 시도’는 새 키·새 작업이다(4.3절) |
| 보관 기간·만료 | 키는 자원 행과 수명이 같다. A부에는 상품·사진·작업·AI 작업 삭제가 없어 만료가 없다. 만료·삭제를 도입하는 작업에서 재사용 규칙을 다시 정한다(B부 영향표) |
| 자원이 생성 뒤 수정됨 | 같은 키 재전송은 수정된 현재 상태를 `replayed=true`로 받는다. 다시 생성하거나 수정을 되돌리지 않는다 |
| 자원이 생성 뒤 삭제됨 | A부에는 해당 없음(삭제 API 없음). B부 EP-IM-05처럼 행을 물리 삭제하면 키 기록도 사라져 재전송이 새 자원을 만들 수 있으므로, 삭제 기능 도입 시 소프트 삭제나 공통 요청 기록으로 재설계한다 |

- 처리 순서: 요청 파싱·형식 검증 → 멱등 키 조회(잠금 없는 읽기, 빠른 반환) → 버전·업무 검증 → 트랜잭션에서 INSERT. INSERT가 키 UNIQUE 위반이면 롤백하고 커밋된 행을 다시 읽어 해시를 비교한다(재생 또는 409). AI 작업 접수(D-CH-02·EP-WR-05·EP-RV-01)는 키를 미리 읽지 않고 공통 접수 게이트(4.2절) **안에서** 게이트 뒤 첫 일반 읽기로 조회한다. 그래도 게이트 밖의 쓰기와 `uq_ai_job_idempotency_key` 1062로 부딪히면 롤백하고 새 읽기 전용 트랜잭션에서 커밋된 작업을 다시 읽어 같은 해시면 재생, 다르면 409다(그 밖의 제약·오류는 그대로 오류). 사진은 6.7절 순서를 따르며 UNIQUE 위반으로 끝난 요청은 자기가 쓴 파일을 지운다.
- 프론트는 한 번의 사용자 생성 행동(같은 선택)에 한 키를 만들고, 연속 클릭·네트워크 재전송에 **같은 키·같은 요청 내용**을 그대로 보낸다(같은 `expectedProductVersion` 포함). 선택이 바뀌거나 화면을 새로 열면 새 키다. `IDEMPOTENCY_KEY_REUSED`를 받으면 상품·작업은 새 키로 다시 만들고(현재 `id-taken` 처리와 같음), 사진은 앞 업로드가 저장됐는지 재조회로 확인한 뒤 필요할 때만 새 키를 쓴다.
- 멱등 키가 없는 다른 쓰기(사진 교체 포함)는 응답이 유실되면 자동 재전송하지 않고 재조회한다. 버전 검사가 중복 반영을 막는다.

### 3.7 텍스트 정규화와 빈 값

- `creatorName`, `workField`, 상품 `name`·`material` 등 필수 여부가 단계 진행 때만 정해지는 값도 **임시 저장 때는 null을 허용**한다. 필수 검사는 단계 준비 판정·정리 생성·확정·제작 단계 진행에서 한다(8장).
- 공백만 있는 nullable 텍스트는 null로 저장한다. 따라서 화면의 `'  '`는 재조회 시 빈 칸이다. ‘공백’은 프론트 JS `trim()`이 지우는 문자와 같다(탭·VT·FF·스페이스·NBSP·U+FEFF·유니코드 Zs·LF·CR·U+2028·U+2029, 빈 문자열 포함). 폭 없는 공백(U+200B) 등은 내용으로 본다. 길이 상한은 이 정규화 뒤 저장될 값에 적용한다. 짝이 없는 UTF-16 서로게이트가 든 텍스트는 utf8mb4로 손실 없이 저장할 수 없어 422 `VALIDATION_FAILED`다(서버 공통 `BlankText`, 2026-11-23 구현).
- 후보 편집문 `editedText`: null=편집 없음(원문 사용), `""`=작가가 문장을 모두 지운 편집. 현재 `choiceText`가 빈 편집을 그대로 쓰므로 같은 의미를 보존한다. 확정 때 길이 검사로 걸러진다.

## 4. AI 작업 공통 계약

### 4.1 대상과 현재 단계의 제공자

- A부의 AI 작업은 **후보 3안 생성**에만 쓴다: `ONBOARDING_DIRECTION`(첫 방향), `BRAND_LAYER`(브랜드 영역), `DESIGN_ITEM`(디자인 항목). 범용 `/ai/generate`·임의 프롬프트·모델 지정 API는 만들지 않는다. B부 W1의 상품 소개글 초안(`PRODUCT_DESCRIPTION`)은 이 장의 작업 테이블·워커·제공자 선택·상태·취소·폴링을 그대로 쓰고, 결과 적용 규칙만 B13.6절이 따로 정한다(W1-3 구현, B13.10절). W2의 상품 소개글 검토(`CONTENT_REVIEW`, 접수·작업 실행 미구현; W2-1은 결과 저장 테이블만, B14.15절)도 같은 공통부를 쓰고 결과 저장 규칙은 B14.6절이 정한다.
- 다음은 AI를 호출하지 않는 **결정적 조합**이다: 답변 정리(D-ST-02), 생각을 꺼내는 질문(D-ST-03), 단계 정리(D-CP-01), 확정 결과 본문(8.5절), 사진 배경 분리·합성 요청안(D-IM-06·07). 동기 처리하며 `ai_job`을 만들지 않는다.
- 제공자는 서버 설정 `AI_PROVIDER`(`ai.provider`)로 **명시 선택**한다. 두 제공자 모두 같은 접수·상태·결과 적용·취소 계약(4.2~4.4절)을 쓴다.
  - `mock`(설정이 없을 때 `application.properties` 기본값): 서버 안의 템플릿(`provider='mock'`, `modelName='depth-template-v1'`, `promptVersion`은 후보 `depth-template-v1`·상품 소개글 `product-description-template-v1`). `onboardingMockService.js`와 같은 규칙으로 사용자 입력만 엮고 외부 호출·과금이 없다. 응답 `AiJob.simulated=true`, 화면 ‘모의 생성’.
  - `baze`: BAZE Gateway Chat Completions(`POST {BAZE_BASE_URL}/chat/completions/`, `Authorization: Bearer`)를 작업당 1회 호출한다(`provider='baze'`, `modelName`=`BAZE_MODEL`, `promptVersion`은 후보 `depth-choice-baze-v1`·상품 소개글 `product-description-baze-v1`). 외부 호출·과금이 있다. `simulated=false`, 화면 ‘AI 생성’. 키(`BAZE_API_KEY`)는 서버 설정에만 두고 응답·로그·프론트에 내보내지 않는다. 키는 발급한 환경의 게이트웨이에서만 인증되므로 `BAZE_BASE_URL`을 그 환경 주소로 둔다(다른 환경 주소면 401). 예: `https://api.baze.co/v1/gateway`(미설정 시 기본값, 이 프로젝트 키로 모델 목록 조회 확인), `https://factchat-cloud.mindlogic.ai/v1/gateway`(Mindlogic 문서의 주소). https만 허용하며 리다이렉트는 따르지 않는다. 모델은 기본값이 없으며 같은 키로 `GET {BAZE_BASE_URL}/models/` 목록의 ID를 쓴다. 가능하면 엄격 JSON Schema 구조화 출력(`response_format: json_schema`, `BAZE_STRUCTURED_OUTPUT=true`)을 요청하고, 응답은 형식 검사 → 결과 검증(4.2절) → 제목 중복·근거 원문 대조(근거 `evidence`는 보낸 입력에 글자 그대로 있어야 함)를 통과해야 한다.
- 제공자 미설정·알 수 없는 값, `baze`의 키·모델 누락·잘못된 URL·`BAZE_REQUEST_TIMEOUT ≥ ai.running-timeout`은 503 `AI_NOT_CONFIGURED`이며 mock으로 몰래 대체하지 않는다.
- 접수 때 `provider`·`modelName`·`promptVersion`을 `ai_job`에 고정한다. 실행은 현재 설정이 아니라 **작업에 기록된 제공자·모델**을 쓴다(대기 중 설정을 바꿔도 접수한 작업의 제공자·모델은 그대로). 실행 시점에 그 제공자를 쓸 수 없거나(키 제거 등) 프롬프트 버전이 서버의 현재 템플릿과 다르면 `FAILED`/`PROVIDER_UNAVAILABLE`이다.
- BAZE 입력은 작업 스냅샷의 생성 입력(8.3절 `inputHash` 대상: 이야기 답·공방 이름, BRAND의 대표 작품·제작 방식, DESIGN의 확정 브랜드 문장)뿐이며 건너뛴 답은 보내지 않는다. 작가 글은 데이터 블록 안의 JSON 문자열로 보내고 그 안의 지시문은 따르지 않도록 지시한다. 성공한 호출의 `usage`(입력·출력 토큰)는 `inputTokens`·`outputTokens`에 저장한다(실패 작업은 기록하지 않음).
- 사진의 배경 제거·합성은 **요청안 미리보기**다. 실제 이미지 생성·합성 결과 파일을 만들지 않으며 이 계약을 이미지 생성으로 확대하지 않는다.
- 명장 타이틀·수상·경력·역사·효능·소재 비율을 만들지 않는다. 건너뛴 답과 5자 미만 답은 근거에서 뺀다(8.3절). 근거가 없으면 사실 없는 표현 방향만 만든다.

### 4.2 접수·상태·결과 적용

```
PENDING → RUNNING → SUCCEEDED
   │         ├────→ FAILED
   │         └────→ CANCELLED (취소 요청 뒤 끝난 결과를 버림)
   ├────→ CANCELLED (실행 전 취소: 외부 호출 없음)
   └────→ FAILED (실행 전 만료·거절)
```

- 접수(D-CH-02)는 짧은 트랜잭션에서 입력 스냅샷·`requestHash`·대상 항목의 `expectedItemVersion`·생성 입력 해시(`inputHash`: 스냅샷에 넣은 8.3절 근거·공방 이름·DESIGN의 확정 브랜드 문장을 정규 JSON으로 만든 SHA-256, 스냅샷 JSON 안에 저장)를 고정하고 `choice_item.pending_ai_job_id`를 기록한 뒤 202를 반환한다. 외부 호출은 트랜잭션 밖에서 한다.
- 결과 적용 트랜잭션: `ai_job` 행 잠금(RUNNING·취소 요청 없음 확인) → 온보딩 루트 잠금 → `choice_item` 잠금 → 아래 조건을 모두 만족할 때만 새 후보 묶음 INSERT·현재 묶음 변경·`SUCCEEDED`를 **한 트랜잭션으로** 커밋한다.
  1. `choice_item.pending_ai_job_id`가 이 작업이다(취소·새 요청으로 바뀌지 않음).
  2. `choice_item.version`이 스냅샷의 `expectedItemVersion`과 같다(그 사이 선택·편집·확정·다른 묶음 적용이 없음 = 현재 후보가 그대로).
  3. 현재 DB 값으로 다시 계산한 생성 입력 해시가 스냅샷의 `inputHash`와 같다(세 목적 모두, 그 사이 이야기 답·작가 소개·브랜드 확정 문장이 바뀌지 않음).
- 조건이 하나라도 깨지면 결과를 저장하지 않고 `FAILED`/`SOURCE_CHANGED`로 끝낸다(취소 요청이면 `CANCELLED`). **오래된 입력으로 만든 결과는 자동 적용하지 않는다.** 기존 후보·후보별 편집·선택·확정·결과 버전은 그대로다. 프론트 문구는 현재 `staleJobMessage`와 같고 사용자가 다시 준비할 수 있다.
- 성공이 아닌 모든 종료(`SOURCE_CHANGED`, 제공자 오류, `INVALID_AI_OUTPUT`, 복구 작업의 `WORKER_INTERRUPTED`·`QUEUE_EXPIRED`, 취소)는 상태 전환과 같은 트랜잭션에서 `choice_item.pending_ai_job_id`가 이 작업이면 비우고 항목 version을 올린다. 그래서 실패 뒤 ‘다시 준비’가 `AI_JOB_IN_PROGRESS`에 막히지 않는다.
- 접수(항목 version 증가)·취소·종료 뒤 프론트는 D-ON-01로 다시 읽어 항목 version과 후보를 맞춘다(`AiJobAccepted`에는 항목 version이 없다).
- `ChoiceItem.candidatesStale`(8.3절)은 **적용된 뒤** 근거가 바뀐 경우의 안내다(현재 화면의 ‘이전 답변으로 준비한 후보’와 같음). 후보를 지우거나 자동으로 다시 만들지 않는다.
- 결과 검증: 후보는 정확히 3개, `title` 1~100자, `originalText` 1~2,000자, 디자인 `attributes`는 항목별 스키마(ERD 4.25)를 만족해야 한다. 실패는 `FAILED`/`INVALID_AI_OUTPUT`이며 기존 자료를 보존한다.
- **공통 접수 게이트와 한도 원자성(W1-3-6A, 모든 목적)**: 접수(D-CH-02·EP-WR-05·EP-RV-01)는 공통 `AiJobAcceptance`가 새 쓰기 트랜잭션에서 실행한다. 각 경로는 자기 잠금 조회(D-CH-02: 문답 루트, EP-WR-05·EP-RV-01: `work_project` `FOR SHARE` → `content_document` `FOR UPDATE`)를 먼저 한 뒤, 일반 읽기 전에 게이트(V12 전용 행 `ai_job_acceptance_gate` `gate_id = 1`의 `SELECT gate_id … FOR UPDATE`, 엔티티를 읽지 않고 행을 쓰지 않음; AUTH-1-1 전에는 `creator_profile` ID 1 행)를 잡아 커밋까지 쥔다. 게이트를 쥔 뒤의 `ai_job` INSERT는 V12 FK 검사로 소유 프로필 행에 공유 잠금을 걸므로, 그 프로필을 D-PF-02가 잠그고 있으면 게이트를 쥔 채 그 커밋까지 기다린다(D-PF-02는 게이트를 기다리지 않아 순환은 없다, 8.9절). 멱등 키 조회가 게이트 뒤 첫 일반 읽기이므로 InnoDB REPEATABLE READ 읽기 시점이 게이트 뒤에 잡혀, 앞서 커밋된 모든 접수(다른 문서·다른 목적·다른 서버 프로세스 포함)가 미완료·60초 건수에 들어간다. 따라서 미완료 10개·60초 5개는 문답 후보·W1 생성·W2 검토를 **합산**한 전역 한도이며 동시 접수로 넘지 않는다(그 사이 끝나는 작업은 실제 수를 줄일 뿐이므로 과대 집계는 있어도 과소 집계는 없다). DB 행 잠금이라 같은 DB를 쓰는 여러 서버 프로세스에도 같은 제한이 걸린다. 게이트 대기 시간 초과는 503 `SERVICE_UNAVAILABLE`이며 작업 행을 남기지 않는다. 결과 적용·취소·복구는 게이트를 잡지 않는다(8.9절).
- **전역 실행 한도(W2-3-7A-R1-2, 모든 목적)**: RUNNING 동시 2개(`ai.max-running`)는 같은 DB를 쓰는 모든 워커(JVM)의 문답 후보·W1 생성·W2 검토를 **합산**한 한도다. 실행 예약(claim)은 짧은 자기 트랜잭션에서 `ai_job` 행 `FOR UPDATE` → PENDING이 아니면 게이트 없이 종료 → 공통 게이트(접수와 같은 `ai_job_acceptance_gate` `FOR UPDATE`, AUTH-1-2A; 행이 없으면 시작하지 않음) → RUNNING 수 조회(게이트 뒤 첫 일반 읽기라 REPEATABLE READ 읽기 시점이 게이트 뒤에 잡힘) → 한도 미만이면 RUNNING 전이 → 커밋 순이며, 커밋 뒤에만 트랜잭션 밖에서 제공자를 호출한다. PENDING → RUNNING은 이 경로에서만 게이트를 쥔 채 일어나므로 과소 집계가 없다(그 사이 끝나는 작업은 과대 집계만 만든다). 슬롯이 없으면 아무것도 쓰지 않고(상태·version·`updated_at`·`started_at` 불변, 오류 아님) 작업은 PENDING으로 남아 다음 배정 주기에 다시 시도된다. 순서를 게이트 먼저로 바꾸지 않는다(취소 `ai_job` → 루트와 D-CH-02 루트 → 게이트 사이의 순환, 8.9절). 각 JVM의 스레드 풀·진행 집합은 로컬 스레드 관리용이다. 같은 DB를 쓰는 모든 JVM은 같은 `ai.max-running`을 써야 하며, 값이 다르면 각 JVM이 자기 값으로 판정하므로 절대 전역 상한을 보장하지 않는다. DB RUNNING 수는 정상 실행에서 실제 제공자 동시 호출 수 이상이다(RUNNING 취소도 호출이 돌아올 때까지 RUNNING). 예외: JVM 강제 종료로 남은 RUNNING은 복구(180초)까지 슬롯을 막고(실제 호출보다 많게 셈), 복구가 아직 호출 중인 작업을 닫으면(스레드 장기 정지, JVM 간 시계 차이가 요청 제한 90초를 넘는 경우, `ai.mock-delay`가 RUNNING 제한 이상인 mock) 실제 호출이 한도를 잠시 넘을 수 있다. 종료된 JVM의 호출이 제공자 쪽에서 계속 처리되는지는 관찰할 수 없다(W2-3-7A-R1-3: 강제 종료 뒤 고아 RUNNING은 복구까지 슬롯을 막았고, 그사이 루프백 서버 쪽 처리 중 요청은 DB RUNNING 2보다 많은 3이었다; B14.15).
- 운영 기본값(환경변수): RUNNING 동시 2개(위 전역 합산), 미완료 10개, 신규 60초 5개, 외부 호출 제한 90초(`BAZE_REQUEST_TIMEOUT`: 연결부터 응답 본문까지 전체, 연결 `BAZE_CONNECT_TIMEOUT` 10초, 응답 본문 1 MiB), RUNNING 180초·PENDING 300초 경과 시 복구 작업이 `FAILED`(`WORKER_INTERRUPTED`·`QUEUE_EXPIRED`). 외부 호출 자동 재시도 0회.

### 4.3 취소의 의미

- 취소(D-AI-02)는 **결과 적용 중단**이다. PENDING이면 외부 호출 없이 바로 `CANCELLED`다. RUNNING이면 이미 시작한 외부 호출을 끊지 않으며(과금될 수 있음) 끝난 결과를 버리고 `CANCELLED`로 기록한다.
- 취소 요청은 같은 트랜잭션에서 `choice_item.pending_ai_job_id`를 비우므로 곧바로 새 생성을 접수할 수 있다. 늦게 끝난 이전 작업은 4.2절 조건 1에 걸려 적용되지 않는다.
- 화면 이탈·폴링 중단은 취소가 아니다. 작업은 끝까지 진행되고 조건을 만족하면 결과가 적용된다(현재 `MockJobProvider`의 ‘화면을 떠나도 작업은 끝까지 진행’과 같음).
- 실패 후 ‘다시 시도’는 새 멱등 키로 새 작업을 만든다. 네트워크 재전송만 같은 키를 쓴다. 자동 무한 재시도는 하지 않는다.

### 4.4 폴링과 결과 링크

`AiJobAccepted`는 `{aiJobId, purpose, status, statusUrl, pollAfterMs, replayed}`다. PENDING/RUNNING이면 `pollAfterMs=2000`, 종료 상태면 0이다. 프론트는 종료까지 2초 간격으로 D-AI-01을 조회한다. 성공한 후보 생성의 `result`는 `{type: "CHOICE_CANDIDATES", resourceIds: {choiceItemId, generationNo}, url: "/api/onboarding"}`이며 프론트는 D-ON-01로 다시 읽는다. 상품 소개글(W1)의 `result`는 `{type: "CONTENT_REVISION", resourceIds: {contentDocumentId, contentRevisionId}, url: "/api/documents/{documentId}/revisions/{revisionId}"}`(B13.6절)이다. W2 검토의 `result`는 `{type: "CONTENT_REVIEW", resourceIds: {contentReviewId, contentDocumentId, contentRevisionId}, url: "/api/reviews/{reviewId}"}`(B14.6절)이다. `result.url`은 같은 서버의 `/api/` 경로만 쓴다.

| job.errorCode | 의미 |
| --- | --- |
| PROVIDER_TIMEOUT, PROVIDER_RATE_LIMITED, PROVIDER_UNAVAILABLE | 외부 호출 시간 초과(제한 시간 경과·408·504)·제한(429)·장애(연결 실패·401·402·403·그 밖의 4xx·5xx, 실행 시 제공자 설정 없음·프롬프트 버전 불일치) |
| INVALID_AI_OUTPUT | JSON 형식·개수·길이·속성 스키마·제목 중복·근거 원문 대조 실패, 응답 잘림(`finish_reason=length`)·거절·빈 응답·1 MiB 초과 |
| SOURCE_CHANGED | 접수 뒤 대상 항목·생성 입력이 바뀌었거나 다른 요청으로 대체됨 |
| WORKER_INTERRUPTED, QUEUE_EXPIRED | 서버 중단 복구·미실행 만료 |
| RESULT_SAVE_FAILED | 결과 저장 실패를 정리함 |

`CANCELLED`는 오류가 아니므로 `errorCode=null`이다.

## 5. A부 엔드포인트 목록

`구현`: 1차 = DEPTH 1차 연결 대상(서버 29개 구현 완료, 프론트 연결 현황은 머리말). 경로 앞의 `/api`를 생략했다. 경로 변수 `{itemKey}`·`{questionKey}`·`{stageKey}`는 7.3절 코드, 나머지는 ID 문자열이다.

| ID | Method | 경로 | 목적 | 성공 | 구현 |
| --- | --- | --- | --- | --- | --- |
| D-ON-01 | GET | `/onboarding` | 문답 전체 상태·완료 판정 조회 | 200 | 1차 |
| D-ON-02 | PUT | `/onboarding/progress` | 마지막 문답 주소·세부 위치·브랜드 안내 확인 저장 | 200 | 1차 |
| D-PF-01 | GET | `/creator-profile` | 작가·공방 소개 조회 | 200 | 1차 |
| D-PF-02 | PATCH | `/creator-profile` | 작가·공방 소개 임시 저장 | 200 | 1차 |
| D-ST-01 | PATCH | `/onboarding/story-answers/{questionKey}` | 답·추가 설명·건너뛰기 저장 | 200 | 1차 |
| D-ST-02 | POST | `/onboarding/story-answers/{questionKey}/summary` | 답변 정리(결정적) | 200 | 1차 |
| D-ST-03 | POST | `/onboarding/story-answers/{questionKey}/followup` | 생각을 꺼내는 질문 기록(고정 문구) | 200 | 1차 |
| D-CH-02 | POST | `/onboarding/choice-items/{itemKey}/generations` | 후보 3안 생성 접수 | 202 | 1차 |
| D-CH-03 | PUT | `/onboarding/choice-items/{itemKey}/selection` | 후보 선택 | 200 | 1차 |
| D-CH-04 | PUT | `/onboarding/choice-items/{itemKey}/candidates/{candidateId}/edit` | 선택한 후보의 편집문 저장 | 200 | 1차 |
| D-CH-05 | POST | `/onboarding/choice-items/{itemKey}/approval` | 항목 확정(결과 버전 기록 포함) | 200 | 1차 |
| D-CP-01 | POST | `/onboarding/checkpoints/{stageKey}/build` | 단계 정리 생성(결정적) | 200 | 1차 |
| D-CP-02 | POST | `/onboarding/checkpoints/{stageKey}/acceptance` | 단계 정리 확인(결과 버전 기록 포함) | 200 | 1차 |
| D-PD-02 | POST | `/products` | 상품 초안 만들기 | 201 / 반복 200 | 1차 |
| D-PD-04 | PATCH | `/products/{productId}` | 상품 정보 임시 저장 | 200 | 1차 |
| D-IM-02 | POST | `/products/{productId}/images` | 사진 1장 올리기 | 201 / 반복 200 | 1차 |
| D-IM-03 | GET | `/products/{productId}/images/{imageId}/file` | 사진 파일 읽기 | 200 | 1차 |
| D-IM-04 | PUT | `/products/{productId}/images/{imageId}/file` | 사진 파일 바꾸기 | 200 | 1차 |
| D-IM-05 | PATCH | `/products/{productId}/images/{imageId}` | 요청 문구·검수 체크·요청안 선택 저장 | 200 | 1차 |
| D-IM-06 | POST | `/products/{productId}/images/{imageId}/cutout-request` | 배경 분리 요청 기록(미리보기) | 200 | 1차 |
| D-IM-07 | POST | `/products/{productId}/images/{imageId}/composition-requests` | 합성 요청안 3개 만들기(미리보기) | 200 | 1차 |
| D-IM-08 | POST | `/products/{productId}/images/{imageId}/review-approval` | 검수한 원본 확정 | 200 | 1차 |
| D-WK-01 | GET | `/work-projects` | 제작 작업 목록 | 200 | 1차 |
| D-WK-02 | POST | `/work-projects` | 제작 작업 최초 저장 | 201 / 반복 200 | 1차 |
| D-WK-03 | GET | `/work-projects/{workProjectId}` | 제작 작업 조회 | 200 | 1차 |
| D-WK-04 | PATCH | `/work-projects/{workProjectId}` | 저장·단계 이동 | 200 | 1차 |
| D-RS-01 | GET | `/results` | 확정 결과물 버전 목록 | 200 | 1차 |
| D-AI-01 | GET | `/ai-jobs/{jobId}` | AI 작업 상태 조회 | 200 | 1차 |
| D-AI-02 | POST | `/ai-jobs/{jobId}/cancellation` | AI 작업 취소(결과 적용 중단) | 200 | 1차 |

**만들지 않는 것**: 상품·사진 단건 목록 조회(D-ON-01이 상품·사진을 포함), 상품·사진·작업·결과물 삭제·숨김·재정렬(화면 없음), 결과물 파일 생성·다운로드(브라우저 내보내기 유지), 관리 주소 저장, 후보 확정 해제·편집 되돌리기(화면 없음), 이전 후보 묶음 조회·복원과 교체 전 사진 원본 조회(보존만 하고 화면 없음), 기존 브라우저 자료 반입(10장). 번호가 빠진 D-PD-01·D-PD-03·D-IM-01·D-CH-01은 이 판단으로 두지 않은 자리다. D-PF-01은 첫 구현 단위(9.1절)를 D-ON-01 없이 저장 후 재조회까지 완결하려고 두었다.

**쓰기 응답에는 문답 완료 판정(`status`)을 넣지 않는다.** 판정은 8장의 모든 저장 구조가 있어야 계산되므로, 구현 순서상 먼저 만드는 API가 빈 값·기본값으로 판정을 꾸미지 않게 하기 위해서다. 프론트는 단계 이동·확정·정리 확인 뒤처럼 판정이 필요한 때 D-ON-01을 다시 읽는다.

## 6. 엔드포인트 상세

각 API에 3장의 파싱·404·버전·서버 오류 규칙을 공통 적용한다. ‘트랜잭션’의 잠금 순서는 8.9절이다.

### 6.1 온보딩 상태

#### D-ON-01. 문답 전체 상태 조회

`GET /api/onboarding` · 1차

- 목적: 루트 진입·재개·가드·완료 화면·공방 보드·제작 첫 화면이 쓰는 문답 자료와 완료 판정을 한 번에 읽는다.
- 요청: 없음. 응답 200 `OnboardingState`(7.1절).
- 처리: 읽기 전용 트랜잭션(REPEATABLE READ 한 스냅샷)에서 프로필·진행·답 5개·후보 항목 13개(현재 묶음 후보 포함)·정리 5개·상품과 사진(만든 순서)·결과물 머리 정보를 읽고 8장 규칙으로 `status`·파생값을 계산한다. 아무것도 쓰지 않는다.
- 오류: 초기 행 없음 503 `INITIALIZATION_REQUIRED`. 프론트는 오류·네트워크 실패를 신규 사용자로 보지 않고 다시 시도 안내를 보인다.
- **서버가 비어 있음과 조회 실패의 구분**: 초기화된 행만 있고 입력이 없으면 200이며 `lastQuestionPath=null`, 답·후보·상품·결과 빈 값, `complete=false`다. 이것이 신규 사용자다. 5xx·503·네트워크 실패는 신규 사용자가 아니며 기존 브라우저 자료로 대체해 보여주지도 않는다(10장).
- 제공 시점: 응답의 모든 필드와 `status`를 실제 저장값으로 계산할 수 있게 된 뒤(9.1절 6단계)에 라우트를 등록한다. 그 전에 일부 영역을 빈 배열·기본값으로 채워 응답하지 않는다.
- 테이블: `creator_profile`, `onboarding_progress`, `story_answer`, `choice_item`, `choice_candidate`, `onboarding_checkpoint`, `product`, `product_image`, `content_document`, `content_revision`.

```json
{
  "data": {
    "profile": {"creatorProfileId": "1", "creatorName": "예시 작가", "workField": "예시 공예", "workshopName": null, "version": "3", "...": "7.1절 전체 필드"},
    "progress": {"lastQuestionPath": "/questions/brand?item=2&view=choose", "positions": {"ABOUT": "?step=6", "START": "?view=review", "BRAND": "?item=2&view=choose", "DESIGN": null}, "brandIntroSeen": true, "positionUpdatedAt": "2026-11-22T05:10:00.000000Z"},
    "storyAnswers": [{"questionKey": "ORIGIN", "answerText": "예시 답변입니다", "skipped": false, "valid": true, "summaryCurrent": true, "version": "2", "...": "..."}],
    "choiceItems": [{"itemKey": "BRAND_STORY", "generationNo": 1, "selectedCandidateId": null, "text": "", "approved": false, "candidatesStale": false, "pendingAiJobId": null, "version": "1", "candidates": ["...3개"]}],
    "checkpoints": [{"stageKey": "ABOUT", "status": "ACCEPTED", "...": "..."}],
    "products": [],
    "primaryProductId": null,
    "resultHeads": [{"resultSource": "BRAND_FIRST_DOCUMENT", "documentType": "BRAND_DOCUMENT", "latestResultId": "71", "latestVersion": 1, "confirmedAt": "2026-11-22T04:58:00.000000Z"}],
    "status": {"complete": false, "firstBlocked": {"stageKey": "BRAND", "reason": "NOT_READY"}, "stages": [{"stageKey": "ABOUT", "ready": true, "checkpointStatus": "ACCEPTED"}]}
  },
  "meta": {"requestId": "req_onboarding", "replayed": false}
}
```

예시의 `"..."`는 문서 축약이다. 이름·분야 값은 설명용이며 실제 창작자 사실이 아니다.

#### D-ON-02. 재개 위치 저장

`PUT /api/onboarding/progress` · 1차

- 목적: 현재 `rememberQuestionPath`와 브랜드 안내 확인(`introSeen`)을 대체한다. 관리 주소는 받지 않는다.
- 요청 `ProgressUpdate`: `lastQuestionPath?`, `positions?`(ABOUT·START·BRAND·DESIGN 중 일부), `brandIntroSeen?`(true만). 최소 한 필드.
- 검증: `lastQuestionPath`는 `/questions/`로 시작하는 300자 이하 경로+query(`^/questions(/[A-Za-z0-9_-]{1,80}){0,5}(\?[A-Za-z0-9_=&-]{0,200})?$`), 소개(`/questions/welcome`)는 받지 않는다(현재도 기록하지 않음). `positions` 값은 `?`로 시작하는 100자 이하 query. `brandIntroSeen=false`는 422(되돌리는 화면 없음). 그 밖의 경로(`/work` 등)는 422 `VALIDATION_FAILED`.
- 처리: 버전 검사 없이 마지막 쓰기가 이긴다(3.5절). 서버는 경로를 해석하거나 완료 판정에 쓰지 않는다. 프론트는 읽을 때 `resolveQuestionLocation`으로 선행 조건에 맞춘다. 같은 값이면 no-op. 프론트는 값이 바뀐 이동에서만 보낸다.
- 응답 200 `OnboardingProgress`. 트랜잭션: 온보딩 루트 행 한 건 UPDATE. 테이블: `onboarding_progress`.

```json
{"lastQuestionPath": "/questions/start?q=2", "positions": {"START": "?q=2"}}
```

### 6.2 작가·공방

#### D-PF-01. 작가·공방 소개 조회

`GET /api/creator-profile` · 1차 (B부 EP-PF-01 대체)

- 목적: 첫 구현 단위(9.1절 1단계)에서 저장 후 재조회를 완결한다. D-ON-01이 생긴 뒤에도 같은 `profile`을 따로 읽을 때 쓴다.
- 요청: 없음. 응답 200 `CreatorProfile`(7.1절, D-ON-01의 `profile`과 같은 값). 읽기 전용이며 행을 만들지 않는다.
- 오류: ID=1 행이 없으면 503 `INITIALIZATION_REQUIRED`(빈 프로필을 지어내 200으로 보내지 않는다). 테이블: `creator_profile`.
- 구현 상태(2026-11-23): D-PF-01·02 라우트와 서버 시작 초기화(웹 서버 시작 전, 없는 행만 추가)를 구현했다(ERD 4.1). HTTP 계약(200 envelope, 400·404·413·415·422, 서비스 결과의 409·503, 커밋 실패 500)은 DB 없는 테스트로 통과했다. 실제 MySQL 검증(Flyway·validate·CHECK, 초기화 재실행 보존, 행 없음 503, 저장 후 재조회, 같은 version 409, 동시 저장, 롤백)도 로컬 격리 DB `ax_coaching_isolated_test`(MySQL 8.0.44, `integrationTest`)에서 통과했다(2026-11-23). 배포 DB·프론트 연결은 미검증이다.

#### D-PF-02. 작가·공방 소개 저장

`PATCH /api/creator-profile` · 1차 (B부 EP-PF-02 대체)

- 요청 `ProfilePatch`(7.2절): `expectedVersion!`, 선택 필드 `creatorName`(작가명·호칭), `workField`, `representativeWorks`(만드는 작품), `productionMethod`(재료와 기법), `workshopName`(공방·브랜드 이름), `activityYears`, `region`, `regionCode`, `referenceLink`, `careerDescription`, `introduction`.
- 처리: 임시 저장이므로 필수값을 강제하지 않는다(`creatorName=null` 허용). `activityYears`는 1~99 정수 또는 null(현재 슬라이더 0은 미입력). `regionCode`는 지도 타일 코드 한 글자(`A`~`Z` 중 서버 목록) 또는 null. `referenceLink`는 링크 또는 계정명이므로 URL 형식을 강제하지 않고 자동 방문하지 않는다. 확정·정리 확인을 직접 해제하지 않으며, 바뀐 값은 ABOUT 정리 서명과 공방 이름을 쓰는 후보 근거에 반영되어 파생 상태로 드러난다(8.6절).
- 요청 판정 순서(DTO, 2026-11-23 구현): 파싱 오류·미허용/읽기 전용 필드(`creatorProfileId`·`version`·`createdAt`·`updatedAt`)·중복 키·자료형 오류 400 → `expectedVersion` 형식 오류 400 → 필드 규칙 위반 422 `VALIDATION_FAILED`(`expectedVersion` 누락·null 포함, 위반 필드를 모두 `fieldErrors`로) → 선택 필드가 하나도 없으면 422 `EMPTY_PATCH`. 명시적 null은 변경이므로 빈 변경이 아니다. `regionCode` 서버 목록은 현재 지도 타일 `A`~`Q`(프론트 `app/regionMap.js`)이고 DB CHECK는 A~Z다. 그 뒤 문답 루트 잠금(루트 없음 503) → 프로필 행 잠금(행 없음 503) → 버전 409 → no-op 순서는 Service가 맡는다.
- 응답 200 `CreatorProfile`(완료 판정 없음, 5장). 충돌 409 `VERSION_CONFLICT`(`details.currentVersion`). 트랜잭션(8.9절): 문답 루트(`onboarding_progress` ID 1) 행 잠금 → `creator_profile` 행 잠금 → `expectedVersion` 검사 → UPDATE, 한 트랜잭션. 루트는 고정 키로 잠그므로 그 전에 프로필을 읽지 않는다. 루트가 없으면 503 `INITIALIZATION_REQUIRED`이며 프로필을 읽거나 쓰지 않고 루트를 만들지 않는다. 루트 잠금 실패(대기 시간 초과 포함)도 프로필을 바꾸지 않고 전체 롤백한다. 루트 없이 프로필만 잠그는 경로는 없다. 테이블: `creator_profile`(잠금만 `onboarding_progress`).
- 루트 선행 잠금 구현(2026-11-24, `fix/api-profile-onboarding-lock`): profile 도메인이 좁은 `ProfileWriteLock` 계약을 정의하고, onboarding의 `OnboardingRootProfileWriteLock`이 기존 `OnboardingRoot.lock`(`findSingletonForUpdate`)으로 구현한다(`Propagation.MANDATORY`: D-PF-02 트랜잭션에만 참여). `CreatorProfileService`는 인터페이스에만 의존하고 profile 패키지는 onboarding을 import하지 않는다(ERD 5장). 요청·응답 DTO, 버전·no-op·409 규칙은 그대로다. 격리 MySQL(8.0.44, `ProfileOnboardingLockMysqlTest`)에서 앞 요청을 열린 트랜잭션으로 붙잡아 두 실행 순서를 명시적으로 제어해 확인했다: D-PF-02 ↔ D-CP-02(ABOUT) — PATCH가 먼저면 확인은 루트에서 기다린 뒤 409 `CHECKPOINT_INPUT_CHANGED`(결과 버전 기록 없음), 확인이 먼저면 PATCH가 기다린 뒤 저장되고 정리는 NEEDS_RECHECK; D-PF-02 ↔ D-CP-01 — PATCH가 먼저면 정리는 커밋된 프로필로 해시, 정리가 먼저면 STALE이 되고 옛 해시로 확인하면 409; D-PF-02 ↔ D-ST-01 — 양쪽 순서 모두 루트에서 대기 후 두 변경 유지, D-ST-01은 `creator_profile`을 잠그지 않음; 같은 version의 PATCH 두 개 — 뒤 요청이 기다린 뒤 409; 루트를 다른 트랜잭션이 잡고 있으면 PATCH는 프로필 행을 잡지 않은 채 대기, 프로필 행을 다른 트랜잭션이 잡고 있으면 PATCH가 루트를 먼저 잡은 상태로 대기(NOWAIT 확인); 루트·프로필 잠금 시간 초과와 루트 없음은 프로필 변경 없이 롤백. 루트 선행 잠금을 빼면 위 8개 중 6개가 실패함을 확인했다.

### 6.3 처음 이야기

#### D-ST-01. 답·추가 설명·건너뛰기 저장

`PATCH /api/onboarding/story-answers/{questionKey}` · 1차

- 요청 `StoryAnswerPatch`: `expectedVersion!`; `answerText?`, `detailText?`(string 또는 null, 5,000자), `skipped?`(boolean).
- 검증: 임시 저장이므로 5자 미만 답도 저장한다. `MONTHLY_GOAL`의 `answerText`는 null 또는 `^[1-9][0-9]{0,5}$`(1~999,999, 현재 프론트는 상한 없음 → 연결 때 입력 제한 적용, U-04)이다.
- 처리: 값이 실제로 바뀌면 version 증가. `answerText`·`detailText`·`skipped` 중 하나라도 바뀌면 같은 트랜잭션에서 DIRECTION 항목의 확정(`approved_at`)을 해제하고 그 항목 version을 올린다(현재 `updateAnswers`·`setSkipped`·추가 설명 입력과 같음). 후보·편집은 보존한다. 건너뛴 답의 초안은 지우지 않으며 근거에서만 뺀다.
- 응답 200 `StoryAnswerResult {storyAnswer, directionItem(확정 해제 시 ChoiceItem, 아니면 null)}`. 테이블: `story_answer`, `choice_item`.

#### D-ST-02. 답변 정리

`POST /api/onboarding/story-answers/{questionKey}/summary` · 1차

- 요청 `VersionRequest {expectedVersion}`. 처리: 답이 유효(8.3절)하지 않으면 422 `VALIDATION_FAILED`. `summaryText = trim(answerText + "\n" + detailText)`(빈 값 제외)를 저장하고 `summarizedAt`을 기록한다. AI를 호출하지 않는다. 같은 정리면 no-op. 확정 상태를 바꾸지 않는다.
- 응답 200 `StoryAnswer`(`summaryCurrent`로 ‘정리한 뒤 답이 바뀌었어요’ 표시를 판단). 테이블: `story_answer`.

#### D-ST-03. 생각을 꺼내는 질문

`POST /api/onboarding/story-answers/{questionKey}/followup` · 1차

- 대상: `ORIGIN`·`PRINCIPLE`·`CUSTOMER`만(그 밖 422). 요청 `VersionRequest`.
- 처리: 서버의 고정 문구 v1(`questionContent.js` `followup`과 같은 문장)을 `followupText`에 기록한다. 이미 같으면 no-op. 답·확정에 영향 없음. 후속에서 AI 질문으로 바꾸더라도 이 API를 범용 프롬프트로 열지 않는다.
- 응답 200 `StoryAnswer`. 테이블: `story_answer`.

### 6.4 후보 항목(첫 방향·브랜드 7영역·디자인 5항목)

항목 코드는 `DIRECTION` 1개, `BRAND_*` 7개, `DESIGN_*` 5개다(7.3절). 후보는 생성 묶음(`generationNo`)마다 3개이며, 화면에는 현재 묶음만 보인다. 이전 묶음과 후보별 편집문은 DB에 남는다.

**현재 묶음**은 `choice_item.current_generation_no`가 가리키는 묶음 하나이며, 표시·선택·편집·확정은 이 묶음 후보만 대상으로 한다. 새 테이블 없이 기존 `generation_no`(항목 안 순번)와 `choice_candidate.ai_job_id`(묶음을 만든 작업)로 식별한다. 선택·편집 요청의 후보는 (1) 경로 항목 소속(아니면 404, DB 복합 FK로도 보장)과 (2) 현재 묶음 소속(아니면 409 `CANDIDATE_NOT_CURRENT`, 항목 잠금 안에서 서비스가 검사)을 모두 확인한다. 묶음 번호는 결과 적용 때 `MAX(generation_no)+1`로 정하므로 실패·취소한 작업은 번호를 쓰지 않는다. 이전 묶음은 보존만 하며 조회·복원 API와 화면은 만들지 않는다.

#### D-CH-02. 후보 3안 생성 접수

`POST /api/onboarding/choice-items/{itemKey}/generations` · 1차 · `Idempotency-Key` 필수

- 요청 `ChoiceGenerationRequest {expectedVersion}`(항목 version).
- 선행 조건(422 `PREREQUISITE_NOT_READY`): DIRECTION은 ABOUT 준비, BRAND_*는 START 준비, DESIGN_*는 BRAND·PRODUCTS 준비. BRAND·DESIGN은 같은 그룹의 앞 항목이 모두 확정이어야 한다(현재 `reachable`).
- 처리 순서: 루트 잠금 → 공통 접수 게이트(4.2절, `ai_job_acceptance_gate` 행 잠금) → 멱등 키 조회(3.6절) → 항목 잠금 → `expectedVersion` 검사 → 진행 중 작업이 있으면 409 `AI_JOB_IN_PROGRESS` → 입력 스냅샷(8.3절 근거, 공방 이름, DESIGN은 확정한 브랜드 문장)·근거 해시·생성 입력 해시·`expectedItemVersion`(접수 후 version) 고정 → `ai_job` PENDING INSERT, `choice_item.pending_ai_job_id` 설정, 항목 version 증가 → 커밋 후 202. 접수는 현재 후보·편집·선택·확정을 바꾸지 않는다.
- 결과 적용은 4.2절. 적용되면 새 묶음이 현재 묶음이 되고 선택·확정이 비워진다(현재 `replaceCandidates`와 같음). 이전 묶음의 편집문은 화면에서 사라지지만 DB에 보존한다. 확정 결과 버전(`content_revision`)은 그대로다.
- 생성 실패·취소·`SOURCE_CHANGED`: 새 후보를 저장하지 않는다. 현재 묶음·후보별 편집·선택·확정은 접수 전 그대로이며, 바뀐 것은 `pending_ai_job_id`가 비워지고 항목 version이 오른 것뿐이다.
- 응답 202 `AiJobAccepted`. 테이블: `ai_job`, `choice_item`, `choice_candidate`, `creator_profile`, `story_answer`.

```http
POST /api/onboarding/choice-items/BRAND_STORY/generations
Content-Type: application/json
Idempotency-Key: 019a52d0-0000-7000-8000-000000000101

{"expectedVersion": "1"}
```

```json
{"data": {"aiJobId": "501", "purpose": "BRAND_LAYER", "status": "PENDING", "statusUrl": "/api/ai-jobs/501", "pollAfterMs": 2000, "replayed": false}, "meta": {"requestId": "req_gen", "replayed": false}}
```

#### D-CH-03. 후보 선택

`PUT /api/onboarding/choice-items/{itemKey}/selection` · 1차

- 요청 `SelectionRequest {expectedVersion, candidateId}`. 후보가 이 항목 소속이 아니면 404, 현재 묶음이 아니면 409 `CANDIDATE_NOT_CURRENT`.
- 처리: 같은 후보면 no-op. 다르면 `selected_candidate_id` 변경, 확정 해제, version 증가. **후보별 편집문은 지우지 않는다**(다른 후보로 갔다 돌아와도 남음).
- 응답 200 `ChoiceItemResult {choiceItem, results: []}`. 테이블: `choice_item`, `choice_candidate`.

#### D-CH-04. 후보별 편집문 저장

`PUT /api/onboarding/choice-items/{itemKey}/candidates/{candidateId}/edit` · 1차

- 요청 `CandidateEditRequest {expectedVersion(항목), editedText}`. `editedText`는 0~5,000자 문자열(빈 문자열 허용, null 불가).
- 검증: 현재 선택한 후보만 편집한다(현재 `editChoice`). 아니면 422 `CANDIDATE_NOT_SELECTED`, 과거 묶음이면 409.
- 처리: 같은 값이면 no-op. 다르면 해당 후보의 `edited_text`·`edited_at` 저장, 항목 확정 해제, 항목 version 증가. 다른 후보의 편집문은 그대로다. 편집 중 입력은 프론트가 디바운스해 보낸다.
- 응답 200 `ChoiceItemResult`. 테이블: `choice_item`, `choice_candidate`.

#### D-CH-05. 항목 확정

`POST /api/onboarding/choice-items/{itemKey}/approval` · 1차

- 요청 `VersionRequest {expectedVersion}`.
- 검증: 선택 없음 422 `CHOICE_NOT_SELECTED`. 확정 문장(`text`)이 BRAND는 trim 후 5자 이상, DIRECTION·DESIGN은 비어 있지 않아야 한다(422, `fieldErrors[0].field="text"`). D-CH-02와 같은 선행 조건.
- 처리: 이미 확정이고 version이 같으면 200 반복 응답(`results`는 빈 배열). 아니면 `approved_at` 설정, version 증가. 같은 트랜잭션에서 결과 버전을 기록한다(8.5절): DIRECTION 확정 → 출처 `BRAND_FIRST_DOCUMENT`; 이 확정으로 BRAND 7개·DESIGN 5개가 **모두 확정 상태가 되면**(마지막 항목이든, 앞 항목을 고쳐 다시 확정했든) → 출처 `BRAND_DOCUMENT`·`DESIGN_SYSTEM`. 직전 확정본과 본문이 같으면 새 버전을 만들지 않는다(U-05 결정).
- 응답 유실 후 재전송: 같은 `expectedVersion`은 이미 올라간 version과 달라 409이며, 프론트는 D-ON-01로 확정과 결과 버전을 확인한다. 재전송이 결과 버전을 하나 더 만들지 않는다.
- 응답 200 `ChoiceItemResult {choiceItem, results: 이번에 새로 기록한 ResultVersion[]}`. 테이블: `choice_item`, `choice_candidate`, `content_document`, `content_revision`.
- 현재 프론트와의 차이(서버 연동 때 반영, DESIGN.md): 프론트는 마지막 항목(7번째·5번째)을 확정할 때만 브랜드 문서·디자인 자산을 기록한다. 앞 항목만 고쳐 다시 확정하면 새 버전이 남지 않는다. 서버는 그룹 전체가 확정 상태가 되는 확정마다 기록해 확정 본문과 결과물이 어긋나지 않게 한다.

```json
{
  "data": {
    "choiceItem": {"itemKey": "BRAND_VISUAL", "approved": true, "approvedAt": "2026-11-22T05:20:00.000000Z", "version": "6", "...": "..."},
    "results": [{"resultId": "88", "documentId": "40", "resultSource": "BRAND_DOCUMENT", "documentType": "BRAND_DOCUMENT", "title": "나의 공방 브랜드 문서", "version": 2, "body": "브랜드의 약속 (미션·비전·가치)\n...", "confirmedAt": "2026-11-22T05:20:00.000000Z"}]
  },
  "meta": {"requestId": "req_approve", "replayed": false}
}
```

### 6.5 단계 정리

#### D-CP-01. 단계 정리 만들기

`POST /api/onboarding/checkpoints/{stageKey}/build` · 1차

- 요청: 없음. 정리 화면 진입 시 호출한다(현재 `CheckpointPage`의 자동 준비).
- 처리: 단계가 준비되지 않았으면 422 `STAGE_NOT_READY`. 현재 입력 서명 해시(8.4절)를 계산해 저장된 `input_hash`와 같으면 no-op으로 현재 정리를 반환한다. 다르면 결정적 템플릿(`checkpoint-v1`, 현재 `buildCheckpointSections`와 같은 문장)으로 `sections`를 만들고 `input_hash`·`built_at`을 바꾸며 `accepted_at`을 비운다(재구성한 정리는 다시 확인). AI를 호출하지 않는다.
- 응답 200 `CheckpointResult {checkpoint, result: null}`. 트랜잭션: 루트 잠금 → 입력 읽기 → `onboarding_checkpoint` UPDATE. 테이블: `onboarding_checkpoint`와 단계 입력 테이블.

#### D-CP-02. 단계 정리 확인

`POST /api/onboarding/checkpoints/{stageKey}/acceptance` · 1차

- 요청 `CheckpointAcceptRequest {expectedVersion, inputHash}`. `inputHash`는 화면에 보인 정리의 `inputHash`다.
- 검증: 정리 없음 409 `CHECKPOINT_NOT_BUILT`. 요청 해시·저장 해시·현재 계산 해시가 모두 같아야 한다. 다르면 409 `CHECKPOINT_INPUT_CHANGED`(프론트는 D-CP-01로 다시 만든다). 단계가 준비되지 않았으면 422 `STAGE_NOT_READY`(서명에 들어가지 않는 준비 조건, 예: 같은 문장의 다른 첫 방향 후보를 다시 골라 DIRECTION 확정이 풀린 경우).
- 판정 순서(2026-11-24 사용자 결정): 루트 잠금 → 정리 행 잠금 → 정리 없음 409 → **이미 확인됐고 세 해시가 같으면 `expectedVersion`과 관계없이 200 반복 응답**(연결된 결과 버전, D-IM-08과 같은 방식: 응답 유실 뒤 재전송이 409가 되지 않는다) → `expectedVersion` 409 → 해시 불일치 409 → 단계 준비 422 → 확인·기록.
- 처리: 위 반복 응답이 아니면 `accepted_at` 설정, 같은 트랜잭션에서 출처 `CHECKPOINT_{STAGE}` 결과 버전 기록(다섯 단계는 서로 다른 출처·문서, 직전 확정본과 같은 본문이면 기존 버전), `accepted_revision_id` 연결.
- 응답 200 `CheckpointResult {checkpoint, result: ResultVersion}`. 완료 여부는 D-ON-01로 다시 읽는다. 테이블: `onboarding_checkpoint`, `content_document`, `content_revision`.

### 6.6 상품

#### D-PD-02. 상품 초안 만들기

`POST /api/products` · 1차 · `Idempotency-Key` 필수 (B부 EP-PD-02 대체)

- 요청 `ProductCreate`: 모두 선택 — `name`, `material`, `price`, `sizeDescription`, `productionMethod`, `description`. 프론트는 현재처럼 ‘만드는 작품’ 첫 줄과 ‘재료와 기법’을 미리 채워 보낼 수 있다.
- 처리: 필수값을 강제하지 않는다(이름 없는 상품 허용). `price`는 Money12 또는 null(0 허용, 진행 조건은 양수). 서버가 `creatorProfileId=1`을 정한다.
- 응답 201 `Product`, 재전송 200 `replayed=true`(3.6절). 트랜잭션: `product` INSERT. 테이블: `product`.

#### D-PD-04. 상품 정보 저장

`PATCH /api/products/{productId}` · 1차 (B부 EP-PD-04 대체)

- 요청 `ProductPatch {expectedVersion!, name?, material?, price?, sizeDescription?, productionMethod?, description?}`.
- 처리: 임시 저장이며 필수값을 강제하지 않는다. 사실 필드가 바뀌면 version 증가, 후속용 `verification_status`는 `UNCONFIRMED`로 되돌린다. 단계 진행(‘다음으로’)의 이름·소재·양수 가격 검사는 프론트 화면 검사와 서버 판정(`basicReady`, PRODUCTS 준비, 제작 0단계 검사)이 맡는다. 숨김 상품은 409 `RESOURCE_ARCHIVED`(현재 화면엔 숨김 없음).
- 응답 200 `Product`. 테이블: `product`.

### 6.7 사진

사진 칸(`productImageId`)은 올린 순서(`sortOrder`)로 쌓이고, 바꾸기를 해도 칸·순서·요청 문구는 유지된다. 대표 사진은 계산값이다(8.7절). **현재 사진**은 `product_image` 행이며 상품당 최대 10장이다(3.2절). 교체 전 원본은 `product_image_original`에 따로 기록되어 목록·대표 사진·정리 서명·10장 계산에 들어가지 않는다.

**파일 수명 구분**: 서버 파일은 (가) 현재 사진(`product_image.storage_key`가 참조), (나) 교체 전 보관 원본(`product_image_original.storage_key`가 참조), (다) 실패한 업로드·교체가 남긴 미참조 파일 세 가지다. 자동 정리 대상은 (다) 중 만든 지 24시간이 지난 파일뿐이다. (나)는 1차에서 자동 삭제하지 않으며, 영구 보관을 약속하지 않고 정리 정책(보관 기간·삭제 화면)은 후속 결정이다(U-03).

#### 사진 저장소 설정(`PRODUCT_IMAGE_STORAGE_ROOT`)

(가)·(나)·(다) 파일을 모두 담는 서버 디렉터리다. DB에는 저장 키(UUID 문자열)만 있고, 파일은 이 디렉터리 바로 아래에 저장 키 이름(확장자 없음)으로 저장된다. 원래 파일명·형식은 DB에만 있다. 구현은 `ProductImageFiles`다.

- **연결**: `application.properties`의 `product.images.storage-root=${PRODUCT_IMAGE_STORAGE_ROOT:}`. 값은 (1) OS 환경변수 `PRODUCT_IMAGE_STORAGE_ROOT` 또는 (2) 루트 `.env`(DB 변수와 같은 `spring.config.import=file:../.env[.properties]`, backend 디렉터리에서 실행)에서 온다. 둘 다 있으면 Spring Boot 외부 설정 우선순위에 따라 OS 환경변수가 이긴다. 기본값은 빈 문자열이며 **대체 디렉터리는 없다**. 값을 바꾸면 서버를 다시 시작한다.
- **`.env` 표기**: `.env`는 `.properties` 형식으로 읽힌다. 역슬래시가 이스케이프 문자이므로 `C:\ax\photos`는 `C:axphotos`(상대 경로)가 되어 거부된다. `.env`에는 슬래시(`C:/...`)나 겹 역슬래시(`C:\\...`)를 쓴다. OS 환경변수에는 역슬래시를 그대로 써도 된다.
- **경로 조건**(요청마다 검사, 하나라도 어기면 아래 503):
  - 절대 경로여야 한다. **상대 경로는 기준 디렉터리 없이 거부한다**(작업 디렉터리 기준으로 해석하지 않는다). Windows의 `C:photos`처럼 드라이브만 붙은 경로도 상대 경로다.
  - 이미 있는 디렉터리여야 한다. 서버는 디렉터리를 만들지 않는다.
  - 정규화한 경로가 실제 경로(`toRealPath`)와 같아야 한다. 경로 자체나 상위 폴더가 심볼릭 링크·Windows 디렉터리 정션이면 거부한다. Windows의 대소문자 차이·끝 구분자·슬래시 표기는 허용한다.
  - 파일은 서버가 만든 UUID 저장 키로만 열고(사용자 파일명은 경로에 쓰지 않음), 링크를 따라가지 않으며(`NOFOLLOW_LINKS`), 새 파일은 기존 파일을 덮어쓰지 않는다(`CREATE_NEW`).
- **권한**: 서버 실행 계정이 이 디렉터리에서 파일 목록·읽기·쓰기·삭제를 할 수 있어야 한다. 쓰기 권한은 시작 시 미리 검사하지 않고 파일을 쓸 때 실패하면 503이다. 다른 파일과 섞지 않는 **전용 디렉터리**를 쓴다(정리 작업이 UUID 이름 파일을 다룬다).
- **위치**: 저장소(Git 작업 트리) 밖을 권장한다. `frontend/public`·`frontend/dist`·`backend/src/main/resources/static` 등 정적 리소스 경로에 두지 않는다. 사진은 D-IM-03으로만 내보낸다.
- **미설정·사용 불가 시 응답**: 서버는 정상 시작한다(시작 시 검사 없음). 파일을 다루는 요청만 503 `SERVICE_UNAVAILABLE`(`"잠시 후 다시 시도해 주세요."`, `fieldErrors: []`, `details: {}`)이며 경로·저장 키는 응답하지 않는다.
  - D-IM-02: 멱등 키 재생·상품 확인(404)·상한 사전 검사(422)와 형식·크기·디코딩 검사(413·415·422)를 먼저 하고, 유효한 파일을 쓸 때 503. DB 행은 생기지 않는다.
  - D-IM-03: 상품·사진 확인(404) 뒤 파일을 읽을 때 503. 설정은 맞지만 참조 파일이 없거나 크기가 DB와 다를 때도 503.
  - D-IM-04: 형식 검사 뒤 상품·사진 확인보다 먼저 새 파일을 쓰므로 유효한 파일이면 503(이전 사진·검수 상태 유지).
  - 파일을 다루지 않는 상품·사진 API(D-PD-02·04, D-IM-05~08 등)는 영향이 없다.
  - 1시간마다 도는 미참조 파일 정리는 값이 비면 건너뛰고, 값이 있으나 조건을 어기면 그 회차가 실패해 서버 로그에 남는다.
- **Git 제외**: 경로는 `.env`(`.gitignore`의 `.env`)나 OS 환경변수에만 둔다. 저장소 밖 디렉터리를 쓰면 Git과 무관하다. 저장소 안에 둘 수밖에 없으면 이름을 `uploads/`로 한다(`.gitignore`의 `uploads/`가 어느 깊이에서든 제외). 커밋 전 `git status`로 사진 파일이 보이지 않는지 확인한다.
- **격리 통합 테스트**: `integrationTest`는 `application-isolated.properties`만 읽으므로 이 값이 비어 있고, 개발용 사진 디렉터리를 사용하지 않는다. 사진 파일을 쓰는 통합 테스트는 테스트 전용 임시 디렉터리를 `product.images.storage-root`로 지정한다.

설정 예(경로는 예시이며 코드에 넣지 않는다):

```properties
# Windows 로컬, 루트 .env (슬래시 표기)
PRODUCT_IMAGE_STORAGE_ROOT=C:/ax-coaching-data/product-images
```

```powershell
# Windows: 디렉터리 만들기(서버는 만들지 않음)
New-Item -ItemType Directory -Force C:\ax-coaching-data\product-images
# .env 대신 사용자 환경변수로 둘 때(새 터미널·IDE에서 적용)
[Environment]::SetEnvironmentVariable('PRODUCT_IMAGE_STORAGE_ROOT', 'C:\ax-coaching-data\product-images', 'User')
```

```bash
# Linux 배포: 서비스 계정 전용 디렉터리
sudo install -d -m 700 -o <서비스계정> -g <서비스그룹> /var/lib/ax-coaching/product-images
export PRODUCT_IMAGE_STORAGE_ROOT=/var/lib/ax-coaching/product-images
# systemd 단위 파일이면: Environment=PRODUCT_IMAGE_STORAGE_ROOT=/var/lib/ax-coaching/product-images
```

현재 `spring.config.import=file:../.env[.properties]`는 `optional:`이 없어 실행 디렉터리 상위에 `.env`가 없으면 서버가 시작하지 않는다(기존 DB 설정과 같은 동작). 배포 방식은 검토 대상이며 이 절은 그 동작을 바꾸지 않는다.

**보존·백업 주의**:

- DB의 `product_image.storage_key`·`product_image_original.storage_key`와 디렉터리 파일이 한 쌍이다. 파일만 지우거나 옮기거나 이름을 바꾸면 해당 사진의 D-IM-03이 503이 된다. 경로를 바꿀 때는 서버를 멈추고 파일을 이름 그대로 새 디렉터리로 모두 옮긴 뒤 값을 바꾼다.
- 백업은 서버를 멈추고 DB와 디렉터리를 함께 하거나, DB 덤프 **뒤에** 파일을 복사한다. 파일을 먼저 복사하면 그 사이 올린 사진이 DB에는 있고 파일 백업에는 없을 수 있다. 복원은 같은 시점의 DB와 파일을 함께 한다.
- DB만 과거 시점으로 되돌리면 그 뒤에 올린 파일은 미참조 (다)가 되어 정리 작업(만든 지 24시간 경과)이 지운다. 필요한 파일은 DB 복원 전에 따로 보관한다.
- 한 디렉터리를 서로 다른 DB(개발 DB·격리 테스트 DB·다른 개발자의 DB)와 공유하지 않는다. 정리 작업은 연결된 DB에서만 참조를 확인하므로 다른 DB가 참조하는 파일을 지울 수 있다.
- 실제 작품 사진이므로 백업본도 Git·공유 드라이브의 공개 위치·정적 웹 경로에 두지 않는다.

#### D-IM-02. 사진 1장 올리기

`POST /api/products/{productId}/images` · 1차 · `Idempotency-Key` 필수 · multipart

- 요청 `ImageUpload`: `file!`, `expectedProductVersion!`, `cutCode?`(생략 시 서버가 8.7절 규칙으로 배정).
- 처리 순서:
  1. 파싱·멱등 키 형식 → 멱등 키 조회(있으면 3.6절 재생·409로 끝).
  2. 잠금 없는 사전 검사: 상품 존재, 현재 사진 10장 이상이면 422 `IMAGE_LIMIT_EXCEEDED`(빠른 거절, 최종 판정 아님).
  3. 트랜잭션 밖: 형식·크기·디코딩 검사(413·415·422 `INVALID_IMAGE`), 파일 SHA-256·요청 해시 계산, 새 저장 키(추측할 수 없는 무작위 이름)로 파일 쓰기.
  4. 트랜잭션: 상품 행 `FOR UPDATE` 잠금 → `expectedProductVersion` 검사(409) → **잠금 안에서 현재 사진 수를 다시 세어 10장 이상이면 422 `IMAGE_LIMIT_EXCEEDED`** → 컷 배정 → `product_image` INSERT(`sortOrder`=현재 최대+1, 키·해시) → 상품 version 증가·확인 상태 초기화 → 커밋.
  5. 4가 실패(검증·버전·상한·키 UNIQUE 위반·DB 오류)하면 3에서 쓴 파일을 지운다. 지우기에 실패한 파일은 (다)로 남아 정리된다. 키 UNIQUE 위반이면 3.6절대로 재생·409를 응답한다.
- 동시 업로드: 같은 상품의 모든 업로드 트랜잭션이 상품 행을 잠그므로 개수 확인과 INSERT가 직렬화된다. 두 탭이 같은 version으로 동시에 보내면 늦은 쪽은 409이고, 다른 version 경로로 들어와도 잠금 안 재계산 때문에 10장을 넘지 않는다.
- 여러 장·일부 실패: 프론트는 선택한 최대 5장을 파일마다 **새 멱등 키**로 순서대로 보내고, 각 성공 응답의 상품 version을 다음 요청에 쓴다. 결과는 파일별로 성공(서버 `productImageId`)과 실패(파일명·오류 코드)를 나눠 보여주고 성공한 사진은 유지한다(현재 `saved`·`problems`와 같음). 남은 칸보다 많이 고른 경우도 앞 파일부터 보내 상한에 걸린 파일만 `IMAGE_LIMIT_EXCEEDED`로 안내한다. 네트워크 오류로 결과를 모르는 파일은 그 파일의 키로 같은 요청을 다시 보내 중복 없이 결과를 확인한다. 실패로 확정된 파일만 사용자가 다시 고를 때 새 키를 쓴다.
- 응답 201 `ImageResult {image, product: ProductHead}`, 재전송 200. 오류: 413 `FILE_TOO_LARGE`, 415, 422 `INVALID_IMAGE`·`IMAGE_LIMIT_EXCEEDED`, 409. 테이블: `product`, `product_image`.

```http
POST /api/products/12/images
Content-Type: multipart/form-data; boundary=----b
Idempotency-Key: 019a52d0-0000-7000-8000-000000000201

------b
Content-Disposition: form-data; name="expectedProductVersion"

4
------b
Content-Disposition: form-data; name="file"; filename="front.jpg"
Content-Type: image/jpeg

(바이너리)
------b--
```

#### D-IM-03. 사진 파일 읽기

`GET /api/products/{productId}/images/{imageId}/file` · 1차 (B부 EP-IM-03 대체)

- 해당 상품의 사진인지 확인하고 서버 저장 키로만 읽는다. 응답은 이미지 바이트(envelope 없음), 검증된 `Content-Type`, `Cache-Control: private, max-age=300`, `ETag`(저장 키 기반). 바꾼 사진은 새 ETag다.

#### D-IM-04. 사진 파일 바꾸기

`PUT /api/products/{productId}/images/{imageId}/file` · 1차 · multipart

- 요청 `ImageReplace`: `file!`, `expectedVersion!`(사진), `expectedProductVersion!`.
- 처리: 형식·크기·디코딩 검사 → 새 파일을 새 저장 키로 쓰기(트랜잭션 밖) → 트랜잭션: 상품·사진 잠금, 두 버전 검사 → **이전 파일의 저장 키·파일명·형식·크기·업로드 시각을 `product_image_original`에 INSERT** → 같은 행의 `storage_key`·파일명·형식·크기·`file_replaced_at` 갱신, **검수 체크 5개·`review_approved_at`·합성 요청안·선택·배경 분리 요청을 초기화**(요청 문구는 유지, 현재 `replace`와 같음), 사진·상품 version 증가 → 커밋. 현재 사진 수는 그대로다(상한 검사 없음).
- 실패: 새 파일 쓰기나 트랜잭션 중 어느 단계가 실패해도 롤백되어 이전 파일 연결·검수·요청안 상태가 그대로이고 보관 원본 행도 생기지 않는다. 쓴 새 파일은 지우며, 지우지 못하면 미참조 파일(위 (다))로 정리된다.
- 성공 뒤 이전 파일은 보관 원본 행이 참조하므로 추적 정보가 사라지지 않고 자동 정리 대상이 아니다. 일반 사진 목록·대표 사진·D-IM-03에서는 열 수 없다(조회 API 없음). 현재 브라우저도 이전 Blob을 지우지 않는다.
- 재전송: 멱등 키를 받지 않는다. 응답 유실 후 같은 요청은 409이며 프론트는 재조회로 바뀐 사진을 확인한다. 버전 검사 때문에 보관 원본이 중복 기록되지 않는다.
- 응답 200 `ImageResult`. 테이블: `product`, `product_image`, `product_image_original`.

#### D-IM-05. 요청 문구·검수 체크·요청안 선택 저장

`PATCH /api/products/{productId}/images/{imageId}` · 1차

- 요청 `ImagePatch {expectedVersion!, requestPrompt?, reviewChecks?, selectedRequestNo?}`. `reviewChecks`는 `{shape, pattern, color, detail, lighting}` 중 바꿀 항목만 boolean.
- 처리: 체크가 바뀌면 검수 확정 해제. `selectedRequestNo` 변경(0~2, 요청안이 있어야 함)은 검수 체크 전체와 확정 해제(현재 요청안 선택 동작과 같음). `requestPrompt` 변경은 확정에 영향 없음. 사진 version만 증가하며 상품 version·정리 서명에는 영향이 없다(파일이 아님).
- 응답 200 `ImageResult`. 테이블: `product_image`.

#### D-IM-06. 배경 분리 요청 기록

`POST /api/products/{productId}/images/{imageId}/cutout-request` · 1차

- 요청 `VersionRequest`(사진). 처리: `cutout_requested_at` 기록. 결과 이미지를 만들지 않는다. 응답의 `ProductImage.cutoutNote`는 고정 안내(‘실제 이미지 AI는 연결 전이라 결과 이미지는 없어요’). 이미 요청했으면 시각을 갱신한다.
- 응답 200 `ImageResult`. 테이블: `product_image`.

#### D-IM-07. 합성 요청안 3개 만들기

`POST /api/products/{productId}/images/{imageId}/composition-requests` · 1차

- 요청 `VersionRequest`. 처리: 저장된 `requestPrompt`와 고정 템플릿(`photo-request-v1`, 현재 `photoComposeRequests`와 같음)으로 요청안 3개 `{title, text, reason}`을 만들어 저장하고 `selectedRequestNo=null`. 이미지를 만들지 않으며 화면은 ‘이미지가 아닌 요청안’으로 표시한다. 동기 처리이므로 늦은 결과 문제가 없다.
- 응답 200 `ImageResult`. 테이블: `product_image`.

#### D-IM-08. 검수한 원본 확정

`POST /api/products/{productId}/images/{imageId}/review-approval` · 1차

- 요청 `VersionRequest`. 검수 5항목이 모두 true가 아니면 422 `PHOTO_REVIEW_INCOMPLETE`. 이미 확정이면 200 반복 응답. 아니면 `review_approved_at` 설정, 사진 version 증가. 대표 사진 계산이 바뀔 수 있다.
- 응답 200 `ImageResult`. 테이블: `product_image`.

### 6.8 제작 작업 초안

제작 초안은 작가가 입력한 준비 정보이며 AI 결과·확정 결과물이 아니다. 확정 결과물 수(D-RS-01 `totalElements`)에 포함하지 않는다.

#### D-WK-01. 제작 작업 목록

`GET /api/work-projects` · 1차

- 요청: `page`(기본 0), `size`(기본 100, 1~100). 정렬 고정: `createdAt DESC, workProjectId DESC`(현재 `sortWorkDrafts`: 만든 순서의 역순).
- 응답 200 `Page<WorkProject>`. 기록 없음은 200 `items: []`. 오류는 빈 목록으로 보내지 않는다(3.3절). 테이블: `work_project`, `product`(존재 확인).
- query 오류(구현 시 보완): 정수 형식이 아닌 값(`01`·`+1`·`1.0`·빈 값), `page`·`size` 밖의 파라미터(`sort` 등), 같은 파라미터 반복은 400 `INVALID_REQUEST`, 정수의 범위 밖과 시작 위치 `page × size` > 2147483647은 422 `VALIDATION_FAILED`(`fieldErrors`). 판정 순서·상세는 [3.3절 목록 query 공통 규칙](#list-query)이다. 프로필 행이 없으면 빈 목록이 아니라 503 `INITIALIZATION_REQUIRED`.

#### D-WK-02. 제작 작업 최초 저장

`POST /api/work-projects` · 1차 · `Idempotency-Key` 필수

- 요청 `WorkCreate {workType!, productId?, title?}`. 프론트는 현재처럼 대표 상품과 ‘상품명(없으면 공방명) + 유형’ 이름을 미리 정해 보낸다.
- 검증: `productId`가 있으면 존재해야 한다(없으면 422 `VALIDATION_FAILED`; feat/auth 이후에는 없거나 남의 상품이 404 `RESOURCE_NOT_FOUND`, 머리말 계정 전환 범위·AUTH-FINAL 확인). 숨김 상품은 422. 상품은 `FOR SHARE`로 읽어 존재·숨김 확인부터 INSERT 커밋까지 공유 잠금을 유지한다(동시 상품 수정은 이 커밋을 기다리고, 이미 진행 중인 상품 수정이 있으면 생성이 그 커밋 뒤의 상태로 판정한다).
- 처리: `status=DRAFT`, `step=0`, `context`·`concept`=null, version 0. 같은 키·같은 요청은 기존 작업 200(`replayed=true`), 같은 키·다른 요청은 409(프론트는 새 키로 재시도).
- 응답 201 `WorkProject`, `Location: /api/work-projects/{id}`. 테이블: `work_project`.

```http
POST /api/work-projects
Content-Type: application/json
Idempotency-Key: 4b0c3f0e-5d2a-4b8e-9a51-2f5f0c7d1a10

{"workType": "DETAIL_PAGE", "productId": "12", "title": "예시 상품 상세페이지"}
```

#### D-WK-03. 제작 작업 조회

`GET /api/work-projects/{workProjectId}` · 1차

- 응답 200 `WorkProject`. 없는 ID는 404(프론트 ‘작업을 찾을 수 없어요’), 저장소 오류는 5xx(‘작업을 열 수 없어요’)로 구분한다. 새 작업을 만들지 않는다.

#### D-WK-04. 저장·단계 이동

`PATCH /api/work-projects/{workProjectId}` · 1차

- 요청 `WorkPatch {expectedVersion!, title?, productId?, context?, concept?, step?}`. `step`은 0~3(이번 단계에서 연결한 단계).
- 단계 검사: 요청 `step`이 저장된 `step`보다 크면(‘다음으로’) 병합 후 상태로 그 앞 단계를 모두 검사한다 — 0단계: 상품 선택 및 그 상품의 소재·양수 가격(422 `PRODUCT_NOT_READY`), 1단계: 제목, 2단계: 전하고 싶은 이야기(422 `WORK_STEP_INCOMPLETE`, `fieldErrors`). 같거나 작은 `step`(‘지금 저장하기’·‘저장하고 나가기’·‘이전으로’)은 필수값을 검사하지 않는다(현재 임시 저장 규칙과 같음).
- 상품 참조(구현 시 보완, 확정): 요청 본문의 `productId` 키 유무로 구분한다(기존 ID와 같은지 다른지로 구분하지 않는다).
  - **명시적 지정**(`"productId": "12"`): 기존 ID와 같아도 D-WK-02와 같이 존재·비숨김을 검사한다. 숨김·없는 상품은 422 `VALIDATION_FAILED`(`fieldErrors[].field=productId`)이며 함께 보낸 값도 저장하지 않는다(feat/auth 이후 없거나 남의 상품은 404 `RESOURCE_NOT_FOUND`, 숨긴 내 상품은 그대로 422; AUTH-FINAL 확인).
  - **생략**: 저장된 연결을 그대로 둔다. 연결 뒤 숨겨진 상품도 유지하고(`productAvailable=false`) 임시 저장(같은·이전 단계)은 허용한다.
  - **`null`**: 연결을 해제한다(단계 상승이 없으면 상품 검사 없음).
  - **단계 상승**: 병합 결과의 상품으로 0단계를 검사한다. 상품 없음·숨김·소재 없음·가격 0 이하는 422 `PRODUCT_NOT_READY`(생략으로 유지한 숨김 상품 포함).
  - 상품은 `FOR SHARE`로 읽고(잠금 순서 `work_project` → `product`) 커밋까지 유지한다.
- 단계 검사는 `PRODUCT_NOT_READY`를 먼저 보내고, 그다음 누락 필드를 모아 `WORK_STEP_INCOMPLETE`로 보낸다. 거절된 요청은 함께 보낸 값도 저장하지 않는다(트랜잭션 롤백).
- 처리: 실제로 바뀌면 version 증가·`updatedAt` 갱신. 같은 상태는 no-op(버전 검사 후). 409 `VERSION_CONFLICT`면 프론트는 입력을 유지하고 ‘다른 탭에서 이 작업이 저장됐어요’와 ‘최신 저장본 불러오기’를 보인다.
- 응답 200 `WorkProject`. 트랜잭션: `work_project` 잠금 → 상품 읽기 → UPDATE. 테이블: `work_project`, `product`.

```json
{"expectedVersion": "2", "context": "작은 선물을 찾는 분께 제작 과정을 소개하고 싶어요.", "step": 3}
```

### 6.9 확정 결과물

#### D-RS-01. 확정 결과물 버전 목록

`GET /api/results` · 1차

- 요청: `page`(기본 0), `size`(기본 100, 1~100), `documentType?`(목록 분류: BRAND_DOCUMENT·DESIGN_ASSET·STAGE_SUMMARY, W2-7부터 PRODUCT_DESCRIPTION 포함, 현재 `ResultsPage`의 `type` 필터), `resultSource?`(문답 결과 출처 8종 중 하나. 상품 소개글은 출처가 없으므로 이 필터에 걸리지 않는다).
- query 오류: 알 수 없는·반복 파라미터와 위 목록에 없는 `documentType`(FUNDING_STORY 포함)·`resultSource`(대소문자 변형·빈 값 포함)는 400 `INVALID_REQUEST`, 그 뒤 `page`·`size`의 형식 400·범위 422·시작 위치(`page × size` > 2147483647) 422는 [3.3절 목록 query 공통 규칙](#list-query)이다. 분류와 출처가 서로 맞지 않는 조합은 오류가 아니라 200 빈 목록이다.
- 처리: 세션 프로필의 결과 문서 두 종류의 확정 버전을 **한 질의로** `confirmedAt ASC, resultId ASC` 순서·하나의 페이지 계약으로 반환한다. ① 문답 결과 문서(`result_source IS NOT NULL`) ② (W2-7, WU-03 변경) 제작 작업의 상품 소개글(`document_type = PRODUCT_DESCRIPTION`이고 `work_project_id IS NOT NULL`, `result_source` NULL). 버전이 목록에 오는 조건은 **그 버전 자신의 `confirmed_at`이 있는 것**뿐이다: 문서의 현재 글 포인터는 확정 근거가 아니며, 확정하지 않은 `MANUAL_EDIT`·`AI_GENERATED`·`REVIEW_APPLIED` 버전은 오지 않고 사용자가 확정한 `REVIEW_APPLIED`는 온다. 한 번 확정한 버전은 확정 포인터가 다른 버전으로 옮겨도 계속 오며 본문은 바뀌지 않는다(과거 확정 이력 전부). 버전 번호는 문서마다 1부터이므로 **문서는 `documentId`로 구분한다**(`BRAND_FIRST_DOCUMENT` v2와 `BRAND_DOCUMENT` v2, 같은 제목·같은 번호의 두 소개글은 서로 다른 문서). 제작 초안(`work_project`)은 포함하지 않는다. 문답 결과 행의 값·순서·의미는 W2-7 전과 같다(D-ON-01 `resultHeads`와 D-CH-05·D-CP-02의 결과 묶음도 문답 결과만 다룬다).
- 내보내기·복사·인쇄는 현재처럼 브라우저가 이 본문으로 만든다. 서버 파일 생성 API를 두지 않는다. 소개글도 이 목록의 행(선택한 확정 버전의 본문)을 그대로 내보내며 추가 AI 작업·저장 요청이 없다.
- 질의는 문서를 같은 질의에서 함께 읽어 행마다 문서·상품·작업을 따로 읽지 않는다(페이지 질의 1회 + 개수 질의 1회).
- 응답 200 `Page<ResultVersion>`. 테이블: `content_document`, `content_revision`.

### 6.10 AI 작업

#### D-AI-01. 작업 상태 조회

`GET /api/ai-jobs/{jobId}` · 1차 (B부 EP-AI-01 대체)

- 응답 200 `AiJob`. 실패·취소도 조회 자체는 200이다. 스냅샷·멱등 키·프롬프트·비밀키는 반환하지 않는다.

#### D-AI-02. 작업 취소

`POST /api/ai-jobs/{jobId}/cancellation` · 1차

- 요청: 없음. 처리(4.3절): 종료 상태면 200 no-op. PENDING이면 `CANCELLED`·`finishedAt` 기록. RUNNING이면 `cancelRequestedAt` 기록(상태는 작업 종료 때 `CANCELLED`). 두 경우 모두 대상 항목의 `pending_ai_job_id`가 이 작업이면 비우고 항목 version을 올린다.
- 응답 200 `AiJob`. 트랜잭션: (AUTH-1-2B) 별도 읽기 전용 트랜잭션에서 세션 프로필 범위로 작업을 일반 조회해 없거나 다른 계정의 작업이면 잠금 없이 404 → 쓰기 트랜잭션 `ai_job` 잠금(같은 프로필 조건) → 루트 잠금 → `choice_item`. 프로필 조건을 붙인 `FOR UPDATE`만으로는 InnoDB가 PK 행 잠금을 먼저 기다리므로 다른 계정의 실행·결과 저장 중 남의 요청이 기다렸다. 테이블: `ai_job`, `choice_item`.

## 7. DTO

### 7.1 응답 DTO

모든 필드를 반환하며 nullable은 null이다. `(파생)`은 저장하지 않고 조회 때 계산한다.

| DTO | 필드 |
| --- | --- |
| OnboardingState | `profile`: CreatorProfile · `progress`: OnboardingProgress · `storyAnswers`: StoryAnswer[5](sortOrder ASC) · `choiceItems`: ChoiceItem[13](DIRECTION, BRAND 0~6, DESIGN 0~4) · `checkpoints`: Checkpoint[5](ABOUT→DESIGN) · `products`: Product[](createdAt ASC, productId ASC) · `primaryProductId`: ID 또는 null (파생) · `resultHeads`: ResultHead[](기록이 있는 문서만) · `status`: OnboardingStatus (파생) |
| OnboardingStatus | `complete`: boolean · `firstBlocked`: `{stageKey, reason: NOT_READY 또는 NOT_ACCEPTED}` 또는 null · `stages`: `{stageKey, ready, checkpointStatus}`[5] |
| CreatorProfile | `creatorProfileId` · `creatorName` · `workField` · `representativeWorks` · `productionMethod` · `workshopName` · `activityYears`(integer 또는 null) · `region` · `regionCode` · `referenceLink` · `careerDescription` · `introduction` · `version` · `createdAt` · `updatedAt` |
| OnboardingProgress | `lastQuestionPath` · `positions`: `{ABOUT, START, BRAND, DESIGN}`(각 string 또는 null) · `brandIntroSeen`: boolean · `positionUpdatedAt` |
| StoryAnswer | `storyAnswerId` · `questionKey` · `sortOrder` · `answerText` · `detailText` · `skipped` · `summaryText` · `summarizedAt` · `followupText` · `valid`(파생, 8.3절) · `summaryCurrent`(파생: summaryText가 지금 답으로 만든 정리와 같은지) · `version` · `updatedAt` |
| ChoiceItem | `choiceItemId` · `itemGroup` · `itemKey` · `sortOrder` · `generationNo`(integer 또는 null) · `candidates`: ChoiceCandidate[](현재 묶음, candidateNo ASC, 없으면 []) · `selectedCandidateId` · `text`(파생: 선택 후보의 편집문, 없으면 원문, 선택 없으면 "") · `approved`(파생: approvedAt≠null) · `approvedAt` · `candidatesStale`(파생, 8.3절) · `pendingAiJobId` · `version` · `updatedAt` |
| ChoiceCandidate | `choiceCandidateId` · `candidateNo`(0~2) · `title` · `summary` · `originalText` · `editedText`(string 또는 null) · `reason` · `evidenceText` · `attributes`(DESIGN만 객체, 그 밖 null) · `editedAt` · `createdAt` |
| Checkpoint | `stageKey` · `sections`: `{heading, body}`[] 또는 null · `inputHash` · `builtAt` · `acceptedAt` · `acceptedResultId` · `currentInputHash`(파생) · `status`(파생: NOT_BUILT, STALE, READY, ACCEPTED, NEEDS_RECHECK) · `version` |
| Product | `productId` · `name` · `material` · `sizeDescription` · `price`(Money12 또는 null) · `productionMethod` · `description` · `features` · `careInstructions` · `verificationStatus` · `verifiedAt` · `archivedAt` · `basicReady`(파생) · `primaryImageId`(파생) · `images`: ProductImage[](sortOrder ASC) · `version` · `createdAt` · `updatedAt` |
| ProductHead | `productId` · `version` · `basicReady` · `primaryImageId` |
| ProductImage | `productImageId` · `productId` · `originalFilename` · `contentType` · `byteSize`(10진 문자열) · `sortOrder` · `cutCode` · `imageUrl`(파생: D-IM-03 경로) · `requestPrompt` · `cutoutRequestedAt` · `cutoutNote`(파생, 요청 시 고정 문구) · `compositionRequests`: `{title, text, reason}`[3] 또는 null · `selectedRequestNo` · `reviewChecks`: `{shape, pattern, color, detail, lighting}` · `reviewApprovedAt` · `fileReplacedAt` · `altText` · `version` · `createdAt` · `updatedAt` |
| WorkProject | `workProjectId` · `workType` · `title` · `productId` · `productAvailable`(파생: 상품이 있고 숨김이 아님) · `context` · `concept` · `status` · `step` · `version` · `createdAt` · `updatedAt` |
| ResultVersion | `resultId`(content_revision ID) · `documentId`(문서 식별) · `resultSource`(문답 결과의 출처. **상품 소개글은 null**, 가짜 출처를 만들지 않는다) · `documentType`(목록 분류, BRAND_DOCUMENT·DESIGN_ASSET·STAGE_SUMMARY·PRODUCT_DESCRIPTION) · `title` · `version`(integer, revisionNo) · `body` · `confirmedAt` · `sourceType`(그 버전의 출처: 문답 결과 COMPOSED, 소개글 MANUAL_EDIT·AI_GENERATED·REVIEW_APPLIED) · `productId`·`workProjectId`(상품 소개글만, 문답 결과는 null) · `latestConfirmed`(boolean: 이 버전이 문서의 확정 포인터가 가리키는 최신 확정본인가. 최대 번호가 아니라 포인터 기준) — 마지막 네 필드는 W2-7에서 추가했고 기존 소비자는 무시해도 된다 |
| ResultHead | `resultSource` · `documentType` · `latestResultId` · `latestVersion` · `confirmedAt`. 기록이 있는 출처마다 1개 |
| AiJob | `aiJobId` · `productId`(문답 작업은 null) · `purpose` · `status` · `simulated`(파생: mock 제공자) · `modelName` · `errorCode` · `errorMessage` · `cancelRequestedAt` · `startedAt` · `finishedAt` · `inputTokens` · `outputTokens` · `result`(SUCCEEDED만) · `pollAfterMs` · `sourceChanged`(파생) · `version` · `createdAt` · `updatedAt` |
| 결과 묶음 | `StoryAnswerResult {storyAnswer, directionItem}` · `ChoiceItemResult {choiceItem, results}` · `CheckpointResult {checkpoint, result}` · `ImageResult {image, product: ProductHead}`. D-PF-02는 `CreatorProfile`, D-PD-02·04는 `Product`를 그대로 반환한다. 쓰기 응답에 `OnboardingStatus`를 넣지 않는다(5장) |

### 7.2 요청 DTO

`!` 필수, `?` 선택. 길이는 UTF-16 코드 단위.

| DTO | 필드와 제한 |
| --- | --- |
| VersionRequest | expectedVersion! |
| ProgressUpdate | lastQuestionPath?(string, 6.1절 형식) · positions?(`{ABOUT?, START?, BRAND?, DESIGN?}`, `?`로 시작 ≤100) · brandIntroSeen?(true). 하나 이상 |
| ProfilePatch | expectedVersion!; creatorName?(≤100) · workField?(≤200) · representativeWorks?(TEXT) · productionMethod?(TEXT) · workshopName?(≤150) · activityYears?(1~99) · region?(≤150) · regionCode?(1자) · referenceLink?(≤500) · careerDescription?(TEXT) · introduction?(TEXT). 모두 nullable |
| StoryAnswerPatch | expectedVersion!; answerText?(TEXT, MONTHLY_GOAL은 6.3절 형식) · detailText?(TEXT) · skipped?(boolean). answerText·detailText nullable |
| ChoiceGenerationRequest | expectedVersion!(항목) |
| SelectionRequest | expectedVersion!, candidateId! |
| CandidateEditRequest | expectedVersion!, editedText!(0~5,000, null 불가) |
| CheckpointAcceptRequest | expectedVersion!, inputHash!(64자 소문자 16진) |
| ProductCreate | name?(≤200) · material?(≤500) · price?(Money12) · sizeDescription?(≤500) · productionMethod?(TEXT) · description?(TEXT). 모두 nullable |
| ProductPatch | expectedVersion!; ProductCreate 필드 중 하나 이상 |
| ImageUpload | multipart: file!, expectedProductVersion!(문자열), cutCode?(7.3절). null 문자열 금지 |
| ImageReplace | multipart: file!, expectedVersion!, expectedProductVersion! |
| ImagePatch | expectedVersion!; requestPrompt?(≤1,000, nullable) · reviewChecks?(boolean 부분 객체) · selectedRequestNo?(0~2 또는 null) |
| WorkCreate | workType! · productId?(ID 또는 null) · title?(≤200, nullable) |
| WorkPatch | expectedVersion!; title?(≤200) · productId?(ID) · context?(TEXT) · concept?(TEXT) · step?(0~3). title·productId·context·concept nullable |

### 7.3 코드값

| 필드 | 허용 값 |
| --- | --- |
| questionKey | ORIGIN(시작 계기), PRINCIPLE(지키는 생각), CUSTOMER(떠올린 고객), IMPRESSION(바라는 인상), MONTHLY_GOAL(이번 달 목표) |
| itemGroup / itemKey | DIRECTION: DIRECTION · BRAND: BRAND_MISSION(미션·비전·가치), BRAND_ESSENCE(에센스·퍼스널리티), BRAND_STORY(브랜드 스토리), BRAND_TARGET(타깃·제공 가치), BRAND_POSITIONING(포지셔닝), BRAND_VOICE(말투·슬로건), BRAND_VISUAL(시각 방향) · DESIGN: DESIGN_PALETTE(컬러 팔레트), DESIGN_TYPOGRAPHY(서체 조합), DESIGN_LOGO(로고), DESIGN_FORMAT(채널별 판형), DESIGN_STYLE(스타일 시트) |
| stageKey | ABOUT, START, BRAND, PRODUCTS, DESIGN |
| checkpointStatus | NOT_BUILT, STALE(다른 입력으로 만든 정리, 미확인), READY(현재 입력의 정리, 미확인), ACCEPTED, NEEDS_RECHECK(확인했으나 입력이 바뀜) |
| cutCode | FRONT(정면 컷), TOP(위 컷), SIDE(옆 컷), ANGLE_45(45도 컷), DETAIL(디테일 컷) |
| workType | DETAIL_PAGE(상세페이지), SNS_IMAGE(SNS 한 장), WEB_LAYOUT(웹 시안), PRINT(인쇄물) |
| work status | DRAFT(작성 중) |
| resultSource(문서 식별) | BRAND_FIRST_DOCUMENT(`brand-first-document`), BRAND_DOCUMENT(`brand-document`), DESIGN_SYSTEM(`design-system`), CHECKPOINT_ABOUT·CHECKPOINT_START·CHECKPOINT_BRAND·CHECKPOINT_PRODUCTS·CHECKPOINT_DESIGN(`question-checkpoint-{about…design}`). 괄호는 현재 프론트 `recordResult`의 `source` 값이며 이 8개가 현재 코드의 결과 출처 전부다 |
| documentType(결과 목록 분류) | BRAND_DOCUMENT(‘브랜드 문서’: BRAND_FIRST_DOCUMENT·BRAND_DOCUMENT), DESIGN_ASSET(‘디자인 자산’: DESIGN_SYSTEM), STAGE_SUMMARY(‘단계 정리’: CHECKPOINT_* 5개). 출처마다 고정이며 문서를 식별하지 않는다. 상품 글(B부)은 PRODUCT_DESCRIPTION·FUNDING_STORY |
| aiJob.purpose(A부) | ONBOARDING_DIRECTION, BRAND_LAYER, DESIGN_ITEM. B부 목적은 B7.1절 |
| aiJob.status | PENDING, RUNNING, SUCCEEDED, FAILED, CANCELLED |

## 8. 서버 판정 규칙

### 8.1 저장값과 화면값

현재 프론트 저장 필드와 서버 필드의 대응은 [ERD 1.4절](ERD.md#depth-storage)에 있다. 화면 문구(질문·안내·라벨)는 프론트가 소유하고, 서버는 판정·조합에 필요한 고정 템플릿(`checkpoint-v1`, `result-v1`, `photo-request-v1`, `depth-template-v1`, 고정 후속 질문 v1)만 소유한다. 템플릿을 바꾸면 버전 문자열을 올린다.

### 8.2 단계 준비와 완료

| 단계 | 준비 조건(`ready`) |
| --- | --- |
| ABOUT | `creatorName`·`workField`가 trim 후 비어 있지 않음 |
| START | DIRECTION 확정이고 `text` trim 후 비어 있지 않음 |
| BRAND | 7개 모두 확정이고 각 `text` trim 후 5자 이상 |
| PRODUCTS | `basicReady` 상품이 하나 이상(이름·소재 비어 있지 않음, 가격 > 0) |
| DESIGN | 5개 모두 확정이고 각 `text` trim 후 비어 있지 않음 |

`complete = 다섯 단계 모두 ready && checkpointStatus == ACCEPTED`. `firstBlocked`는 ABOUT부터 처음 막힌 단계와 이유다. 완료 여부를 영속 컬럼으로 저장하지 않는다. 완료 뒤 답을 바꿔 조건이 풀리면 즉시 `complete=false`가 되고 프론트는 현재처럼 문답 재개로 보낸다.

### 8.3 근거·유효 답·후보 근거 해시

- 유효 답: MONTHLY_GOAL은 양의 정수, 나머지는 trim 후 5자 이상.
- 근거(`evidence[i]`): `skipped`이거나 유효하지 않으면 "", 아니면 `answerText`와 `detailText`(비어 있지 않은 것)를 줄바꿈으로 이은 뒤 trim.
- 후보 근거(`basis`): DIRECTION = `[evidence[0..4], workshopName]`; BRAND i = `[e1, e3, e0, e2, works, "", e3][i]`(works = `representativeWorks · productionMethod`, 비어 있지 않은 것만); DESIGN_LOGO = `workshopName`; 그 밖 DESIGN = "". 정규 JSON(UTF-8)의 SHA-256을 `basis_hash`로 저장하고, 현재 값의 해시와 다르면 `candidatesStale=true`.

### 8.4 단계 정리 입력 서명

현재 `checkpointSignature`와 같은 입력을 정규 JSON으로 만들어 SHA-256(`signature_version=1`)한다.

| 단계 | 서명 입력 |
| --- | --- |
| ABOUT | creatorName, workField, representativeWorks, productionMethod, workshopName, activityYears, region, referenceLink(trim, 지역 코드 제외) |
| START | 다섯 답의 `[answerText, detailText, skipped]` + DIRECTION `text` |
| BRAND | 7개의 `[text, approved]` |
| PRODUCTS | 대표 상품의 `[productId, name, material, price, sizeDescription, productionMethod, description, 사진 [productImageId, originalFilename, storageKey 해시][]]`, 대표 상품 없으면 [] |
| DESIGN | 5개의 `[선택 후보 candidateNo, 후보 title, text, approved]` |

사진은 현재 파일명만 서명에 넣지만 서버는 같은 이름으로 바꾼 경우도 감지하도록 저장 키 해시를 더한다(의도적 강화). 정리 문장은 서명 입력만으로 만든다.

### 8.5 결과 본문 조합과 반복 확정

| 출처(`resultSource`) | 분류(`documentType`) | 기록 시점 | 제목·본문(`result-v1`) |
| --- | --- | --- | --- |
| BRAND_FIRST_DOCUMENT | BRAND_DOCUMENT | DIRECTION 확정 | `{공방명 또는 '우리 공방'} 첫 브랜드 문서` · DIRECTION `text` |
| BRAND_DOCUMENT | BRAND_DOCUMENT | 확정 뒤 BRAND 7개가 모두 확정 상태인 모든 확정 | `… 브랜드 문서` · `‘쉬운 이름 (영역 이름)\n문장’`을 빈 줄로 연결 |
| DESIGN_SYSTEM | DESIGN_ASSET | 확정 뒤 DESIGN 5개가 모두 확정 상태인 모든 확정 | `… 디자인 자산` · `‘항목 이름 · 후보 제목\n문장’`을 빈 줄로 연결 |
| CHECKPOINT_{ABOUT·START·BRAND·PRODUCTS·DESIGN} | STAGE_SUMMARY | 해당 단계 정리 확인 | `{단계 이름} 정리 문서` · `‘제목\n내용’`을 빈 줄로 연결 |

- **식별**: 문답 결과 문서는 `(creatorProfileId, resultSource)`로 하나다(DB UNIQUE). 분류(`documentType`)는 목록 필터용이라 같은 분류에 여러 문서가 있다(첫 브랜드 문서와 브랜드 문서는 둘 다 BRAND_DOCUMENT). 다섯 단계 정리·브랜드 문서·디자인 자산은 각각 독립된 문서와 버전 순번을 가진다. 문서는 출처의 첫 기록 때 만든다.
- 기록마다 `source_type=COMPOSED`, `confirmed_at`이 있는 새 revision을 만들고 current·confirmed 포인터를 함께 옮긴다. 따라서 문답 결과 문서의 confirmed 포인터는 항상 그 출처의 **직전 확정본**이다. `revisionNo`가 화면의 버전 번호(v1, v2…)다.
- **새 버전 판정**: 새 본문이 직전 확정본(confirmed 포인터)의 본문과 같으면 새 revision을 만들지 않고 기존 revision을 돌려준다(제목만 바뀐 경우도 같음, 현재 `recordResult`와 같음). 다르면 새 버전을 추가한다. 비교 대상은 직전 확정본 하나뿐이므로 A → B → A로 돌아오면 세 번째 A는 직전 B와 달라 v3이 된다. 과거 버전은 수정하지 않는다.
- **동시 확정·반복 요청**: 문답 쓰기는 루트 잠금으로 직렬화된다(8.9절). 기록은 그 안에서 문서 행을 `FOR UPDATE`로 잠근 뒤 직전 확정본 비교 → `MAX(revision_no)+1` INSERT를 한다. 문서가 없을 때의 동시 INSERT는 `(creator_profile_id, result_source)` UNIQUE로, 같은 순번은 `(content_document_id, revision_no)` UNIQUE로 막고, 위반은 롤백 후 오류(409 아닌 재시도 가능한 503)로 끝나 같은 버전이 두 번 생기지 않는다. 확정 요청의 반복은 D-CH-05·D-CP-02의 버전 검사로 같은 기록을 다시 만들지 않는다.
- 공방 기준을 고치거나 후보를 다시 준비해도 과거 결과 버전은 그대로다.

### 8.6 입력 변경과 확정·확인 무효화

| 변경 | 같은 트랜잭션에서 쓰는 것 | 파생으로 드러나는 것 |
| --- | --- | --- |
| 이야기 답·추가 설명·건너뛰기 | DIRECTION 확정 해제 | START 정리 서명 변경 → NEEDS_RECHECK/STALE, 후보 근거 변경 → candidatesStale |
| 작가 소개 | 없음 | ABOUT 서명, 공방명을 쓰는 후보(DIRECTION·DESIGN_LOGO) stale |
| 후보 선택·편집·새 묶음 적용 | 그 항목 확정 해제 | 그룹 단계 ready=false, 정리 서명 변경 |
| 상품 사실 필드·사진 파일 추가·교체 | (후속) 상품 확인 상태 초기화 | PRODUCTS 서명(대표 상품일 때) |
| 사진 검수·요청 문구·요청안 | 사진 검수 확정 해제(체크·요청안 선택 시) | 대표 사진 계산 |

다른 단계 입력·후보·편집·과거 결과 버전은 지우지 않는다.

### 8.7 사진 배정과 대표 선정

- `cutCode` 생략 시: 아직 쓰이지 않은 컷을 FRONT→TOP→SIDE→ANGLE_45→DETAIL 순으로 배정하고, 다 쓰였으면 `(기존 사진 수) mod 5` 위치의 컷(현재 업로드 규칙과 같음). 같은 컷 중복을 허용한다.
- 대표 사진(`primaryImageId`): `sortOrder` 순에서 `reviewApprovedAt`이 있는 첫 사진, 없으면 첫 사진, 없으면 null. 현재 사진(`product_image`)만 대상이며 교체 전 보관 원본은 후보가 아니다.
- 대표 상품(`primaryProductId`): 만든 순서에서 `basicReady`인 첫 상품, 없으면 첫 상품, 없으면 null. 별도 선택·순서 변경 API는 없다(화면 없음).

### 8.8 제작 단계 검사

현재 `workStepError`와 같다: 0단계 상품 선택·소재·양수 가격, 1단계 제목, 2단계 이야기, 3단계 구성(4단계 진행 시, 이번에는 4단계가 없어 쓰지 않음). 앞 단계로 돌아가는 저장과 같은 단계 저장은 검사하지 않는다.

### 8.9 트랜잭션과 잠금 순서

- 문답 쓰기(D-ON-02, D-PF-02, D-ST-*, D-CH-*, D-CP-*)는 먼저 `onboarding_progress`(ID 1) 행을 잠가 직렬화한다(단일 사용자, 짧은 트랜잭션). 이어 `creator_profile` → `story_answer`(sortOrder) → `choice_item`(그룹·sortOrder) → `choice_candidate` → `onboarding_checkpoint` → `content_document`(출처 문서 행) → `content_revision` 순이다. D-PF-02도 예외 없이 루트를 먼저 잠그고, 루트가 없으면 503이다(6.2절). `creator_profile`을 `FOR UPDATE`로 잠그는 것은 D-PF-02(프로필 수정)뿐이며(AUTH-1-2A: AI 공통 게이트는 전용 행 `ai_job_acceptance_gate`, 4.2절), 다른 문답 쓰기는 루트 잠금 뒤 프로필을 일반 읽기로만 본다(루트 뒤의 첫 일반 읽기이므로 앞서 루트를 쥐었던 D-PF-02의 커밋을 본다). D-CH-02의 순서는 루트 → 게이트 → `choice_item` → `ai_job` INSERT(소유 프로필 FK 공유 잠금)이고 D-PF-02(루트 → 프로필)와 루트에서 직렬화된다. EP-WR-05·EP-RV-01은 루트를 잡지 않고 `work_project`(공유) → `content_document` → 게이트 → `ai_job` INSERT(프로필·상품 FK 공유 잠금)다. 게이트를 쥔 접수가 프로필 행을 기다릴 수는 있어도 프로필 행을 쥔 D-PF-02는 게이트를 기다리지 않으므로 순환이 없다. 결과 문서·상품·제작 INSERT의 FK 검사는 `creator_profile`에 공유 잠금을 걸지만 상품·제작 쓰기는 루트를 기다리지 않고 결과 문서 기록은 루트 뒤에서만 일어나므로 루트와 프로필 사이의 역순 대기는 없다.
- 상품·사진: `product` → `product_image` → `product_image_original`. 파일 쓰기는 트랜잭션 밖에서 새 저장 키로 하고, 트랜잭션이 실패하면 그 파일을 지운다(6.7절). 사진 개수 확인은 상품 행 잠금 안에서 한다. 문답 정리 확인은 상품을 잠그지 않는다. 확인 뒤 상품이 바뀌면 파생 상태가 NEEDS_RECHECK가 된다.
- 제작: `work_project` → (`product` 읽기). 제작 쓰기는 루트 잠금을 쓰지 않는다.
- AI 결과 적용·취소: `ai_job` → 루트 → `choice_item` → `choice_candidate`(W1 상품 소개글: `ai_job` → `content_document` → 일반 읽기, B13.8절). 일반 업무 쓰기는 `ai_job`을 잠그지 않는다. 접수는 기존 작업 행을 잠그지 않고(키로 읽고 새 행만 INSERT) 결과 적용·취소·복구는 게이트를 잡지 않으므로, 게이트를 쥔 채 루트·작업·문서·작업 행을 기다리는 경로가 없다.
- AI 실행 예약(W2-3-7A-R1-2, 4.2절 전역 실행 한도; AUTH-1-2A부터 게이트는 접수와 같은 `ai_job_acceptance_gate`): `ai_job`(PENDING 행) → 게이트 → RUNNING 수 일반 읽기 → 그 행 UPDATE(FK 열을 바꾸지 않아 FK 공유 잠금 없음). 게이트를 쥐는 경로 중 작업 행도 쥐는 것은 이 경로뿐이고 작업 행을 먼저 잡는다. 게이트를 먼저 잡으면 실행 예약(게이트 → 작업 J), PENDING 문답 작업 J의 취소(J → 루트), D-CH-02(루트 → 게이트)가 순환하므로 이 순서를 바꾸지 않는다. 어떤 테이블도 `ai_job_acceptance_gate`를 참조하지 않으므로 FK 검사가 게이트에 공유 잠금을 거는 일은 없다. 결과 적용·취소·복구는 여전히 게이트를 기다리지 않는다. 실행 예약은 게이트를 쥔 접수가 커밋할 때까지 기다린다. AUTH-1-2A부터 실행 예약은 `creator_profile`을 읽거나 잠그지 않으므로, 프로필 자식 행(상품·제작·결과 문서·이야기 답 등) INSERT의 미커밋 FK 공유 잠금이나 D-PF-02의 프로필 잠금을 직접 기다리지 않는다(이전에는 프로필 행이 게이트라 기다렸다, W2-3-7A-R1-3 측정은 B14.15). 간접 대기는 남는다: 어떤 프로필을 D-PF-02가 잠근 동안 그 프로필의 접수는 게이트를 쥔 채 `ai_job` INSERT에서 기다리고, 그동안 모든 계정의 접수·실행 예약이 게이트에서 기다린다(대기 시간은 D-PF-02의 짧은 트랜잭션 보유 시간만큼, 순환 없음). 교착이 없다는 판단은 코드 분석이다. W2-3-7A-R1-3의 집중 검증(접수·취소·실행 예약·결과 반영·복구·FK 공유 잠금 조합별 5회, B14.15)에서 1213은 관찰되지 않았으나 모든 실행 순서의 증명은 아니다.
- 모든 쓰기 응답은 커밋 뒤에 보낸다. 커밋 실패는 500/503이며 성공으로 표시하지 않는다.

## 9. 시나리오 점검(문서 검토 결과, 실행 테스트 아님)

| 시나리오 | 계약상 결과 |
| --- | --- |
| 후보 A 선택·편집 → B 선택 → A 재선택 | A 편집문이 남아 `text`에 반영. 각 선택마다 확정 해제(D-CH-03·04) |
| 편집 있는 상태에서 다시 준비 | 프론트가 확인을 받은 뒤 D-CH-02. 적용 시 새 묶음·선택 없음·미확정. 이전 묶음·편집문은 DB 보존, 확정 결과 버전 유지 |
| 생성 중 다른 탭에서 같은 항목 선택·편집 | 항목 version 변경 → 결과 미적용 `FAILED/SOURCE_CHANGED`, 편집 보존 |
| 브랜드 후보 생성 중 다른 탭에서 이야기 답 수정 | 생성 입력 해시 불일치 → 결과 미적용 `FAILED/SOURCE_CHANGED`. 현재 묶음·편집·선택·확정 그대로, 다시 준비 안내 |
| 다시 준비 실패·취소 | 새 후보 없음. 현재 묶음·편집·선택·확정 유지, `pendingAiJobId=null`, 항목 version만 증가 |
| 과거 묶음 후보 ID로 선택·편집 | 같은 항목이면 409 `CANDIDATE_NOT_CURRENT`, 다른 항목이면 404 |
| 생성 중 중단 후 즉시 재요청 | 이전 작업 pending 해제·`CANCELLED`, 새 작업만 적용. 실행 중이던 외부 호출은 과금될 수 있음 |
| 생성 중 화면 이탈 | 작업 계속, 조건 만족 시 적용. 재방문 시 D-ON-01로 새 후보 확인 |
| 같은 생성 요청 응답 유실·재전송 | 같은 키 → 기존 작업 202 `replayed=true`, 작업 하나 |
| 확정 뒤 이야기 답 수정 | DIRECTION 확정 해제, START 정리 NEEDS_RECHECK, `complete=false`, 다른 단계 입력·결과 버전 보존 |
| 같은 문장으로 다시 확정 | 결과 새 버전 없음, 기존 버전 반환 |
| 브랜드 3번째 항목만 고쳐 다시 확정 | 나머지 6개가 확정 상태이므로 출처 BRAND_DOCUMENT 새 버전(현재 프론트와 다른 의도적 개선, U-05 결정) |
| 브랜드 문장 A → B → A로 각각 그룹 확정 | v1(A), v2(B), v3(A). 직전 확정본과만 비교 |
| 두 탭에서 같은 항목을 동시에 확정 | 루트 잠금으로 직렬화, 먼저 커밋한 쪽만 확정·기록, 늦은 쪽은 version 불일치 409. 결과 버전 1개 |
| 확정 응답 유실 후 재전송 | 409(version 이미 증가) → D-ON-01로 확정·버전 확인. 추가 버전 없음 |
| 다섯 단계 정리 확인 | 출처 CHECKPOINT_ABOUT…DESIGN이 각각 별도 문서·v1부터. 한 단계 재확인이 다른 단계 버전을 바꾸지 않음 |
| 첫 브랜드 문서와 브랜드 문서 | 둘 다 분류 BRAND_DOCUMENT지만 출처가 달라 문서·버전 순번이 따로 |
| 정리 화면을 연 사이 다른 탭이 답 변경 | 확인 요청 409 `CHECKPOINT_INPUT_CHANGED` → 다시 만들기 |
| 두 탭에서 같은 제작 작업 저장 | 먼저 커밋한 쪽만 저장, 늦은 쪽 409·입력 유지·이전 입력으로 보관 |
| 두 탭에서 서로 다른 작업 저장·새 작업 생성 | 행 단위 저장이라 서로 영향 없음 |
| ‘이 작업 시작하기’ 연속 클릭·응답 유실 | 같은 키 → 작업 하나, 두 번째는 200 `replayed=true` |
| 사진 5장 중 2장 실패 | 3장 저장·2장 파일별 안내, 상품 version은 성공 수만큼 증가 |
| 현재 8장인 상품에 5장 선택 | 앞 2장 저장, 뒤 3장 422 `IMAGE_LIMIT_EXCEEDED` 파일별 안내 |
| 9장인 상품에 두 탭이 동시에 1장씩 | 상품 행 잠금으로 직렬화. 한쪽만 저장(10장), 다른 쪽 409(버전) 또는 422(상한). 11장 없음, 실패 쪽 파일 삭제 |
| 사진 업로드 응답 유실 후 같은 키 재전송 | 기존 사진 200 `replayed=true`, 중복 행 없음. 재전송 사이에 그 사진이 교체됐으면 교체된 현재 상태 반환 |
| 같은 키로 다른 파일 전송 | 파일 SHA-256이 달라 409 `IDEMPOTENCY_KEY_REUSED` |
| 10장인 상품의 사진 교체 | 허용(현재 사진 수 불변), 이전 파일은 보관 원본 행으로 기록 |
| 사진 교체 중 DB 실패 | 새 파일 삭제, 이전 파일·검수 상태 유지, 보관 원본 행 없음 |
| 사진 교체 성공 | 이전 파일 → `product_image_original` 행(자동 삭제 안 함, 목록·대표 사진 제외), 검수·요청안·선택·배경 분리 요청 초기화 |
| 사진 교체 응답 유실 후 재전송 | 409(버전) → 재조회로 교체 확인, 중복 교체·중복 보관 행 없음 |
| 제작 목록 조회 실패 | 5xx → ‘불러올 수 없음’ 안내, ‘0개’로 표시하지 않음 |
| 신규 사용자 재접속 | D-ON-01 `lastQuestionPath=null`, complete=false → 소개 |
| 브라우저에 시연 자료가 있는 채로 서버 연동 첫 접속 | 서버 빈 상태(200)대로 소개부터. 브라우저 자료를 읽어 채우거나 지우지 않고, 자동 이전되지 않는다는 안내만 보임(10장) |
| 서버 연동 중 D-ON-01 503·네트워크 실패 | 다시 시도 안내. 소개(신규)로 보내거나 브라우저 자료로 대신 보여주지 않음 |
| 미완료 사용자 재접속 | `lastQuestionPath`를 프론트가 선행 조건에 맞춰 재개, 관리 주소 직접 접근은 처음 막힌 문답으로 |
| 완료 사용자 재접속(`/`) | complete=true → 항상 `/work`. 관리 주소 직접 접근·새로고침은 그 화면 유지 |
| 다른 기기에서 이어 하기 | 서버 저장본으로 재개. 저장하지 않은 입력(탭 임시 보관)은 그 기기에만 있음 |

### 9.1 구현 순서

**서버 구현 단위.** 각 단위는 앞 단위만으로 저장·검증·응답이 완결되게 나눴다. 테이블·FK 순서는 ERD 5장과 같다. 초기화는 서버 시작 시 실행하는 재실행 가능 트랜잭션이며 단위마다 자기 테이블의 초기 행을 더한다(없는 행만 INSERT, 기존 행·입력은 건드리지 않음). 읽기·쓰기 API는 초기 행을 만들지 않는다.

| 단위 | 테이블 | API | 완료 확인(구현 후 실행) |
| --- | --- | --- | --- |
| 1. 작가·공방 프로필 | `creator_profile` | D-PF-01, D-PF-02 | 초기화 2회 실행해도 ID=1 한 행·기존 입력 유지 / 행 없음 503 `INITIALIZATION_REQUIRED` / `creatorName=null` 등 임시 저장 / 생략=유지·null=비우기·공백만→null / 범위 밖 422 / 같은 version 두 요청 중 늦은 쪽 409 / 커밋 뒤 D-PF-01 재조회 값 일치 / no-op은 version 불변 |
| 2. 상품·사진 | `product`, `product_image`, `product_image_original`, 파일 저장소 | D-PD-02, D-PD-04, D-IM-02~08 | 멱등 재전송·키 재사용 409, 10장 상한·동시 업로드, 교체 실패 보존·성공 시 보관 원본, D-IM-03 파일 재조회 |
| 3. 제작 초안 | `work_project` | D-WK-01~04 | 멱등 생성, 단계 검사, 409, 목록·단건 재조회 |
| 4. 문답 진행·이야기·후보 | `onboarding_progress`, `story_answer`, `ai_job`, `choice_item`, `choice_candidate` | D-ON-02, D-ST-01~03, D-CH-02~04, D-AI-01·02 | 초기 행 추가, DIRECTION 확정 해제, mock 생성·취소·늦은 결과 미적용, 현재 묶음 검사 |
| 5. 확정·정리·결과물 | `content_document`, `content_revision`, `onboarding_checkpoint` | D-CH-05, D-CP-01·02, D-RS-01 | 출처별 문서·버전, 반복 확정·A→B→A, 다섯 정리 독립, D-RS-01 재조회 |
| 6. 문답 전체 조회 | (읽기만) | D-ON-01 | 1~5의 모든 값과 `status`를 실제 저장값으로 계산. 신규(빈 상태)와 503 구분 |

2·3단위의 상품·사진 값 전체 재조회는 6단위 D-ON-01로 완성된다. 그 전에는 쓰기 응답과 D-IM-03·D-WK-*·서비스 수준 검증으로 확인하며, D-ON-01을 앞당겨 미구현 영역을 빈 값으로 채우지 않는다.

**프론트 연결 순서.** 서버 6단위가 준비된 뒤 시작한다. 일부 화면만 서버로 바꾸면 같은 문답 자료의 원본이 브라우저와 서버로 나뉘므로 단계별 부분 연결을 하지 않는다. 제작 초안·결과물도 같은 연결 작업에서 바꾼다.

1. D-ON-01로 진입·가드를 서버 판정으로 바꾸고 오류 화면을 분리한다. 기존 브라우저 자료 안내(10장)를 붙인다.
2. 작가 소개·처음 이야기·위치(D-PF-02, D-ST-*, D-ON-02)를 디바운스 저장으로 연결한다.
3. 후보 생성·선택·편집·확정(D-CH-*, D-AI-*)과 정리(D-CP-*)를 연결하고 `MockJobProvider`를 서버 작업 폴링으로 교체한다.
4. 상품·사진(D-PD-*, D-IM-*), 제작 초안(D-WK-*), 결과물(D-RS-01) 순으로 연결한다.

1~4는 한 연결 작업 안의 작업 순서이며, 배포·시연용으로 중간 상태를 내보내지 않는다.

## 10. 브라우저 자료와 서버 연동(U-01 결정)

**1차 서버 연동은 기존 브라우저 자료를 반입하지 않는다.** 서버 연동 모드에서 성공 저장본의 원본은 서버다.

| 항목 | 결정 |
| --- | --- |
| 반입 API | 만들지 않는다. 문답 v2·사진 Blob·제작 초안을 서버로 옮기는 엔드포인트·필드·테이블이 없다. |
| 브라우저 자료 보존 | localStorage v2(와 `:v1-backup`·`:unreadable-*` 접미사 키), 사진 IndexedDB, 제작 초안 IndexedDB, 이전 localStorage 제작 기록을 지우거나 고치지 않는다. 탭별 sessionStorage 임시 보관은 서버 저장 대기 입력용으로 계속 쓴다(2.4절). |
| 병합·덮어쓰기 | 서버 자료와 브라우저 자료를 자동 병합하지 않고 어느 쪽도 다른 쪽으로 덮어쓰지 않는다. |
| 조회 실패 | 서버 조회 실패(5xx·503·네트워크)를 브라우저 자료로 조용히 대체하지 않는다. 다시 시도 안내를 보인다. |
| 빈 서버와 실패 구분 | 200 빈 상태(초기 행만 있음)는 신규 사용자로 진행한다. 실패는 신규 사용자가 아니다(3.3절, D-ON-01). |
| 안내 | 서버 연동 첫 화면에서 ‘이 브라우저의 시연 자료는 자동으로 옮겨지지 않는다’는 안내를 보인다(DESIGN.md). 안내 표시를 위해 기존 키·DB의 **존재 여부만** 확인할 수 있고, 그 내용을 서버 요청이나 화면의 업무 자료로 쓰지 않는다. |
| 이후 수동 반입 | 별도 작업으로 남긴다. 그때 정할 내용(기록용): 사용자의 명시적 1회 실행, 이전 ID(`product-…`·`photo-…`·`work-<UUID>`)를 생성 API의 `Idempotency-Key`로 써서 재실행 중복 방지와 ID 대응표 작성, 서버에 자료가 있으면 거절(병합 없음), `N년`이 아닌 활동 기간·알 수 없는 작업 유형·Blob 없는 사진·형식 초과 사진의 항목별 보고, 과거 결과 확정 시각·버전 번호를 위한 반입 전용 계약, 실패 시 브라우저 원본 보존과 부분 성공 보고. |

## 11. 기존 계약에서 바꾼 핵심

| 항목 | 이전(2026-11-03) | 개정 |
| --- | --- | --- |
| 범위 | 상품 소개글·펀딩 중심 Must | DEPTH 1차 연결(A부)을 먼저, 기존 기능은 후속(B부) |
| 프로필 | 경력·소개 중심 | 작품·재료와 기법·활동 기간·지역 코드·참고 링크 추가, 공방명 단일 소유 유지 |
| 상품 | 상품명 필수 | 임시 저장은 필수값 없음, 진행·완료 판정에서 이름·소재·양수 가격 검사. 0원 임시 저장 허용, 상한 Money12 |
| 상품 순서 | createdAt DESC | 문답·대표 상품은 만든 순서 ASC |
| 사진 | 요청당 1장, 상품당 10장, 검수 없음 | 요청당 1장 유지·선택 1회 5장은 프론트가 반복 전송, 상품당 현재 사진 10장(교체 전 보관 원본 제외), 컷·검수·교체·요청안 추가, 사진 version 추가, 교체 전 원본 기록(`product_image_original`) |
| 생성 POST 재전송 | 일반 POST는 멱등 키 없음 | 상품·사진·제작 작업 생성에 멱등 키(자원별 컬럼, 3.6절) |
| 쓰기 응답 | — | 문답 완료 판정(`status`)을 쓰기 응답에 넣지 않음. 개별 프로필 조회 D-PF-01 추가 |
| AI | 상품 글 목적, 취소 없음 | 문답 후보 목적 3개, CANCELLED와 결과 적용 중단, mock·BAZE 제공자 명시 선택(접수 때 제공자·모델 고정), 정리류는 AI 미사용 |
| 문서 | 상품에 속한 글만 | 상품과 무관한 문답 결과 문서, `(프로필, 출처)`로 식별·유형은 목록 분류, `COMPOSED` revision |
| 브랜드 기준 | `brand_guideline`만 | 7영역·5항목 원본은 `choice_item`이 소유. `brand_guideline`은 후속 전용 필드(명장 타이틀·피할 표현·확인된 역사)만 두고 7영역을 복제하지 않음 |

## 12. 결정 사항과 미결정 사항

U-01~U-05와 U-08은 결정되어 위 계약에 반영했다. U-06·U-07은 확정 계약이 아니며 결정 전 기본 동작을 따르고, 해당 구현을 시작하기 전에 사용자 결정을 받는다. 두 항목은 1차 구현 단위(9.1절)를 막지 않는다.

| ID | 내용 | 상태 | 결정·결정 전 계약 |
| --- | --- | --- | --- |
| U-01 | 기존 브라우저 자료(문답 v2·사진·제작 초안)의 서버 반입 | **결정**(사용자, 2026-11-22) | 1차 반입 없음, 브라우저 자료 보존, 자동 병합·덮어쓰기 없음, 서버가 원본, 조회 실패를 브라우저 자료로 대체하지 않음, 빈 서버와 실패 구분, 자동 이전 없음 안내. 수동 반입은 별도 작업(10장) |
| U-02 | 상품당 사진 누적 상한 | **결정**(사용자) | 현재 사진 10장, 선택 1회 5장(프론트)과 구분, 보관 원본 제외, 교체는 수 불변, 상품 행 잠금 안 재계산, 일부 실패 파일별 구분·같은 키 재전송(3.2절, 6.7절) |
| U-03 | 교체 전 사진 원본 | **결정**(사용자) | 1차 자동 삭제 없음, `product_image_original`로 추적, 목록·대표 사진 제외, 실패 시 기존 연결·검수 보존, 미참조 실패 파일만 정리, 영구 보관 약속 없음, 정리 정책은 후속(6.7절) |
| U-04 | 서버 입력 상한(일반 TEXT 5,000자, 월 목표 999,999, 활동 기간 1~99년 등)과 프론트 입력 제한 적용 시점 | **결정**(기술 판단) | 3.2절·7.2절 값을 서버 검증에 쓰고 초과는 422(잘라 저장하지 않음). 프론트는 서버 연결 작업에서 같은 상한을 입력 필드에 적용한다. 이유: 값은 ERD 컬럼 크기·CHECK와 같고, U-01로 기존 브라우저 자료를 반입하지 않아 상한을 넘는 기존 값이 서버로 들어올 경로가 없다. 기능 범위·사용자 데이터에 영향이 없다 |
| U-05 | 브랜드 문서·디자인 자산 결과 버전 기록 시점 | **결정**(사용자) | 그룹 전체가 확정 상태가 되는 모든 확정에서 직전 확정본과 본문이 다르면 새 버전(A→B→A는 v3). 같은 본문은 새 버전 없음. 현재 프론트와 다른 점은 DESIGN.md에 반영(8.5절, D-CH-05) |
| U-06 | 실제 AI 제공자·모델·호출 비용 상한과 실호출 검증 범위 | 일부 결정(사용자, 2026-11-25: 제공자 BAZE Gateway) | `AI_PROVIDER=baze`로 선택하는 BAZE 제공자 구현(4.1절). 모델은 `BAZE_MODEL`로 지정하며 기본값·임의 가정 없음. 호출 비용 상한(작업당 `BAZE_MAX_TOKENS` 4,096 외)은 미결정이며 실호출은 사용자 승인 뒤에만 한다. 2026-11-26 사용자 승인 범위(최대 3회)에서 세 목적 각 1회 실호출 성공(입력 1,637~2,368·출력 746~1,769 토큰). 기본 설정은 mock |
| U-07 | 로그인 없는 쓰기 API의 배포 접근 범위(전용 기기·허용 네트워크) | 미결정(배포는 검토 대상) | 로컬 127.0.0.1 실행만. 배포를 정할 때 결정 |
| U-08 | 단계 정리 문단 상한과 D-CP-02 판정 | **결정**(사용자, 2026-11-24) | 정리 문단 본문 0~60,000자(ERD 4.26, 이전 5,000자는 유효 입력으로도 초과). D-CP-02는 이미 확인됐고 세 해시가 같으면 버전 검사 전에 200 반복 응답, 해시가 같아도 단계가 준비되지 않았으면 422 `STAGE_NOT_READY`(6.5절) |

## 13. 문서 적용 정보

- 기준: `origin/develop` `7a15d8d94786b40ce45213c7a81466d16ce2951a`. 이 커밋의 프론트 소스를 정적으로 추적했다.
- A부 엔드포인트 29개(모두 1차). 2026-11-22 보완에서 D-PF-01을 더했다. 2026-11-24 기준 28개 라우트 구현, 이후 D-ON-01까지 29개 모두 구현(목록은 머리말).
- B부: 기존 71개 중 A부와 경로가 같은 7개(EP-PF-01, EP-PF-02, EP-PD-02, EP-PD-04, EP-IM-02, EP-IM-03, EP-AI-01)는 A부 계약으로 대체했다. EP-PD-01, EP-PD-03, EP-IM-01은 1차에 구현하지 않으며(D-ON-01이 같은 자료를 반환) 후속에서 필요하면 A부 DTO로 구현한다. 나머지 61개는 후속 계약으로 보존했으며 A부와 즉시 호환되지 않는 부분은 B1절 영향표에 표시했다.
- 저장 구조는 ERD의 1차 13개 테이블(2026-11-22 보완에서 `product_image_original` 추가)이다.
- 이번 개정에서 서버·DB·브라우저·AI를 실행하지 않았다. 9장은 문서 검토이며 테스트 결과가 아니다.
- 2026-11-26: B부 Writing 1차(W1) 계약을 `origin/develop` `1427a5a` 기준으로 B13장에 정리했다(EP-WR-12·13 추가, W1 범위의 EP-WR-03·05~10 판정 개정). A부 29개 API의 계약은 바꾸지 않았다. 문서만 고쳤고 서버·DB·AI를 실행하지 않았다.
- 이전 판의 기준 자료(Notion ERD 2026-11-03, 정규화본 SHA-256 `00575a3449aebdfac8fe48afd49eb920255daecb8ff1a151cc0fb9da40997058`)는 B부의 출처로 남긴다.

---

# B부. 후속 계약(2026-11-03 작성분 보존)

이 부는 상품 소개글·펀딩글 생성/편집/확정, 진단, 검토, 펀딩 점검, SNS 주제·캡션, 고객 반응의 **후속 계약**이다. 현재 React에는 해당 화면이 없거나 비활성이며(2.3절), DEPTH 1차 연결 범위가 아니다. 근거 없이 삭제하지 않고 보존하되 다음을 적용한다.

- 이 부 안의 ‘n장’·‘n.m절’ 참조는 같은 부의 Bn장·Bn.m절을 뜻한다. 이전 판의 공통 규칙(2장)과 AI 공통 계약(3장)은 A부 3장·4장으로 옮겨 개정했으며 B부에도 적용한다. B부에만 쓰이는 이전 판 규칙은 B2장에 옮겼다. 이전 판 3.3절의 결과 링크 표는 B부 목적의 결과 링크로 유효하다(아래 B3장에 옮김).
- A부와 경로가 같은 엔드포인트는 A부 계약이 우선한다. 해당 항목에 `→ A부 대체`를 표시했다.
- 프로필·상품·사진·AI 작업의 DTO는 A부 7장을 따른다. B6.1·B6.3·B6.4·B6.6절은 A부 DTO로 대체했다.
- 상품명은 임시 저장에서 null을 허용한다(A부 3.7절). B부 기능(글 생성·진단·펀딩)은 실행 전에 상품명이 있는지 서버가 확인하고 없으면 422 `INSUFFICIENT_INPUT`이다.
- `content_document`는 상품에 속한 글(PRODUCT_DESCRIPTION, FUNDING_STORY)과 상품과 무관한 문답 결과 문서를 함께 담는다. B부 API(EP-WR-*)는 상품에 속한 글만 다루며, 문답 결과 문서는 A부 D-RS-01·D-CH-05·D-CP-02로만 읽고 쓴다. W1은 여기에 더해 제작 작업에 연결된 문서(`work_project_id IS NOT NULL`)만 다룬다(B13.3절).
- `brand_guideline`은 7영역·5항목을 복제하지 않는다. W1 상품 소개글의 브랜드 입력은 최신 확정 `BRAND_DOCUMENT` 결과 버전이다(B13.5절, `brand_guideline`은 아직 없음). 그 밖의 B부 AI 작업이 `brand_guideline`의 명장 타이틀·피할 표현·확인된 역사를 함께 읽는 방식은 해당 기능에서 정한다.

## B1. A부 변경이 B부에 미치는 영향

**B부는 보존한 후속 설계이며 A부와 즉시 호환된다고 가정하지 않는다.** 아래 ‘수정 필요’·‘재설계 필요’ 항목은 이번에 다시 설계하지 않았고, 해당 후속 기능을 시작할 때 API·ERD에 먼저 반영한다. 표에 없는 B부 계약도 A부 공통 규칙(3장)과 함께 다시 검토한다.

| 영역 | A부 변경 | B부 영향 | 판정 |
| --- | --- | --- | --- |
| 글 문서 식별 | `content_document`에 `creator_profile_id`(NOT NULL)·`result_source` 추가, `document_type`은 목록 분류 코드(BRAND_DOCUMENT·DESIGN_ASSET·STAGE_SUMMARY 추가), `singleton_type` 제거(ERD 4.9) | EP-WR-01은 `creator_profile_id=1`·`result_source=NULL`로 만들어야 한다. EP-WR-*는 `result_source IS NOT NULL`인 문답 결과 문서를 열람·수정·확정 대상에서 빼고 404로 다룬다. B6.9·B7.1의 `documentType` 값(PRODUCT_DESCRIPTION·FUNDING_STORY)은 그대로다. 상품만으로는 같은 상품의 여러 제작 작업을 구분할 수 없다 | **W1 반영**(B13.3절: `work_project_id` 추가, 작업 경로 EP-WR-12·13). 상품 경로 EP-WR-01·02는 후속 |
| 글 버전 출처 | `content_revision.source_type`에 COMPOSED 추가 | 위 404 규칙을 지키면 B부 응답에 COMPOSED가 나오지 않는다. `sns_post.source_revision_id`·`funding_check_run.content_revision_id`가 문답 결과 revision을 가리키지 않게 서비스 검사를 유지한다 | 호환(위 전제) |
| 상품명 | 임시 저장 null 허용 | B부 생성 전 상품명 검사(`INSUFFICIENT_INPUT`) | 반영됨(머리말) |
| 사진 | 현재 사진 10장, `product_image_original`, 사진 멱등 키 컬럼 | EP-IM-04(순서)는 현재 사진만 대상이라 규칙은 유지되나 응답 `ProductImagesMutation`·`ProductMutation`이 A부 `ImageResult`·`ProductHead`와 형태가 다르다. EP-IM-05(제거)는 행을 물리 삭제하면 멱등 키 기록이 사라져 같은 키 재전송이 새 사진을 만들고, 보관 원본 행의 FK(RESTRICT) 때문에 그대로는 삭제할 수 없으며, 삭제한 사진의 파일·보관 원본 수명이 정해지지 않았다 | EP-IM-04 응답 정리 필요, **EP-IM-05 재설계 필요** |
| AI 작업 | 문답 목적 3종, CANCELLED, 생성 입력이 바뀌면 결과 폐기(4.2절) | B부는 늦은 결과를 이력에 저장하고 current를 덮지 않는 목적별 규칙(ERD 8.2)을 유지한다. A부의 폐기 규칙을 B부 목적에 적용하지 않는다. `ai_job.idempotency_key`는 테이블 전체 UNIQUE라 함께 쓸 수 있다. 실제 코드는 목적별 `AiJobTarget` 하나를 요구하고(`AiJobTargets`), 워커·복구·취소는 목적과 무관하다 | 호환. W1은 writing의 `AiJobTarget`으로 재사용하고 D-AI-02 취소도 쓴다(B13.6절). W2 `CONTENT_REVIEW`는 coaching의 `AiJobTarget`으로 같은 방식을 쓴다(B14.6절, 계약). 그 밖의 B부 목적의 취소는 해당 기능에서 정한다 |
| 브랜드 기준 입력 | 7영역·5항목 원본은 `choice_item`, 확정본은 `BRAND_DOCUMENT` 결과 버전 | ERD 8.1의 B부 스냅샷 예시에는 `brandGuideline`만 있다. 현재 확정 문장과 최신 결과 버전 중 무엇을 넣을지, 일부 항목이 확정 해제된 상태에서 생성을 허용할지 정해지지 않았다 | **W1 반영**(B13.5절: 최신 확정 `BRAND_DOCUMENT` 결과 버전, writing 소유라 onboarding 의존 없음). 진단·검토·펀딩·SNS 스냅샷은 후속 |
| 상품 입력 | `product.features`·`care_instructions`·`verification_status`는 컬럼만 있고 쓰는 API 없음, `product_evidence` 없음 | EP-WR-05의 ‘features·careInstructions 중 하나’, ERD 8.1의 `evidence`는 실제 값이 생길 수 없다 | **W1 반영**(B13.5절: 실제로 저장되는 상품 필드만, 모든 값은 미확인 작가 입력) |
| 멱등 키 | A부 생성 3종은 자원별 컬럼(3.6절) | B부의 일반 POST(EP-WR-01, EP-EV-02, EP-FD-01, EP-FD-06, EP-CR-01, EP-CR-06)는 B2.4대로 키 없음. 같은 보장이 필요하면 해당 테이블 컬럼 추가를 후속에서 정한다 | W1의 문서 만들기(EP-WR-12)는 작업당 1문서 UNIQUE가 자연 키라 키 없이 반복 안전, AI 생성(EP-WR-05)은 `ai_job` 키. 나머지는 후속 결정 |
| 쓰기 응답 | 문답 쓰기 응답에서 `status` 제외 | B부 응답에는 원래 없음 | 영향 없음 |
| 오류 코드 | `CANDIDATE_NOT_CURRENT` 등 A부 전용 추가, `IMAGE_LIMIT_EXCEEDED`는 현재 사진 10장 기준 | B2.3과 충돌 없음 | 호환 |
| 펀딩·SNS·고객 반응 | 직접 변경 없음 | 글 문서 식별 행만 받는다. 그 반영 뒤에 기존 계약대로 구현을 검토한다 | 글 문서 행 반영 후 검토 |
| 프로필 조회 | D-PF-01 추가 | EP-PF-01 대체 | 반영됨 |

## B2. B부 공통 규칙(이전 판 2장 중 A부에 없는 것)

A부 3장(자료형·envelope·오류·동시 수정·멱등 키)과 4장(AI)이 B부에도 적용된다. 아래는 B부 기능에만 쓰이는 이전 판 규칙을 그대로 옮긴 것이다. A부와 겹치는 행(사진·JSON 요청·AI 스냅샷 상한)은 A부 3.2절이 우선한다.

### B2.1 길이·크기 상한

| 값 | 상한 |
| --- | --- |
| VARCHAR(n) 대응 입력 | n UTF-16 코드 단위 이하; Java/JS 검증과 DB 저장 가능 길이를 함께 확인 |
| 일반 TEXT 입력 | 5,000 UTF-16 코드 단위, UTF-8 60,000바이트 이하 |
| 글 body(MEDIUMTEXT) | 50,000 UTF-16 코드 단위, UTF-8 200,000바이트 이하 |
| SNS body | 2,000 UTF-16 코드 단위 |
| 고객 opinionText | 2,000 UTF-16 코드 단위 |
| additionalInstruction | 2,000 UTF-16 코드 단위 |
| JSON 요청 본문 | UTF-8 1 MiB 이하; 그 초과는 413 |
| AI inputSnapshot | UTF-8 256 KiB 이하; 임의 절단 대신 422 INPUT_TOO_LARGE |
| 사진 | 한 요청에 한 개, 파일 5 MiB 이하, 상품당 10개, JPEG/PNG/WebP만 허용 |
| 사진 디코딩 | 최대 40메가픽셀, 가로·세로 각각 10,000px 이하. 서버에서 실제 포맷/디코딩 검사; SVG/GIF 제외 |
| 사진 multipart 전체 | 6 MiB 이하. file 외 텍스트 필드는 같은 DTO 길이 제한 적용 |
| 리워드 | 준비안당 최대 50개 |
| AI 검토 제안 | 0~3개. 각 원문·대체문·이유 5,000 UTF-16 코드 단위 이하 |
| 진단 항목 / 펀딩 점검 항목 | 최대 50 / 200개. 펀딩은 기본 목록을 누락 없이 포함 |
| 주제 / 분류 묶음 | 주제 1~10개, 한 분류 요청의 의견 1~50개 |

긴 입력은 조용히 잘라 저장하지 않는다. sourceUrl은 http/https URL, 최대 2,048자다. 서버는 입력 링크를 자동 방문·크롤링하지 않고 근거 주소로 저장한다. sourceText와 sourceUrl의 유무만으로 근거가 검증되었다고 판단하지 않는다.

### B2.2 목록과 검색

`ListQuery`: page 기본 0(0 이상), size 기본 20(1~100). query 판정(형식 400 → 범위 422 → 시작 위치 `page × size` > 2147483647 422)은 A부 [3.3절 목록 query 공통 규칙](#list-query)을 따른다. 목록의 정렬은 각 엔드포인트에 고정한다. 임의 sort 필드는 받지 않는다. 동일 정렬값은 ID로 순서를 고정한다. 예시 Page<T>:

```json
{
  "data": {
    "items": [],
    "page": 0,
    "size": 20,
    "totalElements": "0",
    "totalPages": 0,
    "hasNext": false
  },
  "meta": {"requestId": "req_page_example"}
}
```

존재하는 부모의 빈 목록은 200과 빈 배열이다. 부모가 없거나 경로의 자식이 다른 부모에 속하면 404. 없는 선택 필터 ID는 422 INVALID_FILTER_REFERENCE로 거절한다. 조회 필터의 미입력은 제한 없음이며 null 문자열을 보내지 않는다. q의 부분 검색에는 LIKE 파라미터 바인딩과 와일드카드 이스케이프를 적용한다.

`ReactionFilter`: from?, to?, channel?, productId?. from/to는 publishedOn 기준 포함 범위다. 하나만 보내면 반대 방향은 제한하지 않는다. 둘 다 있으면 from≤to. 채널·상품 필터는 AND로 적용한다. `UNCLASSIFIED`는 의견 목록의 category 필터에만 허용하는 별칭이다.

### B2.3 B부 오류 코드

| HTTP | code | 상황 |
| --- | --- | --- |
| 409 | CURRENT_REVISION_CHANGED | 요청한 원문 버전이 현재 버전과 다름 |
| 409 | RESOURCE_ARCHIVED, DOCUMENT_EMPTY | 숨김으로 쓰기 금지·아직 본문 없는 글 |
| 409 | SUGGESTION_ALREADY_APPLIED, CHECK_RUN_NOT_LATEST | 허용하지 않은 제안 상태·과거 점검 수정 |
| 409 | REVIEW_SOURCE_CHANGED, IMAGE_SET_MISMATCH, REWARD_SET_MISMATCH | 검토 원본 조건 변경·전체 목록 재정렬 경합 |
| 422 | VALIDATION_FAILED, EMPTY_PATCH, INVALID_FILTER_REFERENCE | 범위·필수값·최종 병합 상태 오류 |
| 422 | INSUFFICIENT_INPUT, INPUT_TOO_LARGE | 생성 최소 정보 부족·AI 입력 상한 초과 |
| 422 | HISTORY_CONFIRMATION_REQUIRED, EVIDENCE_REQUIRED | 역사 확인/근거 누락 |
| 422 | REVISION_NOT_CONFIRMED, REVISION_NOT_AI_GENERATED | 선택 버전의 자격 불일치 |
| 422 | FUNDING_PLAN_MISMATCH, FUNDING_DOCUMENT_MISMATCH | 준비안/상품/펀딩글 관계 불일치 |
| 422 | TOPIC_NOT_SELECTED, SOURCE_PRODUCT_MISMATCH, SOURCE_CHANNEL_MISMATCH, SOURCE_NOT_PRODUCT_DESCRIPTION | SNS/반응 출처 조건 불일치 |
| 422 | SUGGESTION_RANGE_INVALID | 원문 위치·겹치는 범위 불일치 |

A부 3.4절의 공통 코드(400·404·409 VERSION_CONFLICT·IDEMPOTENCY_KEY_REUSED·413·415·422 VALIDATION_FAILED·EMPTY_PATCH·INVALID_IMAGE·IMAGE_LIMIT_EXCEEDED·INPUT_TOO_LARGE·429·503·500)도 그대로 쓴다. `RESOURCE_ARCHIVED`는 A부 D-PD-04에서도 쓴다.

### B2.4 자식 버전·삭제·숨김

근거는 expectedVersion과 expectedProductVersion, 리워드는 expectedVersion과 expectedPlanVersion을 함께 검사한다. 자식 상태와 부모 확인 상태·version 변경은 한 트랜잭션이다. 입력 불일치를 발견하면 일부만 저장하지 않는다.

DELETE는 요청 본문 없이 표에 지정된 version query를 필수로 받는다. 삭제 후 재요청은 404이며 클라이언트는 재조회로 상태를 동기화한다. 일반 POST에는 영구 멱등 키 저장 구조가 없으므로 응답 유실 시 자동 무한 재시도하지 않는다. 버전 저장·제안 반영은 원문/version 검사와 명시한 반복 규칙으로 중복 반영을 막는다.

숨김 상품·준비안·문서와 그 하위 자료는 읽을 수 있지만 신규 쓰기·AI 생성·확정은 거절한다. 이미 진행 중인 AI의 결과 저장 시에도 대상의 숨김 상태를 다시 확인하고 숨겨졌으면 FAILED/TARGET_ARCHIVED로 종료한다. 다른 자원의 쓰기를 막기 위해 기존 이력을 삭제하거나 FK 검사를 끄지 않는다.

## B3. B부 AI 작업의 결과 링크(이전 판 3.3절)

| purpose | result.type | result.resourceIds | result.url |
| --- | --- | --- | --- |
| PRODUCT_DESCRIPTION / FUNDING_STORY | CONTENT_REVISION | contentDocumentId, contentRevisionId | /api/documents/{documentId}/revisions/{revisionId} |
| DIAGNOSIS | DIAGNOSIS | diagnosisReportId | /api/diagnoses/{diagnosisId} |
| CONTENT_REVIEW | CONTENT_REVIEW | contentReviewId (W2: contentReviewId, contentDocumentId, contentRevisionId, B14.6절) | /api/reviews/{reviewId} |
| FUNDING_CHECK | FUNDING_CHECK | fundingCheckRunId | /api/funding-checks/{checkId} |
| SNS_TOPICS | MARKETING_PLAN | marketingPlanId | /api/marketing-plans/{marketingPlanId} |
| SNS_CAPTION | SNS_POST | snsPostId | /api/sns-posts/{snsPostId} |
| REACTION_CLASSIFICATION | FEEDBACK_CLASSIFICATION | customerReactionId, customerFeedbackIds 배열 | /api/customer-reactions/{reactionId}/feedback |

sourceChanged는 작업 입력 스냅샷과 현재 원본 값·버전을 비교한 조회 시점의 파생값이며 영속 컬럼이 아니다. 글 생성 중 직접 수정되면 새 AI 버전은 이력에 저장하되 current를 덮어쓰지 않는다(EP-WR-09로 선택). 분류는 의견 하나만 바뀌어도 묶음 전체를 적용하지 않는다. PRODUCT_DESCRIPTION(W1)은 D-AI-02로 결과 적용을 중단할 수 있고 그 결과는 버전을 만들지 않는다(B13.6절). CONTENT_REVIEW(W2)도 D-AI-02로 중단할 수 있고 중단한 작업은 검토 행을 만들지 않으며, 늦게 끝난 검토는 원문이 바뀌었어도 저장하되 현재 글을 바꾸지 않는다(B14.6절). 그 밖의 B부 작업의 취소는 화면이 생길 때 정한다.

## B4. 엔드포인트 목록

`단계` 열의 Must/Should/Could는 이전 판의 후속 서버 우선순위다. `A부`는 A부 계약으로 대체한 항목, `후속`은 1차 범위 밖으로 옮긴 항목이다. `W1`은 Writing 1차(B13장, 서버 W1-1~3 구현·W1-4 프론트는 W1-4-2-3까지 4단계 구현) 대상이며 경로·DTO·판정은 B13장이 우선한다.

다음 목록과 5장 상세는 같은 계약이다. EP-로 시작하는 번호는 엔드포인트 ID이며, Feature ID(예: WR-04)와 별개다. 경로 변수는 모두 ID 문자열이며 기본 경로 `/api`을 생략했다. 정적인 `/customer-reactions/analytics` 경로가 `{reactionId}`로 파싱되지 않도록 라우트를 구분한다.

| ID | Method | 경로 | 기능 | 단계 | 성공 |
| --- | --- | --- | --- | --- | --- |
| EP-PF-01 | GET | `/creator-profile` | → A부 대체: D-PF-01 | A부 | 200 |
| EP-PF-02 | PATCH | `/creator-profile` | → A부 대체: D-PF-02 | A부 | 200 |
| EP-BR-01 | GET | `/brand-guideline` | 브랜드 기준 조회 | Must | 200 |
| EP-BR-02 | PATCH | `/brand-guideline` | 브랜드 기준 수정 | Must | 200 |
| EP-BR-03 | PUT | `/brand-guideline/master-title-verification` | 명장 타이틀 확인·해제 | Must | 200 |
| EP-PD-01 | GET | `/products` | 상품 목록 (1차 미구현, D-ON-01 `products` 사용) | 후속 | 200 |
| EP-PD-02 | POST | `/products` | → A부 대체: D-PD-02 | A부 | 201 |
| EP-PD-03 | GET | `/products/{productId}` | 상품 상세 (1차 미구현) | 후속 | 200 |
| EP-PD-04 | PATCH | `/products/{productId}` | → A부 대체: D-PD-04 | A부 | 200 |
| EP-PD-05 | PUT | `/products/{productId}/verification` | 상품 정보 확인·해제 | Must | 200 |
| EP-PD-06 | POST | `/products/{productId}/archive` | 상품 숨김 | Must | 200 |
| EP-IM-01 | GET | `/products/{productId}/images` | 상품 사진 목록 (1차 미구현, D-ON-01 `products[].images` 사용) | 후속 | 200 |
| EP-IM-02 | POST | `/products/{productId}/images` | → A부 대체: D-IM-02 | A부 | 201 |
| EP-IM-03 | GET | `/products/{productId}/images/{imageId}/file` | → A부 대체: D-IM-03 | A부 | 200 |
| EP-IM-04 | PUT | `/products/{productId}/images/order` | 사진 순서 변경 (현재 화면 없음) | 후속 | 200 |
| EP-IM-05 | DELETE | `/products/{productId}/images/{imageId}` | 사진 제거 (현재 화면 없음) | 후속 | 200 |
| EP-EV-01 | GET | `/products/{productId}/evidence` | 상품 근거 목록 | Must | 200 |
| EP-EV-02 | POST | `/products/{productId}/evidence` | 상품 근거 등록 | Must | 201 |
| EP-EV-03 | PATCH | `/products/{productId}/evidence/{evidenceId}` | 상품 근거 수정 | Must | 200 |
| EP-EV-04 | PUT | `/products/{productId}/evidence/{evidenceId}/verification` | 상품 근거 확인·해제 | Must | 200 |
| EP-EV-05 | DELETE | `/products/{productId}/evidence/{evidenceId}` | 상품 근거 제거 | Must | 200 |
| EP-AI-01 | GET | `/ai-jobs/{jobId}` | → A부 대체: D-AI-01 | A부 | 200 |
| EP-WR-01 | POST | `/products/{productId}/documents` | 글 문서 만들기(상품 경로, 펀딩글 포함). W1은 EP-WR-12 사용 | 후속 | 201 |
| EP-WR-02 | GET | `/products/{productId}/documents` | 상품의 글 목록 | 후속 | 200 |
| EP-WR-03 | GET | `/documents/{documentId}` | 글 문서 상세 | W1 | 200 |
| EP-WR-04 | POST | `/documents/{documentId}/archive` | 글 문서 숨김 | 후속 | 200 |
| EP-WR-05 | POST | `/documents/{documentId}/generations` | 상품 소개글·펀딩글 AI 생성(W1은 상품 소개글만) | W1 | 202 |
| EP-WR-06 | GET | `/documents/{documentId}/revisions` | 글 버전 목록 | W1 | 200 |
| EP-WR-07 | GET | `/documents/{documentId}/revisions/{revisionId}` | 특정 글 버전 조회 | W1 | 200 |
| EP-WR-08 | POST | `/documents/{documentId}/revisions` | 직접 수정한 글 저장 | W1 | 201 / no-op 200 |
| EP-WR-09 | PUT | `/documents/{documentId}/current-revision` | 저장된 AI 생성 결과를 현재 글로 선택 | W1 | 200 |
| EP-WR-10 | PUT | `/documents/{documentId}/confirmation` | 현재 글 최종 확정 | W1 | 200 |
| EP-WR-11 | GET | `/documents/{documentId}/revisions/{revisionId}/export` | 확정본 TXT 다운로드(W1은 브라우저 내보내기) | 후속 | 200 |
| EP-WR-12 | POST | `/work-projects/{workProjectId}/document` | 제작 작업의 상품 소개글 문서 준비(작업당 1개) | W1 | 201 / 200 |
| EP-WR-13 | GET | `/work-projects/{workProjectId}/document` | 제작 작업의 문서 조회(없으면 null) | W1 | 200 |
| EP-DG-01 | POST | `/products/{productId}/diagnoses` | 공방·상품 진단 요청 | Must | 202 |
| EP-DG-02 | GET | `/products/{productId}/diagnoses` | 진단 이력 목록 | Must | 200 |
| EP-DG-03 | GET | `/diagnoses/{diagnosisId}` | 진단 결과 상세 | Must | 200 |
| EP-RV-01 | POST | `/documents/{documentId}/reviews` | 현재 저장 글 검토 요청 | Must | 202 |
| EP-RV-02 | GET | `/documents/{documentId}/reviews` | 글 검토 이력 목록 | Must | 200 |
| EP-RV-03 | GET | `/reviews/{reviewId}` | 검토 상세 | Must | 200 |
| EP-RV-04 | PATCH | `/reviews/{reviewId}/suggestions/{suggestionId}` | 제안 보류·미결정으로 변경 | Must | 200 |
| EP-RV-05 | POST | `/reviews/{reviewId}/apply` | 사용자가 선택한 제안 반영 | Must | 201 또는 반복 200 |
| EP-FD-01 | POST | `/products/{productId}/funding-plans` | 펀딩 준비안 등록 | Must | 201 |
| EP-FD-02 | GET | `/products/{productId}/funding-plans` | 펀딩 준비안 목록 | Must | 200 |
| EP-FD-03 | GET | `/funding-plans/{planId}` | 펀딩 준비안 상세 | Must | 200 |
| EP-FD-04 | PATCH | `/funding-plans/{planId}` | 펀딩 준비안 수정 | Must | 200 |
| EP-FD-05 | POST | `/funding-plans/{planId}/archive` | 펀딩 준비안 숨김 | Must | 200 |
| EP-FD-06 | POST | `/funding-plans/{planId}/rewards` | 리워드 등록 | Must | 201 |
| EP-FD-07 | PATCH | `/funding-plans/{planId}/rewards/{rewardId}` | 리워드 수정 | Must | 200 |
| EP-FD-08 | PUT | `/funding-plans/{planId}/rewards/order` | 리워드 순서 변경 | Must | 200 |
| EP-FD-09 | DELETE | `/funding-plans/{planId}/rewards/{rewardId}` | 리워드 제거 | Must | 200 |
| EP-FD-10 | POST | `/funding-plans/{planId}/checks` | 펀딩 점검·재점검 요청 | Must | 202 |
| EP-FD-11 | GET | `/funding-plans/{planId}/checks` | 펀딩 점검 이력 | Must | 200 |
| EP-FD-12 | GET | `/funding-checks/{checkId}` | 펀딩 점검 상세 | Must | 200 |
| EP-FD-13 | PATCH | `/funding-checks/{checkId}/items/{itemId}/resolution` | 보완 표시와 메모 수정 | Must | 200 |
| EP-MK-01 | POST | `/products/{productId}/marketing-plans` | SNS 주제 생성 | Should | 202 |
| EP-MK-02 | GET | `/products/{productId}/marketing-plans` | SNS 기획 목록 | Should | 200 |
| EP-MK-03 | GET | `/marketing-plans/{marketingPlanId}` | SNS 주제 목록 상세 | Should | 200 |
| EP-MK-04 | PUT | `/marketing-topics/{topicId}/selection` | SNS 주제 선택·해제 | Should | 200 |
| EP-MK-05 | POST | `/marketing-topics/{topicId}/sns-posts` | SNS 짧은 글 생성 | Should | 202 |
| EP-MK-06 | GET | `/sns-posts` | SNS 글 목록 | Should | 200 |
| EP-MK-07 | GET | `/sns-posts/{snsPostId}` | SNS 글 상세 | Should | 200 |
| EP-MK-08 | PATCH | `/sns-posts/{snsPostId}` | SNS 글 수정·저장 | Should | 200 |
| EP-CR-01 | POST | `/customer-reactions` | 외부 게시물 반응 기록 | Could | 201 |
| EP-CR-02 | GET | `/customer-reactions` | 고객 반응 목록 | Could | 200 |
| EP-CR-03 | GET | `/customer-reactions/{reactionId}` | 고객 반응 상세 | Could | 200 |
| EP-CR-04 | PATCH | `/customer-reactions/{reactionId}` | 관측한 수치·의견 메모 수정 | Could | 200 |
| EP-CR-05 | GET | `/customer-reactions/{reactionId}/feedback` | 고객 의견 목록 | Could | 200 |
| EP-CR-06 | POST | `/customer-reactions/{reactionId}/feedback` | 고객 의견 등록 | Could | 201 |
| EP-CR-07 | PATCH | `/customer-reactions/{reactionId}/feedback/{feedbackId}` | 고객 의견 수정 | Could | 200 |
| EP-CR-08 | POST | `/customer-reactions/{reactionId}/classifications` | 고객 의견 AI 주제 분류 | Could | 202 |
| EP-CR-09 | GET | `/customer-reactions/analytics` | 고객 반응 건수·비율 집계 | Could | 200 |

## B5. 엔드포인트 상세

별도 오류가 없더라도 2장의 공통 파싱·검증·404·버전 충돌·서버 오류 규칙을 적용한다. “없음” 요청은 body를 받지 않는다는 뜻이다. GET의 입력은 query이며 요청 본문을 사용하지 않는다.

### EP-PF-01. 창작자 프로필 조회

→ **A부 D-PF-01로 대체.** A부 `CreatorProfile` DTO, 초기 행이 없으면 생성하지 않고 503 `INITIALIZATION_REQUIRED`.

### EP-PF-02. 창작자 프로필 수정

→ **A부 D-PF-02로 대체.** 공방명은 `creator_profile.workshop_name`에만 저장한다(BR-01·BR-02 공동 사용).

### EP-BR-01. 브랜드 기준 조회

`GET /api/brand-guideline`

- Feature: BR-01 · 단계: Must
- 요청: `없음`
- 성공: **200**, data=`BrandGuideline`
- 처리: 초기화된 공방의 브랜드 기준 한 건을 조회한다.
- 연결 테이블: `brand_guideline`.

### EP-BR-02. 브랜드 기준 수정

`PATCH /api/brand-guideline`

- Feature: BR-01 · 단계: Must
- 요청: `BrandPatch`
- 성공: **200**, data=`BrandGuideline`
- 처리: masterTitle 또는 masterTitleEvidence 변경 시 확인을 false로 초기화한다. verifiedHistory를 변경·입력할 때 historyConfirmed=true와 비어 있지 않은 historyEvidence가 필요하다. 역사를 null로 지우는 경우 확인 플래그가 필요 없다. 이미 확인된 역사를 두고 근거만 지우는 요청은 거절한다. masterTitleVerified를 직접 변경할 수 없다.
- 주요 업무 오류: HISTORY_CONFIRMATION_REQUIRED.
- 연결 테이블: `brand_guideline`.

### EP-BR-03. 명장 타이틀 확인·해제

`PUT /api/brand-guideline/master-title-verification`

- Feature: BR-01 · 단계: Must
- 요청: `VerificationRequest`
- 성공: **200**, data=`BrandGuideline`
- 처리: confirmed=true이면 타이틀과 근거가 모두 필요하다. confirmed=false이면 해제한다. 같은 상태 요청은 no-op이다. 타이틀 변경 저장 후 별도 사용자 확인으로 호출한다.
- 주요 업무 오류: EVIDENCE_REQUIRED.
- 연결 테이블: `brand_guideline`.

### EP-PD-01. 상품 목록

`GET /api/products` · 후속(1차 미구현)

- 요청: `ListQuery + q?, archived?`. 성공 200 `Page<Product>`(A부 Product DTO).
- 처리: q는 상품명 부분 검색(1~100자, 와일드카드 리터럴 처리), archived 기본 false. 정렬은 A부와 같은 `createdAt ASC, productId ASC`(문답의 만든 순서)로 바꾼다. 상품명이 null인 상품도 포함한다.
- 연결 테이블: `product`.

### EP-PD-02. 상품 등록

→ **A부 D-PD-02로 대체.** 이전의 ‘상품명 필수’는 임시 저장에서 없앴고 진행·완료 판정에서 검사한다.

### EP-PD-03. 상품 상세

`GET /api/products/{productId}` · 후속(1차 미구현)

- 성공 200 A부 `Product`(사진 포함). 숨긴 상품도 ID로 조회할 수 있다.
- 연결 테이블: `product`, `product_image`.

### EP-PD-04. 상품 정보 수정

→ **A부 D-PD-04로 대체.** 사실 필드가 바뀌면 UNCONFIRMED와 verifiedAt=null로 초기화하는 규칙은 유지한다. `name=null`은 허용한다.

### EP-PD-05. 상품 정보 확인·해제

`PUT /api/products/{productId}/verification`

- Feature: SP-01 · 단계: Must
- 요청: `VerificationRequest`
- 성공: **200**, data=`Product`
- 처리: confirmed=true는 입력한 사실을 사용자가 확인했다는 의미다. 누락 필드까지 모두 채워졌다는 의미는 아니다. 확인 시 verifiedAt은 서버 시각. 해제 시 null. 미변경 상태 확인은 no-op이다.
- 연결 테이블: `product`.

### EP-PD-06. 상품 숨김

`POST /api/products/{productId}/archive`

- Feature: SP-01 · 단계: Must
- 요청: `VersionRequest`
- 성공: **200**, data=`Product`
- 처리: archivedAt을 서버 시각으로 설정한다. 자식 자료를 삭제하지 않는다. 이미 숨긴 경우 현재 상품을 반환한다. 이후 상품·자식 쓰기와 신규 AI/확정을 거절한다.
- 연결 테이블: `product`.

### EP-IM-01. 상품 사진 목록

`GET /api/products/{productId}/images` · 후속(1차 미구현)

- 성공 200 `List<ProductImage>`(A부 DTO), sortOrder ASC, 페이지네이션 없음. 대표 사진은 A부 8.7절 계산값이며 ‘가장 앞 사진’ 규칙을 쓰지 않는다. 현재 사진만 반환하며 최대 10장이다(A부 3.2절). 교체 전 보관 원본은 포함하지 않는다.
- 연결 테이블: `product_image`.

### EP-IM-02. 상품 사진 업로드

→ **A부 D-IM-02로 대체.** 요청당 1개는 유지하고, 멱등 키·컷 배정을 더했다. 상품당 10개 제한은 ‘현재 사진 10장’(교체 전 보관 원본 제외)으로 확정했다(A부 U-02).

### EP-IM-03. 사진 파일 읽기

→ **A부 D-IM-03으로 대체.**

### EP-IM-04. 사진 순서 변경

`PUT /api/products/{productId}/images/order`

- Feature: SP-01 · 단계: Must
- 요청: `ImageOrder`
- 성공: **200**, data=`ProductImagesMutation`
- 처리(후속, 현재 화면 없음): 상품의 현재 사진 ID 전부를 중복 없이 원하는 순서로 전달한다. 누락·다른 상품 ID는 거절한다. 순서가 바뀌면 상품 확인을 초기화한다. 대표 사진 계산(A부 8.7절)과 PRODUCTS 정리 서명이 바뀔 수 있다. sortOrder UNIQUE 충돌을 피하도록 잠금 안에서 임시 양수 영역으로 옮긴 뒤 0부터 재배치한다.
- 주요 업무 오류: IMAGE_SET_MISMATCH.
- 연결 테이블: `product`, `product_image`.

### EP-IM-05. 사진 제거

`DELETE /api/products/{productId}/images/{imageId}`

- Feature: SP-01 · 단계: Must
- 요청: `query: expectedProductVersion!`
- 성공: **200**, data=`ProductMutation`
- 처리(후속, 현재 화면 없음, **재설계 필요**: B1절): 이전 판은 상품 잠금·버전 확인 후 DB 메타데이터를 제거하고, 남은 sortOrder의 빈 번호를 허용하며, 삭제한 사진의 같은 요청을 404로 응답한다고 정했다. A부의 자원별 멱등 키·`product_image_original`(FK RESTRICT)과 함께 쓰려면 소프트 삭제 여부, 보관 원본·파일 처리, 삭제 뒤 같은 키 재전송 차단을 먼저 정해야 한다.
- 연결 테이블: `product`, `product_image`.

### EP-EV-01. 상품 근거 목록

`GET /api/products/{productId}/evidence`

- Feature: SP-01, FD-01 · 단계: Must
- 요청: `ListQuery`
- 성공: **200**, data=`Page<ProductEvidence>`
- 처리: createdAt DESC, productEvidenceId DESC. 상품 숨김 여부와 관계없이 읽을 수 있다.
- 연결 테이블: `product_evidence`.

### EP-EV-02. 상품 근거 등록

`POST /api/products/{productId}/evidence`

- Feature: SP-01, FD-01 · 단계: Must
- 요청: `EvidenceCreate`
- 성공: **201**, data=`ProductEvidenceMutation`
- 처리: sourceText/sourceUrl 중 하나 이상 필요. 새 근거는 UNCONFIRMED. 상품 확인을 초기화하고 부모 version을 증가시킨다.
- 주요 업무 오류: EVIDENCE_REQUIRED.
- 연결 테이블: `product`, `product_evidence`.

### EP-EV-03. 상품 근거 수정

`PATCH /api/products/{productId}/evidence/{evidenceId}`

- Feature: SP-01, FD-01 · 단계: Must
- 요청: `EvidencePatch`
- 성공: **200**, data=`ProductEvidenceMutation`
- 처리: 자식·상품 버전을 모두 검사한다. 실제 주장·근거·유형이 바뀌면 근거 확인과 상품 확인을 초기화한다. 수정 후에도 메모/URL 중 하나가 있어야 한다.
- 연결 테이블: `product`, `product_evidence`.

### EP-EV-04. 상품 근거 확인·해제

`PUT /api/products/{productId}/evidence/{evidenceId}/verification`

- Feature: SP-01, FD-01 · 단계: Must
- 요청: `EvidenceVerification`
- 성공: **200**, data=`ProductEvidenceMutation`
- 처리: 근거 확인 상태는 사람이 결정한다. AI 결과만으로 confirmed=true가 되지 않는다. 상태가 바뀌면 상품 확인은 해제되고 부모·자식 version이 증가한다.
- 연결 테이블: `product`, `product_evidence`.

### EP-EV-05. 상품 근거 제거

`DELETE /api/products/{productId}/evidence/{evidenceId}`

- Feature: SP-01, FD-01 · 단계: Must
- 요청: `query: expectedVersion!, expectedProductVersion!`
- 성공: **200**, data=`ProductMutation`
- 처리: 같은 상품의 근거인지와 두 버전을 검사한다. 과거 AI 입력 스냅샷은 유지한다. 상품 확인은 초기화한다.
- 연결 테이블: `product`, `product_evidence`.

### EP-AI-01. AI 작업 상태 조회

→ **A부 D-AI-01로 대체.** B부 목적의 결과 링크는 B3장을 따른다.

### EP-WR-01. 글 문서 만들기

`POST /api/products/{productId}/documents`

> **W1 주의:** 제작 작업의 상품 소개글은 이 경로가 아니라 EP-WR-12(작업 경로)로 만든다. 이 경로는 상품 단위 글·펀딩글(후속)용으로 보존하며 `funding_plan`이 아직 없다. EP-WR-02~11의 아래 상세는 이전 판 원문이며, W1 범위(EP-WR-03·05~10)는 B13.4절의 판정 순서·DTO·오류가 우선한다.

- Feature: WR-01 · 단계: Must
- 요청: `DocumentCreate`
- 성공: **201**, data=`ContentDocument`
- 처리: 본문 없는 문서를 만든다. PRODUCT_DESCRIPTION이면 fundingPlanId=null, FUNDING_STORY이면 같은 상품의 활성 준비안 필수. current/confirmed 포인터는 null이다. AI 호출은 WR-05에서 수행한다.
- 주요 업무 오류: FUNDING_PLAN_MISMATCH.
- 연결 테이블: `product`, `funding_plan`, `content_document`.

### EP-WR-02. 상품의 글 목록

`GET /api/products/{productId}/documents`

- Feature: WR-01, WR-03 · 단계: Must
- 요청: `ListQuery + documentType?, archived?`
- 성공: **200**, data=`Page<ContentDocument>`
- 처리: archived 기본 false, updatedAt DESC, contentDocumentId DESC. 현재와 확정 버전의 ID를 모두 반환한다.
- 연결 테이블: `content_document`, `content_revision`.

### EP-WR-03. 글 문서 상세

`GET /api/documents/{documentId}`

- Feature: WR-01, WR-02, WR-03 · 단계: Must
- 요청: `없음`
- 성공: **200**, data=`DocumentDetail`
- 처리: document, currentRevision, confirmedRevision을 반환한다. 두 포인터가 같으면 두 값이 같은 버전인 것이 정상이다. 숨김 문서도 조회 가능.
- 연결 테이블: `content_document`, `content_revision`.

### EP-WR-04. 글 문서 숨김

`POST /api/documents/{documentId}/archive`

- Feature: WR-03 · 단계: Must
- 요청: `VersionRequest`
- 성공: **200**, data=`ContentDocument`
- 처리: 버전·검토 이력은 보존한다. 이미 숨긴 문서는 현재 상태 반환. 별도 문서 복원 기능은 현재 범위에 없다.
- 연결 테이블: `content_document`.

### EP-WR-05. 상품 소개글·펀딩글 AI 생성

`POST /api/documents/{documentId}/generations`

- Feature: WR-01 · 단계: Must
- 요청: `GenerationRequest + Idempotency-Key`
- 성공: **202**, data=`AiJobAccepted`
- 처리: 문서 타입으로 작업 목적을 결정한다. 문서 expectedVersion과 expectedCurrentRevisionId를 접수 시 확인한다. 상품명과 material/productionMethod/features/description/careInstructions 중 하나 이상의 실제 설명이 필요하다. 펀딩글은 준비안 누락이 있어도 누락을 지어내지 않고 초안 생성 가능하다.
- W1(B13.4·B13.5절): 요청은 `expectedVersion`만 받는다. `features`·`careInstructions`는 쓰는 API가 없어 최소 조건에서 뺀다(상품명 + 소재·제작 방식·상품 설명 중 하나).
- 주요 업무 오류: INSUFFICIENT_INPUT, CURRENT_REVISION_CHANGED.
- 연결 테이블: `ai_job`, `content_document`, `content_revision`, `product`, `funding_plan`.

### EP-WR-06. 글 버전 목록

`GET /api/documents/{documentId}/revisions`

- Feature: WR-02, WR-03 · 단계: Must
- 요청: `ListQuery + confirmedOnly?`
- 성공: **200**, data=`Page<ContentRevision>`
- 처리: revisionNo DESC. confirmedOnly 기본 false. revisionNo 최댓값이 현재 버전이라는 가정을 하지 않는다.
- 연결 테이블: `content_document`, `content_revision`.

### EP-WR-07. 특정 글 버전 조회

`GET /api/documents/{documentId}/revisions/{revisionId}`

- Feature: WR-02, WR-03 · 단계: Must
- 요청: `없음`
- 성공: **200**, data=`ContentRevision`
- 처리: 다른 문서의 revisionId는 404. 과거 확정본도 그대로 반환한다.
- 연결 테이블: `content_revision`.

### EP-WR-08. 직접 수정한 글 저장

`POST /api/documents/{documentId}/revisions`

- Feature: WR-02 · 단계: Must
- 요청: `RevisionCreate`
- 성공: **201**, data=`DocumentRevisionMutation`
- 처리: expectedCurrentRevisionId가 현재 버전과 같아야 한다. 현재 버전이 없는 빈 문서는 409. MANUAL_EDIT 새 버전 생성과 current 갱신을 함께 처리한다. 기존 confirmed 포인터는 유지한다.
- W1(B13.4절): 문서 `expectedVersion`만 검사하고(포인터 이동이 항상 version을 올리므로 같은 보장), **빈 문서에도 첫 직접 작성본을 저장할 수 있다**(원본 4단계 ‘직접 작성하거나 초안 받기’). 현재 글과 제목·본문이 같으면 no-op 200.
- 주요 업무 오류: CURRENT_REVISION_CHANGED, DOCUMENT_EMPTY.
- 연결 테이블: `content_document`, `content_revision`.

### EP-WR-09. 저장된 AI 생성 결과를 현재 글로 선택

`PUT /api/documents/{documentId}/current-revision`

- Feature: WR-01, WR-02 · 단계: Must
- 요청: `SelectGeneratedRevision`
- 성공: **200**, data=`DocumentDetail`
- 처리: 늦게 도착하여 이력에만 저장된 AI_GENERATED 결과를 사용자가 선택하는 연결 API다. 같은 문서·AI_GENERATED인지 검사하고 expectedVersion을 적용한다. 새 본문 버전을 복제하지 않는다. confirmed는 유지한다. 사용자의 저장된 수정본을 자동 선택 해제하지 않는다.
- 주요 업무 오류: REVISION_NOT_AI_GENERATED.
- 연결 테이블: `content_document`, `content_revision`.

### EP-WR-10. 현재 글 최종 확정

`PUT /api/documents/{documentId}/confirmation`

- Feature: WR-03 · 단계: Must
- 요청: `ConfirmRevision`
- 성공: **200**, data=`DocumentDetail`
- 처리: 현재 버전만 확정 가능. current==requested==confirmed이고 confirmedAt이 이미 있으면 반복 요청은 기존 결과 반환. 그 외는 expectedVersion 검사 후 confirmedAt 최초 설정과 confirmed 포인터를 함께 저장한다.
- W1(B13.4절): 반복 판정을 버전 검사보다 먼저 한다(D-CP-02와 같은 방식, 응답 유실 재전송이 409가 되지 않음).
- 주요 업무 오류: CURRENT_REVISION_CHANGED, DOCUMENT_EMPTY.
- 연결 테이블: `content_document`, `content_revision`.

### EP-WR-11. 확정본 TXT 다운로드

`GET /api/documents/{documentId}/revisions/{revisionId}/export`

- Feature: WR-04 · 단계: Should
- 요청: `query: format=txt (생략 가능)`
- 성공: **200**, data=`UTF-8 텍스트 파일; envelope 없음`
- 처리: confirmedAt이 있는 선택 버전만 허용. Content-Type: text/plain; charset=utf-8, Content-Disposition: attachment; filename="document-{documentId}-revision-{revisionId}.txt". 파일은 body만 포함하며 제목·BOM·추가 줄바꿈을 덧붙이지 않는다. 저장된 본문과 줄바꿈을 그대로 반환한다.
- 주요 업무 오류: REVISION_NOT_CONFIRMED.
- 연결 테이블: `content_revision`.

### EP-DG-01. 공방·상품 진단 요청

`POST /api/products/{productId}/diagnoses`

- Feature: AC-01 · 단계: Must
- 요청: `DiagnosisRequest + Idempotency-Key`
- 성공: **202**, data=`AiJobAccepted`
- 처리: 제품 expectedVersion 검사 후 현재 프로필·브랜드·상품·근거를 고정한다. 일부 필드가 비어 있어도 진단 가능하다. 자동 원본 수정을 하지 않는다.
- 연결 테이블: `ai_job`, `diagnosis_report`, `diagnosis_item`, `product`.

### EP-DG-02. 진단 이력 목록

`GET /api/products/{productId}/diagnoses`

- Feature: AC-01 · 단계: Must
- 요청: `ListQuery`
- 성공: **200**, data=`Page<DiagnosisReport>`
- 처리: createdAt DESC, diagnosisReportId DESC. 과거 결과의 sourceChanged를 함께 반환한다.
- 연결 테이블: `diagnosis_report`, `ai_job`.

### EP-DG-03. 진단 결과 상세

`GET /api/diagnoses/{diagnosisId}`

- Feature: AC-01 · 단계: Must
- 요청: `없음`
- 성공: **200**, data=`DiagnosisDetail`
- 처리: report와 items를 반환한다. items는 sortOrder ASC이며 문제 없으면 빈 배열이다.
- 연결 테이블: `diagnosis_report`, `diagnosis_item`.

### EP-RV-01. 현재 저장 글 검토 요청

`POST /api/documents/{documentId}/reviews`

- Feature: AC-02 · 단계: Must
- 요청: `ReviewRequest + Idempotency-Key`
- 성공: **202**, data=`AiJobAccepted`
- 처리: contentRevisionId는 현재 버전이어야 한다. 미저장 편집을 입력 본문으로 보내지 않는다. 원문과 브랜드·상품 정보는 서버가 읽는다.
- W2(B14.3절): 요청은 `{expectedVersion, contentRevisionId}`(`expectedDocumentVersion`·`additionalInstruction`은 400), W1 문서만, EMPTY 409 `DOCUMENT_EMPTY`, 상품 변경 409 `WORK_PRODUCT_CHANGED`. 판정 순서·스냅샷은 B14.3·B14.5절.
- 주요 업무 오류: CURRENT_REVISION_CHANGED.
- 연결 테이블: `ai_job`, `content_review`, `content_review_suggestion`, `content_revision`.

### EP-RV-02. 글 검토 이력 목록

`GET /api/documents/{documentId}/reviews`

- Feature: AC-02 · 단계: Must
- 요청: `ListQuery + contentRevisionId?`
- 성공: **200**, data=`Page<ContentReview>`
- 처리: 기본은 문서의 모든 버전 검토, 버전 필터는 같은 문서인지 검사한다. createdAt DESC, contentReviewId DESC.
- W2(B14.3절): 다른 문서의 버전 필터는 404(`INVALID_FILTER_REFERENCE` 대신), query 규칙은 3.3절.
- 연결 테이블: `content_review`, `content_revision`.

### EP-RV-03. 검토 상세

`GET /api/reviews/{reviewId}`

- Feature: AC-02 · 단계: Must
- 요청: `없음`
- 성공: **200**, data=`ReviewDetail`
- 처리: review, sourceRevision, suggestions를 반환한다. 제안은 0~3개, sequenceNo ASC. isCurrentRevision과 sourceChanged는 조회 시 계산한다.
- W2(B14.4절): ContentReview에 파생 `contentDocumentId`·`sourceRevisionNo`·`suggestionCount`·`simulated`를 더한다.
- 연결 테이블: `content_review`, `content_review_suggestion`, `content_revision`.

### EP-RV-04. 제안 보류·미결정으로 변경

`PATCH /api/reviews/{reviewId}/suggestions/{suggestionId}`

- Feature: AC-02 · 단계: Must
- 요청: `SuggestionDecision`
- 성공: **200**, data=`ContentReviewSuggestion`
- 처리: PENDING↔DEFERRED만 허용. APPLIED는 RV-05를 통해서만 만들고 되돌리지 않는다. 보류는 decidedAt을 서버 시각으로, PENDING 복귀는 null로 설정한다.
- W2(B14.3절): APPLIED 판정을 버전 검사보다 먼저, 같은 결정은 no-op 200, 제안 행만 잠근다.
- 주요 업무 오류: SUGGESTION_ALREADY_APPLIED.
- 연결 테이블: `content_review_suggestion`.

### EP-RV-05. 사용자가 선택한 제안 반영

`POST /api/reviews/{reviewId}/apply`

- Feature: AC-02, WR-02 · 단계: Must
- 요청: `ApplySuggestions`
- 성공: **201 또는 반복 200**, data=`ReviewApplyResult`
- 처리: 선택한 1~3개 제안을 한 번에 적용한다. 문서·제안 버전, 현재 원문 일치, 겹치지 않는 범위·실제 발췌를 검사한다. REVIEW_APPLIED 버전 하나와 decision/appliedRevisionId를 원자적으로 저장한다. 선택 항목 전부가 이미 동일 appliedRevisionId에 반영된 경우 같은 결과를 200으로 반환한다. 일부만 APPLIED이면 거절한다.
- W2(B14.3절): 반복 판정(최초 반영과 정확히 같은 제안 집합만 200)을 버전 검사보다 먼저 하고, 문서 잠금 → 제안 잠금(ID 오름차순), 문서·제안 version → 상품 → 원문 = current → 근거 해시 → 범위 재검증 → 반영 본문 검사 순서. 제목은 원문 그대로, 확정 포인터 불변.
- 주요 업무 오류: CURRENT_REVISION_CHANGED, REVIEW_SOURCE_CHANGED, SUGGESTION_RANGE_INVALID, SUGGESTION_ALREADY_APPLIED.
- 연결 테이블: `content_document`, `content_revision`, `content_review`, `content_review_suggestion`.

### EP-FD-01. 펀딩 준비안 등록

`POST /api/products/{productId}/funding-plans`

- Feature: FD-01 · 단계: Must
- 요청: `FundingPlanCreate`
- 성공: **201**, data=`FundingPlan`
- 처리: 제목 필수. 목표·배송일은 미입력 허용. 실제 후원·결제 API가 아니다.
- 연결 테이블: `funding_plan`, `product`.

### EP-FD-02. 펀딩 준비안 목록

`GET /api/products/{productId}/funding-plans`

- Feature: FD-01 · 단계: Must
- 요청: `ListQuery + archived?`
- 성공: **200**, data=`Page<FundingPlan>`
- 처리: archived 기본 false. createdAt DESC, fundingPlanId DESC.
- 연결 테이블: `funding_plan`.

### EP-FD-03. 펀딩 준비안 상세

`GET /api/funding-plans/{planId}`

- Feature: FD-01 · 단계: Must
- 요청: `없음`
- 성공: **200**, data=`FundingPlanDetail`
- 처리: plan과 rewards를 반환한다. rewards는 sortOrder ASC, 최대 50개.
- 연결 테이블: `funding_plan`, `funding_reward`.

### EP-FD-04. 펀딩 준비안 수정

`PATCH /api/funding-plans/{planId}`

- Feature: FD-01 · 단계: Must
- 요청: `FundingPlanPatch`
- 성공: **200**, data=`FundingPlan`
- 처리: 수정 시 version 증가. targetAmount=null과 미입력 배송일 저장 허용. 새로 입력·변경하는 배송일은 서울 날짜 기준 오늘 이후를 허용한다. 과거에 저장한 날짜는 조회·다른 필드 수정 시 그대로 유지할 수 있다.
- 연결 테이블: `funding_plan`.

### EP-FD-05. 펀딩 준비안 숨김

`POST /api/funding-plans/{planId}/archive`

- Feature: FD-01 · 단계: Must
- 요청: `VersionRequest`
- 성공: **200**, data=`FundingPlan`
- 처리: 과거 글·점검은 보존한다. 연결된 펀딩글 신규 생성·수정·검토·확정 및 점검은 막고 기존 결과 읽기는 유지한다.
- 연결 테이블: `funding_plan`.

### EP-FD-06. 리워드 등록

`POST /api/funding-plans/{planId}/rewards`

- Feature: FD-01 · 단계: Must
- 요청: `RewardCreate`
- 성공: **201**, data=`FundingRewardMutation`
- 처리: 마지막 순서에 추가. 최대 50개. 가격·구성 누락 허용. 부모 준비안 version을 증가시킨다.
- 연결 테이블: `funding_plan`, `funding_reward`.

### EP-FD-07. 리워드 수정

`PATCH /api/funding-plans/{planId}/rewards/{rewardId}`

- Feature: FD-01 · 단계: Must
- 요청: `RewardPatch`
- 성공: **200**, data=`FundingRewardMutation`
- 처리: 자식·부모 버전 확인. 상품 가격과 리워드 가격을 서로 덮어쓰지 않는다.
- 연결 테이블: `funding_plan`, `funding_reward`.

### EP-FD-08. 리워드 순서 변경

`PUT /api/funding-plans/{planId}/rewards/order`

- Feature: FD-01 · 단계: Must
- 요청: `RewardOrder`
- 성공: **200**, data=`FundingPlanDetail`
- 처리: 현재 리워드 전부의 ID를 중복 없이 전송한다. 부모 잠금 안에서 UNIQUE 충돌 없이 재배치하고 순서가 변한 각 리워드와 부모 version을 증가시킨다.
- 주요 업무 오류: REWARD_SET_MISMATCH.
- 연결 테이블: `funding_plan`, `funding_reward`.

### EP-FD-09. 리워드 제거

`DELETE /api/funding-plans/{planId}/rewards/{rewardId}`

- Feature: FD-01 · 단계: Must
- 요청: `query: expectedVersion!, expectedPlanVersion!`
- 성공: **200**, data=`FundingPlan`
- 처리: 부모·자식 버전을 검사한다. 과거 AI 스냅샷과 점검 항목은 유지한다. 남은 순서의 빈 번호는 허용한다.
- 연결 테이블: `funding_plan`, `funding_reward`.

### EP-FD-10. 펀딩 점검·재점검 요청

`POST /api/funding-plans/{planId}/checks`

- Feature: FD-01 · 단계: Must
- 요청: `FundingCheckRequest + Idempotency-Key`
- 성공: **202**, data=`AiJobAccepted`
- 처리: 현재 준비안·리워드·상품·근거를 고정한다. contentRevisionId가 있으면 같은 준비안의 FUNDING_STORY여야 한다. 정형 누락 검사 결과를 AI가 PASS로 뒤집을 수 없다.
- 주요 업무 오류: FUNDING_DOCUMENT_MISMATCH.
- 연결 테이블: `ai_job`, `funding_check_run`, `funding_check_item`, `funding_plan`.

### EP-FD-11. 펀딩 점검 이력

`GET /api/funding-plans/{planId}/checks`

- Feature: FD-01 · 단계: Must
- 요청: `ListQuery`
- 성공: **200**, data=`Page<FundingCheckRun>`
- 처리: createdAt DESC, fundingCheckRunId DESC. 결과·표시는 과거 실행마다 유지한다.
- 연결 테이블: `funding_check_run`.

### EP-FD-12. 펀딩 점검 상세

`GET /api/funding-checks/{checkId}`

- Feature: FD-01 · 단계: Must
- 요청: `없음`
- 성공: **200**, data=`FundingCheckDetail`
- 처리: run과 items를 반환한다. items는 sortOrder ASC. 서버 결과와 사용자 보완 표시를 따로 보여준다.
- 연결 테이블: `funding_check_run`, `funding_check_item`.

### EP-FD-13. 보완 표시와 메모 수정

`PATCH /api/funding-checks/{checkId}/items/{itemId}/resolution`

- Feature: FD-01 · 단계: Must
- 요청: `ResolutionPatch`
- 성공: **200**, data=`FundingCheckItem`
- 처리: OPEN 또는 MARKED_DONE만 입력한다. checkResult/detail은 수정할 수 없다. 현재 준비안의 가장 최신 성공 점검만 편집 가능하며 과거 실행 수정은 거절한다. 재점검 완료 시 최신 항목의 표시를 안정적 itemCode로 이어받는다.
- 주요 업무 오류: CHECK_RUN_NOT_LATEST.
- 연결 테이블: `funding_check_item`, `funding_check_run`, `funding_plan`.

### EP-MK-01. SNS 주제 생성

`POST /api/products/{productId}/marketing-plans`

- Feature: MK-01 · 단계: Should
- 요청: `MarketingPlanRequest + Idempotency-Key`
- 성공: **202**, data=`AiJobAccepted`
- 처리: 채널·목적을 기준으로 기획과 주제 목록을 만든다. topicCount 기본 5, 1~10. 성공 결과에는 요청한 개수만큼 검증된 주제가 있어야 한다.
- 연결 테이블: `ai_job`, `marketing_plan`, `marketing_topic`.

### EP-MK-02. SNS 기획 목록

`GET /api/products/{productId}/marketing-plans`

- Feature: MK-01 · 단계: Should
- 요청: `ListQuery + channel?`
- 성공: **200**, data=`Page<MarketingPlan>`
- 처리: createdAt DESC, marketingPlanId DESC.
- 연결 테이블: `marketing_plan`.

### EP-MK-03. SNS 주제 목록 상세

`GET /api/marketing-plans/{marketingPlanId}`

- Feature: MK-01 · 단계: Should
- 요청: `없음`
- 성공: **200**, data=`MarketingPlanDetail`
- 처리: plan과 topics를 반환한다. sortOrder ASC. 선택 상태를 서버 값으로 표시한다.
- 연결 테이블: `marketing_plan`, `marketing_topic`.

### EP-MK-04. SNS 주제 선택·해제

`PUT /api/marketing-topics/{topicId}/selection`

- Feature: MK-01 · 단계: Should
- 요청: `TopicSelection`
- 성공: **200**, data=`MarketingTopic`
- 처리: selected=true이면 최초 선택 시각 설정, 이미 선택되어 있으면 유지한다. false이면 null. ERD에 version이 없으므로 행 잠금으로 원자 처리하고 마지막으로 커밋된 선택을 따른다. 이미 만든 SNS 글의 출처는 유지한다.
- 연결 테이블: `marketing_topic`.

### EP-MK-05. SNS 짧은 글 생성

`POST /api/marketing-topics/{topicId}/sns-posts`

- Feature: MK-02 · 단계: Should
- 요청: `SnsPostRequest + Idempotency-Key`
- 성공: **202**, data=`AiJobAccepted`
- 처리: 선택된 주제와 같은 상품의 확정 PRODUCT_DESCRIPTION 버전만 허용한다. 과거 확정 버전도 사용 가능. 한 작업은 짧은 글 한 개. 입력한 선택 주제·원본은 스냅샷으로 고정한다.
- 주요 업무 오류: TOPIC_NOT_SELECTED, REVISION_NOT_CONFIRMED, SOURCE_PRODUCT_MISMATCH, SOURCE_NOT_PRODUCT_DESCRIPTION.
- 연결 테이블: `ai_job`, `sns_post`, `marketing_topic`, `content_revision`.

### EP-MK-06. SNS 글 목록

`GET /api/sns-posts`

- Feature: MK-02 · 단계: Should
- 요청: `ListQuery + productId?, channel?, marketingTopicId?`
- 성공: **200**, data=`Page<SnsPost>`
- 처리: updatedAt DESC, snsPostId DESC. 필터는 AND로 적용한다. 출처 상품과 채널은 주제·기획 관계에서 얻는다.
- 연결 테이블: `sns_post`, `marketing_topic`, `marketing_plan`.

### EP-MK-07. SNS 글 상세

`GET /api/sns-posts/{snsPostId}`

- Feature: MK-02 · 단계: Should
- 요청: `없음`
- 성공: **200**, data=`SnsPost`
- 처리: generatedBody와 사용자가 수정한 body를 함께 조회한다.
- 연결 테이블: `sns_post`.

### EP-MK-08. SNS 글 수정·저장

`PATCH /api/sns-posts/{snsPostId}`

- Feature: MK-02 · 단계: Should
- 요청: `SnsPostPatch`
- 성공: **200**, data=`SnsPost`
- 처리: body만 수정한다. generatedBody/sourceRevisionId/aiJobId는 불변이다. SNS 게시·확정·별도 버전 기능은 추가하지 않는다.
- 연결 테이블: `sns_post`.

### EP-CR-01. 외부 게시물 반응 기록

`POST /api/customer-reactions`

- Feature: MK-04 · 단계: Could
- 요청: `ReactionCreate`
- 성공: **201**, data=`CustomerReaction`
- 처리: 실제 게시한 날짜·채널 필수. 문의 수 null과 0 구분. snsPostId가 있으면 해당 글에서 productId·channel을 확인한다. productId 미입력은 서버가 채우고 불일치하는 입력은 거절한다.
- 주요 업무 오류: SOURCE_PRODUCT_MISMATCH, SOURCE_CHANNEL_MISMATCH.
- 연결 테이블: `customer_reaction`, `sns_post`.

### EP-CR-02. 고객 반응 목록

`GET /api/customer-reactions`

- Feature: MK-04 · 단계: Could
- 요청: `ListQuery + ReactionFilter`
- 성공: **200**, data=`Page<CustomerReaction>`
- 처리: publishedOn DESC, customerReactionId DESC. 조회 기간은 게시 날짜 기준이다.
- 연결 테이블: `customer_reaction`.

### EP-CR-03. 고객 반응 상세

`GET /api/customer-reactions/{reactionId}`

- Feature: MK-04 · 단계: Could
- 요청: `없음`
- 성공: **200**, data=`CustomerReaction`
- 처리: 의견은 CR-05로 별도 조회한다. 날짜·채널이 같아도 다른 게시물 기록은 합치지 않는다.
- 연결 테이블: `customer_reaction`.

### EP-CR-04. 관측한 수치·의견 메모 수정

`PATCH /api/customer-reactions/{reactionId}`

- Feature: MK-04 · 단계: Could
- 요청: `ReactionPatch`
- 성공: **200**, data=`CustomerReaction`
- 처리: 문의 수는 최신 관측값으로 교체하고 이전 값과 합산하지 않는다. productId·snsPostId·channel·publishedOn은 생성 후 불변으로 두어 분류 범위를 안정적으로 유지한다. 반응 관측 메모·URL·문의 수/관측 시각만 수정한다.
- 연결 테이블: `customer_reaction`.

### EP-CR-05. 고객 의견 목록

`GET /api/customer-reactions/{reactionId}/feedback`

- Feature: MK-04 · 단계: Could
- 요청: `ListQuery + category?`
- 성공: **200**, data=`Page<CustomerFeedback>`
- 처리: createdAt DESC, customerFeedbackId DESC. category=UNCLASSIFIED는 DB NULL의 조회 별칭이며 저장 코드가 아니다.
- 연결 테이블: `customer_feedback`.

### EP-CR-06. 고객 의견 등록

`POST /api/customer-reactions/{reactionId}/feedback`

- Feature: MK-04 · 단계: Could
- 요청: `FeedbackCreate`
- 성공: **201**, data=`CustomerFeedback`
- 처리: 원문 의견만 등록. category/classificationJobId/classifiedAt은 null. 이름·연락처 필드 없음.
- 연결 테이블: `customer_feedback`.

### EP-CR-07. 고객 의견 수정

`PATCH /api/customer-reactions/{reactionId}/feedback/{feedbackId}`

- Feature: MK-04 · 단계: Could
- 요청: `FeedbackPatch`
- 성공: **200**, data=`CustomerFeedback`
- 처리: 원문이 실제로 바뀌면 분류 필드 3개를 null로 초기화하고 version을 증가시킨다. 원문이 같으면 기존 분류와 버전을 유지한다.
- 연결 테이블: `customer_feedback`.

### EP-CR-08. 고객 의견 AI 주제 분류

`POST /api/customer-reactions/{reactionId}/classifications`

- Feature: MK-04 · 단계: Could
- 요청: `ClassificationRequest + Idempotency-Key`
- 성공: **202**, data=`AiJobAccepted`
- 처리: 한 반응 기록에 속하는 의견 1~50개를 분류한다. 각 ID와 version을 고정한다. 결과 저장 시 하나라도 수정됐으면 전체 반영을 취소한다. 한 의견당 대표 주제 한 개.
- 연결 테이블: `ai_job`, `customer_reaction`, `customer_feedback`.

### EP-CR-09. 고객 반응 건수·비율 집계

`GET /api/customer-reactions/analytics`

- Feature: MK-04 · 단계: Could
- 요청: `ReactionFilter`
- 성공: **200**, data=`ReactionAnalytics`
- 처리: 기간·채널·상품 필터 범위의 원본 행을 서버에서 집계한다. 문의 수와 의견 수는 다른 지표다. 미분류 포함 의견 총수를 비율 분모로 사용한다. 데이터 0건의 비율은 0%. AI가 집계 수치를 만들지 않는다.
- 연결 테이블: `customer_reaction`, `customer_feedback`.

## B6. 기본 응답 DTO 필드 사전

아래는 ERD 실제 컬럼에서 정한 응답 필드다. 모든 필드를 반환하며 nullable은 null로 표현한다. FK는 중첩 Entity 대신 ID 문자열이다. 임의 연관관계 전체 직렬화를 하지 않는다. 8장의 파생/복합 DTO와 함께 사용한다.

AiJob의 idempotencyKey/requestHash/inputSnapshot/snapshotSchemaVersion/promptVersion/provider와 ProductImage의 storageKey는 내부 정보이므로 일반 API에서 반환하지 않는다. 모델명·토큰 수·작업의 정제된 오류는 상태 조회에 포함한다. ProductImage.imageUrl은 읽기 API 경로로 계산한다. 아래 column 설명의 DB 생성/초기값은 요청 입력 권한을 의미하지 않는다.

### B6.1 CreatorProfile

→ **A부 7.1절 `CreatorProfile`로 대체.**

### B6.2 BrandGuideline

저장 구조: `brand_guideline`

| JSON 필드 | 자료형 / null | 의미 |
| --- | --- | --- |
| brandGuidelineId | ID 문자열 | 브랜드 기준 ID |
| creatorProfileId | ID 문자열 | 창작자 프로필당 최대 한 건 |
| masterTitle | string 또는 null | 사용자가 입력한 유기 명장 타이틀 원문 |
| masterTitleVerified | boolean | 창작자가 근거를 확인했는지; AI 판단값 아님 |
| masterTitleEvidence | string 또는 null | 타이틀의 확인 근거·출처 메모 |
| desiredTone | string 또는 null | 원하는 분위기와 표현 방식 |
| forbiddenExpressions | string 또는 null | 피할 표현; 줄바꿈으로 구분한 자연어 지침 |
| verifiedHistory | string 또는 null | 창작자가 확인한 공방 역사만 저장 |
| historyEvidence | string 또는 null | 역사 확인 근거·출처 메모 |
| version | 10진 문자열 | 낙관적 잠금 버전 |
| createdAt | UTC 시각 문자열 | UTC 생성 시각 |
| updatedAt | UTC 시각 문자열 | UTC 수정 시각 |

### B6.3 Product

→ **A부 7.1절 `Product`로 대체.** `name`은 null일 수 있다.

### B6.4 ProductImage

→ **A부 7.1절 `ProductImage`로 대체.**

### B6.5 ProductEvidence

저장 구조: `product_evidence`

| JSON 필드 | 자료형 / null | 의미 |
| --- | --- | --- |
| productEvidenceId | ID 문자열 | 근거 ID |
| productId | ID 문자열 | 상품 |
| evidenceType | string | MATERIAL / PROCESS / OTHER |
| claimText | string | 확인하려는 실제 주장 |
| sourceText | string 또는 null | 근거 설명·인용·자료 메모 |
| sourceUrl | string 또는 null | 선택 입력한 외부 근거 주소 |
| verificationStatus | string | 사람이 근거를 확인한 상태 |
| verifiedAt | UTC 시각 문자열 또는 null | 확인 시각 |
| version | 10진 문자열 | 낙관적 잠금 버전 |
| createdAt | UTC 시각 문자열 | UTC 생성 시각 |
| updatedAt | UTC 시각 문자열 | UTC 수정 시각 |

### B6.6 AiJob

→ **A부 7.1절 `AiJob`으로 대체.** `status`에 CANCELLED가 있고 `cancelRequestedAt`·`simulated`를 더했다.

### B6.7 FundingPlan

저장 구조: `funding_plan`

| JSON 필드 | 자료형 / null | 의미 |
| --- | --- | --- |
| fundingPlanId | ID 문자열 | 펀딩 준비안 ID |
| productId | ID 문자열 | 대표 상품; 준비안 하나당 상품 하나 |
| title | string | 준비안 제목 |
| targetAmount | 원화 정수 문자열 또는 null | 원화 목표 금액; 미입력은 NULL |
| expectedShippingDate | 날짜 문자열 또는 null | 계획 전체의 배송 예정일 |
| preparationNotes | string 또는 null | 펀딩 준비 메모 |
| archivedAt | UTC 시각 문자열 또는 null | 숨김 처리 시각 |
| version | 10진 문자열 | 낙관적 잠금 버전 |
| createdAt | UTC 시각 문자열 | UTC 생성 시각 |
| updatedAt | UTC 시각 문자열 | UTC 수정 시각 |

### B6.8 FundingReward

저장 구조: `funding_reward`

| JSON 필드 | 자료형 / null | 의미 |
| --- | --- | --- |
| fundingRewardId | ID 문자열 | 리워드 ID |
| fundingPlanId | ID 문자열 | 펀딩 준비안 |
| name | string | 리워드명 |
| composition | string 또는 null | 구성품·수량 설명; 준비 중 누락 허용 |
| price | 원화 정수 문자열 또는 null | 원화 리워드 가격; 미입력은 NULL |
| quantityLimit | integer 또는 null | 선택적 한정 수량; NULL=한정 여부 미설정 |
| sortOrder | integer | 준비안 내 표시 순서 |
| version | 10진 문자열 | 낙관적 잠금 버전 |
| createdAt | UTC 시각 문자열 | UTC 생성 시각 |
| updatedAt | UTC 시각 문자열 | UTC 수정 시각 |

### B6.9 ContentDocument

저장 구조: `content_document`

| JSON 필드 | 자료형 / null | 의미 |
| --- | --- | --- |
| contentDocumentId | ID 문자열 | 글 문서 ID |
| productId | ID 문자열 | 설명 대상 상품 |
| documentType | string | PRODUCT_DESCRIPTION / FUNDING_STORY |
| fundingPlanId | ID 문자열 또는 null | 펀딩글만 연결하는 준비안 |
| workProjectId | ID 문자열 또는 null | W1: 이 글이 속한 제작 작업(작업당 1문서, B13.3절). 작업 없이 만든 글(후속)은 null |
| currentRevisionId | ID 문자열 또는 null | 현재 편집 기준 버전; 복합 FK 적용 |
| confirmedRevisionId | ID 문자열 또는 null | 사용자가 마지막으로 확정한 버전; 복합 FK 적용 |
| archivedAt | UTC 시각 문자열 또는 null | 숨김 처리 시각 |
| version | 10진 문자열 | 문서 수정·확정 시 낙관적 잠금 |
| createdAt | UTC 시각 문자열 | UTC 생성 시각 |
| updatedAt | UTC 시각 문자열 | UTC 수정 시각 |

### B6.10 ContentRevision

저장 구조: `content_revision`

| JSON 필드 | 자료형 / null | 의미 |
| --- | --- | --- |
| contentRevisionId | ID 문자열 | 버전 ID |
| contentDocumentId | ID 문자열 | 소속 문서 |
| revisionNo | integer | 문서 내 1부터 시작하는 순번 |
| title | string | 이 버전의 제목 |
| body | string | 줄바꿈을 보존한 본문 |
| sourceType | string | AI_GENERATED / MANUAL_EDIT / REVIEW_APPLIED |
| aiJobId | ID 문자열 또는 null | AI_GENERATED일 때 생성 작업 |
| confirmedAt | UTC 시각 문자열 또는 null | 이 버전을 사용자가 확정한 시각; 최초 확정 후 불변 |
| createdAt | UTC 시각 문자열 | 저장 시각; 본문은 이후 변경 금지 |

### B6.11 DiagnosisReport

저장 구조: `diagnosis_report`

| JSON 필드 | 자료형 / null | 의미 |
| --- | --- | --- |
| diagnosisReportId | ID 문자열 | 진단 ID |
| productId | ID 문자열 | 진단 대상 상품 |
| aiJobId | ID 문자열 | DIAGNOSIS 작업 |
| summary | string | 현재 상태·우선 보완 영역 요약 |
| createdAt | UTC 시각 문자열 | 진단 완료 시각 |

### B6.12 DiagnosisItem

저장 구조: `diagnosis_item`

| JSON 필드 | 자료형 / null | 의미 |
| --- | --- | --- |
| diagnosisItemId | ID 문자열 | 진단 항목 ID |
| diagnosisReportId | ID 문자열 | 진단 결과 |
| targetSection | string | PROFILE / BRAND / PRODUCT / EVIDENCE |
| fieldKey | string | 서버가 허용한 대상 필드 키 |
| priority | string | HIGH / MEDIUM / LOW |
| issue | string | 부족하거나 확인할 내용 |
| recommendation | string | 사용자가 보완할 방법 |
| sortOrder | integer | 표시 순서 |
| createdAt | UTC 시각 문자열 | 생성 시각 |

### B6.13 ContentReview

저장 구조: `content_review`

| JSON 필드 | 자료형 / null | 의미 |
| --- | --- | --- |
| contentReviewId | ID 문자열 | 검토 ID |
| contentRevisionId | ID 문자열 | 검토한 정확한 원문 버전 |
| aiJobId | ID 문자열 | CONTENT_REVIEW 작업 |
| summary | string | 검토 요약 |
| missingInformation | string 또는 null | 추가로 필요한 자료 |
| factsToVerify | string 또는 null | 사용자가 사실 확인해야 할 주장 |
| createdAt | UTC 시각 문자열 | 검토 완료 시각 |

W2(B14.4절): 파생 `contentDocumentId`·`sourceRevisionNo`·`suggestionCount`·`simulated`·`isCurrentRevision`·`sourceChanged`를 함께 반환한다.

### B6.14 ContentReviewSuggestion

저장 구조: `content_review_suggestion`

| JSON 필드 | 자료형 / null | 의미 |
| --- | --- | --- |
| contentReviewSuggestionId | ID 문자열 | 제안 ID |
| contentReviewId | ID 문자열 | 검토 |
| sequenceNo | integer | 1~3 |
| originalText | string | 실제 원문에서 발췌한 문장 |
| reason | string | 수정 이유 |
| replacementText | string | 대체 문장 |
| startOffset | integer | 검토 본문의 0 기반 UTF-16 시작 위치 |
| endOffset | integer | UTF-16 끝 위치, 끝 제외 |
| decision | string | PENDING / APPLIED / DEFERRED |
| appliedRevisionId | ID 문자열 또는 null | 반영으로 생성된 새 버전 |
| decidedAt | UTC 시각 문자열 또는 null | 반영·보류 결정 시각 |
| version | 10진 문자열 | 결정 동시 수정 방지 |
| createdAt | UTC 시각 문자열 | 생성 시각 |
| updatedAt | UTC 시각 문자열 | 결정 변경 시각 |

### B6.15 FundingCheckRun

저장 구조: `funding_check_run`

| JSON 필드 | 자료형 / null | 의미 |
| --- | --- | --- |
| fundingCheckRunId | ID 문자열 | 점검 실행 ID |
| fundingPlanId | ID 문자열 | 대상 준비안 |
| contentRevisionId | ID 문자열 또는 null | 작성 후 재점검할 펀딩글 버전 |
| aiJobId | ID 문자열 | FUNDING_CHECK 작업 |
| checklistVersion | string | 팀이 관리한 기본 체크 목록 버전 |
| summary | string | 준비 상태 요약 |
| createdAt | UTC 시각 문자열 | 점검 완료 시각 |

### B6.16 FundingCheckItem

저장 구조: `funding_check_item`

| JSON 필드 | 자료형 / null | 의미 |
| --- | --- | --- |
| fundingCheckItemId | ID 문자열 | 점검 항목 ID |
| fundingCheckRunId | ID 문자열 | 점검 실행 |
| itemCode | string | 고정 항목 코드 또는 REWARD:\{id\}:PRICE 등 안정적 키 |
| label | string | 점검 당시 항목명 |
| checkResult | string | PASS / MISSING / NEEDS_VERIFICATION |
| detail | string | 결과 이유와 필요한 정보 |
| resolutionStatus | string | OPEN / MARKED_DONE; 사용자 표시 |
| resolutionNote | string 또는 null | 보완 설명 |
| resolvedAt | UTC 시각 문자열 또는 null | 사용자가 보완 완료로 표시한 시각 |
| sortOrder | integer | 표시 순서 |
| version | 10진 문자열 | 사용자 표시 동시 수정 방지 |
| createdAt | UTC 시각 문자열 | 생성 시각 |
| updatedAt | UTC 시각 문자열 | 사용자 표시 수정 시각 |

### B6.17 MarketingPlan

저장 구조: `marketing_plan`

| JSON 필드 | 자료형 / null | 의미 |
| --- | --- | --- |
| marketingPlanId | ID 문자열 | 콘텐츠 기획 ID |
| productId | ID 문자열 | 주제의 대상 상품 |
| channel | string | 7장 SNS 채널 코드 |
| objective | string | 홍보 목적 |
| aiJobId | ID 문자열 | SNS_TOPICS 작업 |
| createdAt | UTC 시각 문자열 | 생성 시각 |

### B6.18 MarketingTopic

저장 구조: `marketing_topic`

| JSON 필드 | 자료형 / null | 의미 |
| --- | --- | --- |
| marketingTopicId | ID 문자열 | 주제 ID |
| marketingPlanId | ID 문자열 | 생성 묶음 |
| title | string | 콘텐츠 주제 |
| description | string | 추천하는 내용·방향 |
| sortOrder | integer | 표시 순서 |
| selectedAt | UTC 시각 문자열 또는 null | 사용자가 선택한 시각; NULL=미선택 |
| createdAt | UTC 시각 문자열 | 생성 시각 |

### B6.19 SnsPost

저장 구조: `sns_post`

| JSON 필드 | 자료형 / null | 의미 |
| --- | --- | --- |
| snsPostId | ID 문자열 | SNS 초안 ID |
| marketingTopicId | ID 문자열 | 선택한 주제 |
| sourceRevisionId | ID 문자열 | 생성에 사용한 확정 상품 소개글 버전 |
| aiJobId | ID 문자열 | SNS_CAPTION 작업 |
| generatedBody | string | 최초 AI 생성 원문; 이후 불변 |
| body | string | 사용자가 수정·저장하는 현재 본문 |
| version | 10진 문자열 | 편집 충돌 방지 |
| createdAt | UTC 시각 문자열 | 생성 시각 |
| updatedAt | UTC 시각 문자열 | 수정 시각 |

### B6.20 CustomerReaction

저장 구조: `customer_reaction`

| JSON 필드 | 자료형 / null | 의미 |
| --- | --- | --- |
| customerReactionId | ID 문자열 | 반응 기록 ID |
| productId | ID 문자열 또는 null | 선택 연결 상품; 공방 전체 게시물은 NULL |
| snsPostId | ID 문자열 또는 null | 플랫폼에서 만든 글이면 선택 연결 |
| publishedOn | 날짜 문자열 | 외부 채널에 게시한 날짜 |
| channel | string | SNS 채널 코드; 관측 당시 값 |
| postReference | string 또는 null | 게시물 URL 또는 식별 메모 |
| inquiryCount | integer 또는 null | NULL=아직 입력 안 함, 0=확인한 문의 없음 |
| observedAt | UTC 시각 문자열 또는 null | 문의 수를 확인한 시각 |
| note | string 또는 null | 관측 메모 |
| version | 10진 문자열 | 편집 충돌 방지 |
| createdAt | UTC 시각 문자열 | 기록 생성 시각 |
| updatedAt | UTC 시각 문자열 | 기록 수정 시각 |

### B6.21 CustomerFeedback

저장 구조: `customer_feedback`

| JSON 필드 | 자료형 / null | 의미 |
| --- | --- | --- |
| customerFeedbackId | ID 문자열 | 의견 ID |
| customerReactionId | ID 문자열 | 게시물 반응 기록 |
| opinionText | string | 고객 의견 원문; 이름·연락처 수집 불필요 |
| category | string 또는 null | AI 대표 주제; NULL=미분류 |
| classificationJobId | ID 문자열 또는 null | REACTION_CLASSIFICATION 작업 |
| classifiedAt | UTC 시각 문자열 또는 null | 분류 결과 저장 시각 |
| version | 10진 문자열 | 의견 수정과 분류 결과 경합 방지 |
| createdAt | UTC 시각 문자열 | 생성 시각 |
| updatedAt | UTC 시각 문자열 | 수정 시각 |

## B7. 요청 DTO 정의

`!`는 필수, `?`는 생략 가능이다. nullable은 명시적으로 `또는 null`을 적었다. PATCH는 최소 한 업무 필드가 필요하고 공통 길이·금액·날짜 규칙을 적용한다. 아래의 expected* 필드는 제어용 요청 값이며 DB 컬럼을 추가하지 않는다.

| DTO | 허용 필드·필수 조건 |
| --- | --- |
| VersionRequest | expectedVersion! (Version) |
| VerificationRequest | expectedVersion!, confirmed! (boolean) |
| ProfilePatch | → A부 7.2절로 대체. (이전 정의: expectedVersion!; creatorName?, workshopName?, region?, careerDescription?, workField?, productionMethod?, representativeWorks?, introduction? (모두 string 또는 null) |
| BrandPatch | expectedVersion!; masterTitle?, masterTitleEvidence?, desiredTone?, forbiddenExpressions?, verifiedHistory?, historyEvidence? (string 또는 null); historyConfirmed? (boolean, 요청 확인용이며 저장 컬럼 없음) |
| ProductCreate | → A부 7.2절로 대체(name 선택). (이전 정의: name!; material?, sizeDescription?, price?, productionMethod?, features?, description?, careInstructions? (각 nullable); price는 Money12 문자열 또는 null |
| ProductPatch | → A부 7.2절로 대체(name=null 허용) |
| ImageUpload | → A부 7.2절로 대체(cutCode? 추가, Idempotency-Key 필수). (이전 정의: multipart: file! (binary), expectedProductVersion! (문자열), altText? (최대 500자). 정렬·파일명·MIME·크기는 서버 결정. multipart 필드에 null 문자열 금지 |
| ImageOrder | expectedProductVersion!; imageIds! (현재 사진 전체 ID 배열, 중복 금지, 최대 10개, 보관 원본 ID 제외) |
| EvidenceCreate | expectedProductVersion!; evidenceType!, claimText!; sourceText?, sourceUrl? (각 nullable, 최종 하나 이상) |
| EvidencePatch | expectedVersion!, expectedProductVersion!; evidenceType?, claimText?, sourceText?, sourceUrl?; 필수 속성 null 금지 |
| EvidenceVerification | expectedVersion!, expectedProductVersion!, confirmed! |
| DocumentCreate | documentType!; fundingPlanId? (ID 또는 null). 타입별 조건 충족 |
| GenerationRequest | expectedVersion! (문서); expectedCurrentRevisionId! (ID 또는 null); additionalInstruction? (string, 기본 빈 문자열). language는 ko로 고정. **W1은 expectedVersion!만**(나머지는 400, B13.7절) |
| RevisionCreate | expectedVersion! (문서), expectedCurrentRevisionId! (ID), title!, body!. **W1은 expectedVersion!, title!, body!**(B13.7절) |
| SelectGeneratedRevision | expectedVersion! (문서), contentRevisionId! |
| ConfirmRevision | expectedVersion! (문서), contentRevisionId! |
| DiagnosisRequest | expectedProductVersion!; additionalInstruction? (기본 빈 문자열) |
| ReviewRequest | expectedDocumentVersion!, contentRevisionId!; additionalInstruction?. **W2는 expectedVersion!(문서), contentRevisionId!만**(나머지는 400, B14.4절) |
| SuggestionDecision | expectedVersion! (제안), decision! (PENDING 또는 DEFERRED) |
| ApplySuggestions | expectedDocumentVersion!; suggestions! 배열(1~3개), 각 항목은 contentReviewSuggestionId!, expectedVersion!. ID 중복 금지(W2 그대로, B14.4절) |
| FundingPlanCreate | title!; targetAmount? (Money15 또는 null), expectedShippingDate? (Date 또는 null), preparationNotes? (string 또는 null) |
| FundingPlanPatch | expectedVersion!; FundingPlanCreate 업무 필드 중 하나 이상. title=null 금지 |
| RewardCreate | expectedPlanVersion!, name!; composition? (string 또는 null), price? (양수 Money12 또는 null), quantityLimit? (양수 integer≤2147483647 또는 null) |
| RewardPatch | expectedVersion!, expectedPlanVersion!; RewardCreate의 업무 필드 중 하나 이상. name=null 금지 |
| RewardOrder | expectedPlanVersion!; rewardIds! (현재 리워드 전체 ID 배열, 0~50개, 중복 금지) |
| FundingCheckRequest | expectedPlanVersion!; contentRevisionId? (ID 또는 null, 기본 null); additionalInstruction? |
| ResolutionPatch | expectedVersion! (항목); resolutionStatus? (OPEN 또는 MARKED_DONE); resolutionNote? (string 또는 null). 하나 이상 필요 |
| MarketingPlanRequest | expectedProductVersion!, channel!, objective! (최대 500자); topicCount? (1~10, 기본 5), additionalInstruction? |
| TopicSelection | selected! (boolean). expectedVersion은 존재하지 않으므로 받지 않음 |
| SnsPostRequest | sourceRevisionId! (확정 상품 소개글 ID); additionalInstruction? |
| SnsPostPatch | expectedVersion!, body! (최대 2,000자) |
| ReactionCreate | publishedOn!, channel!; productId?, snsPostId? (ID 또는 null), postReference? (string 또는 null, 최대 2,048자), inquiryCount? (integer 또는 null), observedAt? (UTC 시각 또는 null), note? (string 또는 null) |
| ReactionPatch | expectedVersion!; postReference?, inquiryCount?, observedAt?, note?. productId/snsPostId/channel/publishedOn 변경 금지 |
| FeedbackCreate | opinionText! (최대 2,000자) |
| FeedbackPatch | expectedVersion!, opinionText! |
| ClassificationRequest | expectedReactionVersion!; feedback! 배열(1~50개), 각 항목은 customerFeedbackId!, expectedVersion!. 중복 ID 금지 |

Money12는 0~999999999999, Money15는 1~999999999999999의 정수 10진 문자열이다. 리워드 가격은 Money12 범위에서 0을 제외한다. 문자열 금액에 콤마·₩·음수·소수점은 허용하지 않는다. 화면 표시와 저장 요청의 표현을 분리한다.

ReactionCreate에서 inquiryCount를 생략하거나 null로 보내면 observedAt도 null이어야 한다. 수치가 있으면 observedAt을 반드시 보낸다. ReactionPatch로 이 둘 중 하나를 바꾸면 반드시 둘을 함께 보내고 최종 상태를 검증한다. publishedOn은 서울 기준 오늘보다 미래일 수 없고, observedAt은 미래가 아니며 서울 날짜 기준 publishedOn 이전일 수 없다. 동일 문의 수를 새로 확인한 경우 observedAt만 갱신하는 것도 가능하나 두 필드를 함께 보낸다.

expectedVersion만 있는 상태 변경 요청의 버전은 경로 자원의 버전이다. 부모·자식 버전이 함께 필요한 요청에서 하나를 생략하면 400이 아니라 422 VALIDATION_FAILED다. 명세에 적지 않은 optimistic-lock 필드를 새로운 테이블 컬럼으로 추가하지 않는다.


### B7.1 enum 값

| 필드 | 허용 값 |
| --- | --- |
| verificationStatus | UNCONFIRMED, CONFIRMED |
| evidenceType | MATERIAL, PROCESS, OTHER |
| documentType | PRODUCT_DESCRIPTION, FUNDING_STORY |
| sourceType | AI_GENERATED, MANUAL_EDIT, REVIEW_APPLIED (응답 전용) |
| aiJob.purpose | (A부 목적 ONBOARDING_DIRECTION, BRAND_LAYER, DESIGN_ITEM 추가) PRODUCT_DESCRIPTION, FUNDING_STORY, DIAGNOSIS, CONTENT_REVIEW, FUNDING_CHECK, SNS_TOPICS, SNS_CAPTION, REACTION_CLASSIFICATION |
| aiJob.status | PENDING, RUNNING, SUCCEEDED, FAILED, CANCELLED (응답 전용, A부 4.2절) |
| diagnosisItem.targetSection | PROFILE, BRAND, PRODUCT, EVIDENCE |
| diagnosisItem.priority | HIGH, MEDIUM, LOW |
| suggestion.decision | PENDING, APPLIED, DEFERRED. PATCH는 PENDING/DEFERRED만 |
| checkResult | PASS, MISSING, NEEDS_VERIFICATION (응답 전용) |
| resolutionStatus | OPEN, MARKED_DONE |
| channel | INSTAGRAM, NAVER_BLOG, YOUTUBE, FACEBOOK, OTHER |
| customerFeedback.category | PRICE, DESIGN, USAGE, MATERIAL, CARE, DELIVERY, PURCHASE, OTHER 또는 null |

category의 UNCLASSIFIED는 집계 응답과 조회 필터에서만 쓰는 별칭이다. DB에는 null을 유지한다. 공통 sourceChanged 등 Boolean 파생값을 별도 상태 enum이나 영속 컬럼으로 만들지 않는다.

## B8. 복합·파생 응답 DTO

| DTO | data 필드 |
| --- | --- |
| DocumentDetail | document: ContentDocument; currentRevision: ContentRevision 또는 null; confirmedRevision: ContentRevision 또는 null |
| DocumentRevisionMutation | document: ContentDocument; revision: ContentRevision |
| ProductMutation | productId: ID; productVersion: Version; verificationStatus: enum; verifiedAt: UTC 또는 null |
| ProductImageMutation | image: ProductImage; product: ProductMutation |
| ProductImagesMutation | images: ProductImage[]; product: ProductMutation |
| ProductEvidenceMutation | evidence: ProductEvidence; product: ProductMutation |
| FundingPlanDetail | plan: FundingPlan; rewards: FundingReward[] |
| FundingRewardMutation | reward: FundingReward; plan: FundingPlan |
| DiagnosisDetail | report: DiagnosisReport; items: DiagnosisItem[] |
| ReviewDetail | review: ContentReview; sourceRevision: ContentRevision; suggestions: ContentReviewSuggestion[] |
| ReviewApplyResult | document: ContentDocument; revision: ContentRevision; suggestions: ContentReviewSuggestion[] (이번에 선택한 항목) |
| FundingCheckDetail | run: FundingCheckRun; items: FundingCheckItem[] |
| MarketingPlanDetail | plan: MarketingPlan; topics: MarketingTopic[] |

### B8.1 계산해서 반환하는 필드

6장 기본 DTO에 다음 필드를 추가한다. 여기 적힌 파생 필드 이외를 임의 생성하지 않는다.

| DTO | 추가 필드 | 의미 |
| --- | --- | --- |
| ProductImage | (A부 7.1절로 대체) | — |
| ContentDocument | state: string | EMPTY / DRAFT / CONFIRMED / DRAFT_WITH_CONFIRMED_VERSION |
| ContentDocument(W1) | productMatchesWork: boolean | 작업의 현재 상품과 문서 상품이 같은지(B13.3절) |
| ContentRevision | isCurrent: boolean, isLatestConfirmed: boolean | 현재 문서 포인터와 비교; confirmedAt이 있는 과거 확정본도 존재 가능 |
| ContentRevision(W1) | sourceChanged: boolean 또는 null | AI_GENERATED만: 그 작업 스냅샷의 inputHash와 현재 입력이 다른지. 그 밖 null(B13.6절) |
| DiagnosisReport | sourceChanged: boolean | 진단 입력 스냅샷과 현재 정보 비교 |
| ContentReview | isCurrentRevision: boolean, sourceChanged: boolean | 현재 원문 여부와 브랜드·상품 등 검토 기준 변경 여부(W2: B13.5 `inputHash` 비교, 그 밖의 파생 필드는 B14.4절) |
| FundingCheckRun | isLatest: boolean, sourceChanged: boolean | 가장 최근 성공 실행 여부 및 원본 변경 여부 |
| MarketingPlan | sourceChanged: boolean | 생성 입력의 현재 변경 여부 |
| SnsPost | productId: ID, channel: enum, sourceChanged: boolean | 주제→기획을 통해 계산; 소스는 sourceRevisionId로 고정 |
| CustomerReaction | feedbackCount: integer, classifiedFeedbackCount: integer | 현재 연결된 의견 수와 분류된 의견 수 |
| AiJob | (A부 7.1절로 대체) result: JobResult 또는 null, pollAfterMs: integer, sourceChanged: boolean | 성공 결과 식별·폴링 간격·현재 원본과 차이 |

JobResult는 `{type, resourceIds, url}` 세 필드다. SUCCEEDED에서만 result가 있고 그 외는 null. 실패 시 errorCode/errorMessage가 있고 성공·진행 중에는 둘 다 null. inputTokens/outputTokens는 제공자 반환값이 없으면 null이다. 작업이 성공했어도 나중의 데이터 수정으로 결과가 현재 값과 달라질 수 있다. 클라이언트는 result.url을 임의 외부 URL로 취급하지 않고 같은 서버의 `/api/` 경로만 사용한다.

ContentDocument.state: current 없음→EMPTY, current 있음/confirmed 없음→DRAFT, current==confirmed→CONFIRMED, 둘 다 있고 다름→DRAFT_WITH_CONFIRMED_VERSION. EMPTY에는 확정 포인터가 없어야 한다. AI 생성이 끝난 뒤 검토 화면을 만들기 전에 document를 다시 조회하여 최신 포인터와 version을 확인한다.

### B8.2 반응 집계 응답

ReactionAnalytics는 다음 필드를 모두 반환한다. 예시는 총 의견 10개에 미분류 2개가 있는 경우다.

```json
{
  "data": {
    "filter": {"from": "2026-11-01", "to": "2026-11-03", "channel": null, "productId": null},
    "reactionCount": 3,
    "inquiryRecordedCount": 2,
    "inquiryMissingCount": 1,
    "inquiryTotal": 7,
    "feedbackCount": 10,
    "classifiedFeedbackCount": 8,
    "unclassifiedFeedbackCount": 2,
    "categories": [
      {"category": "PRICE", "count": 4, "percentage": 40.0},
      {"category": "DESIGN", "count": 3, "percentage": 30.0},
      {"category": "USAGE", "count": 0, "percentage": 0.0},
      {"category": "MATERIAL", "count": 0, "percentage": 0.0},
      {"category": "CARE", "count": 0, "percentage": 0.0},
      {"category": "DELIVERY", "count": 0, "percentage": 0.0},
      {"category": "PURCHASE", "count": 1, "percentage": 10.0},
      {"category": "OTHER", "count": 0, "percentage": 0.0},
      {"category": "UNCLASSIFIED", "count": 2, "percentage": 20.0}
    ]
  },
  "meta": {"requestId": "req_analytics_example"}
}
```

inquiryTotal은 입력한 기록이 하나도 없으면 null이고, 입력 기록이 있지만 모두 0이면 0이다. categories는 위 순서로 항상 9개를 반환한다. percentage는 전체 의견(미분류 포함)을 분모로 계산하고 소수점 한 자리 HALF_UP으로 표시한다. 의견 0건이면 모두 0.0이다. 반올림으로 합계가 100.0과 조금 달라도 원래 건수를 변경하지 않는다. 집계 정수는 JavaScript 안전 정수 범위 내 JSON number로 반환하고 범위를 넘는 데이터는 성공한 잘못된 값으로 절단하지 않는다.

## B9. 업무별 추가 일관성 규칙

### B9.1 글 생성·편집·확정

문서 생성과 AI 작업 접수는 별도 API다. 문서만 만들어지고 생성이 실패하면 EMPTY 문서가 남을 수 있으며 이는 오류 숨김이 아니다. 프론트는 재시도 시 기존 문서를 재사용한다(W1은 작업당 1문서 UNIQUE로 서버가 보장, B13.3절). AI 재생성이든 직접 수정이든 기존 title/body를 UPDATE하지 않고 새 content_revision을 만든다.

본문 확정은 자동 AI 판정이 아니라 WR-10의 사용자 결정이다. confirmedAt은 최초 확정 후 변경하지 않는다. 확정본을 수정하면 새 초안을 만들며 과거 확정본은 보존한다. 동시 저장은 문서 행 잠금+expectedVersion으로 처리하며 revisionNo UNIQUE 충돌을 무시하지 않는다. 후속 수동 저장은 최신 documentVersion/currentRevisionId로 다시 요청한다.

### B9.2 검토 제안

제안은 반드시 원문 body의 0 기반 UTF-16 범위 [startOffset,endOffset)에 대응한다. 서버는 실제 부분 문자열과 originalText가 일치하는지 확인한다. AI가 반환한 위치를 신뢰해 바로 DB에 저장하지 않는다. 제안은 최대 3개이며 원문·이유·대체 문장을 모두 반환한다. 원문에 직접 대응하지 않는 자료 부족·사실 확인은 review.missingInformation/factsToVerify로 제공한다.

반영할 때 현재 버전이 검토 원문과 같아야 한다. 또한 검토 당시의 상품·브랜드·프로필 등 기준이 바뀌면 REVIEW_SOURCE_CHANGED로 재검토를 요구한다. 여러 제안은 겹치지 않는 범위를 뒤에서부터 적용하고 새 버전 하나를 만든다. 첫 반영 후 남은 이전 제안을 별도로 자동 치환하지 않는다. 보류 결정은 본문을 바꾸지 않는다.

W2(B14.5·B14.3절): AI 출력에는 위치를 받지 않고 서버가 `originalText`의 원문 유일 일치로 위치를 계산·저장하며 반영 때 다시 검증한다. ‘상품·브랜드·프로필 등 기준’은 B13.5의 `inputHash`(상품·프로필·작업 값과 최신 확정 `BRAND_DOCUMENT` 결과 ID)다.

### B9.3 펀딩 점검

기본 체크 목록은 ERD의 TARGET_AMOUNT, PRODUCT_PRICE, SHIPPING_DATE, REWARDS_EXIST, REWARD:{id}:COMPOSITION, REWARD:{id}:PRICE, MATERIAL_EVIDENCE를 포함한다. 입력 누락 여부는 서버 규칙으로 계산하고 AI는 보완 설명을 제공한다. 기본 항목이 누락된 AI 결과를 그대로 성공 저장하지 않는다.

원본 입력이 부족해도 준비안을 저장할 수 있다. 각 점검에서 checkResult는 고정하고 사용자 보완 상태만 별도 수정한다. MARKED_DONE이라고 PASS로 바꾸지 않는다. 재점검 결과를 저장할 때 준비안 행을 잠그고 가장 최근 이전 실행의 같은 itemCode의 사용자 표시·메모를 이어받는다. 보완 표시 변경도 같은 준비안 잠금을 사용하여 새 점검 저장과 경합하지 않는다. 이전 실행은 읽기 전용으로 전환한다.

### B9.4 마케팅과 반응

주제 생성 성공 시 기획과 주제 목록을 함께 저장한다. 주제를 선택했다고 SNS 글을 자동 생성하거나 게시하지 않는다. 캡션 생성은 확정 소개글과 주제를 사용자에게 선택받고 한 작업당 한 글만 만든다. 최초 generatedBody는 불변이고 현재 body만 수정한다. 원본 소개글을 나중에 수정해도 sourceRevisionId를 새 버전으로 변경하지 않는다.

반응 기록은 외부 게시물 한 건의 최신 관측 상태다. 의견 한 건에 대표 분류 하나만 저장한다. 분류 재실행 시 기존 분류는 성공 반영 전까지 유지하고, 의견 수정 시에는 즉시 분류를 초기화한다. 분류 결과 저장은 대상 의견 ID 순서로 잠그고 모든 version을 검사한 뒤 원자적으로 갱신한다. 하나라도 바뀌면 전체 결과를 취소하고 ai_job만 FAILED/SOURCE_CHANGED로 정리한다.

### B9.5 잠금 순서

업무별로 잠금 획득 순서를 코드 전체에서 통일한다. 상품 관련 변경은 Product→Evidence/Image, 준비안 변경은 Product→FundingPlan→Reward/CheckItem, 글 변경은 Product→FundingPlan(해당 시)→ContentDocument→Revision/Suggestion, 반응 변경은 Product(해당 시)→CustomerReaction→CustomerFeedback ID 오름차순을 기본으로 한다. AI 완료 트랜잭션은 AiJob을 먼저 잠그고 이후 같은 업무 순서를 따른다. 일반 업무 변경은 AiJob을 잠그지 않는다. 실제 채택 JPA/SQL 구현에서 잠금과 교착 재시도를 별도 검증한다. W1·W2의 실제 순서(상품은 잠그지 않고 `work_project` `FOR SHARE` → `content_document` `FOR UPDATE` → 제안 ID 오름차순)는 B13.8·B14.7절이 우선한다.

## B10. 프론트 연결 예시

다음은 한 화면 흐름에 필요한 최소 호출 예시다. ID와 값은 설명용이며 실제 창작자의 사실·이력을 만들어 넣은 것이 아니다.

1. GET /creator-profile, GET /brand-guideline로 저장된 기준을 불러온다.
2. POST /products 또는 GET /products/{productId}로 상품을 준비한다.
3. POST /products/10/documents에 `{ "documentType": "PRODUCT_DESCRIPTION" }`을 전송한다.
4. 응답 문서가 ID="20", version="0", current=null이면 다음 요청을 보낸다.

```http
POST /api/documents/20/generations
Content-Type: application/json
Idempotency-Key: 019a52d0-0000-7000-8000-000000000001
```

```json
{
  "expectedVersion": "0",
  "expectedCurrentRevisionId": null,
  "additionalInstruction": "입력한 상품의 쓰임을 쉽게 설명해 주세요."
}
```

5. 202 응답의 statusUrl을 조회한다. SUCCEEDED면 결과 버전과 문서 상세를 다시 읽는다. FAILED면 현재 글을 그대로 보존하고 오류·재시도 버튼을 보여준다.
6. 현재 version="1", currentRevisionId="100"일 때 편집 저장 예시:

```json
{
  "expectedVersion": "1",
  "expectedCurrentRevisionId": "100",
  "title": "상품 소개",
  "body": "창작자가 실제 정보를 확인해 수정한 소개 문장입니다.\n두 번째 문단입니다."
}
```

위 본문을 POST /documents/20/revisions로 보낸다. 새 ID/버전은 응답을 사용하며 예상 숫자로 추정하지 않는다. 검토 요청은 방금 저장된 contentRevisionId로 보내고, 최종 확정은 별도 PUT /documents/20/confirmation을 사용한다.

복사는 WR-07의 확정 버전 body를 Clipboard API에 전달하는 프론트 동작이다. 복사 성공 안내는 실제 클립보드 성공 후 표시한다. 다운로드는 WR-11을 사용한다. 복사/내보내기 버튼 클릭마다 저장 API를 중복 호출하지 않는다.

## B11. Codex 구현·검증 기준

1. 관련 ERD 테이블과 현재 코드·패키지 규칙을 확인하고 해당 도메인 소유 Entity를 재사용한다.
2. Entity → Repository → DTO → Service → Controller 순으로 필요한 선행 계약을 확인한다. 특정 레이어로 한정된 작업은 범위를 넘는 누락을 보고한다.
3. Request DTO는 7장 허용 필드와 조건, Response DTO는 6장/8장 필드와 null 의미를 따른다. Entity를 Controller에서 직접 반환하지 않는다.
4. 서비스가 버전·관계·상태·트랜잭션을 담당하고 Controller는 HTTP 처리·Validation·서비스 호출만 맡는다. 이미지 저장/AI 제공자 어댑터의 실패는 업무 결과와 함께 처리한다.
5. 기존 ERD에 없는 파생 응답 필드를 영속 컬럼으로 추가하지 않는다. enum 코드 변경·스키마 수정이 필요하면 ERD와 API 변경을 먼저 함께 검토한다.
6. 아래 검증 항목은 개발 후 실행할 기준이다. **이번 문서 작성에서 API 서버·MySQL·브라우저 기능 테스트를 실행한 것은 아니다.**

| 검증 ID | 시나리오 | 기대 결과 |
| --- | --- | --- |
| API-01 | 가입·로그인 없이 최초 프로필 조회 | 고정 업무 프로필 반환, 회원 테이블 없음 |
| API-02 | PATCH 필드 생략·null·읽기 전용 입력 | 유지/비움/400 구분 |
| API-03 | BIGINT 최대 ID·문자열 금액·version | JavaScript 정밀도 손실 없이 직렬화, 잘못된 형식 거절 |
| API-04 | 상품·사진·근거 수정 | 부모 version 증가와 확인 초기화가 함께 저장 |
| API-05 | 손상 파일·허용 외 이미지·개수 초과 | 413/415/422 구분, DB·파일 정리 |
| API-06 | 사진/리워드 순서 교환 | UNIQUE 충돌 없이 전부 재배치 또는 롤백 |
| API-07 | 같은 AI 키 같은/다른 요청 | 기존 작업 반환 / 409 |
| API-08 | AI 접수 후 외부 장애·서버 중단 | FAILED·복구 상태, 기존 본문 유지 |
| API-09 | 생성 중 수동 수정·대상 숨김 | 현재 글 덮어쓰기 없음 / 숨김 대상 결과 저장 거절 |
| API-10 | 두 탭에서 같은 글 저장 | 409와 최신 버전 재조회 안내 |
| API-11 | 확정 후 수정·재접속 | 과거 확정본·새 초안 각각 유지 |
| API-12 | 같은 확정/제안 반영 재전송 | 명시한 반복 규칙에 따라 중복 버전 없음 |
| API-13 | 검토 제안 4개·잘못된 원문·이모지 위치 | 형식·UTF-16 일치 검증, 잘못된 결과 미저장 |
| API-14 | 검토 후 글/브랜드 변경·제안 범위 겹침 | 409/422, 자동 치환 없음 |
| API-15 | 미입력 펀딩 자료 저장·보완 표시·재점검 | 저장 가능, 서버 누락 판정과 보완 표시 분리 |
| API-16 | 점검 저장과 보완 표시 동시 변경 | 최신 실행에 일관된 표시 승계, 과거 수정 방지 |
| API-17 | 미확정·다른 상품 원문으로 SNS 생성 | 422, 생성 작업 성공 처리 안 함 |
| API-18 | 문의 null/0·의견 분류 0건 | 미입력과 0 구분, 나눗셈 오류 없음 |
| API-19 | 분류 중 의견 하나 수정 | 묶음 전체 반영 취소, 최신 원문 보존 |
| API-20 | 집계 기간/채널/상품 필터 | 원본 행 기준 count·미분류 포함 비율 일치 |
| API-21 | 확정 TXT·클립보드 | 본문·한글·공백·줄바꿈 유지 |
| API-22 | 숨김·부모/자식 오연결·선택 필터 오류 | 규정된 404/409/422 구분 |
| API-23 | DB 커밋 실패·요청 응답 유실 | 성공으로 가장하지 않음, 안전한 상태 재조회 |
| API-24 | 필수/권장/선택 라우트 구현 범위 | 제외 기능의 가짜 성공 API 없음 |

## B12. 구현 범위 매핑

SP-02·MK-03은 명세에서 제외되며 API 수 0개다. WR-04 복사는 별도 서버 endpoint 없이 확정 버전 조회를 사용하고 파일 내보내기만 별도 GET을 제공한다. AI-01은 여러 기능이 함께 사용하는 공통 API이며 새로운 Feature ID가 아니다.

| Feature ID | 단계 | 관련 API ID |
| --- | --- | --- |
| BR-01 | Must | EP-PF-02, EP-BR-01, EP-BR-02, EP-BR-03 |
| BR-02 | Must | EP-PF-01, EP-PF-02 |
| SP-01 | Must | EP-PD-01, EP-PD-02, EP-PD-03, EP-PD-04, EP-PD-05, EP-PD-06, EP-IM-01, EP-IM-02, EP-IM-03, EP-IM-04, EP-IM-05, EP-EV-01, EP-EV-02, EP-EV-03, EP-EV-04, EP-EV-05 |
| SP-02 | Won’t for now | 현재 구현 제외 |
| AC-01 | Must | EP-DG-01, EP-DG-02, EP-DG-03 |
| AC-02 | Must | EP-RV-01, EP-RV-02, EP-RV-03, EP-RV-04, EP-RV-05 |
| WR-01 | Must | EP-WR-01, EP-WR-02, EP-WR-03, EP-WR-05, EP-WR-09 |
| WR-02 | Must | EP-WR-03, EP-WR-06, EP-WR-07, EP-WR-08, EP-WR-09, EP-RV-05 |
| WR-03 | Must | EP-WR-02, EP-WR-03, EP-WR-04, EP-WR-06, EP-WR-07, EP-WR-10 |
| WR-04 | Should | EP-WR-11 |
| FD-01 | Must | EP-EV-01, EP-EV-02, EP-EV-03, EP-EV-04, EP-EV-05, EP-FD-01, EP-FD-02, EP-FD-03, EP-FD-04, EP-FD-05, EP-FD-06, EP-FD-07, EP-FD-08, EP-FD-09, EP-FD-10, EP-FD-11, EP-FD-12, EP-FD-13 |
| MK-01 | Should | EP-MK-01, EP-MK-02, EP-MK-03, EP-MK-04 |
| MK-02 | Should | EP-MK-05, EP-MK-06, EP-MK-07, EP-MK-08 |
| MK-03 | Won’t for now | 현재 구현 제외 |
| MK-04 | Could | EP-CR-01, EP-CR-02, EP-CR-03, EP-CR-04, EP-CR-05, EP-CR-06, EP-CR-07, EP-CR-08, EP-CR-09 |

<a id="writing-w1"></a>

## B13. Writing 1차(W1): 제작 작업의 상품 소개글

기준: `origin/develop` `1427a5add19d580da7d2c7ba0832c5eef76758bf`(2026-11-26 fetch). 이 커밋의 Entity·Repository·Service·Flyway V1~V7과 `frontend/src/pages/work/WorkProjectPage.jsx`·`app/workDraftModel.js`를 직접 읽고 정했다. (작성 당시 계약만 있었다. 구현 현황: W1-1·W1-2·W1-3은 develop 병합(W1-3은 PR #31 `a68f3ba`), W1-4 프론트 전체는 PR #32 `00e17e6`으로 develop 병합 — B13.10절. 후속 W2 검토·개선 제안은 B14장.) W1 범위에서는 이 장이 B4~B9장의 같은 엔드포인트·DTO·규칙보다 우선한다. W1 밖의 B부 계약은 삭제하지 않고 후속으로 보존한다.

### B13.1 범위

| 구분 | 내용 |
| --- | --- |
| 대상 | 제작 작업(`work_project`) 하나에 속한 상품 소개글(`documentType=PRODUCT_DESCRIPTION`) 문서 하나. 원본 제작 4단계(본문)·5단계(확인·확정)에 연결한다. 6단계(활용)·7단계(완료)는 화면 동작이다(DESIGN.md) |
| 동작 | 문서 준비·조회(EP-WR-12·13·03), AI 초안 생성 접수(EP-WR-05, 서버 mock·BAZE), 버전 목록·조회(EP-WR-06·07), 직접 수정 저장(EP-WR-08), 이력에 남은 AI 초안 선택(EP-WR-09), 최종 확정(EP-WR-10), 작업 상태 조회·결과 적용 중단(D-AI-01·02 그대로) |
| 제외(후속) | 상품 경로의 문서 만들기·목록(EP-WR-01·02), 숨김(EP-WR-04), TXT 다운로드(EP-WR-11, W1은 브라우저 내보내기·복사), 펀딩글(FUNDING_STORY: `funding_plan` 테이블·FK 없음), 검토 제안 반영(REVIEW_APPLIED·EP-RV-*, W2 계약은 B14장), 진단·SNS·고객 반응, 생성 추가 지시문(`additionalInstruction`), 구성 제안 받기(3단계 AI). 확정 소개글의 결과물 목록(D-RS-01) 표시(WU-03)는 W2-7에서 변경했다(B16장) |
| A부 영향 | A부 29개 API의 요청·응답·오류 계약은 바꾸지 않는다. D-WK-04의 `step` 0~3과 단계 검사, `WorkProject` DTO, D-ON-01 `resultHeads`(문답 결과 문서만)는 그대로다(D-RS-01은 W2-7에서 확정 소개글을 포함하도록 확장했고 문답 결과 행은 그대로다, B16장). D-AI-01·02는 기존 계약 그대로 W1 작업에도 쓴다. A부 오류 코드 `PRODUCT_NOT_READY`·`WORK_STEP_INCOMPLETE`·`VALIDATION_FAILED`는 의미를 바꾸지 않고 EP-WR-12에서 재사용한다 |

### B13.2 문서와 실제 코드의 불일치(이번 정비에서 확인·반영)

| # | 문서(정비 전) | 실제 코드(`1427a5a`) | W1 결정 |
| --- | --- | --- | --- |
| 1 | B1·ERD 4.27: 상품 글은 `creator_profile_id=1`·`result_source=NULL`, 작업↔문서 연결은 후속 | `content_document`에 작업 참조 없음(V7). 상품 ID만으로는 같은 상품의 여러 작업을 구분할 수 없음 | `content_document.work_project_id`(V8, UNIQUE) 추가, 작업 경로 API(B13.3절) |
| 2 | EP-WR-05·ERD 8.1·8.2: 상품 `features`·`careInstructions`, `evidence`, `brandGuideline`을 입력으로 씀 | `product.features`·`care_instructions` 컬럼·Entity 필드는 있으나 쓰는 API가 없어 항상 NULL. 확인 API(EP-PD-05)가 없어 `verification_status`는 항상 UNCONFIRMED. `product_evidence`·`brand_guideline`·`funding_plan` 테이블 없음(V1~V7) | 실제로 저장되는 필드만 스냅샷에 넣고 모든 값을 ‘미확인 작가 입력’으로 다룬다(B13.5절) |
| 3 | B1: 브랜드 입력을 현재 확정 문장으로 할지 결과 버전으로 할지 미정 | writing은 onboarding을 import하지 않는다(ERD 5장, onboarding이 `ResultRecorder`만 호출). `BRAND_DOCUMENT` 결과 문서는 writing 소유 | 최신 확정 `BRAND_DOCUMENT` 결과 버전 본문(B13.5절) |
| 4 | B5·B7: 문서 쓰기에 `expectedVersion`과 `expectedCurrentRevisionId`를 함께 받음 | `ContentDocument.version`은 JPA `@Version`이고 포인터 이동이 항상 version을 올린다 | 문서 `expectedVersion` 하나로 검사(A부 3.5절과 같음). `expectedCurrentRevisionId`는 받지 않는다(400) |
| 5 | EP-WR-08: 현재 버전이 없는 빈 문서는 409 `DOCUMENT_EMPTY` | 원본 4단계는 ‘직접 작성하거나 아래에서 초안을 받아보세요’ | 빈 문서에도 첫 직접 작성본 저장 허용 |
| 6 | B3: B부 작업은 취소 API를 쓰지 않음 | `AiJobService.cancel`은 목적과 무관하게 해당 `AiJobTarget.release`를 호출한다. 프론트 `JobDialog`에 중단이 있다 | W1 작업도 D-AI-02로 결과 적용 중단(B13.6절) |
| 7 | ERD 4.10: 상품 글의 생성·확정 규칙은 이전 판 | `ContentRevision`의 팩터리는 `composed`뿐이고 `confirmed_at`이 `updatable=false` | 구현 W1-2에서 직접 수정·AI 버전 팩터리와 `confirmed_at` 최초 1회 설정을 더한다(스키마 변경 없음) |
| 8 | A부 4.1: AI 작업은 후보 3안 생성에만 | `AiJobPurpose.PRODUCT_DESCRIPTION`(상품 필수)·DB CHECK에 이미 있다. `AiJobTargets`는 목적마다 `AiJobTarget` 하나를 요구하고 워커·복구는 목적과 무관하다. `ChoiceGenerationJobs.supports`는 문답 3목적만 | writing에 `AiJobTarget` 구현 하나를 더해 재사용. 새 작업 엔진·제공자 설정·인증 없음 |
| 9 | 머리말·AGENTS.md: BAZE 제공자 develop 병합 전 | PR #26(`1427a5a`)으로 병합 | 문구 정정 |
| 10 | 상품 글과 문답 결과 문서가 섞일 우려 | `ContentRevisionRepository.findResults`·`findResultById`, `ContentDocumentRepository.findResultHeads`·`findResultDocumentForUpdate`가 모두 `result_source`로 거른다 | 상품 글은 `result_source=NULL`이라 A부 조회·기록에 나타나지 않는다. W1 API는 반대로 `result_source IS NULL AND work_project_id IS NOT NULL`만 다룬다(그 밖 404) |
| 11 | — | `BazeChatClient`·`AiJobExecution`의 실패 문구가 ‘후보를 만들지 못했어요’ | 구현 때 목적에 맞는 문구로 바꾼다(코드값 변경 없음) |

### B13.3 저장 구조와 제작 작업 연결

- **연결(결정)**: `content_document.work_project_id BIGINT NULL`, FK → `work_project.work_project_id`(RESTRICT), UNIQUE. 작업 하나에 상품 소개글 문서 하나다. 문서의 `product_id`는 만들 때 작업의 상품으로 정하고 바꾸지 않는다(ERD 4.9, V8 예정).
- 비교한 대안:

| 안 | 판단 |
| --- | --- |
| 상품 경로만 사용(EP-WR-01, 마이그레이션 없음) | 같은 상품의 작업 두 개가 같은 문서 목록을 본다. 화면이 문서 ID를 기억해도 서버가 작업과의 관계를 검증하지 못하고 새로고침·다른 기기에서 잃는다 → 불가 |
| `work_project.content_document_id` 추가 | 문서를 만들 때 작업 행이 바뀌어 작업 version이 오르고, 열린 제작 화면의 다음 D-WK-04가 409가 된다. A부 `WorkProject` DTO도 바뀌고 work가 writing을 참조해 의존이 양방향이 된다 → 채택 안 함 |
| 스냅샷 JSON에만 작업 ID | FK·UNIQUE·조회 인덱스가 없다(ERD 2.1의 JSON 사용 범위 밖) → 불가 |
| **`content_document.work_project_id`(채택)** | 기존 행은 NULL로 그대로(문답 결과 문서 영향 없음), 작업 행·A부 DTO 불변, UNIQUE가 작업당 1문서와 동시 생성 중복을 DB에서 막는다, 의존 방향은 writing → work 하나 |

- 서비스 불변조건(DB CHECK 아님, ERD 2.2절과 같은 이유): `work_project_id IS NOT NULL` ⇒ `document_type='PRODUCT_DESCRIPTION'`, `result_source IS NULL`, `product_id IS NOT NULL`, `funding_plan_id IS NULL`이고 `product_id`는 생성 시점의 작업 상품이다. 문답 결과 문서(`result_source IS NOT NULL`)는 `work_project_id IS NULL`이다.
- 버전 행: AI 초안은 `AI_GENERATED`(`ai_job_id` 필수, 기존 UNIQUE로 작업 하나에 버전 하나), 직접 수정은 `MANUAL_EDIT`. W1은 `COMPOSED`·`REVIEW_APPLIED`를 만들지 않는다. 제목·본문은 UPDATE하지 않고, `confirmed_at`만 처음 확정할 때 한 번 채운다.
- 문서 version: current·confirmed 포인터가 바뀔 때만 1 증가한다. 생성 접수와 current로 옮기지 않은 AI 초안 INSERT(이력만)는 문서 version을 바꾸지 않는다.
- **작업의 상품이 바뀐 경우(WU-02, 결정 전 기본 동작)**: 문서를 만든 뒤 작업 0단계에서 상품을 바꾸거나 비울 수 있다(D-WK-04 그대로). 그 문서는 이전 상품의 글이므로 문서 쓰기(EP-WR-05·08·09·10)와 기존 문서를 돌려주는 EP-WR-12는 `document.productId ≠ work.productId`(작업 상품 null 포함)이면 409 `WORK_PRODUCT_CHANGED`(`details: {documentProductId, workProductId}`)다. 읽기(EP-WR-03·06·07·13)는 허용하고 `productMatchesWork=false`로 알린다. 작업의 상품을 되돌리면 이어서 쓸 수 있다.

### B13.4 엔드포인트

경로 앞의 `/api`를 생략했다. 3장의 파싱·400·404·413·415·서버 오류 규칙을 공통 적용한다. 문서 경로의 `{documentId}`가 없거나 W1 문서가 아니면(문답 결과 문서, 작업에 연결되지 않은 문서) 404 `RESOURCE_NOT_FOUND`이고, 경로·본문의 버전 ID가 그 문서 소속이 아니어도 404다(3.4절 부모·자식 불일치).

| ID | Method | 경로 | 목적 | 성공 |
| --- | --- | --- | --- | --- |
| EP-WR-12 | POST | `/work-projects/{workProjectId}/document` | 작업의 상품 소개글 문서 준비(없으면 만들고 있으면 그대로) | 201 / 200 |
| EP-WR-13 | GET | `/work-projects/{workProjectId}/document` | 작업의 문서 조회 | 200 |
| EP-WR-03 | GET | `/documents/{documentId}` | 문서 상세 | 200 |
| EP-WR-05 | POST | `/documents/{documentId}/generations` | AI 초안 생성 접수 | 202 |
| EP-WR-06 | GET | `/documents/{documentId}/revisions` | 버전 목록 | 200 |
| EP-WR-07 | GET | `/documents/{documentId}/revisions/{revisionId}` | 버전 하나 | 200 |
| EP-WR-08 | POST | `/documents/{documentId}/revisions` | 직접 수정 저장 | 201 / no-op 200 |
| EP-WR-09 | PUT | `/documents/{documentId}/current-revision` | 이력의 AI 초안을 현재 글로 선택 | 200 |
| EP-WR-10 | PUT | `/documents/{documentId}/confirmation` | 현재 글 최종 확정 | 200 |
| D-AI-01·02 | GET·POST | `/ai-jobs/{jobId}`, `/ai-jobs/{jobId}/cancellation` | 작업 상태·결과 적용 중단(A부 그대로) | 200 |

#### EP-WR-12. 작업의 상품 소개글 문서 준비

- 요청: 본문 없음. `Idempotency-Key`를 받지 않는다: 작업당 1문서 UNIQUE가 자연 키라 연속 클릭·응답 유실 재전송이 같은 문서를 돌려받는다.
- 판정 순서: 작업 `FOR SHARE`(없으면 404) → 그 작업의 문서가 있으면 상품 일치 확인(다르면 409 `WORK_PRODUCT_CHANGED`) 후 200 → 없으면 만들기 조건을 병합 없이 저장된 작업으로 검사한다: `workType=DETAIL_PAGE`(아니면 422 `VALIDATION_FAILED`, `fieldErrors[].field=workType`, WU-01) → 상품 연결·존재·비숨김·소재·양수 가격(상품 `FOR SHARE`, 아니면 422 `PRODUCT_NOT_READY`) → 저장된 `step=3`과 제목·전하고 싶은 이야기·구성 방향이 비어 있지 않음(아니면 422 `WORK_STEP_INCOMPLETE`, 빠진 `step`·`title`·`context`·`concept`을 모두 `fieldErrors`로) → INSERT(`creator_profile_id=1`, `product_id`=작업 상품, `work_project_id`, `document_type=PRODUCT_DESCRIPTION`, 포인터 NULL, version 0) → 201, `Location: /api/documents/{documentId}`.
- 동시 요청: 뒤 요청은 UNIQUE 키 잠금에서 기다렸다가 앞 요청이 커밋되면 위반으로 롤백하고 커밋된 문서를 다시 읽어 200을 돌려준다(3.6절 처리 순서와 같은 방식). `meta.replayed`는 멱등 키 재생이 아니므로 false다.
- 작업 행·작업 version은 바꾸지 않는다. 응답 `DocumentDetail`(EMPTY). 테이블: `work_project`, `product`(읽기), `content_document`.
- 프론트는 3단계 ‘본문 작성하기’에서 D-WK-04로 구성 방향을 저장(같은 단계 저장)한 뒤 이 API를 부른다. 서버가 0~3단계 조건을 저장된 값으로 다시 검사하므로 D-WK-04의 단계 범위를 넓히지 않는다.

#### EP-WR-13. 작업의 문서 조회

- 응답 200 `WorkDocument {workProjectId, document: DocumentDetail 또는 null}`. 작업이 없으면 404. 문서가 아직 없으면 `document: null`(오류 아님)이며 이것이 ‘아직 본문 단계에 들어가지 않음’이다. 읽기 전용이며 문서를 만들지 않는다. 조회 실패(5xx·네트워크)를 문서 없음으로 해석하지 않는다(3.3절).

#### EP-WR-03. 문서 상세

- 응답 200 `DocumentDetail {document, currentRevision, confirmedRevision}`. 두 포인터가 같으면 같은 버전이 두 번 온다.

#### EP-WR-05. AI 초안 생성 접수

- `Idempotency-Key` 필수(3.6절 형식, 범위는 `ai_job` 테이블 전체). 요청 해시 입력: `{"method":"POST","path":"/api/documents/{documentId}/generations","body":{expectedVersion}}`.
- 요청 `GenerationRequest {expectedVersion}`(문서 version).
- 판정 순서: 문서 `FOR UPDATE`(없음·W1 문서 아님 404) → 멱등 키 조회(같은 키·같은 해시: 저장된 작업의 현재 상태로 202 `replayed=true`, 이후 검사 생략 / 다른 해시: 409 `IDEMPOTENCY_KEY_REUSED`) → `expectedVersion` 409 `VERSION_CONFLICT` → 상품 일치 409 `WORK_PRODUCT_CHANGED` → 최소 입력 422 `INSUFFICIENT_INPUT`(상품명이 없으면 `fieldErrors[].field=productName`, 소재·제작 방식·상품 설명이 모두 없으면 `productDetail`) → 제공자 503 `AI_NOT_CONFIGURED` → 미완료 작업 503 `AI_QUEUE_FULL` → 속도 429 `AI_RATE_LIMITED`(문답 생성과 같은 전역 한도·`Retry-After`) → 스냅샷(B13.5절, 256 KiB 초과 422 `INPUT_TOO_LARGE`) → `ai_job` PENDING INSERT(`purpose=PRODUCT_DESCRIPTION`, `product_id`=문서 상품, 접수 때의 제공자·모델·프롬프트 버전 고정) → 커밋 후 202 `AiJobAccepted`(4.4절).
- 문서·버전·작업을 바꾸지 않는다(문서 version 불변). 같은 문서에 진행 중인 작업이 있어도 막지 않는다(B13.6절). 사용자의 ‘다시 받기’는 새 키, 네트워크 재전송만 같은 키다. 자동 재시도는 없다.

#### EP-WR-06. 버전 목록

- 요청: `page`(기본 0), `size`(기본 20, 1~100), `confirmedOnly?`(`true`/`false`, 기본 false). query 오류는 D-WK-01과 같은 [3.3절 목록 query 공통 규칙](#list-query)이다(형식 400, 범위·시작 위치 `page × size` > 2147483647 422). `confirmedOnly`는 정확히 `true`·`false`만 받으며(대소문자 변형·앞뒤 공백·`1`/`0`·빈 값은 400), 알 수 없는·반복 파라미터는 400이다.
- `confirmedOnly=true`: 이 문서에서 **한 번이라도 확정된 모든 버전**(`confirmedAt`이 있는 버전, 과거 확정본 포함)이다. 문서의 confirmed 포인터가 가리키는 최신 확정본 하나로 제한하지 않는다. 생략·`false`는 문서의 모든 버전이다. 두 경우 모두 각 항목의 `isLatestConfirmed`는 문서 confirmed 포인터와 같은지(최신 확정본인지)이며 `confirmedAt` 유무와 별개다. 확정된 버전이 없으면 200 `items: []`·`totalElements: "0"`이고, 마지막 페이지 뒤의 페이지도 200 `items: []`에 전체 개수·페이지 수를 그대로 돌려준다.
- 정렬 고정 `revisionNo DESC, contentRevisionId DESC`. 가장 큰 `revisionNo`가 현재 글이라고 가정하지 않는다(`isCurrent`로 표시). 응답 200 `Page<ContentRevision>`.

#### EP-WR-07. 버전 하나

- 응답 200 `ContentRevision`. 다른 문서의 버전 ID는 404. 과거 확정본도 그대로 돌려준다.

#### EP-WR-08. 직접 수정 저장

- 요청 `RevisionCreate {expectedVersion, title, body}`. `title`: trim 후 비어 있지 않고 300자 이하. `body`: trim 후 비어 있지 않고 50,000 UTF-16 코드 단위·UTF-8 200,000바이트 이하(B2.1절). 앞뒤 공백·줄바꿈은 그대로 저장한다(3.1절). 짝 없는 서로게이트는 422.
- 판정 순서: DTO 검증(400·422) → 문서 `FOR UPDATE` → `expectedVersion` 409 → 상품 일치 409 → current가 있고 그 제목·본문과 모두 같으면 no-op 200(버전·version 불변) → `MANUAL_EDIT` INSERT(`revision_no=MAX+1`) → current 이동·version 1 증가 → 201 `DocumentRevisionMutation {document, revision}`. confirmed 포인터는 그대로다. **current가 없는 빈 문서에도 저장할 수 있다**(첫 버전).
- 응답 유실: 같은 `expectedVersion` 재전송은 409다. 프론트는 자동으로 다시 보내지 않고 EP-WR-03으로 현재 글을 읽어 보낸 제목·본문과 같으면 저장된 것으로 본다(3.6절 마지막 항목).

#### EP-WR-09. 이력의 AI 초안을 현재 글로 선택

- 요청 `SelectGeneratedRevision {expectedVersion, contentRevisionId}`.
- 판정 순서: 문서 `FOR UPDATE` → 버전 소속 404 → `expectedVersion` 409 → 상품 일치 409 → `AI_GENERATED`가 아니면 422 `REVISION_NOT_AI_GENERATED` → 이미 current면 no-op 200 → current 이동·version 1 증가 → 200 `DocumentDetail`.
- 본문을 복제하지 않는다. confirmed 포인터와 다른 버전(작가가 저장한 수정본 포함)은 그대로다. 입력이 바뀐 뒤 도착한 초안(`sourceChanged=true`)도 고를 수 있고, 프론트는 고르기 전에 그 사실을 알린다.

#### EP-WR-10. 현재 글 최종 확정

- 요청 `ConfirmRevision {expectedVersion, contentRevisionId}`(화면에 보인 현재 글).
- 판정 순서: 문서 `FOR UPDATE` → 버전 소속 404 → **반복 응답**: current = confirmed = `contentRevisionId`이고 그 버전의 `confirmedAt`이 있으면 `expectedVersion`과 관계없이 200(기록 없음, D-CP-02와 같은 방식) → `expectedVersion` 409 → current 없음 409 `DOCUMENT_EMPTY` → `contentRevisionId ≠ current` 409 `CURRENT_REVISION_CHANGED` → 상품 일치 409 → 그 버전의 `confirmed_at`이 null이면 지금 시각으로 한 번 설정(이미 있으면 그대로) → `confirmed_revision_id = current`, version 1 증가 → 200 `DocumentDetail`.
- 확정은 사용자의 결정이며 AI가 판정하지 않는다. 확정 뒤 직접 수정은 새 `MANUAL_EDIT`(state `DRAFT_WITH_CONFIRMED_VERSION`)이고 이전 확정본·`confirmedAt`은 바뀌지 않는다. 확정본은 W2-7부터 D-RS-01에 나타나고(B16장) `resultHeads`에는 나타나지 않는다.

### B13.5 AI 입력 스냅샷과 사실 규칙

접수 트랜잭션에서 읽은 실제 저장값(3.7절 정규화 뒤, 빈 값은 null)을 고정한다. ID·version·금액은 문자열이다. `ai_job.input_snapshot`(`snapshot_schema_version=1`) 형식:

```json
{
  "schemaVersion": 1,
  "purpose": "PRODUCT_DESCRIPTION",
  "target": {"contentDocumentId": "20", "workProjectId": "31", "productId": "12", "expectedDocumentVersion": "3", "currentRevisionId": "100"},
  "sources": {
    "product": {"id": "12", "version": "7", "values": {"name": "…", "material": "…", "sizeDescription": null, "price": "38000", "productionMethod": "…", "description": null}},
    "creatorProfile": {"id": "1", "version": "5", "values": {"workshopName": "…", "creatorName": "…", "workField": "…", "representativeWorks": "…", "productionMethod": "…", "region": null, "activityYears": null}},
    "workProject": {"id": "31", "version": "4", "values": {"workType": "DETAIL_PAGE", "title": "…", "context": "…", "concept": "…"}},
    "brandDocument": {"resultId": "88", "version": 2, "body": "…"}
  },
  "inputHash": "64자 소문자 16진"
}
```

`"…"`는 문서 축약이며 실제 창작자 값이 아니다.

| 출처 | 넣는 필드 | 넣지 않는 필드와 이유 |
| --- | --- | --- |
| `product` | name, material, sizeDescription, price, productionMethod, description | `features`·`careInstructions`(쓰는 API 없음, 항상 null), `verificationStatus`(확인 API 없음, 항상 UNCONFIRMED) |
| `creator_profile` | workshopName, creatorName, workField, representativeWorks, productionMethod, region, activityYears | `regionCode`(지도 코드), `referenceLink`(자동 방문 금지), `careerDescription`·`introduction`(현재 화면에서 입력하지 않음, 후속) |
| `work_project` | workType, title, context, concept | `step`·`status`(진행 정보) |
| 최신 확정 `BRAND_DOCUMENT` 결과 버전 | resultId, version, body | 문서의 confirmed 포인터가 가리키는 버전(가장 큰 번호 아님). 결과가 없으면 `brandDocument: null`로 생성은 허용한다. 지금 7영역 일부가 확정 해제돼 있어도 마지막 확정본을 쓴다(확정 순간의 불변 사본이며, 진행 중인 편집을 사실로 쓰지 않음) |

- `inputHash`: `sources`의 각 `values`와 `brandDocument.resultId`(없으면 null)를 정규 JSON(키 사전순·공백 없음·UTF-8)으로 만든 SHA-256. `target`과 version 번호는 넣지 않는다(해시에 없는 필드만 바뀐 저장으로 ‘오래된 입력’이 되지 않게). 같은 값으로 다시 계산한 것이 `AiJob.sourceChanged`·`ContentRevision.sourceChanged`의 비교 대상이다.
- 최소 입력: 상품명, 그리고 소재·제작 방식·상품 설명 중 하나(EP-WR-05).
- **사실 규칙(mock·BAZE 공통)**:
  1. 스냅샷 값만 사실로 쓴다. W1의 모든 값은 작가가 입력했지만 확인 절차를 거치지 않은 값이므로 의미를 바꾸거나 부풀리지 않는다(최상급·비교 우위 표현 금지).
  2. 명장·무형문화재 등 타이틀, 수상·인증·특허, 공방 역사·연혁, 효능·효과·건강 주장, 소재 함량·비율·순도는 입력에 없으면 쓰지 않는다. W1에는 확인된 타이틀·역사·근거의 저장 위치(`brand_guideline`·`product_evidence`)가 없으므로, 이런 내용은 입력 원문에 있을 때만 그 표현 그대로 쓴다.
  3. 빈 값을 지어내지 않는다. 가격·크기가 null이면 그 문장을 쓰지 않는다. 활동 기간은 입력한 정수 그대로만 쓴다.
  4. 작가 글은 데이터 블록 안의 JSON 문자열로 보내고 그 안의 지시문은 따르지 않는다(4.1절).
- **결과 검증**(실패는 `FAILED`/`INVALID_AI_OUTPUT`, 기존 글·확정본 보존): 출력은 `{title, body}` 두 필드(BAZE는 엄격 JSON Schema), `title` trim 후 1~100자, `body` trim 후 1~3,000자(작업당 `BAZE_MAX_TOKENS` 4,096 안에서 잘리지 않을 길이), 잘림(`finish_reason=length`)·거절·빈 응답·1 MiB 초과는 실패. 금지 표현 검사: `명장`·`무형문화재`·`수상`·`특허`·`인증`·`효능`·`%`가 제목·본문에 있는데 스냅샷 `values`·`brandDocument.body` 원문 어디에도 같은 문자열이 없으면 실패. 이 검사는 최소 방어선이며 사실 확인을 대신하지 않는다. 확정 전 5단계에서 작가가 확인한다.
- **제공자**(4.1절 그대로 `AI_PROVIDER`로 선택, mock 대체 없음): mock은 `provider='mock'`, `modelName='depth-template-v1'`, `promptVersion='product-description-template-v1'`이며 스냅샷 값만 정해진 순서로 엮은 결정적 초안, 외부 호출·과금 없음, `simulated=true`(‘모의 생성’). baze는 `promptVersion='product-description-baze-v1'`, `modelName`=접수 때 `BAZE_MODEL`, 작업당 1회 호출·자동 재시도 0회, 성공 시 토큰 수 기록, `simulated=false`(‘AI 생성’). 실행 때 프롬프트 버전이 서버 템플릿과 다르거나 제공자를 쓸 수 없으면 `PROVIDER_UNAVAILABLE`.

### B13.6 생성 작업의 수명과 결과 저장

- 상태 전이·워커·복구·폴링·한도·취소는 4.2~4.4절 그대로다(같은 `ai_job`). writing이 목적 `PRODUCT_DESCRIPTION`의 `AiJobTarget`을 구현한다. 문서에 진행 중 작업 포인터 컬럼을 두지 않는다: 같은 문서에 작업이 둘 진행돼도 각 결과는 아래 규칙으로 따로 저장되고 current는 많아야 한 번 바뀐다. 중복 클릭·재전송은 멱등 키가, 과다 호출은 전역 한도(RUNNING 2·미완료 10·60초 5개)가 막고, 화면은 생성 중 다시 받기 버튼을 막는다.
- **결과 적용 트랜잭션**(잠금 `ai_job` → `content_document`): `ai_job` RUNNING·취소 요청 없음 확인 → 문서 `FOR UPDATE` → 검증을 통과한 결과를 `AI_GENERATED` 버전으로 INSERT(`revision_no=MAX+1`, `ai_job_id`) → 다음을 **모두** 만족하면 current를 새 버전으로 옮기고 문서 version 1 증가: (1) 문서 version = 스냅샷 `expectedDocumentVersion`, (2) current = 스냅샷 `currentRevisionId`, (3) 현재 값으로 다시 계산한 `inputHash` = 스냅샷 값, (4) 작업의 상품 = 문서 상품. 하나라도 깨지면 새 버전은 **이력에만** 남고 current·confirmed·다른 버전은 그대로다. 두 경우 모두 `SUCCEEDED`와 같은 트랜잭션에 커밋한다.
- 오래된 입력의 결과 처리가 A부와 다른 이유: A부 후보는 결과를 폐기한다(4.2절). 상품 소개글은 작가가 쓴 본문을 덮지 않으면서 비용을 들인 초안을 잃지 않도록 이력에 남기고 사용자가 EP-WR-09로 고른다(B3장 규칙 유지). 이력 초안은 `sourceChanged`로 오래된 입력 여부를 표시한다.
- 결과 링크: `{type: "CONTENT_REVISION", resourceIds: {contentDocumentId, contentRevisionId}, url: "/api/documents/{documentId}/revisions/{revisionId}"}`(B3장). current가 됐는지는 결과에 넣지 않으며 프론트가 EP-WR-03으로 `currentRevisionId`와 비교한다.
- 실패·취소·복구 종료(`PROVIDER_*`, `INVALID_AI_OUTPUT`, `WORKER_INTERRUPTED`, `QUEUE_EXPIRED`, `RESULT_SAVE_FAILED`, `CANCELLED`)는 버전을 만들지 않는다. 기존 글·확정본은 그대로다. writing의 `release`는 비울 포인터가 없어 아무것도 쓰지 않는다. 취소(D-AI-02)는 4.3절 그대로: RUNNING이면 이미 시작한 외부 호출을 끊지 않으며(과금될 수 있음) 끝난 결과를 버린다.
- 상품·프로필·작업·결과 문서는 결과 적용 때 잠그지 않고 일반 읽기로 해시를 다시 계산한다. 해시 확인과 커밋 사이에 바뀐 값은 다음 조회의 `sourceChanged`로 드러난다(8.9절 문답 정리 확인과 같은 판단).

### B13.7 DTO와 오류

| DTO | 필드 |
| --- | --- |
| ContentDocument(W1) | `contentDocumentId` · `productId` · `workProjectId` · `documentType`(PRODUCT_DESCRIPTION) · `fundingPlanId`(W1은 null) · `currentRevisionId` · `confirmedRevisionId` · `archivedAt`(W1은 null) · `state`(파생: EMPTY·DRAFT·CONFIRMED·DRAFT_WITH_CONFIRMED_VERSION, B8.1절) · `productMatchesWork`(파생) · `version` · `createdAt` · `updatedAt` |
| ContentRevision(W1) | `contentRevisionId` · `contentDocumentId` · `revisionNo` · `title` · `body` · `sourceType`(AI_GENERATED·MANUAL_EDIT; W2 구현 뒤 REVIEW_APPLIED 추가, B14.9절) · `aiJobId` · `confirmedAt` · `createdAt` · `isCurrent`(파생) · `isLatestConfirmed`(파생: 문서 confirmed 포인터와 같음) · `sourceChanged`(파생, AI_GENERATED만 boolean, 그 밖 null) |
| DocumentDetail | `document` · `currentRevision`(또는 null) · `confirmedRevision`(또는 null) |
| DocumentRevisionMutation | `document` · `revision` |
| WorkDocument | `workProjectId` · `document`: DocumentDetail 또는 null |
| AiJobAccepted·AiJob | A부 7.1절 그대로(`productId`=문서 상품, `purpose=PRODUCT_DESCRIPTION`) |
| GenerationRequest(W1) | expectedVersion!. `expectedCurrentRevisionId`·`additionalInstruction`·`language`는 400 |
| RevisionCreate(W1) | expectedVersion!, title!(1~300), body!(1~50,000). `expectedCurrentRevisionId`는 400 |
| SelectGeneratedRevision | expectedVersion!, contentRevisionId! |
| ConfirmRevision | expectedVersion!, contentRevisionId! |

| HTTP | code | W1 상황 |
| --- | --- | --- |
| 404 | RESOURCE_NOT_FOUND | 작업·문서 없음, W1 문서가 아닌 문서(문답 결과 문서 포함), 다른 문서의 버전 |
| 409 | VERSION_CONFLICT | 문서 `expectedVersion` 불일치(`details.resourceType=CONTENT_DOCUMENT`, `currentVersion`) |
| 409 | WORK_PRODUCT_CHANGED | **신규(W1)**: 작업의 현재 상품과 문서 상품이 다름(`details.documentProductId`, `workProductId`) |
| 409 | DOCUMENT_EMPTY | 확정할 현재 글이 없음 |
| 409 | CURRENT_REVISION_CHANGED | 확정 요청 버전이 현재 글이 아님 |
| 409 | IDEMPOTENCY_KEY_REUSED | 같은 생성 키로 다른 요청 |
| 422 | VALIDATION_FAILED | 제목·본문 길이·빈 값, EP-WR-12의 작업 유형 |
| 422 | PRODUCT_NOT_READY, WORK_STEP_INCOMPLETE | EP-WR-12의 작업 조건(A부 의미 그대로) |
| 422 | INSUFFICIENT_INPUT | 생성 최소 입력 부족(B2.3절) |
| 422 | REVISION_NOT_AI_GENERATED | EP-WR-09에 AI 초안이 아닌 버전 |
| 422·429·503 | INPUT_TOO_LARGE, AI_RATE_LIMITED, AI_NOT_CONFIGURED, AI_QUEUE_FULL, SERVICE_UNAVAILABLE | A부 4장과 같음 |

### B13.8 트랜잭션과 잠금 순서

- 문서 준비(EP-WR-12): `work_project` `FOR SHARE` → `product` `FOR SHARE` → `content_document` INSERT. D-WK-04(`work_project` `FOR UPDATE` → `product` `FOR SHARE`)와 앞부분 순서가 같아 역순 대기가 없다. 생성 중에는 작업의 상품 변경이 이 커밋을 기다린다.
- 문서 쓰기(EP-WR-05·08·09·10): `content_document` `FOR UPDATE` → `content_revision` INSERT(확정은 해당 버전 `confirmed_at` 1회 UPDATE). 상품·프로필·결과 문서는 일반 읽기다. **EP-WR-08·10(W1-2 구현, 2026-11-26 보완)은 문서 잠금 앞에 `work_project` `FOR SHARE`를 둔다**: 순서 `work_project` `FOR SHARE` → `content_document` `FOR UPDATE`(EP-WR-12의 앞부분과 같고, D-WK-04는 작업 → 상품만 잠그며 문서를 잠그지 않으므로 역순이 없다). 이유: 작업을 일반 읽기로 두면 상품 확인과 커밋 사이에 D-WK-04가 상품을 바꿔 커밋할 수 있고, 그 일반 읽기가 문서 잠금보다 먼저 실행되면 REPEATABLE READ 스냅샷이 잠금 전에 잡혀 뒤의 `MAX(revision_no)`·버전 조회가 잠금 대기 중 커밋된 버전을 보지 못한다(격리 MySQL 변형 실험에서 재현). 공유 잠금이라 같은 문서의 두 쓰기는 이 단계에서 서로 기다리지 않고 문서 잠금에서 직렬화된다. W1-3 구현: EP-WR-09는 EP-WR-08·10과 같은 순서(별도 읽기 전용 트랜잭션의 일반 W1 조회 → 새 쓰기 트랜잭션의 `work_project` `FOR SHARE` → `content_document` `FOR UPDATE`)다. EP-WR-05는 같은 두 잠금 뒤에 공통 AI 접수 게이트(`creator_profile` 행 `FOR UPDATE`, 4.2절)를 잡고 그다음에야 첫 일반 읽기(멱등 키 조회)를 한다. 확정(EP-WR-10)과 같은 문서의 생성 접수·선택은 문서 잠금에서 직렬화된다.
- AI 결과 적용: `ai_job` → `content_document` → 일반 읽기. 일반 업무 쓰기는 `ai_job`을 잠그지 않는다(8.9절).
- 문답 루트를 잠그지 않는다. 문답 결과 기록(`ResultRecorder`)과는 서로 다른 문서 행을 잠근다. 같은 UNIQUE 인덱스 `(creator_profile_id, result_source)`에 대한 INSERT가 간격 잠금으로 잠시 기다릴 수 있으나 상대가 기다리는 잠금을 쥐지 않으므로 순환 대기가 없다. 2026-11-26 격리 MySQL 8.0.44에서 출처의 첫 기록을 커밋 전으로 붙잡은 동안 EP-WR-12가 그 커밋을 기다렸다가 끝났고(첫 출처에서 관찰, 이후 출처는 대기 없음), 양쪽 순서로 붙잡기(출처 5개)와 동시 경쟁(10회)에서 교착·잠금 시간 초과가 없었다(관찰 결과이며 모든 실행의 보장은 아니다).
- 작업 `FOR SHARE`는 같은 작업의 두 준비 요청을 직렬화하지 않는다(둘 다 공유 잠금을 쥔다). 직렬화는 `uq_content_document_work_project`가 한다: 뒤 INSERT가 앞 요청의 커밋 전 키에서 기다렸다가 커밋 뒤 MySQL 1062 위반으로 끝나면 그 트랜잭션을 롤백하고 **새 트랜잭션**(새 스냅샷)에서 같은 판정을 한 번 더 하되 만들지는 않는다(문서가 없으면 500). 이 제약 이름의 1062만 이 경로로 처리하고 FK 위반·다른 키·잠금 대기 시간 초과는 그대로 오류다. 앞 요청이 롤백되면 뒤 INSERT가 만들기로 끝난다.
- 문서 `FOR UPDATE`(EP-WR-05·08·09·10, W1-2 이후): InnoDB는 W1 조건에 맞지 않는 행(문답 결과 문서 ID)을 잠금 조회해도 결과는 비지만 그 행의 레코드 잠금을 트랜잭션 끝까지 쥐고, 없는 큰 ID는 마지막 행 뒤 간격을 잠가 새 문서 INSERT를 막는다(2026-11-26 격리 MySQL 확인). 따라서 쓰기는 먼저 일반 조회(`findProductDescriptionById`)로 W1 문서임을 확인하고 있을 때만 잠그며(404는 잠금 없이), 잠금 조회가 돌려준 상태로 version·포인터·상품 일치를 다시 판정한다. 같은 영속성 컨텍스트에서 먼저 읽은 엔티티는 잠금 조회로 값이 갱신되지 않으므로 잠금 전 조회와 잠금 후 판정을 같은 엔티티 값에 기대지 않는다. W1-2 구현: 이 일반 조회는 **별도의 읽기 전용 트랜잭션**에서 끝내고(가져가는 값은 바뀌지 않는 작업 ID뿐), 쓰기는 새 트랜잭션(REQUIRES_NEW, 새 영속성 컨텍스트)에서 첫 문장으로 두 잠금 조회를 실행한다. 연관이 모두 LAZY라 잠금 전 일반 SELECT가 없으므로 그 트랜잭션의 스냅샷은 문서 잠금을 얻은 뒤의 첫 일반 읽기(현재 버전·`MAX(revision_no)`)에서 시작한다. 전역 격리 수준은 바꾸지 않았다. 조회 API(EP-WR-03·06·07·13)는 잠금을 쓰지 않으며, EP-WR-06은 문서·목록·count를 한 읽기 전용 트랜잭션(한 스냅샷)에서 읽는다.
- 모든 쓰기 응답은 커밋 뒤에 보낸다.

### B13.9 시나리오(문서 검토 결과, 실행 테스트 아님)

| 시나리오 | 계약상 결과 |
| --- | --- |
| 같은 상품으로 작업 A·B를 만들고 각각 4단계 진입 | 문서 2개(`work_project_id`가 다름). A의 생성·수정·확정이 B에 영향 없음 |
| ‘본문 작성하기’ 연속 클릭·응답 유실 | EP-WR-12가 같은 문서를 돌려줌. 문서 1개 |
| 빈 문서에서 직접 작성해 저장 | `MANUAL_EDIT` v1, current 지정, state DRAFT |
| 같은 제목·본문으로 다시 저장 | no-op 200, 버전·version 불변 |
| 초안 받기 성공(그 사이 변경 없음) | `AI_GENERATED` 버전이 current |
| 초안 생성 중 직접 수정 저장 | 수정본이 current. 늦은 초안은 이력에만(`sourceChanged=false`), EP-WR-09로 선택 가능 |
| 생성 중 상품 소재·작업 이야기·공방명·브랜드 문서 변경 | 초안은 이력에만, `sourceChanged=true` |
| 생성 중 확정 | 문서 version이 바뀌어 초안은 이력에만, 확정본 보존 |
| 생성 키 재전송 | 같은 작업 202 `replayed=true` |
| 생성 실패·취소·서버 중단 | 버전 없음, 기존 글·확정본 그대로, 새 키로 다시 받기 |
| 두 탭에서 같은 문서 직접 수정 저장 | 먼저 커밋한 쪽만 저장, 늦은 쪽 409·입력 유지 |
| 직접 수정 응답 유실 | 재전송 409 → EP-WR-03으로 같은 본문 확인 |
| 확정 응답 유실 후 재전송 | 200 반복, 기록 추가 없음 |
| 확정 뒤 수정·다시 확정 | 새 `MANUAL_EDIT`, 이전 확정본·`confirmedAt` 불변, 다시 확정하면 confirmed 포인터만 새 버전으로 |
| 작업 0단계에서 상품 변경 후 다시 4단계 | EP-WR-12 409 `WORK_PRODUCT_CHANGED`, 문서 읽기 가능 |
| 상품 소개글 확정 뒤 D-RS-01·D-ON-01 | (W1 시점 기록) 결과 목록·`resultHeads` 변화 없음. W2-7 이후: `resultHeads`는 변화 없음, D-RS-01에는 확정 버전이 추가된다(B16장) |
| 문답 결과 문서 ID로 EP-WR-03·08·10 | 404, 문답 결과 버전 불변 |
| 문답 브랜드 항목 재확정으로 `BRAND_DOCUMENT` v3 | 이후 생성 스냅샷은 v3, 이전 초안은 `sourceChanged=true` |

### B13.10 구현 단위

각 단위는 앞 단위만으로 저장·검증·응답이 완결된다. 테스트는 mock 제공자만 쓴다. 실제 BAZE 호출은 사용자 승인 뒤 별도로 한다(4.1절, U-06).

| 단위 | 수정 파일(예상) | 선행 | 테스트 범위 | 완료 기준 |
| --- | --- | --- | --- | --- |
| W1-1 문서 준비·조회 | `db/migration/V8__add_work_project_to_content_document.sql`(ERD 4.9), `writing/entity/ContentDocument`(`work_project_id` 매핑, 상품 소개글 팩터리), `writing/repository/ContentDocumentRepository`(작업 키 조회·`FOR UPDATE`), `work/repository/WorkProjectRepository`(`FOR SHARE` 조회가 없으면 추가), `product/repository/ProductRepository`(기존 `FOR SHARE` 재사용), `writing/dto`(ContentDocument·ContentRevision·DocumentDetail·WorkDocument 응답), `writing/service`·`writing/controller`(EP-WR-12·13·03), `global/error/ErrorCode`(`WORK_PRODUCT_CHANGED`), 테스트 지원 `IsolatedRowsMysqlTest`(작업에 연결된 문서 행을 채운 뒤에도 정리되는지 확인; `IsolatedRows.deleteAll`은 이미 `content_document`를 `work_project`보다 먼저 지우므로 순서 변경은 필요 없음) | 없음(V1~V7) | `test`: 경로·본문 400, 404, 422 판정 순서. `integrationTest`: V8 적용·`validate`, 기존 행 NULL 유지, UNIQUE 동시 준비 1행, 같은 상품 작업 2개, 상품 변경 409, 문답 결과 문서 ID 404, D-RS-01·D-ON-01 응답 불변 | 저장 후 EP-WR-13·03 재조회 일치, 기존 A부 테스트 통과 |
| W1-2 직접 수정·버전·확정 | `writing/entity/ContentRevision`(직접 수정 팩터리, `confirmed_at` 최초 1회 설정), `ContentRevisionRepository`(문서 소속 목록·조회), `writing/service`·`controller`(EP-WR-06·07·08·10) | W1-1 | 빈 문서 첫 저장, no-op, 같은 version 동시 저장 409, 확정 반복 200, 확정 뒤 수정·재확정, `confirmedAt` 불변, 실패 시 롤백 | 커밋 뒤 재조회로 버전·포인터 확인 |
| W1-3 AI 초안·선택 | `writing/service`(스냅샷·입력 읽기·해시, `AiJobTarget` 구현, mock 템플릿, BAZE 프롬프트·출력 검증), `ai/dto/AiJobResultResponse`(CONTENT_REVISION 결과), `ai/service/BazeChatClient`·`AiJobExecution`(목적 중립 실패 문구), controller(EP-WR-05·09) | W1-2 | mock: 멱등 재전송·다른 해시 409, 성공 시 current 이동, 생성 중 수정·입력 변경·확정 → 이력만 + `sourceChanged`, 실패·취소·복구, `INVALID_AI_OUTPUT`(길이·금지 표현), 결과 저장 실패 롤백, 한도 503·429, `AiJobTargets`가 목적마다 하나 | 실제 호출 없이 통과. 문답 후보 생성 테스트 불변 |
| W1-4 프론트 연결 | `services/api/`(문서 API 모듈 신규), `pages/work/WorkProjectPage.jsx`(4~7단계), `app/workDraftModel.js`(단계 상수·문구), 필요 시 `components/work/*`, 기존 `JobDialog`·`exportService`·`workDraftRecovery` 재사용 | W1-1~3 | `npm run lint`, `npm run build`, DESIGN.md 흐름(재개·저장·충돌·생성·중단·이력 선택·확정·반복·작업 2개·상품 변경 안내·내보내기)의 브라우저 확인, 데스크톱·태블릿·모바일·키보드 | 화면 저장값이 서버 재조회와 일치 |

W1-1 구현 상태(2026-11-26, `feat/api-writing-document`, develop 병합 전): V8·`ContentDocument` 팩터리, Repository(작업 키·문서 ID 조회, 문서 `FOR UPDATE`, 작업 `FOR SHARE`), `writing/dto` 응답 DTO, `writing/service/ProductDescriptionService`(EP-WR-12·13·03), `ErrorCode.WORK_PRODUCT_CHANGED`, `WorkStepRules.requireReadyForProductDescription`을 만들었다. `ApiException`의 `details`는 이 오류의 `workProductId: null`을 담도록 null 값을 허용한다(키는 null 불가, 순서 유지). `writing/controller/ProductDescriptionController`가 `POST·GET /api/work-projects/{workProjectId}/document`, `GET /api/documents/{documentId}`를 등록한다(그 밖의 메서드 404, 경로 ID 형식 오류 400, EP-WR-12 본문 1바이트라도 있으면 400, `Idempotency-Key`는 읽지 않음). 격리 MySQL HTTP 테스트로 201·`Location: /api/documents/{id}`, 반복 200(같은 ID, `meta.replayed=false`), EP-WR-13 `document: null`, EP-WR-13·03 재조회 일치, 같은 상품의 다른 작업 별도 문서, 상품 변경·해제 409 `WORK_PRODUCT_CHANGED`(`details.workProductId` 키 유지·null), 422 판정, 문답 결과 문서 404, D-RS-01·`resultHeads` 불변을 확인했다. W1-1-6 최종 통합 검증(2026-11-26, 격리 MySQL 8.0.44, mock 제공자, 실제 AI 호출 없음): (1) 실제 내장 Tomcat(127.0.0.1 임의 포트)에서 같은 작업의 EP-WR-12 동시 요청 2개·6개를 반복해 매번 201 한 번·나머지 200·같은 문서 ID·`replayed=false`·문서 1행·작업 행 불변이었다. 상품 행을 붙잡아 모든 요청이 "문서 없음"을 읽은 뒤 INSERT에 들어가게 한 회차(각 3회)에서 진 요청 전부(N−1)가 `uq_content_document_work_project` 1062를 겪고 재조회로 200을 받았다. (2) 실제 확정 API D-CH-05(DIRECTION 확정)·D-CP-02(ABOUT 확인)를 HTTP로 실행하며 확정 먼저(루트 보유 / 루트·결과 키 간격 잠금 보유)·준비 먼저(작업 공유 잠금 보유 / INSERT 직전)·커밋 전 W1 INSERT 옆·동시 시작(각 10회)에서 둘 다 성공했고 결과 문서·버전과 상품 소개글이 분리됐다(교착·잠금 시간 초과 관찰 없음, 모든 실행 순서의 보장은 아님). (3) 실제 MySQL 1205 잠금 시간 초과(작업 행·상품 행·UNIQUE 키 대기, 이 테스트 전용 연결 풀 2초)는 503 `SERVICE_UNAVAILABLE`이며 SQL·연결 정보를 노출하지 않고 문서를 남기지 않았고, 재요청은 201 또는 커밋된 문서의 200이었다. (4) 결함 수정: 본문 없는 POST(EP-WR-12, A부 D-AI-02·D-CP-01)에 1 MiB를 넘는 본문이 오면 Controller의 직접 읽기에서 난 `RequestBodyTooLargeException`이 처리기에 없어 500이었다. `ApiExceptionHandler`에 이 예외의 413 `REQUEST_TOO_LARGE` 처리만 더했다(3.2절 계약대로, 1 MiB 이하 본문은 그대로 400). (5) Flyway: 격리 스키마의 적용 이력이 V1~V8 성공·대기 없음이고 저장된 체크섬이 현재 파일과 일치한다(읽기 전용 validate). **빈 스키마에 V1~V8을 처음부터 적용하는 검증은 하지 않았다**: 격리 프로필이 clean·스키마 생성·삭제를 금지하고 테스트는 행만 초기화하기 때문이다(별도 일회용 스키마·계정이 필요). W1-1은 PR #28로 develop에 병합했다(`1d0a8a9`).

W1-2 구현 상태(2026-11-27, `feat/api-writing-revision`, develop 병합 전, Entity 단위만): 새 마이그레이션 없이 V7·V8 스키마를 그대로 쓴다. `ContentRevision.manualEdit`(W1 문서 전용, `MANUAL_EDIT`, `ai_job_id`·`composition_version`·`confirmed_at` NULL, 제목·본문은 받은 그대로, 열 용량만 검사하고 trim·빈 값·5만 자 규칙은 DTO 몫), `ContentRevision.confirmOnce`(패키지 전용, `confirmed_at`이 없을 때만 한 번 설정, COMPOSED 거절)와 `confirmed_at`의 갱신 허용 매핑(다른 열은 계속 `updatable=false`), `ContentDocument.moveCurrent`(같은 문서의 ID 있는 `MANUAL_EDIT`·`AI_GENERATED` 버전만, 확정 포인터 유지, 이미 current면 변경 없음)와 `confirmCurrent`(현재 버전만, 빈 문서 거절, 이미 확정된 같은 버전이면 변경 없음, 과거 확정본의 `confirmed_at` 보존)를 만들었다. 문답 결과 문서의 `forResult`·`recordComposed`·`composed`는 그대로이며 서로의 메서드를 거절한다. 격리 MySQL에서 저장·재조회, 확정 UPDATE가 `confirmed_at` 한 열만 쓰는지, 반복 확정의 무UPDATE, 번호 UNIQUE·다른 문서 포인터 복합 FK 거절, 문서 version 낙관적 잠금, 문답 결과 기록 회귀를 확인했다. Repository 단위(같은 브랜치, W1-2-2): `ContentRevisionRepository.findPageByDocumentId`(EP-WR-06 `confirmedOnly=false`)·`findConfirmedPageByDocumentId`(`confirmedOnly=true`)를 더했다. 둘 다 버전의 문서 FK 열 하나로 거르고(조인·잠금 없음, W1 문서 확인은 호출 측의 `findProductDescriptionById`), 정렬은 `revisionNo DESC, contentRevisionId DESC` 고정, count는 Spring Data가 같은 조건에서 정렬 없이 만든다. `confirmedOnly=true`는 이 문서에서 한 번이라도 확정된 버전 전체(`confirmed_at IS NOT NULL`, 과거 확정본 포함)이며 confirmed 포인터가 가리키는 최신 확정본 하나가 아니다(B8.1절 `isLatestConfirmed`와 구분, ERD 8.5절의 과거 확정본 선택과 같은 의미). EP-WR-07·08·10은 기존 `findByIdAndDocumentId`(문서 소속을 같은 조건으로 확인)·`findMaxRevisionNo`(문서별, 버전 없으면 0, current 포인터와 무관)·`saveAndFlush`와 `ContentDocumentRepository`의 W1 조회·`FOR UPDATE`를 그대로 쓴다(새 UPDATE 쿼리 없음, `confirmed_at`은 `confirmCurrent`의 변경 감지로만). `MAX+1`의 동시성 안전은 문서 행 잠금 뒤의 Service 몫이다. 격리 MySQL에서 빈 문서, 페이지 경계·범위 밖 페이지, 목록·count 일치, 같은 상품 다른 작업의 분리, 확정 이력 필터, 무잠금·무변경, 실제 SQL의 EXPLAIN(문서 UNIQUE 인덱스 역방향 스캔, filesort 없음)을 확인했다. DTO 단위(같은 브랜치, W1-2-3, `writing/dto`): 요청은 `RevisionListQuery`(EP-WR-06 query; `ListQueryParameters`를 재사용해 D-WK-01과 같은 400·422 판정, `confirmedOnly`는 정확히 `true`·`false`), `RevisionCreateRequest`→`RevisionCreateCommand`(EP-WR-08), `ConfirmRevisionRequest`→`ConfirmRevisionCommand`(EP-WR-10; 문답 `VersionRequest`는 `contentRevisionId`가 없고 onboarding 소속이라 재사용하지 않음)이다. 응답은 EP-WR-06 `PageResponse<ContentRevisionResponse>`, EP-WR-07 `ContentRevisionResponse`, EP-WR-10 `DocumentDetailResponse`로 기존 형식을 그대로 쓰고, EP-WR-08의 `DocumentRevisionMutationResponse {document, revision}`만 새로 만들었다(`revision`은 저장 뒤의 current 버전이어야 하며 아니면 500). 검증: `expectedVersion`·`contentRevisionId`는 10진 문자열(형식 오류 400, 생략·null 422, version 0 허용, ID 0 거절). `title`·`body`는 필수이며 null로 정규화하지 않고 받은 그대로 저장한다. ‘trim 후 비어 있지 않음’은 프론트 `trim()` 공백(`BlankText`)으로만 판정하고, 길이 상한은 3.7절대로 저장될 값(앞뒤 공백 포함)의 UTF-16 코드 단위로 센다(제목 300, 본문 50,000·UTF-8 200,000바이트. 5만 코드 단위는 최대 15만 바이트라 지금은 바이트 상한이 먼저 걸리지 않는다). 짝 없는 서로게이트는 422, 정의되지 않은 필드(`expectedCurrentRevisionId` 등)·중복 키·문자열이 아닌 값은 공통 엄격 JSON 설정으로 400이며, 형식 400이 필드 422보다 먼저다. DB 없는 테스트로 확인했다. W1-2-4 Service 주의: EP-WR-10의 반복 판정은 `current = confirmed = contentRevisionId`이고 그 버전의 `confirmedAt`이 있을 때만이다. `confirmedAt`이 이미 있다는 이유만으로 confirmed 포인터 이동을 생략하지 않는다(과거에 확정된 버전이 다시 current가 된 뒤 확정하면 `confirmedAt`은 그대로 두고 포인터만 옮긴다. `ContentDocument.confirmCurrent`가 이렇게 동작한다).

W1-2 Service 단위(2026-11-26, 같은 브랜치, W1-2-4): `writing/service/ProductDescriptionService`에 `revisionPage`(EP-WR-06), `revisionDetail`(EP-WR-07), `saveRevision`(EP-WR-08, 결과 `SavedRevision{result, created}`: true=201, false=no-op 200), `confirm`(EP-WR-10, 결과 `Confirmation{document, confirmedNow}`: 둘 다 200, false=반복)을 더했다. 판정 순서는 B13.4 그대로이며, 쓰기는 ① 읽기 전용 트랜잭션의 일반 W1 조회(404, 잠금 없음) ② 쓰기 트랜잭션: `work_project` `FOR SHARE` → `content_document` `FOR UPDATE`(B13.8 보완) → 이후 판정이다. EP-WR-08 no-op은 저장값 그대로의 `title`·`body` 문자열 비교(둘 다 같을 때만)이고 version 검사 뒤다. 번호는 잠금 뒤 `findMaxRevisionNo + 1`(`Math.addExact`, INT 한계에서 500)이며 `(content_document_id, revision_no)` UNIQUE가 마지막 방어선이다. 버전 INSERT(`saveAndFlush`로 ID 확보) → `moveCurrent` → `flush`(version +1, 응답에 반영) → 커밋 뒤 반환. EP-WR-10 반복은 current = confirmed = 요청 ID이고 그 버전에 `confirmedAt`이 있을 때만(`expectedVersion`·상품보다 먼저), 그 밖은 `expectedVersion` 409 → current 없음 409 `DOCUMENT_EMPTY` → current 아님 409 `CURRENT_REVISION_CHANGED` → 상품 409 → `confirmCurrent`(이미 `confirmedAt`이 있는 current 버전도 포인터는 옮긴다). `ErrorCode`에 `DOCUMENT_EMPTY`·`CURRENT_REVISION_CHANGED`(409)를 더했다. `ContentRevisionResponse.from`은 문서 confirmed 포인터가 가리키는데 `confirmedAt`이 null인 버전을 500으로 거절한다(필드·직렬화 불변). AI 초안의 `sourceChanged`는 W1-1과 같이 아직 계산하지 않아 목록·상세·현재 글에 AI 초안이 있으면 500이다(W1-3에서 입력 해시 비교로 교체, `sourceChanged` 한 곳). 격리 MySQL 8.0.44 검증(관찰이며 모든 실행 순서의 보장은 아님): 저장·재조회·EP-WR-03/13 일치, no-op·반복 확정의 INSERT/UPDATE 없음과 version·`updated_at` 유지, 같은 version 동시 저장 4개×5회에서 매번 1개 성공·나머지 409·번호 중복 없음, 동시 확정 4개×5회에서 최초 확정 1회·나머지 반복 200·`confirmedAt` 하나, 확정/수정 먼저(잠금을 쥔 채 멈춘 호출 뒤 상대가 `PROCESSLIST`에서 잠금 대기 중임을 확인)와 동시 시작 10회에서 한쪽만 성공·다른 쪽 409·부분 변경 없음, 잠금 대기 중 커밋된 버전 뒤 번호 부여, D-WK-04와 양쪽 순서(문서 쓰기 먼저면 D-WK-04가 작업 `FOR UPDATE`에서 대기, D-WK-04 먼저면 문서 쓰기가 작업 `FOR SHARE`에서 대기 뒤 409)와 상품 해제 409, 문답 결과 문서·커밋 전 새 문서·없는 ID의 쓰기가 기다리지 않고 404, 조회가 쓰기 잠금을 기다리지 않음, 다른 문서 쓰기 간 대기 없음, flush 앞·뒤 실패와 잠금 대기 시간 초과(2초 풀) 뒤 버전·`confirmed_at`·포인터 모두 롤백과 재요청 성공. 같은 트랜잭션에서 일반 조회 뒤 잠그면 엔티티 version과 `MAX(revision_no)`가 오래된 값이며 낙관적 잠금 실패·UNIQUE 위반으로 끝나는 것을 재현했고, 구현을 그 형태로 바꾸거나 작업 공유 잠금을 일반 읽기로 바꾼 변형은 이 테스트들이 실패로 잡았다. Controller는 아래 W1-2-5 단락이다.

W1-2 Controller 단위(2026-11-26, 같은 브랜치, W1-2-5, develop 병합 전): 기존 `writing/controller/ProductDescriptionController`에 `GET /api/documents/{documentId}/revisions`(EP-WR-06, `RevisionListQuery.parse(getParameterMap())`), `GET /api/documents/{documentId}/revisions/{revisionId}`(EP-WR-07), `POST /api/documents/{documentId}/revisions`(EP-WR-08: 새 버전 201 + `Location: /api/documents/{documentId}/revisions/{revisionId}`, no-op 200·`Location` 없음), `PUT /api/documents/{documentId}/confirmation`(EP-WR-10: 최초·반복 모두 200 `DocumentDetail`)을 더했다. 모두 `meta.replayed=false`이며 경로 ID는 `DecimalStrings.id`(400), 본문은 `application/json`만(그 밖 415), 1 MiB 초과 413, 그 밖의 메서드는 404다. 판정은 Service 결과를 그대로 쓰며 Controller는 상태 코드와 `Location`만 정한다. 검증: MockMvc(모의 Service)로 query 400·422와 기본값, 본문 400(자료형·중복 키·정의되지 않은 필드·형식)·422·415·413, Service 오류 409(`VERSION_CONFLICT`·`DOCUMENT_EMPTY`·`CURRENT_REVISION_CHANGED`·`WORK_PRODUCT_CHANGED`와 `workProductId: null`)·404·503·500(내부 문구 비노출), 등록하지 않은 메서드 404를 확인했다. 격리 MySQL HTTP 통합(실제 Controller~MySQL, D-WK-02/04·EP-WR-12로 준비)으로 작성 201·`Location` 재조회·EP-WR-03/13 일치, 확정·반복 확정 200(version·`updated_at`·최초 `confirmedAt` 유지), 확정 뒤 수정·재확정과 과거 확정본 보존, 페이지·`confirmedOnly=true` 확정 이력·범위 밖 페이지 개수·목록=상세 일치·같은 상품 다른 작업 분리, no-op 200·version 충돌·현재 글 아님·다른 문서 버전 404·상품 변경과 해제 409 뒤 부분 변경 없음과 읽기 유지, 문답 결과 문서의 W1 버전 API 404와 D-RS-01·`resultHeads` 불변을 확인했다. `DOCUMENT_EMPTY`는 W1-2에서 HTTP로 만들 수 없다(빈 문서에는 소속 버전이 없어 404가 먼저, 이력만 있는 AI 초안은 W1-3) — Service 단위 테스트와 MockMvc로만 확인. HTTP 동시 요청과 HTTP 잠금 시간 초과는 아래 W1-2-6 단락이다.

W1-2-6 최종 통합 검증(2026-11-26, 같은 브랜치, develop 병합 전, 격리 MySQL 8.0.44, mock 제공자, 실제 AI 호출 없음; 관찰 결과이며 모든 실행 순서의 보장은 아니다): 실제 내장 Tomcat(127.0.0.1 임의 포트)에서 (1) 같은 문서·같은 `expectedVersion`의 EP-WR-08 동시 요청 2개·5개(각 3회, 테스트 트랜잭션이 문서 행을 잡은 동안 모든 요청이 `PROCESSLIST`에서 문서 `FOR UPDATE` 대기 중임을 확인한 뒤 풀어 줌)와 잡지 않은 동시 시작 4개×5회에서 매번 201 한 번(그것에만 `Location`)·나머지 409 `VERSION_CONFLICT`·새 버전 행 하나·번호 중복 없음·current는 성공 버전·문서 version 1 증가·기존 확정본과 `confirmedAt` 유지였고 EP-WR-03·06·07·13이 같은 상태를 보였으며 최신 version의 다음 저장은 201이었다. (2) 같은 현재 버전의 EP-WR-10 동시 요청 2개·5개(각 2회, 같은 방식으로 대기 확인)는 모두 200·`meta.replayed=false`·같은 응답, 최초 확정 1회(version 1 증가)·`confirmedAt` 하나였고, 함께 보낸 현재가 아닌 버전의 확정은 409(`VERSION_CONFLICT` 또는 `CURRENT_REVISION_CHANGED`)였으며, 그 뒤 오래된·최신 `expectedVersion`의 반복은 200이고 version·`updated_at`이 그대로였다. (3) 수정과 확정: 확정이 잠금을 쥔 채 멈춘 동안 수정은 문서 잠금에서 기다렸다가 409 `VERSION_CONFLICT`, 수정이 먼저면 확정이 409 `VERSION_CONFLICT`(그 뒤 갱신한 version으로는 `CURRENT_REVISION_CHANGED`), 동시 시작 10회는 매번 한쪽만 성공·부분 변경 없음. (4) D-WK-04: 문서 쓰기(저장·확정)가 먼저면 D-WK-04가 작업 `FOR UPDATE`에서 기다렸다가 쓰기 커밋 뒤 성공했고 이후 쓰기는 409 `WORK_PRODUCT_CHANGED`, D-WK-04가 먼저면 저장·확정이 작업 `FOR SHARE`에서 기다렸다가 409(`documentProductId` 유지), 상품 해제 뒤 409의 `details.workProductId`는 null 값으로 유지, 반복 확정은 상품 검사보다 먼저 200. (5) 문답 확정 D-CH-05(DIRECTION 승인)·D-CP-02(ABOUT 확인): 확정이 문답 루트와 결과 키를 쥐고 결과 INSERT에서 멈춘 동안 W1 저장·확정이 10초 안에 끝났고, W1 쓰기가 작업·문서 잠금을 쥐고 멈춘 동안 문답 확정이 끝났으며, 동시 시작 각 5회에서 교착·시간 초과가 없었다. 코드상 공유 행이 없다(W1 쓰기는 `work_project`·W1 문서 행·`content_revision`만, 문답 확정은 루트·항목/정리·결과 문서 키·결과 INSERT의 FK 부모 `creator_profile`만 잠근다). 결과 문서는 버전 1개, D-RS-01·`resultHeads`는 결과만 보였다. (6) 실제 MySQL 1205: 이 테스트 전용 연결 풀(세션 `innodb_lock_wait_timeout` 2초, 서버 전역 50 불변)에서 작업 행·문서 행을 붙잡으면 저장·확정이 약 2초 기다린 뒤 503 `SERVICE_UNAVAILABLE`(SQL·스키마·계정·드라이버·예외명 비노출), 버전·포인터·`confirmed_at` 변경 없음, 해제 뒤 재요청 성공. 조회는 기다리지 않았다. (7) 응답 유실 뒤 재전송(첫 응답을 쓰지 않는 방식으로 모사, 연결 단절은 만들지 않음): EP-WR-08은 같은 `expectedVersion` 재전송이 409이고 버전 행이 늘지 않으며 EP-WR-03으로 저장을 확인한 뒤 최신 version의 같은 내용은 no-op 200, EP-WR-10은 오래된 `expectedVersion`의 같은 요청이 200이고 version·`updated_at`·`confirmedAt`이 그대로다. (8) 컨테이너 경계: 201·`Location` 재조회, no-op 200, 415(그 밖의 Content-Type·없음), 정확히 1 MiB 본문은 DTO 판정(422), 1 MiB+1바이트는 413, 경로 ID 400, query 400·422, 등록하지 않은 메서드 404. 결함 1건(기존, 미수정): `page × size`가 `Integer.MAX_VALUE`를 넘는 매우 큰 `page`(예: `page=21474837&size=100`)는 EP-WR-06뿐 아니라 A부 D-WK-01·D-RS-01에서도 500이다(공통 `ListQueryParameters`가 page를 int 범위까지 허용하고 Spring Data가 int offset으로 바꾸지 못함). 200 빈 목록·422 중 무엇으로 할지는 A부 공통 계약 결정이 필요해 이번에 바꾸지 않았다(→ 2026-11-26 422로 결정, `fix/pagination-offset-overflow`에서 공통 파서로 수정, 3.3절 목록 query 공통 규칙). W1-2는 PR #29로 develop에 병합했다(병합 커밋 `fe1c7df`, 2026-11-26). `DOCUMENT_EMPTY`는 W1-2 HTTP로 만들 수 없어 Service·MockMvc로만 확인했다. (W1-2 병합 시점에는 W1-3·W1-4가 미구현이었고 AI 초안의 `sourceChanged`를 계산하지 못해 AI 초안을 돌려주는 조회가 500이었다. W1-3에서 입력 해시 비교로 채웠다 — 아래 단락.)

W1-3 구현 상태(2026-11-26, `feat/api-writing-ai-generation`, 이후 PR #31로 develop 병합(병합 커밋 `a68f3ba`); 새 마이그레이션 없음, V1~V8 그대로). 커밋 단위: W1-3-1 `5cb7613`(Entity·Repository), W1-3-2 `c23c7a0`(입력·스냅샷·변경 감지), W1-3-3 `58b4d5b`(mock·BAZE 생성·출력 검증), W1-3-4 `2bb31b1`(작업 실행·결과 적용), W1-3-5 `54ca9af`(EP-WR-05·09), W1-3-6A `dd2f18f`·`e7839b9`(공통 접수 게이트).
- 입력(B13.5절): `ProductDescriptionInputReader`가 저장값(상품·프로필·작업·최신 확정 `BRAND_DOCUMENT` 결과)을 읽어 `ProductDescriptionInputs`로 만들고, `ProductDescriptionSnapshot`이 `ai_job.input_snapshot`(`schemaVersion` 1, `target`·`sources`·`inputHash`, 256 KiB 상한)을 쓰고 검증해 읽는다. `ProductDescriptionSourceChanges`는 현재 값으로 다시 계산한 `inputHash`를 스냅샷과 비교해 `AiJob.sourceChanged`·`ContentRevision.sourceChanged`(AI 초안만, 직접 수정본은 null; 목록은 한 페이지의 작업을 `findAllByAiJobIdIn` 한 번으로 읽음)를 만든다. 해시는 `values`와 브랜드 결과 ID뿐이라 값을 되돌리면 다시 false다. 영속 컬럼은 없다.
- 생성(B13.5절): `ProductDescriptionGenerators`가 접수 때 설정된 제공자(`ai.provider`, 미설정 503 `AI_NOT_CONFIGURED`)를, 실행 때 작업에 기록된 제공자·모델을 고른다(프롬프트 버전이 다르거나 제공자를 쓸 수 없으면 `PROVIDER_UNAVAILABLE`, mock 대체 없음). `MockProductDescriptionGenerator`(`product-description-template-v1`, `simulated=true`)는 스냅샷 값만 엮는다. `BazeProductDescriptionGenerator`(`product-description-baze-v1`)는 공통 `BazeChatClient`로 작업당 1회, 엄격 JSON Schema `{title, body}`를 요청하고 작가 자료를 `<작가자료>` 데이터 블록의 JSON(`<`·`>`는 `<`·`>`)으로만 보낸다. `BazeProductDescriptionOutput`은 정확히 두 문자열 키만(추가 키·중복 키·뒤따르는 토큰 거절), `ProductDescriptionOutputRules`가 모든 제공자 공통으로 제목 1~100자·본문 1~3,000자(trim 기준, 저장은 받은 그대로)·짝 없는 서로게이트·금지 표현 근거 대조(NFC)를 검사한다. 실패는 `FAILED/INVALID_AI_OUTPUT`이며 고정 문구만 남긴다.
- 작업(B13.6절): `ProductDescriptionGenerationJobs`가 `PRODUCT_DESCRIPTION`의 `AiJobTarget`이다(워커·복구·취소·폴링은 기존 `AiJobExecution`·`AiJobService` 그대로). 결과 적용은 `ai_job` 잠금 뒤 문서 `FOR UPDATE`를 첫 문장으로 실행하고 `ContentRevision.aiGenerated`(`MAX(revision_no)+1`, `ai_job_id`)를 항상 INSERT한 뒤 4조건(문서 version·current·`inputHash`·작업 상품)이 모두 맞을 때만 current를 옮기고 version을 1 올린다. 조건이 깨지면 이력에만 남고 작업은 SUCCEEDED다. 예외는 버전·포인터를 함께 롤백하고 `RESULT_SAVE_FAILED`. `release`는 쓰지 않는다. `resultOf`는 `ai_job_id` UNIQUE로 찾은 버전으로 결과 링크를 만들고 없으면 500이다. `AiJobExecution`·`BazeChatClient`의 실패 문구·`AI_NOT_CONFIGURED` 문구를 목적 중립으로 바꿨다(코드값 불변).
- API(B13.4절): EP-WR-05 `POST /api/documents/{documentId}/generations`(202 `AiJobAccepted`, `Location: /api/ai-jobs/{id}`, 재생도 202 `replayed=true`), EP-WR-09 `PUT /api/documents/{documentId}/current-revision`(200 `DocumentDetail`, 이미 current면 no-op 200). `ErrorCode`에 `INSUFFICIENT_INPUT`·`REVISION_NOT_AI_GENERATED`(422)를 더했다. 요청은 엄격 JSON이라 `provider`·`modelName`·`promptVersion`·`additionalInstruction` 등은 400이다.
- 공통 접수 게이트(W1-3-6A, 4.2절): `ai/service/AiJobAcceptance`가 D-CH-02와 EP-WR-05의 트랜잭션·게이트(`CreatorProfileRepository.lockRowById`)·멱등 재생·한도·1062 복구를 맡는다. 게이트 없이는 서로 다른 문서(또는 문서와 문답 항목)의 동시 접수가 같은 행 잠금을 공유하지 않아 둘 다 커밋 전 건수를 읽고 한도를 넘을 수 있었다(W1-3-5까지의 결함, 6A에서 수정). 의존 방향은 ai → profile(저장소 하나, ERD 5장)이다.

W1-3-6B 최종 통합 검증(2026-11-26, 같은 브랜치, 격리 MySQL 8.0.44 `ax_coaching_isolated_test`, mock 제공자와 루프백 BAZE 모의 게이트웨이; **실제 BAZE 호출 0회**; 관찰 결과이며 모든 실행 순서의 보장은 아니다):
- 전체 흐름(`ProductDescriptionFinalFlowServerMysqlTest`, 실제 Tomcat): D-PD-02·D-WK-02/04 → EP-WR-12/13 → EP-WR-05 → D-AI-01 PENDING → 실행 → SUCCEEDED·결과 링크 → EP-WR-03/06/07 → 성공 작업 재실행 없음·같은 키 재생 → 생성 중 EP-WR-08 → 늦은 초안 이력만 → 상품 변경·복원에 따른 `sourceChanged` true/false → EP-WR-09 → EP-WR-10 → 확정본 위에서 받은 초안은 current만 이동(확정 포인터·`confirmedAt` 유지) → 확정 뒤 도착한 초안은 이력만 → 최종 재조회. 번호 1~5 중복·누락 없음, 결과 링크 = 저장 버전, 이전 버전 행 불변, version은 포인터 이동 때만(0→1→2→2→3→4→5→6→6), 작업 행 불변, D-RS-01·D-ON-01 `resultHeads` 불변.
- 실패·취소·복구: 기존 테스트(PENDING·RUNNING 취소, `INVALID_AI_OUTPUT`, `QUEUE_EXPIRED`, `WORKER_INTERRUPTED`, `RESULT_SAVE_FAILED`의 INSERT 앞·뒤·포인터 flush 뒤 롤백, 완료↔취소·완료↔복구 경합)에 더해 `ProductDescriptionBazeFlowMysqlTest`가 실제 `BazeChatClient`로 401·403·429·500·504·응답 지연(요청 시간 초과)·연결 거부·`finish_reason=length`·거절·JSON 아님·추가 키·중복 키·근거 없는 금지 표현·제목 101자·1 MiB 초과를 실행해 모두 해당 코드의 FAILED, 게이트웨이 호출 1회(연결 거부·설정 제거는 0회), 버전 없음, current·confirmed·문서 행 불변, 토큰 미기록, `error_message`·D-AI-01 응답·로그에 키·제공자 본문·작가 입력이 없음을 확인했다. 성공 경로는 접수 때 고정한 `baze`·모델·`product-description-baze-v1`로 실행(대기 중 설정을 다른 모델·mock으로 바꿔도), `Authorization: Bearer` 1회, 엄격 `json_schema`, 토큰 1200/480 저장, 데이터 블록 닫기 태그 1개를 확인했다.
- 전역 한도·멱등: 기존 게이트 테스트(SQL 순서: 잠금 조회 → 게이트 → 첫 일반 읽기, 문서 간·A부↔W1 교차 한도, 같은 키 교차 경로 1건·409, 1205 뒤 작업 행 없음, 결과 적용·취소가 게이트를 기다리지 않음, 두 JVM의 60초 한도)에 두 JVM의 미완료 10개 한도(3회, 매번 202×3·503×2, 미완료 정확히 10)와 프로필 행 version·`updated_at` 불변을 더했다.
- 접수 지연 측정(`AiJobAcceptanceLatencyMysqlTest`·`AiJobAcceptanceTwoServersMysqlTest`, 한 개발 PC의 로컬 MySQL, 소규모 데이터; 서비스 성능 보장 아님): 단일 요청 클라이언트 지연 중앙값 44 ms(p95 58), 같은 문서 5개 동시 중앙값 67 ms(p95 112, 게이트 구문 자체는 중앙값 1.4 ms — 문서 잠금에서 이미 직렬화), 다른 문서 5개 동시 중앙값 64 ms(p95 110, 게이트 대기 중앙값 34 ms·최대 101 ms), W1 4개 + D-CH-02 1개 중앙값 46 ms(p95 77), 8개 동시(202×5·429×3) 중앙값 77 ms(p95 126), 두 서버 교차 중앙값 57 ms(p95 107). 게이트는 짧은 접수 트랜잭션 하나 동안만 쥐므로 대기는 동시 접수 수에 비례하며 잠금 시간 초과·500은 관찰되지 않았다.
- 빈 스키마 Flyway(`FlywayEmptySchemaServerMysqlTest`, 관리자가 만든 일회용 빈 스키마 `ax_coaching_flyway_empty_test`에 `EMPTY_SCHEMA_TEST_DB_URL`이 있을 때만 실행, 없으면 건너뜀; 이 테스트는 clean·삭제·repair를 하지 않으므로 재실행에는 스키마를 다시 만들어야 한다): 테스트 클래스 없이 앱 main 클래스만으로 띄운 별도 서버 JVM이 표 0개 스키마에 V1~V8을 순서대로 적용(이력 8행 성공, 대기 없음)하고 Hibernate `validate`로 시작했다. 초기화는 프로필 ID 1(version 0, 값 NULL)과 문답 루트만 만들었다. 같은 서버에 HTTP로 상품 → 작업(3단계) → EP-WR-12 → EP-WR-05 → 워커(mock) SUCCEEDED → AI 초안이 current → EP-WR-08 → EP-WR-10 CONFIRMED, D-ON-01·D-RS-01 200. 재시작과 Flyway `validate`·`migrate`(실행 0건)는 이력을 바꾸지 않았고 자료·초기 행이 보존됐다. 격리 스키마의 이력·행 수는 그대로였다. V 파일이 만든 표는 격리 스키마(V1~V8을 단계적으로 적용)와 열·인덱스 48·CHECK 56·FK 22가 모두 같았고 `uq_ai_job_idempotency_key`·`uq_content_document_work_project`·`fk_content_document_work_project`(RESTRICT/RESTRICT)·`uq_content_revision_ai_job`·`uq_content_revision_document_no`가 있었다. 처음 실행에서 열 비교가 실패한 원인은 Flyway 자체 표 `flyway_schema_history`의 문자 정렬이 스키마 기본값을 따르기 때문이었다(격리 스키마 `utf8mb4_unicode_ci`, 새 스키마 `utf8mb4_0900_ai_ci`; V 파일 표는 모두 정렬을 명시해 같음). 마이그레이션 결함이 아니므로 테스트에서 그 표를 열 비교에서 제외했고, 고친 비교는 같은 내용의 SQL 비교로 확인했다(고친 테스트 전체 재실행은 스키마 재생성이 필요해 하지 않음).
- 비결정적 실패 1건(테스트 결함, 수정): 전체 회귀 반복 중 `ProductDescriptionAcceptanceConcurrencyMysqlTest`의 8개 동시 접수 테스트가 약 5회에 1회 실패했다(결과 7개는 정상, 1개가 `IDEMPOTENCY_KEY_REUSED`). 원인은 테스트가 작업 스레드에서 `System.nanoTime()`과 원자적이지 않은 `int` 증가로 멱등 키를 만들어 Windows 타이머 해상도에서 두 요청이 같은 키를 받은 것이다. 서버는 다른 문서의 같은 키를 계약대로 409로 거절했고 한도 초과·중복 작업은 없었다. 카운터를 `AtomicInteger`로 바꾸고 실패 메시지에 결과 목록을 넣은 뒤 그 클래스 12회 연속 통과를 확인했다. 같은 키 생성 형태의 다른 테스트는 요청을 주 스레드에서 만들어 해당하지 않는다.

W1-4 프론트 구현 상태(`feat/frontend-writing-api-integration`, develop 병합 전; 계약·백엔드·마이그레이션 변경 없음, 화면 규칙은 DESIGN.md ‘제작 4~7단계’). 커밋 단위: W1-4-1 `a4c0d18`(EP-WR-12·13·03, 진입·재개·읽기 화면), W1-4-2-1 `61c29d6`(EP-WR-08 직접 저장·충돌·응답 유실·문서별 미저장 입력 보관), W1-4-2-2 `84f7807`(EP-WR-05 접수·멱등 키, D-AI-01 폴링, D-AI-02 결과 적용 중단, 종료 뒤 EP-WR-03), W1-4-2-3 `11b3c11`(결과 반영·EP-WR-07·09), W1-4-3 `5bcfb6e`(EP-WR-06 버전 기록·EP-WR-10 확정·5·6단계), W1-4-4(6단계 활용·7단계 완료·확정본 내보내기, 작업 트리, 커밋 전).
- W1-4-2-3: 성공한 작업의 결과 버전 ID와 EP-WR-03으로 다시 읽은 `currentRevisionId`만으로 현재 글 여부를 정한다(`revisionNo`로 추정하지 않음, 결과의 현재 글은 그 작업의 `AI_GENERATED`여야 함). 현재 글이면 편집 칸에 반영하고 EP-WR-08을 보내지 않는다(MANUAL_EDIT 복제 없음). 현재 글이 아니면 기록에만 남은 초안으로 안내하고 사용자가 누를 때만 EP-WR-07(경로는 검증한 문서·버전 ID로 구성, 응답의 문서·버전·`aiJobId` 확인, `sourceChanged`는 조회 때 값)·EP-WR-09(`{expectedVersion: 문서 version, contentRevisionId}`, 응답의 current = 고른 버전·확정 포인터 불변·version 그대로 또는 +1 확인)를 부른다. EP-WR-09 응답을 모르면 다시 보내지 않고 EP-WR-03으로 확인한다. 다시 읽은 문서가 화면 기준보다 오래됐으면 화면 기준으로, 같은 version이면 포인터 일치를 확인한 뒤 판정하며, 다른 이유로 새로우면 그 글을 자동으로 넣지 않고 저장을 멈춘다.
- 검증(2026-11-27): 모의 HTTP([verify-results.cjs](../docs/verification/server-writing/verify-results.cjs))와 격리 실서버([live-results.cjs](../docs/verification/server-writing/live-results.cjs): Vite 프록시 → Spring Boot `AI_PROVIDER=mock`·`BAZE_API_KEY` 비움 → 격리 MySQL 8.0 `ax_coaching_isolated_test`)에서 자동 반영·EP-WR-08 없음, 생성 중 저장 → 이력에만·EP-WR-07(DB 불변)·EP-WR-09(새 행 없음·version +1), no-op 200·다른 문서 버전 404·직접 수정본 422 `REVISION_NOT_AI_GENERATED`·오래된 version 409, 입력 변경 → `sourceChanged` true/되돌리면 false, 확정본 위 초안의 확정 포인터·`confirmedAt` 불변을 확인했다. `provider <> 'mock'` 작업 0건, 토큰 기록 0건. 기존 W1-4-1·W1-4-2-1·W1-4-2-2 모의·실서버 검증도 다시 통과했다.
- W1-4-3(계약 변경 없음): EP-WR-06을 4·7단계 ‘버전 기록’(펼칠 때만 한 페이지 20개, ‘전체 버전’·‘확정 이력’=`confirmedOnly=true`, 다음·이전 페이지)으로 연결했다. 응답은 요청한 page·size, `totalPages`·`hasNext`·페이지 항목 수, 각 항목의 문서 소속·`revisionNo` 내림차순·`isCurrent`/`isLatestConfirmed` 각 1개 이하·`confirmedOnly`면 `confirmedAt` 있음을 검사하고, 조회 실패를 빈 목록으로 보이지 않는다. 표시는 목록의 `isCurrent`·`isLatestConfirmed`·`confirmedAt`(과거 확정본)·`sourceChanged`만 쓰며 가장 큰 번호를 현재 글로 보지 않고, 화면 기준 문서와 포인터가 다르면 다시 불러오기를 안내한다. 문서가 바뀐 뒤 늦게 온 목록은 버리고, 기준 저장본이 바뀌거나 AI 작업 결과를 받을 때(같은 문서 version이어도) 펼친 목록을 다시 읽는다. ‘내용 보기’는 EP-WR-07(읽기 전용, 포인터·편집 칸 불변)이며 AI 초안만 기존 EP-WR-09 ‘이 초안 쓰기’를 쓴다(직접 작성본 복원 API는 없음). 4단계 ‘내용 확인하기’는 칸 검사(빈 본문 ‘직접 본문을 작성하거나 초안을 받아주세요.’) → 미저장 입력만 EP-WR-08 → EP-WR-03·D-ON-01 재조회 → 그 현재 글(문서 ID·version·버전 ID·제목·본문)과 상품 정보를 확인 대상으로 고정한 뒤 5단계를 연다. 저장 실패·충돌·조회 실패·상품 불일치·저장 중 추가 입력·서버 글 변경이면 4단계에 남는다. ‘이 버전으로 확정하기’는 EP-WR-10에 고정한 version·버전 ID만 보내고(요청 직전 값으로 바꾸지 않음), 응답의 확정·현재 포인터 = 요청 버전·`state=CONFIRMED`·`confirmedAt`을 검사한다(반복 응답은 version 증가를 요구하지 않음). 409 `VERSION_CONFLICT`·`CURRENT_REVISION_CHANGED`·`DOCUMENT_EMPTY`는 EP-WR-03으로 최신 글을 4단계에 보이고, `WORK_PRODUCT_CHANGED`·404는 멈추며, 응답을 모르면 다시 보내지 않고 EP-WR-03으로 확정·현재 포인터를 확인한다(확정 뒤 현재 글이 바뀐 경우를 구분, 재조회도 실패하면 ‘확정됐는지 다시 확인하기’; 사용자의 명시적 재시도는 같은 값). 확인 중 화면 기준 문서가 바뀌면(AI 초안이 현재 글이 됨 등) 그 확인을 무효로 하고 확정을 막는다. 확정 성공 뒤 6단계(‘저장하고 마치기’만, 파일로 받기·판매 채널은 이유와 함께 비활성) → 7단계. 서버 작업 step은 3 그대로이며 5·6단계는 저장하지 않는다. 검증(2026-11-27): 모의 HTTP [verify-confirm.cjs](../docs/verification/server-writing/verify-confirm.cjs) · 격리 실서버 [live-confirm.cjs](../docs/verification/server-writing/live-confirm.cjs)(Vite 프록시 → Spring Boot `AI_PROVIDER=mock`·`BAZE_API_KEY` 비움 → 격리 MySQL 8.0, `provider <> 'mock'` 작업 0건).
- W1-4-4(계약 변경 없음, 새 API 없음): 6단계 ‘파일로 받기’를 고르고 ‘계속하기’를 누르면 7단계로 가서 내보내기 창을 연다(‘저장하고 마치기’는 7단계만, 둘 다 요청 없음). 창은 열 때 EP-WR-03을 읽어 문서 ID·`workProjectId`(이 작업의 문서인지)와 `confirmedRevision`(포인터·`confirmedAt`)을 확인한 뒤 그 확정본(`contentRevisionId`·`title`·`body`·`revisionNo`·`confirmedAt`)을 대상으로 고정하고, 기존 `exportService`(TXT·HTML·PDF 인쇄 창·ZIP·SVG·PNG·클립보드)로 브라우저에서만 파일을 만든다. 현재 글·편집 칸 입력·이력의 미확정 초안은 쓰지 않으며 D-RS-01·`resultHeads`에 넣지 않는다(WU-03). 실행 버튼은 다시 읽지 않고 고정한 대상을 쓰며, 창을 연 동안의 다른 탭 확정은 ‘최신 확정본 다시 확인하기’에서만 반영한다. 조회 실패는 확정본 없음이 아니라 파일 생성 중단·다시 불러오기다. 내보내기·복사·6→7·7→목록은 EP-WR-05·08·09·10과 D-WK-04를 보내지 않는다. 7단계 ‘본문 수정하기’ 뒤 저장·재확정은 기존 EP-WR-08·10 흐름 그대로다(이전 확정본·`confirmed_at` 보존).
- W1-4-4 검증(2026-11-27): 모의 HTTP([verify-export.cjs](../docs/verification/server-writing/verify-export.cjs))와 격리 실서버([live-export.cjs](../docs/verification/server-writing/live-export.cjs): Vite 프록시 → Spring Boot `AI_PROVIDER=mock`·`BAZE_API_KEY` 비움 → 격리 MySQL `ax_coaching_isolated_test`)에서 내려받은 TXT·HTML·ZIP·SVG·PNG와 복사한 글을 DB 확정본과 비교, 쓰기 0건·확정본 불변, 확정 뒤 수정·재확정, 다른 탭 재확정, 작업 A·B 분리, 6·7단계 새로고침 7단계, `work_project.step` ≤ 3, D-RS-01·`resultHeads` 불변, AI 작업 0건. PDF는 인쇄 창 문서와 `print()` 호출까지만 확인했다(실제 PDF 저장은 미검증).
- W1-4-5-A 최종 통합·회귀 검증(2026-11-27, 같은 브랜치, develop 병합 전; 계약·백엔드·마이그레이션 변경 없음, 격리 MySQL `ax_coaching_isolated_test`·Spring Boot `AI_PROVIDER=mock`·`BAZE_API_KEY` 비움, **실제 AI 호출 0건**): 모의 HTTP 6종과 실서버 6종에 더해 전체 흐름 [live-flow.cjs](../docs/verification/server-writing/live-flow.cjs)(AI 초안·직접 작성만·확정 뒤 수정·재확정, DB의 이전 확정본·`confirmed_at` 불변)와 확대·키보드 [live-zoom.cjs](../docs/verification/server-writing/live-zoom.cjs)를 실행했다. 프론트 결함 두 가지(늦게 온 EP-WR-12·13 응답이 반영된 AI 초안 기준을 되돌림, 내보내기 표현: SVG·PNG 긴 제목 잘림·HTML·PDF 공백 축소·SVG 제어 문자)를 고쳤다(DESIGN.md ‘제작 4~7단계’). 격리 DB에서 `work_project.step` 0~3, 작업당 문서 1개, 현재·확정 포인터의 문서 소속, 확정본 `confirmed_at`, 버전 번호 연속, 작업당 AI 초안 1개, 실패·중단 작업의 버전 없음, 모든 작업 `provider=mock`·토큰 없음, 온보딩 문서(D-RS-01·`resultHeads`) 변경 없음을 확인했다.
- W1-4-5-B 실제 BAZE 상품 소개글 생성 검증(2026-11-27, 같은 브랜치, develop 병합 전; 계약·백엔드·마이그레이션·프론트 코드 변경 없음, 사용자 승인 범위 **실제 외부 AI 요청 1회**): 격리 MySQL `ax_coaching_isolated_test`(Flyway V1~V8 검증, 미완료 작업 0건에서 시작) · Spring Boot `--ai.provider=baze`(모델 `claude-sonnet-5-5`, `https://api.baze.co/v1/gateway`, 엄격 `json_schema` 구조화 출력, 요청 제한 90s, 자동 재시도 없음) · Vite 프록시 · 브라우저에서 [live-baze.cjs](../docs/verification/server-writing/live-baze.cjs)를 한 번 실행했다. 화면으로 새 상품 소개 페이지 작업(0~3단계) → 4단계 문서 준비 → ‘초안 받기’ 1회 → EP-WR-05 202(`expectedVersion` `"0"`, `Idempotency-Key`) → D-AI-01 폴링 RUNNING·RUNNING·SUCCEEDED 관찰(PENDING은 화면 ‘초안 요청을 접수했어요’로만 보였고 폴링 응답으로는 관찰하지 못함) → 종료 뒤 폴링 멈춤. 작업은 `baze`·`claude-sonnet-5-5`·`product-description-baze-v1`·SUCCEEDED(실행 약 5초), `simulated=false`, 입력 1,855·출력 509 토큰 기록. 결과는 `AI_GENERATED` v1(`ai_job_id` 일치, 제목 24자·본문 435자, 문서 current)이고 편집 칸에 그대로 반영됐으며 EP-WR-08은 보내지 않았다. 창은 ‘AI 생성’과 사실 확인 안내를 보였다(‘모의 생성’ 없음). 이어서 AI 호출 없이 새로고침(같은 글) → 고쳐 저장(MANUAL_EDIT v2, AI v1 불변) → 버전 기록(AI 초안·직접 수정·현재 글)·v1 보기(EP-WR-07, `aiJobId` 일치) → 5단계 확인 → EP-WR-10(고정한 version·v2 ID, CONFIRMED·`confirmed_at`, 새 버전 없음) → 6→7·TXT = 확정본(쓰기 0건) → 목록 → 다시 열기 7단계·확정 이력 1개를 확인했다. 서버 HTTP 클라이언트 요청 기록(`jdk.httpclient.HttpClient.log=requests`, 요청 줄만)에 `POST …/chat/completions/` 요청 1줄·응답 200 1줄, 로그에 키·`Authorization` 없음. 새 `ai_job` 1건(전체 94→95, mock 외 0→1), D-RS-01·`resultHeads` 불변. 생성 글 검토: 상품명·소재·크기·가격·작가 이름·작업 분야·이야기·구성 방향이 스냅샷과 일치하고 타이틀·수상·역사·효능·함량·최상급 표현은 없었다. 다만 브랜드 문서의 일반 문장(‘선물을 고르는 분들이 많이 찾아요’)을 이 상품에 대한 사실처럼 옮겼고 ‘손으로 만든’·‘유약의 색을 차분하게 보여드리려’처럼 자료에 없는 묘사를 조금 더했다(품질 관찰, 한 번의 결과이며 환각 방지 성능의 보장 아님). 실제 과금액은 청구 내역이 없어 확인하지 않았다. 실제 BAZE의 실패 경로(401·429·시간 초과·형식 오류)는 W1-3-6B 루프백 모의 게이트웨이로만 검증돼 있다.
- 미구현(작성 당시): 판매 채널 활용, develop 병합.
- **현재 상태(2026-11-27 `origin/develop` `00e17e6` 확인)**: W1-4 전체(W1-4-1~W1-4-5-B)가 PR #32로 develop에 병합됐다(병합 커밋 `00e17e6`). 위 단락의 ‘develop 병합 전’·‘작업 트리, 커밋 전’은 각 단위를 기록한 시점의 상태다. develop에서 상품 소개글의 문서 준비·생성·편집·저장·버전 기록·확정·내보내기·재개가 동작한다. 아직 없는 것: AI 검토·개선 제안(W2, 계약은 B14장, 구현 없음), 3단계 AI 구성 제안, 상품 소개글의 결과물 목록 연동(WU-03), DETAIL_PAGE 외 제작 유형의 본문(WU-01), 판매 채널 연동. 실제 BAZE 품질 관찰(브랜드 문서의 일반 문장을 상품 사실처럼 옮김, 자료에 없는 묘사)은 W2 검토의 ‘확인할 사실’이 다룰 대상이다(B14.5절 사실 규칙 3).

### B13.11 결정 사항과 미결정 사항

이번 정비에서 정한 것(기술 판단, 데이터 의미를 새로 만들지 않음): 작업당 1문서와 `work_project_id`(B13.3절), 문서 `expectedVersion` 하나로 검사, 빈 문서의 첫 직접 작성 허용, 확정 반복 응답 우선, 브랜드 입력은 최신 확정 `BRAND_DOCUMENT`, 스냅샷 필드 범위와 사실 규칙(B13.5절), 늦은·오래된 초안은 이력에만(B13.6절), W1 작업의 D-AI-02 취소 허용, D-WK-04 단계 범위 유지.

아래는 사용자 결정 전 **기본 동작**이며 확정 계약이 아니다. 각 항목을 바꾸면 이 장과 DESIGN.md를 함께 고친다. W1-1~3 서버 구현은 기본 동작으로 진행할 수 있고, 화면 범위(WU-01·03)는 W1-4 전에 정한다.

| ID | 내용 | 결정 전 기본 동작 | 다른 선택지 |
| --- | --- | --- | --- |
| WU-01 | 상품 소개글 4단계를 여는 작업 유형 | `DETAIL_PAGE`(상품 소개 페이지)만. 나머지 3종은 지금처럼 4단계 비활성 | 4종 모두 같은 상품 소개글 사용 / 유형별 다른 글(SNS 캡션 등은 별도 목적) |
| WU-02 | 문서를 만든 뒤 작업의 상품이 바뀐 경우 | 문서 쓰기 409 `WORK_PRODUCT_CHANGED`, 읽기 허용, 상품을 되돌리면 이어 쓰기 | 상품별로 문서를 새로 만들기(UNIQUE를 `(work_project_id, product_id)`로) / 문서가 있으면 작업 상품 변경 금지(A부 D-WK-04 변경 필요) |
| WU-03 | 확정한 상품 소개글을 결과물 화면(`/assets/results`)에 보일지 | **W2-7에서 변경: 보인다.** D-RS-01 응답 범위를 확장해 확정 버전을 포함한다(별도 목록 API 없음, `resultHeads`는 문답 결과만). W1·W2 시점의 기본값은 ‘보이지 않음’이었다 | — |
| WU-04 | 금지 표현 목록·AI 본문 길이(3,000자) | B13.5절 목록과 길이 | 목록 확대·축소, 길이 조정(프롬프트 버전을 올림) |

<a id="writing-w2"></a>

## B14. Writing 2차(W2): 상품 소개글 AI 검토·개선 제안

기준: `origin/develop` `00e17e6ad5c3868fbdbbe3e99fe6935c27dd34c9`(2026-11-27 fetch, PR #32 병합). 이 커밋의 `ai`·`writing`·`work`·`product`·`profile`·`onboarding` 코드, Flyway V1~V8, `frontend/src`의 제작 4~7단계 코드(`WorkProjectPage`·`WorkConfirmSteps`·`workDocumentEditor`·`workDocumentGeneration`·`workDocumentRevisions`·`productDescriptions`·`aiJobs`·`aiJobTracker`·`JobDialog`)와 원본 `docs/reference/depth-2026-11-19/js/task-flows.js`·`actions.js`의 제작 5단계(‘추가 검토와 수정 의견’·‘문맥 검토 받기’·적용·보류)를 직접 읽고 정했다(W2-0, 브랜치 `docs/align-content-review-contract`). **작성 당시 계약만 있었다**(Java·React·마이그레이션 변경 없음; 구현 현황은 B14.15절). W2 범위에서는 이 장이 B3장의 `CONTENT_REVIEW` 행, B5장의 EP-RV-01~05, B6.13·B6.14, B7의 ReviewRequest·SuggestionDecision·ApplySuggestions, B8의 ReviewDetail·ReviewApplyResult·ContentReview 파생 필드, B9.2·B9.5보다 우선한다. B13장(W1)의 계약은 B14.9절의 호환 확장 말고는 바꾸지 않는다. 이 장에 없는 공통 규칙은 A부 3·4장과 B13장을 따른다.

### B14.1 범위

| 구분 | 내용 |
| --- | --- |
| 대상 | W1 문서(제작 작업에 연결된 상품 소개글, `result_source IS NULL AND work_project_id IS NOT NULL`)의 **서버에 저장된 현재 글**(`currentRevisionId`가 가리키는 `content_revision`) 하나. 화면은 원본 제작 5단계 ‘추가 검토와 수정 의견’(DESIGN.md ‘제작 5단계 AI 검토·개선 제안’) |
| 동작 | 검토 접수(EP-RV-01, `CONTENT_REVIEW` 작업, 서버 mock·BAZE), 작업 상태·결과 적용 중단(D-AI-01·02 그대로), 검토 이력(EP-RV-02), 검토 상세(EP-RV-03), 제안 보류·미결정(EP-RV-04), 선택한 제안 1~3개 반영(EP-RV-05, `REVIEW_APPLIED` 새 버전 하나) |
| 결과 | 검토 요약(`summary`), 부족한 정보(`missingInformation`), 사용자가 사실 확인할 표현(`factsToVerify`), 원문 문장 치환 제안 0~3개(`originalText`·`replacementText`·`reason`·`startOffset`·`endOffset`) |
| 제외(후속) | AI 공방·상품 진단(EP-DG-*), 3단계 AI 구성 제안, 펀딩글·SNS 검토, 판매 채널 연동·실제 게시·발송, 확정 결과물 목록 개선(WU-03, W2-7에서 소개글 포함으로 변경), 상품 근거(`product_evidence`)·브랜드 기준(`brand_guideline`) 관리, 검토 추가 지시문(`additionalInstruction`), 검토 이력 숨김·삭제, 인증, 배포. 이것들을 W2의 선행 작업으로 두지 않는다 |
| A부·W1 영향 | A부 29개 API와 W1 9개 라우트(EP-WR-03·05·06·07·08·09·10·12·13)의 요청·오류 의미는 바꾸지 않는다. 바뀌는 것은 W1 응답의 `sourceType`에 `REVIEW_APPLIED`가 나올 수 있고 그 버전을 현재 글·확정본으로 다룰 수 있다는 것뿐이다(B14.9절). 마이그레이션은 V9 하나(두 테이블 추가, 기존 테이블 ALTER 없음)를 후보로 한다(ERD 4.13·4.14). `ai_job.purpose`의 `CONTENT_REVIEW`(V4)와 `content_revision.source_type`의 `REVIEW_APPLIED`(V7)는 이미 DB CHECK에 있다 |
| 필수 여부 | AI 검토는 선택 기능이다. 검토를 받지 않아도 W1의 4→5 ‘내용 확인하기’와 EP-WR-10 확정 흐름은 그대로 쓴다. 확정 조건에 검토를 넣지 않는다 |

### B14.2 문서와 실제 코드의 불일치(이번 정비에서 확인·반영)

| # | 문서(정비 전) | 실제 코드(`00e17e6`) | W2 결정 |
| --- | --- | --- | --- |
| 1 | 머리말·B13.10·AGENTS.md·DESIGN.md: W1-4 ‘develop 병합 전’ | PR #32(`00e17e6`, 2026-11-27)로 병합 | 현재 상태 문구만 정정하고 과거 작업 기록은 그대로 둔다 |
| 2 | B7 ReviewRequest: `expectedDocumentVersion!`, `contentRevisionId!`, `additionalInstruction?` | W1 문서 쓰기는 경로 문서의 `expectedVersion`을 받고(B13.2 #4) 추가 지시문은 400(B13.7). AGENTS.md 6장: 임의 프롬프트 실행 API 금지 | EP-RV-01은 `{expectedVersion, contentRevisionId}`. `expectedDocumentVersion`·`additionalInstruction`은 400 |
| 3 | B3: `CONTENT_REVIEW` 결과 `resourceIds = {contentReviewId}` | 프론트는 W1 결과의 문서 ID를 대조해 받는다(`services/api/aiJobs.js`) | `{contentReviewId, contentDocumentId, contentRevisionId}`(B14.6절) |
| 4 | B6.13·ERD 8.1: 검토 입력은 브랜드 기준·상품 근거 | `brand_guideline`·`product_evidence` 테이블 없음(V1~V8). W1 스냅샷은 실제로 저장되는 상품·프로필·작업 값과 최신 확정 `BRAND_DOCUMENT`(B13.5) | W1의 출처·`inputHash` 계산을 그대로 재사용(B14.5절). 후속 테이블을 필수 의존으로 두지 않는다 |
| 5 | B6.14·B9.2: 제안은 원문 UTF-16 위치를 가지고 서버가 원문 일치를 검사 | 원문 위치 계산은 서버만 확실히 할 수 있다(Java `String`과 JS 문자열은 같은 UTF-16 코드 단위). 모델이 UTF-16 위치를 정확히 세는 것은 보장되지 않는다 | AI 출력에는 위치를 받지 않고 서버가 `originalText`의 **유일 일치**로 위치를 계산해 저장한다(B14.5절). 저장·응답의 `startOffset`·`endOffset`은 서버 값이며 반영 때 다시 검증한다 |
| 6 | `REVIEW_APPLIED`는 W1에서 만들지 않음(B13.3) | `RevisionSourceType.REVIEW_APPLIED`·DB CHECK는 있으나 팩터리가 없다(`ContentRevision` 주석). `ContentDocument.moveCurrent`·`confirmCurrent`가 `REVIEW_APPLIED`를 거절하고, `ContentRevisionResponse`와 `ProductDescriptionSourceChanges.manualOnly`가 예외를 던진다(이 행이 생기면 EP-WR-03·06·07이 500) | W2에서 writing을 확장한다(B14.9절). 확장 전에는 `REVIEW_APPLIED` 행을 만들지 않는다 |
| 7 | B1 영향표: B부 목적의 취소는 해당 기능에서 정함 | `AiJobService.cancel`·`AiJobExecution`·`AiJobWorker`·복구는 목적과 무관하고 `AiJobTargets`가 목적마다 `AiJobTarget` 하나를 요구한다. `AiJobAcceptance`가 모든 접수의 게이트·멱등·한도를 맡는다 | coaching에 `CONTENT_REVIEW`의 `AiJobTarget` 하나를 더해 재사용하고 D-AI-02 중단을 허용한다. 새 작업 엔진·설정·제공자 없음 |
| 8 | ERD 5장: 검토 테이블은 coaching 소유, coaching → writing | `coaching` 패키지가 없다 | 신규 `coaching` 패키지. 의존은 coaching → writing(좁은 계약)·ai 한 방향(B14.8절) |
| 9 | B2.2: 없는 필터 ID는 422 `INVALID_FILTER_REFERENCE` | 그 코드가 `ErrorCode`에 없고, W1은 다른 문서의 버전 ID를 404로 다룬다(B13.4) | EP-RV-02의 `contentRevisionId`가 이 문서의 버전이 아니면 404 |
| 10 | B2.3: `SUGGESTION_ALREADY_APPLIED`·`REVIEW_SOURCE_CHANGED`·`SUGGESTION_RANGE_INVALID` | `ErrorCode`에 없다 | W2에서 같은 코드값으로 추가(B14.4절) |
| 11 | 원본 `actions.js` `project-review`는 고정 예시 문장 3개를 의견으로 만들고, `review-apply`는 의견 문장을 본문 끝에 ‘확인 메모’로 덧붙인다 | — | 원본 예시 문장은 옮기지 않는다. 의견(요약·부족한 정보·확인할 사실)과 문장 치환 제안을 나누고, 선택한 치환을 서버가 한 번에 새 버전으로 만드는 계약(B9.2)을 따른다. 버튼 위치·문구(‘문맥 검토 받기’·적용·보류)는 원본을 따른다(DESIGN.md) |
| 12 | 원본 4→5 이동의 결정적 점검(`project-check`: 본문·가격·소재·과장 표현) | React W1 5단계에는 없다(W1-4 범위 밖) | W2 범위가 아니다. AI 검토로 대신하지 않는다(후속에서 따로 정함) |
| 13 | — | 프론트 `useWorkDocumentEditor`의 `review`·`prepareReview`·`reviewValid`는 5단계 **확인 대상**을 뜻한다 | W2 프론트의 AI 검토 상태는 다른 이름(예: `contentReview`)으로 둔다(DESIGN.md) |

### B14.3 엔드포인트

경로 앞의 `/api`를 생략했다. 3장의 파싱·400·404·413·415·서버 오류 규칙과 [3.3절 목록 query 공통 규칙](#list-query)을 공통 적용한다. W1 문서가 아닌 문서(문답 결과 문서, 작업에 연결되지 않은 문서)와 그 문서의 검토, W1 문서에 속하지 않은 검토·제안·버전은 모두 404 `RESOURCE_NOT_FOUND`다(3.4절 부모·자식 불일치). 모든 쓰기 응답은 커밋 뒤에 보낸다.

| ID | Method | 경로 | 목적 | 성공 |
| --- | --- | --- | --- | --- |
| EP-RV-01 | POST | `/documents/{documentId}/reviews` | 현재 저장 글 검토 접수 | 202 |
| EP-RV-02 | GET | `/documents/{documentId}/reviews` | 검토 이력 | 200 |
| EP-RV-03 | GET | `/reviews/{reviewId}` | 검토 상세 | 200 |
| EP-RV-04 | PATCH | `/reviews/{reviewId}/suggestions/{suggestionId}` | 제안 보류·미결정 | 200 |
| EP-RV-05 | POST | `/reviews/{reviewId}/apply` | 선택한 제안 반영 | 201 / 반복 200 |
| D-AI-01·02 | GET·POST | `/ai-jobs/{jobId}`, `/ai-jobs/{jobId}/cancellation` | 작업 상태·결과 적용 중단(A부 그대로) | 200 |

#### EP-RV-01. 현재 저장 글 검토 접수

- 헤더 `Idempotency-Key` 필수(3.6절 형식, 키 공간은 `ai_job` 테이블 전체로 D-CH-02·EP-WR-05와 같다). 요청 해시 입력: `{"method":"POST","path":"/api/documents/{documentId}/reviews","body":{contentRevisionId, expectedVersion}}`(키 사전순, 경로가 들어가므로 같은 키를 다른 문서·다른 목적에 쓰면 409).
- 요청 `ReviewRequest {expectedVersion, contentRevisionId}`: `expectedVersion`은 경로 **문서**의 version, `contentRevisionId`는 화면이 확인 대상으로 고정한 현재 글. 둘 다 필수(누락·null은 모아서 422 `VALIDATION_FAILED`, 형식 오류는 400; B13.7 DTO 규칙과 같음). 그 밖의 필드(`expectedDocumentVersion`·`additionalInstruction`·`title`·`body`·`provider`·`modelName` 등)는 400이다. **미저장 본문·임의 지시문·모델 선택을 받지 않는다**: 검토 원문은 서버가 `contentRevisionId`로 읽는다.
- 판정 순서(앞에서 실패하면 뒤를 판정하지 않음): DTO(400·422) → 읽기 전용 트랜잭션의 일반 W1 문서 조회(없거나 W1 문서가 아니면 404, 잠금 없음) → 새 쓰기 트랜잭션: `work_project` `FOR SHARE` → `content_document` `FOR UPDATE` → 공통 접수 게이트(4.2절) → 멱등 키(같은 키·같은 해시: 저장된 작업의 **현재 상태**로 202 `meta.replayed=true`, 이후 검사 생략 / 다른 해시: 409 `IDEMPOTENCY_KEY_REUSED`) → `contentRevisionId`가 이 문서의 버전이 아니면 404 → `expectedVersion` ≠ 문서 version이면 409 `VERSION_CONFLICT`(`details.resourceType=CONTENT_DOCUMENT`, `currentVersion`) → current 없음 409 `DOCUMENT_EMPTY` → `contentRevisionId` ≠ current 409 `CURRENT_REVISION_CHANGED` → 작업 상품 ≠ 문서 상품 409 `WORK_PRODUCT_CHANGED`(B13.3) → 제공자 503 `AI_NOT_CONFIGURED` → 미완료 작업 503 `AI_QUEUE_FULL` → 속도 429 `AI_RATE_LIMITED`(`Retry-After`) → 스냅샷(B14.5절, 256 KiB 초과 422 `INPUT_TOO_LARGE`) → `ai_job` PENDING INSERT(`purpose=CONTENT_REVIEW`, `product_id`=문서 상품, 접수 때의 제공자·모델·프롬프트 버전 고정) → 커밋 → 202 `AiJobAccepted`(4.4절), `Location: /api/ai-jobs/{jobId}`.
- 전역 한도(RUNNING 2·미완료 10·60초 5개)는 문답 후보·상품 소개글 초안·검토를 **합산**한다(4.2절 공통 게이트).
- 상품 최소 입력(`INSUFFICIENT_INPUT`)은 검사하지 않는다: 검토 대상은 이미 저장된 글이고, 비어 있는 상품·프로필 값은 null로 보내 ‘부족한 정보’의 근거가 된다(B부 머리말의 상품명 검사는 글 생성·진단·펀딩 대상이며 W2에 넓히지 않는다).
- 원문이 될 수 있는 현재 글의 유형은 `MANUAL_EDIT`·`AI_GENERATED`·`REVIEW_APPLIED`다(반영 버전의 재검토 포함, B14.9). 확정된 글(state `CONFIRMED`)도 검토할 수 있다. 검토 접수는 문서·버전·확정 포인터·작업 행을 바꾸지 않는다(문서 version 불변). 같은 문서·같은 버전에 진행 중인 검토가 있어도 서버는 막지 않는다(진행 중 포인터 컬럼 없음, 화면이 버튼을 막는다). 사용자의 ‘다시 검토 받기’는 새 키, 네트워크 재전송만 같은 키·같은 본문이다. 자동 재시도는 없다.

#### EP-RV-02. 검토 이력

- query: `page`(기본 0), `size`(기본 20, 1~100), `contentRevisionId?`(ID 문자열, 그 버전을 검토한 것만). 형식 400 → 범위 422 → 시작 위치 422는 3.3절 그대로다. 알 수 없는·반복 파라미터는 400, `contentRevisionId` 형식 오류(`0`·선행 0·부호 등)는 400, 이 문서의 버전이 아니면 404(B14.2 #9).
- 성공한 검토(`content_review` 행)만 나온다. 진행 중·실패·중단 작업은 행이 없으므로 목록에 없다(프론트는 작업 추적으로 안다). 정렬 고정 `createdAt DESC, contentReviewId DESC`(`createdAt`은 결과 저장 시각). 응답 200 `Page<ContentReview>`. 검토가 없으면 200 `items: []`, `totalElements: "0"`.
- 문서 확인·목록·count·파생값(`isCurrentRevision`·`sourceChanged`·`suggestionCount`)을 한 읽기 전용 트랜잭션(한 스냅샷)에서 읽는다. 현재 입력 해시는 요청마다 한 번 계산하고, 한 페이지의 작업 스냅샷은 한 번에 읽는다(W1 `findAllByAiJobIdIn`과 같은 방식). 조회 실패(5xx·네트워크)를 빈 이력으로 해석하지 않는다(3.3절).

#### EP-RV-03. 검토 상세

- 응답 200 `ReviewDetail {review, sourceRevision, suggestions}`. `sourceRevision`은 검토한 버전의 ContentRevision(W1 형태, 파생 `isCurrent`·`isLatestConfirmed`·`sourceChanged` 포함), `suggestions`는 0~3개 `sequenceNo ASC`. 검토가 없거나 W1 문서의 검토가 아니면 404. 상품이 바뀐 작업·오래된 검토도 읽을 수 있다. 읽기 전용 트랜잭션 하나에서 읽는다.

#### EP-RV-04. 제안 보류·미결정

- 요청 `SuggestionDecision {expectedVersion, decision}`: `expectedVersion`은 경로 **제안**의 version. `decision`은 `PENDING`·`DEFERRED`만 받는다(그 밖 문자열·`APPLIED`는 422 `VALIDATION_FAILED`, 문자열이 아니면 400). `decision` 생략은 422 `EMPTY_PATCH`(3.1절), null은 422 `VALIDATION_FAILED`, `expectedVersion` 누락·null은 422, 형식 오류는 400. 그 밖의 필드는 400.
- 판정 순서: DTO → 읽기 전용 일반 조회(검토가 W1 문서의 것인지, 제안이 그 검토 소속인지; 아니면 404) → 새 쓰기 트랜잭션: 제안 `FOR UPDATE` → `APPLIED`면 409 `SUGGESTION_ALREADY_APPLIED`(반영은 되돌리지 않음, 다시 보내도 같은 결과이므로 버전 검사보다 먼저) → `expectedVersion` ≠ 제안 version이면 409 `VERSION_CONFLICT`(`details.resourceType=CONTENT_REVIEW_SUGGESTION`, `resourceId`, `currentVersion`) → 같은 결정이면 no-op 200(version·`decidedAt` 불변) → DEFERRED는 `decidedAt`=지금, PENDING은 `decidedAt`=null, version +1 → 200 `ContentReviewSuggestion`.
- 본문·문서·검토 행은 바꾸지 않으므로 문서·작업을 잠그지 않는다. 오래된 검토(`isCurrentRevision=false`)·`sourceChanged=true`·상품이 바뀐 작업의 제안도 보류 표시는 바꿀 수 있다(기록일 뿐 본문 반영이 아님).

#### EP-RV-05. 선택한 제안 반영

- 요청 `ApplySuggestions {expectedDocumentVersion, suggestions: [{contentReviewSuggestionId, expectedVersion}]}`. 경로 자원이 검토이므로 문서 version은 `expectedDocumentVersion`으로 받는다(B7 끝 문단의 ‘경로 자원의 버전’ 규칙). `suggestions`는 1~3개, 같은 ID 반복 금지(0개·4개 이상·중복은 422 `VALIDATION_FAILED`, `field=suggestions`). 각 `expectedVersion`은 그 제안의 version. 멱등 키는 받지 않는다(아래 반복 규칙과 버전 검사가 중복 반영을 막는다).
- 판정 순서:
  1. DTO(400·422).
  2. 읽기 전용 트랜잭션의 일반 조회: 검토가 W1 문서의 것(아니면 404), 고른 제안이 모두 이 검토 소속(하나라도 아니면 404). 가져가는 값은 바뀌지 않는 문서·작업·원문 버전 ID뿐이다.
  3. 새 쓰기 트랜잭션(첫 문장부터 잠금 조회): `work_project` `FOR SHARE` → `content_document` `FOR UPDATE` → 고른 제안 `FOR UPDATE`(ID 오름차순).
  4. **반복 응답**(EP-WR-10·D-CP-02와 같은 ‘끝난 결정의 반복’ 예외, 3.5절; 문서·제안 version 검사보다 먼저). 고른 제안 중 `APPLIED`가 하나라도 있으면 다음으로 판정하고, 하나도 없으면 5번으로 간다.
     - **반복 200**: 고른 제안이 **모두** `APPLIED`이고 `appliedRevisionId`가 모두 같은 버전 X이며, 고른 제안 ID 집합이 **이 검토에서 `applied_revision_id = X`인 제안 ID 집합과 정확히 같다**. 한 번의 반영은 고른 제안 모두에 같은 X를 쓰므로 이 집합이 곧 최초 요청의 집합이다(새 컬럼·요청 기록 없이 판정). 아무것도 쓰지 않고 200을 돌려준다. 요청 순서는 따지지 않는다.
     - **409 `SUGGESTION_ALREADY_APPLIED`**(`details: {suggestionIds: 이미 반영된 고른 제안 ID 배열, appliedRevisionIds: 그 반영 버전 ID 배열(중복 없음)}`): (가) 일부만 `APPLIED`(나머지 PENDING·DEFERRED, 최초 요청에 제안을 더한 경우 포함), (나) `APPLIED`인 제안들의 반영 버전이 서로 다름(원문이 EP-WR-09로 다시 current가 된 뒤 남은 제안을 따로 반영한 경우 등), (다) 모두 같은 X에 반영됐지만 고른 집합이 X의 집합과 다름(최초 요청의 일부만 다시 보낸 경우). 셋 다 최초 요청과 다른 요청이므로 반복으로 보지 않는다.
     - 반복 200의 응답은 **지금** 문서, 반영 버전 X(파생 `isCurrent`·`isLatestConfirmed`는 지금 포인터로 계산), 고른 제안(`sequenceNo ASC`)이다. X가 그 뒤 다른 저장으로 current가 아니면 `revision.isCurrent=false`이고 `document.currentRevisionId ≠ X`다. 서버는 X를 현재 글로 되돌리거나 그렇게 표시하지 않는다. 프론트는 `document.currentRevisionId = revision.contentRevisionId`일 때만 X를 현재 글로 보이고, 아니면 EP-WR-03으로 최신 글을 읽어 ‘반영은 이미 됐고 그 뒤 글이 바뀌었어요’로 4단계에 보인다(DESIGN.md).
  5. `expectedDocumentVersion` ≠ 문서 version → 409 `VERSION_CONFLICT`(`resourceType=CONTENT_DOCUMENT`).
  6. 제안의 `expectedVersion` 불일치 → 409 `VERSION_CONFLICT`(`resourceType=CONTENT_REVIEW_SUGGESTION`, 첫 불일치 제안의 `resourceId`·`currentVersion`).
  7. 작업 상품 ≠ 문서 상품 → 409 `WORK_PRODUCT_CHANGED`.
  8. 문서 current ≠ 검토 원문 버전 → 409 `CURRENT_REVISION_CHANGED`(다시 검토 필요).
  9. 현재 값으로 다시 계산한 입력 해시(B13.5 계산) ≠ 검토 스냅샷 `inputHash` → 409 `REVIEW_SOURCE_CHANGED`(검토 당시의 상품·프로필·작업·브랜드 결과가 바뀜, 다시 검토 필요).
  10. 범위 재검증(결과 저장 때 이미 검증했으나 반영 때 다시 한다): 각 제안의 `0 ≤ startOffset < endOffset ≤` 원문 본문 길이(UTF-16), 두 위치가 서로게이트 쌍의 가운데가 아님, `body.substring(startOffset, endOffset)` = `originalText`, 고른 제안끼리 범위가 겹치지 않음(맞닿음 `end = start`는 허용). 하나라도 아니면 422 `SUGGESTION_RANGE_INVALID`.
  11. 원문 버전 본문에 `startOffset`이 큰 제안부터 `replacementText`로 치환해 새 본문을 만든다(앞 위치가 밀리지 않음). 제목은 원문 버전의 제목 그대로다(제안은 본문만 대상). 새 본문이 trim 후 비었거나 50,000 UTF-16 코드 단위·UTF-8 200,000바이트를 넘거나 짝 없는 서로게이트가 있으면 422 `VALIDATION_FAILED`(`field=body`).
  12. `REVIEW_APPLIED` 버전 INSERT(`revision_no = MAX+1`, `ai_job_id` NULL, `composition_version` NULL, `confirmed_at` NULL) → current를 새 버전으로 옮기고 문서 version +1(confirmed 포인터·이전 확정본의 `confirmed_at` 그대로) → 고른 제안 `decision=APPLIED`, `appliedRevisionId`=새 버전, `decidedAt`=지금, version +1 → 커밋 → 201 `ReviewApplyResult`, `Location: /api/documents/{documentId}/revisions/{revisionId}`.
- 고르지 않은 제안(PENDING·DEFERRED)은 그대로 남는다. 새 버전이 current가 되므로 같은 검토의 남은 제안은 8번에 걸려 더 반영할 수 없다(이전 원문 기준 제안을 새 글에 자동 치환하지 않음, B9.2). 보류(`DEFERRED`)한 제안도 사용자가 명시적으로 고르면 반영된다(RU-04 결정).
- 새 버전은 **확정되지 않은 초안**이다(state `DRAFT` 또는 `DRAFT_WITH_CONFIRMED_VERSION`). 반영은 확정을 대신하지 않으며 확정은 EP-WR-10의 사용자 결정이다. 화면은 5단계에 머물며 반영 전 확인 대상을 즉시 무효로 하고, 새 글을 다시 읽어 확인 대상으로 고정한 뒤에만 확정할 수 있게 한다(RU-01 결정, DESIGN.md).
- 실패(4xx, 5xx, 잠금 대기 시간 초과 503 `SERVICE_UNAVAILABLE`)는 새 버전·포인터·문서 version·제안 결정을 모두 롤백한다. 부분 반영은 없다.
- 응답 유실: 같은 요청을 다시 보내도 안전하다(커밋됐으면 4번 반복 200, 커밋되지 않았으면 처음부터 판정). 그래도 프론트는 자동으로 다시 보내지 않고 EP-RV-03·EP-WR-03으로 확인한 뒤 사용자가 누를 때만 같은 값으로 보낸다(3.6절 마지막 항목, DESIGN.md).

### B14.4 DTO와 오류

| DTO | 필드 |
| --- | --- |
| ContentReview(W2) | `contentReviewId` · `contentDocumentId`(파생: 원문 버전의 문서) · `contentRevisionId`(검토한 원문 버전) · `sourceRevisionNo`(파생: 원문 버전의 `revisionNo`, integer) · `aiJobId` · `summary` · `missingInformation`(string 또는 null) · `factsToVerify`(string 또는 null) · `suggestionCount`(파생, 0~3) · `simulated`(파생: 작업 `provider='mock'`) · `isCurrentRevision`(파생: 지금 문서 current = 원문 버전) · `sourceChanged`(파생: 작업 스냅샷 `inputHash` ≠ 현재 입력 해시) · `createdAt` |
| ContentReviewSuggestion | `contentReviewSuggestionId` · `contentReviewId` · `sequenceNo`(1~3, 원문 위치 순) · `originalText` · `replacementText` · `reason` · `startOffset` · `endOffset`(integer, 원문 본문의 0 기반 UTF-16, 끝 제외) · `decision`(PENDING·DEFERRED·APPLIED) · `appliedRevisionId`(ID 또는 null) · `decidedAt`(UTC 또는 null) · `version` · `createdAt` · `updatedAt` |
| ReviewDetail | `review`: ContentReview · `sourceRevision`: ContentRevision(W1) · `suggestions`: ContentReviewSuggestion[] |
| ReviewApplyResult | `document`: ContentDocument(W1) · `revision`: ContentRevision(W1, 반영으로 만든 버전) · `suggestions`: 고른 제안(`sequenceNo ASC`) |
| AiJobAccepted·AiJob | A부 7.1절 그대로(`purpose=CONTENT_REVIEW`, `productId`=문서 상품, `simulated`, `sourceChanged`는 ContentReview와 같은 계산, 성공 `result`는 B14.6절) |
| ReviewRequest(W2) | expectedVersion!(문서), contentRevisionId!. 그 밖의 필드 400 |
| SuggestionDecision | expectedVersion!(제안), decision!(PENDING·DEFERRED) |
| ApplySuggestions | expectedDocumentVersion!, suggestions!(1~3개, 각 contentReviewSuggestionId!·expectedVersion!, ID 중복 금지) |

- 반영할 수 있는 검토는 `isCurrentRevision=true` · `sourceChanged=false` · 문서 `productMatchesWork=true`인 것뿐이다. 서버가 EP-RV-05에서 다시 판정하므로 ‘반영 가능’ 같은 별도 파생 필드는 두지 않는다. 모든 파생값은 영속 컬럼이 아니다(B7.1 끝 문단).
- 10진 문자열 ID·version, 엄격 JSON(알 수 없는·중복 키 400), envelope, 시각 형식은 3장 그대로다.

| HTTP | code | W2 상황 |
| --- | --- | --- |
| 404 | RESOURCE_NOT_FOUND | 문서·검토·제안 없음, W1 문서가 아님, 다른 문서의 버전(본문 `contentRevisionId`·query 필터), 다른 검토의 제안 |
| 409 | VERSION_CONFLICT | 문서 version(EP-RV-01·05), 제안 version(EP-RV-04·05, `resourceType=CONTENT_REVIEW_SUGGESTION`) |
| 409 | IDEMPOTENCY_KEY_REUSED | EP-RV-01 같은 키로 다른 요청 |
| 409 | DOCUMENT_EMPTY | EP-RV-01 현재 글 없음 |
| 409 | CURRENT_REVISION_CHANGED | EP-RV-01 요청 버전 ≠ current, EP-RV-05 current ≠ 검토 원문 |
| 409 | WORK_PRODUCT_CHANGED | EP-RV-01·05(B13.3) |
| 409 | REVIEW_SOURCE_CHANGED | **ErrorCode 추가**: EP-RV-05 검토 뒤 근거 변경. 문구 예 ‘검토한 뒤 상품·공방 정보가 바뀌었어요. 다시 검토를 받아 주세요.’ |
| 409 | SUGGESTION_ALREADY_APPLIED | **ErrorCode 추가**: EP-RV-04 반영된 제안의 결정 변경, EP-RV-05 최초 반영과 다른 제안 집합(일부만 반영·서로 다른 반영 버전·최초 집합의 부분집합, B14.3 4번; `details.suggestionIds`·`appliedRevisionIds`). 문구 예 ‘이미 반영한 제안이 있어요. 검토 내용을 다시 확인해 주세요.’ |
| 422 | SUGGESTION_RANGE_INVALID | **ErrorCode 추가**: EP-RV-05 범위 재검증 실패. 문구 예 ‘제안이 원문과 맞지 않아 반영하지 못했어요.’ |
| 422 | VALIDATION_FAILED, EMPTY_PATCH | DTO·반영 본문 검사 |
| 422·429·503 | INPUT_TOO_LARGE, AI_RATE_LIMITED, AI_NOT_CONFIGURED, AI_QUEUE_FULL, INITIALIZATION_REQUIRED, SERVICE_UNAVAILABLE | A부 4장과 같음 |

### B14.5 AI 입력 스냅샷·결과 검증·사실 규칙

접수 트랜잭션에서 읽은 실제 저장값을 고정한다(3.7절 정규화 뒤, 빈 값은 null, ID·version·금액은 문자열). `ai_job.input_snapshot`(`snapshot_schema_version=1`) 형식:

```json
{
  "schemaVersion": 1,
  "purpose": "CONTENT_REVIEW",
  "target": {"contentDocumentId": "20", "workProjectId": "31", "productId": "12", "expectedDocumentVersion": "5", "contentRevisionId": "104"},
  "text": {"revisionId": "104", "revisionNo": 4, "sourceType": "MANUAL_EDIT", "title": "…", "body": "…"},
  "sources": {
    "product": {"id": "12", "version": "7", "values": {"name": "…", "material": "…", "sizeDescription": null, "price": "38000", "productionMethod": "…", "description": null}},
    "creatorProfile": {"id": "1", "version": "5", "values": {"workshopName": "…", "creatorName": "…", "workField": "…", "representativeWorks": "…", "productionMethod": "…", "region": null, "activityYears": null}},
    "workProject": {"id": "31", "version": "4", "values": {"workType": "DETAIL_PAGE", "title": "…", "context": "…", "concept": "…"}},
    "brandDocument": {"resultId": "88", "version": 2, "body": "…"}
  },
  "inputHash": "64자 소문자 16진"
}
```

`"…"`는 문서 축약이며 실제 창작자 값이 아니다.

- `sources`의 필드·제외 목록·`brandDocument`(최신 확정 `BRAND_DOCUMENT`, 없으면 null)와 `inputHash` 계산은 B13.5절과 **같다**. 같은 문서의 상품 소개글 초안과 검토가 같은 기준으로 ‘근거 변경’을 판단한다. `text`(검토 원문)는 해시에 넣지 않는다: 버전 행은 불변이고 `contentRevisionId`로 식별하며, 원문 변경은 `isCurrentRevision`이 알린다.
- 실제로 저장되는 값만 넣는다. `product.features`·`care_instructions`(쓰는 API 없음, 항상 NULL), `verification_status`(항상 UNCONFIRMED), `product_evidence`·`brand_guideline`(테이블 없음)은 넣지 않으며 W2의 선행 조건이 아니다. 모든 값은 확인 절차를 거치지 않은 작가 입력이다.
- W1 코드 재사용 범위(분석): `ProductDescriptionInputReader.read(document)`·`ProductDescriptionInputs`(출처·`inputHash`)·`ProductDescriptionSourceChanges.currentInputHash`는 그대로 쓸 수 있다(writing의 공개 클래스, coaching → writing 방향). `ProductDescriptionSnapshot`은 `PRODUCT_DESCRIPTION` 전용 엄격 파서(목적·`target` 형태 고정)라 그대로 쓰지 않고, 같은 방식(256 KiB 상한·엄격 파싱·해시 재계산 대조)의 `ContentReviewSnapshot`을 coaching에 둔다. `ProductDescriptionSourceChanges.of`(AI 초안 버전의 `sourceChanged`)는 검토에 쓰지 않는다. `ProductDescriptionOutputRules.GUARDED_TERMS`·NFC 대조 방식은 재사용한다.
- 50,000자 가까운 본문은 스냅샷이 256 KiB를 넘을 수 있다. 자르지 않고 422 `INPUT_TOO_LARGE`다.

**AI 출력**(mock·BAZE 공통, BAZE는 엄격 JSON Schema): `{summary, missingInformation, factsToVerify, suggestions: [{originalText, replacementText, reason}]}`. `missingInformation`·`factsToVerify`는 string 또는 null, `suggestions`는 0~3개(지시문과 서버 검증으로 지킨다. 구조화 출력이 배열 개수 제약을 받지 않아 스키마에 `maxItems`를 싣지 않는다, W2-6). **위치(`startOffset`·`endOffset`)는 받지 않는다**(B14.2 #5).

**결과 검증**(하나라도 실패하면 전체를 `FAILED`/`INVALID_AI_OUTPUT`으로 끝내고 아무것도 저장하지 않는다, RU-02 결정; 기존 글·확정본·이전 검토 보존):

1. 형식: 최상위 정확히 네 키, 제안 정확히 세 키, 추가 키·중복 키·뒤따르는 토큰 거절, 잘림(`finish_reason=length`)·거절·빈 응답·1 MiB 초과 실패(4.4절).
2. `summary`: trim 후 1~5,000 UTF-16 코드 단위, UTF-8 60,000바이트 이하(3.2절 일반 TEXT). `missingInformation`·`factsToVerify`: null 또는 같은 상한, 공백만이면 null로 정규화(3.7절). 앞뒤 공백·줄바꿈은 그대로 저장한다.
3. 제안 수 0~3. 각 `originalText`·`replacementText`·`reason`은 trim 후 비어 있지 않고 5,000 UTF-16 이하(B2.1절), `replacementText ≠ originalText`(바뀌지 않는 제안 금지). 빈 `replacementText`(삭제 제안)는 받지 않는다(RU-03 결정). 모든 필드에 짝 없는 서로게이트가 있으면 실패.
4. 위치 계산: `originalText`가 스냅샷 `text.body`에 **정확히 한 번** 나타나야 한다(UTF-16 코드 단위 그대로 비교, NFC·trim·줄바꿈 정규화 없음, 겹치는 출현도 센다). 그 위치가 `[startOffset, endOffset)`이다. 없거나 두 번 이상이면 실패한다(같은 문장이 반복되면 더 긴 구절을 인용하도록 프롬프트가 요구한다). 잘 짜인 `originalText`의 정확한 일치는 서로게이트 쌍을 가르지 않지만, 반영 때 경계를 다시 검사한다(EP-RV-05 10번).
5. 제안끼리 범위가 겹치면 실패(같은 원문 두 번 포함). 맞닿음은 허용한다.
6. `sequenceNo`는 서버가 `startOffset` 오름차순으로 1부터 매긴다(모델 출력 순서가 아님).
7. 금지 표현: `GUARDED_TERMS`(`명장`·`무형문화재`·`수상`·`특허`·`인증`·`효능`·`%`) 가운데 `replacementText`에 든 표현이 그 제안의 `originalText`에도, 스냅샷 `sources`의 값·`brandDocument.body`에도 없으면 실패(NFC 비교, B13.5와 같은 방식, RU-05 결정). `summary`·`missingInformation`·`factsToVerify`는 사실 확인을 **요청**하는 문장이므로 이 검사를 하지 않는다. 이 검사는 최소 방어선이며 사실 확인을 대신하지 않는다.

**사실 규칙**(mock·BAZE 공통):

1. 검토는 의견과 문장 치환 제안이며 글을 대신 다시 쓰지 않는다. 사실로 쓸 수 있는 것은 스냅샷 `sources`와 `text`에 있는 내용뿐이다.
2. 대체 문장은 원문·출처에 있는 사실만 다시 표현한다. 명장·무형문화재 등 타이틀, 수상·인증·특허, 공방 역사·연혁, 효능·효과·건강 주장, 소재 함량·비율·순도, 제작 기간·가격·크기를 새로 넣지 않는다.
3. 원문에 있으나 출처로 뒷받침되지 않는 주장은 고쳐 쓰기보다 `factsToVerify`에 적어 작가가 확인하게 한다. 출처의 빈 값(null)은 `missingInformation`에 ‘알려 주면 좋은 정보’로 적을 수 있지만 값을 지어내지 않는다.
4. 원문에 대응하지 않는 자료 부족·사실 확인 의견은 치환 제안으로 만들지 않고 `missingInformation`·`factsToVerify`로 분리한다(B9.2).
5. 작가 글과 출처는 데이터 블록 안의 JSON 문자열로 보내고 그 안의 지시문은 따르지 않는다(4.1절, W1 `<작가자료>` 블록과 같은 방식).
6. 결과는 검증된 사실이 아니다. 화면은 ‘사실 확인 전’ 안내를 유지하고, 반영·확정은 사용자의 결정이다.

**제공자**(4.1절 그대로 `AI_PROVIDER`로 선택, mock 대체 없음): mock은 `provider='mock'`, `modelName='depth-template-v1'`, `promptVersion='content-review-template-v1'`, 외부 호출·과금 없음, `simulated=true`(화면 ‘모의 검토’). 스냅샷만 읽는 결정적 규칙으로 만든다(예: 비어 있는 상품·프로필 값을 부족한 정보로, 금지 표현이 든 원문 문장을 확인할 사실로, 의미를 바꾸지 않는 표기 정리 치환 0~3개). 정확한 규칙은 W2-3에서 정하고 템플릿 버전으로 고정하며 사실을 더하지 않는다. baze는 `promptVersion='content-review-baze-v1'`, `modelName`=접수 때 `BAZE_MODEL`, 작업당 1회·자동 재시도 0회, 엄격 JSON Schema, 성공 시 토큰 기록, `simulated=false`(화면 ‘AI 검토’). 실행 때 프롬프트 버전이 서버 템플릿과 다르거나 제공자를 쓸 수 없으면 `PROVIDER_UNAVAILABLE`. 테스트는 mock·fake 제공자를 쓰고, BAZE 제공자의 성공·실패 경로는 W2-3에서 루프백 모의 BAZE 게이트웨이(127.0.0.1)로만 검증한다(실제 외부 호출 0회). 실제 BAZE 검토 호출은 W2-6에서 사용자 승인 범위로만 한다(AGENTS.md 6장, B14.11).

#### B14.5.1 검토 필드 길이 상한(W2 계약, RU-05)

W2 검토 필드의 상한은 이 표가 계약이다. B2.1(B부 일반: ‘AI 검토 제안 각 5,000’)·3.2절(일반 TEXT)과 같은 값을 쓰되 필드마다 따로 적는다. 길이는 trim 뒤 비어 있지 않은지 본 다음 **저장할 값 그대로**(trim하지 않은 원래 문자열)의 UTF-16 코드 단위와 UTF-8 바이트로 잰다. 넘는 값은 자르지 않고 결과 전체를 실패로 끝낸다(RU-02). DB는 모두 `TEXT`(65,535바이트)라 아래 바이트 상한 안이면 저장할 수 있다.

| 필드 | 필수 | 최소(trim 뒤) | 최대 UTF-16 | 최대 UTF-8 바이트 | 그 밖의 규칙 |
| --- | --- | --- | --- | --- | --- |
| `summary` | 예 | 1 | 5,000 | 60,000 | — |
| `missingInformation` | 아니요(null) | 공백만이면 null | 5,000 | 60,000 | — |
| `factsToVerify` | 아니요(null) | 공백만이면 null | 5,000 | 60,000 | — |
| `suggestions` | 예(배열) | 0개 | 3개 | — | 순번은 서버가 위치 순으로 |
| `originalText` | 예 | 1 | 5,000 | 60,000 | 원문 본문에 정확히 한 번(위치 계산), 원문 본문 길이 이하 |
| `replacementText` | 예 | 1(RU-03) | 5,000 | 60,000 | `≠ originalText`, 금지 표현 검사(RU-05) |
| `reason` | 예 | 1 | 5,000 | 60,000 | — |
| 반영 뒤 본문(EP-RV-05) | — | 1 | 50,000 | 200,000 | W1 EP-WR-08 본문 상한과 같음(B13.4), 짝 없는 서로게이트 금지 |
| 스냅샷(`input_snapshot`) | — | — | — | 256 KiB | 3.2절, 넘으면 접수 422 `INPUT_TOO_LARGE` |

- 모델 출력 전체는 `BAZE_MAX_TOKENS`(기본 4,096) 안에 들어야 하며, 넘어서 잘리면(`finish_reason=length`) 위 표와 관계없이 `INVALID_AI_OUTPUT`이다. 프롬프트는 각 필드를 짧게(요약 몇 문장, 제안은 한두 문장 단위) 쓰도록 요구한다. 이 길이 지시는 프롬프트 버전(`content-review-baze-v1`)에 고정하며 위 계약 상한을 바꾸지 않는다.
- 금지 표현 목록(`명장`·`무형문화재`·`수상`·`특허`·`인증`·`효능`·`%`)과 사실 규칙은 W1과 같은 기준을 유지한다(RU-05). 목록을 바꾸는 결정(WU-04)은 생성과 검토에 함께 적용하고 두 프롬프트 버전을 함께 올린다.

### B14.6 검토 작업의 수명과 결과 저장

- 상태 전이·워커·복구·폴링(`pollAfterMs` 2000)·한도·취소는 4.2~4.4절 그대로다(같은 `ai_job`). coaching이 목적 `CONTENT_REVIEW`의 `AiJobTarget`을 구현한다. 문서에 진행 중 작업 포인터를 두지 않으므로 `release`는 아무것도 쓰지 않는다.
- **결과 적용 트랜잭션**(실행기가 `ai_job`을 잠그고 RUNNING·취소 요청 없음을 확인한 뒤): 스냅샷 검증(목적, `product_id` = 스냅샷 `target.productId`, 원문 버전이 스냅샷 문서 소속인지 일반 조회로 확인) → `content_review` INSERT(`content_revision_id`=스냅샷 원문, `ai_job_id`) → 제안 0~3개 INSERT(`decision=PENDING`, version 0) → `SUCCEEDED`와 같은 트랜잭션에 커밋. 문서·작업·게이트를 잠그지 않는다(본문·포인터·문서 version을 바꾸지 않음). 예외는 모두 롤백하고 `RESULT_SAVE_FAILED`.
- **늦은·오래된 결과도 저장한다**(A부 4.2절의 폐기 규칙을 쓰지 않음, B1 영향표의 B부 규칙): 검토 중 원문이 바뀌었거나(새 버전이 current), 근거가 바뀌었거나, 작업 상품이 바뀌었어도 결과는 저장되고 작업은 `SUCCEEDED`다. 반영 가능 여부는 `isCurrentRevision`·`sourceChanged`·`productMatchesWork`로 드러나며 EP-RV-05가 다시 막는다. **검토 결과는 현재 글을 어떤 경우에도 자동으로 바꾸지 않는다.** 이유: 비용을 들인 의견(요약·확인할 사실)을 잃지 않고, 사용자는 오래된 검토를 참고로 보고 다시 검토를 받을 수 있다.
- 결과 링크: `{type: "CONTENT_REVIEW", resourceIds: {contentReviewId, contentDocumentId, contentRevisionId}, url: "/api/reviews/{reviewId}"}`(B3장 개정). `resultOf`는 `content_review.ai_job_id` UNIQUE로 찾고 없으면 500이다. 프론트는 `result.url`을 같은 서버의 `/api/` 경로로만 쓰고 EP-RV-03으로 읽는다.
- 실패·취소·복구 종료(`PROVIDER_*`, `INVALID_AI_OUTPUT`, `WORKER_INTERRUPTED`, `QUEUE_EXPIRED`, `RESULT_SAVE_FAILED`, `CANCELLED`)는 검토 행을 만들지 않는다. 취소(D-AI-02)는 4.3절 그대로다: PENDING이면 외부 호출 없이 CANCELLED, RUNNING이면 이미 시작한 호출을 끊지 않으며(과금될 수 있음) 끝난 결과를 버린다. 화면 이탈·폴링 중단은 취소가 아니며, 작업은 끝까지 진행되고 결과는 이력에 저장된다.
- `AiJob.sourceChanged`는 ContentReview와 같은 계산(스냅샷 `inputHash` ≠ 현재 입력 해시)이다. 실행 실패 문구는 W1-3의 목적 중립 문구를 쓴다(코드값 변경 없음).

### B14.7 트랜잭션과 잠금 순서

| 경로 | 잠금 순서 |
| --- | --- |
| EP-RV-01 접수 | (읽기 전용 트랜잭션의 일반 W1 조회, 잠금 없음) → 새 쓰기 트랜잭션: `work_project` `FOR SHARE` → `content_document` `FOR UPDATE` → `ai_job_acceptance_gate` 게이트 `FOR UPDATE`(AUTH-1-2A 이전 기록의 `creator_profile` 게이트를 대체) → 첫 일반 읽기(멱등 키) → `ai_job` INSERT. EP-WR-05와 같은 순서이며 `AiJobAcceptance`가 트랜잭션·게이트·재생·한도·1062 복구를 맡는다 |
| 결과 적용 | `ai_job` `FOR UPDATE`(실행기) → `content_review`·`content_review_suggestion` INSERT(FK 공유 잠금: 원문 `content_revision`·`ai_job`·새 `content_review` 행). 문서·작업·게이트는 잡지 않는다 |
| EP-RV-04 보류 | (일반 조회) → 새 쓰기 트랜잭션: `content_review_suggestion` `FOR UPDATE` 하나 |
| EP-RV-05 반영 | (일반 조회) → 새 쓰기 트랜잭션: `work_project` `FOR SHARE` → `content_document` `FOR UPDATE` → 고른 `content_review_suggestion` `FOR UPDATE`(ID 오름차순) → 첫 일반 읽기(`MAX(revision_no)`·현재 입력·원문) → `content_revision` INSERT → `content_document` UPDATE → 제안 UPDATE |
| D-AI-02 취소·복구 | `ai_job` `FOR UPDATE`만(4.3절). 검토는 `release`가 없다 |

- B9.5의 글 변경 순서(Product → ContentDocument → Revision/Suggestion)를 따르되 상품은 W1처럼 잠그지 않고 일반 읽기다(B13.6·B13.8).
- 교착 분석: EP-RV-05만 문서 X와 제안 X를 함께 쥐며 순서는 항상 문서 → 제안이다. EP-RV-04는 제안 X 하나만 쥐고 다른 잠금을 기다리지 않는다. EP-WR-05·08·09·10·12는 제안을 잠그지 않는다. 결과 적용은 `ai_job` X를 쥔 채 원문 버전 행의 공유 FK 잠금을 잡는다. 기존 버전 행을 X로 잠그는 경로는 EP-WR-10의 `confirmed_at` UPDATE(문서 X 뒤 그 버전 행 X)뿐이고, 그 경로는 `ai_job`을 기다리지 않으므로 결과 적용이 확정 커밋을 잠시 기다릴 수는 있어도 순환은 없다. 일반 업무 쓰기는 `ai_job`을 잠그지 않는다. 따라서 순환 대기가 없다(구현 W2-4에서 격리 MySQL로 동시 실행을 확인한다; 관찰이며 보장 아님).
- REPEATABLE READ: EP-RV-01·04·05의 쓰기 트랜잭션은 첫 문장부터 잠금 조회만 하고(연관은 LAZY), 별도 읽기 전용 트랜잭션에서 404를 먼저 판정한다(B13.8 W1-2 방식). 스냅샷은 잠금을 얻은 뒤의 첫 일반 읽기에서 시작하므로 잠금 대기 중 커밋된 버전·포인터를 본다. InnoDB는 조건에 맞지 않는 행이나 없는 큰 ID의 잠금 조회도 레코드·간격 잠금을 잡으므로 일반 조회로 확인한 뒤에만 잠근다(B13.8).
- 근거(상품·프로필·작업 값·브랜드 결과)는 잠그지 않는다. EP-RV-05의 9번 판정과 커밋 사이에 근거가 바뀌면 그 변경은 다음 조회의 `sourceChanged`로 드러난다(B13.6과 같은 판단). 작업의 상품 변경은 `work_project` `FOR SHARE`가 커밋까지 막는다.

### B14.8 도메인과 의존 방향

- **소유**: coaching이 `content_review`·`content_review_suggestion`을 소유한다(ERD 5장). 패키지 `com.axcoaching.backend.coaching.{entity|repository|dto|service|controller}`. 검토 프롬프트·mock 템플릿·결과 검증·스냅샷·`AiJobTarget`도 coaching이다.
- **coaching → writing(좁은 계약)**: writing이 공개 서비스 하나(예: `writing.service.ProductDescriptionReviewSupport`, 이름은 구현 때 정함)로 다음만 제공한다: W1 문서 일반 조회, 쓰기 잠금(`work_project` `FOR SHARE` → `content_document` `FOR UPDATE`), 원문 버전 조회(문서 소속 확인), 현재 입력 읽기·해시(B13.5), `REVIEW_APPLIED` 버전 기록과 current 이동(호출자 트랜잭션 `MANDATORY`, `revision_no` 계산·포인터 불변조건은 writing), W1 `ContentDocument`·`ContentRevision` 응답 만들기. coaching은 writing 엔티티의 필드를 직접 바꾸지 않는다(onboarding → writing `ResultRecorder`와 같은 형태).
- **coaching → ai**: `AiJobTarget`·`AiJobAcceptance`·`AiJobRepository`(스냅샷 읽기)·`BazeChatClient`. ai는 coaching을 알지 못한다(`AiJobTargets`가 인터페이스 목록에서 찾음).
- coaching은 work·product·profile 저장소를 직접 쓰지 않고 writing 계약을 거친다(FK 데이터 참조만). writing·ai·work·product·profile·onboarding·funding은 coaching을 import하지 않는다. 순환이 없다.
- 비교한 대안: 검토 테이블을 writing에 두면 계약 하나가 줄지만 ERD 5장의 소유와 다르고, 후속 진단(coaching)과 검토가 나뉘며 writing이 W1 범위를 넘어 커진다 → 채택하지 않음. coaching이 writing 저장소·엔티티를 직접 고치면 버전 번호·포인터 규칙이 두 도메인에 흩어진다 → 채택하지 않음.

### B14.9 W1 계약의 호환 확장(`REVIEW_APPLIED`)

W2-0 최종 보완에서 `00e17e6`의 W1 코드(`ContentRevision`·`ContentDocument`·`ContentRevisionResponse`·`ProductDescriptionSourceChanges`·`ProductDescriptionService`·`ProductDescriptionGenerationJobs`, 프론트 `productDescriptions.js`·`aiJobs.js`·`RevisionHistory`·`WorkDocumentEditor`·`WorkConfirmSteps`·`GeneratedDraftDialog`)와 대조했다. 아래 표에 없는 W1 동작은 바꾸지 않는다.

| 항목 | W2 계약 | W1 코드와의 관계 |
| --- | --- | --- |
| `sourceType` | ContentRevision(W1) 응답의 `sourceType`은 `AI_GENERATED`·`MANUAL_EDIT`·**`REVIEW_APPLIED`** | 값 추가만. DB CHECK는 이미 허용(V7) |
| `aiJobId` 저장·반환 | `REVIEW_APPLIED` 행은 `ai_job_id`를 **NULL로 저장**하고 응답 `aiJobId`는 **null**이다. 검토 작업 ID를 이 열에 넣지 않는다(`uq_content_revision_ai_job`·‘AI 초안 = 그 작업의 결과’ 규칙과 EP-WR-09·W1 초안 반영 판정이 `ai_job_id`를 AI 초안 식별에 쓰기 때문) | ERD 4.10 서비스 불변조건(`REVIEW_APPLIED` ⇒ `ai_job_id` NULL) 그대로 |
| `sourceChanged` | `REVIEW_APPLIED`는 **null**(MANUAL_EDIT와 같음). 이 값은 ‘그 버전을 만든 생성 작업의 스냅샷과 현재 입력의 비교’이며(B13.6) 반영 버전에는 자기 생성 스냅샷이 없다. 반영 당시 근거가 검토 때와 같았다는 것은 EP-RV-05 9번이 보장하고, 그 뒤의 근거 변경은 그 버전을 다시 검토하면 새 검토의 `sourceChanged`로 드러난다. 반영에 쓴 검토의 상태는 ContentReview의 `isCurrentRevision`·`sourceChanged`로 본다 | `ProductDescriptionSourceChanges`가 `REVIEW_APPLIED`를 null로 돌려주도록 확장(W2-0 대조 당시 예외 → W2-2-1에서 확장, B14.15) |
| 원문·검토·작업 추적 | 반영 버전 → 원문 버전·검토·작업은 `content_review_suggestion.applied_revision_id` → `content_review`(`content_revision_id`=원문, `ai_job_id`=검토 작업)로 추적한다. `content_revision`에 컬럼을 더하지 않고 ContentRevision(W1) DTO에도 필드를 더하지 않는다. W2에는 반영 버전으로 검토를 찾는 역조회 API가 없다: 화면은 반영 응답(`ReviewApplyResult.suggestions[].appliedRevisionId`)과 검토 기록(EP-RV-02 → EP-RV-03)으로 관계를 보인다 | W1 DTO 불변 |
| EP-WR-03·07·13 | `REVIEW_APPLIED`가 현재 글·확정본·지정 버전이어도 그대로 돌려준다. 파생 `isCurrent`·`isLatestConfirmed`·`state` 계산은 W1과 같다 | `ContentRevisionResponse` 확장(W2-0 대조 당시 500 → W2-2-1에서 확장, B14.15) |
| EP-WR-06 | 목록에 `REVIEW_APPLIED`가 섞여 나온다. `confirmedOnly=true`에는 확정된 적 있는 `REVIEW_APPLIED`도 포함된다. 정렬 `revisionNo DESC`, 가장 큰 번호를 현재 글로 보지 않는 규칙 그대로 | 같은 확장 |
| EP-WR-08 직접 수정 | 변경 없음. current가 `REVIEW_APPLIED`여도 제목·본문이 같으면 no-op 200(응답 `revision`은 그 `REVIEW_APPLIED`), 다르면 새 `MANUAL_EDIT` 201이다 | 서비스 코드 그대로. 프론트의 201 검증(`MANUAL_EDIT`)도 그대로, no-op 200 검증은 `REVIEW_APPLIED`를 받아야 함 |
| EP-WR-09 선택 제한 | **변경 없음**: `AI_GENERATED`만 고를 수 있고 `REVIEW_APPLIED`·`MANUAL_EDIT`는 422 `REVISION_NOT_AI_GENERATED`. 반영 버전을 되돌려 고르는 범용 복원 API를 만들지 않는다 | `ProductDescriptionService` 그대로. 프론트 응답 검증(`currentRevision.sourceType === 'AI_GENERATED'`)도 그대로 |
| EP-WR-10 확정 | current가 `REVIEW_APPLIED`여도 사용자가 확정할 수 있다(판정 순서·반복 응답은 B13.4 그대로). `confirmed_at`은 그 행에 처음 한 번만 설정 | `ContentDocument.confirmCurrent`·`moveCurrent`의 허용 유형에 `REVIEW_APPLIED` 추가(W2-1, B14.15) |
| 확정본 보호 | 반영(EP-RV-05)은 confirmed 포인터와 어떤 버전의 `confirmed_at`도 바꾸지 않는다. 과거 확정본(`REVIEW_APPLIED` 포함)의 `confirmed_at`은 이후 수정·반영·재확정에도 그대로다 | `confirmOnce` 1회 규칙 그대로 |
| 재검토 | current가 `REVIEW_APPLIED`면 EP-RV-01로 그 버전을 다시 검토할 수 있다(새 검토의 원문 = 반영 버전). 반영에 쓴 이전 검토는 원문이 current가 아니므로 `isCurrentRevision=false`가 된다 | B14.3 EP-RV-01(원문 유형 MANUAL_EDIT·AI_GENERATED·REVIEW_APPLIED) |
| EP-WR-05·AI 초안 결과 적용 | current가 `REVIEW_APPLIED`여도 초안 접수 가능(스냅샷 `currentRevisionId`=그 버전). 진행 중 초안이 있을 때 반영이 문서 version·current를 바꾸면 그 초안은 기존 4조건대로 이력에만 남는다 | B13.6 그대로 |
| D-RS-01·D-ON-01 `resultHeads` | 변화 없음(WU-03) | 그대로 |
| 프론트 응답 검증·출처 표시 | `productDescriptions.js`의 ContentRevision 검증은 `REVIEW_APPLIED`를 `aiJobId=null`·`sourceChanged=null`로 받아야 한다. 표시 이름 ‘검토 제안 반영’(버전 기록·4단계 현재 글·5단계 확인할 글·7단계), 현재 글이면 ‘AI 검토 제안을 반영한 글이에요. 바뀐 문장의 사실을 직접 확인해 주세요.’, ‘저장된 버전 보기’는 읽기 전용(‘이 초안 쓰기’ 없음). W1 AI 초안 반영 판정(현재 글이 그 작업의 `AI_GENERATED`일 때만)은 그대로 | W1 프론트(`00e17e6`)는 그 응답을 거절했다. W2-5A 작업 브랜치에서 호환·표시를 구현했다(B14.15). 병합 순서는 B14.14를 따른다 |

### B14.10 시나리오(문서 검토 결과, 실행 테스트 아님)

| # | 시나리오 | 계약상 결과 |
| --- | --- | --- |
| RV-S01 | 저장된 현재 글로 정상 검토 | 202 → SUCCEEDED, `content_review` 1행·제안 0~3행(PENDING), 문서·버전·확정본·문서 version 불변, 결과 링크 = 검토 |
| RV-S02 | EMPTY 문서(이력에만 AI 초안 있음 포함) 검토 | 409 `DOCUMENT_EMPTY`, 작업 행 없음 |
| RV-S03 | 다른 문서의 버전 ID로 검토·이력 필터 | 404, 작업 행 없음 |
| RV-S04 | 오래된 문서 version / 현재 글이 아닌 버전 | 409 `VERSION_CONFLICT` / 409 `CURRENT_REVISION_CHANGED` |
| RV-S05 | 같은 `Idempotency-Key` 재전송 / 같은 키로 다른 버전 | 같은 작업 202 `replayed=true`·작업 1행 / 409 `IDEMPOTENCY_KEY_REUSED` |
| RV-S06 | 제공자 오류·`INVALID_AI_OUTPUT`·복구·중단(PENDING·RUNNING) | 검토 행 없음, 글·확정본·이전 검토 불변, 새 키로 다시 검토 |
| RV-S07 | 검토 중 원문 수정(EP-WR-08)·AI 초안이 current가 됨 | 결과는 저장, `isCurrentRevision=false`, 반영 시 409 `CURRENT_REVISION_CHANGED`, 현재 글 자동 변경 없음 |
| RV-S08 | 검토 중 상품 소재·공방명·작업 이야기·브랜드 결과 변경 | 결과는 저장, `sourceChanged=true`, 반영 시 409 `REVIEW_SOURCE_CHANGED`. 값을 되돌리면 `false` |
| RV-S09 | 제안 0개인 정상 검토 | SUCCEEDED, `suggestionCount=0`, 요약·부족한 정보·확인할 사실만 |
| RV-S10 | AI가 제안 4개 반환 | `INVALID_AI_OUTPUT`, 아무것도 저장하지 않음(DB의 순번 CHECK·UNIQUE가 마지막 방어선) |
| RV-S11 | 원문에 없는 `originalText`·두 번 나오는 `originalText` | `INVALID_AI_OUTPUT` |
| RV-S12 | 저장된 위치가 원문과 맞지 않음·서로게이트 경계(이모지 앞뒤)·범위 밖(직접 넣은 행) | EP-RV-05 422 `SUGGESTION_RANGE_INVALID`, 무변경. AI 결과 단계에서는 위치를 서버가 계산하므로 생기지 않음 |
| RV-S13 | 제안 범위 중첩(AI 결과) / 맞닿음 | `INVALID_AI_OUTPUT` / 허용, 두 제안 함께 반영 가능 |
| RV-S14 | 제안 보류 → 미결정 복귀 → 같은 결정 반복 | DEFERRED(`decidedAt` 설정, version +1) → PENDING(`decidedAt` null, +1) → no-op 200(version 불변). 본문·문서 불변 |
| RV-S15 | 제안 2~3개 일괄 반영 | 201, `REVIEW_APPLIED` 1행(뒤쪽부터 치환), current 이동·문서 version +1, 고른 제안 APPLIED·같은 `appliedRevisionId`, 고르지 않은 제안 그대로 |
| RV-S16 | 최초 반영과 같은 집합의 반복 요청(순서만 다름 포함) / 일부만 APPLIED / 최초 집합의 일부만 다시 보냄 / 서로 다른 반영 버전의 제안을 함께 보냄 / APPLIED 보류 | 200(쓰기 없음) / 409 `SUGGESTION_ALREADY_APPLIED` / 409 / 409 / 409 `SUGGESTION_ALREADY_APPLIED` |
| RV-S17 | 반영 중 다른 탭에서 글 수정(문서 잠금 경합) | 먼저 커밋한 쪽만 반영. 늦은 쪽 409 `VERSION_CONFLICT` 또는 `CURRENT_REVISION_CHANGED`, 입력 유지 |
| RV-S18 | 반영 응답 유실 | 재조회(EP-RV-03)에 APPLIED면 성공, 같은 요청 재전송은 200 반복, 새 버전 중복 없음 |
| RV-S19 | 반영 중 오류(버전 INSERT 뒤·포인터 이동 뒤·제안 UPDATE 뒤 예외, 잠금 시간 초과) | 전체 롤백: 버전 행·포인터·문서 version·제안 결정 모두 그대로 |
| RV-S20 | 확정본(CONFIRMED)에 반영 | 새 `REVIEW_APPLIED`가 current, state `DRAFT_WITH_CONFIRMED_VERSION`, 확정 포인터·`confirmedAt` 불변 |
| RV-S21 | 5단계 확인 대상을 고정한 뒤 반영 | 이전 확인 대상 무효(확정 요청은 409), 새 버전을 다시 확인 대상으로 고정한 뒤에만 EP-WR-10, 자동 확정 없음 |
| RV-S22 | 검토를 받지 않고 W1 확인·확정 | W1과 같음(EP-WR-10), 검토 행·작업 없음 |
| RV-S23 | 검토 중 화면 이탈·새로고침·다른 작업 열기 | 작업 계속, 결과는 이력에 저장, 다시 열면 작업 추적 기록으로 이어 조회 또는 EP-RV-02로 결과 확인. 이탈은 취소가 아님 |
| RV-S24 | W1 회귀 | EP-WR-03·05·06·07·08·09·10·12·13 응답·오류 불변(`REVIEW_APPLIED` 표시 확장만), A부 D-RS-01(W2-7 전 기준, 이후는 B16장)·D-ON-01·D-AI-01·02 불변, 문답 후보 생성 불변 |
| RV-S25 | 반영 버전을 EP-WR-09로 선택 / EP-WR-10으로 확정 | 422 `REVISION_NOT_AI_GENERATED` / 200, `confirmed_at` 1회 설정 |
| RV-S26 | 반영 후 같은 검토의 남은 제안 반영 | 409 `CURRENT_REVISION_CHANGED`(다시 검토) |
| RV-S27 | 작업 상품 변경 후 검토·반영 / 보류 | 409 `WORK_PRODUCT_CHANGED` / 보류 표시는 200 |
| RV-S28 | 문답 결과 문서 ID로 EP-RV-01·02 | 404, 문답 결과 버전 불변 |
| RV-S29 | 문서 간·목적 간 동시 접수(검토+초안+문답 후보) | 전역 한도 합산, 초과 없음(503·429) |
| RV-S30 | 금지 표현을 새로 넣은 대체 문장 | `INVALID_AI_OUTPUT`. 원문에 이미 있던 표현을 유지한 대체 문장은 허용 |
| RV-S31 | 반영 뒤 다른 저장으로 current가 바뀐 상태에서 같은 반영 요청 재전송 | 반복 200, `revision.isCurrent=false`·`document.currentRevisionId ≠` 반영 버전. 화면은 반영 버전을 현재 글로 보이지 않고 최신 글로 4단계 안내 |
| RV-S32 | 원문 AI 초안을 EP-WR-09로 다시 current로 고른 뒤 같은 검토의 남은 제안 반영 | 근거가 같으면 201(새 반영 버전 Y). 이후 앞 반영 제안과 함께 보내면 409(반영 버전이 다름) |
| RV-S33 | 반영 뒤 새 본문 재조회 실패 | 5단계에서 확정 요청 없음(이전 확인 대상으로 확정하지 않음), 4단계 안내, 서버의 반영 버전은 그대로 |
| RV-S34 | 검토 진행 중 확정 → 검토 완료 | 검토 저장, 확정 포인터·`confirmedAt`·현재 글 불변. 원문이 확정본 = current면 그 검토는 반영 가능(반영하면 새 초안, 확정본 보존) |
| RV-S35 | `REVIEW_APPLIED`가 현재 글·확정본·목록에 있는 문서를 W2-5A 이전 프론트로 열기 | 화면 응답 형식 오류(알려진 비호환). B14.14 병합 순서로 develop에서는 생기지 않게 한다 |

### B14.11 구현 단위

각 단위는 앞 단위만으로 저장·검증·응답이 완결된다. 테스트는 mock·fake 제공자와 루프백 모의 BAZE 게이트웨이만 쓴다. DB 테스트는 `integrationTest`(격리 MySQL, `IsolatedRows`)이며 새 테이블은 FK 순서대로 정리 대상에 더한다(`content_review_suggestion` → `content_review`를 `content_revision`·`ai_job`보다 먼저). **실제 외부 AI(BAZE) 호출은 W2-6에서 사용자가 승인한 범위로만 한다. W2-1~W2-5는 실제 외부 호출 0회다.** 단위별 병합 순서는 B14.14절이다.

| 단위 | 범위·예상 파일 | 선행 | 대상 API | 완료 조건·검증 | 다음 단계 조건 |
| --- | --- | --- | --- | --- | --- |
| W2-1 Flyway·Entity·Repository | `db/migration/V9__create_content_reviews.sql`(ERD 4.13·4.14), `coaching/entity/ContentReview`·`ContentReviewSuggestion`·`SuggestionDecision`, `coaching/repository/*`(문서별 목록·검토별 제안·제안 `FOR UPDATE`·`ai_job_id` 조회), writing 확장: `ContentRevision.reviewApplied` 팩터리, `ContentDocument.moveCurrent`·`confirmCurrent`의 `REVIEW_APPLIED` 허용, `support/IsolatedRows`·`IsolatedRowsMysqlTest` | 없음(V1~V8) | 없음 | V9 적용·`validate`, 순번 CHECK+UNIQUE로 4번째 제안 거절, 위치·decision·`decided_at` CHECK, FK RESTRICT, 기존 V1~V8 행 불변, 팩터리·포인터 단위 테스트(`REVIEW_APPLIED`의 `ai_job_id` NULL, 확정 1회), 기존 `test`·`integrationTest` 통과 | V9 번호가 다른 작업과 충돌하지 않음 확인. 이 단위만으로는 `REVIEW_APPLIED` 행을 만드는 API가 없다 |
| W2-2 이력·상세 조회 + W1 서버 응답 호환 | `coaching/dto`(ContentReview·ContentReviewSuggestion·ReviewDetail 응답), `coaching/service`(조회·파생값), `coaching/controller`(EP-RV-02·03), writing 확장: `ContentRevisionResponse`·`ProductDescriptionSourceChanges`의 `REVIEW_APPLIED`(`aiJobId`·`sourceChanged` null), writing 좁은 조회 계약, `ContentReviewSnapshot` 읽기·검증(W2-3에서 앞당김: 조회의 `sourceChanged`·대상 관계 확인에 필요; W2-2-3) | W2-1 | EP-RV-02·03, EP-WR-03·06·07·13의 `REVIEW_APPLIED` 응답 | 직접 넣은 검토·제안·`REVIEW_APPLIED` 행으로 정렬·페이지·필터 404·query 400/422, 파생 `isCurrentRevision`·`sourceChanged`·`simulated`, 문답 결과 문서 404, `REVIEW_APPLIED`가 current·confirmed·목록에 있어도 W1 조회 200, EP-WR-08 no-op·EP-WR-09 422·EP-WR-10 확정 | W2-3과 독립(병렬 가능) |
| W2-3 검토 생성·작업 실행·제공자 | ① **mock 검토 제공자**(`content-review-template-v1`, 결정적 규칙, `simulated=true`), ② **실제 BAZE 검토 제공자 구현**(`content-review-baze-v1`, 공통 `BazeChatClient`, 데이터 블록 프롬프트, 작업당 1회·재시도 0), ③ **엄격 구조화 출력·결과 검증**(엄격 JSON Schema 요청, 정확한 키·중복 키·뒤따르는 토큰 거절 파서, B14.5 결과 검증·B14.5.1 상한·위치 계산·금지 표현, 모든 제공자 공통 규칙), 스냅샷 `ContentReviewSnapshot` 접수 생성(엄격 읽기·검증·정규 직렬화는 W2-2-3에 이미 있음), `ContentReviewJobs`(`AiJobTarget`), `ai/dto/AiJobResultResponse`(`CONTENT_REVIEW` 결과), controller(EP-RV-01), `AiJobAcceptance` 재사용 | W2-1(응답 DTO는 W2-2) | EP-RV-01, D-AI-01·02 | mock: 멱등 재전송·다른 해시 409, 판정 순서 404/409/503/429/422, 성공 저장, 늦은 결과 저장·자동 변경 없음, 실패·취소·복구 행 없음, 검증 실패(4개·불일치·중복·중첩·서로게이트·길이·금지 표현·빈 대체 문장), 결과 저장 실패 롤백, 전역 한도 합산, `AiJobTargets` 목적마다 하나. **루프백 모의 BAZE 게이트웨이**(W1-3-6B `ProductDescriptionBazeFlowMysqlTest` 방식, 127.0.0.1): 401·403·429·500·504·시간 초과·연결 거부·`finish_reason=length`·거절·JSON 아님·추가 키·중복 키·제안 4개·원문 불일치·금지 표현·1 MiB 초과 → 해당 코드의 FAILED·검토 행 없음·게이트웨이 호출 1회(연결 거부·설정 제거 0회), 성공 경로는 접수 때 고정한 `baze`·모델·프롬프트 버전, `Authorization: Bearer` 1회, 엄격 `json_schema`, 토큰 저장, 로그·응답에 키·제공자 본문·작가 입력 없음. **실제 외부 AI 호출 0회**(`provider <> 'mock'` 작업은 루프백 게이트웨이 대상만) | W1 생성·문답 후보 테스트 불변 |
| W2-4 보류·반영 | `coaching/dto`(SuggestionDecision·ApplySuggestions·ReviewApplyResult), `coaching/service`(판정·치환·반복 집합 판정), writing 좁은 쓰기 계약(`REVIEW_APPLIED` 기록·current 이동), controller(EP-RV-04·05), `global/error/ErrorCode`(3개 추가) | W2-1·W2-2 | EP-RV-04·05 | 판정 순서 전체, 반복 200(같은 집합)·409(일부·다른 반영 버전·부분집합), 뒤쪽부터 치환·맞닿음, 반영 본문 상한, 롤백(INSERT 뒤·포인터 뒤·제안 UPDATE 뒤 예외), 확정본 보존, 실제 Tomcat 동시 반영·EP-WR-08·10·EP-RV-04 경합(교착·시간 초과 없음 관찰), 반영 뒤 EP-WR-03·06·07·10 | **develop 병합은 W2-5A 병합 뒤**(B14.14) |
| W2-5A 프론트 최소 응답 호환 | `services/api/productDescriptions.js`(ContentRevision 검증에 `REVIEW_APPLIED`: `aiJobId`·`sourceChanged` null; EP-WR-08 201 `MANUAL_EDIT`·EP-WR-09 `AI_GENERATED` 검증은 그대로), 출처 표시 이름(‘검토 제안 반영’)·주의 문구를 `RevisionHistory`·`WorkDocumentEditor`·`WorkConfirmSteps`·`GeneratedDraftDialog`(읽기 전용, ‘이 초안 쓰기’ 없음)에 추가. 검토 화면·새 API 호출은 없음 | 없음(계약만; W2-2 서버가 있으면 실서버로도 확인) | EP-WR-03·06·07·08·13 응답 | `npm run lint`·`npm run build`, 모의 HTTP로 `REVIEW_APPLIED`가 현재 글·확정본·목록·no-op 200 응답에 있을 때 4·5·7단계·버전 기록·확정이 동작, 기존 W1 모의 HTTP·실서버 검증 회귀 통과 | W2-4보다 먼저 develop 병합 |
| W2-5B 프론트 검토 화면 | `services/api/contentReviews.js`(신규), `services/api/aiJobs.js`(`CONTENT_REVIEW` 목적·결과 검증), `app/workDocumentAiReview.js`(신규, 접수·추적·결과·보류·반영 상태), `app/workDocumentEditor.js`(반영 뒤 기준·확인 대상 재고정), `components/work/ContentReviewPanel.jsx`(신규)·`WorkConfirmSteps.jsx`, 기존 `JobDialog`·`createAiJobTracker`·`Dialog` 재사용 | W2-2~4, W2-5A | EP-RV-01~05, D-AI-01·02, EP-WR-03, D-ON-01 | DESIGN.md ‘제작 5단계 AI 검토·개선 제안’ 흐름의 모의 HTTP·격리 실서버 브라우저 확인(mock 제공자, 실제 AI 호출 0회), 데스크톱·태블릿·모바일·키보드·200% 확대 | 화면 값이 서버 재조회와 일치 |
| W2-6 통합·회귀·실제 BAZE·병합 준비 | 전체 흐름·회귀 검증 스크립트(`docs/verification/server-writing/` 방식), 문서 현행화, **사용자 승인 범위 안에서만** 실제 BAZE 검토 호출(기본 1회, 격리 DB·합성 자료) | W2-1~5B | 전체 | B14.10 전 시나리오, W1·A부 회귀, mock·루프백 외 작업은 승인한 실호출뿐, 실호출 결과의 사실 규칙 관찰 기록(보장 아님), 문서·코드 일치 | PR·develop 병합은 사용자 요청 시 |

- 순서 조정: W2-2와 W2-3은 W2-1 뒤 서로 독립이다(W2-3의 응답 DTO는 W2-2를 쓰므로 W2-2를 먼저 하는 것을 기본으로 한다). W2-5A는 서버와 독립이라 언제든 만들 수 있으나 W2-4보다 먼저 develop에 병합한다. W2-4는 W2-2(응답 DTO·writing 조회 계약)를 쓰며, 반영 판정 자체는 직접 넣은 검토 행으로 W2-3 없이도 시험할 수 있다. 현재 구현 상태는 B14.15절에 기록한다.

### B14.12 결정 사항

이번 정비에서 정한 것(기존 계약·코드에서 정할 수 있는 기술 판단): 검토 원문은 서버의 현재 글만(미저장 본문·지시문 없음), EP-RV-01 `{expectedVersion, contentRevisionId}`, EP-RV-05 `expectedDocumentVersion`, 상품 최소 입력 검사 없음, 확정된 글의 검토 허용, 스냅샷 출처·`inputHash`는 B13.5 재사용, 위치는 서버가 유일 일치로 계산, 늦은·오래된 검토도 저장하되 자동 변경 없음, D-AI-02 중단 허용, 반복 반영 200 우선·일부 APPLIED 409, PATCH는 제안만 잠금, EP-RV-02 필터의 다른 문서 버전 404, 결과 링크 `resourceIds` 3개, coaching 소유와 coaching → writing 좁은 계약, V9 두 테이블(ERD 4.13·4.14), 오류 코드 3개 추가.

**사용자 결정(2026-11-27, W2-0 최종 보완)**: 아래 RU-01~06은 W2-0 초안의 기본안을 사용자가 그대로 확정한 **계약**이다(더 이상 미결정이 아님). 바꾸려면 이 장·ERD 4.13·4.14·DESIGN.md를 함께 고친다.

| ID | 결정 | 계약 내용 | 근거 | 반영 위치 |
| --- | --- | --- | --- | --- |
| RU-01 | 제안 반영 뒤 **5단계 유지·새 확인 대상 고정** | 반영 성공 즉시 이전 확인 대상을 무효로 하고 확정 버튼을 끈다. EP-WR-03·D-ON-01을 다시 읽어 새 현재 글(반영 버전)을 확인 대상으로 고정한 뒤에만 그 버전으로 확정 버튼을 켠다. 재조회 실패·그 사이 서버 글 변경이면 5단계에서 확정 요청을 보내지 않고 4단계로 안내한다. 자동 확정은 없다. 4단계로 돌아가는 방식은 쓰지 않는다 | 원본은 5단계에서 바뀐 본문을 바로 보이고 그 자리에서 확정한다. W1-4-3의 ‘고정한 version·버전 ID로만 확정’ 규칙을 그대로 지킨다 | B14.3 EP-RV-05, B14.13, DESIGN.md ‘반영 이후’ |
| RU-02 | AI 결과 중 **하나라도 무효면 결과 전체 실패** | 형식·개수·길이·위치 계산·겹침·서로게이트·금지 표현 중 하나라도 어기면 `FAILED`/`INVALID_AI_OUTPUT`, 검토·제안 행을 하나도 저장하지 않는다. 무효 제안만 빼고 저장하지 않는다 | 4.2·B13.5의 ‘결과 검증 실패는 전체 실패, 조용히 잘라 저장하지 않음’과 같다 | B14.5 결과 검증 |
| RU-03 | **빈 대체 문장 불허** | `replacementText`는 trim 후 1자 이상이며 `originalText`와 달라야 한다. 문장을 지워야 할 주장은 `factsToVerify`로 알린다 | B6.14 ‘원문·이유·대체 문장 모두’, ERD `replacement_text` NOT NULL, 3.7절에 빈 값 의미를 새로 만들지 않음 | B14.5, B14.5.1, ERD 4.14 |
| RU-04 | **보류한 제안의 명시적 반영 허용** | `DEFERRED` 제안도 사용자가 반영할 제안으로 고르고 EP-RV-05로 보내면 `APPLIED`가 된다. 보류를 먼저 풀 필요가 없다. 자동 반영은 없다 | 원본은 제안마다 적용·보류 버튼을 함께 둔다. 보류는 기록일 뿐 반영을 막는 상태가 아니다 | B14.3 EP-RV-05, DESIGN.md ‘선택’ |
| RU-05 | **W1 금지 표현·사실 보호 기준 유지**, 검토 전용 필드별 길이 상한 명시 | 금지 표현 목록은 W1 `GUARDED_TERMS`(B13.5, WU-04) 그대로, 사실 규칙은 B14.5. 길이 상한은 B14.5.1 표가 W2 검토 필드의 계약이며 B2.1(B부 일반)과 따로 적는다 | 생성과 검토가 같은 사실 보호선을 쓴다. 필드별 상한을 나눠 적어야 DTO·DB·프롬프트가 같은 값을 쓴다 | B14.5, B14.5.1 |
| RU-06 | **검토 진행 중에도 직접 확인·확정 허용** | 검토 작업이 PENDING·RUNNING이어도 5단계 확정(EP-WR-10)·‘이전으로’·4단계 편집을 막지 않는다. 늦게 끝난 검토는 저장만 되고 현재 글·확정 포인터·`confirmedAt`을 바꾸지 않는다 | 검토는 글을 바꾸지 않는 선택 기능이며 확정은 사용자 결정이다(B14.1 필수 여부). W1도 초안 생성 중 확정을 막지 않는다 | B14.6, B14.13, DESIGN.md ‘필수 아님’ |

남은 미결정 사항은 없다. 구현 중 데이터 의미·화면 범위를 바꾸는 새 질문이 생기면 RU-07부터 번호를 이어 이 절에 적는다.

### B14.13 확정과 비동기 결과 보호

| 조건 | 계약 |
| --- | --- |
| 반영 뒤 확정 버튼 | EP-RV-05 성공(201·반복 200) 순간 이전 확인 대상은 무효다. 새 현재 글을 EP-WR-03(문서)·D-ON-01(상품)로 다시 읽어 확인 대상(문서 ID·version·버전 ID·제목·본문)으로 고정하고 화면에 보인 뒤에만 확정 버튼을 켠다. 고정 전에는 확정 버튼이 꺼져 있고 키보드로도 요청을 보낼 수 없다(RU-01) |
| 재조회 실패 | 새 본문을 읽지 못했거나 읽은 문서가 반영 응답과 다르면(그 사이 다른 저장) **이전 확인 대상으로 확정 요청을 보내지 않는다**. 5단계에 ‘반영은 저장됐어요. 새 본문을 불러오지 못해 확정할 수 없어요.’와 ‘본문 단계로 돌아가기’를 보인다. 서버도 이전 버전의 확정을 409 `CURRENT_REVISION_CHANGED`(또는 `VERSION_CONFLICT`)로 거절한다 |
| 검토 진행 중 확정(RU-06) | 사용자가 확정해도 진행 중 검토 작업은 계속된다. 늦게 끝난 검토는 `content_review`·제안만 INSERT하며 문서의 current·confirmed 포인터, 문서 version, 어떤 버전의 `confirmed_at`도 바꾸지 않는다(B14.6, 결과 적용은 문서를 잠그지도 쓰지도 않음). 원문이 그대로 current면 그 검토는 반영 가능하고, 반영하면 확정본을 보존한 새 초안이 된다(사용자가 다시 확정할 때만 확정 포인터 이동) |
| 화면 이동·재접속 뒤 결과 확인 | (1) 같은 탭: sessionStorage 작업 추적 기록(`work-document-review:<문서 ID>`)으로 이어서 조회하고, 끝났는데 5단계가 아니면 작업 화면에 ‘v{번호} 검토가 끝났어요. 내용 확인 단계에서 볼 수 있어요.’를 보인다. (2) 5단계 진입(4단계 ‘내용 확인하기’, 확정 문서는 7단계 ‘본문 수정하기’ → 4단계 → 5단계): EP-RV-02 `contentRevisionId`=확인 대상 버전, `size=1`로 그 버전의 최신 검토를 읽어 보인다. (3) ‘검토 기록 보기’: EP-RV-02 전체 이력 → EP-RV-03. 작업 추적 기록이 없거나 다른 탭·기기여도 (2)·(3)으로 찾는다 |
| 오래된 검토의 반영 제한 | 원문이 current가 아니면(`isCurrentRevision=false`) 409 `CURRENT_REVISION_CHANGED`, 검토 뒤 근거가 바뀌었으면(`sourceChanged=true`) 409 `REVIEW_SOURCE_CHANGED`, 작업 상품이 바뀌었으면 409 `WORK_PRODUCT_CHANGED`. 화면은 이 세 조건에서 선택·반영을 끄고 이유를 보인다. 요약·정보·확인할 사실은 참고로 계속 보인다 |
| 반복 반영 응답의 표시 | 반복 200의 반영 버전이 지금 current가 아니면(`revision.isCurrent=false`) 화면은 그 버전을 현재 글·확인 대상으로 보이지 않고 EP-WR-03으로 최신 글을 읽어 4단계에 보인다(B14.3 4번) |

### B14.14 단계별 병합 호환성

**W1 기준의 문제**: 프론트(`00e17e6`)는 ContentRevision의 `sourceType`이 `AI_GENERATED`·`MANUAL_EDIT`가 아니면 응답 형식 오류로 본다. `REVIEW_APPLIED`가 현재 글·확정본·버전 목록 한 항목 어디에든 있으면 EP-WR-03·06·07·13을 쓰는 4·5·7단계와 버전 기록이 멈춘다. `REVIEW_APPLIED` 행은 W2-4(EP-RV-05)부터 만들 수 있다(W2-1의 팩터리만으로는 만드는 API가 없음). 서버의 W1 조회도 W2-2 확장 전에는 그 행에서 500이다(서버 쪽 확장은 W2-2-1, B14.15).

| 안 | 내용 | 장점 | 단점 |
| --- | --- | --- | --- |
| (가) **최소 프론트 응답 호환 선행** | W2-5A(검증·표시만, 새 API 호출 없음)를 W2-4보다 먼저 develop에 병합. 서버는 W2-2(W1 조회의 `REVIEW_APPLIED` 응답)를 W2-4보다 먼저 병합 | develop의 모든 시점에서 `REVIEW_APPLIED`가 생겨도 기존 화면이 동작한다. PR이 작고 검토하기 쉽다. W2-4를 전체 화면(W2-5B)이 끝날 때까지 묶어 두지 않는다 | PR이 하나 늘고, W2-5A는 서버에 없는 값을 모의 HTTP로 먼저 검증해야 한다(W2-2가 있으면 실서버로도 확인 가능) |
| (나) W2-4·W2-5 함께 병합 | 서버 반영 API와 화면 전체를 한 PR(또는 같은 시점)로 병합 | 병합 순서 관리가 단순하다 | PR이 크고 W2-4 병합이 화면 완성까지 늦어진다. 함께 병합하기 전 개발 DB·다른 브랜치에서 API로 반영하면 develop 화면이 멈추는 기간이 생길 수 있다. 문제가 생기면 되돌릴 범위가 크다 |

**추천 병합 순서(계약)**: W2-1 → W2-2 → W2-5A → W2-3 → W2-4 → W2-5B → W2-6. W2-3과 W2-5A의 순서는 바꿔도 된다(서로 독립). 원칙은 두 가지다: ① `REVIEW_APPLIED`를 **읽는** 서버(W2-2)·프론트(W2-5A) 호환이 그것을 **만드는** W2-4보다 먼저 develop에 있다. ② W2-4가 병합된 뒤 W2-5B 전까지 develop 화면에는 검토 기능이 없을 뿐, 기존 W1 흐름과 `REVIEW_APPLIED` 표시는 동작한다. 각 병합 전 W1 회귀(모의 HTTP·격리 실서버, mock 제공자)를 다시 실행한다. 병합은 사용자가 요청할 때만 한다.

### B14.15 구현 상태

이 절은 실행 결과 기록이며 B14.1~B14.14의 계약을 바꾸지 않는다(병합 순서는 B14.14 그대로).

**W2-1 Flyway·Entity·Repository**(2026-11-30, `feat/api-content-review-foundation`, 기준 `origin/develop` `2dfa86e`, **develop 병합 전**; 커밋 `6d6b8a7`·`99ed0b4`·`6331174`와 W2-1-4 테스트·검증 보강):

- `db/migration/V9__create_content_reviews.sql`: ERD 4.13·4.14의 `content_review`·`content_review_suggestion`(컬럼, PK, `uq_content_review_ai_job`, `uq_content_review_suggestion_review_no`, FK 4개 RESTRICT/RESTRICT, 제안 CHECK 5개). V1~V8은 바꾸지 않았다.
- `coaching/entity/ContentReview`(INSERT 뒤 변경 없음)·`ContentReviewSuggestion`(PENDING ↔ DEFERRED, PENDING·DEFERRED → APPLIED, `@Version`)·`SuggestionDecision`.
- `coaching/repository/ContentReviewRepository`(단건·`ai_job_id` 조회, 문서 범위 이력 `findPageByDocumentId`: 버전 선택 필터, 생성 시각·검토 ID 내림차순, 목록과 같은 조건의 count)·`ContentReviewSuggestionRepository`(검토별 순번 정렬, 검토 소속 단건·집합 조회, 제안 수 단건·일괄 집계, 같은 반영 버전 집합, `findByIdForUpdate`: 제안 PK 한 행 `PESSIMISTIC_WRITE`)·`ContentReviewSuggestionCount`.
- writing 확장(B14.9): `ContentRevision.reviewApplied` 팩터리(`REVIEW_APPLIED`, `ai_job_id` NULL), `ContentDocument.moveCurrent`·`confirmCurrent`의 `REVIEW_APPLIED` 허용(확정 포인터·`confirmed_at` 최초 1회 유지).
- 테스트 정리: `support/IsolatedRows.deleteResults`와 수동 정리 스크립트 `docs/verification/server-choices/reset-isolated.js`가 제안 → 검토를 먼저 지운다(18개 문장이 `IsolatedRows.deleteAll` 순서와 같음).
- **아직 없는 것**: EP-RV-01~05 라우트·DTO·Service·Controller, `CONTENT_REVIEW` 접수·작업 실행·mock/BAZE 검토 제공자, 반영 API(`REVIEW_APPLIED` 행을 만드는 API 없음), W1 조회의 `REVIEW_APPLIED` 응답 확장(W2-2), 프론트(W2-5A·W2-5B). 다음 작업은 W2-2다.

검증(격리 MySQL 8.0.44, mock 제공자, **실제 외부 AI 호출 0회**; 관찰 결과이며 모든 실행 순서의 보장은 아니다):

- `test`(DB 없음) 819건: 818 PASS, 1 SKIP(`ProductImageFilesTest` 심볼릭 링크 사례, Windows 권한 환경 제한). W2-1 단위 테스트: `ContentReviewTest` 16, `ContentReviewSuggestionTest` 22, `ContentReviewRepositoryQueryTest` 1, `ProductDescriptionRevisionTest` 23.
- `integrationTest` 446건: 일반 실행 439 PASS, 7 SKIP(아래 일회성 두 클래스, 전용 URL이 없으면 건너뜀). W2-1 DB 검증: `ContentReviewSchemaMysqlTest` 5(필수 값·부모 FK·작업 UNIQUE, 검토별 순번 1~3과 4번째 거절, 위치·decision·`decided_at`·version CHECK, FK RESTRICT, 메타데이터가 ERD와 일치; ERD-13·55~57·61), `ContentReviewPersistenceMysqlTest` 3(왕복·전이, 낙관적 잠금으로 오래된 트랜잭션 거절), `ContentReviewRepositoriesMysqlTest` 6(문서 범위 이력·정렬·필터 count, 소속 조회, 같은 제안 잠금은 앞 트랜잭션 커밋까지 대기, 잠금 SQL은 PK 한 행만 잠금), `ReviewAppliedRevisionMysqlTest` 1(반영 버전이 현재 글이 되어도 확정 포인터·이전 확정본의 `confirmed_at`·과거 버전 보존, 재확정은 최초 시각 유지; ERD-60의 포인터 부분), `IsolatedRowsMysqlTest` 2, `ProductDescriptionDocumentMysqlTest`(V1~V9 이력·체크섬).
- 별도 실행한 일회성 테스트(스키마를 다시 쓰지 않으므로 반복하지 않음): ① 독립 V8 → V9 업그레이드 `FlywayV9UpgradeMysqlTest` 1건 PASS(2026-11-30 13:34, 대상 `ax_coaching_flyway_empty_test`: V8까지 저장된 업무 행·정의 불변, V9 1건 적용, 이 스키마는 증거로 보존). 이 테스트는 W2-1-4-R2에서 대상 이름을 같은 값의 상수(`V8_INSTALLED_SCHEMA`)로 바꾸기 **전에** 실행했다. ② 빈 스키마 신규 설치 `FlywayEmptySchemaServerMysqlTest` 6건 PASS(2026-11-30 15:22, 관리자가 새로 만든 `ax_coaching_flyway_fresh_test`: 별도 JVM 서버가 V1~V9를 순서대로 적용하고 Hibernate `validate`로 시작, 증분 적용 격리 스키마와 테이블 16·컬럼 209·인덱스 열 94·CHECK 61·FK 26 일치, 시작 초기화, 기존 HTTP 상품·작업·mock AI 초안·편집·확정 흐름, 재시작·`migrate` 실행 0건, 격리 스키마 이력·행 불변). 일반 실행과 합치면 통합 446건 모두 PASS(439 + 7).
- B14.14 병합 전 W1 회귀(2026-11-30, 같은 작업 트리, 프론트 코드 변경 없음): 모의 HTTP `verify`·`verify-editor`·`verify-generation`·`verify-results`·`verify-confirm`·`verify-export` 6개 PASS. 격리 실서버(서버 jar, `AI_PROVIDER=mock`, 실제 `.env`를 읽지 않는 실행 폴더, 격리 DB): 선행 `server-products/live.cjs --with-work` 뒤 `live`·`live-editor`·`live-export`·`live-flow`·`live-generation`·`live-results`·`live-confirm`·`live-zoom` 8개 PASS. `live-zoom`은 첫 실행에서 세 번째 크기(320×256, 배율 4)의 4단계 제목 대기가 20초 시간 초과로 1회 실패했고(서버 오류 로그 없음, 같은 화면은 진단에서 0.4초 안에 표시), 같은 서버로 다시 실행해 세 크기 모두 PASS했다. 실행 뒤 `ai_job` 34건 모두 mock·토큰 기록 없음, `content_review`·`REVIEW_APPLIED` 0행. `live-baze.cjs`(실제 BAZE)는 실행하지 않았다.
- 남은 검증: ERD-58·59·62(결과 적용·반영 롤백, 동시 반영 직렬화)와 B14.10 시나리오는 서비스·API가 생기는 W2-3·W2-4에서 확인한다.

W2-1은 PR #34로 develop에 병합됐다(`90eaf14`, 2026-12-01 확인).

**W2-2-1 W1 서버 응답의 `REVIEW_APPLIED` 호환**(2026-12-01, `feat/api-content-review-query`, 기준 `origin/develop` `90eaf14`, 커밋 `493f4f3`, **develop 병합 전**; W2-2의 첫 부분, EP-RV-02·03과 coaching 조회 계약은 아직 없음):

- `writing/dto/ContentRevisionResponse`: 허용 유형에 `REVIEW_APPLIED` 추가. `aiJobId`·`sourceChanged`는 `MANUAL_EDIT`와 같이 둘 다 null이어야 하며(값이 있으면 데이터 불일치 500), `COMPOSED` 거절·응답 필드·`isCurrent`·`isLatestConfirmed` 판정은 그대로.
- `writing/service/ProductDescriptionSourceChanges`: `REVIEW_APPLIED`는 null. 작업 ID는 `AI_GENERATED`에서만 모으므로 `MANUAL_EDIT`·`REVIEW_APPLIED`만 있으면 작업 조회·현재 입력 해시 계산을 하지 않고, 섞여 있어도 AI 초안 작업만 한 번 조회·현재 입력 한 번 계산. `COMPOSED`·평가하지 않은 AI 초안은 계속 오류.
- `ProductDescriptionService`(EP-WR-08 no-op·201, EP-WR-09 `REVISION_NOT_AI_GENERATED`, EP-WR-10 확정)는 바꾸지 않았다: 기존 코드로 충족됨을 아래 테스트로 확인.
- 검증(격리 MySQL 8.0.44, mock 제공자, **실제 외부 AI 호출 0회**, 스키마·마이그레이션 변경 없음): `test` 824건 823 PASS·1 SKIP(`ProductImageFilesTest`, 앞과 같은 이유). 추가 단위 테스트 `ProductDescriptionDtoTest` 2건(반영 버전의 명시적 null 직렬화·현재/확정 포인터)과 기존 2건 보강(`COMPOSED`만 거절, 반영 버전의 `sourceChanged`·작업 ID 불일치 거절), `ProductDescriptionSourceChangesTest` 3건(반영 버전만이면 조회 0회, AI 초안과 혼재 시 AI 작업만 1회 조회, `COMPOSED` 오류 유지). `integrationTest` 448건 441 PASS·7 SKIP(일회성 Flyway 두 클래스, 전용 URL 미설정으로 건너뜀, 다시 실행하지 않음). 신규 `ReviewAppliedCompatibilityApiMysqlTest` 2건(MockMvc 전체 계층): 반영 버전이 현재 글·확정본·목록 항목일 때 EP-WR-03·13·07·06(`confirmedOnly`·페이지 포함) 200, 네 유형 혼재 목록의 `sourceChanged`(AI 초안만 근거 변경 반영), EP-WR-09 409 → 422 순서와 무변경, EP-WR-08 no-op 200(응답 `revision`=반영 버전)·201 `MANUAL_EDIT`, EP-WR-10 확정·반복 200·과거 확정본 `confirmed_at` 보존, 작업 ID가 저장된 반영 버전·소개글의 `COMPOSED` 행은 500 `INTERNAL_ERROR`(내부 메시지 미노출, 쓰기 없음). 이 확장 전 코드로 같은 테스트를 돌리면 첫 테스트가 200 대신 500으로 실패했다.
- 남은 일: W2-2의 EP-RV-02·03(coaching DTO·조회 서비스·컨트롤러, writing 좁은 조회 계약), W1 브라우저 전체 회귀(W2-2 최종 단계), 프론트 응답 호환(W2-5A).

**W2-2-2 검토 조회 DTO·query 검증**(2026-12-01, `feat/api-content-review-query`, 기준 `origin/develop` `90eaf14` + W2-2-1 커밋 `493f4f3`, 커밋 `d90e2e4`, **develop 병합 전**; DTO 계층만, 조회 Service·Controller·라우트는 아직 없음):

- `coaching/dto/ContentReviewResponse`: B14.4 ContentReview(W2) 13개 필드. ID 10진 문자열, `sourceRevisionNo`·`suggestionCount` JSON 정수, `missingInformation`·`factsToVerify` 명시적 null, 시각 UTC 6자리, 저장 문구 그대로. `contentDocumentId`·`sourceRevisionNo`는 서비스가 넘긴 원문 버전에서 옮겨 적고, 파생값(`suggestionCount` 0~3·`simulated`·`isCurrentRevision`·`sourceChanged`)은 서비스가 계산한 `Derived`를 그대로 쓴다(DTO는 DB 조회·파생 계산 없음). 원문이 검토의 버전이 아니거나 저장 전·문서 없음·`COMPOSED`면 `IllegalStateException`(500).
- `coaching/dto/ContentReviewSuggestionResponse`: B14.4 14개 필드. ID·`version` 10진 문자열, 순번·위치 JSON 정수(0 기반 UTF-16, 끝 제외, 저장값 그대로), `appliedRevisionId`·`decidedAt` 명시적 null. 결정별 조합(PENDING: 둘 다 null, DEFERRED: 시각만, APPLIED: 둘 다)·순번 1~3·`0 ≤ start < end`·저장 행 여부를 확인하고 위반은 500(문구에 원문 없음). ‘반영 가능’ 필드 없음.
- `coaching/dto/ReviewDetailResponse`: `{review, sourceRevision, suggestions}`. `sourceRevision`은 W1 `ContentRevisionResponse` 재사용. 생성자가 소속(원문 버전 ID·문서 ID·번호), `isCurrentRevision` = `sourceRevision.isCurrent`, 제안 수 = `suggestionCount`, 제안의 검토 ID, 순번 오름차순·중복 없음을 확인하고(다시 정렬하지 않음) 목록을 변경 불가 복사본으로 고정한다. 제안 0개는 `[]`.
- `coaching/dto/ReviewListQuery`: EP-RV-02 `page`(0)·`size`(20, 1~100)·`contentRevisionId?`. 판정 순서는 EP-WR-06과 같다: 알 수 없는·반복 파라미터 400 → `contentRevisionId` 형식 400(`DecimalStrings.id`: `0`·선행 0·부호·공백·빈 값·Long 초과) → page·size 형식 400 → 범위 422 → 시작 위치 422(공통 `ListQueryParameters` 재사용). 문서 소속 404는 W2-2-3 서비스 몫.
- 기존 W1 DTO·`ListQueryParameters`·Entity·Repository·마이그레이션은 바꾸지 않았다.
- 검증(DB 없음, 실제 외부 AI 호출 0회): `test` 843건 842 PASS·1 SKIP(`ProductImageFilesTest`, 앞과 같은 이유). 신규 `ContentReviewDtoTest` 11건(필드·타입·명시적 null, 파생값 조합과 제안 수 0·3·범위 밖 거절, 세 원문 유형, 원문 불일치 거절, 결정 세 가지 응답, 결정 조합·순번·위치 위반 거절, 상세 제안 0·3개, W1 원문 형태, 상세 부분 불일치 거절)·`ReviewListQueryTest` 8건(기본값·경계, 시작 위치 상한, 형식 400, 범위 422, ID 형식 400, 알 수 없는·반복 400, 혼재 시 판정 순서, page·size 결과가 EP-WR-06 파서와 같음). `compileJava`·`bootJar`·`git diff --check` 통과. DB 코드 변경이 없어 `integrationTest`·브라우저 회귀는 최종 통합 단계로 미뤘다.

**W2-2-3 writing 좁은 읽기 계약·검토 스냅샷 읽기·검토 조회 서비스**(2026-12-01, `feat/api-content-review-query`, 기준 `origin/develop` `90eaf14` + 커밋 `493f4f3`·`d90e2e4`, 작성 시점 커밋 전 → 이후 커밋 `cfce813`, **develop 병합 전**; Controller·라우트는 W2-2-4):

- writing(B14.8 좁은 계약): `writing/service/ProductDescriptionReviewSupport`(읽기 전용, 모든 메서드 호출자 트랜잭션 `MANDATORY`) — W1 문서 일반 조회·자격(EP-WR-03과 같은 조건, 아니면 404), 버전의 문서 소속(아니면 404), 버전 ID로 소속 문서 ID, 한 문서의 여러 버전 일괄 조회, 현재 입력 해시(B13.5), W1 `ContentRevisionResponse` 만들기. 잠금·쓰기 계약은 W2-4. `ContentRevisionRepository`에 일반 조회 두 개 추가(`findAllByIdInAndDocumentId`, `findDocumentIdById`; 기존 쿼리·정렬 불변). `ProductDescriptionSnapshot`의 `sources` 읽기·직렬화를 공개 정적 메서드(`readSources`·`sourcesJson`)로 분리(W1 동작 불변), `ProductDescriptionSourceChanges.of`에 이미 계산한 현재 입력 해시를 받는 형태 추가(같은 요청에서 해시 한 번).
- coaching: `coaching/service/ContentReviewSnapshot`(B14.5 스키마 1). **W2-3에서 앞당긴 범위**: 엄격 읽기(중복 키·뒤따르는 토큰·추가·누락 키 거절, 목적·스키마, ID·version·번호·문자열 형식, 원문 유형 3종, `target.contentRevisionId` = `text.revisionId`, 대상 상품·작업 = 출처), 출처 값으로 `inputHash` 재계산 대조(원문 `text`는 해시에 넣지 않음), 정규 JSON 직렬화와 그 UTF-8 256 KiB 상한(저장 문자열은 MySQL JSON 컬럼이라 공백·키 순서가 바뀌어 돌아오므로 정규 형태로 잰다). 이유: EP-RV-02·03의 `sourceChanged`와 검토·작업·원문 관계 확인에 필요하다. 접수용 생성(EP-RV-01)·제공자·프롬프트·결과 검증·작업 실행은 W2-3에 남는다.
- `coaching/service/ContentReviewQueryService`: `reviewPage(documentId, ReviewListQuery)`·`reviewDetail(reviewId)`. 공개 메서드마다 새 읽기 전용 트랜잭션 하나(`REQUIRES_NEW`·read-only, MySQL 기본 REPEATABLE READ; W1 읽기와 같은 방식). 이력: 문서 404 → 필터 소속 404 → 저장소 페이지 → 빈 페이지면 끝 → 원문·작업·제안 수 일괄 → 스냅샷 전부 검증 → 현재 입력 해시 한 번 → 파생값. 상세: 검토 404 → 원문의 문서가 W1 문서인지(아니면 404) → 원문·작업 → 스냅샷 검증 → 제안 목록(그 크기가 `suggestionCount`, count 쿼리 없음) → 현재 입력 해시 한 번(검토 `sourceChanged`와 원문 AI 초안 `sourceChanged`가 같은 값을 비교 기준으로 씀) → 조립. 작업 목적 `CONTENT_REVIEW`·`SUCCEEDED`·스냅샷 스키마 기록·스냅샷 대상(원문·문서·작업·상품)·작업 행 상품·원문 사본(번호·유형·제목·본문)이 맞지 않으면 500(`IllegalStateException`, 문구에 ID만). 작업 상품이 바뀐 문서·과거 원문의 검토도 읽는다. 새 ErrorCode 없음.
- 검증(격리 MySQL 8.0.44, mock 제공자 설정·작업 실행기 꺼짐, **실제 외부 AI 호출 0회**; 외부 제공자 이름(`baze`)은 `simulated=false` 확인용 합성 작업 행에만 쓰고 실행하지 않음; 스키마·마이그레이션 변경 없음):
  - `test` 859건 858 PASS·1 SKIP(`ProductImageFilesTest`, 앞과 같은 이유). 신규 `ContentReviewSnapshotTest` 10건(정상·왕복, 공백·키 순서가 바뀐 저장 문자열, 원문 유형, 스키마·목적, 대상·원문·출처 불일치, 해시·출처 값 변조, 추가·누락 키, 중복 키·뒤 토큰, 형식 오류, 정규 형태 256 KiB 경계(정확히 256 KiB 통과·1바이트 초과 거절)), `ContentReviewQueryServiceTest` 6건(빈 페이지에서 다른 조회 없음, 일괄 조회 각 1회·현재 해시 1회·집계 없는 제안 수 0, 문서→필터 판정 순서, 데이터 불일치 9종 500·그때 현재 입력 미조회, 상세 count 없음·해시 1회, 상세 404·원문 없음 500). 기존 `ProductDescriptionSnapshotTest`·`ProductDescriptionSourceChangesTest` 통과.
  - `integrationTest` 455건 448 PASS·7 SKIP(일회성 Flyway 두 클래스, 전용 URL 미설정, 다시 실행하지 않음). 신규 `ContentReviewQueryServiceMysqlTest` 7건: W1 밖 문서·다른 문서·없는 버전 필터·W1 밖 원문의 검토 404, 고정 정렬(같은 시각은 ID 내림차순)·페이지 경계·범위 밖 빈 페이지의 실제 합계·필터와 count 일치·size 100·다른 문서 검토 제외, 파생값(제안 수 0·1·3, mock/합성 외부 제공자, current 이동 시 `isCurrentRevision`만 변경, 상품·공방·작업 근거 변경과 복구, 관리 값만 바뀌면 불변), 상세(PENDING·DEFERRED·APPLIED 제안 순서, 검토와 원문 AI 초안의 `sourceChanged`가 서로 다름, 반영 버전 원문 null, 제안 0개 `[]`, 작업 상품 변경 뒤에도 같은 응답), 실제 SQL(이력 검토 2건·6건 모두 9문장, 빈 페이지 2문장, 상세 10문장이며 제안 수와 무관, 작업·제안 집계·상품 각 1회), 한 읽기 전용 스냅샷(서비스 도중 다른 스레드가 소재 변경·새 현재 글을 커밋해도 그 응답은 첫 읽기 시점, 다음 호출에서 반영), 조회 전후 행 불변과 손상(작업 목적·상태·스냅샷 목적·출처 값·대상 문서·작업 상품, 생성 작업을 가리키는 검토) 시 500.
  - 관찰: 이 테스트의 첫 구성은 전용 빈(`@Primary`)으로 Spring 문맥을 하나 더 만들었고, 전체 실행에서 격리 MySQL `max_connections`(151)를 넘겨(`Max_used_connections` 152) 기존 `ProductDescriptionRevisionServiceMysqlTest`의 잠금 대기 8건이 연결을 얻지 못해 실패했다(단독 실행은 18건 통과). 끼워 넣기를 `RecordingStatementInspector.beforeFirst`(테스트 지원, 추가만)로 옮기고 문맥 설정을 `ContentReviewRepositoriesMysqlTest`와 같게 해 문맥을 공유하도록 고친 뒤 전체 실행이 통과했다(새 연결 한도 오류 0).
  - `compileJava`·`bootJar`·`git diff --check` 통과. W1 브라우저 전체 회귀는 W2-2-5.

**W2-2-4 검토 조회 Controller·HTTP 검증**(2026-12-01, `feat/api-content-review-query`, 기준 `origin/develop` `90eaf14` + 커밋 `493f4f3`·`d90e2e4`·`cfce813`(W2-2-3), 작성 시점 커밋 전 → 이후 커밋 `accad24`, **develop 병합 전**):

- `coaching/controller/ContentReviewController`: **EP-RV-02 `GET /api/documents/{documentId}/reviews`·EP-RV-03 `GET /api/reviews/{reviewId}` 라우트 등록**(B14.3). 경로 ID는 문자열로 받아 `DecimalStrings.id`(형식 오류 400), 이력 query는 `HttpServletRequest#getParameterMap()`을 `ReviewListQuery.parse`에 넘긴다(Spring 숫자 변환 없음). 요청마다 `ContentReviewQueryService` 한 번 호출, `ApiSuccess`(`meta.replayed=false`)·`PageResponse` 재사용. 판정 순서: 경로 ID 400 → query(알 수 없는·반복 400 → `contentRevisionId` 형식 400 → page·size 형식 400 → 범위 422 → 시작 위치 422) → 서비스(문서 404 → 필터 버전 404 / 검토 404 → W1 문서 404). 업무 판정·트랜잭션·저장소 호출은 컨트롤러에 없고 오류는 기존 전역 처리기가 공통 envelope로 바꾼다(데이터 불일치는 일반 문구 500). 같은 경로의 다른 메서드(EP-RV-01 POST, EP-RV-04·05)는 아직 등록하지 않아 404다. 서비스·DTO·스냅샷·저장소·마이그레이션·W1 컨트롤러는 바꾸지 않았고 새 ErrorCode·envelope 없음.
- 검증(격리 MySQL 8.0.44, `ai.provider=mock`·작업 실행기 꺼짐, **실제 외부 AI 호출 0회**, 스키마·마이그레이션 변경 없음, 개발 DB 접근 없음):
  - `test` 869건 868 PASS·1 SKIP(`ProductImageFilesTest`, 앞과 같은 이유). 신규 `ContentReviewControllerTest` 10건(DB 없는 standalone MockMvc: 기본·지정 query 전달과 서비스 1회 호출, size 100, 빈·범위 밖 페이지, 형식 400·알 수 없는·반복 400·범위 422·시작 위치 경계 200/초과 422·혼재 시 형식 우선, 경로 ID 400(query보다 먼저), 상세 전체 필드·명시적 null·제안 0개 `[]`, 서비스 404·503·500 공통 envelope와 내부 문구 미노출, 미등록 메서드 404, 잘못된 요청에서 서비스 미호출).
  - `integrationTest` 461건 454 PASS·7 SKIP(일회성 Flyway 두 클래스, 전용 URL 미설정, 다시 실행하지 않음). 신규 `ContentReviewApiMysqlTest` 5건(서블릿 → 컨트롤러 → 서비스 → MySQL): 빈 문서·검토 없는 문서 200 `items: []`, 같은 시각 ID 내림차순·페이지 경계·범위 밖 실제 합계, 원문 필터 합계, 다른 문서 검토 제외, 항목 13필드 순서·타입; 없는 문서·문답 결과 문서·다른 문서/없는 버전/결과 버전 필터 404, 경로·query 400·422와 판정 순서(범위 422가 문서 404보다 먼저); 상세 세 부분 전체 필드(검토 13·W1 원문 12·제안 14), 제안 0·1·3개와 PENDING·DEFERRED·APPLIED, 원문 `AI_GENERATED`·`REVIEW_APPLIED`·`MANUAL_EDIT`, 현재·과거 글, 검토와 원문의 `sourceChanged` 독립성, 작업 상품 변경 뒤 같은 응답, 없는·W1 밖 검토 404; `simulated`·`isCurrentRevision`·`sourceChanged` 전환; 스냅샷 손상(목적·출처 값·대상 문서)·작업 상품 불일치·**원문 사본(본문·제목·번호·유형) 불일치**·생성 작업을 가리키는 검토는 이력·상세 모두 500 `INTERNAL_ERROR`(내부 문구·원문·작가 값 미노출), 정상·오류 조회 전후 행 불변. Spring 문맥 설정은 기존 MockMvc API 테스트와 같아 새 문맥을 만들지 않았다.
  - W2-2-3 추가 확인: `ContentReviewQueryServiceMysqlTest`에 1건 추가(8건 PASS). size 100 페이지를 검토 100건으로 채워도 검토 수에 비례하는 SQL은 없다(작업·제안 집계·상품 각 1회). 실행 문장은 덜 찬 첫 페이지 9개, 꽉 찬 페이지 10개이며 차이는 합계 count 한 문장뿐이다(Spring Data는 첫 페이지가 다 차지 않으면 count를 생략; W2-2-3의 ‘9문장’ 기록은 덜 찬 페이지 기준).
  - 원문 사본 대조(계약 확인): B14.5대로 스냅샷 `text`는 `inputHash` 대상이 아니므로, 사본만 바꾼 스냅샷은 엄격 읽기·해시 재계산을 통과한다(테스트에서 확인). 그래서 해시 일치가 원문 일치를 보장하지 않으며, 서비스가 사본의 번호·유형·제목·본문을 저장된 원문 버전과 대조해 어긋나면 500으로 막는다(W2-2-3 구현, 이번 HTTP 테스트로 확인). 계약 위반은 발견하지 못했다.
  - `compileJava`·`bootJar`·`git diff --check` 통과.
- 환경 위험(관찰): 전체 `integrationTest` 동안 격리 MySQL `Max_used_connections`가 150(`max_connections` 151)까지 올랐다(연결 한도 오류 0, 실패 0). Spring 테스트 문맥 15개가 캐시에 남고 각 Hikari 풀이 기본 10개 연결을 유지하기 때문이다. 이번 작업은 문맥을 늘리지 않았지만(새 HTTP 테스트는 기존 MockMvc 문맥 재사용), 다음에 문맥이 하나 더 생기면 W2-2-3 첫 구성 때처럼 한도를 넘을 수 있다. MySQL·풀 설정은 바꾸지 않았다(새 통합 테스트는 기존 문맥 설정을 재사용해야 한다).
- 남은 일(W2-2-5): W1 브라우저 전체 회귀, API.md 머리말·AGENTS.md·ERD.md·DESIGN.md 현황 정합화(머리말의 ‘EP-RV-01~05 미구현’은 이 브랜치에서 EP-RV-02·03 구현으로 바뀜). W2-3 접수(EP-RV-01) 전 확인할 것: `ContentReviewSnapshot`의 정규 JSON 256 KiB 상한은 읽기·직렬화에 구현돼 있으나 접수 때 422 `INPUT_TOO_LARGE`로 판정하는 경로(50,000자 가까운 본문)는 아직 없으므로 W2-3에서 접수 전 검사와 경계 테스트를 붙인다.

**W2-2-5 W2-2 최종 통합·회귀 검증·문서 정합화**(2026-12-01, `feat/api-content-review-query`, 기준 `origin/develop` `90eaf14`, 검증 시작 HEAD `accad24`, 이 단계의 변경은 AGENTS.md·API.md·ERD.md·DESIGN.md 네 문서뿐). 아래는 작업 당시 기록이다. 이후 W2-2는 PR #35로 develop에 병합됐다(`b52577e`).

- W2-2 전체(기준 대비 24개 파일, 커밋 `493f4f3` → `d90e2e4` → `cfce813` → `accad24`): ① W1 서버 응답의 `REVIEW_APPLIED` 호환(`ContentRevisionResponse`·`ProductDescriptionSourceChanges`; `aiJobId`·`sourceChanged` null, EP-WR-09는 `AI_GENERATED`만, 확정본·최초 확정 시각 보존) ② coaching 조회 DTO(`ContentReviewResponse`·`ContentReviewSuggestionResponse`·`ReviewDetailResponse`)와 `ReviewListQuery` ③ writing 좁은 읽기 계약 `ProductDescriptionReviewSupport`, `ContentReviewSnapshot`(엄격 읽기·해시 재계산·정규 JSON 256 KiB; **W2-3에서 앞당긴 읽기·검증 기반**), `ContentReviewQueryService`(한 읽기 전용 REPEATABLE READ 스냅샷, 원문·작업·제안 수 일괄 조회, 원문 사본 대조, 불일치 500, 쓰기 없음) ④ `ContentReviewController`(EP-RV-02·03). 그 밖의 W2 라우트(EP-RV-01·04·05)는 등록하지 않았다. 새 ErrorCode·envelope·마이그레이션 없음(V1~V9 그대로).
- 백엔드 검증의 유효성: W2-2-4의 전체 실행(`test` 869건 868 PASS·1 SKIP, `integrationTest` 461건 454 PASS·7 SKIP, 실패 0; `compileJava`·`bootJar`·`git diff --check` 통과; 2026-12-01 16:2x)은 커밋 `accad24`와 같은 Java 소스로 돌렸다(그 뒤 바뀐 것은 새 파일 세 개의 줄바꿈 정규화와 API.md 문장뿐이며, `compileJava`·`bootJar`가 UP-TO-DATE로 같은 입력임을 확인). 이 단계에서는 Java를 바꾸지 않았으므로 전체 테스트를 다시 돌리지 않았다.
- **W1 브라우저 회귀**(B14.14, 이 단계에서 직접 실행, 프론트 코드 변경 없음, playwright-core 1.64.1·Chromium 1248, Vite `127.0.0.1:5187`): 모의 HTTP `verify`·`verify-editor`·`verify-generation`·`verify-results`·`verify-confirm`·`verify-export` **6개 모두 첫 실행 PASS**. 격리 실서버(이 브랜치 소스의 서버 jar, `AI_PROVIDER=mock`, 빈 `.env`만 있는 임시 실행 폴더라 실제 `.env`를 읽지 않음, 환경의 AI·DB 변수 제거, `ax_coaching_isolated_test` 확인 뒤 기동, 빈 전용 사진 폴더): 선행 `server-products/live.cjs --isolated --with-work` PASS(10단계, 문답·상품·사진·작업) 뒤 서버 A(`--ai.mock-delay=PT2S --ai.rate-limit=200`)로 `live`·`live-editor`·`live-export`·`live-flow`·`live-zoom`, 서버 B(`--ai.mock-delay=PT3S --ai.rate-limit=200 --ai.max-running=1`)로 `live-generation`·`live-results`·`live-confirm` **8개 모두 첫 실행 PASS**. W2-1에서 첫 실행에 시간 초과가 났던 `live-zoom`은 이번에 재발하지 않았다(20초). 실행 뒤 격리 DB: `ai_job` 32건 모두 `provider='mock'`·토큰 기록 없음(목적별 ONBOARDING_DIRECTION 1·BRAND_LAYER 7·DESIGN_ITEM 5·PRODUCT_DESCRIPTION 성공 17·중단 2), `content_review` 0행, `REVIEW_APPLIED` 버전 0행, W1 문서 23개(확정 13개). 두 서버 로그에 ERROR 없음. `live-baze.cjs`(실제 BAZE)는 실행하지 않았다.
- 이 회귀는 기존 W1 화면이 W2-2 서버에서 그대로 동작함을 확인한 것이다. 프론트는 아직 `REVIEW_APPLIED` 응답을 받지 않으며(그 호환은 W2-5A), 업무 API로 `REVIEW_APPLIED` 행을 만드는 경로(EP-RV-05)는 W2-4다. 그래서 B14.14 순서(W2-1 → W2-2 → W2-5A → W2-3 → W2-4 → W2-5B → W2-6)대로 W2-2를 develop에 병합해도 기존 화면이 반영 버전을 만날 수 없고, W2-5A를 W2-4보다 먼저 병합해야 한다는 조건은 그대로다.
- 연결 한도(관찰, 설정 변경 없음): `Max_used_connections` 150 / `max_connections` 151은 W2-2-4 전체 `integrationTest`의 과거 최대값이다(테스트 문맥 15개 × Hikari 기본 10). 이번 브라우저 회귀에서는 서버를 한 번에 하나만 띄웠고, 실행 직후 확인한 현재 연결(`Threads_connected`)은 11개, 서버 종료 뒤 1개였으며 한도 오류(`Connection_errors_max_connections`)는 0이다. 테스트 전용 연결 풀 조정은 W2-2 병합 뒤 별도 작업 후보다.
- 남은 일: **다음 작업 W2-5A**(프론트 `REVIEW_APPLIED` 응답 호환: `productDescriptions.js` 검증, 버전 기록·편집 칸·확인 단계 출처 표시). W2-3: EP-RV-01 접수(문서 잠금·현재 글·멱등 키·공통 AI 접수 게이트), 접수 때 정규 스냅샷 256 KiB 초과를 **422 `INPUT_TOO_LARGE`**로 거절하는 검사와 경계 테스트, `CONTENT_REVIEW` 작업 실행·mock/BAZE 검토 제공자·결과 검증·저장. W2-4: EP-RV-04·05. W2-5B: 검토 화면. W2-6: 승인 범위의 실제 BAZE 검토 호출.

**W2-5A 프론트 응답 호환 및 최종 검증**(2026-12-01, `feat/frontend-review-applied-compatibility`, 기준 `origin/develop` `b52577e`, 선행 `db7b6e8`·`f74d835`). 작업 브랜치에서 완료했고 develop 병합 전이다.

- `REVIEW_APPLIED`를 W1의 상세·목록·저장 no-op·확정 응답에서 받는다. `aiJobId`·`sourceChanged`는 명시적 JSON `null`을 요구한다. 4단계 현재 글·확정본, 5단계 확인 대상, 7단계 확정본과 전체·확정 이력에 ‘검토 제안 반영’을 표시한다. 4·5단계에서 이 유형의 글을 보고 있거나 반영 버전 상세를 열면 바뀐 문장의 사실 확인을 안내한다. 상세는 읽기 전용이며 `AI_GENERATED`만 초안으로 선택할 수 있다. W1 저장·확정·내보내기 계약을 사용한다.
- 정적 검증은 `npm run lint`, `npm run build`, `bootJar`, `git diff --check`가 통과했다. 500 kB 청크 경고는 기준 SHA의 빌드에서도 재현됐다. 백엔드 운영 코드·Flyway V1~V9·의존성 변경은 없다. 기존 `ReviewAppliedCompatibilityApiMysqlTest` 2건을 다시 실행해 통과했다.
- 모의 HTTP는 `verify-review-applied.cjs` 종료 코드 0 및 `PASS` 출력 21줄을 기록했다(캡처 출력 `SHOTS` 1줄 별도). 기존 W1 6개는 최종 모두 종료 코드 0이며 `PASS` 출력은 `verify` 5·`verify-editor` 13·`verify-generation` 15·`verify-results` 17·`verify-confirm` 29·`verify-export` 22, 합계 101줄이다. `verify-export` 첫 실행은 `pdftotext`가 PATH에 없어 종료 코드 1이었다. 설치된 Git의 `pdftotext`를 이번 프로세스의 PATH에 추가한 뒤 기존 단언 그대로 통과했다.
- 격리 실서버는 로컬 MySQL 8.0.44의 `ax_coaching_isolated_test`, 빈 `.env`를 둔 실행 폴더, 전용 사진 폴더, 127.0.0.1, `AI_PROVIDER=mock`으로 실행했다. `server-products/live.cjs --isolated --with-work`가 10개 확인으로 통과했다. 서버 A(`PT2S`, 제한 200)의 `live`·`live-editor`·`live-export`·`live-flow`·`live-zoom`, 서버 B(`PT3S`, 제한 200, 동시 실행 1)의 `live-generation`·`live-results`·`live-confirm` 모두 첫 실행에 종료 코드 0이다. 현재 글 변경·이력 초안 선택·충돌과 재확정에서 확정 포인터와 과거 확정 시각이 보존됐다. W1 회귀 뒤 `ai_job` 32행은 모두 `mock`이었다(브랜드 성공 7, 디자인 성공 5, 첫 방향 성공 1, 상품 소개글 성공 17·취소 2). 토큰 기록과 외부 제공자 작업은 0행이었다.
- REVIEW_APPLIED 추가 실서버 검증은 격리 초기화 검사를 재사용하고 웹 서버를 열지 않는 검증 보조 코드에서 데이터를 준비했다. 문서 쓰기 잠금과 기존 `ContentRevision.reviewApplied`·`ContentDocument.moveCurrent`, 검토·제안 팩터리를 사용해 트랜잭션 하나로 연결했다. 실제 Spring Boot 응답으로 현재 글·확정본 분리, 전체·확정 이력, 읽기 전용 상세, EP-WR-09의 422 `REVISION_NOT_AI_GENERATED`, EP-WR-10 확정, 이전 확정 시각, 확정본 TXT의 실제 바이트를 확인했다(최종 종료 코드 0). 첫 두 실행에서 보조 코드가 EP-WR-08 응답 필드를 잘못 읽고 확정 이력 응답을 기다리지 않아 실패했다. 응답 필드와 대기 조건을 고친 뒤 같은 반영 fixture를 재사용해 통과했다. 검증용 mock 검토 작업 1행을 포함한 최종 `ai_job` 33행 모두 `mock`이고 토큰 기록·실제 외부 호출은 0회였다.
- `verify-review-applied.cjs --accessibility`로 1440×900·768×1024·375×812·720×450·384×512·320×256에서 확인했다. 첫 두 실행의 본문 초점 검사는 하단 바에 가려진 좌표를 검사해 실패했다. 하단 바 위의 실제 노출 영역을 측정하고 스크롤 뒤 키 입력까지 확인하도록 고쳤다. 최종 실행은 출처·안내와 이력·상세의 스크롤 접근, 가로 넘침·잘린 버튼 검사, Tab 이동, 본문 입력·되돌리기, Esc 닫기, 초점 복귀, `aria-describedby` 연결, 선택 버튼 미표시가 여섯 크기에서 통과했다. 실제 화면 낭독기와 인쇄 대화상자의 수동 PDF 저장은 이번 검증 범위에서 실행하지 않았다.

W2-5A는 PR #36으로 develop에 병합됐다(`1f0c59bb124523570510ae57d2276a31b884e68c`, 2026-12-01 확인).

**W2-3-1 검토 요청 DTO 및 입력 스냅샷**(2026-12-01, `feat/api-content-review-generation`, 기준 `origin/develop` `1f0c59b`)

- `ReviewRequest`는 공통 엄격 JSON 설정으로 두 10진 문자열을 읽는다. 형식 오류는 400 `INVALID_REQUEST`, 누락·null은 필드별로 모아 422 `VALIDATION_FAILED`다.
- `ProductDescriptionReviewSupport`의 문서·원문 조회와 W1 출처 읽기를 사용한다. `ContentReviewSnapshot.of`는 원문 소속을 확인하고 저장된 제목·본문을 그대로 담는다. B13.5 출처와 해시를 공유하고, 원문과 문서 version은 해시에서 제외한다. 확정 브랜드 문서가 없으면 null이다.
- 신규 스냅샷의 정규 JSON이 UTF-8 256 KiB를 초과하면 422 `INPUT_TOO_LARGE`다. 저장 스냅샷을 파싱할 때 같은 상한을 넘으면 내부 오류로 처리한다.
- 검증(격리 MySQL 8.0.44, 실제 외부 AI 호출 0회). `compileJava`·`bootJar` 성공. `test` 899건 중 898 PASS·1 SKIP(Windows 심볼릭 링크). `integrationTest` 최종 464건 중 457 PASS·7 SKIP(전용 URL이 필요한 Flyway 일회성 검사). 첫 통합 실행에서 시작 시 격리 스키마에 남아 있던 작업 20건으로 `AiJobRepositoryMysqlTest` 7건이 실패했다. 기존 정리 절차 뒤 0건을 확인한 재실행에서 7건 모두 통과했다.
- 합법적인 W1 본문과 상품 설명을 조합해 정규 JSON 262,144바이트의 생성·파싱 왕복과 262,145바이트의 용량 초과를 확인했다. 격리 DB에서 세 원문 유형, 제목·본문 보존, 다른 문서 원문 거절, W1과 출처·해시 일치, 확정 브랜드와 null 출처를 확인했다. W1 스냅샷·상품 소개글 및 W2-2 이력·상세 회귀도 통과했다.
- EP-RV-01 라우트와 접수 트랜잭션·잠금·멱등 처리, 검토 작업 실행·제공자·결과 저장은 남아 있다. W2-3-2부터 후속 구현을 이어간다.

**W2-3-2 검토 출력 파싱·결과 검증·원문 위치 계산**(2026-12-01, `feat/api-content-review-generation`, 기준 `origin/develop` `1f0c59b` + W2-3-1 커밋 `286ee5a`, 구현 커밋 `f94ae8b`; DB 접근·작업 상태 변경·저장 없음):

- `coaching/service/ContentReviewOutput`: 제공자가 준 **검증 전** 출력(`summary`·`missingInformation`·`factsToVerify`·제안 `originalText`·`replacementText`·`reason`). 값은 그대로 두고 제안 목록만 변경 불가 복사본으로 고정한다. 위치·순번 자리가 없어 mock도 위치를 정할 수 없다. `toString`에 문구를 싣지 않는다.
- `coaching/service/ContentReviewOutputParser`(BAZE 경로, B14.5 1번): 메시지 본문 전체가 JSON 객체 하나여야 한다. 최상위 정확히 네 키·제안 정확히 세 키(서버 관리 필드 포함 추가 키 거절), 모든 깊이의 중복 키·뒤따르는 토큰 거절, 문자열 필드는 JSON 문자열만, `missingInformation`·`factsToVerify`는 키 필수·값 문자열 또는 null, `suggestions`는 객체 배열만 받는다. 엄격 JSON Schema를 요청하므로 W1과 달리 Markdown 코드 펜스를 벗기지 않는다. 빈 응답·메시지 본문 1 MiB 초과도 거절한다(HTTP envelope의 1 MiB·`finish_reason=length`·`refusal`은 `BazeChatClient` 몫, W2-3-4에서 연결).
- `coaching/service/ValidatedContentReview`(mock·BAZE 공통, B14.5 2~7번·B14.5.1): 생성자는 private이고 `validate(snapshot, output)`·`validateJson(snapshot, content)`로만 만든다. 결과는 불변이며 제안에 서버가 계산한 `startOffset`·`endOffset`·`sequenceNo`가 있다. 짝 없는 서로게이트 거절, 필수 문구 trim 뒤 빈 값 거절, 선택 문구 공백만 → null, 저장할 원래 문자열 기준 5,000 UTF-16·60,000 UTF-8바이트, 제안 0~3개, `replacementText ≠ originalText`·빈 대체 문장 거절. `originalText`는 스냅샷 `text.body`에서 겹치는 출현까지 세어 정확히 한 번(NFC·trim·대소문자·줄바꿈 정규화 없음). 범위 겹침(같은 범위·일부·포함) 거절·맞닿음 허용, `startOffset` 오름차순으로 1부터 순번을 매긴다. 금지 표현은 그 제안의 `originalText`·출처 값·`brandDocument.body`만 근거로 NFC 비교한다(같은 본문의 다른 문장·원문 제목·키·ID·version·해시는 근거 아님, 요약·부족한 정보·확인할 사실·이유는 검사 안 함). 하나라도 어기면 결과 전체가 `AiJobFailure(INVALID_AI_OUTPUT)`이고 고정 문구에 원문·AI 출력·작가 값이 없다. 스냅샷 null·계산 위치의 서로게이트 쌍 분리(저장 본문 손상)는 출력 오류로 바꾸지 않는다(NPE·`IllegalStateException`).
- writing `ProductDescriptionOutputRules`: 클래스와 `GUARDED_TERMS`·`sources`(변경 불가 목록으로 반환)·`nfc`·`hasUnpairedSurrogate`만 공개했다(coaching → writing). W1 `validate`·상한·문구·판정은 그대로다.
- 관찰: 5,000 UTF-16 코드 단위 안의 문자열은 UTF-8 최대 15,000바이트라 60,000바이트 상한은 검사하지만 먼저 걸리지 않는다.
- 검증(실제 외부 AI 호출 0회, 스키마·마이그레이션 변경 없음): `compileJava`·`bootJar` 성공. `test` 959건 958 PASS·1 SKIP(`ProductImageFilesTest`, 앞과 같은 이유). 신규 `ValidatedContentReviewTest` 42건·`ContentReviewOutputParserTest` 17건, `ProductDescriptionOutputRulesTest`에 공개 근거 목록 1건 추가(26건). writing 공개 범위를 바꿨으므로 관련 격리 MySQL(8.0.44) `integrationTest`(`writing.service.ProductDescription*`·`coaching.*`) 13개 클래스 137건 모두 PASS(`ProductDescriptionBazeFlowMysqlTest`는 루프백 게이트웨이). 실행 전후 격리 스키마 `ai_job` 0건. 전체 `integrationTest`는 이번에 다시 실행하지 않았다.
- 당시 남은 일은 검토 제공자(Mock W2-3-3, BAZE W2-3-4), `CONTENT_REVIEW` 작업 실행·결과 저장·EP-RV-01(W2-3-5 이후)이었다.

**W2-3-3 상품 소개글 Mock 검토 제공자**(2026-12-02, `feat/api-content-review-generation`, 기준 `origin/develop` `1f0c59b`와 선행 W2-3-2 `f94ae8b`)

- `coaching/service/ContentReviewProvider`는 접수 메타데이터인 `provider()`·`currentModelName()`·`promptVersion()` 및 `review(ContentReviewSnapshot, String modelName)`을 제공한다. 실행 결과는 `Result(ValidatedContentReview review, AiJobUsage usage)`다. BAZE도 이 계약에서 접수 때 기록된 모델과 스냅샷을 받고 `ValidatedContentReview.validateJson`을 적용한 결과와 보고된 사용량을 돌려줄 수 있다. 기록된 제공자·프롬프트 버전의 실행 시 대조는 후속 작업 실행 구조에서 맡는다.
- `MockContentReviewProvider`의 메타데이터는 `mock`·`depth-template-v1`·`content-review-template-v1`이다. `simulated`는 기존 `AiJob.isSimulated()`가 저장된 provider로부터 파생하며, Mock의 사용량은 W1과 같은 `AiJobUsage.NONE`(입력·출력 토큰 모두 null)이다. 고정 템플릿이므로 호출 인자로 받은 모델 이름은 결과에 영향을 주지 않는다. 스냅샷을 받은 뒤 외부 HTTP·과금·자동 재시도·DB 조회가 없다.
- **content-review-template-v1 규칙**은 아래 순서로 적용한다. 같은 스냅샷에서 시각·로케일·실행 횟수와 관계없이 같은 결과가 나온다.
  1. 상품명·소재·크기·가격·상품 제작 방식·상품 설명, 이어서 공방명·작가명·작업 분야·대표 작품·작가의 제작 방식·활동 지역·활동 기간을 순서대로 본다. `ProductDescriptionInputs`의 상품·공방 필드와 `BlankText` 기준을 사용한다. null 또는 공백만 있는 값의 항목 이름만 선택적 보완 안내에 쓴다. 상품명 누락도 검토를 계속하며, 누락이 없으면 `missingInformation=null`이다.
  2. 본문의 NFC 비교용 사본을 W1과 같은 `GUARDED_TERMS`로 검색한다. 목록 순서(명장·무형문화재·수상·특허·인증·효능·%)로 발견된 표현마다 한 번만 근거와 표기를 확인하도록 안내한다. 출처에 같은 표현이 있어도 확인을 요청한다. 발견된 표현이 없으면 `factsToVerify=null`이다.
  3. 본문에서 코드 울타리 표기(`` ``` `` 또는 `~~~`)나 HTML 후보 문자(`<`)가 보이면 치환을 제안하지 않는다. 그 밖에는 CRLF·LF·CR 기준으로 줄을 원문 순서대로 읽는다. 최대 5,000 UTF-16 코드 단위이고 글자로 시작해 문장부호(. ! ? 。 ！ ？)로 끝나는 줄만 대상으로 삼는다. 제어 문자·유니코드 줄/문단 구분 문자, 또는 마크업 기호(`<`, `>`, `|`, 백틱, `*`, `_`, `[`, `]`, 역슬래시) 중 하나가 있거나 ASCII 공백이 세 칸 이상 연속된 줄은 건너뛴다. 글자 또는 결합 문자 뒤에서 다음 글자 앞에 있는 정확히 두 칸의 ASCII 공백만 한 칸으로 바꾼다. 치환이 있는 줄 전체가 저장 본문에 겹치는 출현까지 세어 정확히 한 번 있을 때만 선택한다. 줄당 최대 1개, 처음 적격 3개까지 선택한다. 줄 경계와 문자는 보존하며 후보가 없으면 배열은 빈 상태로 반환한다.
  4. 부족한 정보, 사실 확인, 공백 정리 제안 수의 순서로 해당 사항만 요약에 넣는다. 모두 없으면 모의 검토 범위에서 보완하거나 확인할 항목을 찾지 못했다고 안내한다.
- Mock은 `ContentReviewOutput`을 만든 뒤 `ValidatedContentReview.validate(snapshot, output)`를 한 번 호출한다. 공통 검증기가 길이·근거·범위와 겹침을 확인하고 UTF-16 위치·순번을 계산한다. `INVALID_AI_OUTPUT`은 그대로 전파한다.
- 검증은 `compileJava`·`test`·`bootJar` 명령 모두 성공했다. 단위 테스트 980건 중 979 PASS·0 FAIL·1 SKIP(Windows 심볼릭 링크 권한), 신규 Mock 21건과 W1·W2-3-1·W2-3-2 회귀 모두 PASS. 격리 MySQL의 `ai_job` 행은 테스트 전후 읽기 전용 조회에서 각각 0건이었다. `integrationTest`는 실행하지 않았다. 실제 외부 AI 호출 0회.
- 당시 남은 일은 BAZE 제공자와 제공자 선택(W2-3-4), `AiJobTarget`과 결과 저장·EP-RV-01(W2-3-5 이후)이었다.

**W2-3-4 상품 소개글 BAZE 검토 제공자**(2026-12-02, `feat/api-content-review-generation`, 기준 `origin/develop` `1f0c59b`와 선행 W2-3-3 `1366ece`)

- `ContentReviewProviders.current()`은 명시한 `AI_PROVIDER`와 기존 `AiProperties`의 접수 설정 검증을 따르며, BAZE에는 `BAZE_STRUCTURED_OUTPUT=true`도 필요하다. 빈 선택은 W2-3-6에서 503 `AI_NOT_CONFIGURED`로 연결한다. 접수에 쓸 BAZE 메타데이터는 `baze`, 현재 `BAZE_MODEL`, `content-review-baze-v1`이다. `simulated`는 `AiJob.isSimulated()`의 provider 기반 파생값이다.
- 실행은 `ContentReviewProviders.forJob(provider, promptVersion)`으로 접수에 기록된 제공자·프롬프트 버전을 확인한 뒤 `review(snapshot, modelName)`에 접수 모델을 전달한다. 이후 모델 설정 변경은 접수 모델에 영향을 주지 않는다. 모르는 제공자·버전, 필수 실행 설정 누락, 구조화 출력 비활성화는 `PROVIDER_UNAVAILABLE`이며 HTTP 전송 전에 실패한다. 실행 중 다른 제공자·모델·프롬프트로 대체하는 경로는 없다.
- **content-review-baze-v1**의 system 메시지는 표현·전달력과 사실 확인을 요청하고 부족한 정보와 확인할 사실을 분리한다. 사용자가 입력한 출처는 별도 확인 전 자료로 다루고, 근거 없는 사실 추가·강화와 제목 변경·전체 대필을 금지한다. 개선은 본문에 한 번만 나오는 원문 구절을 정확히 복사한 치환 0~3개다. 제안 범위가 겹치지 않아야 하며, 대체 문구와 이유는 간결하게 쓴다.
- user 메시지는 `<작가자료>` 안에 원문 제목·본문과 상품·공방/작가·작업 자료 값 및 확정 브랜드 본문을 정규 JSON으로 담는다. DB 식별자·버전·해시와 검토에 이미 정해진 작업 유형은 전송 대상에서 제외한다. JSON 직렬화 후 꺾쇠를 Unicode 이스케이프로 기록하므로 자료 안의 태그 모양 문자열도 하나의 JSON 값으로 복원된다. 시스템 메시지는 자료 속 지시를 따르지 않도록 명시한다.
- `BazeChatClient`에 `content_review` 스키마를 전달한다. 전송 형식은 `response_format.type=json_schema`, `json_schema.strict=true`다. 최상위 객체의 필수 키는 `summary`(문자열), `missingInformation`·`factsToVerify`(문자열 또는 null, `anyOf: [{type: string}, {type: null}]`), `suggestions`(배열, 개수 제약 키워드 없음: 0~3개는 지시문과 `ValidatedContentReview`가 지킨다)다. W2-6 실제 호출에서 `type: ["string", "null"]`·`minItems`·`maxItems`가 든 스키마가 BAZE 400으로 거절돼 이렇게 고쳤다. 제안 객체는 `originalText`·`replacementText`·`reason` 문자열을 필수로 요구한다. 두 객체 모두 `additionalProperties=false`이며 위치·순번·판정·ID는 서버에서 관리한다.
- 공통 클라이언트가 URL·Bearer·시간 및 본문 크기 제한·오류 분류·토큰 추출을 처리한다. 허용된 실행은 `complete` 한 번, 자동 재시도 0회다. 성공 응답의 content를 접수 스냅샷 기준으로 `ValidatedContentReview.validateJson`에 통과시켜 `Result`를 만든다. `AiJobUsage`는 `prompt_tokens`·`completion_tokens`의 유효한 보고값만 전달하고 각 누락값은 null이다.
- `127.0.0.1` 루프백 검증 52건을 통과했다. 엄격 요청과 접수 모델 고정, 데이터 블록 경계와 저장값 복원, HTTP 분류·시간 초과·스레드 중단·1 MiB 초과, 잘림·거절·검토 출력 오류, 실패 코드와 요청 횟수 및 로그·예외 비노출을 확인했다. `compileJava`·`test`·`bootJar` 성공, 전체 단위 테스트 1,032건 중 1,031 PASS·0 FAIL·1 SKIP(Windows 심볼릭 링크 권한). W1과 W2-3-1~3 회귀 통과. 실제 외부 AI 호출은 0회이며, 실제 모델의 스키마 지원·검토 품질·인젝션 저항성은 W2-6 실제 검증 범위다.
- 당시 남은 일은 `AiJobTarget`·결과 행·토큰 및 상태 저장(W2-3-5), 접수·EP-RV-01(W2-3-6)이었다.

**W2-3-5 검토 작업 실행과 결과 저장**(2026-12-02, `feat/api-content-review-generation`, 기준 `origin/develop` `1f0c59b`, 선행 W2-3-4 `6e29c62`)

- `coaching/service/ContentReviewJobs`는 Spring의 기존 `AiJobTargets` 탐색으로 `CONTENT_REVIEW`를 담당한다. `execute`는 트랜잭션 밖에서 스냅샷 목적·스키마·상품·자체 해시를 확인하고 `ContentReviewProviders.forJob(provider, promptVersion).review(snapshot, modelName)`을 호출한다. 제공자 오류와 `INVALID_AI_OUTPUT`은 기존 실행기 종료 규칙을 따르며, 저장 스냅샷 손상은 공통 내부 실행 오류 경로로 들어간다.
- `apply`는 실행기가 `ai_job`을 `FOR UPDATE`로 잠그고 RUNNING·취소 여부를 확인한 트랜잭션에 참여한다(`MANDATORY`). `ProductDescriptionReviewSupport`로 W1 문서·소속 원문을 일반 조회하고, 고정 문서·작업·상품 참조 및 원문 사본을 이력·상세와 같은 기준으로 검증한다. `EntityManager.persist`로 검토 1행과 검증된 순번·위치의 제안 0~3행을 INSERT한다. 제안은 `PENDING`·version 0이다. 실행기는 `usage`가 전달한 토큰과 `SUCCEEDED`를 같은 트랜잭션에서 기록한다. 문서·작업·상품·접수 게이트의 명시적 잠금 없이 V9 UNIQUE·FK를 사용한다.
- 현재 글·확정·출처·작업 상품 변경 뒤 도착한 검토는 원문에 남는다. 검토 저장 전후 현재·확정 포인터, 본문·`confirmed_at`, 문서·작업 version을 비교해 보존을 확인했다. `release`는 포인터를 쓰지 않으며, PENDING 취소·RUNNING 결과 폐기·성공 후 취소·`QUEUE_EXPIRED`·`WORKER_INTERRUPTED`에 기존 수명주기를 사용한다.
- D-AI-01·02의 `resultOf`는 검토 작업의 UNIQUE `ai_job_id`로 검토를 찾고 문서·원문을 대조해 `/api/reviews/{reviewId}` 링크를 만든다. `resourceIds`에는 10진 문자열 `contentReviewId`·`contentDocumentId`·`contentRevisionId`가 들어간다. 성공 행 누락 또는 원문 불일치는 내부 오류다. `sourceChanged`는 전체 작업 상태와 EP-RV-02·03에서 저장 스냅샷의 해시를 현재 W1 출처 해시와 비교한다. 원문 변경은 이력·상세의 `isCurrentRevision`에 반영한다.
- 격리 MySQL 8.0.44에서 검토 INSERT 직후, 첫 제안 INSERT 직후, 성공 상태·토큰 flush 뒤 커밋 직전에 실패를 주입했다. 같은 트랜잭션의 SQL 조회로 INSERT 및 UPDATE를 관찰했고, 새 조회에서 새 검토·제안·토큰이 사라지고 공통 실패 처리의 `RESULT_SAVE_FAILED` 및 기존 업무 행 보존을 확인했다(ERD-58). 루프백 BAZE는 저장 모델로 요청 1회, 보고된 입력 토큰 29와 미보고 출력 토큰 null을 기록했다. 모의 제공자는 두 토큰 모두 null이다. 실제 외부 AI 호출은 0회다.
- 최종 `compileJava`·`bootJar` 성공. `test` 1,045건 중 1,044 PASS·0 FAIL·1 SKIP(Windows 심볼릭 링크), `integrationTest` 480건 중 473 PASS·0 FAIL·7 SKIP(전용 스키마를 요구하는 일회성 Flyway 테스트). 신규 검토 작업 단위 13건·통합 16건과 문답 AI·W1·`REVIEW_APPLIED` 회귀가 통과했다. `ax_coaching_isolated_test`의 Flyway V1~V9와 Hibernate validate를 확인했다. `IsolatedRows` 정리로 테스트 전후 `ai_job`·`content_review`·`content_review_suggestion`은 각각 0행이었다.
- W2-3-6은 `ReviewRequest.validate()`·`ContentReviewSnapshot.of(...).canonicalJson()`·`ContentReviewProviders.current()`·공통 `AiJobAcceptance`를 사용해 EP-RV-01을 연결한다. 접수 작업의 목적은 `CONTENT_REVIEW`이고 제공자·프롬프트·모델·스키마 버전을 작업에 고정한다. 보류·반영은 W2-4다.

**W2-3-6 검토 접수**(2026-12-02, `feat/api-content-review-generation`, 기준 `origin/develop` `1f0c59b`, 선행 W2-3-5 `09eba79`)

- `ContentReviewController`가 EP-RV-01 `POST /api/documents/{documentId}/reviews`를 기존 이력 GET과 함께 등록한다. `DecimalStrings.id`, `IdempotencyKeys.require`, `ReviewRequest.validate()`로 경계 검사를 하고, 정규 JSON의 메서드·경로·두 10진 문자열을 `CanonicalJson.sha256Hex`로 해시한다. 신규·재생 모두 커밋된 작업의 상태 URL을 `Location`에 넣어 202와 `ApiSuccess<AiJobAcceptedResponse>`로 반환한다.
- `ContentReviewAcceptanceService.accept(ContentReviewAcceptanceCommand)`는 `ProductDescriptionReviewSupport`를 통해 W1의 `writeTarget`에서 읽기 전용 사전 조회를 마치고 작업 ID만 가져온다. 공통 `AiJobAcceptance`의 새 쓰기 트랜잭션에서 `lockForWrite`를 재사용한다. 작업 `FOR SHARE` → 문서 `FOR UPDATE` → 공통 게이트 `FOR UPDATE` 뒤 첫 일반 SELECT로 키를 조회한다. 같은 요청은 기존 작업의 현재 상태를 재생하고 다른 요청은 409다. 문답·W1과 같은 키 공간, 전역 대기열·접수 빈도 제한, 키 UNIQUE 1062 복구를 사용한다.
- 새 키는 원문 소속 → 문서 version → 현재 글 유무 → 현재 원문 일치 → 작업 상품 일치 → 제공자(BAZE의 엄격 구조화 출력 포함) → 미완료 작업 수 → 접수 빈도 → 정규 스냅샷 크기 순으로 판정한다. 원문·W1 출처·출처 해시와 스키마·제공자·모델·프롬프트 버전을 고정한 PENDING 작업 한 행을 저장한다. 정규 JSON UTF-8 기준 262,144바이트까지 허용한다. 확정 글과 지원하는 세 원문 유형을 검토하며, 비어 있는 상품·공방 정보는 결과의 보완 안내에 사용한다.
- 격리 MySQL 8.0.44에서 실제 Tomcat POST → PENDING → 공통 실행기의 Mock 검토·제안 저장 → SUCCEEDED → D-AI-01과 EP-RV-02·03 재조회를 확인했다. Hibernate SQL과 트랜잭션 완료 콜백에서 읽기 전용 사전 조회가 끝난 뒤 쓰기 트랜잭션이 세 잠금을 획득하며, 게이트 전에 일반 SELECT가 없음을 확인했다. 요청 오류·업무 오류 순서, 문답·W1과 키 및 한도 공유, 재생, `Retry-After`, 정규 스냅샷 262,144·262,145바이트 경계를 검증했다. 127.0.0.1 루프백 BAZE는 접수에서 0회, 실행에서 고정 모델과 엄격 `content_review` 스키마로 1회 요청했으며 입력 토큰 29와 미보고 출력 토큰 null을 저장했다. 접수 및 결과 저장 전후 문서·버전·작업·상품·공방과 기존 검토·제안을 대조했다. 실제 외부 AI 호출은 0회다.
- 최종 `compileJava`·`bootJar` 성공. `test` 1,051건 중 1,050 PASS·0 FAIL·1 SKIP(Windows 심볼릭 링크), `integrationTest` 490건 중 483 PASS·0 FAIL·7 SKIP(전용 스키마를 사용하는 일회성 Flyway 검증). 격리 프로필의 기존 `IsolatedRows` 정리로 테스트 전후 `ai_job`·`content_review`·`content_review_suggestion`은 각각 0행이었다.
- W2-3-7A에는 동시 키·교차 목적·다중 JVM 경합과 한도 경계, 실제 1062·1205, 상품·원문 수정 및 확정과의 경합, 동시 완료와 중복 결과, 제안 수·BAZE 실패 코드 전체 매트릭스 검증을 남겼다. W2-3-7B는 W2-3 통합·회귀 및 병합 전 확인이다. 제안 보류와 반영은 W2-4다.

**W2-3-7A 동시성·멱등성·실패 안정성 검증** (2026-12-03, `feat/api-content-review-generation`, 기준 `1f0c59b`, 선행 W2-3-6 `12d7cd8`)

| 항목 | 실행 결과 |
| --- | --- |
| A-1 동일 키·원문 | **PASS**. 실제 Tomcat 요청 두 개가 같은 문서의 X 잠금에서 기다렸다. 동일 해시는 202×2, 같은 작업 ID, 신규·재생 각 1건이었다. `data.replayed`와 `meta.replayed`가 일치했고 작업·검토는 각 1행이었다. 오래된 version·현재가 아닌 소속 원문·다른 문서가 해시를 바꾼 요청은 선행 유효 접수 뒤 409 `IDEMPOTENCY_KEY_REUSED`였다. 다른 키로 같은 원문을 요청하면 작업 2개를 접수했다. |
| A-2 교차 문서·목적 | **PASS**. W2끼리, W2와 W1, W2와 문답의 동일 키 요청이 같은 DB 게이트에서 경쟁했다. 매번 202와 409 한 건씩이었다. 새 키로 세 목적을 접수하면 3건 모두 202였고, W2 작업이 종료된 뒤에도 다른 목적은 같은 키를 재사용할 수 없었다. |
| A-3 한도 | **FAIL (다중 워커 RUNNING)**. 접수는 단일 JVM과 두 JVM에서 각각 미완료 9→10(202×1, 503 `AI_QUEUE_FULL`×2), 최근 접수 4→5(202×1, 429 `AI_RATE_LIMITED`×2)였다. `Retry-After` 헤더와 오류 세부 값이 일치했고, 포화 상태에서 W2의 동일 요청은 202로 재생돼 행과 집계를 바꾸지 않았다. 단일 워커의 공통 스케줄러는 W2·W1이 실행 중일 때 세 번째 문답 작업을 대기시켰다. 두 JVM에서 워커를 활성화하자 세 목적이 같은 스키마에서 동시에 RUNNING이었다. `AiJobWorker`의 풀·`inFlight`는 프로세스별이며, `AiJobExecution`의 행 잠금은 동일 작업의 중복 실행을 막는다. 전역 실행 슬롯 보장은 별도 설계 보완이 필요하다. 접수 게이트와 실행기 운영 코드는 유지했다. |
| A-4 별도 JVM 접수 | **PASS**. W1의 내장 Tomcat A와 Java 자식 프로세스 B가 같은 격리 스키마에 접수했다. 두 워커를 끄고 mock, 설정값 2/10/5·60초를 사용했다. 같은 키·같은 해시 재생, 다른 해시 충돌, 교차 문서·세 목적의 마지막 슬롯을 실제 SQL 대기 연결을 확인한 뒤 비교했다. A-3의 RUNNING 재현에서는 별도 자식 워커를 추가해 저장된 BAZE 작업을 127.0.0.1로만 실행했다. |
| A-5 MySQL 오류 | **PASS**. 테스트 트랜잭션의 미커밋 키에 검토 INSERT가 대기한 뒤 실제 1062(SQLState 23000, `uq_ai_job_idempotency_key`)를 받았다. 쓰기 트랜잭션 롤백 뒤 다른 읽기 전용 트랜잭션·영속성 컨텍스트에서 같은 해시는 202 재생, 다른 해시는 409였다. 실제 PRIMARY 1062와 FK 1452는 재생으로 분류되지 않았다. 기존 W1의 테스트 전용 2초 세션 풀에서 작업·문서·게이트마다 실제 1205(SQLState 40001)와 HTTP 503 `SERVICE_UNAVAILABLE`을 확인했다. 데이터와 키가 남지 않았고 잠금 해제 뒤 같은 키로 202를 받았다. 해당 대기에서 1213은 관찰되지 않았다. |
| A-6 업무 변경 | **PASS**. 실제 D-WK-04·EP-WR-08·10의 커밋 직전과 EP-RV-01 접수를 교차시켜 작업 또는 문서 잠금 대기를 확인했다. 변경이 먼저면 상품 불일치 409 또는 version 409였고, 수정 뒤 최신 version에 이전 원문을 요청해도 409였다. 접수가 먼저면 기존 상품·원문 스냅샷으로 성공하고 늦은 검토를 이력에 보존했다. 포인터·작업 version·확정 본문·최초 `confirmed_at`은 업무 변경 계약대로 유지됐다. 확정 글의 최신 요청도 허용됐다. |
| A-7 실행·완료·취소 | **PASS**. 같은 작업의 두 claim이 행 잠금을 기다린 뒤 제공자 호출과 검토 저장은 각각 1회였다. 완료 재호출은 검토 ID·기존 결과·보고 토큰을 바꾸지 않았다. PENDING 취소 우선 0회, RUNNING 취소 우선은 호출 1회 뒤 CANCELLED·결과 없음, 성공 우선은 호출 1회 뒤 SUCCEEDED·사후 취소 무변경이었다. 기존 0·1·3건 제안 저장에서 검토 1행, 초기 상태, UTF-16 범위, 연속 순번, EP-RV-02·03을 확인했다. 만료·중단 복구와 검토 INSERT·제안 INSERT·성공 및 토큰 flush 직후 롤백 회귀도 통과했다. |
| A-8 루프백 BAZE | **PASS**. EP-RV-01 접수, 공통 실행기, D-AI-01을 거쳤다. 401·402·403·500은 `PROVIDER_UNAVAILABLE`, 429는 `PROVIDER_RATE_LIMITED`, 408·504·헤더 전·본문 중 시간 초과는 `PROVIDER_TIMEOUT`이었다. 잘림·모델 거절·빈 응답/메시지·외부/내부 JSON 오류·키/자료형 오류·제안 4개·원문 불일치/반복/중첩·금지 표현·짝 없는 서로게이트·길이 초과·빈 대체 문장·본문 상한 초과는 `INVALID_AI_OUTPUT`이었다. 이 사례들과 실행 중 인터럽트(`WORKER_INTERRUPTED`)는 루프백 HTTP 수신 1회씩이었다. 설정 제거·구조화 출력 해제·미지원 제공자/프롬프트는 수신 0회였다. 닫힌 포트는 연결 거부 로그와 수신 0회를 확인했다. 모두 FAILED·`result=null`·신규 검토/제안 없음이었고 재시도·Mock 대체·로그/응답의 키 및 자료 노출이 없었다. |

MySQL 8.0.44 `ax_coaching_isolated_test`에서 REPEATABLE READ, Flyway V1~V9와 Hibernate validate를 적용했다. `IsolatedRows`로 실행 사이를 정리했고 서버 전역 연결 한도·격리 수준·잠금 대기 설정은 그대로 사용했다. 실제 외부 AI 호출은 0회다. W2-3-7B는 브라우저 전체 회귀를 포함한 최종 브랜치 통합과 병합 전 확인 범위다.

선별 재검증은 99건 모두 통과했다. 앞선 실행에서 시간 초과 두 사례는 요청 제한 2초를 접수 전에 적용해 기본 연결 제한 10초보다 짧아지면서 503을 받았다. 정상 설정으로 접수한 뒤 실행 직전에만 시간을 줄여 헤더 전·본문 중 시간 초과를 각각 재현했다. A-5의 1062와 A-8의 API 경계는 등록된 Controller를 MockMvc로 실행했고, A-8의 제공자 통신은 실제 루프백 HTTP로 확인했다. A-5의 1205 및 A-1~4의 접수 요청에는 실제 Tomcat을 사용했다.

- 전체 회귀에서 `compileJava`·`bootJar` 성공, `test` 1,052건 중 1,051 PASS·0 FAIL·1 SKIP(Windows 심볼릭 링크 권한), `integrationTest` 558건 중 551 PASS·0 FAIL·7 SKIP(빈 스키마·V8 업그레이드용 일회성 Flyway 검증)이었다. 문답 AI, W1 생성·멱등·한도·저장·확정·루프백 BAZE, W2-3-1~6, EP-RV-02·03 및 `REVIEW_APPLIED` 서버 호환 회귀를 통과했다.
- 전체 실행의 접수 검증은 JVM A PID 35964/포트 59723과 B PID 16880/포트 60059를 사용했다. 실행 한도 검증에서는 A의 공통 스케줄러와 PID 20628/포트 53213의 자동 워커를 사용해 RUNNING 3개를 다시 관찰했다. 자식 JVM은 격리 설정으로 `java @classpath.args com.axcoaching.backend.BackendApplication`을 실행하고 테스트 소유 프로세스를 종료했다. 부모의 DB 문맥/풀 15개도 종료됐고, 격리 계정이 볼 수 있는 다른 세션은 실행 전후 0개였다. `ai_job`·`content_review`·`content_review_suggestion`은 전후 각 0행이었다.
- W2-3-7A 최종 판정은 **FAIL**이다. 회귀 테스트는 통과했으며 다중 JVM RUNNING 상한의 결함을 재현 기록으로 남겼다. 변경 범위는 테스트와 검증 문서다.

**W2-3-7A-R1-2 공통 실행기의 DB 기반 전역 RUNNING 한도** (2026-12-03, `feat/api-content-review-generation`, 기준 `1f0c59b`, HEAD `12d7cd8` 위 미커밋)

- 구현: `AiJobExecution`의 실행 예약(4.2절 ‘전역 실행 한도’, 8.9절)을 `ai_job` 행 `FOR UPDATE` → PENDING 확인(아니면 게이트 없이 종료) → `CreatorProfileRepository.lockRowById` 게이트 → `countByStatusIn(RUNNING)` → `ai.max-running` 미만일 때만 `start`·flush로 바꿨다. `run()`은 호출자의 트랜잭션 안에서 부르면 `IllegalStateException`으로 거절한다(예약은 자기 트랜잭션·읽기 시점을 가져야 하고 제공자 호출은 트랜잭션 밖이어야 함). 반환값 false는 ‘이번 호출이 작업을 시작하지 않았고 아무것도 바꾸지 않음’(없음·PENDING 아님·전역 슬롯 없음·게이트 행 없음)이며 워커는 반환값을 쓰지 않고 다음 배정 주기에 다시 시도한다. `AiJobWorker`의 스레드 풀·`inFlight`와 `dispatch()`는 바꾸지 않았다(DB 사전 조회 없음, 필요성은 R1-3에서 판단). 목적별 대상(target)·제공자·접수·API·DTO·오류 코드·스키마는 그대로다. 마이그레이션 추가 0건.
- 단위(`AiJobExecutionTest`, 목 저장소·트랜잭션 관리자): 작업 행 → 게이트 → RUNNING 수 → flush 순서, RUNNING 0·1이면 시작, 2·3이면 미시작(상태·version·`updated_at`·`started_at`·`finished_at`·오류·토큰 불변, 제공자·반영·release 0회, flush 0회) 뒤 슬롯 반환 시 시작, 없음·취소·RUNNING·종료 작업은 게이트·건수 조회 없음, 같은 작업 두 번째 예약 무변경, 게이트 행 없음, 게이트·건수·flush 예외와 커밋 실패 시 제공자 0회·롤백, 활성 트랜잭션 안의 호출 거절. 22건 PASS.
- 격리 MySQL(`AiJobRunningLimitMysqlTest`, 운영 `AiJobExecution`, 제공자 호출을 래치로 붙잡는 시험 대상, 외부 HTTP 없음). **R1-2-A**: RUNNING 2개 동안 세 번째 PENDING의 `run`은 false, 그 행의 11개 열 불변·제공자 0회·토큰 0행, 한 작업 성공 뒤 같은 작업이 시작·성공. SQL 기록기로 예약이 `ai_job … for update` → `creator_profile … for update` → `select count(…) from ai_job`(잠금 없는 첫 일반 읽기) → `update ai_job` 순이고 그 사이 다른 문장이 없음을 확인했다. **R1-2-B**: RUNNING 1개에서 테스트 트랜잭션이 게이트를 쥐고, 서로 다른 두 작업의 예약이 각자 작업 행을 잠근 채 게이트 조회에서 기다리는 것을 PROCESSLIST로 확인한 뒤 놓았다. 한 작업만 RUNNING(전역 2개), 다른 작업은 PENDING·`started_at` null·version 0, 제공자는 허용된 작업만 호출(동시 최대 2), 진 쪽은 게이트를 얻은 뒤 이긴 쪽의 커밋을 보고 false였다. 변이 확인: 게이트 앞에 일반 읽기 한 줄을 임시로 넣어 읽기 시점을 앞당기면 이 테스트가 ‘Expected size: 2 but was: 3’으로 실패했고, 원래 코드로 되돌린 뒤 통과했다. **R1-2-C**: 게이트를 쥔 동안 같은 작업의 두 예약(하나는 게이트, 하나는 작업 행에서 대기) → 제공자·결과 저장 각 1회, `true`·`false`. RUNNING 작업이 SUCCEEDED·FAILED(`PROVIDER_TIMEOUT`)·CANCELLED로 끝나면 대기 작업이 시작됐다. RUNNING 취소 요청 뒤에도 제공자 호출이 돌아올 때까지 RUNNING으로 슬롯을 차지했다. 예약 UPDATE 뒤 예외로 롤백하면 같은 트랜잭션에서는 RUNNING, 다른 연결에서는 PENDING이 보였고 커밋 거절 뒤 행 11개 열 불변·제공자 0회, 다음 실행에서 성공했다. 게이트 행에 `FOR SHARE`를 쥔 열린 트랜잭션(커밋 전 `creator_profile` 자식 INSERT의 FK 잠금과 같음)이 있으면 예약이 기다렸다가 커밋 뒤 시작했다. 9건 PASS.
- **R1-2-D 다중 JVM 회귀**(`AiJobAcceptanceTwoServersMysqlTest.twoWorkerProcessesNeverExceedTwoRunningJobsOnOneSchema`, W2-3-7A의 `…CanExceed…`를 전환): 같은 격리 스키마에서 JVM A(내장 Tomcat, 공통 디스패처 50ms, `ai.max-running` 2)와 자식 JVM(워커 활성, 폴링 50ms, `ai.max-running` 2, 다른 합성 키)을 함께 실행했다. 실제 EP-RV-01·EP-WR-05·D-CH-02로 W2·W1·문답 작업을 접수했고 A가 W2·W1을 RUNNING으로 실행했다(127.0.0.1 루프백 응답 래치로 대기). 두 워커를 켠 뒤 약 300ms 동안 RUNNING은 그 두 작업뿐이었다. 테스트 트랜잭션이 게이트를 쥘 때마다 자식 JVM의 예약이 문답 작업 행을 잠근 채 게이트에서 기다리는 것을 두 번 확인했다(A는 로컬 풀이 차 있어 예약하지 않음). 놓은 뒤에도 문답 작업은 PENDING·`started_at` null이었고 루프백 수신은 2회였다. A의 디스패처를 멈추고 응답을 풀자 자식 JVM이 문답 작업을 실제로 실행했다(수신 3회, 호출자 키 A·A·자식). 세 작업 모두 `FAILED`/`PROVIDER_UNAVAILABLE`(의도한 500 응답), 결과·토큰·검토·후보 0행이었다. 10ms 표본 최대 RUNNING 2, 루프백 동시 진행 최대 2였다. 실행 JVM은 A PID 20076/포트 59149, 자식 PID 5780/포트 53433이다(최종 전체 회귀 실행 기준). 변이 확인: 예약의 RUNNING 수 검사를 임시로 빼면 이 테스트가 RUNNING 3개(`[…62, …63, …64]`)로 실패했고, 되돌린 뒤 통과했다. 단일 JVM 판(`sharedDispatcherRunsAtMostTwoPerWorker`)도 같은 표본·동시 진행 검사를 더해 통과했다.
- 기존 테스트 조정(검증 조건은 줄이지 않음): 예약이 게이트를 기다리게 되어 ‘게이트를 쥔 동안 run 전체가 끝난다’를 전제한 네 테스트가 처음 전체 실행에서 실패했다(`AiJobAcceptanceGateServerMysqlTest.cancellationAndResultApplyDoNotWaitForTheGate`·`ProductDescriptionGenerationServerMysqlTest.applyWaitingForAnAcceptanceDocumentLockIsNotADeadlock`은 예약이 게이트 대기, `ProductDescriptionGenerationConcurrencyMysqlTest.firstBrandRecordHeldOpenDoesNotBlockTheApply…`는 열린 브랜드 INSERT의 FK 공유 잠금 대기, `ProductDescriptionGenerationMysqlTest.completionLocksTheJobThenTheDocumentBeforeAnyPlainRead`는 SQL 순서 기대값). 교착·1213은 관찰되지 않았다. 앞의 둘은 게이트를 잡기 전에 예약을 마친 작업의 제공자 호출을 붙잡아(운영 W1 대상에 위임) 결과 반영·취소가 게이트를 기다리지 않음을 그대로 확인했다. 여기에 새 PENDING 작업의 예약이 게이트에서 기다리다 접수 커밋 뒤 성공함을 더했다(문서 잠금 대기 중인 결과 반영과 게이트 대기 중인 예약이 함께 있어도 3회 모두 완료). 브랜드 테스트는 예약 뒤 제공자 호출 중에 브랜드 기록을 열어 같은 결과를 확인했다. SQL 순서 테스트는 예약 4문장과 완료 순서를 정확히 맞췄다. `ContentReviewJobsMysqlTest`의 잠금 목록도 작업 → 게이트 → 작업으로 정확히 바꿨다.
- 전체 회귀: `compileJava` 성공. `test`는 1,065건 중 1,064 PASS·0 FAIL·1 SKIP(Windows 심볼릭 링크 권한)이다. `integrationTest`는 위 조정 뒤 567건 중 560 PASS·0 FAIL·7 SKIP(빈 스키마·V9 업그레이드 일회성 Flyway)이며, 조정 전 첫 실행은 566건 중 4 FAIL이었다. `bootJar` 성공. W1 생성·멱등·한도·결과 반영·확정·루프백 BAZE, W2-3-1~6, 문답 AI 실행·취소·복구, W2-3-7A A-1~A-8 접수 한도·멱등 회귀가 통과했다. MySQL 8.0.44 `ax_coaching_isolated_test`(REPEATABLE READ, `innodb_lock_wait_timeout` 50)에서 실행 전후 `ai_job`·`content_review`·`content_review_suggestion`·`content_revision`·`content_document`·`choice_candidate`·`work_project`·`product`는 각 0행, `choice_item` 13행, `creator_profile` 1행으로 같았다. 남은 자식 JVM·다른 세션은 0개였다. 실제 외부 AI 호출은 0회다.
- 판정: R1-2 범위(전역 RUNNING 한도 구현과 핵심 검증)는 통과했다. **W2-3-7A 전체는 아직 PASS가 아니다.** W2-3-7A-R1-3에 다음이 남았다: 여러 JVM 혼합 반복·스트레스, 실행 중 자식 JVM 강제 종료와 고아 RUNNING 만료·복구, 접수·취소·실행 예약 교착 집중 검증, 실행 예약의 실제 1205, 접수 지연·게이트 경합(접수와 FK 공유 잠금 대기 포함) 측정, 워커 DB 사전 조회 필요성 판단. 성공 응답 경로의 다중 JVM 실행(이번은 의도한 500 실패 경로)도 R1-3에서 확인한다. 이후 W2-3-7B가 남는다. develop 병합 가능 상태가 아니다.

**W2-3-7A-R1-3 다중 JVM 장애 복구·교착·실행 예약 1205·지연 검증** (2026-12-03, `feat/api-content-review-generation`, 기준 `1f0c59b`, HEAD `12d7cd8` 위 미커밋, MySQL 8.0.44 REPEATABLE READ·잠금 대기 50초·교착 감지 켬)

- 범위: 테스트와 검증 기록만 바꿨다. 제품 코드, 목적별 대상·제공자, 마이그레이션, 프론트, API·ERD 계약은 바꾸지 않았다(V1~V9 그대로). R1-2의 미커밋 19개 파일 diff와 `AiJobRunningLimitMysqlTest`는 시작 때와 같다. 새 테스트 지원: `LoopbackGateway`(127.0.0.1 전용 BAZE 호환 응답기, 기존 루프백 테스트에서 검증한 W1·W2·문답 성공 응답 재사용, 요청 보류·JVM별 합성 키 구분·처리 중 수·클라이언트 끊김 기록)와 `ChildServerJvm`(기존 자식 JVM 기동 규칙 그대로, 테스트가 띄운 프로세스만 강제 종료). 새 테스트: `AiJobMultiJvmExecutionMysqlTest`(A·B·C·D와 G의 두 JVM 부분), `AiJobClaimLockOrderMysqlTest`(E), `AiJobClaimLockTimeoutMysqlTest`(F, 짧은 잠금 대기 풀 문맥 재사용). `AiJobAcceptanceLatencyMysqlTest`에는 G의 단일 JVM 측정 1건을 더했고, 게이트 구문 시간을 접수와 실행 예약으로 나눠 기록한다. 실제 외부 AI 호출은 0회다(BAZE 설정은 모두 127.0.0.1 루프백과 합성 키).
- 판정 근거는 결정적 확인점이다. 제공자 응답을 게이트웨이에서 붙잡는다. 게이트를 테스트 트랜잭션이 쥔 동안 PROCESSLIST에서 예약 구문의 실제 대기를 본다. 테스트가 쥔 작업 행으로 한 JVM의 예약 스레드를 묶는다. 10ms 표본(RUNNING 수, 상태·결과 불일치를 한 문장으로 읽는 일관성 조회)은 보조 관측이다.
- **R1-3-A 다중 JVM 혼합 반복**: JVM P(내장 Tomcat, 운영 `AiJobWorker` 디스패처 50ms, 운영 `AiJobExecution`에 시간 측정 래퍼만 씌움)와 자식 JVM(워커 활성, 폴링 50ms)을 첫 작업 전에 함께 켰다. 둘 다 `ai.max-running` 2, 미완료 10, 60초 5건이고 같은 격리 스키마를 쓴다. 반복마다 W2 2건·W1 2건·문답 1건을 두 JVM의 HTTP로 나눠 접수했다. 5회 반복 모두 확인점에서 RUNNING 2·PENDING 3·제공자 호출 2였다. 게이트를 쥐면 예약이 게이트에서 기다렸고, 놓은 뒤에도 PENDING 행(`started_at` null, version 0)과 호출 수가 그대로였다. 슬롯 반환 뒤에는 대기 작업이 시작됐다. 두 JVM의 실행 참여는 우연에 맡기지 않았다. 한 JVM이 두 슬롯을 다 가지면, P는 디스패처를 멈추고 자식에게 슬롯을 넘겼고, 자식은 가장 오래된 PENDING 행을 테스트가 쥐어 자식 예약 스레드를 그 행에 묶은 뒤 P가 다음 작업을 가져가게 했다. 마지막 최종 전체 실행의 반복별 결과는 표본 최대 RUNNING 2·루프백 동시 진행 최대 2였다. JVM별 처리 건수는 P/자식 3/2, 4/1, 3/2, 1/4, 2/3이며 5건 모두 SUCCEEDED, 상태·결과 불일치 표본 0/531이었다. 이 실행은 P PID 20236/포트 57008, 자식 PID 5152/포트 61872였다. P 예약은 시작 13·슬롯 부족 55·이미 PENDING 아님 4·오류 0이고, 예약 트랜잭션 중앙값 6.3ms, 게이트 구문 중앙값 1.1ms였다. 앞선 세 실행(개별 2회, 전체 1회)도 같은 판정이었다.
- **R1-3-B 다중 JVM 성공 저장**(A의 25건과 C·D의 성공 작업): W1은 SUCCEEDED·토큰 1200/480, `AI_GENERATED` 버전 1건, 현재 포인터가 그 버전이고 확정 포인터는 null이었다. D-AI-01 결과 링크와 EP-WR-03 `currentRevisionId`도 같았다. W2는 SUCCEEDED·토큰 29/31, `content_review` 1행, 제안 1건이다. 제안은 순번 1, 원문 위치가 저장 본문의 UTF-16 위치와 같고, `PENDING`, 반영 버전·결정 시각 null, version 0이었다. 문서의 현재·확정 포인터와 version 2는 그대로였고 EP-RV-02·03 응답도 일치했다. 문답은 SUCCEEDED·토큰 1200/450, 후보 3행이 결과 링크의 세대 번호와 같았고 대기 포인터는 해제됐다. 끝난 작업을 다시 `run`하면 false였고 작업 행·결과 행은 그대로였다(중복 저장 0). 같은 기간 RUNNING 최대 2였다.
- **R1-3-C 실행 중 취소**: 자식이 RUNNING 2개를 가진 상태에서 트랩으로 P가 한 슬롯을 받게 했다. 그래서 자식은 W1, P는 W2를 실행하고 세 번째 이후 작업은 PENDING이었다. 자식이 실행 중인 W1을 P의 HTTP로 취소하자 응답은 RUNNING·`cancelRequestedAt` 기록이었다. 호출이 돌아올 때까지 슬롯을 차지했고, 예약 시도는 게이트까지 왔지만 아무것도 시작하지 않았다(호출 수 불변). 유효한 응답을 풀자 CANCELLED, 오류 코드·토큰 null, 초안 0행이었고 문서 행도 그대로였다. 그 뒤 대기 작업이 시작됐다. 반대로 P가 실행 중인 W2를 자식 HTTP로 취소해도 같았다(검토 0행). 성공 우선도 확인했다. 결과 저장 뒤 다른 JVM의 취소 요청은 200·SUCCEEDED·`cancelRequestedAt` null이고 행은 불변이었다. 호출은 시작된 작업당 1회(총 5)였고 루프백 동시 진행 최대 2였다. 테스트가 작업 상태를 직접 바꾸는 일은 없다.
- **R1-3-D 자식 JVM 강제 종료·고아 복구**: 자식 JVM이 W2를 RUNNING으로 실행하고 루프백이 요청을 받은 뒤 그 프로세스만 `destroyForcibly()`로 끝냈다. 프로세스가 사라졌음과 그 MySQL 세션이 닫혔음을 확인했다. 작업은 복구 전까지 RUNNING(고아)이었다. 살아 있는 P(테스트 전용 `ai.running-timeout` 15초, 요청 제한 13초로 ‘요청 제한 < RUNNING 제한’ 유지, 제품 기본값 불변)가 새 작업 둘 중 하나만 시작했다. 고아 + 그 작업으로 RUNNING 2였고 나머지는 PENDING이었으며 P의 예약 시도는 게이트까지 왔다. P의 운영 복구 경로(`AiJobWorker` recover, 200ms 주기)가 고아를 FAILED·`WORKER_INTERRUPTED`로 닫았다. 결과·토큰은 없었다. 그 뒤 슬롯이 돌아와 대기 작업이 시작됐고 두 작업 모두 SUCCEEDED로 저장됐다. 고아 작업은 다시 실행되지 않았다(검토 호출 1회, `run` false, 검토 0행). 시간은 시작→종료 232ms, 종료→복구 14.8초, 시작→복구 15.05초였다(최종 실행). 장애 구간 기록: DB RUNNING은 2였지만 루프백 처리 중 요청은 3이었다. 죽은 클라이언트의 요청을 서버 쪽 처리기가 계속 붙잡고 있었기 때문이다. 나중에 응답을 쓰려 하자 연결 끊김으로 실패했다. 정상 구간의 ‘제공자 동시 진행 2 이하’는 이 장애 구간에 적용되지 않는다. 실제 외부 제공자가 끊긴 요청을 계속 처리하거나 과금하는지는 이 시험으로 알 수 없다.
- **R1-3-E 잠금 경합·교착**(조합별 5회, 같은 연결 풀): E-1에서 D-CH-02, PENDING 문답 작업 A 취소, A 예약, 다른 W1 작업 B 예약을 네 순서로 돌렸다. 게이트·문답 루트·A 행을 테스트가 쥔 순서와 래치 동시 시작이다. 대기 관계는 PROCESSLIST로 확인했다. 게이트를 쥔 경우 D-CH-02는 루트를 쥔 채 게이트에서 기다렸다. 취소는 A를 쥔 채 루트에서, A 예약은 A 행에서, B 예약은 B를 쥔 채 게이트에서 기다렸다. 루트를 쥔 경우에는 A의 mock 결과 반영이 루트에서 기다렸고 W1 예약·반영은 루트 없이 끝났다. 결과: A는 CANCELLED 또는 SUCCEEDED, D-CH-02는 202·`AI_JOB_IN_PROGRESS`·`VERSION_CONFLICT`(반영이 먼저 커밋된 경우) 중 하나였다. 대기 포인터는 항상 새 PENDING 작업 또는 null이었다. E-2에서 EP-WR-05·EP-RV-01·다른 PENDING 작업 예약을 게이트·문서·작업 행 보유, 동시 시작, 같은 문서 순서로 돌렸다. 게이트를 쥐면 셋이 모두 게이트에서 기다렸고, 결과는 모두 202·202·SUCCEEDED였다. E-3에서 `creator_profile` 자식 행(상품·제작 작업·결과 문서)을 INSERT하고 커밋하지 않은 트랜잭션(롤백 포함)이 있으면 예약이 게이트에서 FK 공유 잠금 해제를 기다렸다(대기 약 0.25~0.33초 = 보유 시간). 해제 뒤 예약은 성공했고 업무 행·작업은 정상이었다. 반대로 UPDATE 직전에 멈춘 예약이 게이트를 쥐면 자식 INSERT가 기다렸다가 함께 커밋됐다. E-4에서 테스트가 게이트를 쥔 동안 W1·W2·문답 결과 반영, `PROVIDER_UNAVAILABLE` 실패, RUNNING·PENDING 취소, `WORKER_INTERRUPTED`·`QUEUE_EXPIRED` 복구가 모두 커밋됐다. 그 SQL에는 `creator_profile` 잠금 읽기가 없었다(W1 반영의 출처 판정은 잠금 없는 일반 읽기로 읽음). 복구된 작업에 늦게 온 결과는 저장되지 않았다. 전 조합에서 1213·1205·예상 밖 예외·데이터 불일치는 0건이었다. 관찰한 일정에 대한 결과이며 모든 실행 순서에 교착이 없다는 증명은 아니다.
- **R1-3-F 실행 예약 1205**: 잠금 대기 2초 풀에서 게이트를 쥔 경우와 대상 `ai_job` 행을 쥔 경우 각 5회 시험했다. 예약은 약 2.02초 뒤 실제 MySQL 1205(`PessimisticLockingFailureException`)로 끝났다. 트랜잭션은 롤백됐고 작업은 PENDING이었으며 상태·version·`created_at`·`updated_at`·`started_at`·`finished_at`·취소·오류·토큰·제공자·모델 13개 열이 불변이었다. 제공자 0회·결과 0건이고, FAILED·CANCELLED 전이와 새 작업·새 멱등 키도 없었다. 같은 작업을 다시 실행하면 SUCCEEDED였다(version 0→2). 운영 `AiJobWorker` 경로에서는 1205가 ‘could not be run’ 경고로 1회 기록됐다. `inFlight`와 워커 스레드는 잠금이 남은 동안에도 비워졌고, 잠금 해제 뒤 다음 배정에서 SUCCEEDED가 됐다. 접수 API의 1205는 계속 HTTP 503이다(기존 시험). 예약의 1205는 응답이 없고 작업이 다음 배정을 기다릴 뿐이다.
- **R1-3-G 지연·게이트 경합 측정**(한 개발 PC의 로컬 MySQL, 소규모 데이터, 성능 보장 아님, 합격 기준 없음). 단위는 ms이고 중앙값/p95이며 표본 수가 100 미만이라 p99는 생략했다. 단일 JVM, W1 접수 5건 동시 × 6회:
  - 실행 예약 없음: 클라이언트 53.1/78.8, 접수 게이트 28.6/53.7
  - 슬롯 여유와 예약 2건 동시: 64.0/147.5, 게이트 34.4/68.7, 예약 트랜잭션 15.1/34.3, 예약 게이트 4.9/25.6
  - 슬롯이 찬 상태에서 디스패치 루프 2개(50ms, 30회 모두 슬롯 부족): 54.0/99.7, 게이트 34.5/71.7, 예약 트랜잭션 8.6/70.1, 예약 게이트 1.4/51.1
  - 커밋 전 상품 INSERT 뒤(대기 확인 후 100ms 보유): 예약 실행 130.0, 접수 클라이언트 142.0, 두 게이트 구문 약 117. 대기는 보유 시간만큼이다.
  두 JVM(W1 2건 + 문답 1건 × 8회):
  - 슬롯 찬 상태에서 두 워커 디스패치: 클라이언트 54.4/398.6(최대 1건 이상치). P 예약은 슬롯 부족 35회이며 예약 트랜잭션 4.0/96.9, 게이트 0.6/131.3, 3.5초 창이다.
  - 접수·예약 동시 경쟁: 43.8/138.6. P 시작 17, 자식이 8건을 실행했다.
  같은 실행의 기존 기준선은 워커 없는 두 서버 교차 71.1/119.9와 단일 JVM 기존 시나리오(단일 20.8/26.9 등)다. 앞선 개별 실행에서는 같은 두 JVM 시나리오가 56.3/95.1·34.0/64.8이었다. 1205·1213은 0건이고, 처리 작업은 모두 완료(SUCCEEDED 또는 의도한 취소)됐으며 만료는 없었다. R1-2 이전에는 실행 예약이 게이트를 쓰지 않았으므로 같은 조건의 비교 자료가 없다. 따라서 개선이나 저하를 단정하지 않는다. 측정값의 변동(전체 회귀 중 p95 이상치)은 같은 PC의 동시 부하 영향으로 본다(추론).
- **워커 사전 조회 판단**: 기존 구조 유지를 권고한다. 근거는 다음과 같다. 슬롯 부족 예약 1회의 게이트 보유는 짧고(예약 트랜잭션 중앙값 4~9ms, 게이트 구문 중앙값 1ms 안팎), 슬롯이 찬 상태의 접수 중앙값이 예약 없는 기준선과 같은 범위였다(54.0 대 53.1). 1205·1213도 없었다. 다만 슬롯이 차 있으면 JVM마다 폴링 주기당 최대 `ai.max-running`회의 거절 예약이 게이트를 잠깐 쥔다(2 JVM·50ms면 초당 수십 회). JVM 수를 늘리거나 폴링을 줄이면 다시 측정한다. 사전 조회를 도입해도 DB 예약의 게이트 아래 RUNNING 판정을 대체하지 않는다.
- 기존 테스트 4개 조정 재검토(`AiJobAcceptanceGateServerMysqlTest`, `ProductDescriptionGenerationServerMysqlTest`, `ProductDescriptionGenerationConcurrencyMysqlTest`, `ProductDescriptionGenerationMysqlTest`): 원래 목적이 유지된다(결과 반영·취소·조회가 게이트를 기다리지 않음, 문서 잠금 대기 비교착, SQL 순서, 미커밋 브랜드 문서가 입력이 아님). 새 계약(예약은 게이트를 기다렸다가 시작)은 PROCESSLIST 대기와 `isDone()==false`로 실제 경합을 만들어 확인하며, 타임아웃은 늘리지 않았다. FK 공유 잠금 대기를 실제 미커밋 INSERT로 확인하는 일은 E-3이 보강했다.
- 관찰된 동작(계약 위반 아님): 빈 스레드가 2개인 JVM은 PENDING 두 건을 함께 넘기고 두 예약이 게이트에서 경쟁하므로, 시작 순서가 생성 순서와 다를 수 있다. 전역 RUNNING 한도는 유지됐다.
- 전체 회귀(D 순서 가정 수정 뒤 최종 실행): `compileJava` 성공, `bootJar` 성공이다. `test`는 1,065건 중 1,064 PASS·0 FAIL·1 SKIP(R1-2와 같음, Windows 심볼릭 링크 권한)이다. `integrationTest`는 591건 중 584 PASS·0 FAIL·7 SKIP(R1-2 567건 대비 신규 24건, SKIP은 빈 스키마·V9 업그레이드 일회성 Flyway로 사유 동일)이다. 이 실행 전 전체 실행 1회에서는 D가 ‘살아 있는 JVM의 첫 시작 작업 = W1’을 가정해 실패했다(문답이 먼저 시작됨, 위 관찰 동작). 그래서 시험만 순서 무관으로 고쳤고, 이후 개별 1회·전체 1회 통과했다. 실행 전후 격리 DB 업무 행은 시작 초기화 행만 남았다(`ai_job` 0). 자식 JVM과 임시 디렉터리도 남지 않았다.
- 증명하지 못한 위험·남은 일: 1213 미관찰은 교착 부재의 증명이 아니다. 자식 JVM 내부의 예약 시간은 계측하지 않았다(부모만 계측). 강제 종료 뒤 고아는 기본 설정에서 180초 동안 슬롯을 막는다. 그동안 실제 외부 호출 수는 DB 한도보다 클 수 있고, 외부 제공자의 처리·과금은 보장 범위 밖이다. 같은 DB를 쓰는 JVM이 `ai.max-running`을 다르게 쓰면 절대 상한은 보장하지 않는다. R1-3 판정: **PASS**(필수 A~G, 회귀 신규 실패 0, 외부 AI 0회, 제품·스키마 변경 0). W2-3-7A 전체 PASS와 develop 병합 가능 여부는 W2-3-7A-R1-4 최종 검증과 W2-3-7B 브라우저 회귀 뒤에 판단한다.

**W2-3-7A-R1-4 최종 백엔드 회귀·문서 확정** (2026-12-03, `feat/api-content-review-generation`, 기준 `1f0c59b`, HEAD `12d7cd8` 위 미커밋, 수정 20·미추적 6)

- 범위: 코드는 바꾸지 않았다(문서 기록만). 제품 실행 로직 변경은 `AiJobExecution`에 한정되고 `AiJobRepository`·`AiJobAcceptance`·`AiJobWorker`·`CreatorProfileRepository`는 주석(Javadoc)만 바뀐 상태다. 목적별 제공자·target, 공개 API·DTO·오류 코드, 기본 설정값, 프론트, Flyway(V1~V9)는 변경이 없다. 임시 변이 코드·디버깅 코드·고정 PID/포트·외부 호스트·실제 키는 새 파일에서 발견되지 않았다. Worker 사전 조회는 추가하지 않았다. 변경 보존: R1-3 시작 때 저장한 R1-2 diff와 비교해 비문서 16개 파일이 바이트 단위로 같고 `AiJobRunningLimitMysqlTest`의 해시도 같다. R1-2 이전 단계와 비교할 스냅샷은 없어 그 이전의 바이트 보존은 단정하지 않는다. 문서 3개는 의도한 추가만 있다(API.md는 4.2·8.9절의 ‘R1-3에서 한다’ 두 문장을 결과로 교체).
- 최종 실행 계약(소스 확인): 실행 예약은 짧은 자기 트랜잭션에서 `ai_job` 행 `FOR UPDATE` → PENDING이 아니면 게이트 없이 종료 → `creator_profile` 게이트 → RUNNING 수(게이트 뒤 첫 일반 읽기) → 한도 미만일 때만 PENDING→RUNNING 후 커밋이다. 슬롯이 없으면 아무것도 쓰지 않아 PENDING과 모든 열이 그대로다. 제공자는 커밋 뒤 트랜잭션 밖에서 호출하고 그동안 게이트를 쥐지 않는다. 호출자의 트랜잭션 안에서 `run()`을 부르면 거절한다. 결과 반영·취소·복구는 게이트를 쓰지 않는다. 미완료 10·60초 5건·전역 RUNNING 2의 세 한도와 멱등 키·요청 해시 처리는 그대로다.
- 강제 종료 복구 테스트 재실행: `--rerun`으로 3회 실제 실행했다(UP-TO-DATE 아님; 실행 시각·PID·소요 시간이 모두 다름, 각 29~46초). 세 번 모두 통과했고 실제 자식 JVM 강제 종료(PID 10928·31976·34464), 복구 전까지 고아 RUNNING의 슬롯 점유, `WORKER_INTERRUPTED` 전이(시작→복구 15.08~15.15초), 슬롯 반환 뒤 다음 작업 실행, 고아 작업 재실행 0회, 자식 JVM·임시 디렉터리 정리를 확인했다. 어느 작업이 먼저 시작되든 통과하는 시험이지만 이 3회에서 먼저 시작된 작업의 종류는 기록하지 않았다.
- 전체 회귀(최종 작업 트리, 강제 재실행): `compileJava`(`--rerun-tasks`) 성공. `test`(`--rerun`) 1,065건 중 1,064 PASS·0 FAIL·1 SKIP(Windows 심볼릭 링크 권한, R1-3과 같음). `bootJar`(`--rerun-tasks`) 성공. `integrationTest`(`--rerun`)는 같은 트리에서 세 번 실행했다. ① 591건 중 583 PASS·**1 FAIL**·7 SKIP, ② 583 PASS·**1 FAIL**·7 SKIP, ③ 584 PASS·0 FAIL·7 SKIP(R1-3과 같음; SKIP 7건은 빈 스키마·V9 업그레이드 일회성 Flyway로 사유 동일). 새 SKIP은 없다. 합계는 ③ 기준으로 1,648 PASS·0 FAIL·8 SKIP이다. ①②의 실패는 R1-2·R1-3이 건드리지 않은 `ProductDescriptionOnboardingConcurrencyMysqlTest`의 서로 다른 메서드다(① `preparationIsNotBlockedByAConfirmationHoldingTheOnboardingRoot`, ② `preparationAtItsInsertAndConfirmationBothFinish`). 둘 다 요청 스레드가 잠금을 쥘 때까지 ‘대기 없이 최대 20번’ 시도하는 폴링(`awaitRootHeld`·`awaitBlocked`)이 true가 되지 못한 경우(`Expecting value to be true but was false`)이며, ①은 클래스 전체가 0.175초에 끝났다.
- 간헐 실패의 판단(원인 미확정): 이 시험은 EP-WR-12 준비와 문답 승인의 잠금만 다루고 SQL로 직접 준비하며 `AiJobExecution`·워커·`ai_job` 실행을 거치지 않는다(코드 확인). 같은 클래스는 단독 `--rerun` 6회 모두 통과했고, R1-3의 전체 실행 2회와 이번 ③도 통과했다. 새 시험 클래스 3개(`AiJobMultiJvmExecutionMysqlTest`·`AiJobClaimLockOrderMysqlTest`·`AiJobClaimLockTimeoutMysqlTest`, 23건)를 제외한 대조 전체 실행 1회(568건 중 561 PASS·0 FAIL·7 SKIP)도 통과했다. 대조는 1회뿐이어서 새 시험이 같은 테스트 JVM의 부하를 늘려 이 폴링을 흔드는지, 폴링 자체가 부하에 약한 기존 불안정성인지는 구분하지 못했다. 서버 쪽 오류·교착(1213)은 로그에 없었고 1205는 폴링이 일부러 만드는 것이다. R1-2 이전 코드로 같은 전체 실행을 해 보지 않았으므로 기존 불안정성이라고 단정하지 않는다. 시험을 고치거나 완화하지 않았다.
- 성능·추가 최적화 판단: 기존 구조를 유지한다(R1-3 측정 참조). 현재 프로젝트 규모에서는 추가 최적화를 하지 않는다. JVM 수를 늘리거나 폴링 주기를 줄이면 다시 측정한다. DB RUNNING 사전 조회를 도입하더라도 예약 안의 전역 판정을 대체하지 않는다. R1-2 이전 같은 조건의 측정 자료가 없어 성능 개선·저하를 단정하지 않는다. 두 JVM에서 슬롯이 가득 찬 경우 접수 p95가 398.6ms(중앙값 54.4)까지 오른 표본이 있었고(앞선 실행은 95~99ms), 자식 JVM 내부의 예약 시간은 계측하지 않았다.
- 남은 운영상 제약(추가 구현하지 않음): (1) 같은 DB를 쓰는 모든 워커의 `ai.max-running`이 같아야 한다. (2) 프로세스가 강제 종료되면 고아 RUNNING이 복구 전까지 슬롯을 점유한다. (3) 기본 RUNNING 만료는 180초이고 복구는 `ai.recovery-interval`(기본 30초) 주기로 돌아 실제 복구는 그만큼 더 늦을 수 있다. (4) 외부 제공자에 이미 전달된 요청은 JVM 종료 뒤에도 외부에서 계속 처리될 수 있다. (5) 그래서 장애 복구 직후 외부 제공자 안의 진행 요청이 일시적으로 2개를 넘을 수 있다(루프백에서 처리 중 요청 3을 관찰). (6) 생성 순서와 실제 시작 순서는 같지 않을 수 있다(빈 스레드가 둘인 JVM은 PENDING 두 건의 예약이 게이트에서 경쟁). (7) 1213 미관찰은 모든 교착 부재의 증명이 아니다. (8) JVM 수·폴링 주기를 바꾸면 성능을 다시 검증한다. 이 목록은 공개 계약 위반이 아니라 관찰된 동작과 한계다.
- 판정: **W2-3-7A-R1-4는 PARTIAL**이다. R1-2·R1-3 필수 검증은 모두 유지됐고 최종 트리에서 `test`와 `integrationTest`(3회 중 1회)가 통과했지만, 같은 트리의 전체 `integrationTest`가 3회 중 2회 기존 시험의 간헐 실패로 끝나 ‘전체 회귀의 안정적 통과’를 입증하지 못했다. 이 실패의 원인(새 시험의 간접 영향 또는 기존 폴링의 불안정성)이 정해질 때까지 **W2-3-7A 전체 PASS로 확정하지 않는다.** 결정 선택지: 기존 불안정성으로 받아들이고 진행, 해당 시험의 폴링을 별도 작업으로 보강, 또는 R1-2 이전 코드의 같은 전체 실행으로 기존 여부를 확인. W2-3-7B(브라우저 회귀·최종 통합)가 남아 있으므로 W2-3 전체 완료나 develop 병합 가능 상태가 아니다. 실제 외부 AI 호출 0회, 스키마·제품 코드 변경 없음. 격리 DB는 실행 전후 시작 초기화 행만 남았고(`ai_job` 0) 자식 JVM·임시 디렉터리는 남지 않았다.

**W2-3-7A-R1-4-R1 온보딩 동시성 시험 간헐 실패 분석·보강 및 재개 검증** (2026-12-03, `feat/api-content-review-generation`, 기준 `1f0c59b`, HEAD `12d7cd8` 위 미커밋, 수정 21·미추적 6)

- 범위와 보존: 바뀐 것은 `ProductDescriptionOnboardingConcurrencyMysqlTest` 하나(+71/−12)와 문서 3개다. 제품 코드·스키마(V1~V9)·프론트·다른 시험은 바꾸지 않았다. 작업 시작 때 저장한 26개 파일(수정 20·미추적 6)의 SHA-256이 종료 때도 모두 같다. 실제 외부 AI 호출 0회. 기존 개발 서버·Gradle 데몬은 건드리지 않았다.
- 실패한 두 메서드와 목적: ① `preparationIsNotBlockedByAConfirmationHoldingTheOnboardingRoot` — 문답 확인(DIRECTION 승인·ABOUT 수락)이 문답 루트 잠금을 쥔 채 자기 행을 기다리는 동안 EP-WR-12 준비가 막히지 않아야 한다. ② `preparationAtItsInsertAndConfirmationBothFinish` — 준비가 work·product 공유 잠금을 쥔 채 INSERT에서 멈춘 상태에서 문답 확인을 시작해도 둘 다 끝나야 한다. 두 실패 모두 이 잠금 상태를 관측하는 단계(`awaitRootHeld`·`awaitBlocked`)의 `Expecting value to be true but was false`였고 서버 오류·1213은 없었다.
- 확인한 사실(코드): 관측은 `innodb_lock_wait_timeout=1`로 같은 행을 잠가 보아 **타임아웃이 나면 요청이 쥐고 있다**고 판정한다. 기존 폴링은 이 시도를 ‘대기 없이 최대 20회’만 했다. 락이 아직 없으면 시도가 즉시 성공하므로 20회가 수십 ms에 소진되고, 그 사이 요청 스레드가 락에 닿지 못하면 `false`가 된다. 이는 업무 잠금 계약 위반이 아니라 ‘잠금 상태를 관측하지 못한 것’이다.
- 재현(수정 전 시험, CPU 부하용 PowerShell 스핀 프로세스 40개): 3회 중 2회 실패(1개·3개 메서드, 모두 위 assertion). 부하 18개 1회·무부하 1회는 통과했다.
- 측정(수정 뒤 시험, 부하 없는 단독 5회): 락 관측 40건 중 **10건이 20회를 넘는 시도**(최대 147회·3.1초)가 필요했다. 즉 기존 20회 한도는 부하 없이도 모자랄 수 있었다. 한계: R1-4의 실제 실패 로그는 이후 보고서 덮어쓰기로 남아 있지 않아 그 실패가 정확히 이 경로였는지는 직접 확인하지 못했다(증상은 같다). R1-4 때의 단독 6회 통과와 이번 분포의 차이는 실행 환경 속도 차이로 추정할 뿐 검증하지 않았다. 요청이 락에 닿는 시간은 환경에 따라 달라진다.
- 보강 내용: 시도 횟수 대신 **최대 10초의 시간 기준 폴링**으로 바꿨다(`OBSERVATION_LIMIT_MS`). 요청 Future가 락 관측 전에 끝나면 즉시 실패한다. 실패 시에만 경과 시간·시도 횟수·요청 상태·예외·같은 스키마의 MySQL 세션(쿼리 100자)·Hikari 풀 상태를 메시지에 붙이고(헤더·본문·키 없음), 성공 시에는 `W1-OB-WAIT` 한 줄(시도·경과)을 남긴다. 잠금 assertion·`sleep`·SKIP 변경은 없다.
- 10초 한도의 유효성: 잠금 보유자는 `locked` 신호 뒤 15초 안에 풀리지 않으면 `IllegalStateException`으로 끝나 시험이 실패한다. 관측은 `locked` 직후 같은 구간 안에서 시작하고 한도(10초)가 15초보다 짧으며, 그 뒤 같은 구간의 대기는 최대 1초(`stillRunningAfterOneSecond`)다. 따라서 보유자가 풀린 뒤의 거짓 통과는 생기지 않고, 풀리면 보유자 실패로 시험이 실패한다. 관측된 최대는 3.1초다.
- 재개 뒤 검증(부하 없음, 한 번에 Gradle 하나씩 순차, 실제 실행만 계산): ‘대상 클래스 단독 5회’ A1~A5는 각 7건 PASS·0 FAIL·0 SKIP이다. ‘혼합 3회’ B1~B3(온보딩·`AiJobMultiJvmExecutionMysqlTest`·`AiJobClaimLockOrderMysqlTest`·`AiJobClaimLockTimeoutMysqlTest`·`AiJobRunningLimitMysqlTest`)은 각 39건 PASS(289~325초)로, 전역 RUNNING 최대 2·1205·고아 복구 시험이 포함되어 통과했다. 전체 회귀는 `compileJava`·`bootJar`(`--rerun-tasks`) 성공, `test`(`--rerun`) 1,065건 중 1,064 PASS·0 FAIL·1 SKIP(Windows 심볼릭 링크 권한), `integrationTest`(`--rerun`) 3회 중 ① 591건 584 PASS·0 FAIL·7 SKIP, ② 584 PASS·0 FAIL·7 SKIP, ③ **실패**다. SKIP 7건은 빈 스키마·V9 업그레이드 일회성 Flyway 시험으로 사유가 같고 새 SKIP은 없다. 시험 메서드는 추가·삭제하지 않아 ①②는 R1-4 ③과 같은 수(합계 1,648 PASS·8 SKIP)다. 인위적 부하는 쓰지 않았다.
- ③의 실패(기록 유지): 570건 중 558 PASS·5 FAIL·7 SKIP이다(소요 953초, ①② 약 655초). 실패는 `AiJobAcceptanceTwoServersMysqlTest`의 클래스 초기화 1건(‘child server did not start within 35 s’, 이 클래스 22건이 실행되지 못함)과 `AiJobMultiJvmExecutionMysqlTest` 4건(‘child server … did not start within 45 s’)이다. 같은 실행에서 대상 온보딩 클래스는 7/7 통과했다. 실패는 약 3.5분 구간(두 클래스의 연속 실행)에 몰려 있고 그 앞(게이트·지연 시험)과 뒤(리비전 잠금 타임아웃 서버 시험)의 자식 JVM 시험은 정상이었다. 자식이 살아 있는데 `/actuator/health`가 200이 되지 못했다. 자식 서버 로그는 시험이 홈 디렉터리를 지워 남아 있지 않다. 원인은 **미확정**이며 가설은 호스트의 일시 지연, 기동 중 DB 대기이고 둘 다 확인하지 않았다. 제품 코드는 바꾸지 않았고 시험도 고치지 않았다. 마지막 성공 실행만으로 PASS를 선언하지 않기 위해 추가 반복은 하지 않았다.
- 정리: 시작 전 격리 DB에는 이전 시험의 잔여 업무 행 4건(`ai_job` 1·`choice_candidate` 3·`product` 1·`work_project` 1)이 있었고 종료 때는 없다. Flyway 9건과 시작 초기화 행은 그대로다. 자식 JVM·부하 프로세스·고아 시험 워커는 남지 않았고 기존 Gradle 데몬만 있다. 이전 중단 실행의 출처 불명 로그 4건은 증거로 쓰지 않았다. 메모리 부족 중단(40개 스핀 프로세스 실행 중)의 원인은 프로세스 수라는 추정이며 측정하지 않았다.
- 제외한 검증(실행·통과로 기록하지 않음): 인위적 고부하 5회, R1-2 이전 코드의 별도 환경 비교. 따라서 고부하에서의 안정성과 ‘기존 불안정성인지 새 시험의 영향인지’는 검증하지 않았다.
- 판정: **W2-3-7A-R1-4-R1은 PARTIAL**이다. 간헐 실패의 시험 관측 결함은 코드·재현·측정으로 식별했고 단독 5회·혼합 3회·단위 시험·`compileJava`·`bootJar`·`integrationTest` 2회가 통과했으나, `integrationTest` 3회 연속 통과 기준이 ③의 자식 JVM 기동 실패로 충족되지 못했다. **W2-3-7A 전체는 PASS로 확정하지 않는다.** 남은 일: ③ 계열(자식 JVM 기동 지연)의 원인 확인 여부 결정, W2-3-7B(브라우저 전체 회귀·최종 통합). W2-3 전체 완료나 develop 병합 가능 상태가 아니다.

**W2-3-7A-R1-4-R2 자식 JVM 기동 실패 진단·증거 보존** (2026-12-03, `feat/api-content-review-generation`, HEAD `12d7cd8` 위 미커밋, 수정 21·미추적 8)

- 범위: 시험 지원 코드·시험만 바꿨다. 제품 코드(`src/main`)·스키마(V1~V9)·프론트는 변경 0이고 시작 때 해시를 저장한 5개 `src/main` 파일은 종료 때도 같다. 실제 외부 AI 호출 0회. 인위적 부하·무제한 반복은 하지 않았다. 변경: ① `support/ChildStartDiagnostics`(신규), ② `ChildServerJvm`(스냅샷 대비 +27/−5, 기본 제한 45초 유지, 진단용 제한 오버로드 추가), ③ `AiJobAcceptanceTwoServersMysqlTest`의 자식 시작·대기 구간(35초 유지, 스냅샷 대비 54줄 차이), ④ `ChildServerStartDiagnosticsMysqlTest`(신규, 2건).
- 구조 분석: 자식 JVM 실행 도구는 둘이다. `ChildServerJvm`(MultiJvm 시험, 홈 `build/tmp/r13-<이름>-*`, 로그 `server.log`, 제한 45초)과 `AiJobAcceptanceTwoServersMysqlTest`의 인라인 `startChild`(홈 `second-server-*`, 로그 `server-b.log`, 제한 35초). 둘 다 같은 방식이다: 격리 대상 검증 → 테스트 클래스 경로를 뺀 클래스 경로로 `BackendApplication` 실행 → `ServerSocket(0)`으로 얻은 포트를 닫은 뒤 자식에 지정 → `/actuator/health`를 100ms 간격(요청 2초 제한)으로 확인. 로그는 자식 홈에 있고 기동 실패 때 `close()`/`stop()`이 홈을 지워 실패 메시지에는 로그 경로만 남았다. 이것이 R1-4-R1 ③에서 증거가 없었던 직접 이유다. TwoServers는 `@BeforeAll`에서 시작해 실패하면 클래스 초기화 실패 1건으로 집계되고 그 클래스의 나머지 22건은 실행되지 않는다(Gradle 집계 570 = 591−22+1). 제한 값은 R1-3 구현 때의 선택이며 측정 근거는 기록돼 있지 않았다.
- 보존 방식: 실패 직후·홈 삭제 전에 `build/child-start-failures/<UTC시각>-p<PID>-<이름>-<순번>`(고유·덮어쓰기 없음, git 제외)에 `report.txt`(시험 클래스·메서드, 실행 ID, PID, 포트, 시작·실패 시각, 경과·제한, 사유, 생존·종료 코드, 마지막 readiness 결과, 호스트 메모리·CPU, Java 프로세스, MySQL 연결 수와 이 스키마의 세션, 기동 단계별 첫 로그 시각, 로그 끝 40줄)와 `server.log`(전체), `threads.txt`(살아 있는 자식의 `jcmd Thread.print`, 15초 제한)를 쓴다. DB 비밀번호 값·`Authorization`·API 키·`password`·`secret` 줄은 쓰지 않는다(값 치환과 키워드 줄 가림). DB는 읽기 전용 조회만 하며 자식·DB 연결을 남기지 않는다. 성공한 기동은 PID·포트·준비 시간·자식의 `Started BackendApplication in` 값·연결 수를 `W2-3-7A-R2 child JVM started` 한 줄로 남긴다.
- 통제된 실패 검증(`ChildServerStartDiagnosticsMysqlTest`, 2회 실행 모두 통과): 제한을 2초로 줄인 기동은 ‘readiness timeout, process still alive’로 실패하고 보고서·로그·`Full thread dump`가 보존되며 두 번째 실패가 첫 증거를 덮어쓰지 않았다. 잘못된 `server.port` 값은 종료 코드 1·`alive=false`·자식 로그가 보존됐다. 두 경우 모두 비밀번호가 없고 자식 PID가 사라졌으며 `build/tmp`에 자식 홈이 남지 않았다. 시험은 자기 증거 디렉터리만 지운다.
- 집중 검증 2회(TwoServers·MultiJvm·진단 시험, 순차): **둘 다 실패**했다. 1회차 7건 중 4 FAIL(TwoServers 클래스 초기화 1·MultiJvm 3, 367초), 2회차 7건 중 5 FAIL(TwoServers 1·MultiJvm 4, 393초). 실패는 모두 자식 서버 기동 제한 초과이고 진단 시험 2건은 두 번 다 통과했다. 증거 9건(1회차 4·2회차 5)이 보존돼 있다.
- 원인 분석(확인한 사실): 9건 모두 자식은 **살아 있었고 진행 중**이었다. 스레드 덤프의 `main`은 RUNNABLE로 Hibernate 프록시 생성 중 클래스 로딩의 `File.exists`에 있었고(`cpu=16.9초/경과 35.8초`), 락 대기·종료·포트 충돌은 없었다(Tomcat이 지정 포트로 초기화됨). 로그 단계는 느리지만 계속 진행했다: 첫 로그까지 약 3.6초, Hikari 풀 시작 완료는 첫 로그 뒤 16~34초, JPA 초기화는 32~40초(9건 중 4건에서만 도달). DB는 정상이었다(연결 11개=TwoServers, 21개=MultiJvm, 모두 `Sleep`, 락 대기 없음). 호스트는 CPU 약 12~15%(1건 65%), 가용 메모리 3.7~4.0GB였다. 성공한 1건(MultiJvm `g-worker`)의 기동이 **43.2초**(자식 자체 41.1초)였다. 즉 이 환경에서 정상 기동이 35~45초 제한을 넘나들었다. 이는 R1-4-R1 ③과 같은 증상이다.
- 호스트 측정: 파일 존재 확인(`File.Exists`)이 호출당 약 120~270µs였다(프로젝트 classes·src·TEMP·System32·JDK lib·Gradle 캐시 모두 같은 규모, 비교용 루프 자체는 8.7µs). CPU·디스크 큐(≈0)는 한가했다. Windows Defender 실시간·온액세스 보호가 켜져 있으나 Defender 로그에 스캔 이벤트는 없었다. 따라서 ‘호스트 전반의 파일 시스템 호출 지연’까지는 측정했지만 원인이 실시간 보호인지 다른 필터인지는 **미확정**이고 호스트 설정은 바꾸지 않았다. 이 PC가 언제부터 느렸는지(오늘 B1~B3·C 1·2회차 때는 제한 안에 기동)는 기준 자료가 없어 모른다.
- 가설 구분: (1) 자식 프로세스 자체 실패: 아님(살아 있음·종료 코드 없음). (2) 메모리·CPU 부족: 가용 메모리 약 4GB·CPU 약 15%라 가능성 낮음. (3) Spring 초기화 지연: 맞음(클래스 로딩이 느림). (4) MySQL 연결·Hikari: 아님(풀 시작은 완료, 락 대기 없음). (5) Flyway·Hibernate 지연: 단계가 늦게 지나갔을 뿐 막히지 않음. (6) 포트 충돌: 아님. (7) readiness 관측 실패: 아님(자식이 실제로 아직 시작 전). (8) 이전 시험의 프로세스·연결 잔존: 시작 때 Java는 Gradle 데몬뿐이고 연결 수도 정상. (9) 기타: 호스트의 파일 호출 지연이 가장 유력하나 미확정.
- 관측한 위험(이번 실패의 원인은 아님): MySQL의 `Max_used_connections`가 150(`max_connections` 151)까지 올라간 적이 있다. 한도 초과 거절(`Connection_errors_max_connections`)은 0이지만 전체 `integrationTest`의 캐시된 컨텍스트와 자식 JVM이 합쳐 한도에 1 모자라게 근접한다. `Aborted_connects` 371의 출처는 확인하지 못했다.
- 제안(미적용): 이 환경의 정상 기동이 제한을 넘는다는 측정 근거(성공 43.2초, 실패 9건 진행 중)가 있으므로, 기동 제한을 같은 저장소의 선례인 `FlywayEmptySchemaServerMysqlTest`의 120초에 맞추는 것을 제안한다. 제한을 늘려도 기동이 끝나지 않는 실제 결함은 120초 안에 같은 방식으로 드러나고 증거가 보존된다. 제품 계약과 동시성 assertion은 바뀌지 않는다. 사용자 승인 뒤 적용해 집중 2회·전체 1회를 다시 실행한다.
- 검증 범위: `compileJava`·`bootJar`(`--rerun-tasks`) 성공, `test`(`--rerun`) 1,065건 1,064 PASS·0 FAIL·1 SKIP(시험 메서드 증감 없음). **전체 `integrationTest`는 실행하지 않았다**(집중 검증이 통과하지 못했고 같은 호스트 상태에서 같은 시험이 다시 실패할 것으로 예상되어 15분 이상을 쓰지 않음; 새 시험 2건 추가로 591+2건 예상). 따라서 R1-4-R1이 요구한 ‘`integrationTest` 3회 연속 통과’와 R2의 최종 회귀는 **충족하지 못했다**. 기준을 충족한 것으로 기록하지 않는다.
- 격리 DB: R1-4-R1 시작 때 있던 잔여 업무 행 4건(`ai_job` 1·`choice_candidate` 3·`product` 1·`work_project` 1)은 행 수만 기록했고 내용은 보지 못했다. 이 모양은 `ProductDescriptionOnboardingConcurrencyMysqlTest` 계열 픽스처(방향 후보 묶음 + 상품 + 작업)와 일치하고, `IsolatedRows.deleteAll`이 4개 테이블을 모두 비운다(소스 확인). 따라서 이전 중단 실행의 시험 데이터를 다음 시험의 `@BeforeEach`가 지운 것으로 **추정**하지만 어느 실행이 남겼는지는 확인하지 못했다. R2 시작과 종료의 행 수는 같다(시작 초기화 행만). 격리 DB를 임의로 초기화하지 않았다.
- 정리: 자식 JVM·시험 워커 없음(기존 Gradle 데몬만), `build/tmp`의 자식 홈 없음. 보존한 증거 9건은 `build/child-start-failures`에 의도적으로 남겼다(git 제외). 판정: **W2-3-7A-R1-4-R2는 PARTIAL**(원인 확인·증거 보존 장치·통제된 실패 검증 완료, 필수 통과 실행은 호스트 속도 제약으로 달성 못 함. 재현된 기동 실패가 미해결이라는 점에서 FAIL 조항에도 걸린다). **W2-3-7A 전체는 PASS로 확정하지 않는다.** 제품 결함은 발견하지 못했다. W2-3-7B는 기술적으로 시작할 수 있으나 W2-3-7A가 PASS가 아니라는 점은 사용자가 판단한다. develop 병합 가능 상태가 아니다.

**W2-3-7A-R1-4-R3 자식 JVM 기동 제한 120초 조정 및 최종 회귀** (2026-12-04, `feat/api-content-review-generation`, HEAD `12d7cd8` 위 미커밋, 수정 21·미추적 8 — 시작과 종료의 변경 파일 수가 같다)

- 승인 범위: 사용자가 R2의 제안(기동 제한을 `FlywayEmptySchemaServerMysqlTest` 선례의 120초로 맞춤)을 승인했다. 변경은 시험 코드 상수 두 개뿐이다. ① `support/ChildServerJvm.DEFAULT_START_LIMIT` 45초 → 120초, ② `AiJobAcceptanceTwoServersMysqlTest`의 인라인 `startChild` 35초 → 120초. 근거는 R2의 측정(성공 기동 43.2초, 실패 9건은 제한까지 ‘죽지 않고 계속 기동 중’, 스레드 덤프는 클래스 로딩의 파일 존재 확인)이다. 120초는 **최대 대기 시간**이다: 루프는 첫 `/actuator/health` 200에서 바로 반환하고, 자식이 종료되면 남은 시간을 기다리지 않고 진단 증거를 남기며 실패한다(소스 확인, 루프 구조 변경 없음). 120초를 넘는 값으로 더 늘리지 않았다.
- 변경하지 않은 것: `src/main` 제품 코드(260개 파일 해시 시작·종료 동일), 프론트(`frontend/src` 156개 해시 동일), 스키마(Flyway V1~V9, 마이그레이션 변경 0), AI 제공자 요청 제한·RUNNING/PENDING 만료·전역 RUNNING 2개·미완료 10개·60초 5개 접수 한도, readiness 판정 조건(200 응답), 자식 종료 처리, 동시성·업무 assertion, 진단 시험의 2초 제한과 `ChildStartDiagnostics`·`ChildServerStartDiagnosticsMysqlTest`(수정 0). MySQL 설정·Hikari·JVM 힙·Windows Defender 등 호스트 설정도 바꾸지 않았다. 시험 디렉터리는 두 파일의 해시만 달라졌다.
- 실행 전 환경: 가용 물리 메모리 약 5.3GB(전체 약 16GB), Java·Gradle 프로세스 없음, MySQL 8.0.44(`max_connections` 151, `transaction_isolation` REPEATABLE-READ), `Threads_connected` 1(조회 세션), `Max_used_connections` 150(이전 관측값이며 현재 연결 수가 아님), `Connection_errors_max_connections` 0, `Aborted_connects` 371(R2와 같고 출처 미확인). 격리 스키마는 시작 초기화 행만 있었다(`creator_profile` 1·`onboarding_progress` 1·`story_answer` 5, 업무 행 0, Flyway 9건).
- 집중 검증 2회(TwoServers 22건·MultiJvm 4건·진단 2건 = 28건, `--rerun`, 순차): **둘 다 통과**(2분 31초, 2분 15초). 클래스 초기화 실패 0, 새 증거 디렉터리 0. W1·W2·문답 성공 저장, 전역 RUNNING 최대 2, 실행 중 취소와 슬롯 반환, 강제 종료 뒤 고아 RUNNING 복구, 진단 기능은 기존 시험이 그대로 검증했다. 자식 JVM의 기동 시간(PID·포트는 실행마다 달라 XML에 보존): 1회차 6개 10.9·11.0·11.0·11.2·11.2·12.2초(최소 10.9·중앙값 11.1·최대 12.2), 2회차 6개 11.0·11.1·11.1·11.2·11.2·11.4초(최소 11.0·중앙값 11.15·최대 11.4). 종료 뒤 자식 JVM 없음.
- 전체 회귀(실제 실행, `--rerun`·`--offline`): `compileJava`와 `bootJar`는 입력이 같아 **UP-TO-DATE**였다(시험 실행 수에 넣지 않음). `test` 1,065건 1,064 PASS·0 FAIL·1 SKIP, `integrationTest` 593건(70개 클래스) 586 PASS·0 FAIL·7 SKIP(10분 1초), 합계 **1,650 PASS·0 FAIL·8 SKIP**. 예상 수와 같고 진단 시험 2건을 포함한다. SKIP 8개는 기존 사유와 같다: `ProductImageFilesTest` 심볼릭 링크 사용 불가(Windows) 1, `FlywayEmptySchemaServerMysqlTest` 빈 스키마용 DB URL 미설정 6, `FlywayV9UpgradeMysqlTest` `V8_UPGRADE_TEST_DB_URL` 미설정 1(신규 SKIP 0). 이 전체 실행의 자식 JVM 6개 기동은 16.1·17.3·18.0·22.0·23.5·24.7초(최소 16.1·중앙값 20.0·최대 24.7)로 집중 검증보다 느렸다(캐시된 컨텍스트와 연결이 함께 있음). 모두 이전 제한 35초 안이다.
- MySQL 연결: 전체 회귀 중 자식 시작 시점에 관측한 `Threads_connected` 최대 91(집중 검증 중 11~31), `Max_used_connections`는 150 그대로(새 최고치 없음), `Connection_errors_max_connections` 0, `Aborted_connects` 371 그대로. 한도 초과는 새로 발생하지 않았다. 종료 뒤 `Threads_connected` 1, 격리 스키마는 시작 초기화 행만 남았다. 연결 여유(최대 91/151)는 R2가 기록한 ‘1개’보다 컸으나 이는 관측 시점의 값이며 과거 150까지 오른 이력은 그대로다.
- 보존: R2 증거 9건(27개 파일)은 실행 전 해시를 저장했고 종료 뒤 해시가 모두 같다. `git diff --check` 통과, `git add`·commit·push·브랜치 전환 없음. 실제 외부 AI 호출 0회(시험은 mock·루프백 게이트웨이만 쓰며 BAZE 키를 설정하거나 실호출 시험을 실행하지 않았다).
- **해석상 주의(이 통과가 증명하지 않는 것)**: 이번 실행에서 자식 JVM은 모두 11~25초에 기동해 **이전 제한(35·45초)으로도 통과했을 시간**이다. 즉 R2의 실패를 일으킨 호스트 상태(성공 43.2초, 파일 호출 지연 약 120~270µs)가 이번에는 재현되지 않았고, 120초 제한이 ‘느린 호스트에서 통과시켜 준다’는 것은 **이번 실행으로 검증되지 않았다**. 호스트가 왜 빨라졌는지도 확인하지 못했다(R2의 가설 — 실시간 보호 등 — 은 여전히 미확정이고 Defender·호스트 설정은 바꾸지 않았다). 120초가 모든 환경에서 충분하다고 단정하지 않는다. 느린 상태가 다시 오면 제한 안에서 끝나는지, 넘으면 기존 진단이 증거를 남기는지로 판단한다.
- 완료 기준의 차이: 원래 R1-4의 기준은 ‘`integrationTest` 3회 연속 통과’였고 이는 충족하지 못했다(R1-4 PARTIAL, R1-4-R1 PARTIAL, R1-4-R2 PARTIAL 기록 유지). 사용자가 R3에서 기준을 ‘승인된 120초 적용 + 집중 검증 2회 통과 + 전체 `test`·`integrationTest` 1회 실제 통과 + 신규 FAIL·SKIP 0 + 제품 코드·스키마 변경 0 + 증거·진단 유지 + 외부 호출 0 + 정리·`git diff --check`·문서 정합성’으로 조정했고, 이 기준 아래에서는 모두 충족했다. 원래의 3회 연속 기준을 충족했다고 기록하지 않는다.
- 판정: **W2-3-7A-R1-4-R3은 조정된 기준에서 PASS**, **W2-3-7A 전체는 조정된 기준에서 PASS**(원래 3회 연속 기준은 미충족·대체). 호스트 지연의 근본 원인은 미확정이다. 제품 결함은 발견하지 못했다. 남은 위험: ① 느린 호스트 상태에서 120초 제한의 충분성 미검증, ② 1,205 등 이미 기록된 실행 예약·강제 종료 시 요청 처리 중 불일치(실제 외부 제공자의 처리·과금은 보장 범위 밖), ③ 연결 사용량이 과거에 150/151에 닿은 이력. 다음 작업은 W2-3-7B(브라우저 전체 회귀·최종 통합)이며 W2-3 전체 완료나 develop 병합은 그 뒤 별도 판단이다.

**W2-3-7B 브라우저 전체 회귀 및 최종 통합 검증** (2026-12-04, `feat/api-content-review-generation`, HEAD `c8be522`(W2-3-7A 커밋), 기준 `origin/develop` `1f0c59b`, 작업 트리 깨끗)

- 시작 상태: `git fetch origin develop` 성공, `origin/develop`은 예상과 같은 `1f0c59b`, develop이 HEAD의 조상(HEAD는 develop보다 7커밋 앞섬), W2-5A(PR #36)·W2-3-7A 커밋 포함, 작업 트리 깨끗. 하위 `AGENTS.md`는 없다. 7A에서 시험한 `backend/src/main`(260개)·`backend/src/test`(187개)·`frontend/src`(156개)의 파일별 SHA-256 목록이 현재 트리와 같고 마이그레이션은 V1~V9(9개)다. 이 7B에서 제품 코드·테스트·스키마·프론트 소스를 바꾸지 않았다. 따라서 7A의 백엔드 결과(`test` 1,064 PASS·1 SKIP, `integrationTest` 586 PASS·7 SKIP)는 같은 코드에 대한 결과로 그대로 활용했고 백엔드 전체 시험은 반복하지 않았다.
- 환경: 실제 백엔드 jar(`bootJar`, 7A와 같은 입력으로 UP-TO-DATE) + Vite 5187(프록시 `/api` → 8080) + 격리 MySQL `ax_coaching_isolated_test`(MySQL 8.0.44, Flyway 9건 검증·최신, 서버 로그로 확인) + 서버 mock AI 제공자 + 전용 사진 폴더. 루트 `.env`의 개발 DB는 쓰지 않고 `DB_*`를 `TEST_DB_*`로, `BAZE_BASE_URL`을 닫힌 루프백 `http://127.0.0.1:1`, 키를 자리표시자로 덮어 외부 주소로 나갈 수 없게 했다. 브라우저는 설치된 Playwright 1.64.1 + Chromium 1248(저장소 밖 `playwright-core`를 `PW_CORE`로 지정, 이 저장소에는 설치하지 않음), DB 확인은 `mysqlsh`. 가용 메모리 약 2.9~4.1GB, 사용자의 Chrome 17개·Gradle 데몬 1개는 건드리지 않았다. 이 작업이 띄운 서버·Vite만 PID로 종료했다. 서버 인자는 스크립트 머리말의 두 묶음을 썼다(`mock-delay=PT2S`·`rate-limit=200`, 그리고 `PT3S`·`max-running=1`; 문답 후보 시험은 단계별 인자).
- 기존 온보딩·제작 작업 회귀(실제 브라우저 + 실서버 + 격리 MySQL, 모두 `--isolated`): `server-choices` 단계 1(10 PASS 줄: 202·mock 작업 PENDING/RUNNING/SUCCEEDED·2초 폴링·D-ON-01·서버 후보 3안)·단계 2(2), `server-writes` 9, `server-checkpoints` 9, `server-products` 정상 10(소개→작가 소개→처음 이야기→브랜드→상품·사진→디자인→완료→관리, 신규 제작 작업 포함)·`live-faults` 19(응답 유실·409·부분 실패·상한)·`live-reload` 6(사진 업로드 응답 유실 후 새로고침), `server-hang` 6(무한 대기 요청의 60초·120초 한도), `server-work/live-paging` 1(작업 목록 100건 초과). 모두 종료 코드 0이며 첫 실행 실패는 아래에 따로 적었다.
- W1 상품 소개글 전체 회귀: 모의 HTTP 6개(`verify` 5·`verify-editor` 13·`verify-generation` 15·`verify-results` 17·`verify-confirm` 29·`verify-export` 22, 합계 101 PASS 줄, W2-5A 기록과 같음; `verify-export`는 Git의 `pdftotext`를 이 프로세스 PATH에 더해 실행)와 격리 실서버 8개(`live` 7·`live-editor` 7·`live-generation` 8·`live-results` 8·`live-confirm` 12·`live-export` 7·`live-flow` 4·`live-zoom` 2, 합계 55 PASS 줄). 작업 생성·PENDING/RUNNING·폴링·성공 반영·본문 수정과 저장·버전 기록·재개·확정·내보내기·이탈 뒤 재접속·생성 실패 안내·중단까지 기존 스크립트가 다룬다. `live-baze.cjs`는 실제 외부 BAZE를 호출하므로 **의도적으로 실행하지 않았다**(W1의 실호출 검증은 2026-11-27 W1-4-5-B 기록 그대로).
- W2 검토 API 실서버 검증(EP-RV-01~03, D-AI-01·02, 격리 MySQL, mock 제공자, 서버 `127.0.0.1:8080` 직접 호출 + DB 직접 대조; 기존에 라이브 도구가 없어 임시 스크립트를 저장소 밖에 두었고 저장소에는 추가하지 않았다): 현재 글 ≠ 확정본인 W1 문서 하나로 확인했다. ① 거절 경로 9건이 계약과 같다(키 없음 400·알 수 없는 필드 400·`expectedVersion` 누락 422·ID 형식 오류 400·없는 문서 404·낡은 문서 version 409 `VERSION_CONFLICT`(`details.resourceType=CONTENT_DOCUMENT`·`currentVersion`)·현재가 아닌 버전 409 `CURRENT_REVISION_CHANGED`·다른 문서의 버전 404), 이때 작업·검토·버전·문서가 바뀌지 않는다. ② 202 `AiJobAccepted`(`Location`·`statusUrl`·`purpose=CONTENT_REVIEW`·PENDING 또는 RUNNING, `ai_job` 행은 provider mock·문서 상품), 접수는 문서 version·포인터를 바꾸지 않고, 같은 키·같은 본문은 같은 작업을 `meta.replayed=true`로, 같은 키·다른 본문은 409 `IDEMPOTENCY_KEY_REUSED`로 돌려주며 새 작업을 만들지 않는다. ③ 상태는 전진만 하고 SUCCEEDED에서 결과 링크 `/api/reviews/{id}`(문서·원문 버전 ID 일치), `simulated=true`, `sourceChanged=false`. ④ EP-RV-03 상세와 EP-RV-02 이력: 최신순, 버전 필터(이 문서의 다른 버전은 빈 목록, 다른 문서 버전 404), 알 수 없는 query 400·`size=0` 422, 없는 검토 404·형식 오류 400. ⑤ 새 키의 ‘다시 검토’는 새 작업·새 검토이며 현재 글·확정 포인터·문서 version·확정본 `confirmed_at`·버전 수가 그대로다. ⑥ 프로필을 바꾸면 기존 검토의 `sourceChanged=true`(작업과 같은 기준, 영속 컬럼 아님), 본문은 계속 읽힌다. ⑦ D-AI-02 취소는 CANCELLED이며 4.5초 뒤에도 유지되고 검토 행이 없고 종료 상태 재취소는 200 no-op. ⑧ 접수 직후 직접 수정(EP-WR-08): 검토는 SUCCEEDED로 저장되고 `isCurrentRevision=false`·원문 스냅샷은 수정 전 본문이며 현재 글·확정 포인터·문서 version은 그대로, 오래된 원문 재검토는 409 `CURRENT_REVISION_CHANGED`, 새 current로는 202 → 성공(`isCurrentRevision=true`). ⑨ 제안이 생기는 본문(앞줄에 이모지, 공백 두 칸이 든 문장형 줄 4개)에서 제안은 상한 3개이고 순번 1~3, 위치가 UTF-16이며(`substring(start,end)` = `originalText` = 본문의 유일한 일치, 코드 포인트 기준으로는 어긋남을 확인), `replacementText`는 연속 공백을 줄인 줄이고 `decision=PENDING`·`appliedRevisionId=null`·version 0, API 응답이 DB 행과 같다. ⑩ 실패 계약: 루프백(닫힌 포트) BAZE로 접수하면 202 → `FAILED`(`errorCode=PROVIDER_UNAVAILABLE`, provider `baze`, 토큰 null, 결과 링크 없음), 검토 행·버전이 없고 문서가 그대로이며 같은 키 재전송은 `replayed=true`·FAILED를 돌려주고 이력에는 나타나지 않는다. 키가 없는 서버는 접수가 503 `AI_NOT_CONFIGURED`이고 `ai_job`·검토·버전 행이 생기지 않는다. 종료 시점의 ‘제안 결정·REVIEW_APPLIED 행 0’도 확인했다(EP-RV-04·05는 미구현 범위).
- REVIEW_APPLIED 호환: `verify-review-applied.cjs` 21 PASS 줄과 `--accessibility`(1440×900·768×1024·375×812·720×450·384×512·320×256) 27 PASS 줄이 종료 코드 0으로 통과했다(모의 HTTP, 현재 글·확정본·버전 목록·상세, 4·5·7단계 ‘검토 제안 반영’ 표시·사실 확인 안내, 읽기 전용 보기, `AI_GENERATED`만 고르기, 공통 AI 생성·작업 조회 요청 0회와 pageerror 없음). 격리 MySQL의 응답 쪽 호환(`ReviewAppliedCompatibilityApiMysqlTest` 2건 통과)은 7A 전체 `integrationTest`의 586 PASS에 포함된 같은 코드의 결과를 활용했고 다시 돌리지 않았다. 라이브에서 `REVIEW_APPLIED` 행을 만들지 않았다(만드는 EP-RV-05는 W2-4 범위이고 DB를 직접 고쳐 만들지 않음). 캡처 17개는 `docs/verification/server-writing/out/review-applied/`(Git 추적 제외 `out/`)에 있다.
- 오류 집계: 모든 실행 로그에서 실행 중 `pageerror`·미처리 오류 메시지는 없었고(‘pageerror 없음’ 확인 문구·장애 시나리오 설명의 5xx 언급만 있음), mock 서버 로그의 ERROR는 0줄이다. 루프백 BAZE 서버 로그의 WARN 2건(`BAZE chat call failed: ConnectException`)은 위 ⑩의 의도된 실패 2회에 대응한다. 서버(루프백 BAZE 실행 중)의 비루프백 TCP 연결은 0개였고 서버 로그에 `api.baze.co` 언급은 0건이다. 기록하지 못한 것: 화면 낭독기·인쇄 대화상자 수동 확인은 이번 범위에서 하지 않았다.
- **첫 실행 실패와 도구 결함(삭제하지 않고 기록)**: (1) `server-choices` 단계 1 첫 실행 실패(`mock-delay`·`rate-limit` 인자 누락으로 작업이 즉시 끝나 ‘정리하고 있어요’ 문구를 볼 수 없었음). 원인은 이 작업의 도구 결함이다(PowerShell `-File`에 배열 인자를 넘겨 첫 요소만 전달). 같은 시점에 DB 비우기 도구도 `mysqlsh` 비밀번호 줄바꿈으로 인증에 한 번 실패했다. 둘 다 고친 뒤 DB를 정상 절차로 비우고 처음부터 다시 실행해 통과했다. 앱 결함이 아니다. (2) `verify-results`(모의 HTTP) 첫 실행이 마지막 구간(E35·36) 첫 단계 진입 대기 시간 초과로 17개 중 13개 구간까지 통과 후 실패했고, 같은 스크립트 재실행은 17/17 통과했다. (3) `server-checkpoints/live.cjs` 첫 실행이 6개 구간 통과 후 ‘확정 문구 변경 뒤 진입 시 BRAND 정리 재빌드’ 단언(앱의 `BRAND/build` POST 호출 횟수 ≥ 3)에서 실패했고(그 앞의 브랜드 문서 v2→v3·정리 상태 READY·미확인 단언은 통과), 빈 스키마에서 한 번 더 실행하자 9/9 통과했다. (2)·(3)의 **원인은 확인하지 못했다.** 사실은 다음뿐이다: 두 실패 모두 재현되지 않았고, 프론트 소스는 `origin/develop`과 같으며(문서 `DESIGN.md`만 다름), 문답·정리(onboarding) 패키지의 제품 코드는 develop과 같고, 실행 시점에 호스트의 가용 메모리가 약 3GB이고 사용자 브라우저가 열려 있었다. (3)은 호출 횟수를 요청 기록으로 세는 단언이라 요청 시점과 집계 시점의 경합일 가능성이 있으나 확인하지 않았다. 이 두 건을 결함으로도 호스트 탓으로도 확정하지 않으며 남은 위험으로 둔다. (4) W2 API 임시 스크립트도 세 번 고쳤다(제안 원문이 ‘공백만’이 아니라 ‘문장형 줄 전체’라는 mock 규칙·B14.5 유일 일치 규칙을 잘못 가정, 같은 본문 재저장은 no-op 200, 실패 필드명 `errorCode`). 계약·소스와 대조해 스크립트의 가정을 고친 것이며 제품 동작은 바뀌지 않았다.
- 프론트엔드: `package.json`에는 `dev`·`build`·`lint`·`preview`만 있고 `test` 스크립트가 없다. `npm run lint` 종료 코드 0(경고·오류 0), `npm run build` 종료 코드 0(`✓ built`; 500 kB 초과 청크 안내는 기존과 같은 정보성 경고).
- MySQL 관측: `max_connections` 151, 종료 때 `Threads_connected` 1, `Max_used_connections` 150 그대로(새 최고치 없음), `Connection_errors_max_connections` 0(한도 초과 없음). `Aborted_connects`는 371 → 645로 늘었다. 이 작업이 `mysqlsh`로 DB를 수백 번 조회했고, 같은 조회 한 번이 카운터를 1 올리고 `mysql` 클라이언트는 올리지 않음을 측정했다(검증 도구의 부작용으로 판단, 제품 연결 문제 아님).
- 실제 외부 AI 호출: **0회**. 모든 라이브 실행의 provider는 mock이고, 실패 계약 확인용 2건만 provider `baze`로 기록됐으나 요청은 닫힌 루프백 `127.0.0.1:1`로만 갔다(기본 URL을 명령행 인자로 고정, 위 연결·로그 확인). `ai_job.input_tokens`·`output_tokens`가 값을 가진 행은 0개다. **실제 유료 BAZE 검토 생성 호출은 하지 않았으므로 실호출 검증은 완료되지 않았다**(W2-6 범위). 네트워크 수준 차단을 따로 두지는 않았고 근거는 설정·연결 스냅샷·로그다.
- 정리: 이 작업의 서버·Vite·Chromium 잔존 0, 5187·8080 대기 없음. 격리 스키마는 `reset-isolated.js`로 비운 뒤 서버를 한 번 띄워 시작 초기화 행만 남겼다(`creator_profile` 1·`onboarding_progress` 1·`story_answer` 5, 업무 행 0, Flyway 9건). 전용 사진 폴더는 삭제했다. 실행 로그·첫 실패 로그·도우미와 W2 API 스크립트는 저장소 밖 `%TEMP%\r37b`에 있다(보존 대상 아님). 라이브 검증으로 쌓인 mock 작업 행은 정리 때 지웠다.
- 변경 범위: 제품 코드·시험 코드·스키마·프론트 소스 변경 0, 문서 3개(`AGENTS.md`·`API.md`·`ERD.md`)만 이 기록으로 바뀌었다. `git diff --check` 통과.
- 판정: **W2-3-7B는 PASS**(기존 온보딩·제작 회귀, W1 전체 회귀, W2 검토 API 통합, `REVIEW_APPLIED` 호환, 프론트 `lint`·`build`, 7A 백엔드 결과의 유효성, 외부 호출 0, 스키마 변경 0, 정리·`git diff --check` 충족). 확인된 신규 제품 결함은 0건이다. 단 위 (2)·(3)의 원인 미확정 간헐 실패 2건이 남은 위험이다. **W2-3 전체는 W2-3-1~7A(조정된 기준 PASS)·7B PASS로 W2-3 개발 범위 완료**로 본다. develop 병합 가능 여부: HEAD가 `origin/develop`보다 7커밋 앞서고 develop이 조상이라 충돌 없이 병합할 수 있는 상태이며, 병합·PR은 사용자가 요청할 때만 한다. 병합하더라도 아직 EP-RV-04·05(W2-4)와 검토 화면 실제 연동(W2-5B)이 없어 develop 화면에는 검토 기능이 없고(기존 W1 흐름과 `REVIEW_APPLIED` 표시는 동작), 실제 BAZE 검토 실호출 검증(W2-6)이 남는다. 운영상 제약은 7A 기록 그대로다(같은 DB를 쓰는 워커는 같은 `ai.max-running`을 써야 하고, 호스트가 느릴 때 자식 JVM 기동 시간·`Max_used_connections` 150/151 이력). 다음 개발 작업은 W2-4(EP-RV-04 제안 보류·EP-RV-05 선택 반영, `REVIEW_APPLIED` 생성)이며 B14.14의 선행 호환 규칙(W2-2·W2-5A가 이미 develop에 있음)을 만족한다.

**W2-4 보류·반영 구현 및 최종 검증** (2026-12-04, `feat/api-content-review-application`, 기준 `origin/develop` `aa5ec3d`(PR #37 병합 커밋), HEAD `aa5ec3d` 위 **미커밋**: 수정 14·미추적 29(백엔드 28·검증 스크립트 1), 스키마 변경 없음)

- 위 W2-3 기록의 ‘develop 병합 전’·‘다음 개발 작업은 W2-4’는 작성 시점 기록이다. W2-3(W2-3-1~7B)은 PR #37로 develop에 병합됐고(`aa5ec3d`) W2-4는 그 위에서 만들었다. 이 단락은 **현재 작업 브랜치의 구현·검증 상태**이며 develop 병합 완료가 아니다. 과거의 FAIL·PARTIAL 기록, 원래의 ‘3회 연속 통과’ 기준 미충족과 조정된 기준, 원인 미확정 간헐 실패, 연결 한도 이력(W2-4-3의 연결 한도 오류 96건)은 그대로 둔다.
- **구현(W2-4-1~5, 작업 기록의 단위 이름)**: ① DTO·명령: `coaching/dto/ApplySuggestionsRequest`·`ApplySuggestionsCommand`·`SuggestionDecisionRequest`·`SuggestionDecisionCommand`·`ReviewApplyResultResponse`(W1 `ContentDocumentResponse`·`ContentRevisionResponse` 재사용, 새 응답 필드 없음)·`ReviewDtoValidation`(엄격 JSON: 알 수 없는·중복 키·자료형 400, 형식 오류 400이 누락·개수·중복 422보다 먼저). ② EP-RV-04: `ContentReviewDecisionService`(제안 한 행만 `FOR UPDATE`, 반영됨 409 → version 409 → no-op 200 → 변경, 오래된 검토의 보류 허용). ③ 공통 오류 details 확장(W2-4-2A): `global/error/ErrorDetails`·`ApiException`·`ApiError`가 details 값으로 문자열·null·**문자열 배열**(`List<String>`)만 허용하고 방어적으로 복사한다(기존 `Map<String,String>` 호출부·`Retry-After` 헤더 호환, 그 밖의 타입은 `IllegalArgumentException`). ④ writing 좁은 쓰기 계약(W2-4-3): `ProductDescriptionReviewSupport`의 `lockForApplication`·`recordReviewApplied`·`appliedRevisionResponse`와 `ProductDescriptionService.recordReviewApplied`(`REVIEW_APPLIED` INSERT·current 이동·문서 version +1, `RevisionCreateRequest.requireValidBody`로 본문 규칙 재사용). ⑤ `ContentReviewApplicationService`·`SuggestionPatch`(W2-4-4: 반복 집합 판정, 범위·서로게이트·겹침 재검증, 뒤쪽부터 치환)와 `ContentReviewController`의 EP-RV-04 `PATCH /api/reviews/{reviewId}/suggestions/{suggestionId}`·EP-RV-05 `POST /api/reviews/{reviewId}/apply`(W2-4-5). `ErrorCode`에 `REVIEW_SOURCE_CHANGED`·`SUGGESTION_ALREADY_APPLIED`(409)·`SUGGESTION_RANGE_INVALID`(422) 3개를 더했다.
- **EP-RV-05 공개 계약(실제 구현)**: 경로 ID 400 → 본문(400·422) → 서비스. 최초 반영은 201과 `Location: /api/documents/{documentId}/revisions/{revisionId}`(결과 DTO의 ID로 만듦), 최초 반영과 정확히 같은 제안 집합의 반복은 200(Location 없음). 두 경우 모두 `meta.replayed=false`이며 `Idempotency-Key`는 요구하지도 읽지도 않는다(반복은 키 재생이 아니라 ‘끝난 결정의 반복’). 반복 응답은 지금 저장된 문서·반영 버전·제안을 그대로 보이며 반영 버전을 현재 글로 되돌리지 않는다(그 뒤 다른 저장이 있었으면 `isCurrent=false`, 확정됐으면 `confirmedAt`·`isLatestConfirmed`가 저장값). 오류: 404 소속, 409 `VERSION_CONFLICT`(문서 `CONTENT_DOCUMENT`·제안 `CONTENT_REVIEW_SUGGESTION`, 문자열 details 세 값)·`WORK_PRODUCT_CHANGED`·`CURRENT_REVISION_CHANGED`·`REVIEW_SOURCE_CHANGED`·`SUGGESTION_ALREADY_APPLIED`(`details.suggestionIds`·`appliedRevisionIds`는 숫자 오름차순 10진 문자열의 **실제 JSON 배열**), 422 `SUGGESTION_RANGE_INVALID`·`VALIDATION_FAILED`, 503 잠금 시간 초과.
- **실제 잠금 순서(실제 HTTP에서 `FOR UPDATE NOWAIT` 탐침으로 관측, 서비스 단계 SQL 기록으로 확인)**: 작업 `FOR SHARE` → 문서 `FOR UPDATE` → 고른 제안 `FOR UPDATE`(요청 순서와 무관하게 ID 숫자 오름차순) → 첫 일반 SELECT → `content_revision` INSERT → `content_document` UPDATE → 제안 UPDATE. 고르지 않은 제안·상품·공방(공통 AI 게이트)·검토 작업·검토 행은 잠기지 않으며, 반영이 잠금을 쥔 동안 고르지 않은 제안의 EP-RV-04 보류는 기다리지 않고 200이다.
- **W2-4-6 동시성·원자성·롤백(2026-12-04, 실제 Tomcat 소켓 HTTP·격리 MySQL·mock 제공자, 신규 시험 4개 파일, 제품 코드 변경 0)**: 같은 제안 집합 동시 반영(게이트 5·장벽 5라운드)은 201 하나·200 하나·같은 반영 버전·새 버전 1개·문서와 제안 version 각 +1·확정 포인터와 확정 시각 불변이었다. 겹치는 집합 {1,2}·{3,2}는 201 하나·409 `SUGGESTION_ALREADY_APPLIED`(details는 이미 반영된 제안 하나와 반영 버전 하나의 배열)였다(게이트·장벽 각 5라운드). 겹치지 않는 집합·EP-WR-08·09·10·EP-RV-04·D-WK-04와의 양방향 경합은 선행 커밋 쪽만 성공하고 늦은 쪽은 잠금을 기다린 뒤 최신 상태를 읽어 계약대로 409(`VERSION_CONFLICT`·`WORK_PRODUCT_CHANGED`·`CURRENT_REVISION_CHANGED`·`SUGGESTION_ALREADY_APPLIED`)였고 부분 저장·번호 중복은 없었다. 잠금 시간 초과(작업·문서·뒤쪽 제안을 쥔 세 경우, 이 문맥 연결만 세션 2초, 서버 전역 50은 변경 없음)는 약 2초 뒤 503·내부 문구 없음·모든 행 불변·잠금 해제·재시도 201이었다. SQL 실행 뒤 장애(반영 버전 INSERT 뒤, 문서 UPDATE 뒤, 첫 제안 UPDATE 뒤, 모든 UPDATE 뒤 커밋 직전)는 같은 트랜잭션의 같은 연결로 실제 실행을 확인한 뒤 실패시켜 전체 롤백과 재시도 201을 확인했다. HTTP 단계는 임시 CHECK 제약(항상 삭제)으로 문서 UPDATE·제안 UPDATE 실패를 만들어 500·부분 반영 없음·재시도 201을 확인했다. 응답 유실(2초 만에 응답 포기, 서버는 이후 커밋)은 EP-RV-03·EP-WR-03으로 확인한 뒤 같은 요청의 반복 200, 쓰기 없음이었다. 근거 변경은 잠금 뒤 첫 읽기 스냅샷 기준으로 판정했다(문서 잠금 대기 중에 커밋된 상품 변경은 409 `REVIEW_SOURCE_CHANGED`, 해시 검증 뒤의 상품·공방 변경은 막히지 않고 201이며 이후 검토 `sourceChanged=true`). 변이 시험(제안을 요청 순서로 잠금, 반복 판정 앞에 version 검사)은 각각 시험이 실패해 잡았고 원복했다. 관찰 범위의 한계: 정상 경합에서 1213·1205·5xx는 관찰되지 않았으나 교착 부재의 증명이 아니다(`Innodb_deadlocks`는 MySQL 8.0.44에 없고 `INNODB_METRICS`는 권한 없음, 서버 로그의 `HHH000247 ErrorCode`로 관찰).
- **W2-4-7 최종 회귀(2026-12-04, HEAD `aa5ec3d` 위 W2-4 작업 트리, MySQL 8.0.44, 모든 Gradle 작업 `--rerun-tasks`)**: ① `test` 1,229건 1,228 PASS·0 FAIL·1 기존 SKIP(`ProductImageFilesTest.rejectsRootReachedThroughSymbolicLink`, Windows 심볼릭 링크 권한). W2-3-7A-R1-4-R3 기록(1,065건) 대비 +164건. ② `integrationTest` 647건 640 PASS·0 FAIL·7 기존 SKIP(`FlywayEmptySchemaServerMysqlTest` 6건은 빈 스키마 시험 환경 변수 미설정, `FlywayV9UpgradeMysqlTest` 1건은 `V8_UPGRADE_TEST_DB_URL` 미설정; 신규 SKIP 0). 같은 기록(593건) 대비 +54건. 예상(647건·640 PASS·7 SKIP)과 같다. 소요 6분 58초, 한 번의 전체 통과이며 반복 안정성의 입증이 아니다. ③ `compileJava`·`bootJar` 성공. ④ 프론트 `npm run lint`·`npm run build` 성공(`test` 스크립트 없음, 청크 크기 경고는 기존). ⑤ 모의 HTTP 브라우저 `verify` 5·`verify-editor` 13·`verify-generation` 15·`verify-results` 17·`verify-confirm` 29·`verify-export` 22 = 101 PASS 줄(W2-3-7B와 같음), `verify-review-applied` 21 PASS 줄·`--accessibility` 27 PASS 줄(모두 첫 실행 통과). ⑥ 격리 실서버(최신 jar, 전용 임시 폴더·빈 `.env`·깨끗한 환경, `127.0.0.1:8080`, `ai.provider=mock`) 브라우저 `live` 7·`live-editor` 7·`live-export` 7·`live-flow` 4·`live-zoom` 2(서버 인자 PT2S), `live-generation` 8·`live-results` 8·`live-confirm` 12(PT3S·`ai.max-running=1`)와 온보딩 fixture(`server-products/live.cjs --with-work` 10)가 모두 첫 실행에 통과했다(PASS 줄 수는 시험 메서드 수가 아님). 두 서버 프로필은 동시에 띄우지 않고 차례로 사용했다. `live-baze.cjs`는 실행하지 않았다.
- **실제 EP-RV-05 생성 데이터의 브라우저 호환(신규 `docs/verification/server-writing/live-review-applied.cjs`, 9 PASS 줄)**: 작업·문서 준비, 원문 v1 저장·확정(EP-WR-08·10), mock 검토 접수(EP-RV-01)→성공(D-AI-01)→상세(EP-RV-03), 실제 EP-RV-05 201(REVIEW_APPLIED v2, 확정 포인터·확정 시각 불변), 기존 W1 화면에서 다시 열기(4단계 ‘현재 글 v2 · 검토 제안 반영’·확정본 v1·사실 확인 안내), 버전 기록·상세(‘이 초안 쓰기’ 없음, 서버 EP-WR-09 422), 5단계 확인(저장 요청 없음)→EP-WR-10 명시 확정(`expectedVersion`·버전 ID, 새 행 없음, 이전 확정 시각 보존)→7단계·TXT 내보내기(= DB 반영 본문)·새로고침, 확정 뒤 같은 반영 요청의 반복 200을 확인했다. 검토 접수·반영은 스크립트의 HTTP 요청이며 프론트에 임시 검토 버튼을 만들지 않았다. **이 검증은 W2-5B 검토 화면이 아니라 기존 W1 화면이 실제 반영 버전을 읽는다는 것만 확인한다.** 이 스크립트는 처음 두 번 실행이 **스크립트 자체의 결함 두 가지**(EP-WR-12 응답 구조 가정 오류, 7단계 요약의 ‘확정 버전’·‘확정 글 출처’가 별도 행임을 놓친 정규식)로 실패했고(제품 결함 아님, 화면 문구는 모의 HTTP 스크립트와 같은 방식으로 맞음) 고친 뒤 세 번째 실행에 통과했다. 앞 두 실행의 격리 DB 행은 아래 정리 때 지웠다.
- **연결 한도 관측(전체 `integrationTest` 중 지속 연결 1개로 2초마다 표본 212개)**: `max_connections`=151, `Threads_connected` 표본 최대 **151**(측정 연결 포함, 한도와 같음)·`Threads_running` 최대 6, `Max_used_connections`=152(W2-4-3 이전부터의 누적값, 이번 실행의 새 최고치 아님), `Connection_errors_max_connections` 96→96(신규 거절 0), 실행 중 새로 시작한 HikariPool 15개(기존과 같음), `Too many connections` 로그 0건. **연결 여유가 해결된 것이 아니다**: 전체 회귀 중 연결 수가 한도까지 올랐고 이번에는 거절이 없었을 뿐이다. 통합 시험 출력 로그(`HHH000247 ErrorCode`)에서 1213은 0건이고 1205·1062·1452·1406·1792·3819는 모두 기존 시험이 의도적으로 만든 실패(1205 83건은 잠금 시간 초과 시험)다. 기존 간헐 실패(온보딩 동시성 잠금 관측, 자식 JVM 기동 지연, `live-zoom` 대기 시간 초과)는 이번 실행에서 재현되지 않았으며 원인이 확정됐다는 뜻이 아니다. `build/child-start-failures`의 항목은 12월 3일 R2 증거이고 이번 실행의 것은 없다.
- 외부 AI 호출: **0회**. 실서버 실행 후 `ai_job`은 mock 작업뿐(비-mock 0건, 토큰 기록 0건, `CONTENT_REVIEW` 2건 포함), Flyway는 V1~V9 9건 성공(V10 없음, 기존 V1~V9 변경 없음), 임시 CHECK 제약 잔존 0. 정리: 제가 띄운 서버·Vite·Chromium·자식 JVM 잔존 0(기존 Gradle 데몬만), 격리 스키마는 `IsolatedRows` 초기화로 시작 초기화 행만 남겼고(업무 행 0), 전용 사진 폴더는 삭제했다.
- **판정**: W2-4-7은 PASS 기준(전체 `test`·`integrationTest`, 빌드, 프론트 `lint`·`build`, 모의 HTTP 101·REVIEW_APPLIED 21·27, 격리 실서버 8개, 실제 EP-RV-05 브라우저 호환, 계약 유지, 신규 제품 결함 0, 외부 AI 0, DB·Flyway 변경 0, 문서 현행화)을 충족했다. **W2-4는 작업 브랜치 구현·검증 완료이며 develop 병합 전·미커밋이다.** 남은 위험: 연결 여유 부족(위), W2-3의 원인 미확정 간헐 실패 이력, 실제 네트워크 단절이 아닌 클라이언트 시간 초과로 모사한 응답 유실, HTTP 요청 스레드에는 SQL 기록 hook을 쓸 수 없어 ‘SQL 실행 뒤 실패’의 직접 증거는 서비스 단계에만 있는 점, 공통 문구 `CURRENT_REVISION_CHANGED`(‘다시 확정해 주세요’)가 반영 상황에 어색한 점(오류 코드 계약이라 바꾸지 않음, 화면 안내는 W2-5B). 다음 작업은 W2-5B(프론트 검토 화면 실제 연동: `services/api/contentReviews.js`·`app/workDocumentAiReview.js`·`ContentReviewPanel.jsx`, 반영 뒤 5단계 유지·확인 대상 재고정(RU-01), 반영 상황별 `CURRENT_REVISION_CHANGED` 안내)이며 W2-6(실제 BAZE 검토 호출)이 그 뒤다. (작성 시점 기록: W2-4는 이후 PR #38로 develop에 병합됐다, `ac63618`.)

**W2-5B 프론트 검토 화면 연동**(2026-12-07, `feat/frontend-content-review`, 기준 `origin/develop` `5b6c4bc`, 미커밋; 서버·스키마·계약 변경 없음):

- 5단계 ‘추가 검토와 수정 의견’이 EP-RV-01~05·D-AI-01·02를 쓴다(파일과 화면 규칙은 DESIGN.md ‘제작 5단계 AI 검토·개선 제안’). 검토는 4→5에서 저장·고정한 확인 대상(version·버전 ID)에만 요청하고, 사용자 행동마다 새 `Idempotency-Key`, 응답 유실 때만 같은 키·같은 본문을 다시 보낸다. 보류(EP-RV-04)와 반영(EP-RV-05)은 따로이며, 두 요청 모두 응답을 모르면 다시 보내지 않고 EP-RV-03으로 확인한다. 반영은 서버가 만든 `REVIEW_APPLIED` 버전만 쓰고 확정 포인터를 바꾸지 않으며, 반영 뒤 5단계에서 EP-WR-03·D-ON-01을 다시 읽어 새 현재 글을 확인 대상으로 고정한다(RU-01, 자동 확정 없음). 그 재조회가 실패하면 반영 저장 사실과 확정 불가를 함께 안내하고 4단계·새로고침으로 복구한다(B14.13). ‘검토 결과 받지 않기’는 D-AI-02 결과 적용 중단이며 이미 시작한 호출을 끊었다고 표시하지 않는다. 진행 중 작업은 계정 범위 sessionStorage 기록으로 새로고침 뒤 이어 조회한다.
- 검증(격리 실서버: Spring Boot·`ax_coaching_auth_isolated_test` V13·Vite·Chromium·mock 제공자 `ai.mock-delay=PT3S`): `docs/verification/w2-5b/live-review.cjs` 14개 항목(저장 후 요청·중복 클릭 1회·결과·보류·보류 응답 유실·새로고침 복원·보류 포함 반영 201·재고정·오래된 검토 막기·진행 중 새로고침·409·결과 받지 않기·반영 응답 유실·이탈 뒤 폴링·로그아웃 뒤 폴링 중단), `live-review-refetch.cjs` 3개 항목(W2-5B-R1: 반영 201 뒤 EP-WR-03·D-ON-01 재조회 실패 → EP-RV-05 재전송 0·확정 0·`REVIEW_APPLIED`·확정본 보존 → 4단계·새로고침 복구 → 확정은 최신 반영 버전만). W1 회귀 `verify-review-applied.cjs` 21·접근성 27 PASS 줄(UI-5C 내보내기 마법사에 맞춰 조작 절차만 고침), `verify-confirm.cjs` 29·`verify-generation.cjs` 15 PASS 줄, W3-2 `live-composition.cjs` 14개 항목. 실제 외부 AI 호출 0회. 실제 BAZE 검토 호출은 W2-6이다.

**W2-6 실제 BAZE 검토 최종 검증**(2026-12-07, `feat/content-review-live-verification`, 기준 `origin/develop` `8b4957b`(W2-5B PR #42 병합 포함), 미커밋):

- 절차(`docs/verification/w2-6/`): 문답 fixture가 후보 생성 AI를 쓰므로 계정·문답·작업·문서·기존 확정본 v1은 mock 서버에서 `prepare.cjs`로 만들고, 서버를 `--ai.provider=baze`(외부 요청 줄 기록 `-Djdk.httpclient.HttpClient.log=requests`)로 바꿔 `live-baze-review.cjs`가 화면 4단계에 직접 쓴 글(v2)로 5단계 ‘문맥 검토 받기’를 **한 번** 누른다(두 번째 EP-RV-01·모든 생성 접수는 브라우저에서 차단, 시작 전 미완료·baze 작업 0 확인). 반영·확정은 `live-baze-apply.cjs`(AI 호출 없음). 세 스크립트는 mock 서버 `--dry-mock`으로 먼저 통과시켰다.
- 1차 실제 호출(외부 요청 1회, `claude-sonnet-5-5`, `content-review-baze-v1`): EP-RV-01 202·키 36자·`provider=baze` 고정까지 정상, 작업은 약 0.9초 만에 `FAILED`·`PROVIDER_UNAVAILABLE`(게이트웨이 HTTP 400, detail code 400, 토큰 기록 없음). 화면은 실패 안내를 보이고 글·확정본은 그대로였으며 다시 요청하지 않았다. 원인: 검토 스키마만 `maxItems: 3`(구조화 출력이 지원하지 않는 배열 제약)과 `type: ["string","null"]`을 썼다(실호출로 검증된 후보·상품 소개글 스키마에는 둘 다 없음). **수정**: `BazeContentReviewPrompts` 스키마에서 `minItems`·`maxItems`를 빼고 null 허용 필드를 `anyOf`로 바꿨다(제안 0~3개는 지시문과 서버 검증 그대로, 계약·DB 변경 없음). 루프백 요청 본문 시험 포함 coaching 서비스·`BazeChatClient` 단위 시험 229건 통과.
- **W2-6-R1 재호출(사용자 승인, 외부 요청 1회, 누적 2회)**: 수정한 스키마로 `claude-sonnet-5-5`가 **200 SUCCEEDED**(약 10.8초, 입력 2,517·출력 1,013 토큰). 400은 해결됐고, 원인은 `maxItems`·`type` 배열 스키마 키워드로 보이며 게이트웨이가 상세를 주지 않아 확정은 못 했다(스키마 변경 뒤 성공이라는 정황 근거). 엄격 JSON 파싱·서버 검증 통과, 검토 1건과 제안 2개(UTF-16 위치가 원문과 일치) 저장, EP-RV-02·03 재조회·화면 표시(‘AI 검토’), 계정·상품·문서 연결을 확인했다. 제안은 모두 원문 중복 표현 정리(‘직접’ 중복, ‘매우 정말’)로 사실을 추가하지 않았고, 근거 없는 ‘음식을 신선하게’ 문장은 고치지 않고 `factsToVerify`로 분리했다. 보완 정보에는 값을 지어내지 않았다. 이어서 `live-baze-apply.cjs`(AI 호출 0)로 제안 2 보류·해제(EP-RV-04 200 ×2) → 제안 1·2 반영(EP-RV-05 201 1회) → `REVIEW_APPLIED` v3(고른 제안만 치환, 제목 불변, 미확정), 확정본 v1·v1 확정 시각·v1·v2 본문 보존 → 사용자 확정(EP-WR-10 1회) → 7단계·새로고침 재조회·EP-WR-03·06·RV-03 일치를 확인했다. 새 AI 작업은 검토 1건뿐이다. **판정: W2-6 PASS**(단일 응답 검증이며 AI 품질 전체의 보장은 아님).

## B15. W3-1: 제작 3단계 AI 구성 제안

제작 작업 3단계(구성 방향)의 ‘구성 제안 받기’를 실제 서버 AI 작업으로 연결한다. 원본 프로토타입(`task-flows.js` 3단계, `actions.js` `project-concepts`·`project-select`, `core.js` `templateChoices`)의 동작은 ‘후보 3개 `{title, text, reason}` → 하나를 고르면 그 `text`가 작업의 `concept`’이며, 이를 그대로 서버 계약으로 옮긴다. 공통 AI 작업 계약(4장: 접수 게이트·멱등 키·전역 한도·상태·취소·복구, mock/BAZE 제공자 선택)을 그대로 쓰며 새 프레임워크를 두지 않는다. 구현 W3-1(`feat/api-composition-suggestion`), 프론트 연결은 W3-2.

### B15.1 범위와 저장

- 목적 코드 `WORK_COMPOSITION`(V13이 `ck_ai_job_purpose`에 추가, 상품 필수). 결과는 새 테이블 `work_composition_candidate`(ERD 4.29)에 작업 한 건당 정확히 3행. 후보는 생성 뒤 바뀌지 않고 지워지지 않는다(이전 묶음 보존).
- 선택은 `work_project.concept`에 후보 본문을 저장하는 것이며 선택 여부는 컬럼이 아니라 조회 때 `concept == text`로 계산한다. 작업의 다른 값·`step`은 바꾸지 않는다.
- 제외: 후보 직접 편집(고른 뒤 D-WK-04로 `concept`를 고친다), 추가 지시문, 이전 묶음 목록 조회, 진행 중 포인터(같은 작업의 동시 제안은 막지 않으며 전역 한도·멱등 키만 적용).

### B15.2 엔드포인트

| ID | 메서드 | 경로 | 성공 | 설명 |
| --- | --- | --- | --- | --- |
| EP-WC-01 | POST | `/api/work-projects/{workProjectId}/composition-generations` | 202 `AiJobAccepted` + `Location` | 구성 제안 작업 접수. `Idempotency-Key` 필수, 본문 `{expectedVersion!}`(작업 version) |
| EP-WC-02 | GET | `/api/work-projects/{workProjectId}/composition-suggestions` | 200 `CompositionSuggestions` | 가장 최근 후보 묶음(없으면 빈 묶음) |
| EP-WC-03 | PUT | `/api/work-projects/{workProjectId}/composition-selection` | 200 `WorkProject` | 최신 묶음의 후보 하나를 구성 방향으로 저장. 본문 `{expectedVersion!, candidateId!}` |
| D-AI-01·02 | GET·POST | `/api/ai-jobs/{id}`, `/api/ai-jobs/{id}/cancellation` | 200 | 기존 공통 상태·취소. 성공 결과 `result = {type:"WORK_COMPOSITION", resourceIds:{workProjectId, aiJobId}, url:"/api/work-projects/{id}/composition-suggestions"}` |

세 경로는 `OwnedApiRoutes`에 메서드별로 등록했다. 모두 로그인 세션 필수(미인증 401, 변경 요청의 CSRF 누락 403), 세션 프로필의 작업만 다룬다.

### B15.3 판정 순서와 오류

- **EP-WC-01**: JSON 400(모르는 필드·중복 키 포함) → 경로 ID 400 → `Idempotency-Key` 400 → `expectedVersion` 형식 400 / 누락·null 422 → 소유 확인(별도 읽기 전용 트랜잭션, 없거나 남의 작업 404) → 쓰기 트랜잭션: 작업 `FOR SHARE` → 공통 접수 게이트 → 멱등 키(같은 키·같은 요청 202 `replayed=true`와 작업의 현재 상태, 다른 요청 409 `IDEMPOTENCY_KEY_REUSED`) → version 409 `VERSION_CONFLICT`(`details.currentVersion`) → 0~2단계 입력: 상품 준비(선택됨·숨기지 않음·소재·양수 가격) 422 `PRODUCT_NOT_READY`, 작업 이름·전하고 싶은 이야기(`context`) 422 `WORK_STEP_INCOMPLETE`(fieldErrors) → 제공자 503 `AI_NOT_CONFIGURED` → 대기열 503 `AI_QUEUE_FULL` → 속도 429 `AI_RATE_LIMITED`(`Retry-After`) → 스냅샷 256 KiB 초과 422 `INPUT_TOO_LARGE` → PENDING INSERT → 커밋 → 202. 저장된 `step`·`concept`는 조건이 아니다. 요청 해시: `{"body":{"expectedVersion":"<n>"},"method":"POST","path":"/api/work-projects/<id>/composition-generations"}`의 정규 JSON SHA-256.
- **EP-WC-02**: 경로 ID 400 → 없거나 남의 작업 404. 아무것도 쓰지 않는다.
- **EP-WC-03**: JSON 400 → 경로 ID 400 → 본문(`expectedVersion`·`candidateId` 10진 문자열, 형식 400, 누락·null 422) → 소유 확인 404 → 작업 `FOR UPDATE` → 이 작업의 후보가 아니면 404 → version 409 → 최신 묶음의 후보가 아니면 409 `CANDIDATE_NOT_CURRENT` → `concept` 저장·version +1(이미 같은 본문이면 무변경 200, version 그대로).

### B15.4 DTO

- 요청: `CompositionGenerationRequest {expectedVersion!}`, `CompositionSelectionRequest {expectedVersion!, candidateId!}`.
- `CompositionSuggestions {workProjectId, workVersion, aiJobId, simulated, sourceChanged, createdAt, candidates[]}`: 묶음이 없으면 `aiJobId`·`createdAt` null, `candidates` `[]`, `simulated`·`sourceChanged` false. `workVersion`은 EP-WC-03에 보낼 현재 작업 version. `sourceChanged`는 접수 스냅샷 해시와 현재 입력 해시(아래, `concept` 제외)가 다르면 true(작업 상품이 없어졌으면 true).
- `CompositionCandidate {candidateId, candidateNo(0~2 정수), title, text, reason(null 가능), selected}`.
- EP-WC-03 응답은 D-WK-03과 같은 `WorkProject`.

### B15.5 입력 스냅샷·제공자·결과 검증

- 스냅샷 `{"schemaVersion":1,"purpose":"WORK_COMPOSITION","target":{"workProjectId","productId","expectedWorkVersion"},"sources":{product, creatorProfile, workProject, brandDocument},"inputHash"}`. `sources`는 B13.5와 같은 필드·형식(작업 소유 프로필의 값만)이며 `workProject.values.concept`는 항상 null이다(구성 방향은 이 작업의 결과이지 입력이 아니므로, 후보를 골라도 `sourceChanged`가 켜지지 않음). `inputHash`는 B13.5와 같은 방식의 해시.
- 제공자: mock `depth-template-v1` / `work-composition-template-v1`(원본 세 방향의 고정 문장 + 작가 값 인용, 외부 호출 없음, `simulated=true`), BAZE `work-composition-baze-v1`(공통 `BazeChatClient` 1회, 재시도·모의 대체 없음, 작가 자료는 W1과 같은 `<작가자료>` 블록, 엄격 JSON Schema `work_composition`). 접수 때 제공자·모델·프롬프트 버전을 고정한다.
- 결과 검증(모든 제공자 공통, 위반 시 결과 전체 `FAILED/INVALID_AI_OUTPUT`, 저장 없음): 정확히 3개, 각 `title`·`text`·`reason` 문자열(BAZE 응답은 `{candidates:[…]}` 외 키 금지), trim 뒤 제목 1~100·본문 1~1,000·이유 0~300(UTF-16), 짝 없는 서로게이트 금지, 세 본문은 서로 다름, B13.5 금지 표현(`명장`·`무형문화재`·`수상`·`특허`·`인증`·`효능`·`%`)은 스냅샷 값·브랜드 문서에 있을 때만. 저장 값은 trim한 값이며 빈 이유는 null.
- 실행·저장: 공통 실행기(트랜잭션 밖 호출 → `ai_job` 잠금 → 후보 3행 INSERT와 SUCCEEDED·토큰을 한 트랜잭션). 접수 뒤 입력이 바뀌어도 후보는 저장하고 `sourceChanged`로 알린다. 실패·취소·복구는 행을 만들지 않는다. 잠금 순서: 접수 작업(S) → 게이트, 선택 작업(X), 결과 저장 `ai_job` → (후보 INSERT의 FK 공유 잠금) 작업. 게이트를 쥔 경로가 작업 행을 기다리지 않는다.

### B15.6 W3-2 연결 메모

1. 3단계에서 입력을 먼저 저장(D-WK-04)한 뒤 그 `version`으로 EP-WC-01(행동마다 새 `Idempotency-Key`, 응답 유실은 같은 키·같은 본문 재전송).
2. 202의 `statusUrl`을 기존 `aiJobTracker` 방식으로 폴링(`pollAfterMs`), 화면 이탈은 취소가 아님, ‘중단’은 D-AI-02.
3. SUCCEEDED면 EP-WC-02 재조회. FAILED면 `errorMessage` 표시와 다시 시도(새 키). `simulated`면 ‘모의 생성’ 표시.
4. 고르기는 EP-WC-03(`expectedVersion` = EP-WC-02의 `workVersion` 또는 최신 D-WK-03 version). 409 `CANDIDATE_NOT_CURRENT`·`VERSION_CONFLICT`는 재조회.
5. 페이지 진입 시 EP-WC-02로 이전 묶음과 `selected`를 복원한다.

### B15.7 구현 상태

- **W3-1(2026-12-07, `feat/api-composition-suggestion`, 기준 `origin/develop` `1cc92a5`, 미커밋)**: V13, `writing` 도메인의 `WorkCompositionCandidate`·Repository·`WorkCompositionService`·`WorkCompositionJobs`(AiJobTarget)·mock/BAZE 제공자·출력 검증·`WorkCompositionController`, `AiJobPurpose.WORK_COMPOSITION`, `AiJobResultResponse.workComposition`, `WorkStepRules.requireReadyForComposition`, `ProductDescriptionInputReader.readForWork`, `OwnedApiRoutes` 3경로. W1·W2 동작 변경 없음.
- 검증: 격리 MySQL(`ax_coaching_auth_isolated_test`, V12 → V13 적용) `WorkCompositionApiMysqlTest` 5건(정상 흐름·재생·선택·출처 변경·재제안, 400/404/409/422/429/503, 루프백 BAZE 성공·HTTP 500·잘못된 응답, 미인증·계정 A/B 격리). 단위 `test` 전체와 W1·W2·제작 작업·계정 격리 대표 MySQL 시험. 실제 외부 BAZE 호출 0회(실호출 품질 검증은 최종 통합에서).

## B16. W2-7: 확정 상품 소개글의 결과물 목록 연동

작업 브랜치 `feat/result-library-integration`(기준 `origin/develop` `bd6979b`, 미커밋, 2026-12-07). 스키마·Flyway 변경 없음.

### B16.1 결정과 호환

- **WU-03 변경**: 확정한 상품 소개글을 결과물 화면에 보인다. 새 API나 별도 저장 없이 **D-RS-01(`GET /api/results`)을 확장**했다(content_document·content_revision이 유일한 원본이며 결과물 복제 테이블 없음). 별도 목록 API가 필요한 기술적 이유는 없었다: 결과 행 형태·정렬·페이지·인증 범위가 같고, 한 질의로 두 종류를 합치므로 개별 목록 페이지를 이어 붙일 때의 정렬·페이지 깨짐이 없다.
- **조회 조건**(`ContentRevisionRepository.findResults`): 세션 프로필의 문서 중 `result_source IS NOT NULL`(문답 결과) 또는 `document_type = PRODUCT_DESCRIPTION AND work_project_id IS NOT NULL`(소개글)이며 **버전 자신의 `confirmed_at IS NOT NULL`**. 현재 글 포인터는 보지 않는다. 확정하지 않은 `MANUAL_EDIT`·`AI_GENERATED`·`REVIEW_APPLIED`는 제외, 확정한 `REVIEW_APPLIED`는 포함한다. 확정 이력은 문서별로 전부 남고(확정 포인터가 옮겨가도 과거 확정본의 제목·본문은 그대로) 버전 번호는 문서마다 1부터라 `documentId`로 구분한다. 정렬 `confirmedAt ASC, resultId ASC`, 문서 join fetch로 페이지 질의 1회 + 개수 질의 1회(MySQL 시험에서 문서 3개·4행에 SQL ≤ 2 확인).
- **`resultSource` 처리**: 소개글은 `null`(가짜 출처 없음). `resultSource` 필터는 문답 결과에만 걸리고 소개글을 제외한다. `documentType=PRODUCT_DESCRIPTION`은 허용, `FUNDING_STORY` 등은 계속 400. 분류·출처가 맞지 않는 조합은 계속 200 빈 목록.
- **DTO**: `ResultVersion`에 `sourceType`·`productId`·`workProjectId`·`latestConfirmed`를 더했다(7.1). 문답 결과 행은 기존 8개 필드 값이 그대로이고 `sourceType`은 `COMPOSED`, 두 ID는 null, `latestConfirmed`는 확정 포인터 일치 여부다. D-CH-05·D-CP-02의 결과 묶음도 같은 DTO라 새 필드가 함께 온다(프론트 검증은 추가 필드를 허용). D-ON-01 `resultHeads`는 변경 없음(문답 결과만).
- **단건 API 없음**: 상세는 목록 행의 본문으로 보이며 새 단건 조회를 만들지 않았다. 타 계정 접근은 목록이 세션 프로필로 제한되고, 소개글 문서·버전·검토 API는 기존 소유 확인으로 404다.

### B16.2 프론트엔드

`ResultsPage`가 같은 호출로 ‘상품 소개글’ 탭·카드·상세·확정 이력·작업 링크·내보내기를 보인다(DESIGN.md ‘결과물 화면: 확정 상품 소개글’). `results.js`는 소개글 행(`validDescriptionResult`)과 문답 행을 따로 검증하고 `resultHeads` 일치 확인은 문답 행에만 적용한다. 내보내기는 `ExportDialog`의 `single` 대상(목록 행 고정)이다.

### B16.3 구현 상태와 검증(2026-12-07)

- **백엔드**: `ResultVersionResponse`·`ResultListQuery`·`ContentRevisionRepository.findResults`·`ResultQueryService`(설명 갱신). 새 MySQL 시험 `ResultProductDescriptionApiMysqlTest` 4건(MockMvc 실제 로그인 세션·계정 A/B·격리 스키마 V13): 미확정 MANUAL_EDIT·REVIEW_APPLIED 제외·확정 REVIEW_APPLIED 포함·과거 확정 이력 보존·정확한 본문, 유형·출처 필터, 같은 제목·같은 번호의 두 문서 구분·혼합 정렬·페이지(page=0,1,2)·SQL 수, 계정 격리와 비인증 401. 기존 W1·W2 시험의 ‘결과 목록 불변(WU-03)’ 기대값 8곳과 `ResultDto`/`ResultController` 단위 시험을 새 계약으로 고쳤다(AI 초안 확정·검토 반영 포함 경로는 기존 `ProductDescriptionGenerationApiMysqlTest` 등이 검증).
- **결과**: 단위 8개 클래스 68건 PASS. 격리 MySQL 18개 클래스 130건 중 129 PASS·1 FAIL: `ProductDescriptionSourceChangedMysqlTest.sourceChangedFollowsHashedValuesOnEveryReadEndpointAndChangesNothing`는 시험의 PENDING AI 작업을 백그라운드 워커가 RUNNING으로 바꾸는 경합으로 행 비교가 어긋난다(결과물 목록과 무관, 단독 재실행 3회 중 2회 PASS·1회 같은 증상, 이번 변경이 만든 문제로 보지 않으나 원인 수정은 하지 않음). `ProductDescriptionDocumentMysqlTest`의 V1~V9 고정 기대값 2건은 스키마가 V13이라 기존부터 실패한다(이번 범위 밖, 미수정).
- **브라우저(실서버)**: `docs/verification/w2-7/live-results.cjs`(실제 Spring Boot·V13 격리 MySQL·Vite·Chromium, 서버 mock AI) 13개 PASS 줄, 연속 실행에서 통과. 실제 외부 AI 호출 0회(mock 외 제공자 작업 증가 0).
- **미실행**: 백엔드 전체 `test`·`integrationTest`, 전체 온보딩·W1·W2·W3 브라우저 회귀, 모든 형식 내보내기(TXT·문답 TXT만), 성능·부하, W1 실서버 스크립트 `server-writing/live*.cjs`(‘결과 목록 불변’ 단언을 문답 결과 비교로 고쳤으나 미실행), `verify-export.cjs`(옛 UI 조작, UI-7).
