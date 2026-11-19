# ERD

# AX Coaching Platform — ERD

## 1. 사용 전제와 설계 범위

### 1.1 로그인 없는 서비스의 의미

- **설계 가정:** 실제 서버 연동 시 공방 한 곳·창작자 한 명이 같은 MySQL 데이터를 사용하는 전용 설치형 서비스를 전제한다. 브라우저 시연용 문답과 서버 필드·제약의 대응 범위는 [API.md 1.1절](API.md#depth-onboarding)을 참조한다. 여러 명의 서로 독립적인 익명 창작자가 동시에 가입 없이 쓰는 공개 SaaS는 아니다.
- `creator_profile`은 회원 계정이 아니라 AI 입력에 필요한 업무 프로필이다. ID=1인 한 행을 초기화하고 수정해 사용한다. `user`, 비밀번호, 이메일 인증, 로그인 세션, JWT, 권한 테이블은 만들지 않는다.
- 새로고침·재접속 후에도 DB의 공방·상품·글이 그대로 유지된다. localStorage나 브라우저 UUID를 데이터 소유권의 근거로 삼지 않는다.
- 프로필 ID는 서버가 결정한다. 프론트에서 임의의 창작자 ID를 받아 다른 사람의 자료를 선택하는 API를 만들지 않는다.
- 애플리케이션 로그인 없이 공개 인터넷에 쓰기 API를 노출하면 방문자가 같은 자료를 수정할 수 있다. 전용 기기·허용된 네트워크 등 배포 접근 범위를 별도로 정해야 한다. 이 ERD 자체가 접근 제어를 제공하지는 않는다.
- 여러 독립 창작자를 지원하기로 바뀌면 먼저 데이터 분리·재접속 식별 정책을 설계하고 이 문서를 개정한다. 지금 사용자 테이블을 선제 추가하지 않는다.

### 1.2 범위 구분

| 구분 | 기능 수 | 설계 방향 |
| --- | --- | --- |
| Must | 9 | 1차 구현. 프로필·브랜드·상품·AI 소개글/펀딩글·수정·확정·검토·진단·펀딩 점검 |
| Should | 3 | 확정본 복사/내보내기, SNS 주제와 캡션. 별도 단계로 구현 |
| Could | 1 | 고객 반응 수동 기록·AI 분류·집계. 선택 확장 |
| Won’t for now | 2 | 판매 채널 자동 등록, 홍보 이미지 생성. 현재 테이블·코드 생성 제외 |

총 **15개 Feature ID**, **필수 테이블 16개 + Should 확장 3개 + Could 확장 2개 = 21개**다. 기능 수와 테이블 수는 다르다. 한 기능이 여러 저장 구조를 사용하고, 여러 기능이 하나의 글 버전을 공유한다. WR-04 복사·파일 내보내기는 추가 테이블이 필요 없다.

위 우선순위는 후속 서버 구현에서 상품 설명글을 먼저 연결하기 위한 범위다. 현재 DEPTH 프론트는 화면·모의 동작을 독립적으로 구현한다.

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

### 1.4 DEPTH 첨부본의 저장 영향 (2026-11-19)

다음은 기존 테이블 설계와의 의미 대응이다. 메뉴·색·폰트·레이아웃은 스키마 변경 대상에서 제외한다. localStorage 키, 활성 계정·공방, 예시 초기값, 화면 패널 상태를 테이블로 옮기지 않는다. 공방 프로필은 기존 단일 ID=1을 사용한다. [화면 기준](../frontend/DESIGN.md) · [API 대응표](API.md#depth-impact)

| 저장 대상 | 기존 테이블 대응 | 추가 설계 필요 여부와 결정 사항 |
| --- | --- | --- |
| 공방·작가·문답 재개 | `creator_profile`에 작가명·분야·공방명 | 기본 정보는 수용. 선택 입력·문답 초안·확인 근거·재개 위치를 서버에 남길 범위와 기기 간 충돌은 미정 |
| 브랜드·디자인 기준 | `brand_guideline`의 말투 등 일부 필드 | 7영역·5항목별 후보/편집/확정 이력과 변경 영향 관계는 추가 설계 필요 |
| 상품과 사진 | `product`, `product_image`, `product_evidence` | 상품·사진 파일 메타데이터·근거는 수용. 가격·누적 장수, 요청안·원본 검수·파생 파일 구분과 삭제 시점은 조정 필요 |
| 제작 작업·결과·내보내기 | `content_document`, `content_revision`, `ai_job` | 기존 글 유형의 현재·확정 revision과 생성 작업은 수용. 신규 유형의 입력 스냅샷과 중간 단계, 공방 기준 버전·결과 파일 보관 여부는 미정. 브라우저 내보내기만으로 이력 테이블을 추가하지 않음 |
| 공고·제안 서류 | `funding_plan`, `funding_reward`, `funding_check_run`은 펀딩 준비용 | 외부 공고와 지원 자격·신청 상태는 별도 의미. 어떤 공고와 문서의 관계를 저장할지 결정 필요 |
| 발행·승인·문자·캘린더 | `marketing_plan`, `marketing_topic`, `sns_post`는 SNS 초안까지 | 수신 동의·예약 일정·승인 버전·실행 및 재시도 이력·잔액은 계약 없음. 실제 실행 범위 결정 후 설계 |
| 판매·고객 반응·채널·도움 | `customer_reaction`, `customer_feedback`은 수동 반응과 의견 | 주문·채널 수집·공방 문의/답변·결제 기록과 구분. 원천·보관 기간·중복 처리·집계 기준 결정 필요 |

## 2. 공통 저장 계약

### 2.1 데이터 타입과 기본값

| 항목 | 설계 기준 |
| --- | --- |
| DB | MySQL 8.4 계열을 제안 기준으로 사용. 실제 채택 버전에서 마이그레이션 검증 필요 |
| 엔진·문자셋 | InnoDB, utf8mb4. 일반 텍스트는 utf8mb4_0900_ai_ci 제안 |
| 테이블·컬럼 | 소문자 snake_case. Java 클래스 PascalCase, 필드 camelCase |
| PK / FK | signed BIGINT → Java Long. 대부분 IDENTITY/AUTO_INCREMENT; 프로필 ID만 고정 1 |
| 돈 | 원화 정수 DECIMAL → BigDecimal. float/double 사용 금지 |
| 상태 | VARCHAR + Java enum 문자열 매핑 + 명시적인 DB CHECK. enum ordinal 금지 |
| 시각 | DATETIME(6)에 UTC 저장. API에서 시간대를 명시하고 화면은 Asia/Seoul로 표시 |
| 날짜 | DATE → LocalDate. 배송 예정일·게시 날짜는 시각으로 임의 변환하지 않음 |
| 본문 | TEXT/MEDIUMTEXT, 줄바꿈 보존. 기본은 평문이며 HTML을 사실 데이터로 저장하지 않음 |
| JSON | AI 요청 당시의 비정형 스냅샷에만 사용. 상품·리워드·의견·관계는 정규 테이블 |
| NULL | 모름·미입력·미실행을 의미. 0, 빈 배열, 빈 글과 구분 |
| ID API 표현 | JavaScript 정밀도 손실 방지를 위해 BIGINT ID는 API에서 10진 문자열로 직렬화하는 계약 권장 |

상세 표의 `N`은 NOT NULL, `Y`는 NULL 허용이다. `없음`은 DB DEFAULT를 선언하지 않는다는 뜻이다. 특히 필수 시각은 서버가 설정하며, Java 초기값을 DB DEFAULT로 간주하지 않는다. `AUTO_INCREMENT`는 PK 생성 규칙이다. nullable TEXT·JSON에 임의의 빈 문자열 기본값을 넣지 않는다.

`version`이 있는 엔티티는 낙관적 잠금 대상으로 매핑하고 0 이상을 유지한다. 자식 사진·근거·리워드 변경도 해당 상품·준비안의 변경 버전에 반영한다. 각 변경과 부모 버전 증가를 같은 트랜잭션에서 수행한다. 문자열 길이는 DB와 요청 검증 양쪽에서 맞추고 본문·스냅샷 크기 상한은 API 설계에서 정한다.

### 2.2 DB와 서비스가 각각 보장할 내용

- DB: PK/FK, NOT NULL, UNIQUE, 고정 코드 집합, 비음수 수치, 행 내부 상태 조합을 보장한다.
- 서비스: 다른 테이블의 상태·상품 일치·문서 일치·확정 여부·AI 입력 검증·원문 위치 검증을 보장한다. 이런 조건을 MySQL CHECK만으로 구현했다고 주장하지 않는다.
- FK 컬럼의 NULL 여부와 상태를 함께 검사하는 조건은 상세 표 아래 `서비스 불변조건`으로 분리했다. MySQL의 FK 참조 동작과 CHECK 조합 제한을 피하기 위한 선택이며, 해당 조건은 물리 DB CHECK로 보장한다고 해석하지 않는다.
- 테이블마다 표의 FK와 아래 UNIQUE/INDEX/CHECK를 마이그레이션에 명시한다. JPA 어노테이션만 보고 운영 DB에 적용되었다고 판단하지 않는다.
- JSON은 유효한 JSON인지와 업무 스키마가 맞는지를 구분한다. AI가 준 JSON은 백엔드가 필수 키·타입·길이·허용 코드를 검증한 후 저장한다.
- 연관관계는 필요한 단방향 LAZY 조회를 우선하고, 다른 도메인의 Entity를 복제하지 않는다.

## 3. 관계 다이어그램

다이어그램은 이해를 돕는 관계 요약이다. 정확한 컬럼·선택 여부·복합 FK·삭제 동작은 4~7장을 따른다. 하나의 거대한 그림 대신 업무 관계별로 나누었다.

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

문서의 current/confirmed 포인터는 같은 문서의 버전으로 돌아가는 선택 관계이며 6.2의 복합 FK로 제한한다. 제안의 applied_result는 반영 전에는 없다. 검토당 제안 수는 0~3개다.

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

`Must` 16개는 필수 구현 범위다. `Should`/`Could` 5개는 후속 설계를 함께 제시한 것이며, 1차 작업 프롬프트에서 전체를 생성하도록 해석하지 않는다. 공통 시각·version도 아래 표에 모두 적었다. 표에 없는 user_id, role, password 등의 컬럼을 추가하지 않는다.

### 4.1. `creator_profile` — CreatorProfile

소유 도메인: `profile` · 단계: **Must**

BR-02. 회원 계정이 아닌, 이 서비스에서 사용하는 창작자·공방의 기본 정보 한 건.

| 컬럼 | MySQL 타입 | NULL | DB 기본값/생성 | 키 | 의미 |
| --- | --- | --- | --- | --- | --- |
| creator_profile_id | BIGINT | N | 없음 | PK | 고정값 1; AUTO_INCREMENT 사용 안 함 |
| creator_name | VARCHAR(100) | Y | NULL | — | 작가명 |
| workshop_name | VARCHAR(150) | Y | NULL | — | 공방명; BR-01과 BR-02가 공동 사용 |
| region | VARCHAR(150) | Y | NULL | — | 활동 지역 |
| career_description | TEXT | Y | 없음 | — | 경력 설명; 임의로 연도·수상 내역을 생성하지 않음 |
| work_field | VARCHAR(200) | Y | NULL | — | 작업 분야, 예: 전통 유기 |
| production_method | TEXT | Y | 없음 | — | 창작자 수준의 일반 제작 방식 |
| representative_works | TEXT | Y | 없음 | — | 주요 작품 설명; 상품 FK 목록을 쉼표로 저장하지 않음 |
| introduction | TEXT | Y | 없음 | — | 창작자 소개 |
| version | BIGINT | N | 0 | — | 낙관적 잠금 버전 |
| created_at | DATETIME(6) | N | 없음 | — | UTC 생성 시각 |
| updated_at | DATETIME(6) | N | 없음 | — | UTC 수정 시각 |
- 행 내부 CHECK: `creator_profile_id = 1`.

초기화 시 ID=1인 빈 프로필 한 건을 생성한다. 미입력은 NULL로 유지하여 AC-01이 누락을 진단할 수 있게 한다. 공방명은 이 테이블에만 저장하고 brand_guideline에 복제하지 않는다. 프로필을 삭제하는 사용자 기능은 만들지 않는다.

### 4.2. `brand_guideline` — BrandGuideline

소유 도메인: `profile` · 단계: **Must**

BR-01. 글의 분위기, 피할 표현, 확인된 공방 역사를 관리한다.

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

프로필 초기화와 함께 한 건을 생성한다. master_title_verified=true인 경우 타이틀과 근거가 모두 필요하다. 타이틀을 수정하면 확인 상태를 false로 되돌린다. verified_history를 저장하려면 근거 입력과 명시적인 사용자 확인을 요구한다. 미확인 역사는 이 필드에 넣지 않는다. 비어 있는 타이틀을 AI가 명장 경력으로 보충하지 않는다.

### 4.3. `product` — Product

소유 도메인: `product` · 단계: **Must**

SP-01. 유기 상품의 실제 정보와 사용자 확인 상태를 저장한다.

| 컬럼 | MySQL 타입 | NULL | DB 기본값/생성 | 키 | 의미 |
| --- | --- | --- | --- | --- | --- |
| product_id | BIGINT | N | AUTO_INCREMENT | PK | 상품 ID |
| creator_profile_id | BIGINT | N | 없음 | FK creator_profile.creator_profile_id | 소유 공방; 서버에서 1로 결정 |
| name | VARCHAR(200) | N | 없음 | — | 상품명; 공백만 입력 금지 |
| material | VARCHAR(500) | Y | NULL | — | 사용자가 입력한 소재; 성분 비율을 AI가 추정하지 않음 |
| size_description | VARCHAR(500) | Y | NULL | — | 크기·용량과 단위, 예: 지름 15 cm |
| price | DECIMAL(12,0) | Y | NULL | — | 원화 가격; NULL=미입력, 0=입력한 0원 |
| production_method | TEXT | Y | 없음 | — | 해당 상품의 제작 방식 |
| features | TEXT | Y | 없음 | — | 상품 특징·쓰임 |
| description | TEXT | Y | 없음 | — | 창작자가 입력한 사실 중심 설명; AI 글과 분리 |
| care_instructions | TEXT | Y | 없음 | — | 선택 입력하는 사용·관리 안내 |
| verification_status | VARCHAR(20) | N | ‘UNCONFIRMED’ | — | 상품 정보 확인 상태 |
| verified_at | DATETIME(6) | Y | NULL | — | 사용자가 상품 정보를 확인한 시각 |
| archived_at | DATETIME(6) | Y | NULL | — | 목록에서 숨김 처리한 시각 |
| version | BIGINT | N | 0 | — | 낙관적 잠금 버전 |
| created_at | DATETIME(6) | N | 없음 | — | UTC 생성 시각 |
| updated_at | DATETIME(6) | N | 없음 | — | UTC 수정 시각 |
- 조회 인덱스: `(creator_profile_id, archived_at, created_at, product_id)`.
- 행 내부 CHECK: `price IS NULL OR price >= 0`; `(verification_status = 'CONFIRMED' AND verified_at IS NOT NULL) OR (verification_status = 'UNCONFIRMED' AND verified_at IS NULL)`.

상품명만으로 임시 등록할 수 있고 나머지 누락은 진단 대상이다. 사실 정보·사진·근거가 바뀌면 상품 확인 상태와 verified_at을 초기화한다. 상품 확인과 글의 최종 확정은 서로 다른 상태다. 상품명은 중복을 허용한다.

### 4.4. `product_image` — ProductImage

소유 도메인: `product` · 단계: **Must**

SP-01. 상품 사진 여러 장과 표시 순서를 저장한다. 이미지 생성 기능은 포함하지 않는다.

| 컬럼 | MySQL 타입 | NULL | DB 기본값/생성 | 키 | 의미 |
| --- | --- | --- | --- | --- | --- |
| product_image_id | BIGINT | N | AUTO_INCREMENT | PK | 사진 ID |
| product_id | BIGINT | N | 없음 | FK product.product_id | 상품 |
| storage_key | VARCHAR(512) | N | 없음 | UQ | 서버가 발급한 영구 저장 키; ASCII·대소문자 구분 |
| original_filename | VARCHAR(255) | N | 없음 | — | 업로드 파일명 |
| content_type | VARCHAR(100) | N | 없음 | — | 서버가 검사한 이미지 MIME 타입 |
| byte_size | BIGINT | N | 없음 | — | 파일 크기 |
| sort_order | INT | N | 없음 | — | 상품 내 표시 순서, 0부터 |
| alt_text | VARCHAR(500) | Y | NULL | — | 사진 설명 |
| created_at | DATETIME(6) | N | 없음 | — | UTC 생성 시각 |
- UNIQUE: `(storage_key)`; `(product_id, sort_order)`.
- 행 내부 CHECK: `byte_size > 0`; `sort_order >= 0`.

정렬 순서가 가장 작은 사진을 대표 사진으로 계산한다. 대표 여부를 별도로 중복 저장하지 않는다. DB에는 이미지 바이너리나 만료되는 서명 URL을 저장하지 않는다. 파일 저장 후 DB 실패 시 미참조 파일을 정리하고, DB 참조 제거가 확정된 뒤 파일을 삭제한다.

### 4.5. `product_evidence` — ProductEvidence

소유 도메인: `product` · 단계: **Must**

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

소유 도메인: `ai` · 단계: **Must**

AI 생성·진단·검토의 요청 입력, 상태, 실패 정보를 공통 기록한다. 결과 원문은 기능별 테이블이 소유한다.

| 컬럼 | MySQL 타입 | NULL | DB 기본값/생성 | 키 | 의미 |
| --- | --- | --- | --- | --- | --- |
| ai_job_id | BIGINT | N | AUTO_INCREMENT | PK | AI 작업 ID |
| product_id | BIGINT | Y | NULL | FK product.product_id | 대상 상품; 상품 미지정 반응 분류만 NULL 허용 |
| purpose | VARCHAR(40) | N | 없음 | — | AI 작업 종류; 7장 코드 목록 |
| idempotency_key | VARCHAR(64) | N | 없음 | UQ | 요청 중복 방지 키; ASCII·대소문자 구분 |
| request_hash | CHAR(64) | N | 없음 | — | 동일 키의 다른 요청을 거절하기 위한 SHA-256 |
| input_snapshot | JSON | N | 없음 | — | 실제 전달한 입력·출처 ID·버전·확인 상태의 고정 스냅샷 |
| snapshot_schema_version | INT | N | 1 | — | 스냅샷 구조 버전 |
| prompt_version | VARCHAR(50) | N | 없음 | — | 적용한 프롬프트 템플릿 버전 |
| provider | VARCHAR(50) | N | 없음 | — | 외부 AI 제공자 식별자 |
| model_name | VARCHAR(100) | N | 없음 | — | 실제 호출 모델명; 특정 모델명 하드코딩 금지 |
| status | VARCHAR(20) | N | ‘PENDING’ | — | PENDING / RUNNING / SUCCEEDED / FAILED |
| error_code | VARCHAR(100) | Y | NULL | — | 내부에서 정제한 실패 코드 |
| error_message | VARCHAR(500) | Y | NULL | — | 비밀키·외부 원문을 제거한 실패 설명 |
| started_at | DATETIME(6) | Y | NULL | — | 실행 시작 시각 |
| finished_at | DATETIME(6) | Y | NULL | — | 성공 또는 실패 확정 시각 |
| input_tokens | BIGINT | Y | NULL | — | 제공자가 반환한 입력 토큰 수 |
| output_tokens | BIGINT | Y | NULL | — | 제공자가 반환한 출력 토큰 수 |
| version | BIGINT | N | 0 | — | 원자적 작업 상태 전환 |
| created_at | DATETIME(6) | N | 없음 | — | 요청 접수 시각 |
| updated_at | DATETIME(6) | N | 없음 | — | 상태 변경 시각 |
- UNIQUE: `(idempotency_key)`.
- 조회 인덱스: `(status, created_at, ai_job_id)`; `(product_id, purpose, created_at, ai_job_id)`.
- 행 내부 CHECK: `snapshot_schema_version >= 1`; `input_tokens IS NULL OR input_tokens >= 0`; `output_tokens IS NULL OR output_tokens >= 0`; `(status IN ('PENDING','RUNNING') AND finished_at IS NULL) OR (status IN ('SUCCEEDED','FAILED') AND finished_at IS NOT NULL)`.

한 작업은 한 목적의 결과 묶음만 생성한다. 성공 결과와 SUCCEEDED 전환을 같은 트랜잭션에 저장한다. FK만으로는 여러 결과 테이블에 동시 저장되는 것을 막을 수 없으므로 서비스에서 purpose를 확인한다. 요청 스냅샷은 접수 후 수정하지 않는다. JSON에는 비밀키·인증 토큰을 넣지 않는다.

### 4.7. `funding_plan` — FundingPlan

소유 도메인: `funding` · 단계: **Must**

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

소유 도메인: `funding` · 단계: **Must**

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

소유 도메인: `writing` · 단계: **Must**

WR-01~04. 상품 소개글·펀딩글의 문서 식별자와 현재/확정 버전 포인터.

| 컬럼 | MySQL 타입 | NULL | DB 기본값/생성 | 키 | 의미 |
| --- | --- | --- | --- | --- | --- |
| content_document_id | BIGINT | N | AUTO_INCREMENT | PK | 글 문서 ID |
| product_id | BIGINT | N | 없음 | FK product.product_id | 설명 대상 상품 |
| document_type | VARCHAR(30) | N | 없음 | — | PRODUCT_DESCRIPTION / FUNDING_STORY |
| funding_plan_id | BIGINT | Y | NULL | FK funding_plan.funding_plan_id | 펀딩글만 연결하는 준비안 |
| current_revision_id | BIGINT | Y | NULL | FK content_revision.content_revision_id | 현재 편집 기준 버전; 복합 FK 적용 |
| confirmed_revision_id | BIGINT | Y | NULL | FK content_revision.content_revision_id | 사용자가 마지막으로 확정한 버전; 복합 FK 적용 |
| archived_at | DATETIME(6) | Y | NULL | — | 숨김 처리 시각 |
| version | BIGINT | N | 0 | — | 문서 수정·확정 시 낙관적 잠금 |
| created_at | DATETIME(6) | N | 없음 | — | UTC 생성 시각 |
| updated_at | DATETIME(6) | N | 없음 | — | UTC 수정 시각 |
- 조회 인덱스: `(product_id, document_type, archived_at, updated_at, content_document_id)`.
- 서비스 불변조건(DB CHECK 아님): `(document_type = 'PRODUCT_DESCRIPTION' AND funding_plan_id IS NULL) OR (document_type = 'FUNDING_STORY' AND funding_plan_id IS NOT NULL)`.

최초 생성 요청 전후에는 current_revision_id=NULL인 빈 문서가 있을 수 있다. 생성 실패를 빈 성공 글로 저장하지 않는다. 상품당 소개글·펀딩글을 여러 개 허용한다. 펀딩 준비안의 상품과 문서 상품이 같은지는 서비스가 검사한다. 두 버전 포인터는 반드시 해당 문서의 버전만 참조하도록 6장의 복합 FK를 적용한다.

### 4.10. `content_revision` — ContentRevision

소유 도메인: `writing` · 단계: **Must**

WR-01~04. 생성·직접 수정·제안 반영 결과를 누적하는 불변 본문 버전.

| 컬럼 | MySQL 타입 | NULL | DB 기본값/생성 | 키 | 의미 |
| --- | --- | --- | --- | --- | --- |
| content_revision_id | BIGINT | N | AUTO_INCREMENT | PK | 버전 ID |
| content_document_id | BIGINT | N | 없음 | FK content_document.content_document_id | 소속 문서 |
| revision_no | INT | N | 없음 | — | 문서 내 1부터 시작하는 순번 |
| title | VARCHAR(300) | N | 없음 | — | 이 버전의 제목 |
| body | MEDIUMTEXT | N | 없음 | — | 줄바꿈을 보존한 본문 |
| source_type | VARCHAR(30) | N | 없음 | — | AI_GENERATED / MANUAL_EDIT / REVIEW_APPLIED |
| ai_job_id | BIGINT | Y | NULL | FK ai_job.ai_job_id; UQ | AI_GENERATED일 때 생성 작업 |
| confirmed_at | DATETIME(6) | Y | NULL | — | 이 버전을 사용자가 확정한 시각; 최초 확정 후 불변 |
| created_at | DATETIME(6) | N | 없음 | — | 저장 시각; 본문은 이후 변경 금지 |
- UNIQUE: `(content_document_id, revision_no)`; `(content_document_id, content_revision_id)`; `(ai_job_id)`.
- 행 내부 CHECK: `revision_no >= 1`.
- 서비스 불변조건(DB CHECK 아님): `(source_type = 'AI_GENERATED' AND ai_job_id IS NOT NULL) OR (source_type IN ('MANUAL_EDIT','REVIEW_APPLIED') AND ai_job_id IS NULL)`.

본문·제목·출처는 UPDATE하지 않고 새 버전을 INSERT한다. confirmed_at만 최초 확정 시 한 번 설정할 수 있다. MAX(revision_no)+1 계산은 문서 잠금 안에서 수행한다. 같은 문서의 동시 저장 충돌은 조용히 덮어쓰지 않고 재조회하게 한다. AI 재생성도 새 버전이며 과거 확정본은 유지한다.

### 4.11. `diagnosis_report` — DiagnosisReport

소유 도메인: `coaching` · 단계: **Must**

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

소유 도메인: `coaching` · 단계: **Must**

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

소유 도메인: `coaching` · 단계: **Must**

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

### 4.14. `content_review_suggestion` — ContentReviewSuggestion

소유 도메인: `coaching` · 단계: **Must**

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

### 4.15. `funding_check_run` — FundingCheckRun

소유 도메인: `funding` · 단계: **Must**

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

소유 도메인: `funding` · 단계: **Must**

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

소유 도메인: `marketing` · 단계: **Should**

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

소유 도메인: `marketing` · 단계: **Should**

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

소유 도메인: `marketing` · 단계: **Should**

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

소유 도메인: `marketing` · 단계: **Could**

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

소유 도메인: `marketing` · 단계: **Could**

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

## 5. 도메인 소유권과 개발 순서

| 도메인 | 소유 테이블 | 의존 관계 |
| --- | --- | --- |
| profile | creator_profile, brand_guideline | 없음 |
| product | product, product_image, product_evidence | profile |
| ai | ai_job | product; 외부 호출 공통부 |
| writing | content_document, content_revision | product, ai; 펀딩글은 funding_plan |
| coaching | diagnosis_report, diagnosis_item, content_review, content_review_suggestion | profile, product, writing, ai |
| funding | funding_plan, funding_reward, funding_check_run, funding_check_item | product, ai; 작성 후 점검은 writing |
| marketing | marketing_plan, marketing_topic, sns_post, customer_reaction, customer_feedback | product, writing, ai |

기본 패키지는 `{basePackage}.{domain}.{entity|repository|dto|service|controller}`로 제안한다. basePackage는 새 프로젝트에서 정하고 기존 `com.kkirikkiri`를 그대로 복사하지 않는다. 표의 도메인은 데이터 소유권이며 팀원 배정이나 과거 Module A/B 역할을 뜻하지 않는다.

권장 작업 순서는 다음과 같다.

1. 프로젝트 공통 설정과 프로필·브랜드·상품 저장/조회.
2. ai_job, 글 문서·버전 생성/편집/확정. 먼저 상품 소개글이 재접속 후에도 유지되는 한 흐름을 완성.
3. 공방·상품 진단, 현재 버전 검토와 사용자 선택 반영.
4. 펀딩 준비안·리워드, 펀딩글과 재점검. DB 마이그레이션상 funding_plan은 문서 FK 생성 전에 마련.
5. Should 범위인 확정본 복사/내보내기·SNS 주제·캡션.
6. Could 범위인 고객 반응 기록·분류·집계.

각 단계 안에서 기존 방식대로 Entity → Repository → DTO → Service → Controller를 구현한다. 단, 레이어 작업 범위 밖의 선행 요소가 빠졌을 때는 다른 레이어를 우회 구현하지 말고 필요한 테이블·클래스·메서드를 보고한다. writing과 funding은 서로의 서비스를 주입하는 순환 의존성을 만들지 않는다. 펀딩 정보 조회와 글 참조 확인은 좁은 조회 계약 또는 상위 작업 조정 코드로 처리한다.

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
| 상품·글 문서·펀딩 준비안 | archived_at으로 숨김. 이력·확정본 참조 유지 |
| 글 버전·검토·진단·완료된 AI 작업·펀딩 점검 | 사용자 작업 중 물리 삭제하지 않음 |
| 상품 사진 | 명시적 제거 시 메타데이터 제거 후 파일 정리. 사진 변경으로 상품 확인 상태 초기화 |
| 근거·리워드 | 수정/제거를 허용하되 기존 AI 스냅샷·점검 이력은 유지. 부모 version 변경 |
| 마케팅 결과·반응·의견 | 기본은 저장/수정 중심. 삭제 기능은 요청되기 전 추가하지 않음 |

상품·준비안을 숨긴 뒤에는 그 대상의 신규 AI 생성/확정을 막는다. 과거 결과는 읽을 수 있다. 정리·영구 삭제가 필요해지면 별도 작업에서 참조 순서와 파일 삭제를 설계한다. 특히 version의 본문을 삭제하거나 바꿔서 확정본 이력을 훼손하지 않는다.

## 7. 상태 코드와 행 내부 제약

아래 값은 제안된 v1 저장 코드다. 각 상태 컬럼은 해당 목록에 대한 `CHECK(column IN (...))`를 실제 마이그레이션에 선언한다. NULL 허용 컬럼은 미실행 상태의 NULL을 유지한다. 코드 비교는 대소문자를 구분한다.

| 사용 컬럼 | 허용 코드 | 의미 |
| --- | --- | --- |
| product / product_evidence.verification_status | UNCONFIRMED, CONFIRMED | 사람의 사실 확인 전/후 |
| product_evidence.evidence_type | MATERIAL, PROCESS, OTHER | 소재 / 제작 / 기타 근거 |
| ai_job.purpose | PRODUCT_DESCRIPTION, FUNDING_STORY, DIAGNOSIS, CONTENT_REVIEW, FUNDING_CHECK, SNS_TOPICS, SNS_CAPTION, REACTION_CLASSIFICATION | 기능별 AI 작업 |
| ai_job.status | PENDING, RUNNING, SUCCEEDED, FAILED | 접수 / 실행 / 결과 저장 완료 / 실패 |
| content_document.document_type | PRODUCT_DESCRIPTION, FUNDING_STORY | 상품 소개글 / 펀딩글 |
| content_revision.source_type | AI_GENERATED, MANUAL_EDIT, REVIEW_APPLIED | AI 생성 / 직접 수정 / 제안 반영 |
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
| PRODUCT_DESCRIPTION / FUNDING_STORY | content_revision.ai_job_id | 작업 1 : 버전 1 |
| DIAGNOSIS | diagnosis_report.ai_job_id | 작업 1 : 결과 1 + 항목 N |
| CONTENT_REVIEW | content_review.ai_job_id | 작업 1 : 검토 1 + 제안 0~3 |
| FUNDING_CHECK | funding_check_run.ai_job_id | 작업 1 : 실행 1 + 점검 항목 N |
| SNS_TOPICS | marketing_plan.ai_job_id | 작업 1 : 기획 1 + 주제 N |
| SNS_CAPTION | sns_post.ai_job_id | 작업 1 : 짧은 글 1 |
| REACTION_CLASSIFICATION | customer_feedback.classification_job_id | 작업 1 : 의견 N; 현재 분류만 참조 |

실패·대기 작업에는 성공 결과 행이 없다. 의견 재분류·수정 후에는 이전 classification 작업을 현재 의견이 참조하지 않을 수 있다. 이때 이전 작업의 입력·실행 이력은 남으며, 과거 분류 결과 전체를 보존하는 기능까지 요구하지 않는다.

서버는 접수 시 관련 입력을 일관된 조회 트랜잭션으로 읽고 스냅샷을 고정한다. JSON 최소 계약은 다음과 같다. 값은 예시 구조이며 실제 창작자 사실을 채워 넣은 것이 아니다.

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

- CONTENT_REVIEW: 원문 revisionId·title·body와 브랜드/상품 기준.
- FUNDING_STORY / FUNDING_CHECK: 준비안·리워드·근거·선택한 글 버전.
- SNS_TOPICS / SNS_CAPTION: 채널·목적, 선택 주제, 확정 소개글 원문.
- REACTION_CLASSIFICATION: 의견 ID·원문·version 목록, 분류 코드 목록.

JSON의 출처 ID는 과거 입력 설명용이며 새 관계의 FK를 대체하지 않는다. 결과 저장 시 실제 FK 대상 존재 여부·상품·문서 일치와 작업 purpose를 다시 검사한다.

### 8.2 상품 소개글 생성 → 수정 → 확정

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
| 디자인 | 디자인 결과가 나오면 DESIGN.md에서 정의. 화면 수·배치로 DB 테이블을 나누지 않음 |
| 기술 버전 | React/Spring Boot/Java 버전은 환경 구축에서 확정. 기존 프로젝트 버전을 자동 복제하지 않음 |

브라우저 기반 다중 익명 사용, 파일 형식 추가, 실제 판매 채널 연동 등은 현재 설계 가정을 바꾸는 요구다. 해당 기능을 추가하기 전에 ERD와 API 계약을 함께 갱신한다. 이 문서의 기본 설계 가정은 질문 대기 항목이 아니라 작업을 진행하기 위해 명시한 제안값이다.

## 10. 구현 후 검증할 시나리오

아래는 이후 개발의 검증 기준이며 **이번에 실행한 테스트 결과가 아니다.** 이번 산출물에는 애플리케이션·DB가 없으므로 동작 테스트 통과 수를 보고하지 않는다.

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
