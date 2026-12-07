# AX Coaching Platform — ERD

개정: 2026-11-22 · 기준 `origin/develop` `7a15d8d94786b40ce45213c7a81466d16ce2951a` · 상태: **1차 연결 구현 완료**(A부 29개 API, 2026-11-26 `origin/develop` `1427a5a` 확인). B부 Writing 1차(W1, 상품 소개글)를 위한 `content_document.work_project_id`(4.9절)는 `feat/api-writing-document`에서 Flyway V8·Entity·Repository·Service·Controller(EP-WR-12·13·03)까지 만들고 최종 통합 검증을 마쳤다(PR #28로 develop 병합 `1d0a8a9`, API.md B13.10절). W1-2 버전 쓰기는 `feat/api-writing-revision`에서 Entity부터 Controller까지 작성하고 최종 통합 검증을 마쳤다(4.10절 구현 상태, API.md B13.10절, 스키마 변경 없음, PR #29로 develop 병합 `fe1c7df`). W1-3 AI 초안(`AI_GENERATED` 버전, `PRODUCT_DESCRIPTION` 작업, 공통 AI 접수 게이트)은 `feat/api-writing-ai-generation`에서 스키마 변경 없이 구현·최종 검증했다(4.6·4.10·5·8.2절, API.md B13.10절; 작성 당시 develop 병합 전, 이후 PR #31 `a68f3ba`로 병합). W1 프론트 연결(W1-4)은 PR #32 `00e17e6`으로 develop에 병합됐다(2026-11-27 확인, 스키마 변경 없음). **W2(상품 소개글 AI 검토·개선 제안, API.md B14장)의 계약은 PR #33으로 develop에 병합됐다**(`2dfa86e`; 결정 RU-01~06은 2026-11-27 사용자 확정, API B14.12; 병합 순서는 API B14.14): 4.13 `content_review`·4.14 `content_review_suggestion`을 coaching 소유로 Flyway V9에 만들고, 기존 V1~V8은 바꾸지 않는다. **W2-1은 `feat/api-content-review-foundation`에서 V9·Entity·Repository와 `REVIEW_APPLIED` 버전 팩터리·포인터 확장을 구현·검증했고 PR #34로 develop에 병합됐다**(`90eaf14`, 2026-12-01 확인; 4.13·4.14 구현 상태, API B14.15절). **W2-2(W1 서버 응답의 `REVIEW_APPLIED` 호환, 검토 이력·상세 조회 EP-RV-02·03)는 `feat/api-content-review-query`에서 스키마 변경 없이(V1~V9 그대로) 구현·최종 검증해 PR #35로 develop에 병합됐다**(2026-12-01, `b52577e`). W2-5A 프론트 응답 호환은 PR #36으로 develop에 병합됐다(`1f0c59b`). W1 회귀와 검토 반영 버전 호환은 API.md B14.15에 기록했다. W2-2·W2-5A와 작업 브랜치의 W2-3-1~6은 스키마 변경이 없다. W2-3-1은 요청 DTO와 저장 출처 기반 스냅샷 생성(정규 JSON 256 KiB 초과 시 422 `INPUT_TOO_LARGE`), W2-3-2는 검토 출력 파싱과 공통 결과 검증, W2-3-3~4는 검토 제공자 계약과 Mock·BAZE 제공자, W2-3-5는 `CONTENT_REVIEW` 실행·트랜잭션 저장(4.6·4.13·4.14)을 구현했다. W2-3-6은 EP-RV-01 접수와 공통 게이트·멱등·전역 한도, 저장 원문·출처의 스냅샷 고정을 연결했다. W2-3-7A·7B(복합 경합 및 최종 브랜치 검증), W2-4(EP-RV-04·05), W2-5B(검토 화면 실제 연동), W2-6(최종 통합 및 승인 범위 BAZE 검증)이 남았다. `ai_job.purpose`의 `CONTENT_REVIEW`와 `content_revision.source_type`의 `REVIEW_APPLIED`는 이미 CHECK에 있다. DEPTH 1차 테이블은 Flyway V1~V7로 만들었다: 4.1 `creator_profile`(V1), 4.22·4.23 문답 루트·답(V2), 4.3 `product`(V3), 4.6 `ai_job`·4.24·4.25 후보(V4), 4.4·4.28 사진(V5), 4.27 `work_project`(V6), 4.9·4.10 결과 문서·버전과 4.26 단계 정리(V7). 로컬 격리 MySQL 8.0.44에서 Flyway·validate를 검증했고 개발 DB 적용 여부는 각 절의 구현 상태를 따른다. 후속 테이블은 마이그레이션이 없다. 구현 API 현황은 API.md 머리말이다. API 계약은 [API.md](API.md)다. 4장의 테이블은 ‘DEPTH 1차’(현재 프론트 동작 연결)와 ‘후속’으로 나뉜다(4.0절).

## 1. 사용 전제와 설계 범위

### feat/auth 계정 스키마

- 아래 싱글턴 설명은 V1~V8 기준 업무 구현에 적용한다. V10은 두 ID=1 제약을 제거하고 프로필·문답 진행 PK에 자동 발급을 적용한다. 진행 상태의 프로필별 UNIQUE는 유지한다.
- V10의 `user_account`는 자동 발급 BIGINT PK, ASCII 이진 비교의 소문자 `login_id` UNIQUE, Argon2id `password_hash`, UNIQUE·NOT NULL인 `creator_profile_id` FK, UTC `DATETIME(6)` 생성·수정 시각을 둔다. FK 삭제·수정은 RESTRICT다. 마이그레이션은 기존 PK와 행을 유지하고 계정을 자동 생성하지 않는다. 가입 트랜잭션에서 새 프로필·계정·문답 진행 1행·이야기 답변 5행·선택 항목 13행·정리 확인 5행을 생성한다.
- V11은 상품 FK, 문답 대상·후보·진행 중 작업, 콘텐츠 버전과 W1 스냅샷 근거를 대조해 AI 작업 소유자를 채운다. 근거가 없거나 참조가 해소되지 않거나 소유자가 충돌하면 컬럼 추가 전에 실패한다. V11의 진단 조회에서 작업 ID와 집계만 확인한다. V9 최종 DDL과 검토 이력의 참조는 통합 단계에서 대조한다.
- V12는 AI 소유자를 NOT NULL FK로 확정한다. 상품·제작·AI 생성 키는 프로필 범위, 이미지 생성 키는 상품 범위의 UNIQUE다. 전역 AI 한도 직렬화를 위한 `ai_job_acceptance_gate`의 행을 추가한다. AI 접수(AUTH-1-1)와 실행 예약(AUTH-1-2A)이 모두 이 행을 공통 게이트로 잠그며 `creator_profile` 행은 더 이상 게이트가 아니다(스키마 변경 없음, V12 그대로). W2 검토·제안의 소유는 별도 컬럼 없이 `content_review` → 원문 `content_revision` → `content_document.creator_profile_id`로 판정하고, 검토 작업은 `ai_job.creator_profile_id`가 그 문서 소유자와 같아야 한다(AUTH-1-2B, 스키마 변경 없음).
- V9 → V12 업그레이드 검증(AUTH-2-1, 2026-12-04, 전용 스키마 `ax_coaching_auth_upgrade_test`, 대표 V9 자료, 마이그레이션 파일 변경 없음): V10~V12가 차례로 성공했고 V1~V9 이력·체크섬, 기존 15개 테이블의 모든 행(PK·FK·내용·version·시각·현재/확정 포인터·제안 PENDING/DEFERRED/APPLIED·REVIEW_APPLIED 관계)이 그대로였다. 의도한 차이는 `ai_job.creator_profile_id` 추가뿐이다. V9의 프로필은 싱글턴(ID 1)이므로 V11은 모든 정상 작업에 프로필 1을 넣었고 근거 충돌은 생길 수 없다. V11은 CONTENT_REVIEW 작업의 소유자를 상품 근거로만 정하므로, 스냅샷 대상 문서·작업·원문과 저장된 검토의 원문 문서를 교차 확인하는 읽기 전용 사전 검사(`docs/verification/auth-upgrade/v9-to-v12-preflight.sql`, P0~P6)를 V10 전에 실행한다. 마이그레이션은 기존 프로필에 로그인 계정을 만들지 않으며(`user_account` 0행) 기존 자료의 계정 귀속은 정해지지 않았다. 업그레이드한 스키마의 테이블·컬럼·인덱스·CHECK·FK는 V1~V12 신규 설치와 같다(CHECK 문자열 리터럴의 `_utf8mb4`/`_ascii` 표시는 테이블 재구성 여부에 따른 MySQL 저장 형태 차이라 비교에서 뺀다). V9가 포함된 상태에서만 V10 이후를 적용한다.

### 1.1 로그인 없는 서비스의 의미

- **설계 가정:** 실제 서버 연동 시 공방 한 곳·창작자 한 명이 같은 MySQL 데이터를 사용하는 전용 설치형 서비스를 전제한다. 현재 브라우저 저장 필드와 서버 컬럼의 대응은 1.4절, 브라우저 저장소의 역할 변화는 [API.md 2.4절](API.md#depth-onboarding)을 참조한다. 여러 명의 서로 독립적인 익명 창작자가 동시에 가입 없이 쓰는 공개 SaaS는 아니다.
- `creator_profile`은 회원 계정이 아니라 AI 입력에 필요한 업무 프로필이다. ID=1인 한 행을 초기화하고 수정해 사용한다. `user`, 비밀번호, 이메일 인증, 로그인 세션, JWT, 권한 테이블은 만들지 않는다.
- 새로고침·재접속 후에도 DB의 공방·상품·글이 그대로 유지된다. localStorage나 브라우저 UUID를 데이터 소유권의 근거로 삼지 않는다.
- 프로필 ID는 서버가 결정한다. 프론트에서 임의의 창작자 ID를 받아 다른 사람의 자료를 선택하는 API를 만들지 않는다.
- 애플리케이션 로그인 없이 공개 인터넷에 쓰기 API를 노출하면 방문자가 같은 자료를 수정할 수 있다. 전용 기기·허용된 네트워크 등 배포 접근 범위를 별도로 정해야 한다. 이 ERD 자체가 접근 제어를 제공하지는 않는다.
- 여러 독립 창작자를 지원하기로 바뀌면 먼저 데이터 분리·재접속 식별 정책을 설계하고 이 문서를 개정한다. 지금 사용자 테이블을 선제 추가하지 않는다.

### 1.2 범위 구분

| 구분 | 테이블 | 설계 방향 |
| --- | --- | --- |
| DEPTH 1차 연결 | 13개: `creator_profile`, `onboarding_progress`, `story_answer`, `choice_item`, `choice_candidate`, `onboarding_checkpoint`, `product`, `product_image`, `product_image_original`, `work_project`, `content_document`, `content_revision`, `ai_job` | 현재 develop 프론트에서 동작하는 문답·상품·사진·제작 초안·확정 결과물·모의 생성을 서버로 옮긴다. 이 중 6개는 기존 테이블 개정, 7개는 신규 |
| 후속(이전 Must 나머지) | 10개: `brand_guideline`, `product_evidence`, `funding_plan`, `funding_reward`, `diagnosis_report`, `diagnosis_item`, `content_review`, `content_review_suggestion`, `funding_check_run`, `funding_check_item` | 상품 소개글·펀딩글 생성, 진단, 검토, 펀딩 점검. 현재 화면 없음 |
| 후속(Should/Could) | 5개: `marketing_plan`, `marketing_topic`, `sns_post`, `customer_reaction`, `customer_feedback` | SNS 주제·캡션, 고객 반응 |
| 제외 | 없음 | SP-02 판매 채널 자동 등록, MK-03 홍보 이미지 생성 |

총 **28개 테이블**(이전 21개 + 신규 7개)이다. 1.3절의 Feature ID 15개는 후속 서버 기능의 출처로 유지한다. 기능 수와 테이블 수는 다르다. 테이블 생성은 단계별로 하며, 후속 테이블을 1차 마이그레이션에 미리 만들지 않는다.

신규·개정은 ‘기존 재사용과 최소 추가’를 기준으로 했다. 프론트 상태 객체(`stages`)를 JSON 한 덩어리로 저장하지 않고 다음 이유로 분리했다.

| 결정 | 이유 |
| --- | --- |
| 작가 소개는 `creator_profile` 확장 | 공방명·작가명·분야는 이미 이 행이 단일 소유. 별도 답변 테이블을 두면 같은 값이 두 곳에 생김 |
| 재개 위치는 `onboarding_progress` 분리 | 이동마다 쓰는 탐색 힌트라 업무 자료의 version·잠금과 섞지 않음(마지막 쓰기 우선) |
| 이야기 5문답은 행 5개 | 답마다 version·건너뛰기·정리를 따로 저장하고 다른 탭 충돌을 답 단위로 감지 |
| 첫 방향·브랜드 7·디자인 5를 `choice_item` 하나로 통합 | 13개 모두 ‘후보 3안 → 선택 → 후보별 편집 → 확정’ 같은 수명. 그룹 코드로 구분 |
| 후보는 `choice_candidate` 분리 | 후보 원문·후보별 편집문·생성 작업을 행으로 보존하고, 선택 후보가 같은 항목 소속임을 복합 FK로 보장 |
| 정리 확인은 `onboarding_checkpoint` | 정리 문단·입력 서명·확인 시각을 단계별로 저장. 완료 여부는 저장하지 않고 계산 |
| 확정 결과물은 `content_document`·`content_revision` 재사용 | 불변 버전·확정 포인터 구조가 이미 있음. 상품과 무관한 문서를 허용하도록 개정하고, 문서는 `(creator_profile_id, result_source)`로 식별하며 `document_type`은 목록 분류로만 씀 |
| 제작 초안은 `work_project` 신규 | 작가 입력 준비 정보라 AI 글 버전(`content_revision`)과 다름. 확정 결과물 수에 들어가지 않음 |
| 교체 전 사진 원본은 `product_image_original` 신규 | 사진 칸(`product_image`)은 교체해도 ID가 유지되므로 한 행에 여러 이전 파일을 담을 수 없음. 파일을 디스크에만 남기면 추적 정보가 사라지므로 이전 파일마다 행을 남김. 현재 사진 수·목록·대표 사진 계산과 분리됨 |
| 생성 멱등 키는 자원별 컬럼 | A부 생성 자원은 삭제가 없어 행이 영구 처리 기록이 됨. 키 UNIQUE와 행 잠금으로 재생·충돌·처리 중 대기를 보장(API 3.6절). 공통 요청 테이블은 삭제·만료가 필요해질 때 검토 |

### 1.3 Feature List → 저장 구조 매핑

| ID / 행 | 기능 | 우선순위 | 주 저장 구조 | 범위·완료 판단 |
| --- | --- | --- | --- | --- |
| BR-01 / 2 | 공방의 브랜드 기준 저장 | Must | creator_profile, brand_guideline | 공방명 단일 저장, 명장 타이틀·분위기·피할 표현·확인된 역사 유지 |
| BR-02 / 3 | 창작자 기본 프로필 입력 | Must | creator_profile | 작가/공방·지역·경력·작업 분야·제작 방식·주요 작품 재조회 |
| SP-01 / 4 | 상품 정보 등록 | Must | product, product_image, product_evidence | 상품 정보·사진·확인 상태·소재 근거 유지 |
| SP-02 / 5 | 판매 채널에 상품 자동 등록 | Won’t for now | 없음 | 외부 계정·전송 이력·판매 채널 토큰 테이블 제외 |
| AC-01 / 6 | 부족한 정보 점검 및 보완 | Must | ai_job, diagnosis_report, diagnosis_item | 브랜드·프로필·상품의 진단 및 보완 우선순위 |
| AC-02 / 7 | 작성한 글 검토 및 수정 제안 | Must | ai_job, content_review, content_review_suggestion, content_revision | 특정 버전의 원문·이유·대체 문장 최대 3개, 반영/보류 저장 |
| WR-01 / 8 | 상품 소개글·펀딩글 초안 받기 | Must | ai_job, content_document, content_revision | 저장된 공방·상품 정보를 반영한 AI 초안 |
| WR-02 / 9 | 상품 소개글·펀딩글 수정 | Must | content_document, content_revision | 직접 수정 저장 후 현재 버전 재조회·검토 |
| WR-03 / 10 | 결과 확정 및 저장 | Must | content_document, content_revision | 확정한 버전을 변경 없이 재조회 |
| WR-04 / 11 | 확정 결과 복사·파일 내보내기 | Should | content_revision 재사용 | 선택한 확정 버전의 본문·줄바꿈 보존; 내보내기 이력 제외 |
| FD-01 / 12 | 펀딩 준비사항·누락 정보 점검 | Must | funding_plan, funding_reward, funding_check_run, funding_check_item, product_evidence, ai_job | 목표·리워드·가격·배송·근거 누락 및 보완·재점검 |
| MK-01 / 13 | SNS 콘텐츠 주제 제안 | Should | marketing_plan, marketing_topic, ai_job | 선택 채널·목적에 맞는 주제 목록과 선택 상태 |
| MK-02 / 14 | SNS 홍보글·캡션 초안 받기 | Should | sns_post, marketing_topic, content_revision, ai_job | 확정 소개글과 선택 주제로 짧은 글 1개 생성·수정·저장 |
| MK-03 / 15 | 상품 홍보 이미지 생성하기 | Won’t for now | 없음 | 생성 이미지·비교 이력 제외; 상품 사진 업로드와 구분 |
| MK-04 / 16 | 고객 반응 기록·분류·집계 | Could | customer_reaction, customer_feedback, ai_job | 문의 수 NULL/0 구분, 의견별 주제와 건수·비율 |

시트의 MK-04 기능명은 “고객 반응 기록, 분류, 집”으로 끝나며, 설명·완료 기준에 따라 이 문서에서 “집계”로 풀어 썼다. 원본 파일은 수정하지 않았다. 시트 18행의 모듈 링크는 별도 기능으로 세지 않았다.

<a id="depth-storage"></a>

### 1.4 현재 프론트 저장 필드 → 테이블 대응

소스는 `frontend/src/app/onboardingModel.js`(`createEmptyData`·`normalizeData`), `pages/questions/*`, `app/workDraftModel.js`다. 화면 열림 상태·메뉴·색은 저장 대상이 아니다. 예시 계정·활성 공방·예시 초기값을 옮기지 않는다.

| 프론트 저장 필드 | 테이블.컬럼 | 비고 |
| --- | --- | --- |
| `stages.about.answers.artistName` / `workField` | `creator_profile.creator_name` / `work_field` | ABOUT 준비 조건 |
| `mainWorks` / `materials` | `creator_profile.representative_works` / `production_method` | 처음 상품 이름·소재 미리 채움에 사용 |
| `brandName` | `creator_profile.workshop_name` | 비우면 앱이 이름을 지어내지 않음 |
| `career`(`'N년'`) | `creator_profile.activity_years` | 정수 N. 다른 형식은 반입 불가 항목(API 10장) |
| `region` / `provinceCode` / `reference` | `creator_profile.region` / `region_code` / `reference_link` | |
| `lastPath`, `positions.{about,start,brand,design}` | `onboarding_progress.last_question_path`, `*_position` | |
| `stages.brand.introSeen` | `onboarding_progress.brand_intro_seen` | |
| `mode`, `managementPath` | 없음 | 서버로 옮기지 않음. 완료 사용자는 항상 `/work` |
| `stages.start.answers[i]` / `details[i]` / `skipped[i]` | `story_answer.answer_text` / `detail_text` / `skipped` | i → `question_key`(ORIGIN…MONTHLY_GOAL) |
| `summaries[i]` / `followups[i]` | `story_answer.summary_text` / `followup_text` | |
| `stages.start.direction`, `stages.brand.items[0..6]`, `stages.design.items[0..4]` | `choice_item` 13행 | `item_key`로 구분 |
| `…candidates[j]` `{title, summary, text, reason, evidence}` | `choice_candidate.title`, `summary`, `original_text`, `reason`, `evidence_text` | j → `candidate_no` |
| 디자인 후보 `swatches`·`typeFamily`·`typeDetail`·`symbol`·`symbolDetail`·`ratioPreview`·`layout`·`style` | `choice_candidate.attributes`(JSON) | 4.25절 스키마 |
| `…edits[j]` | `choice_candidate.edited_text` | 후보별 편집. 빈 문자열 보존 |
| `…selected` / `…approved` / `…basis` | `choice_item.selected_candidate_id` / `approved_at` / `basis_hash` | |
| `checkpoints[key].{signature, sections, accepted}` | `onboarding_checkpoint.input_hash` / `sections` / `accepted_at` | 서명 문자열 대신 해시 |
| `stages.products.items[]` `{id, name, material, price, size, method, description, createdAt}` | `product.product_id`(서버 발급), `name`, `material`, `price`, `size_description`, `production_method`, `description`, `created_at` | 문자열 가격 → DECIMAL |
| `photos[]` `{id, assetId, filename, type, size, cut, addedAt}` | `product_image.product_image_id`, `storage_key`, `original_filename`, `content_type`, `byte_size`, `cut_code`, `created_at` | Blob은 파일 저장소 |
| `photos[]` `{prompt, cutoutRequest, candidates, selected, checks, approved, approvedAt}` | `request_prompt`, `cutout_requested_at`, `composition_requests`, `selected_request_no`, `check_*`, `review_approved_at` | `resultKind`는 고정 문구라 저장 안 함 |
| `results[]` `{source, title, type, text, version, at}` | `source` → `content_document.result_source`, `type` → `content_document.document_type`, `title`·`text`·`version`·`at` → `content_revision.title`·`body`·`revision_no`·`confirmed_at` | 출처 8종: `brand-first-document`→BRAND_FIRST_DOCUMENT, `brand-document`→BRAND_DOCUMENT, `design-system`→DESIGN_SYSTEM, `question-checkpoint-{about·start·brand·products·design}`→CHECKPOINT_{KEY}. 분류: ‘브랜드 문서’→BRAND_DOCUMENT, ‘디자인 자산’→DESIGN_ASSET, ‘단계 정리’→STAGE_SUMMARY. 프론트도 `source`로 버전을 잇고 `type`은 필터 라벨로만 쓴다 |
| IndexedDB 제작 초안 `{id, type, title, productId, context, concept, status, step, revision, createdAt, updatedAt}` | `work_project.work_project_id`(서버 발급), `work_type`, `title`, `product_id`, `context`, `concept`, `status`, `step`, `version`, `created_at`, `updated_at` | `revision`(1부터) → `version`(0부터) |
| sessionStorage 미저장 입력 | 없음 | 탭 임시 보관 유지 |

비활성 화면의 저장 영향(후속, 이번 개정에서 테이블 추가 없음):

| 저장 대상 | 기존 테이블 | 결정 필요 |
| --- | --- | --- |
| 제작 4~7단계(본문·확인·활용) | `content_document`, `content_revision`, `ai_job` | **W1에서 결정**(API B13장): 상품 소개글은 `content_document.work_project_id`(4.9절, V8)로 작업당 1문서, 스냅샷은 API B13.5절. 상세페이지 외 유형·결과물 화면 표시는 미결정(API B13.11절) |
| 공고·제안 서류 | `funding_plan` 등은 펀딩 준비용 | 외부 공고·지원 자격·신청 상태는 별도 의미 |
| 발행·승인·문자·캘린더 | `marketing_plan`, `marketing_topic`, `sns_post` | 수신 동의·예약·승인 버전·실행 이력 |
| 판매·고객 반응·채널·도움 | `customer_reaction`, `customer_feedback` | 주문·채널 수집·문의 원천과 보관 기간 |

## 2. 공통 저장 계약

### 2.1 데이터 타입과 기본값

| 항목 | 설계 기준 |
| --- | --- |
| DB | MySQL 8.4 계열을 제안 기준으로 사용. 실제 채택 버전에서 마이그레이션 검증 필요 |
| 엔진·문자셋 | InnoDB, utf8mb4. 일반 텍스트는 utf8mb4_0900_ai_ci 제안 |
| 테이블·컬럼 | 소문자 snake_case. Java 클래스 PascalCase, 필드 camelCase |
| PK / FK | signed BIGINT → Java Long. 대부분 IDENTITY/AUTO_INCREMENT; `creator_profile`·`onboarding_progress` ID만 고정 1 |
| 돈 | 원화 정수 DECIMAL → BigDecimal. float/double 사용 금지 |
| 상태 | VARCHAR + Java enum 문자열 매핑 + 명시적인 DB CHECK. enum ordinal 금지 |
| 시각 | DATETIME(6)에 UTC 저장. API에서 시간대를 명시하고 화면은 Asia/Seoul로 표시 |
| 날짜 | DATE → LocalDate. 배송 예정일·게시 날짜는 시각으로 임의 변환하지 않음 |
| 본문 | TEXT/MEDIUMTEXT, 줄바꿈 보존. 기본은 평문이며 HTML을 사실 데이터로 저장하지 않음 |
| JSON | (1) AI 요청 당시의 입력 스냅샷, (2) 서버가 스키마를 검증하는 표시용 고정 구조(디자인 후보 속성 4.25절, 단계 정리 문단 4.26절, 사진 합성 요청안 4.4절)에만 사용. 관계·필터·집계·완료 판정에 쓰는 값과 상품·리워드·의견은 정규 컬럼 |
| 멱등 키 | 생성 API의 `Idempotency-Key`는 만든 행의 `creation_idempotency_key VARCHAR(64)`(ASCII bin, UNIQUE)와 `creation_request_hash CHAR(64)`에 저장. AI 작업은 기존 `ai_job.idempotency_key`·`request_hash`. 해시 입력·재생·처리 중·실패·만료 규칙은 API 3.6절 |
| NULL | 모름·미입력·미실행을 의미. 0, 빈 배열, 빈 글과 구분 |
| ID API 표현 | JavaScript 정밀도 손실 방지를 위해 BIGINT ID는 API에서 10진 문자열로 직렬화하는 계약 권장 |

상세 표의 `N`은 NOT NULL, `Y`는 NULL 허용이다. `없음`은 DB DEFAULT를 선언하지 않는다는 뜻이다. 특히 필수 시각은 서버가 설정하며, Java 초기값을 DB DEFAULT로 간주하지 않는다. `AUTO_INCREMENT`는 PK 생성 규칙이다. nullable TEXT·JSON에 임의의 빈 문자열 기본값을 넣지 않는다.

`version`이 있는 엔티티는 낙관적 잠금 대상으로 매핑하고 0 이상을 유지한다. 근거·리워드 변경과 사진 파일 추가·교체(사실 변경)는 상품·준비안의 버전에도 반영한다. 사진의 검수 체크·요청 문구·요청안 변경은 사진 자신의 version만 올린다. 각 변경과 부모 버전 증가를 같은 트랜잭션에서 수행한다. 문자열 길이는 DB와 요청 검증 양쪽에서 맞추고 본문·스냅샷 크기 상한은 API 설계에서 정한다.

### 2.2 DB와 서비스가 각각 보장할 내용

- DB: PK/FK, NOT NULL, UNIQUE, 고정 코드 집합, 비음수 수치, 행 내부 상태 조합을 보장한다.
- 서비스: 다른 테이블의 상태·상품 일치·문서 일치·확정 여부·AI 입력 검증·원문 위치 검증을 보장한다. 이런 조건을 MySQL CHECK만으로 구현했다고 주장하지 않는다.
- FK 컬럼의 NULL 여부와 상태를 함께 검사하는 조건은 상세 표 아래 `서비스 불변조건`으로 분리했다. MySQL의 FK 참조 동작과 CHECK 조합 제한을 피하기 위한 선택이며, 해당 조건은 물리 DB CHECK로 보장한다고 해석하지 않는다.
- 테이블마다 표의 FK와 아래 UNIQUE/INDEX/CHECK를 마이그레이션에 명시한다. JPA 어노테이션만 보고 운영 DB에 적용되었다고 판단하지 않는다.
- JSON은 유효한 JSON인지와 업무 스키마가 맞는지를 구분한다. AI가 준 JSON은 백엔드가 필수 키·타입·길이·허용 코드를 검증한 후 저장한다.
- 연관관계는 필요한 단방향 LAZY 조회를 우선하고, 다른 도메인의 Entity를 복제하지 않는다.

## 3. 관계 다이어그램

다이어그램은 이해를 돕는 관계 요약이다. 정확한 컬럼·선택 여부·복합 FK·삭제 동작은 4~7장을 따른다. 하나의 거대한 그림 대신 업무 관계별로 나누었다.

### 3.0 DEPTH 1차 연결

```mermaid
erDiagram
    direction TB
    creator_profile ||--|| onboarding_progress : progress
    creator_profile ||--|{ story_answer : answers
    creator_profile ||--|{ choice_item : items
    choice_item ||--o{ choice_candidate : candidates
    ai_job ||--o{ choice_candidate : generated
    creator_profile ||--|{ onboarding_checkpoint : checkpoints
    creator_profile ||--o{ product : products
    product ||--o{ product_image : photos
    product_image ||--o{ product_image_original : replaced_files
    creator_profile ||--o{ work_project : drafts
    product |o--o{ work_project : optional_product
    creator_profile ||--o{ content_document : documents
    content_document ||--o{ content_revision : versions
    work_project |o--o| content_document : product_description_W1
```

`work_project`↔`content_document`는 W1(4.9절 `work_project_id`, V8)이다. 그림에 없는 선택 관계: `choice_item.selected_candidate_id`(같은 항목의 후보만, 6.4절 복합 FK), `choice_item.pending_ai_job_id`(진행 중 생성 작업 0..1), `onboarding_checkpoint.accepted_revision_id`(확인한 정리 문서 버전 0..1). 문답 결과 문서(`result_source IS NOT NULL`)는 프로필·출처마다 하나다.

### 3.1 공방·상품

```mermaid
erDiagram
    direction TB
    creator_profile ||--|| brand_guideline : brand
    creator_profile ||--o{ product : products
    product ||--o{ product_image : photos
    product ||--o{ product_evidence : evidence
```

brand_guideline의 FK+UNIQUE는 DB상 0..1을 보장하며, 초기화 트랜잭션과 삭제 제한으로 운영 시 1:1을 유지한다.

### 3.2 글 버전과 검토

```mermaid
erDiagram
    direction TB
    product ||--o{ content_document : documents
    content_document ||--o{ content_revision : revisions
    content_revision ||--o{ content_review : reviews
    content_review ||--o{ content_review_suggestion : suggestions
    content_revision o|--o{ content_review_suggestion : applied_result
```

문서의 current/confirmed 포인터는 같은 문서의 버전으로 돌아가는 선택 관계이며 6.2의 복합 FK로 제한한다. 제안의 applied_result는 반영 전에는 없다. 검토당 제안 수는 0~3개다. W2(API B14장; 두 테이블은 W2-1의 V9로 develop 병합, 조회 API EP-RV-02·03은 W2-2로 develop 병합(PR #35, `b52577e`), 쓰기 API 미구현)에서 이 그림의 검토 두 테이블을 W1 상품 소개글(`work_project_id IS NOT NULL`인 문서)에 한해 V9로 만든다(4.13·4.14절). `ai_job ||--o| content_review`(작업 1 : 검토 0..1)는 그림에 없는 관계다.

### 3.3 진단과 펀딩

```mermaid
erDiagram
    direction TB
    product ||--o{ diagnosis_report : diagnoses
    diagnosis_report ||--o{ diagnosis_item : findings
    product ||--o{ funding_plan : funding_plans
    funding_plan ||--o{ funding_reward : rewards
    funding_plan ||--o{ funding_check_run : checks
    funding_check_run ||--|{ funding_check_item : results
```

funding_plan 1:N content_document 관계는 FUNDING_STORY 문서에만 적용한다. funding_check_run은 작성 후 점검할 때 content_revision 하나를 선택 참조한다. ai_job과 결과 연결은 8.1의 표에 별도로 정리한다.

### 3.4 마케팅 확장

```mermaid
erDiagram
    direction TB
    product ||--o{ marketing_plan : planning
    marketing_plan ||--|{ marketing_topic : topics
    marketing_topic ||--o{ sns_post : captions
    content_revision ||--o{ sns_post : confirmed_source
    sns_post o|--o{ customer_reaction : optional_source
    customer_reaction ||--o{ customer_feedback : opinions
```

customer_reaction은 상품을 선택 참조하며, SNS 초안 없이 외부 게시물만 기록할 수도 있다. “최소 한 개의 주제/점검 항목” 조건은 성공 결과 저장 시 서비스에서 검사한다.

## 4. 테이블 정의

### 4.0 단계 구분

| 단계 | 테이블(절) |
| --- | --- |
| DEPTH 1차 · 개정 | `creator_profile`(4.1), `product`(4.3), `product_image`(4.4), `ai_job`(4.6), `content_document`(4.9), `content_revision`(4.10) |
| DEPTH 1차 · 신규 | `onboarding_progress`(4.22), `story_answer`(4.23), `choice_item`(4.24), `choice_candidate`(4.25), `onboarding_checkpoint`(4.26), `work_project`(4.27), `product_image_original`(4.28) |
| B부 W1(V8) | `content_document.work_project_id`(4.9) |
| B부 W2(V9, W2-1 PR #34로 develop 병합) | `content_review`(4.13), `content_review_suggestion`(4.14) |
| 후속 | 4.2, 4.5, 4.7, 4.8, 4.11, 4.12, 4.15~4.21 |

공통 시각·version도 표에 모두 적었다. 표에 없는 user_id, role, password, workspace_id 등의 컬럼을 추가하지 않는다. 후속 테이블은 해당 기능 작업에서 만든다.

### 4.1. `creator_profile` — CreatorProfile

소유 도메인: `profile` · 단계: **DEPTH 1차(개정)** · API: D-ON-01, D-PF-01, D-PF-02

구현 상태(2026-11-23, `feat/api-profile`): `db/migration/V1__create_creator_profile.sql`, `profile/entity/CreatorProfile`, `profile/repository/CreatorProfileRepository`(PK 조회, `FOR UPDATE` 조회, 없는 행만 넣는 초기화 INSERT), `profile/dto`(요청·응답 DTO), `profile/service`(조회·저장·서버 시작 초기화), `profile/controller`(D-PF-01·02 라우트)를 작성했다. 로컬 격리 DB `ax_coaching_isolated_test`(MySQL 8.0.44)에서 Flyway V1 적용·`ddl-auto=validate`·CHECK 4개·`FOR UPDATE` 잠금·초기화 재실행 보존을 `integrationTest`로 검증했다(2026-11-23). 개발 DB `ax_coaching`에는 아직 적용하지 않았다. `region_code` CHECK는 이 표의 A~Z이고, API 허용 목록(현재 지도 타일 A~Q)은 서비스 검사로 둔다. D-PF-02 잠금 순서(2026-11-24, `fix/api-profile-onboarding-lock`): 문답 루트(4.22) → 이 행(API 8.9). 루트가 없으면 503이고 이 행을 읽거나 쓰지 않는다. 루트 잠금은 profile이 정의한 `ProfileWriteLock`을 onboarding이 구현한다(5장). AI 작업 공통 접수 게이트(2026-11-26, `feat/api-writing-ai-generation` W1-3-6A): 모든 AI 작업 접수가 이 행을 `SELECT creator_profile_id … FOR UPDATE`(`CreatorProfileRepository.lockRowById`, 키만 읽음)로 잠가 커밋까지 쥔다. 행 값·version·`updated_at`은 바뀌지 않으며(격리 DB에서 확인) 새 컬럼·테이블은 없다. 잠금 계약(접수 경로의 SQL 순서는 실제 Hibernate SQL 기록 테스트, 결과 적용·취소는 잠금 대기 관찰 테스트로 확인; 확인한 경로의 관찰이며 모든 실행 순서의 증명은 아니다): A부 D-CH-02 문답 루트 → 이 행 → `choice_item`; W1 EP-WR-05 `work_project` `FOR SHARE` → `content_document` `FOR UPDATE` → 이 행; AI 결과 적용·취소·복구 `ai_job` → 문서(W1) 또는 루트 → `choice_item`(문답) → 일반 읽기이며 이 행을 잡지 않는다. D-PF-02(루트 → 이 행)는 D-CH-02와 앞부분이 같다. 상품·제작·문서 INSERT의 FK 검사는 이 행에 공유 잠금을 걸어 게이트가 그 커밋을 기다릴 수 있으나, 그 트랜잭션들은 이 행 뒤에 루트·작업·문서·작업 행을 기다리지 않는다.

회원 계정이 아닌 창작자·공방의 기본 정보 한 건. 문답 ‘작가님 소개’의 원본이다.

| 컬럼 | MySQL 타입 | NULL | DB 기본값/생성 | 키 | 의미 |
| --- | --- | --- | --- | --- | --- |
| creator_profile_id | BIGINT | N | 없음 | PK | 고정값 1; AUTO_INCREMENT 사용 안 함 |
| creator_name | VARCHAR(100) | Y | NULL | — | 작가명·호칭(`artistName`). 임시 저장은 NULL 허용, ABOUT 준비 조건에서 필수 |
| work_field | VARCHAR(200) | Y | NULL | — | 주로 하는 작업(`workField`). ABOUT 준비 조건에서 필수 |
| representative_works | TEXT | Y | 없음 | — | 만드는 작품(`mainWorks`); 상품 FK 목록을 쉼표로 저장하지 않음 |
| production_method | TEXT | Y | 없음 | — | 재료와 기법·일반 제작 방식(`materials`) |
| workshop_name | VARCHAR(150) | Y | NULL | — | 공방·브랜드 이름(`brandName`). 이 테이블에만 저장 |
| activity_years | SMALLINT | Y | NULL | — | 활동 기간(년). NULL=미정 |
| region | VARCHAR(150) | Y | NULL | — | 작업 지역 문장 |
| region_code | CHAR(1) | Y | NULL | — | 지도 타일 코드(`provinceCode`), ASCII bin. 서버가 허용 목록 검사 |
| reference_link | VARCHAR(500) | Y | NULL | — | 홈페이지·SNS 링크 또는 계정명. URL 형식 강제·자동 방문 없음 |
| career_description | TEXT | Y | 없음 | — | 후속: 경력 설명. 임의로 연도·수상 내역을 생성하지 않음 |
| introduction | TEXT | Y | 없음 | — | 후속: 창작자 소개 |
| version | BIGINT | N | 0 | — | 낙관적 잠금 버전 |
| created_at | DATETIME(6) | N | 없음 | — | UTC 생성 시각 |
| updated_at | DATETIME(6) | N | 없음 | — | UTC 수정 시각 |
- 행 내부 CHECK: `creator_profile_id = 1`; `activity_years IS NULL OR activity_years BETWEEN 1 AND 99`; `region_code IS NULL OR region_code BETWEEN 'A' AND 'Z'`.

초기화는 서버 시작 시 실행하는 재실행 가능 트랜잭션이다. 최종적으로 ID=1 프로필, `onboarding_progress` 1행, `story_answer` 5행, `choice_item` 13행, `onboarding_checkpoint` 5행을 만들며, 구현 단위(5장)마다 그 단위의 테이블 행을 더한다(1단위는 프로필만). 없는 행만 넣고 기존 행·입력을 덮어쓰지 않는다. 조회·수정 API는 행을 만들지 않고, 행이 없으면 503 `INITIALIZATION_REQUIRED`다. 미입력은 NULL로 유지한다. 공방명은 brand_guideline에 복제하지 않는다. 프로필 삭제 기능은 만들지 않는다. 바뀐 값은 ABOUT 정리 서명과 공방명을 쓰는 후보 근거로 파생 상태에 드러나며, 확정·확인을 직접 지우지 않는다.

### 4.2. `brand_guideline` — BrandGuideline

소유 도메인: `profile` · 단계: **후속**(이전 Must)

BR-01. 글의 분위기, 피할 표현, 확인된 공방 역사를 관리한다. **후속 테이블.** 브랜드 7영역·디자인 5항목의 원본은 `choice_item`(4.24)이 소유하며 이 테이블에 복제하지 않는다. `desired_tone`을 ‘말투·슬로건’ 확정 문장으로 자동 채우지 않는다. 후속 AI 작업은 두 원본을 함께 읽어 스냅샷에 넣는다.

| 컬럼 | MySQL 타입 | NULL | DB 기본값/생성 | 키 | 의미 |
| --- | --- | --- | --- | --- | --- |
| brand_guideline_id | BIGINT | N | AUTO_INCREMENT | PK | 브랜드 기준 ID |
| creator_profile_id | BIGINT | N | 없음 | FK creator_profile.creator_profile_id; UQ | 창작자 프로필당 최대 한 건 |
| master_title | VARCHAR(200) | Y | NULL | — | 사용자가 입력한 유기 명장 타이틀 원문 |
| master_title_verified | BOOLEAN | N | FALSE | — | 창작자가 근거를 확인했는지; AI 판단값 아님 |
| master_title_evidence | TEXT | Y | 없음 | — | 타이틀의 확인 근거·출처 메모 |
| desired_tone | TEXT | Y | 없음 | — | 원하는 분위기와 표현 방식 |
| forbidden_expressions | TEXT | Y | 없음 | — | 피할 표현; 줄바꿈으로 구분한 자연어 지침 |
| verified_history | TEXT | Y | 없음 | — | 창작자가 확인한 공방 역사만 저장 |
| history_evidence | TEXT | Y | 없음 | — | 역사 확인 근거·출처 메모 |
| version | BIGINT | N | 0 | — | 낙관적 잠금 버전 |
| created_at | DATETIME(6) | N | 없음 | — | UTC 생성 시각 |
| updated_at | DATETIME(6) | N | 없음 | — | UTC 수정 시각 |
- UNIQUE: `(creator_profile_id)`.

이 테이블을 도입하는 후속 단계에서 초기화 트랜잭션에 추가해 프로필당 한 건을 만든다(1차 초기화에는 없음). master_title_verified=true인 경우 타이틀과 근거가 모두 필요하다. 타이틀을 수정하면 확인 상태를 false로 되돌린다. verified_history를 저장하려면 근거 입력과 명시적인 사용자 확인을 요구한다. 미확인 역사는 이 필드에 넣지 않는다. 비어 있는 타이틀을 AI가 명장 경력으로 보충하지 않는다.

### 4.3. `product` — Product

소유 도메인: `product` · 단계: **DEPTH 1차(개정)** · API: D-ON-01, D-PD-02, D-PD-04

SP-01. 작품(상품)의 실제 정보. 문답 상품 단계와 제작 0단계가 참조한다.

| 컬럼 | MySQL 타입 | NULL | DB 기본값/생성 | 키 | 의미 |
| --- | --- | --- | --- | --- | --- |
| product_id | BIGINT | N | AUTO_INCREMENT | PK | 상품 ID |
| creator_profile_id | BIGINT | N | 없음 | FK creator_profile.creator_profile_id | 소유 공방; 서버에서 1로 결정 |
| name | VARCHAR(200) | Y | NULL | — | 상품명. 임시 저장 NULL 허용, 기본 정보 준비 조건에서 필수 |
| material | VARCHAR(500) | Y | NULL | — | 사용자가 입력한 소재; 성분 비율을 AI가 추정하지 않음 |
| size_description | VARCHAR(500) | Y | NULL | — | 규격·크기(`size`) |
| price | DECIMAL(12,0) | Y | NULL | — | 원화 가격. NULL=미입력, 0=입력한 0원(임시 저장 허용), 준비 조건은 > 0 |
| production_method | TEXT | Y | 없음 | — | 해당 상품의 제작 방식(`method`) |
| description | TEXT | Y | 없음 | — | 작가가 입력한 상품 설명; AI 글과 분리 |
| features | TEXT | Y | 없음 | — | 후속: 특징·쓰임 |
| care_instructions | TEXT | Y | 없음 | — | 후속: 사용·관리 안내 |
| verification_status | VARCHAR(20) | N | ‘UNCONFIRMED’ | — | 후속: 상품 정보 확인 상태 |
| verified_at | DATETIME(6) | Y | NULL | — | 후속: 확인 시각 |
| archived_at | DATETIME(6) | Y | NULL | — | 후속: 숨김 시각(현재 화면 없음) |
| creation_idempotency_key | VARCHAR(64) | Y | NULL | UQ | 생성 요청 멱등 키(ASCII bin). 키 없이 만든 행(후속 이관 등)은 NULL |
| creation_request_hash | CHAR(64) | Y | NULL | — | 같은 키의 다른 요청 판별용 SHA-256 |
| version | BIGINT | N | 0 | — | 낙관적 잠금 버전 |
| created_at | DATETIME(6) | N | 없음 | — | UTC 생성 시각. 상품 순서·대표 상품 판정 기준 |
| updated_at | DATETIME(6) | N | 없음 | — | UTC 수정 시각 |
- UNIQUE: `(creation_idempotency_key)`.
- 조회 인덱스: `(creator_profile_id, archived_at, created_at, product_id)`.
- 행 내부 CHECK: `price IS NULL OR price >= 0`; `(verification_status = 'CONFIRMED' AND verified_at IS NOT NULL) OR (verification_status = 'UNCONFIRMED' AND verified_at IS NULL)`; `(creation_idempotency_key IS NULL AND creation_request_hash IS NULL) OR (creation_idempotency_key IS NOT NULL AND creation_request_hash IS NOT NULL)`.

기본 정보 준비(`basicReady`) = 이름·소재가 비어 있지 않고 가격 > 0. 대표 상품은 `created_at, product_id` 순에서 처음 준비된 상품(없으면 첫 상품)이며 저장하지 않는다. 순서 변경·대표 지정 컬럼은 화면이 없어 두지 않는다. 사실 필드·사진 파일이 바뀌면 `verification_status`를 UNCONFIRMED로 되돌린다. 상품명 중복을 허용한다. 삭제 기능은 없다.

### 4.4. `product_image` — ProductImage

소유 도메인: `product` · 단계: **DEPTH 1차(개정)** · API: D-IM-02~08

SP-01. 상품 사진 원본 한 장(칸)과 사진 작업 상태. 이미지 생성·합성 결과 파일은 없다.

| 컬럼 | MySQL 타입 | NULL | DB 기본값/생성 | 키 | 의미 |
| --- | --- | --- | --- | --- | --- |
| product_image_id | BIGINT | N | AUTO_INCREMENT | PK | 사진 칸 ID. 파일을 바꿔도 유지 |
| product_id | BIGINT | N | 없음 | FK product.product_id | 상품 |
| storage_key | VARCHAR(512) | N | 없음 | UQ | 현재 파일의 서버 저장 키; ASCII bin |
| original_filename | VARCHAR(255) | N | 없음 | — | 현재 파일의 업로드 파일명 |
| content_type | VARCHAR(100) | N | 없음 | — | 서버가 검사한 MIME(JPEG/PNG/WebP) |
| byte_size | BIGINT | N | 없음 | — | 파일 크기 |
| sort_order | INT | N | 없음 | — | 올린 순서, 0부터 |
| cut_code | VARCHAR(20) | N | 없음 | — | FRONT / TOP / SIDE / ANGLE_45 / DETAIL |
| alt_text | VARCHAR(500) | Y | NULL | — | 후속: 사진 설명 |
| request_prompt | TEXT | Y | 없음 | — | 바꾸고 싶은 분위기(요청 문구) |
| cutout_requested_at | DATETIME(6) | Y | NULL | — | 배경 분리 요청을 기록한 시각(결과 이미지 없음) |
| composition_requests | JSON | Y | NULL | — | 합성 요청안 3개(아래 스키마) |
| selected_request_no | TINYINT | Y | NULL | — | 고른 요청안 0~2 |
| check_shape | BOOLEAN | N | FALSE | — | 형태·비율 확인 |
| check_pattern | BOOLEAN | N | FALSE | — | 문양 확인 |
| check_color | BOOLEAN | N | FALSE | — | 고유 색상 확인 |
| check_detail | BOOLEAN | N | FALSE | — | 디테일 확인 |
| check_lighting | BOOLEAN | N | FALSE | — | 빛·그림자·경계 확인 |
| review_approved_at | DATETIME(6) | Y | NULL | — | 검수한 원본 확정 시각 |
| file_replaced_at | DATETIME(6) | Y | NULL | — | 마지막 파일 교체 시각 |
| creation_idempotency_key | VARCHAR(64) | Y | NULL | UQ | 업로드 멱등 키(ASCII bin) |
| creation_request_hash | CHAR(64) | Y | NULL | — | 같은 키의 다른 업로드 판별 |
| version | BIGINT | N | 0 | — | 사진 작업 상태의 낙관적 잠금 |
| created_at | DATETIME(6) | N | 없음 | — | UTC 생성 시각 |
| updated_at | DATETIME(6) | N | 없음 | — | UTC 수정 시각 |
- UNIQUE: `(storage_key)`; `(product_id, sort_order)`; `(creation_idempotency_key)`.
- 행 내부 CHECK: `byte_size > 0`; `sort_order >= 0`; `cut_code IN (...)`(7장); `selected_request_no IS NULL OR selected_request_no BETWEEN 0 AND 2`; `selected_request_no IS NULL OR composition_requests IS NOT NULL`; `review_approved_at IS NULL OR (check_shape AND check_pattern AND check_color AND check_detail AND check_lighting)`; 멱등 키·해시는 함께 NULL 또는 함께 NOT NULL.

`composition_requests` JSON 계약: 길이 3인 배열, 각 원소 `{"title": 1~100자, "text": 1~1,000자, "reason": 0~300자}`, 다른 키 금지. 서버 템플릿(`photo-request-v1`)이 만들고 저장 전에 서버가 검증한다. 구조를 바꾸면 템플릿 버전을 올리고 이전 형태도 읽을 수 있게 한다. 사용자가 직접 편집하지 않는다.

이 테이블의 행이 **현재 사진**이며 상품당 최대 10행이다(API U-02). 상한은 행 수 집계라 DB CHECK로 표현할 수 없으므로 업로드 트랜잭션이 상품 행을 `FOR UPDATE`로 잠근 안에서 행 수를 세어 보장한다(8.10절). 교체 전 원본은 `product_image_original`(4.28)에 있어 행 수·목록·대표 사진에 들어가지 않는다. 대표 사진은 `sort_order` 순에서 `review_approved_at`이 있는 첫 사진, 없으면 첫 사진이며 저장하지 않는다. 바이너리·만료 URL을 DB에 저장하지 않는다. 업로드·교체의 파일 쓰기와 실패 정리는 8.10절이다. 교체는 같은 행의 파일 컬럼을 바꾸고 검수 체크·확정·요청안·선택·배경 분리 요청을 초기화(요청 문구 유지)하며, 이전 파일을 `product_image_original`에 기록하고, 사진·상품 version을 함께 올린다.

### 4.5. `product_evidence` — ProductEvidence

소유 도메인: `product` · 단계: **후속**(이전 Must)

SP-01·AC-01·FD-01. 소재·제작 방식 등 주장을 뒷받침하는 근거 자료와 확인 상태.

| 컬럼 | MySQL 타입 | NULL | DB 기본값/생성 | 키 | 의미 |
| --- | --- | --- | --- | --- | --- |
| product_evidence_id | BIGINT | N | AUTO_INCREMENT | PK | 근거 ID |
| product_id | BIGINT | N | 없음 | FK product.product_id | 상품 |
| evidence_type | VARCHAR(30) | N | 없음 | — | MATERIAL / PROCESS / OTHER |
| claim_text | TEXT | N | 없음 | — | 확인하려는 실제 주장 |
| source_text | TEXT | Y | 없음 | — | 근거 설명·인용·자료 메모 |
| source_url | VARCHAR(2048) | Y | NULL | — | 선택 입력한 외부 근거 주소 |
| verification_status | VARCHAR(20) | N | ‘UNCONFIRMED’ | — | 사람이 근거를 확인한 상태 |
| verified_at | DATETIME(6) | Y | NULL | — | 확인 시각 |
| version | BIGINT | N | 0 | — | 낙관적 잠금 버전 |
| created_at | DATETIME(6) | N | 없음 | — | UTC 생성 시각 |
| updated_at | DATETIME(6) | N | 없음 | — | UTC 수정 시각 |
- 조회 인덱스: `(product_id, evidence_type, verification_status)`.
- 행 내부 CHECK: `(verification_status = 'CONFIRMED' AND verified_at IS NOT NULL) OR (verification_status = 'UNCONFIRMED' AND verified_at IS NULL)`.

본문 메모 또는 URL 중 하나 이상을 입력한다. 둘 다 입력해도 된다. URL 자체가 사실 확인을 보증하지 않는다. 주장이나 근거가 바뀌면 확인 상태를 초기화한다. 이번 범위는 근거 텍스트·링크 저장이며 별도 인증서 업로드 화면은 추가하지 않는다.

### 4.6. `ai_job` — AiJob

소유 도메인: `ai` · 단계: **DEPTH 1차(개정)** · API: D-CH-02, D-AI-01, D-AI-02(B부 AI API도 사용)

AI 생성·진단·검토의 요청 입력, 상태, 실패·취소 정보를 공통 기록한다. 결과 원문은 기능별 테이블이 소유한다(문답 후보는 `choice_candidate`).

| 컬럼 | MySQL 타입 | NULL | DB 기본값/생성 | 키 | 의미 |
| --- | --- | --- | --- | --- | --- |
| ai_job_id | BIGINT | N | AUTO_INCREMENT | PK | AI 작업 ID |
| product_id | BIGINT | Y | NULL | FK product.product_id | 대상 상품. 문답 후보 생성(ONBOARDING_DIRECTION·BRAND_LAYER·DESIGN_ITEM)과 상품 미지정 반응 분류는 NULL |
| purpose | VARCHAR(40) | N | 없음 | — | AI 작업 종류; 7장 코드 목록 |
| idempotency_key | VARCHAR(64) | N | 없음 | UQ | 요청 중복 방지 키; ASCII·대소문자 구분 |
| request_hash | CHAR(64) | N | 없음 | — | 동일 키의 다른 요청을 거절하기 위한 SHA-256 |
| input_snapshot | JSON | N | 없음 | — | 실제 전달한 입력·출처 ID·버전·확인 상태의 고정 스냅샷 |
| snapshot_schema_version | INT | N | 1 | — | 스냅샷 구조 버전 |
| prompt_version | VARCHAR(50) | N | 없음 | — | 적용한 프롬프트 템플릿 버전 |
| provider | VARCHAR(50) | N | 없음 | — | AI 제공자 식별자: 서버 내부 `mock`(외부 호출 없음) 또는 `baze`(BAZE Gateway). 접수 때 설정값으로 고정하고 실행은 이 값을 따른다(API 4.1) |
| model_name | VARCHAR(100) | N | 없음 | — | 실제 호출 모델명(`baze`는 접수 때의 `BAZE_MODEL`, 실행 때 이 값으로 호출); 특정 모델명 하드코딩 금지 |
| status | VARCHAR(20) | N | ‘PENDING’ | — | PENDING / RUNNING / SUCCEEDED / FAILED / CANCELLED |
| error_code | VARCHAR(100) | Y | NULL | — | 내부에서 정제한 실패 코드 |
| error_message | VARCHAR(500) | Y | NULL | — | 비밀키·외부 원문을 제거한 실패 설명 |
| cancel_requested_at | DATETIME(6) | Y | NULL | — | 사용자가 취소(결과 적용 중단)를 요청한 시각 |
| started_at | DATETIME(6) | Y | NULL | — | 실행 시작 시각 |
| finished_at | DATETIME(6) | Y | NULL | — | 성공 또는 실패 확정 시각 |
| input_tokens | BIGINT | Y | NULL | — | 제공자가 반환한 입력 토큰 수 |
| output_tokens | BIGINT | Y | NULL | — | 제공자가 반환한 출력 토큰 수 |
| version | BIGINT | N | 0 | — | 원자적 작업 상태 전환 |
| created_at | DATETIME(6) | N | 없음 | — | 요청 접수 시각 |
| updated_at | DATETIME(6) | N | 없음 | — | 상태 변경 시각 |
- UNIQUE: `(idempotency_key)`.
- 조회 인덱스: `(status, created_at, ai_job_id)`; `(product_id, purpose, created_at, ai_job_id)`.
- 행 내부 CHECK: `snapshot_schema_version >= 1`; `input_tokens IS NULL OR input_tokens >= 0`; `output_tokens IS NULL OR output_tokens >= 0`; `(status IN ('PENDING','RUNNING') AND finished_at IS NULL) OR (status IN ('SUCCEEDED','FAILED','CANCELLED') AND finished_at IS NOT NULL)`; `status <> 'CANCELLED' OR cancel_requested_at IS NOT NULL`.
- 서비스 불변조건(DB CHECK 아님): 문답 목적은 `product_id IS NULL`, 상품 글·진단·펀딩·SNS 목적은 `product_id IS NOT NULL`. 문답 후보 작업의 대상 항목은 `input_snapshot.target.choiceItemId`와 `choice_item.pending_ai_job_id`로 식별한다. W1 상품 소개글 작업(`PRODUCT_DESCRIPTION`)은 `product_id`=문서 상품이고 대상 문서는 `input_snapshot.target.contentDocumentId`(스냅샷 `target.productId`가 `product_id`와 같아야 함)이며, 진행 중 작업 포인터 컬럼은 없고 성공 결과는 `content_revision.ai_job_id`(UNIQUE) 한 행이다. W2 검토 작업(`CONTENT_REVIEW`, 실행·저장은 W2-3-5, EP-RV-01 접수는 W2-3-6에서 작업 브랜치에 구현)도 `product_id`=문서 상품, 대상은 `input_snapshot.target.contentDocumentId`·`contentRevisionId`, 진행 중 포인터 없음, 성공 결과는 `content_review.ai_job_id`(UNIQUE) 한 행과 제안 0~3행이다(API B14.5·B14.6).
- 접수 한도(API 4.2): 미완료(PENDING·RUNNING) 수와 60초 접수 수는 `(status, created_at, ai_job_id)` 인덱스로 센다. 동시 접수가 한도를 넘지 않도록 모든 접수는 `ai_job_acceptance_gate` 행(V12, AUTH-1-1 전에는 `creator_profile` ID 1 행)을 `FOR UPDATE`로 잠근 뒤(공통 게이트, 행 값은 바꾸지 않음) 키 조회(프로필 범위)·건수 확인(전체 계정 합산)·INSERT를 한다. 별도 카운터 테이블·컬럼은 두지 않는다(건수는 파생값).
- 실행 한도(API 4.2, W2-3-7A-R1-2): RUNNING 동시 수는 같은 DB를 쓰는 모든 워커의 합산이다. 실행 예약은 작업 행 `FOR UPDATE` → 같은 `ai_job_acceptance_gate` 게이트 `FOR UPDATE`(AUTH-1-2A, 이전에는 `creator_profile` ID 1 행) → 같은 인덱스로 RUNNING 수 확인 → PENDING → RUNNING을 한 짧은 트랜잭션에서 하고 커밋 뒤에 제공자를 호출한다. 슬롯이 없으면 행을 바꾸지 않는다. 슬롯 테이블·컬럼과 마이그레이션은 추가하지 않았다(V1~V9 그대로).

한 작업은 한 목적의 결과 묶음만 생성한다. 성공 결과와 SUCCEEDED 전환을 같은 트랜잭션에 저장한다. 취소는 결과 적용 중단이다: PENDING이면 외부 호출 없이 CANCELLED, RUNNING이면 `cancel_requested_at`만 기록하고 호출이 끝나면 결과를 버린 채 CANCELLED로 닫는다(8.7절). FK만으로는 여러 결과 테이블에 동시 저장되는 것을 막을 수 없으므로 서비스에서 purpose를 확인한다. 요청 스냅샷은 접수 후 수정하지 않는다. JSON에는 비밀키·인증 토큰을 넣지 않는다.

### 4.7. `funding_plan` — FundingPlan

소유 도메인: `funding` · 단계: **후속**(이전 Must)

FD-01. 펀딩 준비 입력값. 결제·후원·실제 캠페인 운영 시스템이 아니다.

| 컬럼 | MySQL 타입 | NULL | DB 기본값/생성 | 키 | 의미 |
| --- | --- | --- | --- | --- | --- |
| funding_plan_id | BIGINT | N | AUTO_INCREMENT | PK | 펀딩 준비안 ID |
| product_id | BIGINT | N | 없음 | FK product.product_id | 대표 상품; 준비안 하나당 상품 하나 |
| title | VARCHAR(200) | N | 없음 | — | 준비안 제목 |
| target_amount | DECIMAL(15,0) | Y | NULL | — | 원화 목표 금액; 미입력은 NULL |
| expected_shipping_date | DATE | Y | NULL | — | 계획 전체의 배송 예정일 |
| preparation_notes | TEXT | Y | 없음 | — | 펀딩 준비 메모 |
| archived_at | DATETIME(6) | Y | NULL | — | 숨김 처리 시각 |
| version | BIGINT | N | 0 | — | 낙관적 잠금 버전 |
| created_at | DATETIME(6) | N | 없음 | — | UTC 생성 시각 |
| updated_at | DATETIME(6) | N | 없음 | — | UTC 수정 시각 |
- 조회 인덱스: `(product_id, archived_at, created_at, funding_plan_id)`.
- 행 내부 CHECK: `target_amount IS NULL OR target_amount > 0`.

상품 하나에 여러 준비안을 허용한다. 미완성 상태도 저장하므로 목표 금액·배송일은 NULL을 허용한다. 배송일 입력 당시의 과거 날짜 여부는 서버에서 검사하고 과거 기록 자체는 삭제하지 않는다.

### 4.8. `funding_reward` — FundingReward

소유 도메인: `funding` · 단계: **후속**(이전 Must)

FD-01. 준비안별 리워드 구성과 가격.

| 컬럼 | MySQL 타입 | NULL | DB 기본값/생성 | 키 | 의미 |
| --- | --- | --- | --- | --- | --- |
| funding_reward_id | BIGINT | N | AUTO_INCREMENT | PK | 리워드 ID |
| funding_plan_id | BIGINT | N | 없음 | FK funding_plan.funding_plan_id | 펀딩 준비안 |
| name | VARCHAR(200) | N | 없음 | — | 리워드명 |
| composition | TEXT | Y | 없음 | — | 구성품·수량 설명; 준비 중 누락 허용 |
| price | DECIMAL(12,0) | Y | NULL | — | 원화 리워드 가격; 미입력은 NULL |
| quantity_limit | INT | Y | NULL | — | 선택적 한정 수량; NULL=한정 여부 미설정 |
| sort_order | INT | N | 없음 | — | 준비안 내 표시 순서 |
| version | BIGINT | N | 0 | — | 낙관적 잠금 버전 |
| created_at | DATETIME(6) | N | 없음 | — | UTC 생성 시각 |
| updated_at | DATETIME(6) | N | 없음 | — | UTC 수정 시각 |
- UNIQUE: `(funding_plan_id, sort_order)`.
- 행 내부 CHECK: `price IS NULL OR price > 0`; `quantity_limit IS NULL OR quantity_limit > 0`; `sort_order >= 0`.

상품 가격과 리워드 가격은 서로 다른 값이다. 세트 구성 가격을 상품 가격으로 덮어쓰지 않는다. 복수 상품을 정규화한 리워드 구성품 기능은 현재 범위에 없고 구성 텍스트로 표현한다.

### 4.9. `content_document` — ContentDocument

소유 도메인: `writing` · 단계: **DEPTH 1차(개정)** · API: D-RS-01, D-CH-05, D-CP-02(B부 EP-WR-*도 사용)

글 문서 식별자와 현재/확정 버전 포인터. 상품에 속한 글(상품 소개글·펀딩글, 후속)과 상품과 무관한 **문답 결과 문서**(첫 브랜드 문서·브랜드 문서·디자인 자산·단계 정리 5종)를 함께 담는다.

| 컬럼 | MySQL 타입 | NULL | DB 기본값/생성 | 키 | 의미 |
| --- | --- | --- | --- | --- | --- |
| content_document_id | BIGINT | N | AUTO_INCREMENT | PK | 글 문서 ID |
| creator_profile_id | BIGINT | N | 없음 | FK creator_profile.creator_profile_id | 소유 공방(서버가 1로 결정). 상품 글도 상품의 공방과 같은 값 |
| product_id | BIGINT | Y | NULL | FK product.product_id | 설명 대상 상품. 문답 결과 문서는 NULL |
| document_type | VARCHAR(30) | N | 없음 | — | **목록 분류**(문서를 식별하지 않음). 7장 코드: PRODUCT_DESCRIPTION, FUNDING_STORY(상품 글), BRAND_DOCUMENT, DESIGN_ASSET, STAGE_SUMMARY(문답 결과) |
| result_source | VARCHAR(40) | Y | NULL | UQ(복합) | **문답 결과 출처**(문서 식별, ASCII bin). 7장 코드 8종. 상품 글은 NULL |
| funding_plan_id | BIGINT | Y | NULL | FK funding_plan.funding_plan_id | 후속: 펀딩글만 연결하는 준비안. FK는 funding_plan 생성 단계에서 추가 |
| work_project_id | BIGINT | Y | NULL | FK work_project.work_project_id; UQ | **W1(V8)**: 상품 소개글이 속한 제작 작업. 작업당 1문서. 문답 결과 문서와 작업 없는 글은 NULL |
| current_revision_id | BIGINT | Y | NULL | FK content_revision.content_revision_id | 현재 편집 기준 버전; 복합 FK 적용 |
| confirmed_revision_id | BIGINT | Y | NULL | FK content_revision.content_revision_id | 사용자가 마지막으로 확정한 버전; 복합 FK 적용 |
| archived_at | DATETIME(6) | Y | NULL | — | 숨김 처리 시각. 문답 결과 문서는 숨기지 않음 |
| version | BIGINT | N | 0 | — | 문서 수정·확정 시 낙관적 잠금 |
| created_at | DATETIME(6) | N | 없음 | — | UTC 생성 시각 |
| updated_at | DATETIME(6) | N | 없음 | — | UTC 수정 시각 |
- UNIQUE: `(creator_profile_id, result_source)`(상품 글의 NULL은 여러 개 허용). 문답 결과 문서를 공방·출처마다 하나로 제한한다. W1(V8): `(work_project_id)`(NULL 여러 개 허용, FK 인덱스 겸용).
- 조회 인덱스: `(product_id, document_type, archived_at, updated_at, content_document_id)`. 문답 결과 조회는 위 UNIQUE 인덱스를 쓴다.
- 행 내부 CHECK: `document_type IN (...)`; `result_source IS NULL OR result_source IN (...)`(7장); 출처와 분류의 고정 대응 `(result_source IS NULL AND document_type IN ('PRODUCT_DESCRIPTION','FUNDING_STORY')) OR (result_source IS NOT NULL AND result_source IN ('BRAND_FIRST_DOCUMENT','BRAND_DOCUMENT') AND document_type = 'BRAND_DOCUMENT') OR (result_source IS NOT NULL AND result_source = 'DESIGN_SYSTEM' AND document_type = 'DESIGN_ASSET') OR (result_source IS NOT NULL AND result_source IN ('CHECKPOINT_ABOUT','CHECKPOINT_START','CHECKPOINT_BRAND','CHECKPOINT_PRODUCTS','CHECKPOINT_DESIGN') AND document_type = 'STAGE_SUMMARY')`. 두 컬럼 모두 FK가 아니다. 출처 조건마다 `result_source IS NOT NULL`을 둔다: MySQL은 결과가 NULL인 CHECK를 통과시키므로 이 조건이 없으면 출처 NULL·분류 BRAND_DOCUMENT 같은 행이 들어간다(V7 `ck_content_document_source_type`).
- 서비스 불변조건(DB CHECK 아님): `(document_type = 'PRODUCT_DESCRIPTION' AND product_id IS NOT NULL AND funding_plan_id IS NULL) OR (document_type = 'FUNDING_STORY' AND product_id IS NOT NULL AND funding_plan_id IS NOT NULL) OR (result_source IS NOT NULL AND product_id IS NULL AND funding_plan_id IS NULL)`; 상품 글의 `creator_profile_id`는 상품의 값과 같다. W1: `work_project_id IS NOT NULL` ⇒ `document_type = 'PRODUCT_DESCRIPTION' AND result_source IS NULL AND product_id IS NOT NULL AND funding_plan_id IS NULL`이고 `product_id`는 만들 때의 작업 상품이다; `result_source IS NOT NULL` ⇒ `work_project_id IS NULL`. FK 컬럼을 포함하는 조건이라 이전 판처럼 서비스에서 검사한다.

문서 식별은 `(creator_profile_id, result_source)`이고 `document_type`은 목록 필터용 분류다. 첫 브랜드 문서와 브랜드 문서는 같은 분류(BRAND_DOCUMENT)지만 다른 문서이며, 다섯 단계 정리도 각각 다른 문서다. 문답 결과 문서는 출처의 첫 기록 때 문서 INSERT(포인터 NULL) → `COMPOSED` revision INSERT → current·confirmed 포인터를 같은 revision으로 갱신하는 순서로 한 트랜잭션에서 만든다. 따라서 문답 결과 문서는 커밋된 상태에서 EMPTY가 아니며, 이후 기록마다 두 포인터를 새 revision으로 함께 옮겨 confirmed 포인터가 항상 그 출처의 직전 확정본이다(8.9절). 상품 글(후속)은 이전 판 규칙(빈 문서 허용, 상품당 여러 개, 복합 FK)을 따르되 `creator_profile_id`를 채우고 `result_source`는 NULL이다(API B1절).

W1 상품 소개글(API B13장, 서버 W1-1~3 구현): 제작 작업 경로(EP-WR-12)에서 포인터 NULL·version 0의 빈 문서로 만들고 `product_id`(작업 상품)·`work_project_id`는 이후 바꾸지 않는다. 같은 상품에 작업이 여럿이면 문서도 작업마다 따로다. current·confirmed 포인터가 바뀔 때만 version이 오른다. 작업의 상품이 나중에 바뀌면 문서 쓰기는 거절되고 읽기는 허용된다(API B13.3절). V8은 기존 테이블에 nullable 컬럼·UNIQUE·FK를 더하는 ALTER뿐이며 기존 행(문답 결과 문서)은 NULL로 남아 값·버전이 바뀌지 않는다. 이미 적용된 V7은 고치지 않는다. 대안 비교(상품 경로만, `work_project.content_document_id`, 스냅샷 JSON)는 API B13.3절이다.

구현 상태(2026-11-26, `feat/api-writing-document`, W1-1 첫 단위): `db/migration/V8__add_work_project_to_content_document.sql`(ALTER 한 문장: nullable 컬럼, `uq_content_document_work_project`, `fk_content_document_work_project` RESTRICT/RESTRICT, CHECK 없음)과 `writing/entity/ContentDocument`의 `work_project_id` 매핑·`forProductDescription` 팩터리(작업·상품 ID 존재, 작업의 상품과 같은 상품, 같은 프로필 확인; `forResult`·`recordComposed`는 그대로)를 작성했다. 로컬 격리 DB `ax_coaching_isolated_test`(MySQL 8.0.44)에서 V7 결과 문서·버전·작업·상품 행이 있는 상태로 V8을 적용해 기존 행이 그대로이고 `work_project_id`가 NULL임을 확인했고, `integrationTest`로 V8 형태·V7 제약 보존·`validate`·UNIQUE(ERD-50)·FK 거절·작업 삭제 거절(ERD-52)·문답 결과 기록과 결과 조회 회귀(ERD-51)를 검증했다. 개발 DB `ax_coaching`에는 적용하지 않았다. W1-1 Service(같은 브랜치, `writing/service/ProductDescriptionService`)까지 격리 DB에서 검증했다: EP-WR-12 동시 요청은 `uq_content_document_work_project`(1062)에서 기다린 뒤 롤백하고 새 트랜잭션에서 커밋된 문서를 읽어 문서 1행(10회 경쟁 반복), 앞 요청 롤백 시 뒤 요청이 만든다. 문답 결과 기록의 출처 첫 기록을 붙잡으면 상품 소개글 INSERT가 `(creator_profile_id, result_source)` 간격 잠금에서 그 커밋을 기다렸고, 양쪽 순서로 붙잡기(출처 5개)·동시 경쟁(10회)에서 교착이 관찰되지 않았다(관찰이며 보장 아님, API B13.8절). 잠금 특성: W1 조건에 맞지 않는 문서 ID의 `FOR UPDATE`도 그 행을 잠그고 없는 큰 ID는 간격을 잠가 INSERT를 막는다(쓰기는 일반 조회로 확인 뒤 잠근다, API B13.8절). 문서를 만들어도 `work_project` 행·version은 그대로다. W1-1-6(같은 날): 실제 확정 API D-CH-05·D-CP-02와 EP-WR-12를 HTTP로 함께 실행한 여러 순서·동시 시작(각 10회)에서 교착·시간 초과가 관찰되지 않았고 결과 문서와 상품 소개글이 분리됐다. 격리 스키마의 V1~V8 이력·체크섬은 Flyway validate로 확인했으나 빈 스키마에서의 V1~V8 전체 적용은 격리 프로필이 clean·스키마 생성을 금지해 실행하지 않았다.

### 4.10. `content_revision` — ContentRevision

소유 도메인: `writing` · 단계: **DEPTH 1차(개정)** · API: D-RS-01, D-CH-05, D-CP-02(B부 EP-WR-*도 사용)

생성·직접 수정·제안 반영·서버 조합 결과를 누적하는 불변 본문 버전. 문답 결과 문서에서는 한 행이 ‘확정 결과물 한 버전’이다.

| 컬럼 | MySQL 타입 | NULL | DB 기본값/생성 | 키 | 의미 |
| --- | --- | --- | --- | --- | --- |
| content_revision_id | BIGINT | N | AUTO_INCREMENT | PK | 버전 ID(API `resultId`) |
| content_document_id | BIGINT | N | 없음 | FK content_document.content_document_id | 소속 문서 |
| revision_no | INT | N | 없음 | — | 문서 내 1부터 시작하는 순번. 문답 결과 문서에서는 화면의 vN |
| title | VARCHAR(300) | N | 없음 | — | 이 버전의 제목(기록 당시 공방명 포함) |
| body | MEDIUMTEXT | N | 없음 | — | 줄바꿈을 보존한 본문 |
| source_type | VARCHAR(30) | N | 없음 | — | AI_GENERATED / MANUAL_EDIT / REVIEW_APPLIED / COMPOSED |
| composition_version | VARCHAR(30) | Y | NULL | — | COMPOSED일 때 서버 조합 템플릿 버전(`result-v1` 등) |
| ai_job_id | BIGINT | Y | NULL | FK ai_job.ai_job_id; UQ | AI_GENERATED일 때 생성 작업 |
| confirmed_at | DATETIME(6) | Y | NULL | — | 이 버전을 사용자가 확정한 시각; 최초 확정 후 불변 |
| created_at | DATETIME(6) | N | 없음 | — | 저장 시각; 본문은 이후 변경 금지 |
- UNIQUE: `(content_document_id, revision_no)`; `(content_document_id, content_revision_id)`; `(ai_job_id)`.
- 조회 인덱스: `(content_document_id, confirmed_at, content_revision_id)`.
- 행 내부 CHECK: `revision_no >= 1`; `source_type IN (...)`; `(source_type = 'COMPOSED' AND composition_version IS NOT NULL AND confirmed_at IS NOT NULL) OR (source_type <> 'COMPOSED' AND composition_version IS NULL)`.
- 서비스 불변조건(DB CHECK 아님): `(source_type = 'AI_GENERATED' AND ai_job_id IS NOT NULL) OR (source_type IN ('MANUAL_EDIT','REVIEW_APPLIED','COMPOSED') AND ai_job_id IS NULL)`; COMPOSED는 문답 결과 문서에만, 그 밖의 유형은 상품 글에만 쓴다.

구현 상태(2026-11-27, `feat/api-writing-revision`, W1-2 Entity 단위): 새 마이그레이션 없이 V7 컬럼·CHECK·UNIQUE와 V8을 그대로 쓴다. `confirmed_at`만 갱신 가능 매핑으로 바꿨고(상품 글 버전의 최초 확정 1회, `ContentRevision.confirmOnce`), 그 밖의 열은 계속 `updatable=false`다. 직접 수정 버전은 `ContentRevision.manualEdit`, 포인터는 `ContentDocument.moveCurrent`(current만)·`confirmCurrent`(confirmed만, 현재 버전에 한함)로 움직인다. 격리 DB `ax_coaching_isolated_test`에서 검증했다. Repository(W1-2-2): 문서별 버전 목록 `findPageByDocumentId`·확정 이력 목록 `findConfirmedPageByDocumentId`(`confirmed_at IS NOT NULL`)를 더했고 기존 인덱스로 충분하다(목록은 `uq_content_revision_document_no` 역방향 스캔으로 `revision_no DESC, content_revision_id DESC`를 filesort 없이 읽고, 확정 이력 count는 `ix_content_revision_document_confirmed`를 쓴다; 격리 DB EXPLAIN, 소규모 데이터). 새 인덱스·마이그레이션 없음. Service(W1-2-4, 2026-11-26): `ProductDescriptionService`의 직접 수정 저장·확정이 이 불변조건을 쓴다. 번호는 문서 행 `FOR UPDATE` 뒤 `MAX(revision_no)+1`이며(잠금 앞에는 `work_project` `FOR SHARE`만 두고 일반 SELECT를 두지 않아 REPEATABLE READ 스냅샷이 잠금 뒤에 시작), 버전 INSERT·포인터 UPDATE·`confirmed_at` UPDATE는 한 트랜잭션이라 실패 시 함께 롤백된다(격리 DB 검증, API B13.8·B13.10). 스키마 변경 없음. Controller(EP-WR-06·07·08·10)와 실제 Tomcat 최종 통합 검증(동시 저장·확정, D-WK-04·문답 확정과의 경합, 1205 → 503 뒤 무변경)은 API.md B13.10절이며 스키마·제약은 그대로다. W2: `REVIEW_APPLIED` 버전 팩터리 `ContentRevision.reviewApplied`(`ai_job_id` NULL)와 포인터의 `REVIEW_APPLIED` 허용은 W2-1(PR #34, develop 병합), W1 조회·저장·확정 응답의 `REVIEW_APPLIED` 호환(`aiJobId`·`sourceChanged` null, EP-WR-09는 `AI_GENERATED`만)은 W2-2에서 구현됐고 PR #35(`b52577e`)로 develop에 병합됐다. 프론트 W2-5A는 같은 출처 계약을 검증하고 4·5·7단계와 버전 기록·읽기 전용 상세에 표시한다(작업 브랜치 완료, develop 병합 전). 실제 업무 API로 이 유형의 행을 만드는 반영(EP-RV-05)은 W2-4로 아직 없다. 스키마 변경 없음(API B14.9·B14.15).

본문·제목·출처는 UPDATE하지 않고 새 버전을 INSERT한다. MAX(revision_no)+1 계산은 문서 잠금 안에서 수행한다. 문답 결과의 **같은 내용 반복 확정**은 직전 확정 revision(문서의 confirmed 포인터)의 body와 새 body가 같으면 INSERT하지 않고 기존 revision을 쓴다(제목만 달라도 같음). 다른 body면 새 버전을 추가하며 과거 확정본은 그대로다. 비교 대상이 직전 하나뿐이므로 A → B → A는 세 버전이다. W1 상품 소개글(API B13장)은 `AI_GENERATED`·`MANUAL_EDIT`만 만들고, 확정 때 그 행의 `confirmed_at`을 처음 한 번만 채운다(스키마·CHECK 변경 없음: `ck_content_revision_composed`는 COMPOSED가 아닌 행의 `confirmed_at`을 제한하지 않는다). 펀딩글 등 W1 밖의 상품 글 규칙은 후속이다. W2(API B14장; W2-1은 `ContentRevision.reviewApplied` 팩터리와 포인터 허용만 구현, 반영 API 미구현)는 같은 W1 문서에 `REVIEW_APPLIED` 버전을 더한다: 사용자가 고른 검토 제안을 원문 버전 본문에 치환한 새 행(`ai_job_id`·`composition_version`·`confirmed_at` NULL, 제목은 원문 버전 그대로, `revision_no`=문서 잠금 아래 `MAX+1`)이며 current만 옮기고 confirmed 포인터·과거 `confirmed_at`은 그대로다. 스키마·CHECK 변경은 없다(`ck_content_revision_source_type`이 이미 허용, 서비스 불변조건 ‘REVIEW_APPLIED는 `ai_job_id` NULL’도 이미 있음). 코드는 확장이 필요하다: 팩터리 추가, `ContentDocument.moveCurrent`·`confirmCurrent`의 허용 유형, W1 응답·`sourceChanged`(null)에서의 처리(API B14.9).

W1 Entity 현황(W1-2·W1-3 구현): 팩터리는 문답 결과용 `composed`, 직접 수정 `manualEdit`(W1-2), AI 초안 `aiGenerated`(W1-3, `ai_job_id` 필수·`composition_version`·`confirmed_at` NULL, 제목·본문은 생성된 그대로)다. `confirmed_at`만 갱신 가능 매핑이며 `confirmOnce`가 최초 확정 때 한 번만 채우고(이미 있으면 그대로, COMPOSED 거절) 나머지 열은 `updatable=false`다. AI 초안은 결과 적용 트랜잭션(`ai_job` 잠금 → 문서 `FOR UPDATE` → 첫 일반 읽기)에서 문서 잠금 아래 `MAX(revision_no)+1`로 **항상** INSERT되고 `ai_job_id` UNIQUE가 작업당 1행을 막는다. current로 옮기는 것은 접수 때와 문서 version·current·입력 해시·작업 상품이 모두 같을 때뿐이며, 그 밖은 이력에만 남아 사용자가 EP-WR-09로 고른다(늦은·오래된 초안을 버리지 않음, 과거 행은 UPDATE하지 않음). 결과 링크(API B13.6)는 `ai_job_id`로 찾은 이 행이다. 실패·취소·복구 종료는 행을 만들지 않는다. `sourceChanged`는 조회 때 스냅샷 해시와 현재 입력 해시를 비교한 파생값이며 컬럼이 아니다.

### 4.11. `diagnosis_report` — DiagnosisReport

소유 도메인: `coaching` · 단계: **후속**(이전 Must)

AC-01. 상품과 공방 정보의 저장 시점별 진단 결과.

| 컬럼 | MySQL 타입 | NULL | DB 기본값/생성 | 키 | 의미 |
| --- | --- | --- | --- | --- | --- |
| diagnosis_report_id | BIGINT | N | AUTO_INCREMENT | PK | 진단 ID |
| product_id | BIGINT | N | 없음 | FK product.product_id | 진단 대상 상품 |
| ai_job_id | BIGINT | N | 없음 | FK ai_job.ai_job_id; UQ | DIAGNOSIS 작업 |
| summary | TEXT | N | 없음 | — | 현재 상태·우선 보완 영역 요약 |
| created_at | DATETIME(6) | N | 없음 | — | 진단 완료 시각 |
- UNIQUE: `(ai_job_id)`.
- 조회 인덱스: `(product_id, created_at, diagnosis_report_id)`.

브랜드·프로필·상품·근거의 실제 입력과 version은 ai_job.input_snapshot에 저장한다. 내용 수정 후 과거 진단을 현재 진단처럼 표시하지 않는다. 새 진단은 새 report로 남긴다.

### 4.12. `diagnosis_item` — DiagnosisItem

소유 도메인: `coaching` · 단계: **후속**(이전 Must)

AC-01. 어떤 필드가 부족한지와 보완 방법을 항목별 저장.

| 컬럼 | MySQL 타입 | NULL | DB 기본값/생성 | 키 | 의미 |
| --- | --- | --- | --- | --- | --- |
| diagnosis_item_id | BIGINT | N | AUTO_INCREMENT | PK | 진단 항목 ID |
| diagnosis_report_id | BIGINT | N | 없음 | FK diagnosis_report.diagnosis_report_id | 진단 결과 |
| target_section | VARCHAR(30) | N | 없음 | — | PROFILE / BRAND / PRODUCT / EVIDENCE |
| field_key | VARCHAR(100) | N | 없음 | — | 서버가 허용한 대상 필드 키 |
| priority | VARCHAR(10) | N | 없음 | — | HIGH / MEDIUM / LOW |
| issue | TEXT | N | 없음 | — | 부족하거나 확인할 내용 |
| recommendation | TEXT | N | 없음 | — | 사용자가 보완할 방법 |
| sort_order | INT | N | 없음 | — | 표시 순서 |
| created_at | DATETIME(6) | N | 없음 | — | 생성 시각 |
- UNIQUE: `(diagnosis_report_id, sort_order)`.
- 행 내부 CHECK: `sort_order >= 0`.

문제가 없으면 항목 0개도 정상이다. AI가 반환한 임의 DB 컬럼을 그대로 업데이트하지 않는다. 수정은 원본 프로필·브랜드·상품 화면에서 사용자 행동으로 수행한다.

### 4.13. `content_review` — ContentReview

소유 도메인: `coaching` · 단계: **B부 W2(V9는 W2-1로 develop 병합; 조회 EP-RV-02·03은 W2-2로 develop 병합(PR #35, `b52577e`), 접수 EP-RV-01은 W2-3으로 develop 병합(PR #37, `aa5ec3d`), 반영 EP-RV-05는 W2-4 작업 브랜치 구현·develop 병합 전)**(이전 Must) · API: EP-RV-01~03·05(API B14장)

AC-02. 특정 글 버전에 대한 검토. 현재 글을 나중에 바꿔도 검토 원문이 유지된다.

| 컬럼 | MySQL 타입 | NULL | DB 기본값/생성 | 키 | 의미 |
| --- | --- | --- | --- | --- | --- |
| content_review_id | BIGINT | N | AUTO_INCREMENT | PK | 검토 ID |
| content_revision_id | BIGINT | N | 없음 | FK content_revision.content_revision_id | 검토한 정확한 원문 버전 |
| ai_job_id | BIGINT | N | 없음 | FK ai_job.ai_job_id; UQ | CONTENT_REVIEW 작업 |
| summary | TEXT | N | 없음 | — | 검토 요약 |
| missing_information | TEXT | Y | 없음 | — | 추가로 필요한 자료 |
| facts_to_verify | TEXT | Y | 없음 | — | 사용자가 사실 확인해야 할 주장 |
| created_at | DATETIME(6) | N | 없음 | — | 검토 완료 시각 |
- UNIQUE: `(ai_job_id)`.
- 조회 인덱스: `(content_revision_id, created_at, content_review_id)`.

검토 시작 시 저장된 현재 버전을 고정한다. 미저장 편집 내용은 먼저 WR-02로 저장한 뒤 검토한다. 한 버전을 여러 번 검토할 수 있다. 원문과 상품·브랜드 입력이 바뀌었는지는 FK와 요청 스냅샷으로 구분한다.

**W2 계약(API B14장, V9)**:
- 컬럼은 위 표 그대로다(새 컬럼 없음). 제약 이름(제안): PK, `uq_content_review_ai_job`(`ai_job_id`, FK 인덱스 겸용), `ix_content_review_revision_created`(`content_revision_id, created_at, content_review_id`, FK 인덱스 겸용), `fk_content_review_revision`(→ `content_revision`, RESTRICT/RESTRICT), `fk_content_review_ai_job`(→ `ai_job`, RESTRICT/RESTRICT). 행 내부 CHECK는 없다(필수 값은 NOT NULL, 텍스트 길이·trim은 서버). 엔진·문자셋은 2.1절(InnoDB, utf8mb4_0900_ai_ci).
- 서비스 불변조건(DB CHECK 아님): 원문 버전은 W1 문서(`result_source IS NULL AND work_project_id IS NOT NULL`)의 `MANUAL_EDIT`·`AI_GENERATED`·`REVIEW_APPLIED` 버전이다. `ai_job.purpose = 'CONTENT_REVIEW'`이고 `ai_job.product_id`는 원문 문서의 `product_id`, 작업 스냅샷의 `target.contentRevisionId`는 이 행의 `content_revision_id`다. `summary`는 trim 후 1~5,000자, 두 nullable 텍스트는 null 또는 같은 상한이며 공백만은 null(API B14.5.1, UTF-8 60,000바이트 이하). 한 필드라도 어기면 결과 전체를 저장하지 않는다(RU-02 결정). 늦게 저장된 검토 행은 문서의 current·confirmed 포인터와 버전의 `confirmed_at`을 바꾸지 않는다(RU-06 결정, API B14.13).
- 행은 결과 적용 트랜잭션(`ai_job` 잠금 뒤)에서 SUCCEEDED와 함께 INSERT되고 이후 UPDATE·DELETE하지 않는다(version·`updated_at` 없음). 실패·취소·복구 작업에는 행이 없다. 원문이 바뀐 뒤 도착한 검토도 저장하며, 문서 포인터·버전을 바꾸지 않는다(API B14.6).
- `content_document_id`는 두지 않는다: 문서는 원문 버전의 FK로 정해지고(버전은 문서를 바꾸지 않음), 문서별 이력(EP-RV-02)은 `content_revision`의 `(content_document_id, …)` UNIQUE 왼쪽 접두부로 그 문서의 버전을 찾은 뒤 이 인덱스로 검토를 읽는다. 문서당 검토 수가 작아 정렬(`created_at DESC, content_review_id DESC`)의 filesort를 허용하며 W2-2에서 격리 DB EXPLAIN으로 확인한다. 정렬 비용이 문제가 되면 `content_document_id`와 `(content_document_id, content_revision_id)` 복합 FK(6.2절 방식)를 후속 마이그레이션으로 검토한다(지금은 추가하지 않음, 기존 설계 우선).
- 삭제: 검토는 물리 삭제하지 않는다(6.3절 ‘글 버전·검토’). 문서 숨김 기능이 생겨도 검토 이력은 남는다.

구현 상태(2026-11-30, `feat/api-content-review-foundation`, W2-1, develop 병합 전): `db/migration/V9__create_content_reviews.sql`로 위 컬럼·PK·`uq_content_review_ai_job`·조회 인덱스·FK 2개(RESTRICT/RESTRICT)를 만들었다. `coaching/entity/ContentReview`(INSERT 뒤 변경 없음), `coaching/repository/ContentReviewRepository`(단건·`ai_job_id` 조회, 문서 범위 이력 `findPageByDocumentId`). 검토를 만드는 접수·작업 실행·조회 API(EP-RV-01~03)는 아직 없다. 검증은 API B14.15절(V8 → V9 업그레이드, 빈 스키마 V1~V9 신규 설치, `validate`, ERD-55·56·61). (위 문장은 W2-1 작성 시점 기록이다. W2-1은 PR #34로 develop 병합 `90eaf14`.)

구현 상태(2026-12-01, W2-2, PR #35로 develop 병합 `b52577e`, 스키마 변경 없음): 조회만 구현했다. `coaching/service/ContentReviewQueryService`가 한 읽기 전용 트랜잭션(REPEATABLE READ 한 스냅샷)에서 문서 범위 이력(`findPageByDocumentId`, `created_at DESC, content_review_id DESC`, 같은 조건 count)과 원문 버전·검토 작업·제안 수를 페이지 단위로 일괄 조회하고(size 100 한 페이지도 검토 수에 비례하는 SQL 없음), 작업 스냅샷(`ContentReviewSnapshot`, 해시 재계산)·원문 사본과 저장 원문 버전을 대조해 어긋나면 500으로 거절한다. `contentDocumentId`·`sourceRevisionNo`·`suggestionCount`·`simulated`·`isCurrentRevision`·`sourceChanged`는 요청마다 계산하는 파생값이며 컬럼을 더하지 않았다. writing 자료는 writing의 좁은 읽기 계약(`ProductDescriptionReviewSupport`)으로만 읽는다(coaching → writing). HTTP는 EP-RV-02·03(API B14.15절). 작업 브랜치에서는 W2-3-2가 결과를 공통 검증하고 W2-3-3의 `content-review-template-v1` Mock이 그 검증을 호출한다(API B14.15). `simulated`는 기존 작업의 provider에서 파생하고 Mock의 토큰 사용량은 미보고(null)다. 검토 작업 접수(EP-RV-01)와 이 테이블에 결과 행을 쓰는 실행 경로는 후속 W2-3 범위다.

구현 상태(2026-12-02, W2-3-4, `feat/api-content-review-generation`). BAZE 검토 제공자는 접수에서 고정할 제공자·모델·프롬프트 버전(`content-review-baze-v1`)을 제공한다. 실행에서는 기록된 제공자·버전과 모델을 사용하며 구조화 출력이 꺼져 있으면 `PROVIDER_UNAVAILABLE`이다. 공통 `BazeChatClient`에 저장 원문·출처의 자료 블록과 엄격 스키마를 보내고, 검증 완료 결과와 보고된 토큰 사용량을 돌려준다. `simulated`는 기존 provider 기반 파생값이다. 루프백 모의 게이트웨이로 검증했고 실제 외부 호출은 0회다(API B14.15).

구현 상태(2026-12-02, W2-3-5, `feat/api-content-review-generation`). `ContentReviewJobs`는 저장 스냅샷으로 제공자를 실행한 뒤 공통 실행기의 `ai_job` X 잠금 아래 W1 문서와 원문을 일반 조회한다. 검토와 제안 0~3행을 INSERT하고 `SUCCEEDED`·보고 토큰과 함께 커밋한다. 기존 `ai_job_id` UNIQUE와 FK를 사용한다. 지연 결과는 원문에 남겨 두며 현재·확정 포인터와 기존 버전, 작업 상태·version은 유지된다. 실패·취소·복구는 검토 행을 생성하지 않는다. 격리 MySQL 8.0.44에서 검토·첫 제안 INSERT 직후 및 성공 상태 flush 이후 커밋 직전 롤백을 확인했다(ERD-58, API B14.15). 실제 외부 AI 호출은 0회다. W2-3-6은 EP-RV-01에서 공통 게이트를 거쳐 PENDING 작업을 INSERT한다. Mock과 127.0.0.1 루프백 BAZE의 접수·저장 검증은 API B14.15절에 기록한다.

### 4.14. `content_review_suggestion` — ContentReviewSuggestion

소유 도메인: `coaching` · 단계: **B부 W2(V9는 W2-1로 develop 병합; 상세 조회 EP-RV-03은 W2-2로 develop 병합(PR #35, `b52577e`), 보류·반영 EP-RV-04·05는 W2-4 작업 브랜치 구현·develop 병합 전)**(이전 Must) · API: EP-RV-03~05(API B14장)

AC-02. 최대 3개 제안과 반영/보류 결정.

| 컬럼 | MySQL 타입 | NULL | DB 기본값/생성 | 키 | 의미 |
| --- | --- | --- | --- | --- | --- |
| content_review_suggestion_id | BIGINT | N | AUTO_INCREMENT | PK | 제안 ID |
| content_review_id | BIGINT | N | 없음 | FK content_review.content_review_id | 검토 |
| sequence_no | INT | N | 없음 | — | 1~3 |
| original_text | TEXT | N | 없음 | — | 실제 원문에서 발췌한 문장 |
| reason | TEXT | N | 없음 | — | 수정 이유 |
| replacement_text | TEXT | N | 없음 | — | 대체 문장 |
| start_offset | INT | N | 없음 | — | 검토 본문의 0 기반 UTF-16 시작 위치 |
| end_offset | INT | N | 없음 | — | UTF-16 끝 위치, 끝 제외 |
| decision | VARCHAR(20) | N | ‘PENDING’ | — | PENDING / APPLIED / DEFERRED |
| applied_revision_id | BIGINT | Y | NULL | FK content_revision.content_revision_id | 반영으로 생성된 새 버전 |
| decided_at | DATETIME(6) | Y | NULL | — | 반영·보류 결정 시각 |
| version | BIGINT | N | 0 | — | 결정 동시 수정 방지 |
| created_at | DATETIME(6) | N | 없음 | — | 생성 시각 |
| updated_at | DATETIME(6) | N | 없음 | — | 결정 변경 시각 |
- UNIQUE: `(content_review_id, sequence_no)`.
- 행 내부 CHECK: `sequence_no BETWEEN 1 AND 3`; `start_offset >= 0 AND end_offset > start_offset`.
- 서비스 불변조건(DB CHECK 아님): `(decision = 'APPLIED' AND applied_revision_id IS NOT NULL AND decided_at IS NOT NULL) OR (decision = 'DEFERRED' AND applied_revision_id IS NULL AND decided_at IS NOT NULL) OR (decision = 'PENDING' AND applied_revision_id IS NULL AND decided_at IS NULL)`.

순번 범위와 UNIQUE 조합으로 DB에서도 검토당 최대 3개를 제한한다. AI 결과에 실제 원문과 일치하지 않는 발췌·위치가 있으면 저장 전 검증에서 거절한다. 반영 결과가 검토 원문과 같은 문서인지 서비스에서 검사한다. 자동 반영하지 않는다.

**W2 계약(API B14장, V9)**:
- 컬럼은 위 표 그대로다. `decision`은 `VARCHAR(20) CHARACTER SET ascii COLLATE ascii_bin`(코드값, 6.1절). 제약 이름(제안): `uq_content_review_suggestion_review_no`(`content_review_id, sequence_no`, FK 인덱스 겸용), `ix_content_review_suggestion_applied`(`applied_revision_id`, FK 인덱스), `fk_content_review_suggestion_review`(→ `content_review`), `fk_content_review_suggestion_applied_revision`(→ `content_revision`), 모두 RESTRICT/RESTRICT.
- 행 내부 CHECK(V9): `sequence_no BETWEEN 1 AND 3`; `start_offset >= 0 AND end_offset > start_offset`; `decision IN ('PENDING','APPLIED','DEFERRED')`; `version >= 0`; `(decision = 'PENDING' AND decided_at IS NULL) OR (decision IN ('APPLIED','DEFERRED') AND decided_at IS NOT NULL)`(FK 컬럼을 포함하지 않는 부분만 CHECK로 둔다). `applied_revision_id`가 들어가는 조합(`APPLIED` ⇔ `applied_revision_id IS NOT NULL`)은 2.2절 이유로 위 서비스 불변조건으로 남긴다.
- 서비스 불변조건 추가(DB CHECK 아님): `applied_revision_id`는 검토 원문과 **같은 문서**의 `REVIEW_APPLIED` 버전이다. 같은 반영에서 함께 고른 제안은 같은 `applied_revision_id`를 갖는다. `[start_offset, end_offset)`은 검토 원문 본문 안이고 그 부분 문자열 = `original_text`, 같은 검토의 제안끼리 범위가 겹치지 않으며 `sequence_no`는 `start_offset` 오름차순이다. `original_text`·`replacement_text`·`reason`은 trim 후 1~5,000자(UTF-8 60,000바이트 이하)이고 `replacement_text ≠ original_text`이며 빈 대체 문장은 없다(API B14.5·B14.5.1, RU-03 결정). 보류(`DEFERRED`) 제안도 사용자가 명시적으로 고르면 `APPLIED`가 된다(RU-04 결정).
- 추적: `REVIEW_APPLIED` 버전은 `ai_job_id`가 NULL이므로(4.10절) 그 버전을 만든 검토·원문·검토 작업은 이 테이블의 `applied_revision_id` → `content_review_id` → `content_review.content_revision_id`·`ai_job_id`로 찾는다. `content_revision`에 검토 참조 컬럼을 더하지 않는다. 같은 반영에서 고른 제안 집합 = 같은 검토에서 `applied_revision_id`가 그 버전인 제안 집합이며, 반복 반영(API B14.3 EP-RV-05 4번)은 이 집합과 요청 집합이 정확히 같을 때만 200이다.
- 상태 전이: INSERT는 항상 `PENDING`·version 0(결과 적용 트랜잭션). PENDING↔DEFERRED(EP-RV-04, version +1, `decided_at` 설정·비움), PENDING·DEFERRED → APPLIED(EP-RV-05만, version +1, `applied_revision_id`·`decided_at` 설정). APPLIED에서 나가는 전이는 없다. 원문·대체 문장·이유·위치는 UPDATE하지 않는다.
- 검토당 최대 3개: 순번 CHECK + UNIQUE가 DB에서 보장한다(ERD-13). 위치 상한(본문 길이)과 원문 일치는 서버가 결과 저장·반영 때 검사한다.
- 잠금 순서(API B14.7): 반영은 `work_project` S → `content_document` X → 제안 X(ID 오름차순) → `content_revision` INSERT → 문서·제안 UPDATE. 보류는 제안 X 하나. 결과 적용은 `ai_job` X 뒤 INSERT만. 확정본(`confirmed_revision_id`·`confirmed_at`)은 어느 경로에서도 바뀌지 않는다.

구현 상태(2026-11-30, `feat/api-content-review-foundation`, W2-1, develop 병합 전): V9로 위 컬럼·`uq_content_review_suggestion_review_no`·`ix_content_review_suggestion_applied`·FK 2개(RESTRICT/RESTRICT)·CHECK 5개를 만들었다. `coaching/entity/ContentReviewSuggestion`(`SuggestionDecision`, PENDING ↔ DEFERRED, → APPLIED, `@Version`), `coaching/repository/ContentReviewSuggestionRepository`(검토별 순번 정렬·소속 조회·제안 수 집계·같은 반영 버전 집합, `findByIdForUpdate`: PK 한 행 `PESSIMISTIC_WRITE`). 보류·반영 API(EP-RV-04·05)와 반영 트랜잭션은 아직 없다. 검증은 API B14.15절(ERD-13·57, 낙관적 잠금, 같은 제안 잠금 대기). (W2-1 작성 시점 기록, 이후 PR #34로 develop 병합 `90eaf14`.) W2-2(2026-12-01, PR #35로 develop 병합 `b52577e`, 스키마 변경 없음): EP-RV-03 상세가 검토의 제안을 `sequence_no ASC`로 읽어 응답하고(목록 크기가 제안 수라 count 없음), 이력은 검토별 제안 수를 한 번에 집계한다. 결정 변경·반영(EP-RV-04·05, W2-4)과 잠금 조회 사용처는 아직 없다.

구현 상태(2026-12-02, W2-3-5, `feat/api-content-review-generation`). 실행기 완료 트랜잭션에서 검증된 제안의 순번과 UTF-16 위치로 0~3행을 INSERT한다. 초기값은 `PENDING`·version 0이며 `applied_revision_id`와 `decided_at`은 NULL이다. 격리 MySQL에서 행·최초 결정·제안 순서와 롤백을 확인했다(API B14.15).

구현 상태(2026-12-04, W2-4, `feat/api-content-review-application`, `origin/develop` `aa5ec3d` 위 미커밋, 스키마 변경 없음·V1~V9 그대로). 보류·미결정(EP-RV-04)과 반영(EP-RV-05)이 이 테이블의 상태 전이를 구현한다. PENDING↔DEFERRED는 제안 한 행만 `FOR UPDATE`로 잠가 version +1(`decided_at` 설정·비움)이고, 반영은 작업 `FOR SHARE` → 문서 `FOR UPDATE` → 고른 제안 `FOR UPDATE`(ID 오름차순) 뒤 `content_revision`에 `REVIEW_APPLIED` 행(4.10절, `ai_job_id`·`confirmed_at` NULL, `MAX(revision_no)+1`)을 INSERT하고 문서 current를 옮기며 문서 version을 1 올리고 고른 제안을 `APPLIED`·`applied_revision_id`=새 버전·같은 `decided_at`·version +1로 한 트랜잭션에 저장한다. 확정 포인터와 과거 `confirmed_at`은 바뀌지 않고 어느 단계에서 실패해도 새 버전·포인터·문서 version·제안 결정이 모두 롤백된다. 같은 제안 집합의 동시 반영은 직렬화되어 새 버전은 정확히 1개이며 다른 집합과 겹치면 409다. 격리 MySQL(실제 Tomcat)에서 동시 반영·직접 수정·AI 초안 선택·확정·보류·작업 상품 변경 경합, 잠금 시간 초과 503, SQL 실행 뒤 장애 4개 지점의 전체 롤백, 응답 유실 뒤 반복 200을 확인했다(ERD-58·59·60·62 대응, API B14.15 ‘W2-4 구현 및 최종 검증’; 정상 경합에서 1213·1205는 관찰되지 않았으나 교착 부재의 증명은 아님).

### 4.15. `funding_check_run` — FundingCheckRun

소유 도메인: `funding` · 단계: **후속**(이전 Must)

FD-01. 기본 체크 목록과 AI 보완 의견을 합친 재점검 이력.

| 컬럼 | MySQL 타입 | NULL | DB 기본값/생성 | 키 | 의미 |
| --- | --- | --- | --- | --- | --- |
| funding_check_run_id | BIGINT | N | AUTO_INCREMENT | PK | 점검 실행 ID |
| funding_plan_id | BIGINT | N | 없음 | FK funding_plan.funding_plan_id | 대상 준비안 |
| content_revision_id | BIGINT | Y | NULL | FK content_revision.content_revision_id | 작성 후 재점검할 펀딩글 버전 |
| ai_job_id | BIGINT | N | 없음 | FK ai_job.ai_job_id; UQ | FUNDING_CHECK 작업 |
| checklist_version | VARCHAR(50) | N | 없음 | — | 팀이 관리한 기본 체크 목록 버전 |
| summary | TEXT | N | 없음 | — | 준비 상태 요약 |
| created_at | DATETIME(6) | N | 없음 | — | 점검 완료 시각 |
- UNIQUE: `(ai_job_id)`.
- 조회 인덱스: `(funding_plan_id, created_at, funding_check_run_id)`.

글 작성 전에는 content_revision_id=NULL이다. 작성 후에는 같은 준비안에 연결된 FUNDING_STORY 버전만 허용한다. 현재 입력·리워드·근거·선택한 글을 요청 스냅샷에 보관한다. 이전 실행을 덮어쓰지 않는다.

### 4.16. `funding_check_item` — FundingCheckItem

소유 도메인: `funding` · 단계: **후속**(이전 Must)

FD-01. 실행별 누락·근거 상태와 사용자의 보완 표시.

| 컬럼 | MySQL 타입 | NULL | DB 기본값/생성 | 키 | 의미 |
| --- | --- | --- | --- | --- | --- |
| funding_check_item_id | BIGINT | N | AUTO_INCREMENT | PK | 점검 항목 ID |
| funding_check_run_id | BIGINT | N | 없음 | FK funding_check_run.funding_check_run_id | 점검 실행 |
| item_code | VARCHAR(120) | N | 없음 | — | 고정 항목 코드 또는 REWARD:{id}:PRICE 등 안정적 키 |
| label | VARCHAR(200) | N | 없음 | — | 점검 당시 항목명 |
| check_result | VARCHAR(30) | N | 없음 | — | PASS / MISSING / NEEDS_VERIFICATION |
| detail | TEXT | N | 없음 | — | 결과 이유와 필요한 정보 |
| resolution_status | VARCHAR(20) | N | ‘OPEN’ | — | OPEN / MARKED_DONE; 사용자 표시 |
| resolution_note | TEXT | Y | 없음 | — | 보완 설명 |
| resolved_at | DATETIME(6) | Y | NULL | — | 사용자가 보완 완료로 표시한 시각 |
| sort_order | INT | N | 없음 | — | 표시 순서 |
| version | BIGINT | N | 0 | — | 사용자 표시 동시 수정 방지 |
| created_at | DATETIME(6) | N | 없음 | — | 생성 시각 |
| updated_at | DATETIME(6) | N | 없음 | — | 사용자 표시 수정 시각 |
- UNIQUE: `(funding_check_run_id, item_code)`; `(funding_check_run_id, sort_order)`.
- 행 내부 CHECK: `sort_order >= 0`; `(resolution_status = 'OPEN' AND resolved_at IS NULL) OR (resolution_status = 'MARKED_DONE' AND resolved_at IS NOT NULL)`.

점검 결과와 사용자 보완 표시를 분리한다. MARKED_DONE으로 바꿔도 MISSING이 PASS로 바뀌지 않는다. 재점검은 새 실행·새 항목을 만들고 현재 입력으로 다시 판정한다. 동일 준비안·item_code의 가장 최근 이전 항목에서 사용자 표시와 메모를 이어받되, 이전 항목은 변경하지 않는다. 실제 누락이 남으면 새 결과도 MISSING으로 보여준다.

### 4.17. `marketing_plan` — MarketingPlan

소유 도메인: `marketing` · 단계: **후속**(이전 Should)

MK-01. SNS 채널·목적을 선택한 주제 생성 묶음.

| 컬럼 | MySQL 타입 | NULL | DB 기본값/생성 | 키 | 의미 |
| --- | --- | --- | --- | --- | --- |
| marketing_plan_id | BIGINT | N | AUTO_INCREMENT | PK | 콘텐츠 기획 ID |
| product_id | BIGINT | N | 없음 | FK product.product_id | 주제의 대상 상품 |
| channel | VARCHAR(30) | N | 없음 | — | 7장 SNS 채널 코드 |
| objective | VARCHAR(500) | N | 없음 | — | 홍보 목적 |
| ai_job_id | BIGINT | N | 없음 | FK ai_job.ai_job_id; UQ | SNS_TOPICS 작업 |
| created_at | DATETIME(6) | N | 없음 | — | 생성 시각 |
- UNIQUE: `(ai_job_id)`.
- 조회 인덱스: `(product_id, channel, created_at, marketing_plan_id)`.

채널·목적은 해당 생성 묶음의 고정 입력이다. 다시 생성하면 새 묶음이 된다. SNS 게시 계정·OAuth 토큰은 저장하지 않는다.

### 4.18. `marketing_topic` — MarketingTopic

소유 도메인: `marketing` · 단계: **후속**(이전 Should)

MK-01. 추천 주제 목록과 사용자 선택.

| 컬럼 | MySQL 타입 | NULL | DB 기본값/생성 | 키 | 의미 |
| --- | --- | --- | --- | --- | --- |
| marketing_topic_id | BIGINT | N | AUTO_INCREMENT | PK | 주제 ID |
| marketing_plan_id | BIGINT | N | 없음 | FK marketing_plan.marketing_plan_id | 생성 묶음 |
| title | VARCHAR(300) | N | 없음 | — | 콘텐츠 주제 |
| description | TEXT | N | 없음 | — | 추천하는 내용·방향 |
| sort_order | INT | N | 없음 | — | 표시 순서 |
| selected_at | DATETIME(6) | Y | NULL | — | 사용자가 선택한 시각; NULL=미선택 |
| created_at | DATETIME(6) | N | 없음 | — | 생성 시각 |
- UNIQUE: `(marketing_plan_id, sort_order)`.
- 행 내부 CHECK: `sort_order >= 0`.

한 묶음에서 복수 주제 선택을 허용한다. 선택 취소 시 selected_at을 NULL로 돌린다. 이미 저장된 SNS 글의 출처 연결은 선택 취소해도 유지한다.

### 4.19. `sns_post` — SnsPost

소유 도메인: `marketing` · 단계: **후속**(이전 Should)

MK-02. 확정 소개글과 주제를 바탕으로 생성한 짧은 글 한 개 및 현재 편집본.

| 컬럼 | MySQL 타입 | NULL | DB 기본값/생성 | 키 | 의미 |
| --- | --- | --- | --- | --- | --- |
| sns_post_id | BIGINT | N | AUTO_INCREMENT | PK | SNS 초안 ID |
| marketing_topic_id | BIGINT | N | 없음 | FK marketing_topic.marketing_topic_id | 선택한 주제 |
| source_revision_id | BIGINT | N | 없음 | FK content_revision.content_revision_id | 생성에 사용한 확정 상품 소개글 버전 |
| ai_job_id | BIGINT | N | 없음 | FK ai_job.ai_job_id; UQ | SNS_CAPTION 작업 |
| generated_body | TEXT | N | 없음 | — | 최초 AI 생성 원문; 이후 불변 |
| body | TEXT | N | 없음 | — | 사용자가 수정·저장하는 현재 본문 |
| version | BIGINT | N | 0 | — | 편집 충돌 방지 |
| created_at | DATETIME(6) | N | 없음 | — | 생성 시각 |
| updated_at | DATETIME(6) | N | 없음 | — | 수정 시각 |
- UNIQUE: `(ai_job_id)`.
- 조회 인덱스: `(marketing_topic_id, created_at, sns_post_id)`.

원본 문서는 PRODUCT_DESCRIPTION이고 선택한 버전의 confirmed_at이 있어야 한다. 주제와 소개글의 상품이 같아야 한다. 채널은 marketing_plan에서 얻는다. 생성 시 generated_body와 body는 같고 이후 body만 수정한다. MK-02는 수정·저장까지만 요구하므로 별도 SNS 확정·게시·편집 이력 기능을 추가하지 않는다.

### 4.20. `customer_reaction` — CustomerReaction

소유 도메인: `marketing` · 단계: **후속**(이전 Could)

MK-04. 외부에 실제 게시한 글별 수동 반응 기록. 자동 수집은 하지 않는다.

| 컬럼 | MySQL 타입 | NULL | DB 기본값/생성 | 키 | 의미 |
| --- | --- | --- | --- | --- | --- |
| customer_reaction_id | BIGINT | N | AUTO_INCREMENT | PK | 반응 기록 ID |
| product_id | BIGINT | Y | NULL | FK product.product_id | 선택 연결 상품; 공방 전체 게시물은 NULL |
| sns_post_id | BIGINT | Y | NULL | FK sns_post.sns_post_id | 플랫폼에서 만든 글이면 선택 연결 |
| published_on | DATE | N | 없음 | — | 외부 채널에 게시한 날짜 |
| channel | VARCHAR(30) | N | 없음 | — | SNS 채널 코드; 관측 당시 값 |
| post_reference | VARCHAR(2048) | Y | NULL | — | 게시물 URL 또는 식별 메모 |
| inquiry_count | INT | Y | NULL | — | NULL=아직 입력 안 함, 0=확인한 문의 없음 |
| observed_at | DATETIME(6) | Y | NULL | — | 문의 수를 확인한 시각 |
| note | TEXT | Y | 없음 | — | 관측 메모 |
| version | BIGINT | N | 0 | — | 편집 충돌 방지 |
| created_at | DATETIME(6) | N | 없음 | — | 기록 생성 시각 |
| updated_at | DATETIME(6) | N | 없음 | — | 기록 수정 시각 |
- 조회 인덱스: `(channel, published_on, customer_reaction_id)`; `(product_id, published_on, customer_reaction_id)`.
- 행 내부 CHECK: `inquiry_count IS NULL OR inquiry_count >= 0`; `(inquiry_count IS NULL AND observed_at IS NULL) OR (inquiry_count IS NOT NULL AND observed_at IS NOT NULL)`.

행 하나는 게시물 한 건의 최신 관측값이다. 문의 수를 수정할 때 이전 수치와 합산하지 않는다. 날짜·채널이 같은 복수 게시물을 허용한다. sns_post_id가 있으면 product_id도 채우고 해당 SNS 글의 상품·채널과 일치시킨다. 외부에서 별도로 작성한 글도 기록할 수 있다.

### 4.21. `customer_feedback` — CustomerFeedback

소유 도메인: `marketing` · 단계: **후속**(이전 Could)

MK-04. 고객 의견 한 건과 AI가 분류한 대표 주제.

| 컬럼 | MySQL 타입 | NULL | DB 기본값/생성 | 키 | 의미 |
| --- | --- | --- | --- | --- | --- |
| customer_feedback_id | BIGINT | N | AUTO_INCREMENT | PK | 의견 ID |
| customer_reaction_id | BIGINT | N | 없음 | FK customer_reaction.customer_reaction_id | 게시물 반응 기록 |
| opinion_text | TEXT | N | 없음 | — | 고객 의견 원문; 이름·연락처 수집 불필요 |
| category | VARCHAR(30) | Y | NULL | — | AI 대표 주제; NULL=미분류 |
| classification_job_id | BIGINT | Y | NULL | FK ai_job.ai_job_id | REACTION_CLASSIFICATION 작업 |
| classified_at | DATETIME(6) | Y | NULL | — | 분류 결과 저장 시각 |
| version | BIGINT | N | 0 | — | 의견 수정과 분류 결과 경합 방지 |
| created_at | DATETIME(6) | N | 없음 | — | 생성 시각 |
| updated_at | DATETIME(6) | N | 없음 | — | 수정 시각 |
- 조회 인덱스: `(customer_reaction_id, category, customer_feedback_id)`.
- 서비스 불변조건(DB CHECK 아님): `(category IS NULL AND classification_job_id IS NULL AND classified_at IS NULL) OR (category IS NOT NULL AND classification_job_id IS NOT NULL AND classified_at IS NOT NULL)`.

한 의견은 한 대표 주제로 분류하여 비율 중복 집계를 막는다. 의견 수정 시 category·classification_job_id·classified_at을 NULL로 초기화한다. 분류 요청 스냅샷의 의견 ID·본문·version이 현재와 같을 때만 결과를 반영한다. 한 작업이 여러 의견을 분류하므로 classification_job_id에 UNIQUE를 붙이지 않는다.

### 4.22. `onboarding_progress` — OnboardingProgress

소유 도메인: `onboarding` · 단계: **DEPTH 1차(신규)** · API: D-ON-01, D-ON-02

문답 재개 힌트와 브랜드 안내 확인. 문답 쓰기 직렬화를 위한 루트 잠금 행이기도 하다.

| 컬럼 | MySQL 타입 | NULL | DB 기본값/생성 | 키 | 의미 |
| --- | --- | --- | --- | --- | --- |
| onboarding_progress_id | BIGINT | N | 없음 | PK | 고정값 1 |
| creator_profile_id | BIGINT | N | 없음 | FK creator_profile.creator_profile_id; UQ | 창작자당 한 행 |
| last_question_path | VARCHAR(300) | Y | NULL | — | 마지막 문답 주소(path+query), ASCII bin. 서버는 형식만 검사 |
| about_position | VARCHAR(100) | Y | NULL | — | 작가 소개 세부 위치 query(`?step=`) |
| start_position | VARCHAR(100) | Y | NULL | — | 처음 이야기 세부 위치 |
| brand_position | VARCHAR(100) | Y | NULL | — | 브랜드 세부 위치(안내 `intro`는 저장하지 않음) |
| design_position | VARCHAR(100) | Y | NULL | — | 디자인 세부 위치 |
| brand_intro_seen | BOOLEAN | N | FALSE | — | 브랜드 안내를 끝까지 봄. TRUE에서 FALSE로 바꾸지 않음 |
| position_updated_at | DATETIME(6) | Y | NULL | — | 위치 마지막 저장 시각 |
| created_at | DATETIME(6) | N | 없음 | — | UTC 생성 시각 |
| updated_at | DATETIME(6) | N | 없음 | — | UTC 수정 시각 |
- UNIQUE: `(creator_profile_id)`.
- 행 내부 CHECK: `onboarding_progress_id = 1`.

version이 없다. 위치는 마지막 쓰기가 이긴다(API 3.5절). 관리 주소·`mode`·완료 여부 컬럼을 두지 않는다. 완료는 4.23~4.26과 `creator_profile`·`product`에서 계산한다.

### 4.23. `story_answer` — StoryAnswer

소유 도메인: `onboarding` · 단계: **DEPTH 1차(신규)** · API: D-ST-01~03

처음 이야기 5문답 각각의 답·추가 설명·건너뛰기·정리.

| 컬럼 | MySQL 타입 | NULL | DB 기본값/생성 | 키 | 의미 |
| --- | --- | --- | --- | --- | --- |
| story_answer_id | BIGINT | N | AUTO_INCREMENT | PK | 답 ID |
| creator_profile_id | BIGINT | N | 없음 | FK creator_profile.creator_profile_id | 창작자 |
| question_key | VARCHAR(20) | N | 없음 | — | ORIGIN / PRINCIPLE / CUSTOMER / IMPRESSION / MONTHLY_GOAL |
| sort_order | TINYINT | N | 없음 | — | 0~4(프론트 문항 번호) |
| answer_text | TEXT | Y | 없음 | — | 기본 답. 5자 미만 초안도 저장 |
| detail_text | TEXT | Y | 없음 | — | 선택 보충 |
| skipped | BOOLEAN | N | FALSE | — | ‘나중에 답할게요’. 초안은 보존하고 근거에서 제외 |
| summary_text | TEXT | Y | 없음 | — | 마지막 ‘내용 정리하기’ 결과(결정적 조합) |
| summarized_at | DATETIME(6) | Y | NULL | — | 정리 시각 |
| followup_text | VARCHAR(500) | Y | NULL | — | 보여준 ‘생각을 꺼내는 질문’(고정 문구 v1) |
| version | BIGINT | N | 0 | — | 답 단위 낙관적 잠금 |
| created_at | DATETIME(6) | N | 없음 | — | UTC 생성 시각 |
| updated_at | DATETIME(6) | N | 없음 | — | UTC 수정 시각 |
- UNIQUE: `(creator_profile_id, question_key)`; `(creator_profile_id, sort_order)`.
- 행 내부 CHECK: `question_key IN (...)`; `sort_order BETWEEN 0 AND 4`; `(summary_text IS NULL AND summarized_at IS NULL) OR (summary_text IS NOT NULL AND summarized_at IS NOT NULL)`.
- 서비스 불변조건: `question_key`와 `sort_order`의 고정 대응(ORIGIN=0 … MONTHLY_GOAL=4). MONTHLY_GOAL의 `answer_text`는 NULL 또는 1~999,999의 숫자 문자열. `followup_text`는 ORIGIN·PRINCIPLE·CUSTOMER만.

답·보충·건너뛰기가 바뀌면 같은 트랜잭션에서 DIRECTION `choice_item.approved_at`을 NULL로 하고 그 항목 version을 올린다. 정리·질문 기록은 확정에 영향이 없다. 초기화 때 5행을 만들고 삭제하지 않는다.

### 4.24. `choice_item` — ChoiceItem

소유 도메인: `onboarding` · 단계: **DEPTH 1차(신규)** · API: D-ON-01, D-CH-02~05

첫 방향 1·브랜드 7영역·디자인 5항목 각각의 선택·확정 상태. 브랜드·디자인 기준의 **원본 소유자**다.

| 컬럼 | MySQL 타입 | NULL | DB 기본값/생성 | 키 | 의미 |
| --- | --- | --- | --- | --- | --- |
| choice_item_id | BIGINT | N | AUTO_INCREMENT | PK | 항목 ID |
| creator_profile_id | BIGINT | N | 없음 | FK creator_profile.creator_profile_id | 창작자 |
| item_group | VARCHAR(20) | N | 없음 | — | DIRECTION / BRAND / DESIGN |
| item_key | VARCHAR(30) | N | 없음 | — | 7장 코드(13개) |
| sort_order | TINYINT | N | 없음 | — | 그룹 안 순서(DIRECTION 0, BRAND 0~6, DESIGN 0~4) |
| current_generation_no | INT | Y | NULL | — | 화면에 보이는 후보 묶음 번호. NULL=후보 없음 |
| basis_hash | CHAR(64) | Y | NULL | — | 현재 묶음을 만든 근거의 SHA-256(ASCII bin). stale 판정용 |
| selected_candidate_id | BIGINT | Y | NULL | 복합 FK(6.4절) | 고른 후보. 같은 항목의 후보만 |
| approved_at | DATETIME(6) | Y | NULL | — | 확정 시각. 선택·편집·새 묶음 적용·이야기 변경(DIRECTION) 시 NULL |
| pending_ai_job_id | BIGINT | Y | NULL | FK ai_job.ai_job_id; UQ | 결과를 기다리는 생성 작업. 취소·완료 시 NULL |
| version | BIGINT | N | 0 | — | 항목과 소속 후보 편집의 낙관적 잠금 |
| created_at | DATETIME(6) | N | 없음 | — | UTC 생성 시각 |
| updated_at | DATETIME(6) | N | 없음 | — | UTC 수정 시각 |
- UNIQUE: `(creator_profile_id, item_key)`; `(creator_profile_id, item_group, sort_order)`; `(pending_ai_job_id)`.
- 인덱스: `(choice_item_id, selected_candidate_id)`(복합 FK용).
- 행 내부 CHECK: `item_group IN (...)`; `sort_order BETWEEN 0 AND 6`; `current_generation_no IS NULL OR current_generation_no >= 1`; `(current_generation_no IS NULL AND basis_hash IS NULL) OR (current_generation_no IS NOT NULL AND basis_hash IS NOT NULL)`.
- 서비스 불변조건(DB CHECK 아님): `approved_at IS NULL OR selected_candidate_id IS NOT NULL`; 선택 후보의 `generation_no = current_generation_no`; `item_key`↔`item_group`·`sort_order` 고정 대응.

확정 문장(`text`)은 저장하지 않고 선택 후보의 `edited_text`(NULL이면 `original_text`)로 계산한다. 확정 순간의 문장은 결과 버전(`content_revision`)에 남는다. 초기화 때 13행을 만들고 삭제하지 않는다.

**현재 묶음**은 `current_generation_no` 하나로 식별하며 별도 묶음 테이블을 두지 않는다(묶음을 만든 작업은 후보 행의 `ai_job_id`). 선택 후보가 같은 항목 소속인지는 복합 FK(6.4절), 현재 묶음 소속인지는 항목 잠금 안의 서비스 검사가 보장한다. 생성 접수는 `pending_ai_job_id`·version만 바꾸고, 생성 실패·취소·입력 변경으로 결과가 버려지면 현재 묶음·선택·확정·후보별 편집은 그대로다. 새 묶음 적용과 `current_generation_no` 변경은 한 트랜잭션이다(8.7절).

### 4.25. `choice_candidate` — ChoiceCandidate

소유 도메인: `onboarding` · 단계: **DEPTH 1차(신규)** · API: D-ON-01, D-CH-02~04

생성 묶음마다 3개인 후보의 원문과 후보별 편집문. 묶음이 바뀌어도 이전 후보·편집문을 지우지 않는다.

| 컬럼 | MySQL 타입 | NULL | DB 기본값/생성 | 키 | 의미 |
| --- | --- | --- | --- | --- | --- |
| choice_candidate_id | BIGINT | N | AUTO_INCREMENT | PK | 후보 ID |
| choice_item_id | BIGINT | N | 없음 | FK choice_item.choice_item_id | 소속 항목 |
| generation_no | INT | N | 없음 | — | 생성 묶음 번호(항목 안 1부터) |
| candidate_no | TINYINT | N | 없음 | — | 묶음 안 순서 0~2 |
| title | VARCHAR(100) | N | 없음 | — | 후보 이름 |
| summary | VARCHAR(300) | Y | NULL | — | 브랜드 후보의 짧은 요약 |
| original_text | TEXT | N | 없음 | — | 생성 원문. 이후 변경 금지 |
| edited_text | TEXT | Y | 없음 | — | 후보별 편집문. NULL=편집 없음, ''=모두 지운 편집 |
| reason | VARCHAR(300) | Y | NULL | — | 이 방향을 권하는 이유 |
| evidence_text | VARCHAR(500) | Y | NULL | — | 생성에 쓴 근거 발췌 |
| attributes | JSON | Y | NULL | — | 디자인 후보의 표시 속성(아래 스키마). 그 밖 NULL |
| ai_job_id | BIGINT | N | 없음 | FK ai_job.ai_job_id | 이 묶음을 만든 작업(mock 포함) |
| edited_at | DATETIME(6) | Y | NULL | — | 마지막 편집 시각 |
| created_at | DATETIME(6) | N | 없음 | — | UTC 생성 시각 |
- UNIQUE: `(choice_item_id, generation_no, candidate_no)`; `(choice_item_id, choice_candidate_id)`(복합 FK 대상).
- 인덱스: `(ai_job_id)`.
- 행 내부 CHECK: `generation_no >= 1`; `candidate_no BETWEEN 0 AND 2`; `(edited_text IS NULL AND edited_at IS NULL) OR (edited_text IS NOT NULL AND edited_at IS NOT NULL)`.
- 서비스 불변조건: 한 묶음은 정확히 3행이며 같은 `ai_job_id`. 같은 작업의 후보는 한 항목에만 속한다.

`attributes` JSON 계약(서버가 생성 결과 저장 전에 검증, 다른 키 금지, 사용자가 편집하지 않음):

| item_key | 구조 |
| --- | --- |
| DESIGN_PALETTE | `{"swatches": ["#RRGGBB", …]}` 2~6개, 대문자 16진 6자리 |
| DESIGN_TYPOGRAPHY | `{"typeFamily": …, "typeDetail": 1~100자}`, typeFamily는 `"sans"`·`"bold"`·`"serif"` 중 하나 |
| DESIGN_LOGO | `{"symbol": …, "symbolDetail": 1~100자}`, symbol은 `"orbit"`·`"frame"`·`"stack"` 중 하나 |
| DESIGN_FORMAT | `{"ratioPreview": 1~100자, "layout": …}`, layout은 정수 0·1·2 중 하나 |
| DESIGN_STYLE | `{"style": {"radius": 0~64, "gap": 0~64, "padding": 0~96}}`(정수 px) |
| DIRECTION, BRAND_* | NULL |

구조를 바꾸면 `ai_job.prompt_version`을 올리고, 읽기 코드는 이전 구조의 행도 처리한다. 필터·관계·완료 판정에 이 JSON을 쓰지 않는다. 확정 컬러는 현재처럼 확정 문장의 색 코드를 먼저 읽고 없으면 `swatches`를 쓴다(조회 계산).

편집은 항목 version으로 충돌을 검사하며 후보 행 자체에는 version이 없다. 후보 행은 삭제하지 않는다. `generation_no`는 결과 적용 트랜잭션에서 `MAX(generation_no)+1`로 정하므로 실패·취소한 작업은 번호를 쓰지 않는다. 이전 묶음은 보존만 하며 조회·복원 API는 없다.

### 4.26. `onboarding_checkpoint` — OnboardingCheckpoint

소유 도메인: `onboarding` · 단계: **DEPTH 1차(신규)** · API: D-ON-01, D-CP-01, D-CP-02

다섯 단계 정리의 마지막 문단, 그 문단을 만든 입력 서명, 확인 시각.

| 컬럼 | MySQL 타입 | NULL | DB 기본값/생성 | 키 | 의미 |
| --- | --- | --- | --- | --- | --- |
| onboarding_checkpoint_id | BIGINT | N | AUTO_INCREMENT | PK | 정리 ID |
| creator_profile_id | BIGINT | N | 없음 | FK creator_profile.creator_profile_id | 창작자 |
| stage_key | VARCHAR(20) | N | 없음 | — | ABOUT / START / BRAND / PRODUCTS / DESIGN |
| sort_order | TINYINT | N | 없음 | — | 0~4 |
| sections | JSON | Y | NULL | — | 마지막으로 만든 정리 `[{heading, body}]` |
| input_hash | CHAR(64) | Y | NULL | — | `sections`를 만든 입력 서명의 SHA-256(ASCII bin) |
| signature_version | INT | N | 1 | — | 서명 입력 규칙 버전(API 8.4절) |
| built_at | DATETIME(6) | Y | NULL | — | 정리를 만든 시각 |
| accepted_at | DATETIME(6) | Y | NULL | — | 사용자가 확인한 시각. 다시 만들면 NULL |
| accepted_revision_id | BIGINT | Y | NULL | FK content_revision.content_revision_id | 확인 때 기록한 정리 문서 버전 |
| version | BIGINT | N | 0 | — | 낙관적 잠금 |
| created_at | DATETIME(6) | N | 없음 | — | UTC 생성 시각 |
| updated_at | DATETIME(6) | N | 없음 | — | UTC 수정 시각 |
- UNIQUE: `(creator_profile_id, stage_key)`; `(creator_profile_id, sort_order)`.
- 인덱스: `(accepted_revision_id)`.
- 행 내부 CHECK: `stage_key IN (...)`; `sort_order BETWEEN 0 AND 4`; `signature_version >= 1`; `(sections IS NULL AND input_hash IS NULL AND built_at IS NULL) OR (sections IS NOT NULL AND input_hash IS NOT NULL AND built_at IS NOT NULL)`; `accepted_at IS NULL OR built_at IS NOT NULL`.
- 서비스 불변조건: `accepted_at IS NOT NULL ⇔ accepted_revision_id IS NOT NULL`; 연결한 revision은 같은 단계의 CHECKPOINT_* 문서 소속.

`sections` JSON 계약: 1~5개 배열, 원소 `{"heading": 1~100자, "body": 0~60,000자}`, 다른 키 금지. 본문 상한은 각자의 상한(5,000자 등) 안의 입력을 여러 개 잇는 `checkpoint-v1` 문단(예: 처음 이야기 답 5개, 디자인 5항목)을 담는 값이다(2026-11-24 사용자 결정, 이전 5,000자는 유효 입력으로도 넘을 수 있었다). 유효 입력의 정리 생성이 길이 때문에 실패하지 않는다. 서버 템플릿(`checkpoint-v1`)이 만든다. 상태(`NOT_BUILT`·`STALE`·`READY`·`ACCEPTED`·`NEEDS_RECHECK`)와 완료 여부는 `input_hash`·`accepted_at`과 현재 입력 해시로 계산하며 저장하지 않는다. 입력이 바뀌어도 이 행을 즉시 고치지 않으므로 ‘확인했지만 다시 확인 필요’를 구분할 수 있다. 확인한 정리 내용은 `accepted_revision_id`의 불변 본문으로 남는다. 초기화 때 5행을 만든다.

구현 상태(2026-11-24, `feat/api-onboarding-results`): `db/migration/V7__create_content_documents_and_checkpoints.sql`(4.9·4.10·4.26의 컬럼·FK·UNIQUE·조회 인덱스·CHECK, `content_document` 생성 → `content_revision` → 포인터 복합 FK 2개 ALTER → `onboarding_checkpoint` 순서, `funding_plan_id` FK는 후속), `writing/entity`·`writing/repository`·`writing/dto`·`writing/service`(`ResultRecorder`: 호출자 트랜잭션 필수, 문서 행 잠금 → 직전 확정본 본문 비교 → `MAX+1` INSERT·포인터 이동)·`writing/controller`(D-RS-01), `onboarding`의 `OnboardingCheckpoint`·확정(D-CH-05)·정리(D-CP-01·02) 서비스와 컨트롤러, 서버 시작 초기화(정리 5행)를 작성했다. 로컬 격리 DB `ax_coaching_isolated_test`(MySQL 8.0.44)에서 V7 적용·`ddl-auto=validate`·제약 거절(ERD-10·33·38)·잠금·반복 확정(ERD-32)·A→B→A(ERD-39)·앞 항목 재확정(ERD-40)·동시 확정(ERD-41)·다섯 정리 독립(ERD-42)·결과 기록 실패 시 확정·확인 롤백·HTTP 저장 후 D-RS-01 재조회를 `integrationTest`로 검증했다. 개발 DB `ax_coaching`에는 아직 적용하지 않았다.

### 4.27. `work_project` — WorkProject

소유 도메인: `work` · 단계: **DEPTH 1차(신규)** · API: D-WK-01~04

제작 작업 초안. 작가가 입력한 준비 정보이며 AI 글·확정 결과물이 아니다.

| 컬럼 | MySQL 타입 | NULL | DB 기본값/생성 | 키 | 의미 |
| --- | --- | --- | --- | --- | --- |
| work_project_id | BIGINT | N | AUTO_INCREMENT | PK | 작업 ID(URL `/work/projects/{id}`) |
| creator_profile_id | BIGINT | N | 없음 | FK creator_profile.creator_profile_id | 창작자 |
| work_type | VARCHAR(20) | N | 없음 | — | DETAIL_PAGE / SNS_IMAGE / WEB_LAYOUT / PRINT |
| title | VARCHAR(200) | Y | NULL | — | 작업 이름. 1단계 진행 시 필수 |
| product_id | BIGINT | Y | NULL | FK product.product_id | 소개할 상품(선택 참조, 스냅샷 없음) |
| context | TEXT | Y | 없음 | — | 전하고 싶은 이야기. 2단계 진행 시 필수 |
| concept | TEXT | Y | 없음 | — | 구성 방향 |
| status | VARCHAR(20) | N | ‘DRAFT’ | — | DRAFT(작성 중) |
| step | TINYINT | N | 0 | — | 재개 단계. 현재 API는 0~3 |
| creation_idempotency_key | VARCHAR(64) | N | 없음 | UQ | 최초 저장 멱등 키(ASCII bin) |
| creation_request_hash | CHAR(64) | N | 없음 | — | 같은 키의 다른 요청 판별 |
| version | BIGINT | N | 0 | — | 낙관적 잠금(이전 브라우저 `revision`-1) |
| created_at | DATETIME(6) | N | 없음 | — | UTC 생성 시각. 목록 정렬 기준 |
| updated_at | DATETIME(6) | N | 없음 | — | UTC 수정 시각 |
- UNIQUE: `(creation_idempotency_key)`.
- 조회 인덱스: `(creator_profile_id, created_at, work_project_id)`; `(product_id)`.
- 행 내부 CHECK: `work_type IN (...)`; `status IN ('DRAFT')`; `step BETWEEN 0 AND 7`(원본 8단계 수용, API가 0~3으로 제한).

상품은 ID만 참조한다. 상품 정보가 바뀌어도 작업 입력은 그대로이며 조회 때 `productAvailable`로 상품 존재·숨김을 알린다. 상품 삭제 기능이 없으므로 FK는 RESTRICT다. 목록은 `created_at DESC, work_project_id DESC`. 삭제·숨김 기능은 없다. 4단계 이후 본문(상품 소개글)은 이 테이블이 아니라 `content_document.work_project_id`(4.9절, W1·V8)가 작업을 참조해 연결한다. 이 테이블의 컬럼·`step` 범위(API 0~3)·version 의미는 바꾸지 않으며, 문서를 만들어도 작업 행을 쓰지 않는다(API B13.3절).

구현 상태(2026-11-24, `feat/api-work-projects`): `db/migration/V6__create_work_project.sql`(이 표의 컬럼·FK 2개·UNIQUE·조회 인덱스 2개·CHECK 4개, 코드·키·해시는 ASCII bin), `work/entity/WorkProject`, `work/repository/WorkProjectRepository`(키 조회, 상품을 같은 쿼리로 읽는 단건·목록, 상품을 조인하지 않는 `FOR UPDATE`), `ProductRepository`의 `FOR SHARE` 조회, `work/dto`, `work/service`, `work/controller`(D-WK-01~04)를 작성했다. 로컬 격리 DB `ax_coaching_isolated_test`(MySQL 8.0.44)에서 V6 적용·`ddl-auto=validate`·제약 거절·잠금 순서·멱등 경쟁·같은 version 경쟁·롤백을 `integrationTest`로 검증했다. 개발 DB `ax_coaching`에는 아직 적용하지 않았다.

### 4.28. `product_image_original` — ProductImageOriginal

소유 도메인: `product` · 단계: **DEPTH 1차(신규)** · API: D-IM-04(기록만, 조회 API 없음)

사진 칸의 파일을 바꿀 때 밀려난 **교체 전 원본 파일 한 개**의 추적 기록. 현재 사진이 아니며 사진 수·목록·대표 사진·정리 서명에 쓰지 않는다(API U-03).

| 컬럼 | MySQL 타입 | NULL | DB 기본값/생성 | 키 | 의미 |
| --- | --- | --- | --- | --- | --- |
| product_image_original_id | BIGINT | N | AUTO_INCREMENT | PK | 보관 원본 ID |
| product_image_id | BIGINT | N | 없음 | FK product_image.product_image_id | 이 파일이 쓰였던 사진 칸 |
| storage_key | VARCHAR(512) | N | 없음 | UQ | 보관 파일의 서버 저장 키(ASCII bin). 교체 전 `product_image.storage_key` 값 그대로 |
| original_filename | VARCHAR(255) | N | 없음 | — | 그 파일의 업로드 파일명 |
| content_type | VARCHAR(100) | N | 없음 | — | 그 파일의 검사된 MIME |
| byte_size | BIGINT | N | 없음 | — | 그 파일의 크기 |
| uploaded_at | DATETIME(6) | N | 없음 | — | 그 파일이 칸에 들어간 시각(교체 전 행의 `file_replaced_at`, 없으면 `created_at`) |
| created_at | DATETIME(6) | N | 없음 | — | 교체되어 보관 기록이 생긴 시각 |
- UNIQUE: `(storage_key)`.
- 조회 인덱스: `(product_image_id, created_at, product_image_original_id)`(FK 인덱스 겸용).
- 행 내부 CHECK: `byte_size > 0`.
- 서비스 불변조건(DB CHECK 아님): 같은 `storage_key`가 `product_image`와 이 테이블에 동시에 있지 않다(교체 트랜잭션에서 이전 키를 옮기고 새 키를 씀).

교체 트랜잭션(8.10절)에서만 INSERT하며 수정하지 않는다. version이 없다. 1차에는 행·파일을 자동 삭제하지 않으며 사용자 삭제 화면도 없다. 영구 보관을 약속하는 것은 아니며 보관 기간·정리 방식은 후속 결정이다. 정리를 도입할 때는 파일 삭제와 행 삭제의 순서·실패 처리를 함께 설계한다. 사진 칸 삭제(후속 EP-IM-05)는 이 행의 FK(RESTRICT) 때문에 그대로 할 수 없으며 재설계 대상이다(API B1절).

### 4.29. `work_composition_candidate` — WorkCompositionCandidate

W3-1(V13, API B15): 제작 3단계 AI 구성 제안의 후보. 성공한 `WORK_COMPOSITION` 작업 한 건당 정확히 3행(서비스 불변조건).

| 컬럼 | 타입 | NULL | 기본값 | 키 | 설명 |
| --- | --- | --- | --- | --- | --- |
| work_composition_candidate_id | BIGINT | N | AUTO_INCREMENT | PK | 후보 ID |
| work_project_id | BIGINT | N | 없음 | FK work_project.work_project_id | 후보를 만든 제작 작업 |
| ai_job_id | BIGINT | N | 없음 | FK ai_job.ai_job_id | 후보를 만든 AI 작업(목적 `WORK_COMPOSITION`) |
| candidate_no | TINYINT | N | 없음 | — | 0~2 |
| title | VARCHAR(100) | N | 없음 | — | 방향 이름(trim 뒤 1~100자) |
| body | TEXT | N | 없음 | — | 구성 본문(API 필드 `text`, trim 뒤 1~1,000자). 선택하면 `work_project.concept`로 복사 |
| reason | VARCHAR(300) | Y | NULL | — | 제안 이유 |
| created_at | DATETIME(6) | N | 없음 | — | 결과 저장 시각 |
- UNIQUE: `(ai_job_id, candidate_no)`(ai_job FK 인덱스 겸용). 조회 인덱스: `(work_project_id, ai_job_id)`(최신 묶음 = 최대 `ai_job_id`, work_project FK 인덱스 겸용).
- 행 내부 CHECK: `candidate_no BETWEEN 0 AND 2`. FK는 모두 RESTRICT.
- 서비스 불변조건: 한 작업의 3행은 같은 작업에 속하고 작업 소유 프로필 = `work_project` 소유 프로필. 행은 INSERT만 하며 수정·삭제하지 않는다. 선택 여부는 컬럼이 아니라 `work_project.concept = body`로 계산하는 파생값이다. V13은 `ai_job.ck_ai_job_purpose`에 `WORK_COMPOSITION`을 더한다(상품 필수 목적).

## 5. 도메인 소유권과 개발 순서

| 도메인 | 소유 테이블 | 의존 관계 |
| --- | --- | --- |
| profile | creator_profile, brand_guideline(후속) | 없음 |
| onboarding | onboarding_progress, story_answer, choice_item, choice_candidate, onboarding_checkpoint | profile, product(상품 단계 판정 읽기), ai(후보 생성), writing(결과 버전 기록) |
| product | product, product_image, product_image_original, product_evidence(후속) | profile |
| ai | ai_job | profile(공통 AI 접수 게이트: `CreatorProfileRepository`의 행 잠금 하나), product(`product_id` FK 데이터 참조만, 코드 의존 없음); 외부 호출(BAZE Gateway 클라이언트)·작업 실행·접수 공통부. 후보 프롬프트·mock 템플릿은 onboarding, 상품 소개글 프롬프트·mock 템플릿은 writing |
| writing | content_document, content_revision | profile(문서 소유), product(상품 글), ai, work(W1: 작업 참조·입력 읽기); 펀딩글은 funding_plan |
| work | work_project | profile, product |
| coaching | diagnosis_report, diagnosis_item, content_review, content_review_suggestion | profile, product, writing, ai. W2(계약): 코드 의존은 writing(좁은 검토 지원 계약)·ai 두 방향만, profile·product·work는 writing 계약과 FK 데이터 참조로만 |
| funding | funding_plan, funding_reward, funding_check_run, funding_check_item | product, ai; 작성 후 점검은 writing |
| marketing | marketing_plan, marketing_topic, sns_post, customer_reaction, customer_feedback | product, writing, ai |

패키지는 `com.axcoaching.backend.{domain}.{entity|repository|dto|service|controller}`다. 표의 도메인은 데이터 소유권이며 팀원 배정이나 과거 Module A/B 역할을 뜻하지 않는다. onboarding은 writing의 좁은 ‘문답 결과 버전 기록’ 계약을 호출하고, writing은 onboarding을 알지 못한다. profile도 onboarding을 알지 못한다: D-PF-02의 문답 루트 선행 잠금(API 8.9)은 profile이 정의한 좁은 `ProfileWriteLock` 계약을 onboarding의 `OnboardingRootProfileWriteLock`이 구현해 주입하므로 의존 방향은 onboarding → profile 하나다. writing과 funding은 서로의 서비스를 주입하지 않는다. W1의 writing → work 의존은 한 방향이며 work는 writing을 알지 못한다. W1 상품 소개글의 AI 작업은 writing이 ai의 `AiJobTarget`을 구현해 붙이고(ai는 writing을 알지 못함), 브랜드 입력은 onboarding이 아니라 writing이 소유한 `BRAND_DOCUMENT` 결과 버전에서 읽는다. ai → profile(W1-3-6A): `ai.service.AiJobAcceptance`가 `profile.repository.CreatorProfileRepository`를 생성자 주입받아 `lockRowById`(싱글턴 행의 키만 `FOR UPDATE`, 엔티티·값 변경 없음)를 모든 AI 작업 접수의 공통 게이트로 쓴다. 새 테이블·컬럼 대신 이미 있는 싱글턴 행을 직렬화 지점으로 쓴 것이며, profile은 ai를 알지 못하므로(코드상 import 없음) 순환이 없다. 이 의존은 저장소 하나의 잠금 메서드에 한정한다. W2(API B14.8; W2-1은 coaching의 두 테이블·Entity·Repository만 구현해 다른 패키지가 coaching을 import하지 않음, `AiJobTarget`·writing 좁은 계약은 미구현): coaching이 `content_review`·`content_review_suggestion`과 `CONTENT_REVIEW`의 `AiJobTarget`(스냅샷·mock 템플릿·BAZE 프롬프트·결과 검증)을 소유하고, writing이 제공하는 좁은 공개 계약(W1 문서 조회·쓰기 잠금·현재 입력 해시·원문 버전 조회·`REVIEW_APPLIED` 기록과 current 이동·W1 응답 만들기)만 호출한다. writing·ai·work·product·profile·onboarding·funding은 coaching을 알지 못하므로 순환이 없다. 버전 번호·포인터 불변조건은 writing에만 있다(coaching이 writing 엔티티 필드를 직접 바꾸지 않음).

DEPTH 1차 작업 순서(FK 선행 순서 포함, API 9.1절의 구현 단위와 같음). 각 단위는 앞 단위만으로 완결되며 초기화는 단위마다 자기 행을 더한다(4.1절).

1. `creator_profile` 개정과 재실행 가능한 초기화(프로필 1행). D-PF-01·D-PF-02. 기존 입력을 덮어쓰지 않는 초기화, 임시 저장(null 허용), 버전 충돌, 저장 후 재조회까지 이 단위에서 끝낸다.
2. `product`·`product_image` 개정 → `product_image_original`과 파일 저장. D-PD-02·04, D-IM-02~08.
3. `work_project`. D-WK-01~04.
4. `ai_job` 개정 → `onboarding_progress`·`story_answer` → `choice_item`(선택·작업 포인터 FK 없이) → `choice_candidate` → `choice_item`에 `pending_ai_job_id` FK와 선택 복합 FK를 ALTER로 추가, 초기 행 추가. mock 제공자와 D-ON-02·D-ST-01~03·D-CH-02~04·D-AI-*.
5. `content_document`·`content_revision` 개정(`creator_profile_id`·`result_source` 포함, 포인터 복합 FK는 6.2절 순서, `funding_plan_id` FK는 후속 단계에서 추가) → `onboarding_checkpoint`, 초기 행 추가. 결과 기록과 D-CH-05·D-CP-*·D-RS-01.
6. D-ON-01(읽기·완료 판정). 1~5의 저장 구조가 모두 있어야 응답 전체를 실제 값으로 계산할 수 있으므로 마지막에 둔다.

후속 순서는 이전 판과 같다: 상품 소개글 생성·편집·확정 → 진단·검토 → 펀딩 → SNS → 고객 반응. 각 단계 안에서 Entity → Repository → DTO → Service → Controller 순으로 구현한다. 레이어 작업 범위 밖의 선행 요소가 빠졌으면 우회 구현하지 말고 필요한 테이블·클래스·메서드를 보고한다.

## 6. FK·인덱스·삭제 정책

### 6.1 일반 FK와 인덱스

- 상세 표의 모든 `FK table.column`은 실제 물리 FK다. 참조 컬럼과 대상 PK는 모두 동일한 signed BIGINT로 맞춘다.
- 모든 FK는 **ON DELETE RESTRICT, ON UPDATE RESTRICT**를 기본으로 한다. 아래 버전 포인터도 동일하다. 다른 도메인까지 자동 연쇄 삭제하지 않는다.
- 각 FK를 첫 컬럼으로 포함하는 인덱스를 둔다. 기존 PK/UNIQUE/복합 인덱스의 왼쪽 접두부로 충족되면 같은 단일 인덱스를 중복 생성하지 않는다.
- `UQ`는 개별 UNIQUE 또는 상세 표 아래에 명시된 복합 UNIQUE다. nullable ai_job_id의 UNIQUE는 수동 수정 행 여러 개의 NULL을 허용하면서 AI 작업별 중복 결과를 막는다.
- 코드·요청 키·SHA-256·storage_key는 대소문자가 의미를 가지므로 ASCII binary collation을 사용한다. 일반 자연어와 같은 대소문자 무시 비교를 적용하지 않는다.
- 외부 URL 전체, TEXT 본문, JSON 전체에 일반 인덱스를 추가하지 않는다. 실제 조회 패턴이 생긴 경우에만 별도 검색 설계를 검토한다.

### 6.2 같은 문서의 현재/확정 버전만 참조

content_revision에는 `UNIQUE(content_document_id, content_revision_id)`를 둔다. content_document의 두 포인터는 단순 단일 FK 대신 다음 복합 FK로 구현한다.

```sql
FOREIGN KEY (content_document_id, current_revision_id)
  REFERENCES content_revision (content_document_id, content_revision_id)
  ON DELETE RESTRICT ON UPDATE RESTRICT;

FOREIGN KEY (content_document_id, confirmed_revision_id)
  REFERENCES content_revision (content_document_id, content_revision_id)
  ON DELETE RESTRICT ON UPDATE RESTRICT;
```

이는 설명용 제약 조각이며 실행 가능한 전체 DDL 파일이 아니다. 두 버전 테이블 간 참조 순환 때문에 content_document는 포인터 컬럼을 nullable로 먼저 생성하고 content_revision 생성 후 두 FK를 ALTER TABLE로 추가한다. 인덱스도 두 복합 FK 순서에 맞춰 만든다.

데이터 생성은 문서 INSERT(포인터 NULL) → 버전 INSERT → current 포인터 갱신 순서다. 한 트랜잭션에서 처리하고 실패하면 롤백한다. 확정 포인터가 가리키는 행에 confirmed_at이 있는지는 서비스에서 확인한다. 참조를 만들기 위해 FK 검사를 끄지 않는다.

JPA에서는 document_id를 중복 쓰기 매핑하지 않도록 포인터를 Long ID로 매핑하고 Repository로 버전을 조회하는 방식을 허용한다. 물리 복합 FK가 사라지는 것은 아니다. 버전 쪽 document 연관관계는 일반적인 LAZY ManyToOne으로 구현할 수 있다.

### 6.3 삭제와 보관

| 데이터 | 기본 정책 |
| --- | --- |
| 프로필·브랜드 | 초기 한 건 유지. 사용자 기능에서 행 삭제 안 함 |
| 문답 진행·이야기 답·후보 항목·정리 | 초기화한 행 유지, 삭제 기능 없음. 값을 비우는 것은 NULL 저장 |
| 후보 | 새 묶음이 생겨도 이전 묶음·편집문 보존(물리 삭제 안 함) |
| 제작 초안 | 삭제·숨김 기능 없음(화면 없음) |
| 상품·글 문서·펀딩 준비안 | archived_at으로 숨김. 이력·확정본 참조 유지 |
| 글 버전·검토·진단·완료된 AI 작업·펀딩 점검 | 사용자 작업 중 물리 삭제하지 않음 |
| 상품 사진 | 제거는 후속(화면 없음, 재설계 필요). 파일 교체 시 같은 행 유지, 교체 전 파일은 `product_image_original` 행으로 추적하고 1차에는 자동 삭제하지 않음(정리 정책 후속). 사진 파일 변경으로 상품 확인 상태 초기화 |
| 서버 파일 | 현재 사진·보관 원본처럼 행이 참조하는 파일은 자동 정리하지 않음. 어떤 행도 참조하지 않고 만든 지 24시간이 지난 파일(실패한 업로드·교체가 남긴 파일)만 정리 대상(8.10절) |
| 근거·리워드 | 수정/제거를 허용하되 기존 AI 스냅샷·점검 이력은 유지. 부모 version 변경 |
| 마케팅 결과·반응·의견 | 기본은 저장/수정 중심. 삭제 기능은 요청되기 전 추가하지 않음 |

상품·준비안을 숨긴 뒤에는 그 대상의 신규 AI 생성/확정을 막는다. 과거 결과는 읽을 수 있다. 정리·영구 삭제가 필요해지면 별도 작업에서 참조 순서와 파일 삭제를 설계한다. 특히 version의 본문을 삭제하거나 바꿔서 확정본 이력을 훼손하지 않는다.

### 6.4 선택 후보는 같은 항목의 후보만 참조

```sql
FOREIGN KEY (choice_item_id, selected_candidate_id)
  REFERENCES choice_candidate (choice_item_id, choice_candidate_id)
  ON DELETE RESTRICT ON UPDATE RESTRICT;
```

`choice_candidate`에 `UNIQUE(choice_item_id, choice_candidate_id)`를 두고, `choice_item`을 먼저 만든 뒤 `choice_candidate` 생성 후 ALTER로 추가한다. `selected_candidate_id`가 NULL이면 검사하지 않는다. 선택 후보가 **현재 묶음**인지는 서비스가 검사한다. `choice_item.pending_ai_job_id`·`choice_candidate.ai_job_id`·`work_project.product_id`·`onboarding_checkpoint.accepted_revision_id`·`product_image_original.product_image_id`·`content_document.creator_profile_id`는 일반 FK(RESTRICT)다. W1의 `content_document.work_project_id`(V8)도 일반 FK(RESTRICT)+UNIQUE다.

## 7. 상태 코드와 행 내부 제약

아래 값은 제안된 v1 저장 코드다. 각 상태 컬럼은 해당 목록에 대한 `CHECK(column IN (...))`를 실제 마이그레이션에 선언한다. NULL 허용 컬럼은 미실행 상태의 NULL을 유지한다. 코드 비교는 대소문자를 구분한다.

| 사용 컬럼 | 허용 코드 | 의미 |
| --- | --- | --- |
| product / product_evidence.verification_status | UNCONFIRMED, CONFIRMED | 사람의 사실 확인 전/후 |
| product_evidence.evidence_type | MATERIAL, PROCESS, OTHER | 소재 / 제작 / 기타 근거 |
| ai_job.purpose | ONBOARDING_DIRECTION, BRAND_LAYER, DESIGN_ITEM, PRODUCT_DESCRIPTION, FUNDING_STORY, DIAGNOSIS, CONTENT_REVIEW, FUNDING_CHECK, SNS_TOPICS, SNS_CAPTION, REACTION_CLASSIFICATION | 문답 후보 생성 3종 + 후속 기능별 AI 작업 |
| ai_job.status | PENDING, RUNNING, SUCCEEDED, FAILED, CANCELLED | 접수 / 실행 / 결과 저장 완료 / 실패 / 취소(결과 적용 중단) |
| content_document.document_type | PRODUCT_DESCRIPTION, FUNDING_STORY, BRAND_DOCUMENT, DESIGN_ASSET, STAGE_SUMMARY | 목록 분류: 상품 소개글 / 펀딩글 / 브랜드 문서 / 디자인 자산 / 단계 정리 |
| content_document.result_source | BRAND_FIRST_DOCUMENT, BRAND_DOCUMENT, DESIGN_SYSTEM, CHECKPOINT_ABOUT, CHECKPOINT_START, CHECKPOINT_BRAND, CHECKPOINT_PRODUCTS, CHECKPOINT_DESIGN | 문서 식별 출처(현재 프론트 `source` 8종과 1:1): 첫 브랜드 문서 / 브랜드 문서 / 디자인 자산 / 단계 정리 5종. 분류 대응은 4.9절 CHECK |
| content_revision.source_type | AI_GENERATED, MANUAL_EDIT, REVIEW_APPLIED, COMPOSED | AI 생성 / 직접 수정 / 제안 반영 / 서버 조합(문답 결과) |
| story_answer.question_key | ORIGIN, PRINCIPLE, CUSTOMER, IMPRESSION, MONTHLY_GOAL | 시작 계기 / 지키는 생각 / 떠올린 고객 / 바라는 인상 / 이번 달 목표 |
| choice_item.item_group | DIRECTION, BRAND, DESIGN | 첫 방향 / 브랜드 7영역 / 디자인 5항목 |
| choice_item.item_key | DIRECTION; BRAND_MISSION, BRAND_ESSENCE, BRAND_STORY, BRAND_TARGET, BRAND_POSITIONING, BRAND_VOICE, BRAND_VISUAL; DESIGN_PALETTE, DESIGN_TYPOGRAPHY, DESIGN_LOGO, DESIGN_FORMAT, DESIGN_STYLE | 미션·비전·가치 … 시각 방향 / 컬러 팔레트 … 스타일 시트 |
| onboarding_checkpoint.stage_key | ABOUT, START, BRAND, PRODUCTS, DESIGN | 다섯 단계 |
| product_image.cut_code | FRONT, TOP, SIDE, ANGLE_45, DETAIL | 정면 / 위 / 옆 / 45도 / 디테일 컷 |
| work_project.work_type | DETAIL_PAGE, SNS_IMAGE, WEB_LAYOUT, PRINT | 상세페이지 / SNS 한 장 / 웹 시안 / 인쇄물 |
| work_project.status | DRAFT | 작성 중 |
| diagnosis_item.target_section | PROFILE, BRAND, PRODUCT, EVIDENCE | 진단 대상 정보 영역 |
| diagnosis_item.priority | HIGH, MEDIUM, LOW | 우선 보완 정도 |
| content_review_suggestion.decision | PENDING, APPLIED, DEFERRED | 미결정 / 사용자 반영 / 보류 |
| funding_check_item.check_result | PASS, MISSING, NEEDS_VERIFICATION | 입력 충족 / 누락 / 확인 필요 |
| funding_check_item.resolution_status | OPEN, MARKED_DONE | 미보완 표시 / 사용자가 보완 표시 |
| marketing_plan / customer_reaction.channel | INSTAGRAM, NAVER_BLOG, YOUTUBE, FACEBOOK, OTHER | 초기 채널 구분 제안; 계정 연결과 무관 |
| customer_feedback.category | PRICE, DESIGN, USAGE, MATERIAL, CARE, DELIVERY, PURCHASE, OTHER | 가격 / 디자인 / 사용 / 소재 / 관리 / 배송 / 구매 / 기타 |

`version >= 0`, BOOLEAN 필드의 0/1 제한, 상세 표의 수치·행 상태 CHECK를 함께 적용한다. 시각의 선후 관계(시작 ≤ 완료, 생성 ≤ 수정)와 공백뿐인 필수 본문은 서버에서 검증한다. APPLIED는 되돌리는 기능이 없고, PENDING↔︎DEFERRED는 허용한다. 과거 의견을 다시 적용하려면 현재 버전 재검토가 필요할 수 있다.

funding_check_item의 기본 item_code는 아래처럼 코드로 관리하고 checklist_version으로 구분한다. 항목 정의를 편집하는 관리자 화면이나 별도 체크리스트 마스터 테이블은 현재 만들지 않는다.

| item_code 예시 | 검사할 원본 |
| --- | --- |
| TARGET_AMOUNT | funding_plan.target_amount 입력 여부 |
| PRODUCT_PRICE | product.price 입력 여부 |
| SHIPPING_DATE | funding_plan.expected_shipping_date 입력 여부 |
| REWARDS_EXIST | 리워드가 한 건 이상 존재하는지 |
| REWARD:{id}:COMPOSITION | 해당 리워드 구성 입력 여부 |
| REWARD:{id}:PRICE | 해당 리워드 가격 입력 여부 |
| MATERIAL_EVIDENCE | 상품 소재와 확인된 MATERIAL 근거 존재 여부 |
| AI:{stable_key} | 기본 목록 외 보완 의견; 허용된 코드와 길이 검증 |

입력 누락은 서버의 정해진 규칙으로 판단하고 AI는 설명·보완 제안에 사용한다. AI가 목표 금액 누락을 PASS로 바꾸지 못한다. 상품 가격 0은 입력된 값이므로 누락과 다르며, 정상 판매 가격인지 별도 확인 의견을 줄 수 있다.

## 8. 주요 업무 흐름과 일관성

### 8.1 AI 작업과 결과의 연결

| ai_job.purpose | 성공 결과 소유 테이블 | 관계 |
| --- | --- | --- |
| ONBOARDING_DIRECTION / BRAND_LAYER / DESIGN_ITEM | choice_candidate.ai_job_id | 작업 1 : 후보 3(한 묶음) |
| PRODUCT_DESCRIPTION / FUNDING_STORY | content_revision.ai_job_id | 작업 1 : 버전 1 |
| DIAGNOSIS | diagnosis_report.ai_job_id | 작업 1 : 결과 1 + 항목 N |
| CONTENT_REVIEW | content_review.ai_job_id | 작업 1 : 검토 1 + 제안 0~3 |
| FUNDING_CHECK | funding_check_run.ai_job_id | 작업 1 : 실행 1 + 점검 항목 N |
| SNS_TOPICS | marketing_plan.ai_job_id | 작업 1 : 기획 1 + 주제 N |
| SNS_CAPTION | sns_post.ai_job_id | 작업 1 : 짧은 글 1 |
| REACTION_CLASSIFICATION | customer_feedback.classification_job_id | 작업 1 : 의견 N; 현재 분류만 참조 |

실패·대기·취소 작업에는 성공 결과 행이 없다. 의견 재분류·수정 후에는 이전 classification 작업을 현재 의견이 참조하지 않을 수 있다. 이때 이전 작업의 입력·실행 이력은 남으며, 과거 분류 결과 전체를 보존하는 기능까지 요구하지 않는다.

서버는 접수 시 관련 입력을 일관된 조회 트랜잭션으로 읽고 스냅샷을 고정한다. JSON 최소 계약은 다음과 같다. 값은 예시 구조이며 실제 창작자 사실을 채워 넣은 것이 아니다. **W1의 PRODUCT_DESCRIPTION은 API B13.5절 형식이 우선한다**: 현재 없는 `brandGuideline`·`evidence` 대신 실제로 저장되는 상품·프로필·제작 작업 값과 최신 확정 `BRAND_DOCUMENT` 결과 버전을 넣고 `inputHash`를 둔다. 아래 예시는 `brand_guideline`·`product_evidence`가 생기는 후속 목적의 구조로 보존한다.

```json
{
  "schemaVersion": 1,
  "purpose": "PRODUCT_DESCRIPTION",
  "sources": {
    "creatorProfile": {"id": "1", "version": 0, "values": {}},
    "brandGuideline": {"id": "1", "version": 0, "values": {}},
    "product": {"id": "10", "version": 0, "values": {}},
    "evidence": []
  },
  "target": {"documentId": "20", "expectedCurrentRevisionId": null},
  "options": {"language": "ko", "additionalInstruction": ""}
}
```

values에는 그때 AI에 실제 제공한 값을 넣는다. 단순 ID만 저장한 뒤 나중에 현재 상품을 다시 읽는 것은 스냅샷이 아니다. ID는 문자열, 금액은 정수의 문자열, 날짜는 ISO 형식으로 정규화해 해시 입력 규칙을 고정한다. 목적별 추가 입력은 다음과 같다.

- CONTENT_REVIEW: 원문 revisionId·title·body와 브랜드/상품 기준. **W2는 API B14.5절 형식이 우선한다**: `target`(문서·작업·상품·문서 version·원문 버전 ID), `text`(원문 버전 번호·유형·제목·본문), `sources`·`inputHash`는 B13.5와 같다(`brandGuideline`·`evidence` 없음).
- FUNDING_STORY / FUNDING_CHECK: 준비안·리워드·근거·선택한 글 버전.
- SNS_TOPICS / SNS_CAPTION: 채널·목적, 선택 주제, 확정 소개글 원문.
- REACTION_CLASSIFICATION: 의견 ID·원문·version 목록, 분류 코드 목록.

JSON의 출처 ID는 과거 입력 설명용이며 새 관계의 FK를 대체하지 않는다. 결과 저장 시 실제 FK 대상 존재 여부·상품·문서 일치와 작업 purpose를 다시 검사한다.

### 8.2 상품 소개글 생성 → 수정 → 확정

W1(API B13장, 서버 W1-1~3 구현)은 아래 흐름을 다음처럼 구체화한다: (가) 문서는 제작 작업 경로에서 작업당 하나로 준비하고(1·2단계), (나) 생성 접수는 문서 version을 바꾸지 않으며 진행 중 작업 포인터를 두지 않고, (다) 5단계의 current 이동 조건은 문서 version·current·입력 해시·작업 상품이 모두 접수 때와 같을 때이고 그 밖은 이력에만 저장하며, (라) 6단계 직접 수정은 빈 문서에서도 첫 버전을 만들 수 있고, (마) 7단계 반복 확정은 version 검사보다 먼저 판정하며, (바) 취소된 작업은 버전을 남기지 않는다. 최소 입력은 상품명과 소재·제작 방식·상품 설명 중 하나다(`features`·`care_instructions`는 쓰는 API가 없음).

1. 저장된 프로필·브랜드·상품을 조회한다. 최소 상품명과 하나 이상의 실제 설명 정보가 필요하다. 부족한 정보는 표시하고 수상·역사·효능·성분 비율을 만들어내지 않는다.
2. 문서를 준비하고 예상 current_revision_id와 문서 version을 고정한다. AI 작업을 PENDING으로 저장한다.
3. 짧은 트랜잭션에서 PENDING→RUNNING을 원자적으로 바꾼 뒤 **DB 트랜잭션을 닫고** 외부 AI를 호출한다.
4. 응답 형식·빈 본문·길이를 검사한다. 문서를 잠그고 다음 revision_no로 AI_GENERATED 버전을 만든다.
5. 요청 이후 현재 버전과 문서 version이 변하지 않았다면 current 포인터를 새 버전으로 이동한다. 변했다면 생성 결과는 새 이력으로 저장하되 current를 덮어쓰지 않고 “이전 입력으로 생성한 결과”로 알려 사용자가 선택하게 한다. 상품·브랜드·프로필이 변경된 경우도 스냅샷과 현재 버전을 비교해 오래된 입력임을 표시한다. 결과 저장과 작업 SUCCEEDED는 함께 커밋한다.
6. 직접 수정 저장은 MANUAL_EDIT 새 버전을 만들고 current를 갱신한다. confirmed 포인터는 유지한다.
7. 최종 확정은 요청한 버전이 현재 버전인지 확인한 후 해당 행의 confirmed_at과 문서의 confirmed_revision_id를 함께 설정한다. 반복 확정은 같은 결과를 반환한다.
8. 확정 뒤 추가 수정은 새 초안 버전이다. 이전 확정본은 재조회·복사 가능하며 새 글을 자동 확정하지 않는다.

문서 상태는 중복 status 컬럼 없이 계산한다: current 없음=EMPTY, current 있음·confirmed 없음=DRAFT, current=confirmed=CONFIRMED, 둘 다 있지만 다름=DRAFT_WITH_CONFIRMED_VERSION. revision_no의 최댓값이 반드시 현재 편집 버전이라고 가정하지 않는다. 늦게 도착한 AI 결과가 이력에만 저장될 수 있기 때문이다.

AI 실패·시간 초과는 FAILED와 완료 시각·정제한 오류를 기록하고 기존 글을 보존한다. 같은 idempotency_key와 같은 요청은 기존 작업을 반환하며, 같은 키의 다른 요청은 충돌로 거절한다. 실패 후 사용자가 다시 실행하면 새 키·새 작업을 만든다. 서버 중단으로 남은 RUNNING의 만료 처리는 별도 복구 로직에서 FAILED로 정리하고 늦은 응답은 저장하지 않는다. 외부 제공자 과금까지 정확히 한 번임을 보장하는 것은 아니다.

모든 목적에서 결과 저장 직전에 ai_job 행을 잠그고 여전히 RUNNING인지 확인한다. 복구 로직과 성공 저장이 경합해도 한 쪽만 상태를 확정한다. 상태를 확인하지 않고 결과만 먼저 INSERT하지 않는다. request_hash는 정규화한 호출자 요청(대상·선택 버전·옵션)에 대해 계산한다. 이미 접수한 키의 재요청은 저장된 작업을 먼저 확인하며, 그 사이 서버 원본 정보가 바뀌었다는 이유로 같은 요청을 새 작업으로 실행하지 않는다.

### 8.3 검토와 반영

검토는 항상 저장된 current 버전을 대상으로 한다. 반환된 제안은 원문·이유·대체 문장이 모두 있어야 하며 최대 3개다. 추가 자료·사실 확인 사항은 검토의 별도 필드에 저장한다.

반영은 사용자 선택 후 서버에서 수행한다. 문서를 잠그고 현재 버전이 검토 원문 버전인지 확인한다. 같지 않으면 오래된 제안을 현재 글에 그대로 치환하지 않고 재검토를 요청한다. 동일 검토의 여러 제안을 함께 선택했다면 범위 겹침을 검사하고 원문의 뒤쪽 위치부터 적용하여 REVIEW_APPLIED 버전 하나를 만든다. 제안들의 applied_revision_id와 decision을 같은 트랜잭션에서 갱신한다. 하나를 반영해 current가 바뀐 뒤 남은 과거 제안을 추가로 적용하려면 현재 버전 재검토가 필요하다.

UTF-16 위치는 검토 원문의 body 기준이다. Java·JavaScript의 문자열 위치를 같은 기준으로 맞추며 이모지·동일 문장 반복도 처리한다. 원문 부분 문자열이 original_text와 정확히 같은지 저장/반영 시 확인한다. 브라우저에서만 글자를 바꾼 뒤 서버에는 반영 결정을 기록하지 않는 구현은 완료가 아니다.

W2(API B14장, 반영 흐름은 W2-4 작업 브랜치에서 구현·develop 병합 전)는 이 흐름을 W1 상품 소개글에 다음처럼 구체화한다: (가) 검토 대상은 접수 때 문서 잠금 아래 확인한 current 버전이며 EMPTY 문서는 거절한다. (나) AI는 위치를 내지 않고 서버가 `original_text`의 원문 유일 일치로 위치를 정한다(없거나 여러 번이면 결과 전체 실패). (다) 검토 결과는 원문이 바뀐 뒤 도착해도 저장하되 문서를 바꾸지 않는다. (라) 반영은 문서 잠금 뒤 제안 잠금(ID 오름차순), 반복 반영 판정을 버전 검사보다 먼저, 근거 변경은 B13.5 `inputHash`로 판정하고, 뒤쪽 범위부터 치환한 `REVIEW_APPLIED` 한 행·current 이동·제안 결정을 한 트랜잭션으로 저장한다. (마) confirmed 포인터·과거 `confirmed_at`은 바뀌지 않고, 반영된 새 버전의 확정은 사용자의 EP-WR-10이다.

### 8.4 펀딩 점검과 보완 표시

펀딩 준비안은 목표·리워드·배송일이 비어 있어도 저장할 수 있다. 누락 정보를 진단하는 기능이므로 입력 완료 상태만 DB에 넣도록 막지 않는다. 기본 목록의 정형 점검 결과와 AI의 보완 설명을 합쳐 새 실행을 저장한다.

보완 표시만 해서는 근거가 확인되거나 필수 입력이 채워진 것으로 취급하지 않는다. 재점검 시 최신 입력으로 결과를 다시 만들고 같은 안정적 item_code의 이전 사용자 메모·표시를 이어받는다. 이전 항목이 없으면 OPEN으로 시작한다. 리워드가 삭제되면 해당 리워드의 항목은 새 실행에 나타나지 않아도 과거 실행에 남는다. 새 실행은 기본 목록 항목을 포함해야 하며 결과가 0개인 성공으로 저장하지 않는다.

### 8.5 확정본 활용과 SNS

WR-04는 사용자가 선택한 confirmed_at이 있는 버전만 복사·내보내기한다. 저장된 과거 확정본도 선택할 수 있다. 내보내기는 UTF-8 TXT를 기본 제안으로 하며 저장된 문장·줄바꿈을 바꾸지 않는다. PDF·DOCX 양식은 API/UI 요구가 확정되면 별도로 정한다. 복사/다운로드 버튼 동작마다 DB 행을 만들지 않는다.

MK-02는 확정 상품 소개글 버전과 선택 주제를 참조한다. 원본 소개글이 나중에 수정돼도 이미 생성한 SNS 글의 source_revision_id를 새 버전으로 자동 변경하지 않는다. SNS 채널 자동 게시·판매 채널 상품 등록·OAuth 연동은 이번 범위에 없다.

### 8.6 고객 반응 건수와 비율

고객 반응은 사람이 실제 관측한 수치·의견을 입력한다. AI는 의견 주제 분류만 하고 문의 수를 만들어내지 않는다. `inquiry_count=NULL`과 `0`을 화면에서도 구분한다. 문의 수와 입력한 의견 수는 서로 다른 지표다.

분류 작업 한 건은 customer_reaction 한 건에 속한 의견 묶음으로 제한한다. 서로 다른 상품의 의견을 하나의 ai_job에 섞지 않는다. 결과 저장 시 모든 대상 의견의 원문·version을 검사하고 하나라도 바뀌었으면 그 작업의 분류 반영 전체를 취소하여 FAILED로 기록한다. 사용자가 현재 의견으로 다시 요청한다.

집계 시 서버에서 `COUNT`, `GROUP BY`로 계산한다. 건수·비율 테이블을 따로 저장하지 않는다. 선택한 기간·채널·상품 범위의 **의견 총수(미분류 포함)**를 비율 분모로 사용하고 미분류를 별도 구간으로 표시한다.

| 예 | 값 |
| --- | --- |
| 전체 의견 | 10 |
| PRICE | 4 → 40% |
| DESIGN | 3 → 30% |
| PURCHASE | 1 → 10% |
| 미분류(NULL) | 2 → 20% |

의견이 0건이면 비율을 0%로 표시하고 0으로 나누지 않는다. 표시 반올림으로 합계가 100%와 조금 다를 수 있다. 문의 수가 모두 미입력이면 문의 합계를 0으로 단정하지 말고 미입력으로 반환한다. 일부만 입력됐다면 입력된 기록 수/전체 기록 수를 함께 표시한다.

### 8.7 문답 후보: 생성 → 선택 → 후보별 편집 → 확정

1. 생성 접수(D-CH-02): 루트 잠금 → 공통 AI 접수 게이트(`ai_job_acceptance_gate` 행 `FOR UPDATE`, API 4.2) → `choice_item` 잠금 → 멱등 키·version·진행 중 작업 확인 → `ai_job`(PENDING, 스냅샷에 근거·공방명·확정 브랜드 문장, `target.choiceItemId`, `expectedItemVersion`, `basisHash`, 생성 입력 해시 `inputHash`) INSERT → `pending_ai_job_id` 설정·version 증가 → 커밋. 현재 묶음·선택·확정·편집은 바꾸지 않는다.
2. 실행: 짧은 트랜잭션으로 PENDING→RUNNING 후 트랜잭션 밖에서 제공자 호출(현재 mock).
3. 결과 적용: `ai_job` 잠금(RUNNING·`cancel_requested_at IS NULL`) → 루트 → `choice_item` 잠금 → `pending_ai_job_id` 일치, `version = expectedItemVersion`, 현재 값으로 다시 계산한 생성 입력 해시 = 스냅샷 `inputHash`(세 목적 모두)를 확인 → `generation_no = MAX+1`로 후보 3행 INSERT, `current_generation_no`·`basis_hash` 갱신, `selected_candidate_id`·`approved_at`·`pending_ai_job_id`를 NULL, version 증가 → `ai_job` SUCCEEDED와 함께 커밋. 조건이 하나라도 깨지면 후보를 저장하지 않고 FAILED/SOURCE_CHANGED(취소 요청이면 CANCELLED)이며 오래된 입력의 결과를 적용하지 않는다. 이때와 제공자 오류·결과 검증 실패·복구 작업의 FAILED 전환에서도 같은 트랜잭션에서 `pending_ai_job_id`가 이 작업이면 NULL·version 증가만 한다(그래야 다음 생성 접수가 `AI_JOB_IN_PROGRESS`에 막히지 않는다).
4. 취소(D-AI-02): `ai_job` 잠금 → PENDING이면 CANCELLED·`finished_at`, RUNNING이면 `cancel_requested_at` → 루트 → 대상 항목의 `pending_ai_job_id`가 이 작업이면 NULL·version 증가.
5. 선택(D-CH-03): 현재 묶음의 후보인지 확인 → `selected_candidate_id` 변경, `approved_at` NULL. 편집문은 그대로.
6. 편집(D-CH-04): 선택한 현재 묶음 후보만 `edited_text`·`edited_at` 갱신, 항목 `approved_at` NULL·version 증가.
7. 확정(D-CH-05): 그룹의 항목을 sort_order 순으로 잠그고 선행 조건·앞 항목 확정·문장 길이 확인 → `approved_at` 설정. DIRECTION이면 출처 BRAND_FIRST_DOCUMENT, 이 확정 뒤 그룹(BRAND 7·DESIGN 5)이 모두 확정 상태이면(앞 항목 재확정 포함) 출처 BRAND_DOCUMENT·DESIGN_SYSTEM 결과를 기록한다(8.9절). 모두 한 트랜잭션.

이야기 답·보충·건너뛰기 변경(D-ST-01)은 같은 트랜잭션에서 DIRECTION `approved_at`을 NULL로 한다. 다른 항목·다른 단계 입력·이전 묶음·편집문·결과 버전은 건드리지 않는다. 근거만 바뀐 BRAND·DESIGN 후보는 `basis_hash` 비교로 stale을 표시할 뿐 지우지 않는다.

### 8.8 단계 정리와 완료 판정

- 정리 만들기(D-CP-01): 루트 잠금 → 단계 준비 확인 → 현재 입력 서명 해시 계산(API 8.4절) → 저장 해시와 같으면 그대로, 다르면 `sections`·`input_hash`·`built_at` 갱신과 `accepted_at`·`accepted_revision_id` NULL.
- 확인(D-CP-02): 루트 잠금 → 요청 해시 = 저장 해시 = 현재 해시 확인 → `accepted_at` 설정, CHECKPOINT 결과 기록(같은 본문이면 기존 revision) 후 `accepted_revision_id` 연결.
- 상태 계산: `sections IS NULL` → NOT_BUILT; 현재 해시 = `input_hash`이면 `accepted_at` 유무로 ACCEPTED/READY; 다르면 `accepted_at` 유무로 NEEDS_RECHECK/STALE.
- 완료: 다섯 단계 모두 준비 조건(API 8.2절)과 ACCEPTED. 저장하지 않으며 입력이 바뀌면 즉시 false다. 상품 변경은 루트 잠금을 쓰지 않으므로 확인 직후 상품이 바뀌어도 다음 조회에서 NEEDS_RECHECK로 드러난다(확인 결과를 덮어쓰지 않음).

### 8.9 문답 결과 버전 기록

호출 트랜잭션은 이미 문답 루트 행을 잠근 상태다(API 8.9절, 문답 쓰기 직렬화). 그 안에서 `(creator_profile_id=1, result_source)` 문서 행을 `FOR UPDATE`로 잠그고(없으면 INSERT, UNIQUE 충돌이면 롤백·재시도 가능 오류) 직전 확정 revision(confirmed 포인터)의 body와 새 body를 비교한다. 같으면 기존 revision을 결과로 쓴다. 다르면 `revision_no = MAX+1`, `source_type = COMPOSED`, `composition_version`, `confirmed_at = 현재 시각`으로 INSERT하고 current·confirmed 포인터를 함께 옮긴다. 과거 revision은 바꾸지 않는다.

- 출처마다 독립: BRAND_FIRST_DOCUMENT·BRAND_DOCUMENT·DESIGN_SYSTEM·CHECKPOINT_* 5개는 각각 다른 문서 행·버전 순번이다. 분류(`document_type`)가 같아도 버전을 공유하지 않는다.
- 그룹 결과: BRAND_DOCUMENT·DESIGN_SYSTEM은 그룹 전체가 확정 상태가 되는 모든 확정(앞 항목 재확정 포함)에서 위 비교를 한다. A → B → A는 직전 확정본과만 비교하므로 v1·v2·v3이다.
- 중복 방지: 루트 잠금이 동시 확정을 직렬화하고, 문서 행 잠금이 `MAX+1` 계산을 보호하며, `(creator_profile_id, result_source)`·`(content_document_id, revision_no)` UNIQUE가 마지막 방어선이다. 확정 요청 재전송은 항목·정리 version 검사로 거절되므로 같은 기록을 두 번 하지 않는다.

결과 목록(D-RS-01)은 결과 문서의 `confirmed_at IS NOT NULL` revision을 `confirmed_at, content_revision_id` 순으로 한 질의로 읽는다. 결과 문서는 `result_source IS NOT NULL`인 문답 결과 문서와, W2-7부터 `document_type = PRODUCT_DESCRIPTION`이고 `work_project_id IS NOT NULL`인 제작 작업의 상품 소개글이다(스키마 변경 없음, 기존 인덱스·FK 그대로). 확정 여부는 버전 자신의 `confirmed_at`만 보며 문서의 현재·확정 포인터는 보지 않는다(`latestConfirmed` 응답 값만 확정 포인터와 비교). 제작 초안(`work_project`)은 이 목록·개수에 들어가지 않는다.

### 8.10 상품 사진 업로드·교체

업로드(API D-IM-02): 멱등 키 조회 → 잠금 없는 사전 상한 검사 → 형식·크기·디코딩 검사와 파일 해시 → 새 저장 키로 파일 쓰기(트랜잭션 밖) → 트랜잭션: 상품 행 `FOR UPDATE` → version 검사 → **잠금 안에서 현재 사진 행 수 < 10 확인** → `sort_order = MAX+1`, 컷 배정 → `product_image` INSERT(멱등 키·해시)·상품 version 증가·확인 상태 초기화 → 커밋. 트랜잭션이 실패하면 쓴 파일을 지운다. 같은 상품의 업로드는 상품 행 잠금으로 직렬화되므로 동시 요청도 10장을 넘지 않는다. 같은 키 재전송은 기존 행을 돌려주고, 처리 중인 같은 키는 UNIQUE 키 잠금에서 기다린 뒤 결과를 받는다(API 3.6절).

교체(API D-IM-04): 새 파일 검사·쓰기(트랜잭션 밖) → 트랜잭션: 상품·사진 잠금, 두 version 검사 → 이전 파일의 `storage_key`·파일명·형식·크기·`uploaded_at`으로 `product_image_original` INSERT → 같은 행의 파일 컬럼·`file_replaced_at` 갱신, `check_*` FALSE, `review_approved_at`·`composition_requests`·`selected_request_no`·`cutout_requested_at` NULL, 사진·상품 version 증가 → 커밋. 현재 사진 수는 그대로다. 실패하면 롤백으로 이전 파일 연결·검수 상태가 남고 보관 행도 생기지 않으며, 새 파일은 지운다.

파일 정리: 자동 정리 작업은 `product_image`·`product_image_original` 어느 행도 참조하지 않고 만든 지 24시간이 지난 파일(실패한 업로드·교체, 정리 중 삭제 실패가 남긴 파일)만 지운다. 24시간은 처리 중인 업로드 파일을 지우지 않기 위한 여유다. 보관 원본은 행이 참조하므로 정리 대상이 아니며 1차에는 지우지 않는다(정리 정책은 후속, API U-03).

### 8.11 제작 초안

최초 저장(D-WK-02): 멱등 키 조회 → 상품 존재·숨김 확인(FOR SHARE, INSERT 커밋까지 유지) → INSERT(`step=0`, version 0). 같은 키·같은 해시는 기존 행, 다른 해시는 409. 저장(D-WK-04): 작업 행 잠금 → version 검사 → `step`이 커지면 앞 단계 필수값 검사(상품은 FOR SHARE로 읽음) → UPDATE·version 증가. 다른 탭의 늦은 저장은 version 불일치로 거절되고 화면 입력은 탭 임시 보관에 남는다. 목록은 `created_at DESC, work_project_id DESC`.

## 9. 설계 선택과 제외 범위

| 항목 | 이번 결정과 근거 |
| --- | --- |
| 회원·권한 | 사용자가 제외한 기능이므로 인증 테이블 없음 |
| 창작자 프로필 | AI가 공방·작가를 이해할 업무 정보이므로 유지 |
| 별도 workspace/tenant | 1인 전용 설치 가정에서 불필요. 다중 창작자 요구가 생기면 재설계 |
| 이미지 | SP-01 상품 사진 업로드만. MK-03 이미지 생성은 미구현 |
| 확정본 | 본문 버전을 복사 테이블로 다시 저장하지 않고 불변 revision을 참조 |
| AI 프롬프트 | 코드 템플릿 버전과 실제 입력 스냅샷 기록. 프롬프트 편집 관리자 기능 제외 |
| 근거 확인 | 사람이 입력·확인한 정보. AI 출력 자체를 검증된 사실로 자동 승인하지 않음 |
| 펀딩 | 준비·글쓰기·체크 기능. 후원자·주문·결제·정산·재고 관리 제외 |
| 마케팅 | 콘텐츠 준비와 수동 반응 기록. 자동 게시·크롤링·계정 연결 제외 |
| 디자인 | 화면 수·배치로 DB 테이블을 나누지 않음. 공방이 고른 디자인 5항목은 `choice_item`·`choice_candidate`의 데이터 |
| 문답 상태 | 프론트 `stages` 객체를 JSON 한 덩어리로 저장하지 않음. 답·항목·후보·정리를 행으로 나눠 단위별 충돌 감지·확정 해제·이력 보존 |
| 브랜드 기준 원본 | 7영역·5항목은 `choice_item`이 소유. `brand_guideline`·결과 문서에 원본을 복제하지 않고, 결과 문서는 확정 순간의 불변 사본(버전)만 가짐 |
| 완료·상태 | 완료 여부·정리 상태·대표 상품·대표 사진·stale 여부는 계산값. 영속 컬럼 없음 |
| 관리 주소 | 마지막 관리 주소·`mode`를 저장하지 않음. 완료 사용자의 루트 진입은 항상 `/work` |
| 단계 정리·요약 | 결정적 조합으로 충분하므로 `ai_job`을 만들지 않음 |
| 브라우저 자료 반입 | 1차 연동은 반입하지 않음(API 10장, U-01 결정). 반입용 컬럼·테이블을 만들지 않음. 이후 수동 반입 작업에서 멱등 키 컬럼으로 이전 ID 매핑이 가능함만 확인 |
| 교체 전 사진 원본 | `product_image_original`로 추적, 1차 자동 삭제 없음, 정리 정책 후속(API U-03 결정) |
| 결과 문서 식별 | `(creator_profile_id, result_source)` UNIQUE. `document_type`은 목록 분류. 유형만으로 유일성을 정하지 않음 |
| 기술 버전 | React/Spring Boot/Java 버전은 환경 구축에서 확정. 기존 프로젝트 버전을 자동 복제하지 않음 |

브라우저 기반 다중 익명 사용, 파일 형식 추가, 실제 판매 채널 연동 등은 현재 설계 가정을 바꾸는 요구다. 해당 기능을 추가하기 전에 ERD와 API 계약을 함께 갱신한다. 이 문서의 기본 설계 가정은 질문 대기 항목이 아니라 작업을 진행하기 위해 명시한 제안값이다.

## 10. 구현 후 검증할 시나리오

아래는 이후 개발의 검증 기준이며 **이번에 실행한 테스트 결과가 아니다.** ERD-25~48이 DEPTH 1차, ERD-49~54가 W1(API B13장), ERD-55~62가 W2(API B14장, ERD-12~15도 W2에서 확인), 나머지는 후속 기능 기준이다. 이번 산출물에는 애플리케이션·DB가 없으므로 동작 테스트 통과 수를 보고하지 않는다. (작성 당시 문장이다. W2-1에서 실행한 ERD-13·55~57·61과 ERD-60의 포인터 부분 결과는 API B14.15절에 있다. ERD-58·59·62는 W2-3·W2-4에서 확인한다.)

| ID | 검증 내용 | 기대 결과 |
| --- | --- | --- |
| ERD-01 | 프로필 ID=2 생성·같은 프로필 브랜드 중복 생성 | DB 제약으로 거절 |
| ERD-02 | 프로필·브랜드·상품 저장 후 재접속 | 저장값·사진 순서·확인 상태 유지 |
| ERD-03 | 상품 사실 정보·사진·근거 수정 | 확인 상태 초기화, 부모 version 변경 |
| ERD-04 | 정보 일부 누락 상태에서 상품·펀딩 준비안 저장 | 저장 가능, 진단에서 누락 표시 |
| ERD-05 | 소개글 생성 요청 중복 전송 | 동일 작업 반환, 중복 성공 버전 없음 |
| ERD-06 | 같은 중복 방지 키에 다른 입력 전송 | 충돌 거절 |
| ERD-07 | AI 실패·시간 초과·실행 서버 중단 | 기존 글 보존, 실패/복구 상태 구분 |
| ERD-08 | 생성 대기 중 직접 글 수정 | 늦은 결과가 현재 편집본을 덮어쓰지 않음 |
| ERD-09 | 두 탭에서 같은 문서 저장 | 버전 충돌 확인, 데이터 조용한 덮어쓰기 없음 |
| ERD-10 | 다른 문서 버전을 current/confirmed로 지정 | 복합 FK 거절 |
| ERD-11 | 확정한 글을 다시 수정 | 이전 확정본 보존, 새 초안 생성 |
| ERD-12 | 수정 후 검토 요청 | 이전 버전 아닌 현재 저장 버전 검토 |
| ERD-13 | 한 검토에 네 번째 제안 저장 | 순번 CHECK+UNIQUE로 거절 |
| ERD-14 | 오래된 제안·겹치는 제안·잘못된 위치 반영 | 원문 검증 실패, 자동 반영 안 함 |
| ERD-15 | 제안 여러 개 사용자 선택 반영 | 새 버전과 반영 결정이 함께 저장/롤백 |
| ERD-16 | 펀딩 누락 항목에 보완 표시만 함 | 누락 결과 유지; 재점검은 최신 원본 검사 |
| ERD-17 | 펀딩글과 다른 상품의 준비안 연결 | 서비스 검증 거절 |
| ERD-18 | 확정본 내보내기 | 선택 버전의 문장·줄바꿈·한글 유지 |
| ERD-19 | 미확정 소개글·다른 상품 주제로 SNS 생성 | 서비스 검증 거절 |
| ERD-20 | 문의 수 NULL과 0 저장·재조회 | 미입력/확인한 0 구분 |
| ERD-21 | 분류 요청 중 의견 원문 수정 | 오래된 분류가 새 원문에 적용되지 않음 |
| ERD-22 | 의견 0건·미분류 포함 집계 | 0 나누기 없음, 분모·미분류 명시 |
| ERD-23 | 상품·문서 숨김 및 참조 중 물리 삭제 | 과거 결과 조회 유지, FK로 잘못된 삭제 차단 |
| ERD-24 | 실제 MySQL에 마이그레이션 적용 | PK/FK/UNIQUE/CHECK/인덱스가 문서와 일치 |
| ERD-25 | 초기화 두 번 실행 | 프로필·진행·답 5·항목 13·정리 5가 한 번만 생기고 기존 입력 유지 |
| ERD-26 | 다른 항목의 후보 ID로 선택 저장 | 복합 FK 거절 |
| ERD-27 | 후보 A 편집 → B 선택 → A 재선택 | A의 `edited_text` 유지, 각 선택에서 확정 해제 |
| ERD-28 | 다시 생성 결과 적용 | 새 `generation_no` 3행, 이전 묶음·편집문 보존, 확정 결과 버전 유지 |
| ERD-29 | 생성 중 선택·편집·취소 후 늦은 결과 | 후보 미저장, 작업 FAILED/SOURCE_CHANGED 또는 CANCELLED, `pending_ai_job_id` NULL |
| ERD-30 | 같은 후보 생성 키 재전송 | `ai_job` 1행 |
| ERD-31 | 이야기 답 수정 | DIRECTION 확정 해제, START 정리 NEEDS_RECHECK, 완료 false, 다른 입력·결과 보존 |
| ERD-32 | 같은 본문으로 반복 확정·확인 | 결과 revision 추가 없음 |
| ERD-33 | 같은 프로필·같은 출처의 결과 문서 두 개 생성 시도 / 같은 분류의 다른 출처 문서 | `(creator_profile_id, result_source)` UNIQUE 거절 / 둘 다 허용 |
| ERD-34 | 사진 교체 중 DB 실패 | 새 파일 정리, 이전 파일·검수 상태 유지 |
| ERD-35 | 같은 키로 제작 작업·상품·사진 생성 재전송 | 각 1행, 다른 요청이면 409 |
| ERD-36 | 두 탭에서 같은 제작 작업 저장 | 한쪽만 커밋, 다른 쪽 version 충돌 |
| ERD-37 | 제작 초안 저장 후 결과물 목록 | 결과물 수 변화 없음 |
| ERD-38 | 출처·분류 대응이 틀린 행(예: `result_source='DESIGN_SYSTEM'`, `document_type='BRAND_DOCUMENT'`) | 행 내부 CHECK 거절 |
| ERD-39 | 브랜드 문장 A → B → A로 그룹 확정 | BRAND_DOCUMENT revision 3개, 과거 행 불변 |
| ERD-40 | 앞 항목만 고쳐 다시 확정(나머지 확정 상태) | 본문이 다르면 새 revision, 같으면 없음 |
| ERD-41 | 두 트랜잭션이 같은 출처를 동시에 기록 | 루트·문서 행 잠금으로 직렬화, 같은 `revision_no` 중복 없음 |
| ERD-42 | 다섯 단계 정리 확인 | CHECKPOINT_* 문서 5개, 각각 revision_no 1부터 |
| ERD-43 | 생성 중 근거(이야기 답·공방명) 변경 후 결과 도착(세 목적) | 후보 미저장, 현재 묶음·선택·편집·확정 유지 |
| ERD-44 | 실패·취소 뒤 다시 생성 | 새 접수 허용(`AI_JOB_IN_PROGRESS` 아님), 성공 시 `generation_no`가 빈 번호 없이 증가 |
| ERD-45 | 9장 상품에 동시 업로드 2건 | `product_image` 10행, 실패 쪽 파일 삭제 |
| ERD-46 | 10장 상품의 사진 교체 | 허용, `product_image` 10행 유지, `product_image_original` 1행 추가 |
| ERD-47 | 교체 성공 / 교체 중 DB 실패 | 보관 행·이전 키 기록, 검수·요청안 초기화 / 보관 행 없음, 이전 파일·검수 유지, 새 파일 삭제 |
| ERD-48 | 파일 정리 작업 실행 | 미참조·24시간 경과 파일만 삭제, 현재 사진·보관 원본 파일 유지 |
| ERD-49 | V8 적용(W1) | `content_document.work_project_id` NULL·UNIQUE·FK RESTRICT, 기존 문답 결과 문서 행·버전 불변, `ddl-auto=validate` 통과 |
| ERD-50 | 같은 작업으로 상품 소개글 문서 두 개 INSERT / 같은 상품의 다른 작업 | `(work_project_id)` UNIQUE 거절 / 둘 다 허용 |
| ERD-51 | 상품 소개글 확정 뒤 결과 목록·`resultHeads` | 문답 결과 문서(`result_source IS NOT NULL`)만 나오고 변화 없음 |
| ERD-52 | 상품 소개글 문서가 있는 작업 행 삭제 시도 | FK RESTRICT로 거절(삭제 기능은 없음) |
| ERD-53 | AI 초안 생성 중 직접 수정·입력 변경·확정 | 초안은 `AI_GENERATED` 이력 행만 추가, current·confirmed 불변 |
| ERD-54 | 확정한 버전을 다시 확정·확정 뒤 수정 | `confirmed_at` 불변, 새 `MANUAL_EDIT` 행 |
| ERD-55 | V9 적용(W2) | `content_review`·`content_review_suggestion` 생성, FK RESTRICT·UNIQUE·CHECK가 문서와 일치, 기존 V1~V8 행·제약 불변, `ddl-auto=validate` 통과 |
| ERD-56 | 같은 작업으로 검토 두 행 INSERT / 존재하지 않는 원문 버전 | `uq_content_review_ai_job` 거절 / FK 거절 |
| ERD-57 | `decision='PENDING'`인데 `decided_at` 있음 / 알 수 없는 decision / `sequence_no=4` / `end_offset <= start_offset` | 각각 CHECK 거절 |
| ERD-58 | 검토 결과 적용 중 예외(검토 INSERT 뒤·제안 INSERT 뒤) | 검토·제안 행 없음, 작업 RESULT_SAVE_FAILED |
| ERD-59 | 제안 반영 중 예외(버전 INSERT 뒤·포인터 UPDATE 뒤·제안 UPDATE 뒤) | 버전 행·포인터·문서 version·제안 결정 모두 롤백 |
| ERD-60 | 확정본 위에서 제안 반영 | `REVIEW_APPLIED` 행 1개, current만 이동, confirmed 포인터·`confirmed_at` 불변 |
| ERD-61 | 검토가 있는 버전·문서·작업 행 삭제 시도 | FK RESTRICT로 거절(삭제 기능 없음) |
| ERD-62 | 반영·보류·확정·직접 저장을 동시에 실행 | 문서 → 제안 잠금 순서로 직렬화, `revision_no` 중복 없음, 교착 없음(관찰) |

**W2-3-7A 실행 기록** (2026-12-03, 작업 브랜치, MySQL 8.0.44). 4.6의 공통 접수 키·미완료/빈도 한도는 두 JVM의 동시 접수에서 유지됐다. 키 UNIQUE의 실제 1062와 작업·문서·게이트의 실제 1205에서 롤백 및 기존 업무 행 보존을 확인했다. RUNNING 한도는 단일 워커에서 2개였다. 두 워커 JVM이 같은 스키마를 사용하면 동시에 3개가 RUNNING이 되는 사례를 재현했다.

4.13·4.14의 결과 적용은 동일 작업의 두 claim 중 한 번만 수행됐다. 검토는 원문 버전당 여러 건을 허용하고 작업당 1행이며, 검토별 0·1·3건의 제안에 연속 순번·UTF-16 위치·초기 결정 상태를 확인했다. 원문 수정·작업 상품 변경·확정과 접수의 양쪽 커밋 순서, 취소와 완료 순서, 순차 복구 및 ERD-58의 결과/상태 롤백을 재검증했다. EP-RV-04·05 반영을 포함하는 ERD-59·62는 해당 API 단계에서 검증한다. A-1~A-8의 상세 결과는 API.md B14.15에 있다.

**W2-3-7A-R1-2 실행 기록** (2026-12-03, 작업 브랜치, MySQL 8.0.44, 스키마 변경 없음). 4.6의 RUNNING 동시 수를 같은 DB의 모든 워커 합산으로 바꿨다. 실행 예약은 작업 행 → `creator_profile` 게이트 → RUNNING 수 → 전이 순이다. 슬롯이 없으면 행의 상태·version·`updated_at`·`started_at`을 바꾸지 않는다. 격리 MySQL에서 슬롯 부족·마지막 슬롯 경합·같은 작업 중복 예약·종료별 슬롯 반환·예약 롤백을 확인했다. 두 워커 JVM의 W1·W2·문답 교차 실행에서 RUNNING 최대 2를 확인했다. 장애·교착·지연 검증은 R1-3에 남았다. 상세는 API.md B14.15에 있다.

**W2-3-7A-R1-3 실행 기록** (2026-12-03, 작업 브랜치, MySQL 8.0.44, 스키마·제품 코드 변경 없음). 4.6의 전역 RUNNING 합산 한도를 실제 워커 JVM 두 개(W1·W2·문답 혼합, 5회 반복, 성공 응답 저장)에서 확인했다. 실행 중 취소(JVM 교차)와 자식 JVM 강제 종료 뒤 고아 RUNNING의 `WORKER_INTERRUPTED` 복구에서도 RUNNING 2를 넘지 않았다. 결과·토큰은 성공 작업에만 한 번 저장됐다(4.13·4.14 검토·제안 행, 후보·초안 행 중복 0). 실행 예약(작업 행 → 게이트)과 접수·취소·결과 반영·복구, 커밋 전 `creator_profile` 자식 INSERT의 FK 공유 잠금 사이에서 1213·예상 밖 1205는 관찰되지 않았다(관찰이며 증명 아님). 실행 예약의 실제 1205는 롤백되어 행이 바뀌지 않았다. 장애 구간에는 끊긴 클라이언트의 루프백 요청이 남아 처리 중 요청이 DB RUNNING보다 많을 수 있다. 상세는 API.md B14.15에 있다.

**W2-3-7A-R1-4 최종 기록** (2026-12-03, 작업 브랜치, MySQL 8.0.44, 스키마·제품 코드 변경 없음). 4.6의 전역 RUNNING 한도는 기존 `creator_profile` 공통 게이트를 재사용하며 새 테이블·컬럼·마이그레이션은 없다(V1~V9 그대로). 실행 예약의 잠금 순서는 `ai_job`(PENDING 행) → `creator_profile` 게이트 → RUNNING 수 일반 읽기 → 전이이고, 결과 반영·취소·복구는 게이트를 쓰지 않는다. 최종 작업 트리의 전체 회귀는 `test` 1,064 PASS·0 FAIL·1 SKIP, `integrationTest` 3회 중 1회 584 PASS·0 FAIL·7 SKIP, 2회는 이 변경과 무관한 기존 시험 `ProductDescriptionOnboardingConcurrencyMysqlTest`의 간헐 실패(583 PASS·1 FAIL·7 SKIP)였다. 원인은 미확정이어서 R1-4는 PARTIAL이며 W2-3-7A 전체 PASS로 확정하지 않았다. 처음 FAIL 기록(RUNNING 3개 재현)과 R1-2·R1-3 기록은 그대로 유지한다. 상세는 API.md B14.15에 있다.

**W2-3-7A-R1-4-R1 기록** (2026-12-03, 스키마·제품 코드 변경 없음). R1-4의 `ProductDescriptionOnboardingConcurrencyMysqlTest` 간헐 실패는 시험의 잠금 관측(시도 20회, 대기 없음)이 부하에서 요청 스레드보다 먼저 끝난 것으로 식별해 시간 기준 폴링으로 보강했다. 이 시험은 문답 루트 잠금과 EP-WR-12 준비의 잠금 순서(work 공유 → product 공유 → INSERT)·두 문서 분리를 검증하며 그 assertion과 스키마(V1~V9)는 바뀌지 않았다. 재개 뒤 단독 5회·혼합 3회·`test`·`compileJava`·`bootJar`·`integrationTest` 2회는 통과했으나 3회차가 자식 JVM 기동 지연으로 실패해(원인 미확정) R1-4-R1은 PARTIAL이고 W2-3-7A는 PASS로 확정하지 않았다. 상세는 API.md B14.15에 있다.

**W2-3-7A-R1-4-R2 기록** (2026-12-03, 스키마·제품 코드 변경 없음). R1-4-R1 ③의 자식 JVM 기동 실패는 시험 지원 코드의 실패 증거 보존을 더해 재현·진단했다: 자식은 막히지 않고 느리게 기동 중이었고(성공 43.2초, 실패 9건은 35~45초 제한 도달 전, 이 PC의 파일 호출 지연이 가장 유력하나 미확정) DB 연결·락·포트는 원인이 아니었다. 스키마(V1~V9)·데이터 계약은 바뀌지 않았다. 격리 MySQL은 `Max_used_connections` 150/151까지 올라간 적이 있어 전체 시험의 연결 여유가 1개라는 점을 위험으로 기록했다. 집중 검증이 통과하지 못해 R2는 PARTIAL이고 W2-3-7A는 PASS로 확정하지 않았다. 상세는 API.md B14.15에 있다.

**W2-3-7A-R1-4-R3 기록** (2026-12-04, 스키마·제품 코드 변경 없음). 시험용 자식 JVM 기동 제한만 35·45초에서 120초(최대 대기)로 조정했다. 스키마(V1~V9)와 데이터 계약은 바뀌지 않았다. 집중 검증 2회(각 28건)와 전체 회귀(`test` 1,064 PASS·1 SKIP, `integrationTest` 586 PASS·7 SKIP, 0 FAIL)가 통과했고 격리 스키마는 시작 초기화 행만 남았다. 이번 자식 기동은 11~25초여서 이전 제한으로도 통과했을 시간이며 호스트 지연의 원인은 미확정이다. 원래의 ‘3회 연속 전체 회귀’ 기준은 충족하지 못했고, 사용자가 조정한 기준에서만 W2-3-7A를 PASS로 본다. 상세는 API.md B14.15에 있다.

**W2-3-7B 기록** (2026-12-04, 스키마·제품 코드 변경 없음). 실제 백엔드·격리 MySQL(Flyway V1~V9)·mock 제공자로 브라우저 전체 회귀와 W2 검토 API(EP-RV-01~03, D-AI-01·02)를 확인해 PASS했다. 검토는 `content_review.ai_job_id` UNIQUE와 제안 0~3개 INSERT가 `SUCCEEDED`와 같은 트랜잭션에 커밋됨을 응답과 DB 행으로 대조했고(제안 위치 UTF-16, 응답 = DB 행), 취소·실패 작업은 검토 행을 만들지 않고, 접수 뒤 원문이 바뀌어도 검토는 저장되며 `content_document`의 현재·확정 포인터와 version, 확정본 `confirmed_at`, `content_revision` 수가 변하지 않았다. 종료 시점의 `content_review_suggestion.decision<>'PENDING'`·`REVIEW_APPLIED` 버전은 0행이다(EP-RV-04·05는 W2-4). 파생값 `sourceChanged`·`isCurrentRevision`은 저장 컬럼 없이 조회 때 계산됨을 확인했다. 검증 뒤 격리 스키마는 시작 초기화 행만 남겼다. 원인 미확정 간헐 실패 2건(모의 HTTP·문답 정리 라이브 각 1회)과 실제 BAZE 검토 실호출 미실시(W2-6)는 API.md B14.15에 기록했다.
