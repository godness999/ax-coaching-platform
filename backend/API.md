# AX Coaching Platform — API 명세

작성일: 2026-11-03 · 상태: 초기 구현 계약(구현·배포 완료 문서 아님)

기준: [현재 Notion ERD](https://app.notion.com/p/e614a210fea68313be35017e061f2bdb). 확인한 페이지 마지막 수정 시각은 **2026-11-03 23:03:07 Asia/Seoul**이다. 페이지 본문 전체를 읽었으며, 첨부 파일 블록 대신 ERD 내용이 본문으로 제공되어 그 내용을 기준으로 작성했다. 이전 대화의 API.md를 재사용하거나 ERD를 변경하지 않았다.

ERD의 21개 테이블과 15개 Feature ID를 기준으로 한다. 이 문서에서 새로 구체화한 URL·DTO·길이 상한·비동기 처리·오류 코드는 **API 구현을 위한 설계 결정**이다. ERD의 테이블이나 컬럼을 추가한 것이 아니다. 작업 전에 현재 프로젝트 코드, ERD.md, 적용되는 AGENTS.md를 함께 확인한다.

## 1. 서비스 범위와 기본 규칙

- 공방 한 곳·창작자 한 명의 전용 서비스. 회원가입·로그인·JWT·관리자·권한 API는 없다. 서버가 creatorProfileId="1"을 사용한다.
- React/JavaScript 프론트, Java/Spring Boot 백엔드, MySQL 저장을 전제한다. 저장 완료는 DB 커밋 성공이며 localStorage 저장을 서버 저장으로 대신하지 않는다.
- 기준 경로는 `/api`. 아래 엔드포인트 표의 경로 앞에 붙인다. 로컬 실행 주소는 환경 설정에서 정하며 이 문서가 포트 번호를 강제하지 않는다.
- Must: BR-01/02, SP-01, AC-01/02, WR-01/02/03, FD-01. Should: WR-04, MK-01/02. Could: MK-04.
- SP-02 판매 채널 자동 등록, MK-03 홍보 이미지 생성은 제외. OAuth, 판매자 계정, 자동 게시, 후원·결제·재고·이미지 생성 API를 만들지 않는다.
- 로그인 부재가 쓰기 API의 무제한 공개를 의미하지 않는다. 배포 접근 범위는 전용 기기·허용 네트워크 등에서 정한다. 이 명세에 사용자 인증 기능을 임의 추가하지 않는다.
- 확장 단계 미구현 API를 성공 더미 데이터로 응답하지 않는다. 미구현 라우트는 등록하지 않고 404를 반환한다.

<a id="depth-onboarding"></a>

### 1.1 DEPTH 온보딩과 서버 계약의 대응 범위

| 항목 | 현재 React 문답과 후속 서버 계약 |
| --- | --- |
| 작가·공방 | 필수 `artistName`(작가명·호칭)과 `workField`(작업 분야), 선택 `brandName`(공방·브랜드명)은 의미상 CreatorProfile의 `creatorName`, `workField`, `workshopName`에 각각 대응한다. DB 컬럼은 `creator_profile.creator_name`, `work_field`, `workshop_name`이다. 참고 링크·계정명(`reference`)의 서버 저장 위치는 미정이다. |
| 중간 상태·확정 결과 | 기존 계약은 프로필·상품 정보와 BrandGuideline의 말투 등 의미가 맞는 개별 값을 저장·조회할 수 있다. 브랜드 7영역·디자인 5항목의 확정 결과 전체나 후보별 선택·편집, 다섯 단계의 정리 확인, 마지막 문답·관리 위치를 저장해 그대로 복원하는 계약은 없다. 확정 결과와 중간 상태 중 어디까지 서버에 보관할지는 별도 결정한다. |
| 상품 가격 | 문답 기본 정보에서 다음으로 가려면 상품명·소재·양의 정수 가격이 필요하다. 0원·미입력은 진행할 수 없고 직접 입력에는 명시적 상한이 없다(가격 슬라이더만 300,000원까지). 서버 ProductCreate는 상품명(`name`)만 필수다. `price`는 생략·null(미입력) 또는 0~999,999,999,999원의 정수 10진 문자열을 허용하며, DB는 DECIMAL(12,0)이다. |
| 상품 사진 | React는 사진 없이 진행할 수 있고 파일 선택 한 번에 최대 5장을 받는다. 다시 선택하면 기존 사진에 추가하며 상품당 누적 10장 제한은 적용하지 않는다. 서버 업로드 계약(EP-IM-02)은 요청당 파일 1개, 상품당 누적 최대 10개다. |

<a id="depth-impact"></a>

### 1.2 관리 화면과 후속 API의 대응

2026-11-19 첨부본은 화면·모의 행동의 기준이다. 아래 대응은 향후 서버 연결을 위한 영향 분석이다. 1절과 12절의 우선순위·제외 범위는 기존 서버 계약에 적용한다. 메뉴·폰트·레이아웃 변경에는 API가 필요하지 않다. 계약이 없는 화면은 프론트에서 모의 구현할 수 있다. [화면 기준](../frontend/DESIGN.md) · [저장 구조](ERD.md#depth-storage)

| 화면·행동 | 기존 API 대응 | 부족한 계약 | 실제 연결 전 결정 |
| --- | --- | --- | --- |
| 문답·집중 작업 이어하기 | EP-PF-01/02로 프로필 조회·수정 | 단계·건너뛴 답·후보별 초안·정리 확인·재개 위치 | 기기 간 복원 범위, 구버전 브라우저 데이터 반입과 충돌 처리 |
| 공방 보드·브랜드/디자인 편집·이력 | EP-BR-01/02의 개별 지침 필드 | 7영역·5항목별 후보와 확정 버전, 변경 영향·복원 | 버전 단위와 재확인 대상, 과거 견본 재현 기준 |
| 상품·사진 준비 | EP-PD, EP-IM, EP-EV의 기본 정보·원본·근거 | 사진 요청안·후보·검수 결과, 문답 가격·사진 제한 차이(1.1절) | 임시 저장과 완료 검증 구분, 다중 파일 일부 실패, 원본 수명 |
| 제작·기회 서류·결과물 내보내기 | EP-WR-01~11의 상품 소개글·펀딩글 생성/편집/확정·TXT, EP-AI-01 작업 조회, EP-FD 펀딩 점검 | 다른 제작 유형·공고·사업계획서·IR·복합 결과 목록, 형식별 산출물 | 문서 유형과 원본 상품·브랜드 버전 참조, 브라우저 생성과 서버 보관 범위 |
| 발행·문자·승인함·일정 | EP-MK의 SNS 주제와 캡션 초안 | 수신 동의, 승인 버전·예약·전송 결과·충전 | 승인 무효화, 발송 중복 방지와 취소·실패 정책 |
| 판매·채널·보고서 | EP-CR의 게시물 반응·고객 의견·집계 | 실제 주문·매출 원천, 채널 연결·수집, 판매 목표 집계·문의 처리 | 수집 권한, 기간·단위·중복 기준과 보관 범위 |
| 공방 설정·도움 | EP-PF의 공방 프로필 | 이용 요금·지원 자격·문의 답변 | 실제 제공 범위와 자료 보존. 예시 계정 식별자를 인증 계약으로 사용하지 않음 |

## 2. 공통 요청·응답 계약

### 2.1 자료형과 필드 이름

| 항목 | 계약 |
| --- | --- |
| JSON | UTF-8, application/json. 필드명 camelCase, enum은 대문자 문자열 |
| PK/FK 및 version | 숫자가 아닌 10진 문자열. ID는 1~9223372036854775807, version은 0~9223372036854775807. 선행 0·부호·소수·지수 표기 금지 |
| 금액 | 원화 정수의 10진 문자열. product.price는 "0" 허용, reward.price와 targetAmount는 1 이상. null은 미입력 |
| 정수 수치 | revisionNo, sortOrder, sequenceNo, inquiryCount 등은 JSON integer. inquiryCount는 0~2147483647 |
| 토큰 수 | BIGINT이므로 10진 문자열 또는 null. 제공자가 반환하지 않으면 null |
| 시각 | UTC ISO 8601, 예: `2026-11-03T14:10:00.000000Z`. createdAt 등 서버 시각은 요청에서 받지 않음 |
| 날짜 | `YYYY-MM-DD`. publishedOn·expectedShippingDate는 시각으로 바꾸지 않음 |
| NULL / 빈 문자열 | nullable 사실 필드는 null로 비움. 입력을 받는 nullable 일반 텍스트는 공백만 있으면 null로 정규화. 필수 문자열은 공백만 있으면 422 |
| 본문 | body/generatedBody/opinionText 및 원문·대체 문장은 평문. 의미 있는 앞뒤 공백·줄바꿈을 저장/조회/내보내기 사이에서 임의 제거하지 않음. 공백만 있는 본문은 거절 |
| Boolean | true/false만 허용. "true", 0, 1로 대체하지 않음 |

요청에 허용하지 않은 필드, 읽기 전용 필드, 중복 JSON 키는 400 INVALID_REQUEST로 거절한다. 클라이언트가 id, creatorProfileId, sourceType, aiJobId, status, confirmedAt, version 등을 임의 지정해 저장하지 못한다. 단, 명시적으로 받은 참조 ID와 expectedVersion은 해당 DTO 계약을 따른다.

PATCH에서 **생략=유지, null=nullable 필드 비우기**다. expectedVersion만 보내는 빈 변경은 422 EMPTY_PATCH. 최종 병합 상태를 검증한다. POST의 선택 필드는 생략 시 표에 명시한 기본값을 사용하고, 지정하지 않았다면 null이다. 의미가 달라지는 자동 기본 금액/날짜/사실을 채우지 않는다.

### 2.2 길이·크기 상한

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

### 2.3 성공 envelope

모든 일반 JSON 성공 응답은 다음 구조다. 엔드포인트의 “응답”은 이 envelope의 data 타입이다.

```json
{
  "data": {"productId": "10", "name": "유기 그릇", "version": "0"},
  "meta": {"requestId": "req_01J_EXAMPLE"}
}
```

위 data는 envelope 설명을 위한 축약 예시다. 실제 응답은 6장의 해당 DTO 필드를 모두 포함한다. nullable 필드는 null로 내려보내고 빠뜨리지 않는다. 201은 Location 헤더에 만들어진 자원의 `/api/...` 경로를 포함한다. 202의 Location은 `/api/ai-jobs/{jobId}`다. 이미지 파일과 TXT 다운로드는 envelope를 사용하지 않는다. 쓰기 응답에는 변경 후 version을 반환한다.

### 2.4 목록과 검색

`ListQuery`: page 기본 0(0 이상), size 기본 20(1~100). 목록의 정렬은 각 엔드포인트에 고정한다. 임의 sort 필드는 받지 않는다. 동일 정렬값은 ID로 순서를 고정한다. 예시 Page<T>:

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

### 2.5 오류 envelope와 상태 코드

```json
{
  "error": {
    "code": "VERSION_CONFLICT",
    "message": "다른 변경이 저장되었습니다. 최신 내용을 확인해 주세요.",
    "fieldErrors": [],
    "details": {"resourceType": "PRODUCT", "resourceId": "10", "currentVersion": "6"}
  },
  "meta": {"requestId": "req_error_example"}
}
```

fieldErrors 항목은 `{ "field": "price", "code": "OUT_OF_RANGE", "message": "0 이상의 원화 정수를 입력해 주세요." }`다. 원본 SQL·스택·파일 저장 키·외부 AI 오류 원문·비밀키를 응답하지 않는다. fieldErrors는 해당 없으면 [], details는 해당 없으면 {}다.

| HTTP | code | 상황 |
| --- | --- | --- |
| 400 | INVALID_REQUEST | 파싱 실패·자료형 오류·알 수 없는 필드·중복 JSON 키·잘못된 ID/날짜 형식 |
| 404 | RESOURCE_NOT_FOUND | 실제 자원 없음·부모/자식 관계 불일치 |
| 409 | VERSION_CONFLICT | 낙관적 잠금 실패, expectedVersion 불일치 |
| 409 | CURRENT_REVISION_CHANGED | 요청한 원문 버전이 현재 버전과 다름 |
| 409 | IDEMPOTENCY_KEY_REUSED | 같은 키로 다른 호출자 요청 전송 |
| 409 | RESOURCE_ARCHIVED, DOCUMENT_EMPTY | 숨김으로 쓰기 금지·아직 본문 없는 글 |
| 409 | SUGGESTION_ALREADY_APPLIED, CHECK_RUN_NOT_LATEST | 허용하지 않은 제안 상태·과거 점검 수정 |
| 409 | REVIEW_SOURCE_CHANGED, IMAGE_SET_MISMATCH, REWARD_SET_MISMATCH | 검토 원본 조건 변경·전체 목록 재정렬 경합 |
| 413 | FILE_TOO_LARGE, REQUEST_TOO_LARGE | 파일 또는 요청 크기 초과 |
| 415 | UNSUPPORTED_MEDIA_TYPE | JSON/multipart 요구 불일치·허용하지 않은 이미지 종류 |
| 422 | VALIDATION_FAILED, EMPTY_PATCH, INVALID_FILTER_REFERENCE | 범위·필수값·최종 병합 상태 오류 |
| 422 | INSUFFICIENT_INPUT, INPUT_TOO_LARGE | 생성 최소 정보 부족·AI 입력 상한 초과 |
| 422 | HISTORY_CONFIRMATION_REQUIRED, EVIDENCE_REQUIRED | 역사 확인/근거 누락 |
| 422 | INVALID_IMAGE, IMAGE_LIMIT_EXCEEDED | 손상 이미지·해상도·개수 제한 |
| 422 | REVISION_NOT_CONFIRMED, REVISION_NOT_AI_GENERATED | 선택 버전의 자격 불일치 |
| 422 | FUNDING_PLAN_MISMATCH, FUNDING_DOCUMENT_MISMATCH | 준비안/상품/펀딩글 관계 불일치 |
| 422 | TOPIC_NOT_SELECTED, SOURCE_PRODUCT_MISMATCH, SOURCE_CHANNEL_MISMATCH, SOURCE_NOT_PRODUCT_DESCRIPTION | SNS/반응 출처 조건 불일치 |
| 422 | SUGGESTION_RANGE_INVALID | 원문 위치·겹치는 범위 불일치 |
| 429 | AI_RATE_LIMITED | AI 요청 제한; Retry-After(초) 제공 |
| 503 | AI_NOT_CONFIGURED, AI_QUEUE_FULL, INITIALIZATION_REQUIRED, SERVICE_UNAVAILABLE | AI 설정/대기 한도/초기 데이터/일시 장애 |
| 500 | INTERNAL_ERROR | 예상하지 못한 서버 오류 |

어떤 성공 단계에서도 아직 구현하지 않은 인증을 가정한 401을 요구하지 않는다. 네트워크 접근 제한은 배포 계층 계약이다. 업무 규칙을 미충족한 유효 JSON은 422, 최신 상태와 충돌한 요청은 409로 구분한다.

### 2.6 동시 수정, 숨김, 재시도

version은 모두 문자열이다. 변경 요청은 DTO의 expectedVersion을 확인한다. 실제 바뀌면 version이 증가하고, 완전히 같은 상태의 no-op은 증가하지 않는다. 특별히 명시한 반복 확정/숨김/반영 외에는 **버전 검사를 no-op보다 먼저** 한다.

사진에는 자체 version이 없으므로 상품 expectedProductVersion을 사용한다. 근거는 expectedVersion과 expectedProductVersion, 리워드는 expectedVersion과 expectedPlanVersion을 함께 검사한다. 자식 상태와 부모 확인 상태·version 변경은 한 트랜잭션이다. 입력 불일치를 발견하면 일부만 저장하지 않는다.

DELETE는 요청 본문 없이 표에 지정된 version query를 필수로 받는다. 삭제 후 재요청은 404이며 클라이언트는 재조회로 상태를 동기화한다. 일반 POST에는 영구 멱등 키 저장 구조가 없으므로 응답 유실 시 자동 무한 재시도하지 않는다. 버전 저장·제안 반영은 원문/version 검사와 명시한 반복 규칙으로 중복 반영을 막는다.

숨김 상품·준비안·문서와 그 하위 자료는 읽을 수 있지만 신규 쓰기·AI 생성·확정은 거절한다. 이미 진행 중인 AI의 결과 저장 시에도 대상의 숨김 상태를 다시 확인하고 숨겨졌으면 FAILED/TARGET_ARCHIVED로 종료한다. 다른 자원의 쓰기를 막기 위해 기존 이력을 삭제하거나 FK 검사를 끄지 않는다.

## 3. AI 비동기 공통 계약

### 3.1 요청과 중복 방지

모든 AI 생성/진단/검토/점검/분류 POST는 `Idempotency-Key` 헤더를 필수로 받는다. 16~64자의 `[A-Za-z0-9_-]`, 대소문자를 구분하며 UUID 문자열도 허용한다. 누락/형식 오류는 400 INVALID_REQUEST. 클라이언트는 한 번의 사용자 실행에 한 키를 만들고 네트워크 재시도에는 같은 키를 사용한다.

서버는 `(HTTP method, 정규 경로, 정규화한 요청 JSON)`으로 requestHash를 계산한다. 키는 ai_job 전체에서 UNIQUE다. 같은 키·같은 요청이면 최신 DB 사실을 다시 읽어 새 작업을 만들지 않고 **기존 작업을 202로 반환**한다. 이미 SUCCEEDED/FAILED인 작업도 같은 키의 POST 응답은 202이며 status에 실제 상태를 담는다. Location으로 조회한다. 같은 키의 다른 요청은 409다.

중복 키 확인은 새 작업의 버전·현재 포인터 검증/요청 제한보다 먼저 수행하여 정상 재시도가 새 충돌로 바뀌지 않게 한다. 단, 요청 파싱·형식 검증은 먼저다. 실패 후 사용자가 “다시 생성”을 선택하면 새 키로 현재 version과 원문을 보내 별도 작업을 만든다. 범용 `/ai/generate`에 임의 프롬프트·모델을 전달하는 API는 만들지 않는다.

```json
{
  "data": {
    "aiJobId": "501",
    "purpose": "PRODUCT_DESCRIPTION",
    "status": "PENDING",
    "statusUrl": "/api/ai-jobs/501",
    "pollAfterMs": 2000,
    "replayed": false
  },
  "meta": {"requestId": "req_ai_example"}
}
```

AiJobAccepted는 위 6개 필드가 항상 있다. replayed는 중복 접수 응답에서 true다. PENDING/RUNNING일 때 pollAfterMs=2000, 종료 상태면 0. 프론트는 종료까지 2초 간격으로 조회하고 화면 이탈 시 폴링을 중단한다. 폴링 중단은 작업 취소가 아니다. SSE·WebSocket·작업 취소 기능은 없다.

### 3.2 작업 상태와 결과 저장

PENDING → RUNNING → SUCCEEDED 또는 FAILED. PENDING도 실행 전 거절·만료로 FAILED가 될 수 있다. 종료 상태를 다시 RUNNING으로 되돌리지 않는다.

짧은 DB 트랜잭션으로 입력 스냅샷을 고정한 후 트랜잭션 밖에서 외부 API를 호출한다. 완료 시 ai_job과 대상 업무 행을 잠그고 RUNNING인지, 실제 FK·상품·문서·상태가 여전히 유효한지 확인한다. 검증된 결과와 SUCCEEDED를 함께 커밋한다. DB 커밋 실패를 성공으로 응답하지 않는다.

기본 운영값 제안: 한 설치에서 RUNNING 2개, 대기 포함 미완료 작업 10개, 신규 작업 60초에 5개, 외부 호출 제한 90초, 실행 중단 복구 기준 RUNNING 180초, 미실행 PENDING 300초. API.md의 초기 설정값이며 환경변수로 관리한다. 같은 키 재조회는 새 요청 제한 건수에 포함하지 않는다. DB 작업 예약/잠금으로 다중 워커가 중복 실행하지 않도록 하며 외부 호출 자동 재시도는 기본 0회다. 클라이언트 제한만으로 보호하지 않는다.

| job.errorCode | 의미 |
| --- | --- |
| PROVIDER_TIMEOUT, PROVIDER_RATE_LIMITED, PROVIDER_UNAVAILABLE | 외부 호출 시간 초과·제한·장애 |
| INVALID_AI_OUTPUT | 형식·길이·허용 코드·원문 위치 검증 실패 |
| SOURCE_CHANGED | 분류 등 원본 변경으로 결과 반영 불가 |
| TARGET_ARCHIVED, TARGET_NOT_FOUND | 실행 중 대상 숨김/제거 |
| WORKER_INTERRUPTED, QUEUE_EXPIRED | 서버 중단 복구·미실행 만료 |
| RESULT_SAVE_FAILED | 결과 저장 실패가 확인되어 정리된 작업 |

저장 실패 시 재시도 가능한 짧은 상태 정리 트랜잭션으로 FAILED를 기록한다. DB 자체가 장애라면 복구 전까지 즉시 FAILED 기록을 보장할 수 없고 이후 중단 복구가 처리한다. 외부 AI 호출 과금까지 정확히 한 번임을 보장하지 않는다.

### 3.3 결과 링크와 변경 감지

| purpose | result.type | result.resourceIds | result.url |
| --- | --- | --- | --- |
| PRODUCT_DESCRIPTION / FUNDING_STORY | CONTENT_REVISION | contentDocumentId, contentRevisionId | /api/documents/{documentId}/revisions/{revisionId} |
| DIAGNOSIS | DIAGNOSIS | diagnosisReportId | /api/diagnoses/{diagnosisId} |
| CONTENT_REVIEW | CONTENT_REVIEW | contentReviewId | /api/reviews/{reviewId} |
| FUNDING_CHECK | FUNDING_CHECK | fundingCheckRunId | /api/funding-checks/{checkId} |
| SNS_TOPICS | MARKETING_PLAN | marketingPlanId | /api/marketing-plans/{marketingPlanId} |
| SNS_CAPTION | SNS_POST | snsPostId | /api/sns-posts/{snsPostId} |
| REACTION_CLASSIFICATION | FEEDBACK_CLASSIFICATION | customerReactionId, customerFeedbackIds 배열 | /api/customer-reactions/{reactionId}/feedback |

표의 resourceIds 값은 ID 문자열이며 customerFeedbackIds만 문자열 배열이다. 성공 결과 링크는 ai_job.purpose와 실제 결과 관계로 만든다. 분류 작업의 대상 ID 목록은 고정 입력 스냅샷에서 가져오므로 나중에 의견이 수정돼도 해당 작업의 대상 식별은 가능하다. 과거 분류 결과 전체 보존 API는 없다.

sourceChanged는 해당 작업의 입력 스냅샷과 현재 원본 값/버전을 비교한 **조회 시점의 파생값**이다. 작업이 성공할 당시의 과거 화면 상태를 저장한 값이 아니다. 신규 DB 컬럼을 만들지 않는다. 작업 종류에 맞게 프로필·브랜드·상품·근거·준비안·리워드·의견을 비교하며 삭제된 입력도 변경으로 본다. generated 글의 현재 선택 여부는 ContentRevision.isCurrent로 별도 표시한다.

글 생성 중 직접 수정되면 새 AI 버전은 이력에 저장하되 current를 덮어쓰지 않는다. 사용자가 WR-09로 선택할 수 있다. 상품/브랜드가 생성 중 바뀌었다면 저장 당시 입력을 유지하고 sourceChanged로 알린다. 검토·진단은 과거 결과로 보존하되 현재 자료와 다르다는 표시를 한다. 분류는 하나의 의견만 바뀌어도 묶음 전체를 적용하지 않는다.

## 4. 엔드포인트 목록

다음 목록과 5장 상세는 같은 계약이다. EP-로 시작하는 번호는 엔드포인트 ID이며, Feature ID(예: WR-04)와 별개다. 경로 변수는 모두 ID 문자열이며 기본 경로 `/api`을 생략했다. 정적인 `/customer-reactions/analytics` 경로가 `{reactionId}`로 파싱되지 않도록 라우트를 구분한다.

| ID | Method | 경로 | 기능 | 단계 | 성공 |
| --- | --- | --- | --- | --- | --- |
| EP-PF-01 | GET | `/creator-profile` | 창작자 프로필 조회 | Must | 200 |
| EP-PF-02 | PATCH | `/creator-profile` | 창작자 프로필 수정 | Must | 200 |
| EP-BR-01 | GET | `/brand-guideline` | 브랜드 기준 조회 | Must | 200 |
| EP-BR-02 | PATCH | `/brand-guideline` | 브랜드 기준 수정 | Must | 200 |
| EP-BR-03 | PUT | `/brand-guideline/master-title-verification` | 명장 타이틀 확인·해제 | Must | 200 |
| EP-PD-01 | GET | `/products` | 상품 목록 | Must | 200 |
| EP-PD-02 | POST | `/products` | 상품 등록 | Must | 201 |
| EP-PD-03 | GET | `/products/{productId}` | 상품 상세 | Must | 200 |
| EP-PD-04 | PATCH | `/products/{productId}` | 상품 정보 수정 | Must | 200 |
| EP-PD-05 | PUT | `/products/{productId}/verification` | 상품 정보 확인·해제 | Must | 200 |
| EP-PD-06 | POST | `/products/{productId}/archive` | 상품 숨김 | Must | 200 |
| EP-IM-01 | GET | `/products/{productId}/images` | 상품 사진 목록 | Must | 200 |
| EP-IM-02 | POST | `/products/{productId}/images` | 상품 사진 업로드 | Must | 201 |
| EP-IM-03 | GET | `/products/{productId}/images/{imageId}/file` | 사진 파일 읽기 | Must | 200 |
| EP-IM-04 | PUT | `/products/{productId}/images/order` | 사진 순서 변경 | Must | 200 |
| EP-IM-05 | DELETE | `/products/{productId}/images/{imageId}` | 사진 제거 | Must | 200 |
| EP-EV-01 | GET | `/products/{productId}/evidence` | 상품 근거 목록 | Must | 200 |
| EP-EV-02 | POST | `/products/{productId}/evidence` | 상품 근거 등록 | Must | 201 |
| EP-EV-03 | PATCH | `/products/{productId}/evidence/{evidenceId}` | 상품 근거 수정 | Must | 200 |
| EP-EV-04 | PUT | `/products/{productId}/evidence/{evidenceId}/verification` | 상품 근거 확인·해제 | Must | 200 |
| EP-EV-05 | DELETE | `/products/{productId}/evidence/{evidenceId}` | 상품 근거 제거 | Must | 200 |
| EP-AI-01 | GET | `/ai-jobs/{jobId}` | AI 작업 상태 조회 | Must | 200 |
| EP-WR-01 | POST | `/products/{productId}/documents` | 글 문서 만들기 | Must | 201 |
| EP-WR-02 | GET | `/products/{productId}/documents` | 상품의 글 목록 | Must | 200 |
| EP-WR-03 | GET | `/documents/{documentId}` | 글 문서 상세 | Must | 200 |
| EP-WR-04 | POST | `/documents/{documentId}/archive` | 글 문서 숨김 | Must | 200 |
| EP-WR-05 | POST | `/documents/{documentId}/generations` | 상품 소개글·펀딩글 AI 생성 | Must | 202 |
| EP-WR-06 | GET | `/documents/{documentId}/revisions` | 글 버전 목록 | Must | 200 |
| EP-WR-07 | GET | `/documents/{documentId}/revisions/{revisionId}` | 특정 글 버전 조회 | Must | 200 |
| EP-WR-08 | POST | `/documents/{documentId}/revisions` | 직접 수정한 글 저장 | Must | 201 |
| EP-WR-09 | PUT | `/documents/{documentId}/current-revision` | 저장된 AI 생성 결과를 현재 글로 선택 | Must | 200 |
| EP-WR-10 | PUT | `/documents/{documentId}/confirmation` | 현재 글 최종 확정 | Must | 200 |
| EP-WR-11 | GET | `/documents/{documentId}/revisions/{revisionId}/export` | 확정본 TXT 다운로드 | Should | 200 |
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

## 5. 엔드포인트 상세

별도 오류가 없더라도 2장의 공통 파싱·검증·404·버전 충돌·서버 오류 규칙을 적용한다. “없음” 요청은 body를 받지 않는다는 뜻이다. GET의 입력은 query이며 요청 본문을 사용하지 않는다.

### EP-PF-01. 창작자 프로필 조회

`GET /api/creator-profile`

- Feature: BR-02 · 단계: Must
- 요청: `없음`
- 성공: **200**, data=`CreatorProfile`
- 처리: 서버가 ID=1을 조회한다. 초기 한 행이 없으면 자동 회원가입처럼 생성하지 않고 초기화 오류로 처리한다.
- 연결 테이블: `creator_profile`.

### EP-PF-02. 창작자 프로필 수정

`PATCH /api/creator-profile`

- Feature: BR-02, BR-01 · 단계: Must
- 요청: `ProfilePatch`
- 성공: **200**, data=`CreatorProfile`
- 처리: 공방명도 이 엔드포인트에만 저장한다. 변경한 필드만 전송한다. expectedVersion 불일치 시 덮어쓰지 않는다.
- 연결 테이블: `creator_profile`.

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

`GET /api/products`

- Feature: SP-01 · 단계: Must
- 요청: `ListQuery + q?, archived?`
- 성공: **200**, data=`Page<Product>`
- 처리: q는 상품명 부분 검색, archived 기본 false. 정렬은 createdAt DESC, productId DESC. q는 1~100자이며 서버에서 SQL 와일드카드를 리터럴 처리한다.
- 연결 테이블: `product`.

### EP-PD-02. 상품 등록

`POST /api/products`

- Feature: SP-01 · 단계: Must
- 요청: `ProductCreate`
- 성공: **201**, data=`Product`
- 처리: 상품명은 필수, 다른 사실 정보는 누락 허용. 확인 상태 UNCONFIRMED, verifiedAt=null, archivedAt=null, version="0". 창작자 ID는 서버에서 1로 결정한다.
- 연결 테이블: `product`.

### EP-PD-03. 상품 상세

`GET /api/products/{productId}`

- Feature: SP-01 · 단계: Must
- 요청: `없음`
- 성공: **200**, data=`Product`
- 처리: 숨긴 상품도 ID로 조회할 수 있다. 사진과 근거 목록은 각각의 조회 API를 사용한다.
- 연결 테이블: `product`.

### EP-PD-04. 상품 정보 수정

`PATCH /api/products/{productId}`

- Feature: SP-01 · 단계: Must
- 요청: `ProductPatch`
- 성공: **200**, data=`Product`
- 처리: 실제 사실 필드가 바뀌면 UNCONFIRMED와 verifiedAt=null로 초기화하고 version을 증가시킨다. 전혀 바뀌지 않은 요청은 no-op이다. 숨김 상품은 읽기 전용이다.
- 연결 테이블: `product`.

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

`GET /api/products/{productId}/images`

- Feature: SP-01 · 단계: Must
- 요청: `없음`
- 성공: **200**, data=`List<ProductImage>`
- 처리: 정렬 sortOrder ASC. 최대 10개. 가장 앞 사진이 대표 사진. 목록은 배열이며 페이지네이션하지 않는다.
- 연결 테이블: `product_image`.

### EP-IM-02. 상품 사진 업로드

`POST /api/products/{productId}/images`

- Feature: SP-01 · 단계: Must
- 요청: `ImageUpload (multipart/form-data)`
- 성공: **201**, data=`ProductImageMutation`
- 처리: 파일 한 개를 업로드하고 마지막 순서에 추가한다. 상품 잠금과 expectedProductVersion을 확인한다. 상품 확인을 해제하고 version을 증가시킨다. 업로드 실패 시 성공 메타데이터를 남기지 않는다.
- 주요 업무 오류: INVALID_IMAGE, IMAGE_LIMIT_EXCEEDED, FILE_TOO_LARGE.
- 연결 테이블: `product`, `product_image`.

### EP-IM-03. 사진 파일 읽기

`GET /api/products/{productId}/images/{imageId}/file`

- Feature: SP-01 · 단계: Must
- 요청: `없음`
- 성공: **200**, data=`이미지 바이트; JSON envelope 없음`
- 처리: 해당 상품에 속한 사진인지 확인하고 서버 저장 키로만 파일을 읽는다. 사용자 경로를 직접 파일 경로로 사용하지 않는다. Content-Type은 검증된 값, Cache-Control: private, max-age=300. 숨김 상품의 기존 사진은 읽기 허용.
- 연결 테이블: `product_image`.

### EP-IM-04. 사진 순서 변경

`PUT /api/products/{productId}/images/order`

- Feature: SP-01 · 단계: Must
- 요청: `ImageOrder`
- 성공: **200**, data=`ProductImagesMutation`
- 처리: 상품의 현재 사진 ID 전부를 중복 없이 원하는 순서로 전달한다. 누락·다른 상품 ID는 거절한다. 순서가 바뀌면 상품 확인을 초기화한다. sortOrder UNIQUE 충돌을 피하도록 잠금 안에서 임시 양수 영역으로 옮긴 뒤 0부터 재배치한다.
- 주요 업무 오류: IMAGE_SET_MISMATCH.
- 연결 테이블: `product`, `product_image`.

### EP-IM-05. 사진 제거

`DELETE /api/products/{productId}/images/{imageId}`

- Feature: SP-01 · 단계: Must
- 요청: `query: expectedProductVersion!`
- 성공: **200**, data=`ProductMutation`
- 처리: 상품 잠금·버전 확인 후 DB 메타데이터를 제거하고 커밋 후 파일을 정리한다. 남은 sortOrder에 빈 번호가 있어도 정상이다. 삭제한 사진의 같은 요청은 다시 자동 실행하지 않고 404로 응답한다.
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

`GET /api/ai-jobs/{jobId}`

- Feature: 공통 AI · 단계: Must
- 요청: `없음`
- 성공: **200**, data=`AiJob`
- 처리: PENDING/RUNNING/SUCCEEDED/FAILED 조회. 작업 실패도 이 조회 자체는 200이다. 성공 시 result로 실제 결과 API를 안내한다. 내부 프롬프트·스냅샷·중복키·비밀키는 반환하지 않는다.
- 연결 테이블: `ai_job`.

### EP-WR-01. 글 문서 만들기

`POST /api/products/{productId}/documents`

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
- 주요 업무 오류: CURRENT_REVISION_CHANGED.
- 연결 테이블: `ai_job`, `content_review`, `content_review_suggestion`, `content_revision`.

### EP-RV-02. 글 검토 이력 목록

`GET /api/documents/{documentId}/reviews`

- Feature: AC-02 · 단계: Must
- 요청: `ListQuery + contentRevisionId?`
- 성공: **200**, data=`Page<ContentReview>`
- 처리: 기본은 문서의 모든 버전 검토, 버전 필터는 같은 문서인지 검사한다. createdAt DESC, contentReviewId DESC.
- 연결 테이블: `content_review`, `content_revision`.

### EP-RV-03. 검토 상세

`GET /api/reviews/{reviewId}`

- Feature: AC-02 · 단계: Must
- 요청: `없음`
- 성공: **200**, data=`ReviewDetail`
- 처리: review, sourceRevision, suggestions를 반환한다. 제안은 0~3개, sequenceNo ASC. isCurrentRevision과 sourceChanged는 조회 시 계산한다.
- 연결 테이블: `content_review`, `content_review_suggestion`, `content_revision`.

### EP-RV-04. 제안 보류·미결정으로 변경

`PATCH /api/reviews/{reviewId}/suggestions/{suggestionId}`

- Feature: AC-02 · 단계: Must
- 요청: `SuggestionDecision`
- 성공: **200**, data=`ContentReviewSuggestion`
- 처리: PENDING↔DEFERRED만 허용. APPLIED는 RV-05를 통해서만 만들고 되돌리지 않는다. 보류는 decidedAt을 서버 시각으로, PENDING 복귀는 null로 설정한다.
- 주요 업무 오류: SUGGESTION_ALREADY_APPLIED.
- 연결 테이블: `content_review_suggestion`.

### EP-RV-05. 사용자가 선택한 제안 반영

`POST /api/reviews/{reviewId}/apply`

- Feature: AC-02, WR-02 · 단계: Must
- 요청: `ApplySuggestions`
- 성공: **201 또는 반복 200**, data=`ReviewApplyResult`
- 처리: 선택한 1~3개 제안을 한 번에 적용한다. 문서·제안 버전, 현재 원문 일치, 겹치지 않는 범위·실제 발췌를 검사한다. REVIEW_APPLIED 버전 하나와 decision/appliedRevisionId를 원자적으로 저장한다. 선택 항목 전부가 이미 동일 appliedRevisionId에 반영된 경우 같은 결과를 200으로 반환한다. 일부만 APPLIED이면 거절한다.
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

## 6. 기본 응답 DTO 필드 사전

아래는 ERD 실제 컬럼에서 정한 응답 필드다. 모든 필드를 반환하며 nullable은 null로 표현한다. FK는 중첩 Entity 대신 ID 문자열이다. 임의 연관관계 전체 직렬화를 하지 않는다. 8장의 파생/복합 DTO와 함께 사용한다.

AiJob의 idempotencyKey/requestHash/inputSnapshot/snapshotSchemaVersion/promptVersion/provider와 ProductImage의 storageKey는 내부 정보이므로 일반 API에서 반환하지 않는다. 모델명·토큰 수·작업의 정제된 오류는 상태 조회에 포함한다. ProductImage.imageUrl은 읽기 API 경로로 계산한다. 아래 column 설명의 DB 생성/초기값은 요청 입력 권한을 의미하지 않는다.

### 6.1. CreatorProfile

저장 구조: `creator_profile`

| JSON 필드 | 자료형 / null | 의미 |
| --- | --- | --- |
| creatorProfileId | ID 문자열 | 고정값 1; AUTO_INCREMENT 사용 안 함 |
| creatorName | string 또는 null | 작가명 |
| workshopName | string 또는 null | 공방명; BR-01과 BR-02가 공동 사용 |
| region | string 또는 null | 활동 지역 |
| careerDescription | string 또는 null | 경력 설명; 임의로 연도·수상 내역을 생성하지 않음 |
| workField | string 또는 null | 작업 분야, 예: 전통 유기 |
| productionMethod | string 또는 null | 창작자 수준의 일반 제작 방식 |
| representativeWorks | string 또는 null | 주요 작품 설명; 상품 FK 목록을 쉼표로 저장하지 않음 |
| introduction | string 또는 null | 창작자 소개 |
| version | 10진 문자열 | 낙관적 잠금 버전 |
| createdAt | UTC 시각 문자열 | UTC 생성 시각 |
| updatedAt | UTC 시각 문자열 | UTC 수정 시각 |

### 6.2. BrandGuideline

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

### 6.3. Product

저장 구조: `product`

| JSON 필드 | 자료형 / null | 의미 |
| --- | --- | --- |
| productId | ID 문자열 | 상품 ID |
| creatorProfileId | ID 문자열 | 소유 공방; 서버에서 1로 결정 |
| name | string | 상품명; 공백만 입력 금지 |
| material | string 또는 null | 사용자가 입력한 소재; 성분 비율을 AI가 추정하지 않음 |
| sizeDescription | string 또는 null | 크기·용량과 단위, 예: 지름 15 cm |
| price | 원화 정수 문자열 또는 null | 원화 가격; NULL=미입력, 0=입력한 0원 |
| productionMethod | string 또는 null | 해당 상품의 제작 방식 |
| features | string 또는 null | 상품 특징·쓰임 |
| description | string 또는 null | 창작자가 입력한 사실 중심 설명; AI 글과 분리 |
| careInstructions | string 또는 null | 선택 입력하는 사용·관리 안내 |
| verificationStatus | string | 상품 정보 확인 상태 |
| verifiedAt | UTC 시각 문자열 또는 null | 사용자가 상품 정보를 확인한 시각 |
| archivedAt | UTC 시각 문자열 또는 null | 목록에서 숨김 처리한 시각 |
| version | 10진 문자열 | 낙관적 잠금 버전 |
| createdAt | UTC 시각 문자열 | UTC 생성 시각 |
| updatedAt | UTC 시각 문자열 | UTC 수정 시각 |

### 6.4. ProductImage

저장 구조: `product_image`

| JSON 필드 | 자료형 / null | 의미 |
| --- | --- | --- |
| productImageId | ID 문자열 | 사진 ID |
| productId | ID 문자열 | 상품 |
| originalFilename | string | 업로드 파일명 |
| contentType | string | 서버가 검사한 이미지 MIME 타입 |
| byteSize | 10진 문자열 | 파일 크기 |
| sortOrder | integer | 상품 내 표시 순서, 0부터 |
| altText | string 또는 null | 사진 설명 |
| createdAt | UTC 시각 문자열 | UTC 생성 시각 |

### 6.5. ProductEvidence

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

### 6.6. AiJob

저장 구조: `ai_job`

| JSON 필드 | 자료형 / null | 의미 |
| --- | --- | --- |
| aiJobId | ID 문자열 | AI 작업 ID |
| productId | ID 문자열 또는 null | 대상 상품; 상품 미지정 반응 분류만 NULL 허용 |
| purpose | string | AI 작업 종류; 7장 코드 목록 |
| modelName | string | 실제 호출 모델명; 특정 모델명 하드코딩 금지 |
| status | string | PENDING / RUNNING / SUCCEEDED / FAILED |
| errorCode | string 또는 null | 내부에서 정제한 실패 코드 |
| errorMessage | string 또는 null | 비밀키·외부 원문을 제거한 실패 설명 |
| startedAt | UTC 시각 문자열 또는 null | 실행 시작 시각 |
| finishedAt | UTC 시각 문자열 또는 null | 성공 또는 실패 확정 시각 |
| inputTokens | 10진 문자열 또는 null | 제공자가 반환한 입력 토큰 수 |
| outputTokens | 10진 문자열 또는 null | 제공자가 반환한 출력 토큰 수 |
| version | 10진 문자열 | 원자적 작업 상태 전환 |
| createdAt | UTC 시각 문자열 | 요청 접수 시각 |
| updatedAt | UTC 시각 문자열 | 상태 변경 시각 |

### 6.7. FundingPlan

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

### 6.8. FundingReward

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

### 6.9. ContentDocument

저장 구조: `content_document`

| JSON 필드 | 자료형 / null | 의미 |
| --- | --- | --- |
| contentDocumentId | ID 문자열 | 글 문서 ID |
| productId | ID 문자열 | 설명 대상 상품 |
| documentType | string | PRODUCT_DESCRIPTION / FUNDING_STORY |
| fundingPlanId | ID 문자열 또는 null | 펀딩글만 연결하는 준비안 |
| currentRevisionId | ID 문자열 또는 null | 현재 편집 기준 버전; 복합 FK 적용 |
| confirmedRevisionId | ID 문자열 또는 null | 사용자가 마지막으로 확정한 버전; 복합 FK 적용 |
| archivedAt | UTC 시각 문자열 또는 null | 숨김 처리 시각 |
| version | 10진 문자열 | 문서 수정·확정 시 낙관적 잠금 |
| createdAt | UTC 시각 문자열 | UTC 생성 시각 |
| updatedAt | UTC 시각 문자열 | UTC 수정 시각 |

### 6.10. ContentRevision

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

### 6.11. DiagnosisReport

저장 구조: `diagnosis_report`

| JSON 필드 | 자료형 / null | 의미 |
| --- | --- | --- |
| diagnosisReportId | ID 문자열 | 진단 ID |
| productId | ID 문자열 | 진단 대상 상품 |
| aiJobId | ID 문자열 | DIAGNOSIS 작업 |
| summary | string | 현재 상태·우선 보완 영역 요약 |
| createdAt | UTC 시각 문자열 | 진단 완료 시각 |

### 6.12. DiagnosisItem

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

### 6.13. ContentReview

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

### 6.14. ContentReviewSuggestion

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

### 6.15. FundingCheckRun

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

### 6.16. FundingCheckItem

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

### 6.17. MarketingPlan

저장 구조: `marketing_plan`

| JSON 필드 | 자료형 / null | 의미 |
| --- | --- | --- |
| marketingPlanId | ID 문자열 | 콘텐츠 기획 ID |
| productId | ID 문자열 | 주제의 대상 상품 |
| channel | string | 7장 SNS 채널 코드 |
| objective | string | 홍보 목적 |
| aiJobId | ID 문자열 | SNS_TOPICS 작업 |
| createdAt | UTC 시각 문자열 | 생성 시각 |

### 6.18. MarketingTopic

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

### 6.19. SnsPost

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

### 6.20. CustomerReaction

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

### 6.21. CustomerFeedback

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

## 7. 요청 DTO 정의

`!`는 필수, `?`는 생략 가능이다. nullable은 명시적으로 `또는 null`을 적었다. PATCH는 최소 한 업무 필드가 필요하고 공통 길이·금액·날짜 규칙을 적용한다. 아래의 expected* 필드는 제어용 요청 값이며 DB 컬럼을 추가하지 않는다.

| DTO | 허용 필드·필수 조건 |
| --- | --- |
| VersionRequest | expectedVersion! (Version) |
| VerificationRequest | expectedVersion!, confirmed! (boolean) |
| ProfilePatch | expectedVersion!; creatorName?, workshopName?, region?, careerDescription?, workField?, productionMethod?, representativeWorks?, introduction? (모두 string 또는 null) |
| BrandPatch | expectedVersion!; masterTitle?, masterTitleEvidence?, desiredTone?, forbiddenExpressions?, verifiedHistory?, historyEvidence? (string 또는 null); historyConfirmed? (boolean, 요청 확인용이며 저장 컬럼 없음) |
| ProductCreate | name!; material?, sizeDescription?, price?, productionMethod?, features?, description?, careInstructions? (각 nullable); price는 Money12 문자열 또는 null |
| ProductPatch | expectedVersion!; ProductCreate의 업무 필드 중 하나 이상. name=null 금지 |
| ImageUpload | multipart: file! (binary), expectedProductVersion! (문자열), altText? (최대 500자). 정렬·파일명·MIME·크기는 서버 결정. multipart 필드에 null 문자열 금지 |
| ImageOrder | expectedProductVersion!; imageIds! (현재 사진 전체 ID 배열, 중복 금지, 0~10개) |
| EvidenceCreate | expectedProductVersion!; evidenceType!, claimText!; sourceText?, sourceUrl? (각 nullable, 최종 하나 이상) |
| EvidencePatch | expectedVersion!, expectedProductVersion!; evidenceType?, claimText?, sourceText?, sourceUrl?; 필수 속성 null 금지 |
| EvidenceVerification | expectedVersion!, expectedProductVersion!, confirmed! |
| DocumentCreate | documentType!; fundingPlanId? (ID 또는 null). 타입별 조건 충족 |
| GenerationRequest | expectedVersion! (문서); expectedCurrentRevisionId! (ID 또는 null); additionalInstruction? (string, 기본 빈 문자열). language는 ko로 고정 |
| RevisionCreate | expectedVersion! (문서), expectedCurrentRevisionId! (ID), title!, body! |
| SelectGeneratedRevision | expectedVersion! (문서), contentRevisionId! |
| ConfirmRevision | expectedVersion! (문서), contentRevisionId! |
| DiagnosisRequest | expectedProductVersion!; additionalInstruction? (기본 빈 문자열) |
| ReviewRequest | expectedDocumentVersion!, contentRevisionId!; additionalInstruction? |
| SuggestionDecision | expectedVersion! (제안), decision! (PENDING 또는 DEFERRED) |
| ApplySuggestions | expectedDocumentVersion!; suggestions! 배열(1~3개), 각 항목은 contentReviewSuggestionId!, expectedVersion!. ID 중복 금지 |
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


### 7.1 enum 값

| 필드 | 허용 값 |
| --- | --- |
| verificationStatus | UNCONFIRMED, CONFIRMED |
| evidenceType | MATERIAL, PROCESS, OTHER |
| documentType | PRODUCT_DESCRIPTION, FUNDING_STORY |
| sourceType | AI_GENERATED, MANUAL_EDIT, REVIEW_APPLIED (응답 전용) |
| aiJob.purpose | PRODUCT_DESCRIPTION, FUNDING_STORY, DIAGNOSIS, CONTENT_REVIEW, FUNDING_CHECK, SNS_TOPICS, SNS_CAPTION, REACTION_CLASSIFICATION |
| aiJob.status | PENDING, RUNNING, SUCCEEDED, FAILED (응답 전용) |
| diagnosisItem.targetSection | PROFILE, BRAND, PRODUCT, EVIDENCE |
| diagnosisItem.priority | HIGH, MEDIUM, LOW |
| suggestion.decision | PENDING, APPLIED, DEFERRED. PATCH는 PENDING/DEFERRED만 |
| checkResult | PASS, MISSING, NEEDS_VERIFICATION (응답 전용) |
| resolutionStatus | OPEN, MARKED_DONE |
| channel | INSTAGRAM, NAVER_BLOG, YOUTUBE, FACEBOOK, OTHER |
| customerFeedback.category | PRICE, DESIGN, USAGE, MATERIAL, CARE, DELIVERY, PURCHASE, OTHER 또는 null |

category의 UNCLASSIFIED는 집계 응답과 조회 필터에서만 쓰는 별칭이다. DB에는 null을 유지한다. 공통 sourceChanged 등 Boolean 파생값을 별도 상태 enum이나 영속 컬럼으로 만들지 않는다.

## 8. 복합·파생 응답 DTO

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

### 8.1 계산해서 반환하는 필드

6장 기본 DTO에 다음 필드를 추가한다. 여기 적힌 파생 필드 이외를 임의 생성하지 않는다.

| DTO | 추가 필드 | 의미 |
| --- | --- | --- |
| ProductImage | imageUrl: string | `/api/products/{productId}/images/{productImageId}/file` |
| ContentDocument | state: string | EMPTY / DRAFT / CONFIRMED / DRAFT_WITH_CONFIRMED_VERSION |
| ContentRevision | isCurrent: boolean, isLatestConfirmed: boolean | 현재 문서 포인터와 비교; confirmedAt이 있는 과거 확정본도 존재 가능 |
| DiagnosisReport | sourceChanged: boolean | 진단 입력 스냅샷과 현재 정보 비교 |
| ContentReview | isCurrentRevision: boolean, sourceChanged: boolean | 현재 원문 여부와 브랜드·상품 등 검토 기준 변경 여부 |
| FundingCheckRun | isLatest: boolean, sourceChanged: boolean | 가장 최근 성공 실행 여부 및 원본 변경 여부 |
| MarketingPlan | sourceChanged: boolean | 생성 입력의 현재 변경 여부 |
| SnsPost | productId: ID, channel: enum, sourceChanged: boolean | 주제→기획을 통해 계산; 소스는 sourceRevisionId로 고정 |
| CustomerReaction | feedbackCount: integer, classifiedFeedbackCount: integer | 현재 연결된 의견 수와 분류된 의견 수 |
| AiJob | result: JobResult 또는 null, pollAfterMs: integer, sourceChanged: boolean | 성공 결과 식별·폴링 간격·현재 원본과 차이 |

JobResult는 `{type, resourceIds, url}` 세 필드다. SUCCEEDED에서만 result가 있고 그 외는 null. 실패 시 errorCode/errorMessage가 있고 성공·진행 중에는 둘 다 null. inputTokens/outputTokens는 제공자 반환값이 없으면 null이다. 작업이 성공했어도 나중의 데이터 수정으로 결과가 현재 값과 달라질 수 있다. 클라이언트는 result.url을 임의 외부 URL로 취급하지 않고 같은 서버의 `/api/` 경로만 사용한다.

ContentDocument.state: current 없음→EMPTY, current 있음/confirmed 없음→DRAFT, current==confirmed→CONFIRMED, 둘 다 있고 다름→DRAFT_WITH_CONFIRMED_VERSION. EMPTY에는 확정 포인터가 없어야 한다. AI 생성이 끝난 뒤 검토 화면을 만들기 전에 document를 다시 조회하여 최신 포인터와 version을 확인한다.

### 8.2 반응 집계 응답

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

## 9. 업무별 추가 일관성 규칙

### 9.1 글 생성·편집·확정

문서 생성과 AI 작업 접수는 별도 API다. 문서만 만들어지고 생성이 실패하면 EMPTY 문서가 남을 수 있으며 이는 오류 숨김이 아니다. 프론트는 재시도 시 기존 문서를 재사용한다. AI 재생성이든 직접 수정이든 기존 title/body를 UPDATE하지 않고 새 content_revision을 만든다.

본문 확정은 자동 AI 판정이 아니라 WR-10의 사용자 결정이다. confirmedAt은 최초 확정 후 변경하지 않는다. 확정본을 수정하면 새 초안을 만들며 과거 확정본은 보존한다. 동시 저장은 문서 행 잠금+expectedVersion으로 처리하며 revisionNo UNIQUE 충돌을 무시하지 않는다. 후속 수동 저장은 최신 documentVersion/currentRevisionId로 다시 요청한다.

### 9.2 검토 제안

제안은 반드시 원문 body의 0 기반 UTF-16 범위 [startOffset,endOffset)에 대응한다. 서버는 실제 부분 문자열과 originalText가 일치하는지 확인한다. AI가 반환한 위치를 신뢰해 바로 DB에 저장하지 않는다. 제안은 최대 3개이며 원문·이유·대체 문장을 모두 반환한다. 원문에 직접 대응하지 않는 자료 부족·사실 확인은 review.missingInformation/factsToVerify로 제공한다.

반영할 때 현재 버전이 검토 원문과 같아야 한다. 또한 검토 당시의 상품·브랜드·프로필 등 기준이 바뀌면 REVIEW_SOURCE_CHANGED로 재검토를 요구한다. 여러 제안은 겹치지 않는 범위를 뒤에서부터 적용하고 새 버전 하나를 만든다. 첫 반영 후 남은 이전 제안을 별도로 자동 치환하지 않는다. 보류 결정은 본문을 바꾸지 않는다.

### 9.3 펀딩 점검

기본 체크 목록은 ERD의 TARGET_AMOUNT, PRODUCT_PRICE, SHIPPING_DATE, REWARDS_EXIST, REWARD:{id}:COMPOSITION, REWARD:{id}:PRICE, MATERIAL_EVIDENCE를 포함한다. 입력 누락 여부는 서버 규칙으로 계산하고 AI는 보완 설명을 제공한다. 기본 항목이 누락된 AI 결과를 그대로 성공 저장하지 않는다.

원본 입력이 부족해도 준비안을 저장할 수 있다. 각 점검에서 checkResult는 고정하고 사용자 보완 상태만 별도 수정한다. MARKED_DONE이라고 PASS로 바꾸지 않는다. 재점검 결과를 저장할 때 준비안 행을 잠그고 가장 최근 이전 실행의 같은 itemCode의 사용자 표시·메모를 이어받는다. 보완 표시 변경도 같은 준비안 잠금을 사용하여 새 점검 저장과 경합하지 않는다. 이전 실행은 읽기 전용으로 전환한다.

### 9.4 마케팅과 반응

주제 생성 성공 시 기획과 주제 목록을 함께 저장한다. 주제를 선택했다고 SNS 글을 자동 생성하거나 게시하지 않는다. 캡션 생성은 확정 소개글과 주제를 사용자에게 선택받고 한 작업당 한 글만 만든다. 최초 generatedBody는 불변이고 현재 body만 수정한다. 원본 소개글을 나중에 수정해도 sourceRevisionId를 새 버전으로 변경하지 않는다.

반응 기록은 외부 게시물 한 건의 최신 관측 상태다. 의견 한 건에 대표 분류 하나만 저장한다. 분류 재실행 시 기존 분류는 성공 반영 전까지 유지하고, 의견 수정 시에는 즉시 분류를 초기화한다. 분류 결과 저장은 대상 의견 ID 순서로 잠그고 모든 version을 검사한 뒤 원자적으로 갱신한다. 하나라도 바뀌면 전체 결과를 취소하고 ai_job만 FAILED/SOURCE_CHANGED로 정리한다.

### 9.5 잠금 순서

업무별로 잠금 획득 순서를 코드 전체에서 통일한다. 상품 관련 변경은 Product→Evidence/Image, 준비안 변경은 Product→FundingPlan→Reward/CheckItem, 글 변경은 Product→FundingPlan(해당 시)→ContentDocument→Revision/Suggestion, 반응 변경은 Product(해당 시)→CustomerReaction→CustomerFeedback ID 오름차순을 기본으로 한다. AI 완료 트랜잭션은 AiJob을 먼저 잠그고 이후 같은 업무 순서를 따른다. 일반 업무 변경은 AiJob을 잠그지 않는다. 실제 채택 JPA/SQL 구현에서 잠금과 교착 재시도를 별도 검증한다.

## 10. 프론트 연결 예시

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

## 11. Codex 구현·검증 기준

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

## 12. 구현 범위 매핑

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

## 13. 문서 적용 정보

- 기준 ERD 페이지: https://app.notion.com/p/e614a210fea68313be35017e061f2bdb
- 기준 ERD 본문 정규화본 SHA-256: `00575a3449aebdfac8fe48afd49eb920255daecb8ff1a151cc0fb9da40997058` (공백·표현 정규화본 식별용)
- 엔드포인트: **71개**. Must 53개, Should 9개, Could 9개.
- ERD 테이블 21개를 데이터 계약과 대조했다. DB 스키마는 변경하지 않았다. 문서 검증과 실제 서버 동작 검증은 구분한다.
- 저장 위치 제안: `backend/API.md`. 이 문서의 우선순위와 작업 대상 API를 지정해 Codex에 요청한다. 기존 AGENTS.md·ERD.md와 충돌이 생기면 원인을 보고하고 계약을 임의로 섞지 않는다.
