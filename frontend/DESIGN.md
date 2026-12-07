# DEPTH 화면과 동작의 React 구현 기준

DEPTH v28의 승인된 목표는 [구현 계약](../docs/design/depth-v28/IMPLEMENTATION_PLAN.md)과 [화면 대응표](../docs/design/depth-v28/SCREEN_MAP.md)에 있다. 아래에는 현재 동작과 단계별 변경 이력을 함께 기록한다. 완료 기본 경로 `/home`과 독립 홈의 적용 시점은 UI-4B다.

## DEPTH v28 디자인 재구성 현황 (UI-R0~R6)

- UI-R0에서 원본을 대조하고 UI-R1에서 공통 12×12 그리드를 마련했다. UI-R2는 로그인·회원가입과 온보딩, UI-R3는 `/home`과 MAIN 관리 셸·공방 패널, UI-R4는 제작 집중 화면과 상품 소개글 편집, UI-R5는 관리 목록·카드 배치를 적용했다. UI-R6에서 디자인 5항목과 브랜드 문서 7영역에 집중 그리드를 적용해 디자인 범위를 마쳤다.
- 관리 화면은 현재의 MAIN 상단 줄과 데스크톱 메뉴, 700px 이하 모바일 메뉴를 사용한다. 브랜드·디자인 집중 화면은 한 항목씩 확정 문장과 견본을 표시하고 화살표나 전체 항목 목록으로 이동한다. ‘문답에서 수정’은 기존 후보 선택·편집·저장·재확정으로 이어진다. 공방 보드, 결과물, 수정과 이력 및 브랜드 문서 내보내기 진입을 유지한다.
- EX-01 안내 띠, EX-05 가독성 하한 미적용, EX-06 본문 안쪽 스크롤, EX-08 기존 내보내기 대화상자, EX-09 저장 상태 위치를 유지한다. 3중 팔각형 AI 로딩, MAIN 푸터의 가독성 보정, 알림과 로그아웃 위치, 공방·문서의 비핵심 색 차이와 공방·제작 목록·6주 달력의 필요한 세로 스크롤도 유지한다.
- 기존 인증·문답·상품·제작·소개글·결과물 API 연동을 유지했다. 판매·발행 등 외부 채널은 미연동이다(W2-5B AI 검토 화면은 2026-12-07 연동, 아래 ‘제작 5단계 AI 검토·개선 제안’). UI-R6은 모의 HTTP Chromium(1280×720, 390×844) 대표 화면과 두 문답 편집 경로, 팔레트 띠 및 접근 가능한 색상 값을 확인했다. 실서버 인증·온보딩·제작·내보내기 통합과 `verify-export.cjs`는 UI-7로 넘긴다. `verify-review-applied.cjs`는 W2-5B-R1에서 내보내기 마법사에 맞춰 조작 절차를 고쳐 전체 통과했고, `management-layout/verify-flows.cjs` 및 인증 전 `server-products`·`server-entry`, 수정 후 미실행 `server-writing/live*.cjs`는 UI-7에서 필요한 범위만 확인한다.
- `verify-brand-photos.cjs --palette-only`는 후보 3개와 확인 화면 1개의 실제 색상과 접근성 트리의 역할명·색상 코드를 검증한다. 이전 `img` 선택자는 현재 견본 구조와 어긋났다. `server-choices/live-brand-design.cjs`에도 이전 팔레트 선택자가 남아 있으며 실서버 검증은 이번 범위에서 실행하지 않았다.

## feat/auth 인증 화면 연결 계획

- `/signup`과 `/login`은 같은 DEPTH 입력 칸·버튼·로고를 사용한다. 가입 성공 시 로그인 화면을 열고, 로그인 후에는 기존 문답 재개·완료자의 `/work` 진입 규칙을 사용한다. 로그아웃은 공방의 설정과 문답 화면에서 실행한다.
- 최초 진입은 `GET /api/auth/me`로 확인한다. 확인 중·미인증·확인 오류에는 업무 Provider가 마운트되지 않는다. 업무 JSON·multipart·사진 다운로드에 해당 세션의 `X-Session-Context`를 붙이고, 변경 요청에는 CSRF 헤더를 붙인다. 로그인·로그아웃 이후 다음 변경 요청에는 새 토큰을 조회하며, 실패한 변경 요청은 새 세션에서 자동 재전송하지 않는다.
- 계정이나 세션이 바뀌면 이전 Provider, 요청, AI 폴링 및 이미지 객체 URL을 정리한다. 401·세션 문맥 불일치 또는 탭 간 변경 신호는 `/me` 재확인을 유도한다. 탭 간 인증 신호는 변경 여부만 전달하며, 탭 활성화 때도 세션을 확인한다.
- 미저장 입력·재시도·AI 추적의 탭별 임시 저장 키는 `accountId`로 분리한다. 브라우저 시연용 localStorage·IndexedDB와 계정 구분 없는 기존 복구 기록은 현재 계정 자료로 자동 복구하지 않는다. 비밀번호, CSRF 토큰, 세션 문맥은 브라우저 저장소에 기록하지 않는다.
- 서버 없이 검증할 때는 frontend 디렉터리에서 `npm test`(`node --test`), `npm run lint`, `npm run build`를 사용한다. 실제 브라우저·격리 MySQL 통합 검증 전에는 외부에 공개하거나 배포하지 않는다.
- 실제 브라우저 검증 결과(AUTH-2-3, `docs/verification/auth-frontend/`): 계정이 바뀌면 업무 Provider가 `revision`을 키로 다시 마운트되고, 세션 전송의 `AbortController`가 진행 중 요청을 취소하며(`ERR_ABORTED`) 같은 신호로 AI 추적기가 멈춘다. 로그아웃은 서버 AI 작업을 취소하지 않는다. 탭별 임시 저장 키는 `ax-coaching-platform:account:<accountId>:` 접두어이며 다른 계정으로 바꿔도 지우지 않고 다른 계정이 읽지 않는다(A로 돌아오면 미저장 본문이 복구되고, 그 사이 서버 저장본이 바뀌었으면 자동으로 채우지 않고 '이전 본문'으로 보여 준다). CSRF 실패는 쓰기를 한 번만 거절하고 사용자가 '다시 저장하기'를 눌러야 새 토큰으로 다시 보낸다. 로그인 429는 '요청이 많아요. N초 뒤 다시 시도해 주세요.'를 보인다.

## A부 서버 연동 작업 브랜치

현황(2026-11-25 최종 검증): API.md A부 29개 API를 모두 화면에 연결했다(①~⑥ 단위, `services/api/`). 아래 단위별 단락은 각 단위를 만들 때의 범위이며, 한 단락의 ‘조회 전용·후속 연결’ 표현은 그 단위 시점의 상태다. 화면은 업무 자료를 서버 응답으로만 보이고, 기존 브라우저 시연 자료(문답 v2·사진·제작 초안)는 존재 여부만 확인하며 읽거나 옮기지 않는다(API.md 10장). ⑤ 상품·사진은 D-PD-02·04와 D-IM-02~08을 쓴다(`app/productWrites.js`: 상품 만들기·사진 올리기의 같은 키·같은 본문 재확인, 사진 순차 업로드, 교체·검수 응답 유실의 재조회 확인). 쓰기 요청은 응답이 오지 않으면 60초(사진 multipart 120초) 뒤 기다리기를 멈추고 ‘반영 여부 불명’으로 다룬다(`services/api/client.js`). 자동으로 다시 보내지 않으며 PATCH·확정은 재조회로, 멱등 생성은 같은 키·같은 본문으로 확인한다. [무한 대기 검증(모의 HTTP)](../docs/verification/server-hang/verify.cjs) · [실서버](../docs/verification/server-hang/live.cjs)

`feat/frontend-server-integration`의 첫 단위는 `GET /api/onboarding`으로 진입·재개·완료를 판단한다. 응답을 기다리거나 재시도하는 동안 요청한 주소를 유지한다. 문답 위치가 없고 서버에 입력이 남아 있으면 처음 막힌 단계에서 재개한다. 문답은 조회 전용이며 제작 초안·결과물 본문·사진 파일은 후속 연결 대상이다. 기존 브라우저 자료는 저장소 이름만 확인한다. 아래 시연 구현 기록은 이 연결 작업 전의 기준이다. [진입·자료 보존 브라우저 검증](../docs/verification/server-entry/verify.cjs)

두 번째 단위는 작가 소개(D-PF-01·02), 처음 이야기의 답·추가 설명·건너뛰기·정리·생각을 꺼내는 질문(D-ST-01~03), 문답 위치·브랜드 안내 확인(D-ON-02)을 서버에 저장한다. 자원(프로필, 이야기 답 하나)마다 서버 성공 저장본과 저장 대기 입력을 나누고(`app/serverDraft.js`), 입력은 0.8초 디바운스 뒤 바뀐 필드만 PATCH한다(생략=유지, 비운 칸·공백만=null). 같은 자원의 쓰기는 한 줄로 보내 각 요청이 직전 응답의 version을 `expectedVersion`으로 쓰고, 보내는 동안 새로 입력한 값은 지우지 않고 이어서 보낸다. 다음 단계 이동·정리·질문 요청 전에 저장을 마치며, 저장하지 못하면 이동하지 않는다. 작가 소개 1→2화면과 정리 화면 진입, 입력 뒤 다른 단계로의 이동처럼 서버 판정이 필요한 때만 D-ON-01을 다시 읽는다(키 입력마다 읽지 않음). 409는 최신 저장본(프로필은 D-PF-01, 이야기는 D-ON-01)을 읽어 ‘최신 저장본/지금 입력’을 나란히 보이고 사용자가 ‘지금 입력으로 저장하기’ 또는 ‘최신 저장본 불러오기’(지금 입력은 ‘이전 입력’으로 보관)를 고른다. 응답을 받지 못했거나 5xx면 다시 보내지 않고 재조회해 반영 여부를 판단한다(보낸 값이 저장돼 있으면 성공, version이 그대로면 실패·재시도, 그 밖은 충돌). 422는 필드 옆에 표시하고, 프론트 상한(작가명 100·작업 분야 200·공방 이름 150·지역 150·링크 500·글 5,000자, 활동 기간 1~99, 월 목표 1~999,999)을 넘으면 보내지 않는다. 저장 대기 입력은 이 탭의 sessionStorage `ax-coaching-platform:server-draft:v1:<자원>`에 기준 version과 함께 보관하며, 새로고침 뒤 같은 version이면 다시 채워 ‘아직 저장하지 않았어요’로 보이고(자동 저장 없음), 저장본이 바뀌었으면 ‘이전 입력’으로만 보인다. 읽을 수 없는 보관 기록은 지우기 전에는 덮어쓰지 않는다. 답 저장 응답의 `directionItem`(DIRECTION 확정 해제)은 그대로 반영하고 확정 상태를 로컬로 계산하지 않는다. 문답 위치는 사용자가 이동한 문답 주소만, 바뀐 필드만 보내고(진입·가드의 replace 이동은 쓰지 않음) 이 탭에서 한 요청씩 보내 늦은 응답이 최신 위치를 덮지 않는다. 처음 이야기 화면은 ABOUT 정리 확인 뒤 열리므로 신규 사용자는 ③(D-CP) 연결 전에는 화면만으로 처음 이야기에 들어갈 수 없다. 후보·정리·상품·사진·제작은 계속 조회 전용이다. [모의 HTTP 검증](../docs/verification/server-writes/verify.cjs) · [격리 MySQL 실연동 검증](../docs/verification/server-writes/live.cjs)

세 번째 단위는 첫 방향·브랜드 7영역·디자인 5항목의 후보 생성 접수(D-CH-02)·선택(D-CH-03)·후보별 편집(D-CH-04)과 AI 작업 조회·취소(D-AI-01·02)를 서버에 연결하고, 후보 생성에서 브라우저 `MockJobProvider`를 서버 작업 폴링으로 바꿨다(`app/choiceSync.js`, `app/aiJobTracker.js`, `components/questions/ChoiceJob.jsx`). 후보 화면은 원본의 ‘비교 → 선택 → 편집’ 화면(`ChoiceItemsPage`·`ChoiceStep`)을 서버 자료로 다시 열었고, 후보는 서버 ID로만 구분한다. 항목 version 하나를 선택·편집·접수가 함께 쓰므로 항목마다 쓰기를 한 큐로 보낸다. 편집문은 후보마다 저장 대기 입력(`serverDraft` 재사용, 0.8초 디바운스, 5,000자, sessionStorage `…:choice-edit:<항목>:<묶음>:<후보 ID>`)을 따로 두고, `""`은 ‘모두 지운 편집’으로 그대로 보낸다(원문으로 되돌리지 않음). 선택을 바꾸거나 새 후보를 요청하거나 화면을 옮기기 전에 지금 고른 후보의 입력을 먼저 저장하며, 저장하지 못하면 진행하지 않는다. 다른 탭이 선택을 바꿔 409가 나면 그 후보의 입력은 남기고 ‘방향 N에 저장하지 않은 문장’으로 알리며, 그 방향을 다시 고르면 비교·저장할 수 있다. 후보 묶음이 바뀌면 이전 묶음의 입력은 보내지도 새 묶음에 옮기지도 않고 ‘이전 후보에서 저장하지 못한 문장’으로만 보인다. 생성은 사용자 행동마다 새 `Idempotency-Key`(UUID)를 쓰고, 응답 유실·5xx·429 뒤의 재전송은 같은 키·같은 `expectedVersion`을 보낸다. 실패·취소로 끝난 작업의 ‘다시 준비’는 새 키다. 202는 접수일 뿐이며, 접수 뒤 D-ON-01을 한 번 읽어 `pendingAiJobId`·version을 맞춘다. 작업 조회는 작업 ID마다 하나만, 서버의 `pollAfterMs`(2초) 간격으로 종료까지 한다. 조회 통신 오류는 작업 실패가 아니며 간격을 늘려(2·4·8·15·30초) 다시 조회한다. 종료·취소 요청 뒤에만 D-ON-01을 다시 읽고, 결과는 그 재조회로만 받는다(화면에서 후보를 만들지 않음). 새로고침·재방문 때는 작업 대화상자를 보여주는 화면(마지막 이야기 질문의 세 화면, 후보 화면)이 열릴 때 `pendingAiJobId`로 조회를 잇고, 화면을 떠나도 조회는 계속되며 취소하지 않는다. 조회(GET)는 15초 안에 응답이 없으면 끊고 통신 오류로 다뤄 다시 조회하므로, 멈춘 조회 하나가 작업 폴링이나 종료 뒤 재조회를 계속 막지 않는다(쓰기 요청은 끊지 않음). 결과가 적용될 때 그 작업 화면이 열려 있으면 선택 단계로 옮긴다. ‘잠깐 멈추기’는 D-AI-02이며, PENDING은 바로 끝나고 RUNNING은 ‘중단을 요청했어요’(cancelRequestedAt)로 두었다가 종료를 확인한다. 취소 요청 실패는 따로 알리고 다시 요청할 수 있다. `SOURCE_CHANGED`·제공자 오류 등 FAILED는 기존 후보·편집·선택·확정을 그대로 두고 원인을 안내한다. 429는 `Retry-After`가 지날 때까지 재전송을 막고, `AI_JOB_IN_PROGRESS`는 `details.aiJobId`의 작업을 이어서 보여준다. 브랜드·디자인 항목은 후보가 없으면 처음 들어올 때 이 탭에서 한 번만 자동 준비한다(StrictMode·재마운트 중복 없음, 중단·실패 뒤 자동 재시도 없음). 확정(D-CH-05)과 단계 정리(D-CP-01·02)는 다음 단위다. 확정 버튼은 이유와 함께 비활성으로 두므로, 신규 사용자는 아직 화면만으로 다음 단계에 갈 수 없다. [모의 HTTP 검증](../docs/verification/server-choices/verify.cjs) · [생성 성공 → 선택 화면 이동 시점 강제 검증](../docs/verification/server-choices/transition.cjs) · [화면 폭·실패 코드](../docs/verification/server-choices/extra.cjs) · [격리 MySQL 실연동 검증](../docs/verification/server-choices/live.cjs) · [실서버 이동 반복 검증](../docs/verification/server-choices/live-transition.cjs) · [실서버 브랜드·디자인](../docs/verification/server-choices/live-brand-design.cjs)

네 번째 단위는 후보 확정(D-CH-05)과 다섯 단계 정리 만들기·확인(D-CP-01·02)을 서버에 연결한다(`choiceSync.approve`, `app/checkpointSync.js`, `services/api/checkpoints.js`, `CheckpointPage`). 확정은 지금 고른 후보의 저장 대기 입력을 먼저 저장하고 같은 항목 큐에서 그 시점의 항목 version으로 보낸다. 저장하지 못했거나 새 후보를 준비 중이면 보내지 않으며, 후보 묶음·선택이 저장하는 사이 바뀌었으면 보고 있던 후보가 아니므로 확정하지 않는다. 409는 최신 상태만 읽고 다시 보내지 않으며, 응답을 모르는 실패(통신 오류·5xx)도 다시 보내지 않고 D-ON-01로 같은 후보·같은 문장이 확정됐는지 확인한다. 확정·결과 버전은 응답의 `results`로만 안내하고(화면에서 `recordResult`로 만들지 않음, `resultHeads`는 본문이 아니므로 쓰지 않음), 확정이 저장된 뒤 D-ON-01 재조회가 실패하면 확정을 반복하지 않고 ‘진행 상태 다시 확인하기’로 상태만 다시 읽는다. 이동 위치는 재조회한 최신 자료로 정한다(첫 방향 → 처음 이야기 정리, 브랜드·디자인 → 처음 열린 항목 또는 정리). 정리 화면은 진입할 때 한 번 이 단계의 입력을 저장하고 D-ON-01을 읽어, 정리가 없거나(NOT_BUILT) 입력이 바뀐(STALE·NEEDS_RECHECK) 때만 D-CP-01을 요청한다(현재 입력의 READY·ACCEPTED는 다시 만들지 않으며 단계 key는 ABOUT·START·BRAND·PRODUCTS·DESIGN). 입력이 바뀐 이전 정리는 내용을 보이지 않고 새로 만든다. 확인은 사용자가 본 정리의 `version`과 `inputHash`를 그대로 보내고(서버의 현재 해시로 바꿔 보내지 않음), CHECKPOINT_INPUT_CHANGED면 확인하지 않고 정리를 다시 만들어 보여 준 뒤 사용자가 다시 확인하게 한다. VERSION_CONFLICT·CHECKPOINT_NOT_BUILT·STAGE_NOT_READY는 원인을 나눠 안내하며 가드를 풀지 않는다. 확인이 반영된 뒤(재조회로 ACCEPTED 확인) 다음 단계로 이동하고, 완료 여부는 서버 `status.complete`만 따른다. 상품·사진 화면은 연결하지 않았다. 검증: [모의 HTTP(계약 fake)](../docs/verification/server-checkpoints/verify.cjs) · [실서버 문답 전체 흐름](../docs/verification/server-checkpoints/live.cjs) · [실서버 상품·디자인 정리](../docs/verification/server-checkpoints/live-design.cjs)

⑥ 제작·결과물 화면은 D-WK-01~04와 D-RS-01을 사용한다. 제작 목록과 결과물은 서버 순서대로 마지막 페이지까지 읽는다. 제작 상세는 주소의 ID로 별도 조회한다. 생성 재시도는 이 탭에 보관한 같은 키·같은 본문을 보내며, 0~3단계 수정은 작업별 큐에서 서버의 문자열 version으로 저장한다. 미저장 입력은 `ax-coaching-platform:server-work:recovery:<ID>`에 기준 version과 함께 보관한다. 완료·공방·결과함의 내보내기는 서버가 확정한 해당 버전의 본문으로 실행한다. 실제 소개글 작성과 검토는 후속 범위다. [⑥ 모의 HTTP 검증](../docs/verification/server-work/verify.cjs) · [빈 격리 서버부터 이어지는 화면 검증](../docs/verification/server-products/live.cjs) (`--isolated --with-work`) · [파일 형식 검증](../docs/verification/server-work/exports.cjs)

## 기준 자료

사용자 확정 요구사항 → 2026-11-19 첨부본 → 기존 문서 순으로 적용한다. 원본 파일명은 `DEPTH_latest.zip`, SHA-256은 `156789e462dcc6fb193fd6fa27045ab99db65415d0890bedb4e48f260fc720ed`다. 비교한 React 코드는 `origin/develop`의 `859e20d38d7806076d63f522c00f5ed190193237`이다. 아래 비교는 소스 정적 분석이며 이번 개정에서 앱을 실행하지 않았다. 단, `/work` 제작 첫 화면은 `0976a4e55c1053c8f4358b704545898f5d80fabb` 위의 구현을 원본 `management.html`의 최종 `/work`와 같은 뷰포트에서 실행해 비교했다. 제작 작업 초안(`/work/new`, `/work/projects/:projectId`)은 `271506bd94fa513b26264d45111efc2954c27f8c` 위의 구현을 원본 `management.html`의 `#/work/new`와 작업 0·1단계와 같은 뷰포트(1440·768·390px)에서 실행해 비교했다. 관리 영역 개편(셸·발행·판매·기회·공방·결과물·상품)은 `43cacd28690b71d4751cfda7da95091b91f77338` 위의 구현을, 예시 업무 기록을 비우고 공방·작가 정보를 검증 자료와 맞춘 원본 `management.html`의 최종 화면과 1440·1280·1024·768·390·320px에서 실행해 비교했다([검증 스크립트·결과](../docs/verification/management-layout/README.md)). [원본 디렉터리](../docs/reference/depth-2026-11-19/) · [과거 v3.23 보관본](../docs/reference/depth-v3.23/)

| 첨부 파일 (원본 디렉터리 기준) | 확인할 내용 |
| --- | --- |
| `README.txt`, `index.html`, `management.html` | 두 진입점의 용도, 실제 CSS·클래식 스크립트 로드 순서 |
| `js/bootstrap-questions.js`, `js/bootstrap-management.js`, `js/core.js` | 빈 문답과 예시 관리 데이터의 초기화, 브라우저 저장과 사진 참조 |
| `js/questions.js`, `js/question-fields.js`, `js/region.js`, `js/checkpoints.js` | 단계·입력·선택·지역·정리 확인·재개 조건 |
| `js/flow-map.js`, `js/views.js`, `js/management.js`, `js/actions.js`, `js/events.js` | 흐름·메뉴·기본 화면과 이벤트. 최종 화면은 뒤에서 재정의하는 함수까지 추적한다. |
| `js/task-flows.js`, `js/task-design.js`, `js/studio.js`, `js/account.js`, `js/workshop.js` | 집중 작업, 관리 대시보드, 설정, 최종 공방 보드·별칭·저장 동작 |
| `css/base.css`, `css/task-flows.css`, `css/task-design.css`, `css/studio.css`, `css/workshop.css` | 공통 토큰에서 문답·제작·공방별 최종 레이아웃까지 HTML 적용 순서로 확인 |
| `assets/fonts/`, `assets/images/`, `js/assets.js`, `js/visual-assets.js`, `js/vendor/jszip.min.js` | SUITE·예시 이미지, 로고·내보내기용 글꼴 데이터, ZIP 생성 |

## 현재 구현됨

React/React DOM 19.3.1, Vite 8.3.5, react-router-dom 7.18.5는 프론트 잠금 파일 기준이다. JavaScript·BrowserRouter의 중첩 Route·Outlet과 CSS Modules를 유지한다. 백엔드는 Java 21, Spring Boot 4.1.2, Gradle Wrapper 9.8.2, JPA·MySQL 구성이며 현재 업무 컨트롤러는 없다.

`src/App.jsx`와 `src/app/navigation.js`에서 문답과 관리를 분리한다. 루트(`/`)는 신규 방문을 소개로, 완료 전(완료 뒤 답을 바꿔 조건이 풀린 경우 포함)에는 마지막 문답 위치와 query를 선행 조건에 맞춰 복원한다(해석할 수 없으면 소개). 실제 완료 조건(`flowComplete`)을 갖추었으면 저장된 `mode`(`questions` 포함)·`managementPath`와 관계없이 항상 `/work`를 연다(`questionRoutes.js` `getEntryPath`). 이전 단계가 남긴 `managementPath`·`mode`는 지우거나 이관하지 않고 읽지 않으며, 관리 화면을 열어도 갱신하지 않는다(저장 형식 변경 없음). 미완료 상태의 관리 직접 접근은 가장 먼저 필요한 문답으로 보낸다. 완료 화면의 관리 진입 버튼과 완료 후 소개 화면의 ‘관리 화면으로’는 `/work`(`managementDefaultPath`)를 연다. 완료 상태에서 등록된 관리 주소를 직접 열거나 새로고침하면 그 화면과 유효한 query를 그대로 보여주고, 미등록 주소(임의의 `/work/*` 포함)는 관리 셸 안의 404 안내를 유지한다. 복구용 query(`recovery`, `panel=recovery`)는 루트 진입 판단으로 한 번 replace 이동한다.

| 순서·경로 | 화면과 이동 조건 |
| --- | --- |
| `/questions/welcome` | 신규 작업 소개, ‘작가님 이야기 시작하기’. 이미 입력한 작업에는 소개를 반복 강제하지 않음 |
| `/questions/about` | 이름·작업 분야 필수. 작품, 재료·기법, 공방명, 활동 기간, 지도 지역, 링크의 선택 정보 6화면. 미정 이름을 사실로 채우지 않음 |
| `/questions/checkpoint/about` | 작가 정보 정리·확인 후 처음 이야기 |
| `/questions/start` | 시작 계기·지키는 생각·단골 고객·바라는 인상·월 작품 목표의 5문답. 기본 답변 → 선택 보충 → 답변 정리, 이후 첫 방향 3안 비교·선택·편집·확정 |
| `/questions/checkpoint/start` | 다섯 답변과 첫 방향 정리·확인 |
| `/questions/brand` | 브랜딩 필요성 안내 3장(다시 보기 가능) → 7영역별 정리·후보·확정 |
| `/questions/checkpoint/brand` | 7영역을 브랜드 중심 / 고객과 작품 / 말과 이미지로 묶어 정리·확인 |
| `/questions/products` 및 `/:productId` | 첫 상품 준비·이어가기. 원본 문답 조건은 이름·소재·양수 가격 |
| `/questions/products/:productId/details` 및 `/details/:step` | 크기·제작 방식·소개 등의 선택 상세 3화면 |
| `/questions/products/:productId/photos` 및 사진 하위 경로 | 보유 사진 일괄 선택(한 번에 최대 5장), 사진 0장 진행 가능. 요청·후보 요청안·원본 검수는 별도 화면; ‘다른 컷 준비’는 사진 목록으로 복귀 |
| `/questions/checkpoint/products` | 상품 기본·선택 상세·사진 수 정리·확인 |
| `/questions/design` | 디자인 5항목별 비교·선택·편집·확정 |
| `/questions/checkpoint/design` | 선택한 디자인 기준 정리·확인 |
| `/questions/complete` | 브랜드·상품·디자인 완료 요약, 견본·내보내기, ‘관리 화면으로 이동’ |

브랜드 7영역의 원본 데이터 이름과 문답 표시를 연결한다.

| 데이터 영역 (첨부본의 브랜드 영역) | 문답 표시 (`questions.js`) |
| --- | --- |
| 미션·비전·가치 | 브랜드의 약속 |
| 에센스·퍼스널리티 | 브랜드의 성격 |
| 브랜드 스토리 | 시작한 이야기 |
| 타깃·제공 가치 | 고객과 전할 가치 |
| 포지셔닝 | 우리 작품을 고를 이유 | 
| 말투·슬로건 | 말투와 문장 |
| 시각 방향 | 눈에 보이는 인상 |

디자인 5항목은 컬러 팔레트(색), 서체 조합(타이포그래피), 로고(이름·로고), 채널별 판형(사용할 곳), 스타일 시트(한눈에 보는 스타일)다. 플랫폼 DEPTH 로고 생성 기능과 혼동하지 않는다.

세부 위치는 `?step=`, `?q=&pane=`, `?view=`, `?intro=`, `?item=&view=`로 표현한다. 이전·건너뛰기는 입력 초안을 보존하고, 건너뛴 답은 생성 근거에서 제외한다. `ChoiceStep`은 후보 비교 → 선택 → 후보별 편집 → 명시적 확정을 담당한다. React는 브랜드 본문 5자 이상, 디자인 본문 비어 있지 않음을 확인한다. 단계 준비 조건과 현재 입력 signature에 맞는 정리 확인 다섯 개가 모두 필요하다. 답이 바뀌면 해당 확인을 다시 받고 나머지 입력은 유지한다.

| React에서 재사용할 코드 | 저장·실패·확정 동작 |
| --- | --- |
| `src/app/onboardingModel.js`, `questionRoutes.js` | 준비 조건, 확인 signature, 세부 위치 보정, 대표 상품 선택. 같은 출처의 결과 본문이 바뀌면 새 버전을 추가하며 확정 기록에서 최신본을 조회 |
| `src/app/OnboardingProvider.jsx`, `onboardingStorage.js`, `photoAssetStorage.js` | localStorage `ax-coaching-platform:depth:onboarding` v2에 단계·입력·후보·편집·확인·위치를 저장. 사진 메타데이터와 IndexedDB `ax-coaching-platform-depth`의 `photo-assets` 원본 Blob을 분리 |
| `src/app/MockJobProvider.jsx`, `src/services/mock/`, `JobDialog` | 진행·실패·재시도·중단, 오래된 응답 차단. 기존 입력·확정본 보존 |
| `src/services/exportService.js`, `ExportDialog`, `BrandSample` | 확정 버전의 TXT·HTML·SVG·PNG·ZIP 생성, PDF용 브라우저 인쇄, 클립보드 복사. 다운로드 요청과 사용자 파일 저장을 구분 |
| `src/app/workDraftModel.js`, `workDraftStorage.js`, `workDraftState.js`, `WorkDraftProvider.jsx` | 제작 작업 초안을 IndexedDB `ax-coaching-platform-depth-work`에 저장. 읽기·revision 비교·쓰기를 readwrite 트랜잭션 하나에서 처리해 탭 사이 저장을 직렬화, 최초·수정 저장 구분, 생성 동일성 검사, 손상·미래 버전 쓰기 차단, 이전 localStorage 기록 이관, BroadcastChannel로 다른 탭 갱신. 문답 v2·사진 원본 DB와 분리 |
| `src/app/workDraftRecovery.js` | 저장하지 않은 입력을 작업별로 이 탭의 sessionStorage에 임시 보관(마지막 성공 저장본과 구분, 저장 완료 아님) |
| `src/components/work/` | 집중 작업 셸(`WorkFocusShell`), 작업 행 목록, 제작 작업 저장소 차단 안내 |
| `src/components/layout/`, `src/components/common/`, `src/components/questions/` | 문답과 관리 Layout, 메뉴, 폼, 버튼, 상태 표시, 모달과 초점 복귀를 공유 |

인식 가능한 v1 기록은 첫 v2 저장 전에 기존 백업이 없을 때 `:v1-backup`으로 원문을 보존한다. `stages`가 객체인 v2는 필드별 정규화를 적용한다. 읽을 수 없는 기록과 미래 버전은 자동 쓰기를 막는다. 저장 실패 시 입력을 유지하고 화면에 시연용 저장 상태를 표시한다.

### 관리 셸과 화면 (구현됨, 첨부본 최종 화면 기준)

원본의 최종 관리 화면은 `views.js`의 `shell`·`renderView`를 `account.js` → `studio.js` → `workshop.js`가 차례로 재정의한 결과다(`studio.js`의 `studioPage`·`studioWorkView`·`studioPublishView`·`salesView`·`studioCustomerView`·`opportunitiesView`·`approvalsView`·`resultsView`·`productsView`, `workshop.js`의 `shell`·`wsHome`·`groupFor`). CSS는 `base.css` → `studio.css` → `workshop.css` 적용 순서의 최종 계산값을 옮겼다. `management.html`의 예시 부트스트랩(`seed(true)`, 계정·공방 저장소)은 옮기지 않았다.

| 원본 메뉴·화면 | React 경로 | 현재 동작 |
| --- | --- | --- |
| MAIN 관리 셸 | `AppLayout`·`Sidebar`·`MobileNavigation` | 그라데이션 표면과 상단 위치·알림·공방·로그아웃. 701px 이상은 왼쪽 트리거 또는 상단 햄버거로 여는 메뉴, 700px 이하는 하단 메뉴를 쓴다. 메뉴는 홈·제작·발행·판매·기회·공방 6개다. |
| 제작 `studioWorkView` | `/work`, `/work/library`, `/work/new`, `/work/projects/:projectId` | 문답 자료·제작 초안 읽기, 새 작업 생성·재개·0~3단계 저장(아래 ‘제작 작업 초안’). ‘나의 브랜드 보드’ → `/workshop` |
| 발행 `mxPublishing`·`studioCalendar` | `/work/publishing`, `/work/calendar` | Asia/Seoul의 오늘 표시, 월 이동·날짜 선택, 일정 추가 안내. 다음 소식 카드는 채널과 등록 상품 사진 견본 또는 빈 사진 상태를 보여준다. |
| 승인함 `mxApprovals`·단골 문자 | `/work/approvals`, `/work/messages` | 승인함에 검토 상태 범례와 화면 견본을 둔다. 단골 문자는 내용·수신 동의·명단·예약·비용을 표시한다. 두 화면에서 발행 일정으로 돌아갈 수 있다. |
| 소식 준비 `focusMessageView` | `/work/messages/new`, `/work/messages/:messageId` | 새 소식 경로에서 게시물·문자별 6단계 안내를 이동한다. 예약·검토 링크는 해당 안내 단계로 바로 연다. 상세 ID는 조회 미연동 안내와 목록 복귀를 제공한다. |
| 판매 `mxSales`·고객 반응 `mxCustomers` | `/growth/sales`, `/growth/sales?tab=customer` | 지표 3개, 기간·단위가 있는 차트 빈 상태, 고객의 말, 주문·출고 영역. 기존 채널 탭과 한글 고객 반응 주소를 유지한다. 고객 원문과 문의는 조회 미연동 상태로 표시한다. |
| 채널 연결 `mxChannels` | `/settings/channels` | 쿠팡·스마트스토어·인스타그램 카드에 아이콘, 수집 자료와 연결 상태, 방법 안내를 둔다. 판매에서 열면 해당 탭으로, 직접 접근하면 공방으로 돌아갈 수 있다. |
| 기록 리포트 `focusReportView`·`designReportVisual` | `/growth/report` | 기록 유형 → 판매 기간 또는 고객 채널 → 조회 미연동 기록 확인 → 활용. 선택은 페이지 안에서 유지된다. 파일 받기는 비활성이며 고객 반응과 새 제작으로 이동할 수 있다. |
| 기회 `mxOpportunities`·`focusOpportunityView` | `/growth/opportunities`, `?saved=1`, `/growth/opportunities/:opportunityId` | 목록과 보관함에 각각 미연동 안내를 둔다. 공방 소개서 견본에 확인된 브랜드 버전이 있을 때 표시한다. 공고 상세는 조회 안내, 3단계 개요와 목록 복귀를 제공한다. |
| 사업·제안 문서 `mxDocuments`·`focusNewView(true)`·`focusProjectView(id, true)` | `/growth/documents`, `/growth/documents/new`, `/growth/documents/:documentId` | 사업계획서·IR·협업 제안서의 표지 견본과 기존 문서 영역. 유형을 선택하거나 목록으로 돌아갈 수 있다. 상세 경로는 조회 준비 상태와 단계 개요를 보여준다. |
| 공방 `mxWorkshop`·`wsHome` | `/workshop` 및 별칭 `/brand`·`/account`·편집 없는 `/brand/document` | 대표 작품·브랜드 기준 두 열과 공방 보드. 확정 팔레트·서체·심벌·스타일, 인증된 사진을 넣은 두 가지 포스터, 발행 달력, 브랜드 문장 1·3·6을 표시한다. 제작·게시물 안내·문서 내보내기·기준 수정·이력으로 연결한다. |
| 결과물 `mxResults` | `/work/exports`, `/assets/results` | D-RS-01의 전체 페이지를 읽어 유형과 확정 버전, 공방 이름, 실제 본문 또는 디자인 견본을 보여준다. 유형 탭(←/→ 키), 확정 본문 상세, 해당 버전을 선택한 내보내기, 작업 복귀가 있다. W2-7부터 확정한 상품 소개글도 ‘상품 소개글’ 유형으로 함께 보인다(아래 ‘결과물 화면: 확정 상품 소개글’). |
| 상품 `mxProducts` | `/assets/products` | D-ON-01 상품 정보와 D-IM-03 대표 사진을 나란히 보여준다. ‘상품 등록’과 ‘상품·사진 이어서 준비’로 집중 작업을 연다. |
| 상품·사진 집중 작업 `focusProductView`·`focusPhotoView` | `/assets/products/new`, `/assets/products/:productId`와 편집·사진 하위 경로 | `WorkFocusShell`에서 기존 상품 문답의 편집·검증·복구·사진 요청·검수를 재사용한다. 저장 뒤 서버 요약을 표시하고, 상품 정리를 다시 확인해야 하면 확인 뒤 목록이나 작업으로 돌아간다. |
| 브랜드·디자인 기준 `focusCriteriaView` 및 이력 | `/brand/document?edit=1`, `/brand/design`, `/brand/changes` | 브랜드 7영역·디자인 5항목은 `WorkFocusShell`에서 확정 자료를 한 항목씩 표시하고 기존 문답으로 수정할 항목을 연다. 이력은 관리 셸에서 D-RS-01의 브랜드 문서 버전·확정 시각·본문을 읽는다. 문서 내보내기는 `BrandExportDialog`를 사용한다. 변경 사유·전후 비교·수정 제안은 준비 중이다. |
| 공방 프로필·설정·도움 | `/account/settings/profile`, `/workshop?panel=settings`·`?panel=help` | 프로필은 서버의 공방 정보와 월 목표를 표시한다. 기존 작가 소개·처음 이야기 문답에서 수정하고 필요한 정리를 다시 확인한다. 설정은 판매 채널·요금제·백업 안내·로그아웃, 도움말은 계정별 저장·임시 입력 복구·PDF 인쇄 저장을 안내한다. |
| 요금제·운영팀 문의 | `/settings/billing`, `/help/inquiries`, `/help/inquiries/:inquiryId` | 이용 상태·요금제·충전 선택과 이력, 문의 입력·목록·상세 틀을 제공한다. 이용 정보·결제·문의 접수 및 답변 조회는 미연동이다. |
| 펀딩 | `/funding` | 관리 셸 안의 `StudioPreparationPage`에서 준비 중 상태와 기회 링크를 제공한다. |
| 이전 주소 | `/account/settings` → `/workshop?panel=settings`, `/account/help` → `/workshop?panel=help`, `/profile`·`/brand/document?panel=profile` → `/account/settings/profile`, `/products` → `/assets/products` | replace 이동. |

메뉴 활성은 원본 `groupFor` 최종값(`views.js` → `account.js` → `studio.js` → `workshop.js` 재정의)을 따른다(`getManagementMenu`): 발행 = `/work/publishing`·`/work/messages*`·`/work/approvals`·`/work/calendar`, 제작 = 그 밖의 `/work*`·`/assets/*`·`/settings/billing`, 판매 = `/growth/sales`·`/settings/channels`, 기회 = 그 밖의 `/growth/*`·`/funding`, 공방 = `/workshop`·`/brand*`·`/help/*`·`/account*`. `/settings/billing`은 원본처럼 제작이다(원본 `groupFor`는 남은 주소를 모두 제작으로 보낸다. 화면의 상위 링크는 들어오는 곳인 ‘공방으로’). `/funding`은 원본에 화면이 없는 이전(IEUM) 주소라 원본 기준이 없고, 준비 중 화면의 상위 링크·안내가 기회이므로 메뉴도 기회로 둔다. 원본 `studioPage`·`page()`의 하위 메뉴 줄은 최종 CSS에서 보이지 않아 하위 주소는 화면 안의 링크·탭으로만 오간다(원본과 같음).

UI-6A는 v28 `DEPTH_MAIN_v26.html`의 최종 렌더링을 기준으로 한다. 발행·판매·기회는 원본의 약 7:4 두 열과 카드 구성을 반영하고 좁은 화면에서 세로로 배치한다. 집중 작업은 `WorkFocusShell`을 공유한다. 발행 견본은 인증된 상품 사진을 사용하고 공방 소개서 견본은 서버 문답과 확정 브랜드 자료를 사용한다. 소식·일정·고객 명단·판매·문의·공고·사업 문서 조회는 미연동으로 표시한다. 달력, 기록 리포트와 새 문서 선택은 해당 화면의 상태에만 반영된다.

UI-6B는 `main-v25.js`의 공방·프로필·요금제·문의·이력과 `workshop.js`의 보드·설정·도움을 반영한다. Chromium 모의 HTTP(1280×720, 390×844)에서 원본과 레이아웃을 비교하고 사진 디코딩·빈 상태·재시도, 문답 수정·저장·재확인, 브랜드 문서 내보내기 진입, 버전 조회·상세·재시도, 로그아웃·보호 경로를 확인했다. 실제 외부 AI 호출은 0회다.

원본과 의도적으로 다른 점:

- 사이드바: 원본은 hover와 `:focus-visible`만으로 연다. React는 같은 hover·초점 열기에 더해 트리거 클릭·탭·Enter(현재 메뉴로 초점 이동), Escape(닫고 트리거로 초점 복귀), 바깥 누르기, 초점 이탈 닫기, `aria-expanded`·`aria-controls`를 더했다. 1024px 이상 터치 기기(`pointer: coarse`)에서는 숨은 14px 가장자리를 찾기 어려워 트리거를 24px로 넓히고 손잡이를 보인다. 닫힌 사이드바는 `visibility: hidden`이라 Tab 순서에서 빠진다. 사이드바 초점 테두리는 어두운 배경에서 보이도록 흰색이다.
- 고정 줄과 초점: 원본은 Tab 초점이 고정 하단 메뉴(1023px 이하, 72px)나 집중 작업 화면의 고정 하단 버튼 줄(142px, 700px 이하 132px) 뒤로 들어갈 수 있다. React는 해당 셸이 있을 때만 문서에 `scroll-padding-block-end`(줄 높이 + 12px, `html:has(셸)`)를 두어 초점 요소가 줄 위에 오게 한다(WCAG 2.4.11). 실제 브라우저 200% 확대(CSS 높이 약 340px)에서 이 차이가 없으면 `/work` 목록 행·공방 ‘모두 보기’·달 이동 버튼이 하단 메뉴에, 제작 편집의 작업 이름 입력이 하단 버튼 줄에 가려졌다.
- 화면 전환 시 제목(`h1`, tabindex -1)에 초점을 옮겨 알린다(같은 화면의 query 변경은 제외). 이 프로그램 초점에는 테두리를 그리지 않는다. 그래서 화면을 연 뒤 Shift+Tab 한 번이면 메뉴 트리거에 닿는다.
- 알림: 원본은 예시 일정 목록을 띄운다. React는 기록이 없어 ‘새 알림이 없어요.’ 대화상자다.
- 공방은 최종 MAIN `mxWorkshop`의 대표 작품 배치와 `wsHome`의 콘텐츠·달력·문장 영역을 사용한다. 사진·문구·디자인은 계정에 저장된 자료를 사용하고 미등록 사진은 빈 상태로 표시한다. 프로필 저장은 기존 문답으로 연결하고, 전체 자료 백업은 준비 중 상태다.
- 비활성 이유: 원본에는 없는 짧은 이유 문구(`PendingNote`, 11px)를 비활성 버튼 바로 곁에 두고 버튼의 `aria-describedby`로 연결했다. 머리말 버튼의 이유는 `StudioPage`의 `note`로 버튼 아래(600px 이하는 버튼 왼쪽)에, 카드·빈 상태 안 버튼의 이유는 버튼 바로 아래(`PendingAction`)에 둔다. 머리말과 첫 카드 사이에는 안내를 두지 않아 첫 카드 위치는 원본과 같다(1440~768px 차이 0, 390px 0~4px, 320px 발행만 12px). 대신 이유가 붙은 카드는 그만큼 높아진다(채널 카드 24px, 상품 카드 17~24px, 고객 원문·질문 패널 21~26px, 승인함·서류 빈 상태는 좁은 폭에서 16~47px). 이유를 숨기거나 겹쳐 두지 않는다.
- 글자색: 원본 보조 글자색(예: `#85877c`·`#83867a`·`#93978a`·`#a5aa99`, 공방의 연두 계열 `#95ad7a`·`#a2af93`)은 배경 대비 2.1~4.4:1이라 같은 색조에서 WCAG AA 4.5:1을 넘도록 어둡게 했다. 견본 안 작은 글자 투명도는 .65 → .8.
- 판매 탭: 원본은 화면 상태(`state.filters.sales`)지만 React는 새로고침·직접 접근에서도 유지되도록 `?tab=`(알 수 없는 값은 전체)로 둔다.
- UI-6A의 채널 연결과 사업 문서는 v28 MAIN 카드 및 화면 안의 복귀 링크를 사용한다. 원본의 업무 예시는 조회 미연동 안내와 문서·상품 사진 견본으로 대체했다.
- 결과물과 내보내기(UI-5C): 유형 탭과 전체 확정 이력을 유지한다. 목록과 상품 소개글의 `ExportDialog`는 형식 선택 → 옵션·본문 확인 → 실행 결과를 같은 창에서 보여준다. PDF는 인쇄 창을 열었다고 안내하며 파일 다운로드는 브라우저에 요청한 상태를 표시한다.
- `/work`: 머리말 눈썹 글은 원본처럼 공방명(없으면 ‘MY STUDIO’)이다(이전 React의 ‘공방명 · 호칭’은 사이드바 공방 진입이 생겨 되돌렸다). 페이지 여백·머리말은 공통 관리 스타일(`studio.module.css`)로 옮겼다.

`WorkPage` 본문의 배치·크기·글자·간격·모서리·그림자·배경·테두리와 반응형 경계(1199/860/600px)는 원본 계산값에 맞춰 `WorkPage.module.css`의 페이지 범위 변수로만 적용했다. 공통 토큰은 바꾸지 않았다. 사진이 없으면 칠보 팔찌 AI 콘셉트 이미지 대신 원본 상품 빈 사진(`.st-product-empty`) 구성으로 대표 상품명을 안내한다. 이어갈 작업이 있으면 그 작업의 상품 사진(없으면 대표 상품)을 쓴다. 히어로 보조 문장은 ‘N개 진행 중 · 입력과 선택은 저장되어 있어요.’ 대신 이 브라우저의 시연용 저장임을 밝힌다. 작업 행은 원본 `.st-project-row`이며 `유형 · v{버전}` 자리에 `유형 · 저장 시각`을 둔다(초안에는 확정 버전이 없다). 보조 글자색은 같은 색조에서 배경별 WCAG AA 4.5:1을 넘도록 조금 어둡게 했다.

### 제작 작업 초안 (구현됨, 브라우저 시연용)

원본의 최종 동작은 `task-flows.js`가 재정의한 `renderView`(`/work/new` → `focusNewView`, `/work/projects/:id` → `focusProjectView`)와 `task-design.js`가 재정의하고 `workshop.js`가 감싼 `focusShell`이다. 원본은 결과물을 고른 뒤 ‘이 작업 시작하기’에서 `createProject`(제목 = 첫 상품명 또는 공방명 + 유형, 첫 상품 선택, `작성 중`)로 작업을 만들고 8단계 집중 화면으로 이동한다. 여기서 ‘초안’은 AI가 쓴 글이 아니라 작가가 입력한 작업 준비 정보다.

| 경로 | React 화면과 저장 |
| --- | --- |
| `/work/new` | `WorkNewPage`. 결과물 4종(상품 소개 페이지·SNS 이미지·웹 시안·인쇄물, 저장 값은 원본 `상세페이지`·`SNS 한 장`·`웹 시안`·`인쇄물`) 갤러리. 화면을 열기만 해서는 저장하지 않고 ‘이 작업 시작하기’에서 최초 저장한 뒤 작업 상세로 replace 이동한다 |
| `/work/projects/:projectId` | `WorkProjectPage`. 원본 0~3단계: 상품 선택(소재·양수 가격 확인), 작업 이름(필수), 전하고 싶은 이야기(필수), 구성 방향(직접 입력). ‘다음으로’는 원본 단계 검증 후 저장·이동하고, ‘이전으로’와 ‘지금 저장하기’는 검증 없이 저장한다. 저장한 단계(`step`)에서 다시 열린다. 없는 ID는 ‘작업을 찾을 수 없어요.’와 ‘목록으로’를 보이고 새 작업을 만들지 않는다 |
| `/work/library` | `WorkLibraryPage`(원본 `studio.js`의 ‘모든 작업’). 저장한 초안 전체 |

- 저장: IndexedDB `ax-coaching-platform-depth-work`(버전 1, 저장소 `records`, 키 `drafts`), 값 `{ version: 1, works: [...] }`. 이전 단계의 localStorage `ax-coaching-platform:depth:work-drafts` v1 기록은 IndexedDB 기록이 없을 때 같은 트랜잭션에서 한 번 옮기고(알 수 없는 필드 포함) 원문은 지우지 않는다. 레코드 필드는 `id`(`work-` + UUID), `type`, `title`, `productId`(문답 상품 ID 참조), `context`, `concept`, `status`(`draft`, 표시 ‘작성 중’), `step`(0~3), `revision`(저장마다 1 증가), `createdAt`·`updatedAt`(UTC ISO, Asia/Seoul로 표시)다. 문답 v2 키와 IndexedDB 사진 원본은 읽기만 하며 바꾸지 않는다. 상품은 참조만 두고 스냅샷·사진 Blob·base64를 복제하지 않는다. 문답 상품이 바뀌어도 작업 입력은 그대로이며, 참조한 상품이 없으면 ‘상품 기록 없음’과 다시 고르기 안내를 보인다.
- 중복 방지: 새 작업 화면 하나의 요청(ID·생성 시각 포함)을 연속 클릭·실패 후 재시도에 그대로 다시 보낸다. 저장소는 같은 ID에 유형·초기 입력·생성 시각이 모두 같을 때만 기존 작업을 돌려주고, 다르면 성공으로 표시하지 않는다(`id-taken` 안내 후 새 ID로 재시도). 선택을 바꾼 재시도와 화면을 다시 연 경우는 새 ID다. 저장이 진행 중이면 다음 클릭을 무시한다. 수정 저장은 같은 ID를 유지한다.
- 동시 저장: 모든 쓰기 경로(최초 저장·수정 저장·기록 보관 후 재시작·이관)가 readwrite 트랜잭션 하나 안에서 저장소를 읽고, 대상 레코드만 바꿔 쓴다. 같은 저장소의 readwrite 트랜잭션은 탭(연결)이 달라도 브라우저가 만든 순서대로 하나씩 실행하므로(IndexedDB 명세의 트랜잭션 순서 규칙), 다른 작업의 변경이나 새 작업이 통째로 사라지지 않는다. 같은 작업을 같은 revision에서 동시에 저장하면 먼저 커밋한 쪽만 저장되고, 늦은 쪽은 트랜잭션 안에서 revision 차이를 보고 쓰지 않은 채 충돌을 안내한다. 저장 완료는 커밋 뒤에만 표시한다. 다른 탭에는 BroadcastChannel로 다시 읽기를 알린다. 화면의 입력을 자동 병합하거나 바꾸지 않는다.
- 충돌 안내: ‘다른 탭에서 이 작업이 저장됐어요.’와 ‘최신 저장본 불러오기’를 보인다. 불러오면 화면에서 고친 내용은 ‘이전 입력’으로 남아 다시 적용하거나 버릴 수 있다.
- 실패: 쓰기 실패(용량 부족·그 밖의 실패)는 트랜잭션을 취소해 기존 저장본을 그대로 두고, 입력을 유지한 채 role=alert 안내와 ‘다시 저장하기’를 보인다. 실패한 입력은 목록에 나타나지 않는다. 손상·구조 오류(빈 ID·중복 ID 등)·미래 버전은 빈 목록으로 보지 않고 쓰기를 막는다. 사용자가 ‘기존 기록을 따로 보관하고 새로 시작하기’를 누를 때만 원문을 `drafts:unreadable-<시각>` 키(이전 localStorage 기록이면 `…:work-drafts:unreadable-<시각>`)에 옮기고 새로 시작한다. 문답 저장 안내와 섞이지 않도록 안내문에 ‘제작 작업’을 밝힌다.
- DB 열기 실패: 열기 오류(`UnknownError` 등)와 사용 중 연결 끊김 뒤 다시 열기 실패는 ‘저장소를 열 수 없어요’, 더 높은 버전의 DB(`VersionError`)는 ‘더 새로운 버전’ 안내로 차단한다. 이때는 기록 보관 후 재시작을 제안하지 않는다. 목록·모든 작업 화면은 빈 목록이나 ‘0개’로 보이지 않는다. 새 작업 시작은 비활성이고, 작업 상세는 ‘작업을 열 수 없어요.’(없는 작업 안내 아님)이다. 열려 있던 편집 화면은 입력과 탭 임시 보관을 유지하고, 작업이 없어졌다고 안내하지 않고 저장 오류와 ‘다시 저장하기’를 보인다. 실패한 트랜잭션은 아무것도 쓰지 않으므로 기존 기록, 이전 localStorage 원문(이관하지 않고 백업 키도 만들지 않음), 문답 v2, 사진 DB는 그대로다. 원인이 해소되면 편집 화면은 ‘다시 저장하기’로, 목록·새 작업은 새로고침으로 다시 읽는다.
- 미저장 입력 복구: 입력할 때마다 작업별로 이 탭의 sessionStorage `ax-coaching-platform:depth:work-draft-recovery:<작업 ID>`에 `{ version: 1, workId, input, stale }`를 보관한다(`input`·`stale` = `{ baseRevision, fields, at }`). 브라우저 뒤로·앞으로, 다른 작업 열기, 새로고침 뒤 다시 열면 `baseRevision`이 지금 저장본과 같을 때만 화면에 다시 채우고 ‘이 탭에 임시 보관한 미저장 입력을 다시 채웠어요. 아직 저장하지 않았어요.’와 ‘복구한 입력 버리기’를 보인다. 하단 상태도 ‘저장된 것은 아니에요’로 둔다. 저장본이 그 뒤 바뀌었으면 자동으로 채우지 않고 ‘이전 입력’ 내용을 보여 ‘이전 입력으로 바꾸기’(화면에만 적용, 저장해야 반영)·‘이전 입력 버리기’를 고르게 한다. 저장 성공, 복구한 입력 버리기, ‘저장하지 않고 나가기’ 뒤에 정리한다. 보관 실패는 role=alert로 알리고, 읽을 수 없는 보관 입력은 사용자가 지우기 전까지 덮어쓰지 않는다. 탭마다 따로 보관해 다른 탭과 섞이지 않고, 키에 작업 ID를 넣어 다른 작업과도 섞이지 않는다.
- 재개와 이탈: 새로고침과 직접 URL은 마지막 성공 저장본을 열고, 같은 탭의 미저장 입력이 있으면 위 규칙으로 다시 채운다. 하단 상태는 마지막 저장 시각·저장 중·미저장(임시 보관 여부)·저장 성공·실패를 aria-live로 알린다. 미저장 변경이 있으면 ‘나중에 이어하기’·‘목록으로’에서 대화상자(계속 작성·저장하지 않고 나가기·저장하고 나가기)를, 새로고침·창 닫기에서 `beforeunload` 확인을 띄운다. 집중 화면에는 사이드바·로고·목록 링크가 없다.
- 불러오는 중: 저장소를 읽는 동안 목록은 ‘저장한 작업을 불러오고 있어요.’, 작업 상세는 ‘작업을 불러오고 있어요.’, 새 작업 시작 버튼은 비활성이다.
- 목록 정렬: 원본 `state.projects.slice().reverse()`와 같이 만든 순서의 역순(`createdAt` 내림차순)이다.

원본과 의도적으로 다른 점은 다음과 같다.

- 원본은 입력할 때마다 자동 저장한다(‘입력한 내용은 이 브라우저에 자동 저장돼요.’). React는 단계 이동·‘지금 저장하기’·‘저장하고 나가기’에서만 저장한다. 하단 문구를 저장 상태로 바꾸고, 미저장일 때 ‘지금 저장하기’ 버튼과 이탈 대화상자, 탭별 미저장 입력 복구 안내를 더했다. 마지막 성공 저장본과 저장 전 입력, 실패 재시도, 충돌 감지를 구분하기 위해서다.
- 원본 8단계 중 0~3단계를 연결했다. 진행 표시는 원본처럼 `/ 08`이다. ‘구성 제안 받기’(AI)는 W3-2에서 서버(API.md B15, EP-WC-01~03)에 연결했다: 미저장 입력을 D-WK-04로 먼저 저장한 뒤 그 version으로 접수하고, 진행은 기존 `JobDialog`, 받은 후보 3개는 원본처럼 ‘어떤 방향으로 구성할까요?’ 제목과 선택 카드로 보이며, 고르면 그 본문이 구성 방향으로 저장된다(직접 편집은 기존 D-WK-04). ‘본문 작성하기’(4단계: 본문, 5 확인, 6 활용, 7 완료)는 상품 소개 페이지 작업만 4단계로 들어가고(W1-4-1) 다른 유형은 이유 문구와 함께 비활성이다. 4~7단계는 아래 ‘제작 4~7단계 상품 소개글’이다.
- 원본은 상품 단계를 통과할 때 `sourceProduct`(사진 포함 복제)와 `brandVersion`을 남긴다. React는 상품 ID만 참조한다. 생성 근거 스냅샷은 AI 단계에서 정한다. 기본 상품은 원본 `products[0]` 대신 기존 `primaryProduct`(첫 준비 완료 상품)다.
- 0단계의 ‘상품 정보 보완하기’(‘불러오는 브랜드 기준’ 펼침 안 quiet 버튼)와 상품이 없을 때의 ‘상품 등록하기’(안내 아래 버튼)는 원본 위치에 두되 비활성으로 하고, ‘…화면은 아직 준비 중이에요.’를 `aria-describedby`로 연결한다. 준비 중 화면으로 이동하지 않는다. ‘상품 등록하기’는 문답 완료 조건상 상품이 최소 1개라 실제로는 표시되지 않는다.
- 결과물 미리보기 그림은 원본 예시 사진 대신 대표 상품 사진(IndexedDB) 또는 빈 칸을 쓴다. 공방명이 없으면 원본처럼 ‘나의 브랜드’를 쓴다.
- 없는 작업 안내는 원본처럼 관리 셸 안이 아니라 집중 화면 셸 안에 같은 문구와 ‘목록으로’로 보인다. 최초 저장 뒤에는 `/work/new` 기록을 바꿔, 뒤로 가기로 같은 새 작업 화면에 돌아오지 않게 했다.
- 보조 글자색은 같은 색조에서 WCAG AA 4.5:1을 넘도록 어둡게 했다(원본 2.6~4.0:1). 화살표·＋/−·가운뎃점 장식은 CSS 대체 텍스트(`content: '←' / ''`)로 접근 가능한 이름에서 뺐다. 단계 제목의 프로그램 초점 테두리는 원본처럼 그리지 않는다. 이탈 대화상자는 기존 `Dialog`(767px 이하 전체 화면)를 쓴다.
- 한계: BrowserRouter(데이터 라우터 아님)는 `useBlocker`를 지원하지 않아 브라우저 뒤로·앞으로 이동 자체는 막지 않고, 대신 위의 탭별 임시 보관으로 돌아왔을 때 입력을 복구한다(주소·history 조작 없음). 탭을 닫으면 임시 보관 입력도 사라지며 닫기 전 `beforeunload` 확인만 띄운다. 브라우저가 탭을 복제하면 sessionStorage가 함께 복사될 수 있으나, 기준 revision 확인으로 최신 저장본에 자동 적용하지 않는다. 동시 저장 보장은 같은 브라우저 프로필 안 같은 출처의 탭 사이에 한하며, IndexedDB를 쓸 수 없는 환경(일부 사생활 보호 모드 등)에서는 저장을 차단하고 안내한다. 목록·새 작업 화면의 차단 상태는 같은 화면 안의 다시 확인 버튼 없이 새로고침으로 해소한다. 열기 실패는 테스트에서 `indexedDB.open`·연결의 트랜잭션을 실패시키는 방식과 실제 `VersionError`로 확인했으며, 실제 사생활 보호 모드 브라우저에서는 확인하지 않았다. `/work/new`에서 고른 유형은 저장 전 선택이라 이탈 안내 대상이 아니다.

### 제작 4~7단계 상품 소개글 (구현됨, develop 병합: W1-4-1 진입·재개, W1-4-2-1 본문 편집·직접 저장, W1-4-2-2 AI 초안 받기 접수·추적, W1-4-2-3 결과 반영·이력 초안 보기/고르기, W1-4-3 전체 버전 기록·내용 확인·확정, W1-4-4 활용·완료·확정본 내보내기, W1-4-5 최종·실제 BAZE 검증)

서버 계약은 [API.md B13장](../backend/API.md#writing-w1)(W1)이다. 아래는 W1-4 프론트 연결 때 지킬 화면 규칙이다.

**현재 상태(2026-11-27, `origin/develop` `00e17e6` 확인)**: W1-4 전체가 PR #32로 develop에 병합됐다. 아래 단위별 단락의 ‘develop 병합 전’·‘작업 트리’는 각 단위를 기록한 시점의 상태다. develop에서 상품 소개글(상품 소개 페이지 유형)의 문서 준비·AI 초안 받기·직접 편집·저장·버전 기록·내용 확인·확정·활용·완료·확정본 내보내기·재개가 동작한다. 아직 없는 것: 5단계 AI 검토·개선 제안의 실제 연동(W2-5B, 아래 ‘제작 5단계 AI 검토·개선 제안’), 3단계 AI 구성 제안(‘구성 제안 받기’), 원본 4→5의 결정적 점검(`project-check`), 상품 소개글의 결과물 목록 연동(WU-03), 나머지 세 제작 유형의 본문(WU-01), 판매 채널 활용.

W1-4-1 구현 상태(`feat/frontend-writing-api-integration`, develop 병합 전): `services/api/productDescriptions.js`가 EP-WR-12·13·03을 기존 `client.js`로 부르고 B13.7 DTO(10진 문자열 ID·version, 포인터와 `state`·버전 플래그의 일치, W1 고정값)를 검사한다. 아래 ‘대상’·‘진입’·‘재개 위치’·‘상품이 바뀐 작업’의 읽기 안내를 구현했다(`pages/work/WorkProjectPage.jsx`, 단계 상수와 재개 규칙은 `app/workDraftModel.js`). 진입은 저장할 변경이 없으면(작업 step이 이미 3이고 입력이 저장본과 같으면) D-WK-04를 보내지 않으며, 화면이 4단계 이후여도 D-WK-04의 `step`은 3 이하로만 보낸다(지금 저장하기·저장하고 나가기 포함). 4단계는 문서 상태·현재 글·확정본 번호와 현재 글을 읽기 전용으로 보이고, 초안 받기·‘내용 확인하기’는 이유 문구와 함께 비활성이다. 7단계는 작업·결과물·확정 버전과 확정본을 보이고 ‘본문 수정하기’는 4단계로(화면 위치만), ‘파일 내보내기’는 비활성이다. 4단계의 이전은 3단계, 7단계의 이전은 4단계이며 둘 다 요청 없이 화면 위치만 바꾼다(5·6단계는 아직 없음). EP-WR-12 실패는 반영 여부 불명(통신·5xx·응답 형식)이면 같은 요청의 ‘다시 시도’, 409 `WORK_PRODUCT_CHANGED`는 아래 상품 변경 안내와 ‘상품 단계로 돌아가기’, 422 `PRODUCT_NOT_READY`·`WORK_STEP_INCOMPLETE`(빠진 항목과 해당 단계로 돌아가기)·`VALIDATION_FAILED`(작업 유형), 400, 404(작업 없음: 저장 중단)로 나눠 3단계에 남는다. 상품 불일치는 문서의 `productMatchesWork`와 그 뒤 이 화면에서 저장한 작업 상품을 함께 본다. 본문 저장(EP-WR-08)·문서 미저장 입력 보관은 아래 W1-4-2-1에서 구현했고, 초안 받기(EP-WR-05)·확정(EP-WR-10)·5·6단계·내보내기는 W1-4-2-2 이후다. [모의 HTTP 브라우저 검증](../docs/verification/server-writing/verify.cjs) · [격리 실서버 검증](../docs/verification/server-writing/live.cjs)(2026-11-26: Vite 프록시 → Spring Boot mock 제공자 → 격리 MySQL 8.0.44, 실제 AI 호출 없음. EP-WR-13 null·EP-WR-12 201/200·EP-WR-03 일치와 프론트 DTO 검증, 3→4 진입의 PATCH → POST 순서·변경 없을 때 PATCH 생략, 연속 클릭 요청 1개·동시 준비 6개 → 문서 1행, 새로고침 4단계, 다른 유형 차단(서버 422 `workType`), 같은 상품 작업 A·B 문서 분리, DRAFT → 4단계·CONFIRMED → 7단계, 상품 해제 409와 문서·버전 보존 뒤 상품 복귀로 같은 문서, EP-WR-13 통신·500 실패의 재조회 화면, 준비 응답 유실 뒤 같은 문서, 서버 work.step ≤ 3) 원본 `task-flows.js` `focusProjectView`의 4단계(‘본문을 작성해 볼까요?’, 직접 작성 또는 초안 받기), 5단계(‘내용이 실제 상품과 맞나요?’, 확인 뒤 이 버전 저장), 6단계(‘어떻게 활용할까요?’), 7단계(‘작업을 저장했어요.’, 저장 버전 vN)를 따른다.

W1-4-2-1 구현 상태(같은 브랜치, develop 병합 전): 4단계가 편집 화면이다. 제목(`소개글 제목`, 300자)·본문(50,000자) 칸은 현재 글로, 빈 문서는 작업 이름·빈 본문으로 시작하며 소개글 제목을 바꿔도 작업 이름(D-WK-04)은 바꾸지 않는다. ‘지금 저장하기’·‘저장하고 나가기’는 바뀐 쪽만 저장한다(작업 준비 정보는 D-WK-04, 본문은 EP-WR-08 `{expectedVersion, title, body}`, 둘 다 같으면 요청 없음). 저장 전 서버와 같은 검사(trim 뒤 빈 값, UTF-16 길이, 본문 UTF-8 200,000바이트, 짝 없는 서로게이트)를 칸 오류·초점으로 알리며 앞뒤 공백·줄바꿈은 바꾸지 않는다. 응답(201·no-op 200)은 문서·버전 소속, 현재 포인터·플래그, 보낸 글과의 일치, version 증가를 검사한 뒤 화면 기준이 되고, 확정본은 응답에 없으므로 기준 확정본을 그대로 쓴다(포인터가 다르면 재조회). 저장 중에도 입력할 수 있고, 보낸 뒤 고친 칸은 새 저장본 기준의 미저장 입력으로 남는다. 연속 클릭은 요청 하나다. 409 `VERSION_CONFLICT`는 저장을 멈추고 ‘최신 본문 불러오기’(EP-WR-03, 입력은 ‘이전 본문’), 409 `WORK_PRODUCT_CHANGED`·`productMatchesWork=false`는 칸을 읽기 전용으로 두고 상품 단계로 안내, 404는 저장 중단(새 문서 만들지 않음), 422는 칸 오류로 보인다. 통신·시간 초과·5xx·응답 형식 오류는 다시 보내지 않고 EP-WR-03으로 현재 글을 읽어 보낸 제목·본문과 같으면 저장으로, version이 그대로면 ‘저장되지 않았어요’와 ‘본문 다시 저장하기’, 바뀌었으면 충돌로 본다. 재조회도 실패하면 ‘저장됐는지 다시 확인하기’(재조회만)를 보인다. 확정본이 있으면 상태·현재 글·확정본 번호를 나눠 보이고 확정 뒤 고친 글이면 확정본을 ‘확정본 vN 보기’로 따로 보인다(수정 저장은 새 `MANUAL_EDIT`, 확정 포인터·`confirmedAt` 불변). 미저장 본문은 아래 ‘미저장 본문 임시 보관’ 키에 입력마다 보관하고 같은 version일 때만 다시 채운다. 이탈 대화상자는 바뀐 쪽을 밝히고, 본문을 저장할 수 없는 상태(충돌·상품 변경 등)에서는 ‘저장하고 나가기’를 숨기며, 본문 칸 오류면 나가지 않고 대화상자 안에 알린다. ‘저장하지 않고 나가기’는 작업·문서의 임시 보관 입력만 지운다. 4→3은 화면 이동만 하고 본문 입력은 유지하며, 3단계에서도 ‘지금 저장하기’로 본문을 저장할 수 있다. 초안 받기와 ‘내용 확인하기’는 이유 문구와 함께 비활성이다(5단계 확인·확정은 W1-4-2-2 이후). [모의 HTTP 검증](../docs/verification/server-writing/verify-editor.cjs) · [격리 실서버 검증](../docs/verification/server-writing/live-editor.cjs)(2026-11-26: Vite 프록시 → Spring Boot mock 제공자 → 격리 MySQL 8.0, `ai_job` 행 수 불변).

W1-4-2-2 구현 상태(같은 브랜치, develop 병합 전): 4단계 ‘선택한 구성으로 초안 받기’(현재 글이 있으면 ‘초안 다시 제안 받기’)가 켜졌다(`app/workDocumentGeneration.js`, `components/work/DocumentGenerationDialog.jsx`). 누를 때마다 새 `Idempotency-Key`로 EP-WR-05 `{expectedVersion}`(화면이 기준으로 삼는 **문서** version, 작업 version 아님)를 보내고, 202는 접수로만 보인다. 미저장 입력(본문·작업 준비 정보)이 있으면 ‘저장 후 초안 받기’(기존 저장 함수로 바뀐 쪽 저장 → 성공 응답의 최신 문서 version으로 접수, 저장 실패·충돌·칸 오류면 접수하지 않음)·‘저장하지 않고 초안 받기’(입력·탭 임시 보관 유지, 서버 기준 version)·‘돌아가기’를 묻는다. 작업 조회는 기존 `aiJobTracker`를 그대로 쓰되 문답 스토어와 다른 인스턴스 하나를 탭에 두고(종료 뒤 D-ON-01이 아니라 그 문서의 EP-WR-03을 읽어야 하고 목적을 `PRODUCT_DESCRIPTION`만 받기 때문), `getAiJob`·`cancelAiJob`·`validAccepted`는 받을 목적 목록을 인자로 받는다(기본값은 문답 세 목적이라 문답 검증은 그대로). 상품 소개글 작업은 `productId`가 그 문서의 상품이고 성공 `result`가 `CONTENT_REVISION`·같은 문서 ID·`/api/documents/{문서}/revisions/{버전}` URL일 때만 반영한다(아니면 응답 형식 오류로 보고 계속 조회). 응답을 모르는 접수(통신·시간 초과·응답 형식·5xx·503 `SERVICE_UNAVAILABLE`)는 ‘같은 요청 다시 보내기’(같은 키·같은 version)만 보이고 자동으로 다시 보내지 않으며, 409 `VERSION_CONFLICT`(본문 충돌 안내로 이어짐)·`WORK_PRODUCT_CHANGED`(편집 잠금)·`IDEMPOTENCY_KEY_REUSED`, 422 `INSUFFICIENT_INPUT`(빠진 상품 정보)·`INPUT_TOO_LARGE`, 429 `AI_RATE_LIMITED`(`Retry-After` 동안 ‘다시 받기’ 비활성), 503 `AI_NOT_CONFIGURED`·`AI_QUEUE_FULL`, 404·400은 ‘초안을 요청하지 않았어요’로 나눠 안내한다. 대화상자는 기존 `JobDialog`(처리 과정 이름만 ‘요청 접수·초안 작성·결과 확인’으로 바꿈)이며 첫 조회 전 ‘접수됨’, 그 뒤 `AiJob.simulated`로 ‘모의 생성’/‘AI 생성’, PENDING·RUNNING·조회 오류(작업 실패와 구분, 기존 backoff)·중단 요청·종료를 서버 상태대로만 보이고 진행률은 만들지 않는다. ‘결과 적용 중단’은 D-AI-02이며 RUNNING이면 `cancelRequestedAt`만 기록된 ‘중단을 요청했어요’로 두고 종료까지 조회한다. AI 생성이면 이미 시작한 호출은 비용이 발생할 수 있다고 알린다. ‘닫고 계속 작성하기’·Esc·화면 이탈은 중단이 아니며 조회는 이어지고, 닫아 둔 작업은 4단계의 ‘진행 상황 보기’로 다시 열며 끝나면 대화상자가 다시 열린다. 생성 중에는 새로 받기를 막는다(중단을 요청한 작업은 막지 않음). 문서에 진행 중 작업 포인터가 없으므로(B13.6) 이 탭이 접수한 작업 ID와 응답을 모르는 접수의 키·version만 sessionStorage `ax-coaching-platform:depth:work-document-generation:<문서 ID>`(`{ version: 1, documentId, jobId, pending: { key, expectedVersion, at } }`)에 남겨 새로고침 뒤 같은 작업을 이어 조회하거나 같은 요청을 다시 보낸다(결과 본문은 보관하지 않음, 거절·끝난 작업 확인·‘돌아가기’ 때 지움). 탭을 닫으면 사라지며 그 뒤에도 서버 작업은 끝까지 진행되지만 이 화면에서 따라갈 수 없다(작업 목록 API는 계약에 없음). 성공하면 EP-WR-03으로 문서를 다시 읽어 새 초안이 현재 글이 됐는지(`currentRevisionId` = 결과 버전) 또는 버전 기록에만 남았는지를 알리고, **편집 칸에는 넣지 않는다**. 다시 읽은 문서가 화면 기준보다 새로우면(재조회 실패로 알 수 없을 때 포함) 본문 저장을 멈추고(`generated`) ‘최신 본문 불러오기’로만 푼다(고친 입력은 기존처럼 ‘이전 본문’). 실패·중단은 버전을 만들지 않으므로 다시 읽지 않고 작업의 `errorMessage`와 새 키의 ‘다시 받기’를 보인다. 새 초안의 편집 칸 반영, 생성 중 고친 입력 보호, 이력 초안 보기·선택(EP-WR-07·09)과 `sourceChanged` 표시는 아래 W1-4-2-3에서 구현했다(위의 ‘편집 칸에는 넣지 않는다’·`generated` 멈춤 설명은 W1-4-2-2 당시 동작이다). [모의 HTTP 검증](../docs/verification/server-writing/verify-generation.cjs) · [격리 실서버 검증](../docs/verification/server-writing/live-generation.cjs)(2026-11-26: Vite 프록시 → Spring Boot `AI_PROVIDER=mock`·`BAZE_API_KEY` 비움·동시 실행 1·모의 지연 3초 → 격리 MySQL 8.0.44, `provider <> 'mock'` 작업 0건).

W1-4-2-3 구현 상태(같은 브랜치, develop 병합 전): 성공한 작업 뒤 EP-WR-03으로 다시 읽은 문서와 결과 버전 ID로 판정한다(`app/workDocumentEditor.js` `applyGenerated`). **현재 글 판정은 결과 버전 ID = `currentRevisionId`뿐이며**(가장 큰 `revisionNo`로 추정하지 않음), 그 현재 글이 추적한 작업의 `AI_GENERATED`가 아니거나 같은 version인데 포인터가 다르면 반영하지 않고 ‘결과가 이 상품 소개글의 버전과 맞지 않아’로 알린다. 결과 조회가 실패해도 작업 성공은 그대로이며 오래된 기준 저장을 멈추고, ‘다시 불러오기’(진행 대화상자)나 ‘최신 본문 불러오기’로 읽은 뒤 다시 판정한다.
- 새 초안이 현재 글이 됐으면 기준 저장본을 그 문서로 바꾸고 제목·본문을 편집 칸에 채운다(문서 version·현재 버전 번호 갱신, 확정본 그대로, ‘새 AI 초안(vN)이 … 편집 칸에 채웠어요’). 서버가 이미 저장한 버전이므로 EP-WR-08을 보내지 않는다. 생성 전·생성 중에 고친 입력이 있으면 지우지 않고 ‘이전 본문’(기존 `stale` 자리, 그 입력을 시작한 version·시각)으로 옮기며 ‘이전 본문으로 바꾸기’·‘이전 본문 버리기’와 sessionStorage 복구 규칙은 W1-4-2-1 그대로다. **이전 본문 자리는 하나이므로**, 그 자리에 이미 다른 입력이 있으면 어느 것도 덮어쓰지 않도록 고친 입력을 편집 칸에 그대로 두고(미저장 입력의 시작 version을 보관해 새로고침 뒤에도 유지) ‘편집 칸의 저장하지 않은 입력은 이전 버전의 글에서 시작했고 그 뒤 서버의 상품 소개글이 바뀌었어요’와 서버의 현재 글 요약을 보인다. ‘편집 칸을 서버 글로 바꾸기’는 이전 본문을 정리한 뒤에만 켜진다. 같은 규칙을 ‘최신 본문 불러오기’와 새로고침 복구(보관 입력의 version이 다르고 이전 본문도 있을 때)에도 적용했고, ‘이전 본문으로 바꾸기’는 편집 칸의 미저장 입력과 자리를 바꾼다(전에는 편집 칸 입력을 버렸음). 복구 기록 구조(`{ version: 1, documentId, input, stale }`)는 바꾸지 않았다.
- 현재 글이 아니면(생성 중 직접 저장·다른 탭 저장·입력이나 상품 변경) ‘작업 중 글이나 입력이 바뀌어 새 초안은 기록에만 남겼어요.’와 ‘초안 보기’·‘이 초안 쓰기’·‘안내 닫기’를 보인다(진행 대화상자에도 ‘초안 보기’). 다른 곳의 저장으로 서버 글이 화면 기준보다 새로우면 그 글을 자동으로 넣지 않고 저장을 멈춘다(‘최신 본문 불러오기’). 저장 중에 도착한 결과는 저장이 끝난 뒤 판정하고, 다시 읽은 문서가 화면 기준보다 오래됐으면 화면 기준으로 판정한다(오래된 응답이 최신 상태를 덮지 않음). 같은 version이어도 이력에 초안이 더해졌을 수 있으므로 무시하지 않는다.
- ‘초안 보기’는 EP-WR-07을 검증한 문서·버전 ID로 부르고 응답의 문서·버전·`aiJobId`가 추적한 작업과 같을 때만 제목·본문을 읽기 전용 대화상자(`components/work/GeneratedDraftDialog.jsx`, 기존 `Dialog`)에 보인다. 보기만으로 포인터·편집 칸은 바뀌지 않는다. ‘이 초안 쓰기’는 누를 때만 EP-WR-09 `{expectedVersion: 화면 기준 문서 version, contentRevisionId}`를 보내고, 미저장 입력이 있으면 ‘고친 본문 저장 후 이 초안 쓰기’(EP-WR-08 성공 응답의 최신 version으로 선택)·‘저장하지 않고 이 초안 쓰기’(입력은 이전 본문, 이전 본문 자리가 차 있으면 비활성)를 고르게 한다. 성공하면 돌려받은 DocumentDetail을 기준으로 삼고(새 버전·MANUAL_EDIT 없음, 확정 포인터가 바뀐 응답은 받지 않음), 409 `VERSION_CONFLICT`는 충돌 멈춤, `WORK_PRODUCT_CHANGED`는 상품 안내, 404·422 `REVISION_NOT_AI_GENERATED`는 대화상자 안 안내이며 모두 입력을 그대로 둔다. 응답을 모르면 다시 보내지 않고 EP-WR-03으로 현재 글이 그 초안인지 확인하고, 그것도 실패하면 ‘골랐는지 다시 확인하기’(재조회만)를 보인다. 상품이 바뀐 작업·저장 멈춤 중에는 고르기를 막는다(보기는 됨).
- `sourceChanged`는 서버 값만 쓴다: 이력 안내·진행 대화상자는 작업(D-AI-01)의 값, 미리보기와 현재 글 안내는 조회한 ContentRevision의 최신 값으로 ‘입력이 바뀌기 전에 만든 초안이에요’를 보인다. 현재 글이 AI 초안이면 `sourceChanged`와 관계없이 ‘사실을 확인한 글이 아니에요’ 주의를 함께 보인다(false를 사실 확인으로 표시하지 않음).
- 실패·중단은 버전을 만들지 않으므로 글·확정본·입력을 그대로 두고 결과 안내를 만들지 않는다. 화면을 다시 열거나 새로고침해 같은 결과를 다시 받아도 이미 반영했으면 아무것도 옮기지 않으며(처리한 결과는 생성 상태에 `acknowledge`), 기록에만 남은 초안 안내는 닫거나 고를 때까지 남는다(탭 안 화면 이동 기준; 끝난 작업의 대화상자를 닫은 뒤 새로고침하면 안내는 사라지고 초안은 서버 버전 기록에 남는다). 전체 버전 목록(EP-WR-06)은 W1-4-3이다. [모의 HTTP 검증](../docs/verification/server-writing/verify-results.cjs) · [격리 실서버 검증](../docs/verification/server-writing/live-results.cjs)(2026-11-27: Vite 프록시 → Spring Boot `AI_PROVIDER=mock`·`BAZE_API_KEY` 비움 → 격리 MySQL 8.0, `provider <> 'mock'` 작업 0건). 기존 [verify-generation.cjs](../docs/verification/server-writing/verify-generation.cjs)·[live-generation.cjs](../docs/verification/server-writing/live-generation.cjs)는 이번에 바뀐 ‘편집 칸 그대로·저장 멈춤’ 단언만 새 동작으로 고쳤다(각 머리말에 이유).

W1-4-3 구현 상태(같은 브랜치, develop 병합 전; 계약·백엔드 변경 없음):
- 버전 기록(EP-WR-06, `components/work/RevisionHistory.jsx`·`app/workDocumentRevisions.js`): 4·7단계의 ‘버전 기록 보기’를 펼칠 때만 한 페이지(20개)를 읽는다. ‘전체 버전’·‘확정 이력’(`confirmedOnly=true`, 한 번이라도 확정된 모든 버전)과 다음·이전 페이지를 두고, 각 버전의 번호·제목·생성 방식(‘직접 작성·수정’·‘AI 초안(사실 확인 전)’)·저장 시각과 ‘현재 글’·‘최신 확정본’·‘과거 확정본’(확정 시각)·‘버전 기록에만 있는 AI 초안’·‘입력이 바뀌기 전에 만든 초안’을 목록 응답 값으로만 보인다(가장 큰 번호를 현재 글로 보지 않음). 로딩·빈 목록(‘아직 저장한/확정한 버전이 없어요’)·조회 실패(빈 목록으로 보지 않고 ‘버전 기록 다시 불러오기’)를 나누고, 목록과 화면 기준 문서의 포인터가 다르면(서로 다른 시점의 응답) 섞지 않고 다시 불러오기를 안내한다. 문서가 바뀐 뒤 늦게 온 목록은 버린다. 펼친 동안 기준 저장본이 바뀌거나(저장·초안 선택·확정·최신 본문 불러오기) AI 작업 결과를 받으면(이력에만 더해져 문서 version이 그대로여도) 다시 읽는다. 서버 목록을 브라우저 저장소로 대신하지 않는다.
- 버전 보기: ‘내용 보기’는 EP-WR-07로 제목·본문을 읽기 전용 대화상자(기존 `GeneratedDraftDialog`, 제목 ‘저장된 버전 보기’)에 보이며 포인터·편집 칸·문서 version을 바꾸지 않는다. AI 초안은 기존 ‘이 초안 쓰기’(EP-WR-09, 미저장 입력 보호·`sourceChanged` 안내·응답 유실 재조회 그대로)로 고를 수 있고, 직접 작성본은 읽기만 한다(EP-WR-09는 범용 복원 API가 아님). 새로고침으로 결과 안내가 사라져도 이력의 AI 초안은 목록에서 찾아 고를 수 있다. 고르기는 4단계에서만 한다.
- 4→5 ‘내용 확인하기’(`useWorkDocumentEditor`의 `prepareReview`): 제목·본문 검사(빈 본문은 원본 문구 ‘직접 본문을 작성하거나 초안을 받아주세요.’, 칸 초점) → 미저장 입력이 있을 때만 기존 EP-WR-08 저장(같으면 보내지 않아 이미 저장된 AI 초안을 MANUAL_EDIT로 복제하지 않음) → EP-WR-03과 D-ON-01을 다시 읽어 그 현재 글(문서 ID·version·버전 ID·제목·본문)과 상품 이름·소재·크기·가격을 확인 대상으로 고정한 뒤 5단계를 연다. 저장 실패·충돌·조회 실패(문서 없음 포함)·상품 불일치·현재 글 없음, 저장하는 동안 고친 입력이 있음, 서버 글이 그 사이 바뀜(최신 글을 편집 칸에 불러오고 다시 누르게 함)이면 4단계에 남는다. 진행 중인 AI 작업은 막지 않는다.
- 5단계(`components/work/WorkConfirmSteps.jsx`): ‘내용이 실제 상품과 맞나요?’ — 고정한 글을 읽기 전용으로, 서버 상품 값(입력하지 않은 칸은 ‘입력하지 않았어요’, 가격은 10진 문자열 그대로 자리 구분)과 ‘입력하지 않은 경력·수상·효능·함량이 들어 있지 않은지 확인해 주세요.’를 보인다. AI 초안이면 사실 확인 전 주의와 `sourceChanged` 안내, 생성 중이면 확정 전 새 초안이 현재 글이 되면 확인이 무효가 된다는 안내를 더한다. 확인 중 화면 기준 문서가 바뀌면(이 탭의 AI 초안이 현재 글이 됨 등) 보던 글을 몰래 바꾸지 않고 무효를 알리며 확정을 막는다(‘본문 단계로 돌아가기’). 다른 탭의 변경은 확정 요청의 409로 드러난다. 설명·버튼 문구는 보이는 상품 정보에 맞춰 ‘소재·크기·가격을 확인해 주세요. 확인한 뒤 이 버전을 확정해요.’·‘이 버전으로 확정하기’로 했다(원본의 ‘제작 기간’ 자료는 없음). ‘이전으로’는 요청 없이 4단계다.
- 확정(EP-WR-10): 고정한 version·버전 ID만 보낸다(요청 직전 값으로 바꾸지 않음). 연속 클릭은 요청 하나이며 진행 중 ‘이 버전을 확정하는 중이에요’. 성공(응답의 현재·확정 포인터 = 요청 버전, `state=CONFIRMED`, `confirmedAt`; 반복 응답은 version 증가를 요구하지 않음)을 확인한 뒤에만 6단계로 간다. 409 `VERSION_CONFLICT`·`CURRENT_REVISION_CHANGED`·`DOCUMENT_EMPTY`는 자동 재시도 없이 EP-WR-03으로 최신 글을 읽어 4단계에 보이며(읽지 못하면 충돌 멈춤), `WORK_PRODUCT_CHANGED`는 5단계에서 멈추고 상품 단계로 안내, 404는 확정 중단(새 문서 없음), 그 밖의 4xx는 안내다. 통신·시간 초과·5xx·응답 형식 오류는 다시 보내지 않고 EP-WR-03으로 확인한다: 현재·확정 포인터가 모두 그 버전이고 `confirmedAt`이 있으면 확정, 확정 포인터만 그 버전이면 ‘확정됐지만 그 뒤 현재 글이 바뀜’(4단계에 최신 글), version이 그대로면 ‘확정되지 않았어요’, 바뀌었으면 충돌로 본다. 재조회도 실패하면 확인 대상을 유지하고 ‘확정됐는지 다시 확인하기’(조회만)를 보이며, 사용자가 다시 누르면 같은 값으로 보낸다(서버 반복 응답 200). 확정 뒤 도착한 AI 초안은 서버가 이력에만 남기고 확정본은 그대로이며 목록에서 고를 수 있다. 저장 중 도착한 결과의 지연 판정(W1-4-2-3)은 확정 요청에도 적용된다.
- 6단계(W1-4-4): 확정본 번호·확정 시각·제목과 원본 선택지(아이콘 포함) ‘파일로 받기’·‘판매 채널에 활용하기’(이유 문구 `aria-describedby`와 함께 비활성)·‘저장하고 마치기’(기본 선택; 원본 기본값은 ‘파일로 받기’이나 확정 직후 의도하지 않은 창이 열리지 않게 함)를 보인다. ‘계속하기’는 저장 요청 없이 7단계로 가고, ‘파일로 받기’면 원본처럼 7단계에서 내보내기 창을 연다(7단계 제목에 초점이 간 뒤 창이 열리고, 닫으면 제목으로 돌아온다). 5·6·7단계의 ‘이전으로’는 4단계다(확정본은 그대로). 5·6단계는 서버에 저장하지 않으므로 새로고침하면 문서 상태로 4단계(EMPTY·DRAFT·DRAFT_WITH_CONFIRMED_VERSION) 또는 7단계(CONFIRMED)가 된다.
- W1-4-5-A 최종 통합·회귀 검증(2026-11-27, 같은 브랜치, develop 병합 전; 계약·백엔드·마이그레이션 변경 없음, 실제 AI 호출 0건): 결함 두 가지를 고쳤다. ① 3→4 진입(EP-WR-12)·작업 다시 불러오기(EP-WR-13) 응답이 늦게 오는 동안 AI 초안이 현재 글로 반영되면, 늦게 온 오래된 문서가 편집 칸·기준 version을 되돌렸다 → `adopt`는 같은 문서의 더 오래된 version을 무시하고, 다시 불러오기의 화면 위치는 실제 기준 문서로 정한다. ② 내보내기 표현(SVG·PNG 긴 제목 잘림, HTML·PDF 공백 축소, SVG 제어 문자) → 6단계 항목의 W1-4-5-A 보완. 저장·고르기·확인 중 도착한 AI 결과를 그 뒤에 판정하는 처리(deferral)는 필요하다: 없애면 이력 초안 고르기(EP-WR-09) 중 같은 version 재조회가 기준 객체를 바꿔 서버에서 성공한 고르기가 화면에 반영되지 않고, 저장 409와 초안 반영 안내가 함께 보인다(`verify-results.cjs` G1·G3가 이 변경을 잡는다). 전체 흐름(화면 0~3 → AI 초안 → 고쳐 저장 → 확인·확정 → 내보내기 → 목록 → 다시 열기, 직접 작성만, 확정 뒤 수정·재확정)은 [live-flow.cjs](../docs/verification/server-writing/live-flow.cjs), 200%·400% 확대 해당 뷰포트·키보드·aria는 [live-zoom.cjs](../docs/verification/server-writing/live-zoom.cjs)로 확인했다. W1-4-5-B(2026-11-27, 코드 변경 없음): 서버 `AI_PROVIDER=baze`(`claude-sonnet-5-5`)로 화면의 ‘초안 받기’ 한 번(실제 외부 요청 1회)이 SUCCEEDED였고, 창의 ‘AI 생성’·사실 확인 안내, 편집 칸 반영(EP-WR-08 없음), 새로고침, 고쳐 저장, 버전 기록·과거 버전 보기, 확인·확정, 6·7단계 TXT 내보내기, 다시 열기를 [live-baze.cjs](../docs/verification/server-writing/live-baze.cjs)로 확인했다(API.md B13.10절).
- [모의 HTTP 검증](../docs/verification/server-writing/verify-confirm.cjs) · [격리 실서버 검증](../docs/verification/server-writing/live-confirm.cjs)(2026-11-27: Vite 프록시 → Spring Boot `AI_PROVIDER=mock`·`BAZE_API_KEY` 비움 → 격리 MySQL 8.0, `provider <> 'mock'` 작업 0건). 기존 [verify.cjs](../docs/verification/server-writing/verify.cjs)는 ‘내용 확인하기’ 비활성 단언만 새 동작으로 고쳤다(머리말에 이유).

- 대상(API WU-01, 결정 전 기본): 유형이 상세페이지(`DETAIL_PAGE`, ‘상품 소개 페이지’)인 작업만 4단계를 연다. 다른 세 유형의 ‘본문 작성하기’는 지금처럼 비활성이고 곁의 이유 문구를 `aria-describedby`로 연결한다.
- 진입: 3단계 ‘본문 작성하기’는 원본 단계 검증(`workStepError` 3단계 구성 방향) → D-WK-04로 같은 단계 저장 → EP-WR-12(문서 준비) 순서로 하고, 둘 다 커밋된 뒤 4단계를 보인다. D-WK-04의 `step`은 3에서 더 올리지 않는다. 422(`PRODUCT_NOT_READY`·`WORK_STEP_INCOMPLETE`)는 해당 단계의 안내로, 연속 클릭·응답 유실은 EP-WR-12를 다시 불러 같은 문서를 받는다.
- 재개 위치: D-WK-03과 EP-WR-13을 함께 읽는다. 작업 `step`이 0~2이거나 문서가 없으면 저장한 단계, `step=3`이고 문서가 있으면 문서 상태로 연다: EMPTY·DRAFT·DRAFT_WITH_CONFIRMED_VERSION → 4단계, CONFIRMED → 7단계. 5·6단계는 저장하지 않는 화면 안 단계라 새로고침하면 4단계(또는 7단계)로 열린다. 3단계로 돌아가 있던 중 새로고침해도 문서가 있으면 4단계로 열린다(본문 단계 진입 기록이 문서 존재뿐이므로). EP-WR-13 조회 실패는 ‘문서 없음’으로 보지 않고 다시 시도 안내를 보인다.
- 4단계 본문: 제목·본문 입력. 현재 글이 있으면 그 값으로, 빈 문서면 제목은 작업 이름·본문은 빈 칸으로 시작한다. 저장은 ‘지금 저장하기’·‘내용 확인하기’(다음)·‘저장하고 나가기’에서 EP-WR-08로 하며, 현재 글과 같으면 보내지 않는다. ‘내용 확인하기’는 본문이 비어 있으면 원본 문구 ‘직접 본문을 작성하거나 초안을 받아주세요.’로 막는다. 입력 상한(제목 300자, 본문 50,000자)을 입력 필드에 적용한다.
- 초안 받기: EP-WR-05(행동마다 새 `Idempotency-Key`, 네트워크 재전송만 같은 키) → 기존 `JobDialog`로 2초 간격 D-AI-01 → 종료 뒤 EP-WR-03 재조회. 표시는 `AiJob.simulated`로 ‘모의 생성’/‘AI 생성’을 구분한다. 미저장 입력이 있으면 먼저 저장할지 묻는다(저장하지 않으면 입력은 탭 임시 보관에 남는다). 중단은 D-AI-02 ‘결과 적용 중단’이며 AI 생성이면 이미 시작한 호출은 과금될 수 있다고 알린다. 화면 이탈은 중단이 아니다.
  - 성공하고 새 초안이 현재 글이 됐으면 편집 칸에 채운다. 그 사이 화면에서 고친 내용이 있으면 덮지 않고 ‘이전 입력’으로 남긴다.
  - 성공했지만 현재 글이 아니면(생성 중 저장·확정·다른 탭 변경, 입력 변경) ‘작업 중 글이나 입력이 바뀌어 새 초안은 기록에만 남겼어요.’와 함께 초안 보기(EP-WR-07)·‘이 초안 쓰기’(EP-WR-09)를 보인다. `sourceChanged=true`면 ‘입력이 바뀌기 전에 만든 초안이에요’를 함께 보인다.
  - 실패·중단: 기존 글을 그대로 두고 작업의 `errorMessage`와 ‘다시 받기’(새 키)를 보인다. `AI_NOT_CONFIGURED`·`AI_QUEUE_FULL`·`AI_RATE_LIMITED`(`Retry-After`)·`INSUFFICIENT_INPUT`은 접수 거절로 따로 안내한다.
- 5단계 확인: 현재 글을 읽기 전용으로, 상품의 이름·소재·크기·가격(D-ON-01의 상품)을 곁에 보이고 ‘입력하지 않은 경력·수상·효능·함량이 들어 있지 않은지 확인해 주세요.’를 안내한다. ‘이 버전으로 확정하기’는 EP-WR-10에 화면에 보인 `version`·현재 버전 ID를 보낸다. 409(`VERSION_CONFLICT`·`CURRENT_REVISION_CHANGED`·`DOCUMENT_EMPTY`)는 재조회한 최신 글을 4단계에 보이고 다시 확인하게 한다. 응답을 모르는 실패는 자동으로 다시 보내지 않고 재조회로 확정 여부를 확인한다(같은 요청의 반복은 서버가 200으로 돌려주므로 사용자의 다시 시도는 안전하다).
- 6단계 활용(저장 없음): ‘파일로 받기’는 기존 `ExportDialog`(결과물 목록 대신 선택적 `single` 대상 하나)·`exportService`로 확정본(`confirmedRevision`)만 내보낸다(`components/work/DescriptionExportDialog.jsx`). 창은 열 때 EP-WR-03으로 이 작업의 문서인지(`workProjectId`)와 확정본을 확인해 그 버전(제목·본문·`revisionNo`·`confirmedAt`)을 대상으로 고정한다. 조회 중·실패(통신·5xx·404)·다른 작업 문서·확정본 없음이면 파일을 만들지 않고 이유와 ‘다시 불러오기’를 보인다(실패는 확정본 없음이 아님). 화면에 보이던 확정본과 서버 확정본이 다르면 바뀐 사실과 내보낼 버전을 알리고, 창을 연 동안 다른 탭에서 새로 확정돼도 대상은 바뀌지 않으며 ‘최신 확정본 다시 확인하기’에서만 다시 읽는다. 창이 읽은 문서가 화면보다 새로우면 작업 화면에 알림과 ‘최신 상태 불러오기’(EP-WR-03, 고친 입력은 이전 본문으로)를 보이며 화면을 몰래 바꾸지 않는다. 실행은 다시 읽지 않고 고정한 대상으로 곧바로 만든다(PDF 새 창·클립보드의 사용자 활성화 유지). 복사는 확정본 본문만 넣고, 권한 거부·미지원은 오류와 ‘TXT 파일로 받기’를 보인다. 창은 형식의 표현 방식을 안내한다(W1-4-5-A 보완: HTML·PDF는 제목·본문에 `white-space: pre-wrap`·`overflow-wrap: anywhere`를 써 여러 칸 공백·앞 공백·탭을 보이고 공백 없는 긴 문자열은 쪽 안에서 줄을 바꾼다. SVG·PNG는 본문 30자·제목 22자씩 줄을 나누고, 22자를 넘는 제목은 첫 장부터 여러 줄로 모두 싣고 이어서 본문을 채우며(한 쪽을 넘으면 다음 쪽으로 이어짐, 둘째 쪽부터 제목을 다시 싣지 않음) 한 줄 제목은 이전 배치 그대로다. SVG는 `xml:space="preserve"`이고 XML에 쓸 수 없는 제어 문자(탭·줄바꿈 제외)만 뺀다. 공통 `exportService`라 온보딩 결과물 내보내기에도 같다). 파일 이름은 금지·제어 문자를 바꾸고 80자로 줄인다(파일 안 제목·본문은 그대로). ‘저장하고 마치기’는 7단계로 간다. 원본의 ‘판매 채널에 활용하기’는 비활성과 이유 문구로 둔다.
- 7단계 완료(W1-4-4, 원본 완료 표시·요약·‘다시 수정하거나 활용하기’, 제목 색은 원본 `data-screen=complete`): 작업·결과물(유형 · 상품 소개글)·확정 글 제목·확정 버전(`v` + 확정본 `revisionNo`)·확정 시각(Asia/Seoul)과 확정 본문을 보이고, 펼침 안에 ‘본문 수정하기’(4단계, 저장하면 새 버전·확정본과 확정 시각은 그대로)·‘파일 내보내기’(6단계와 같은 창)·‘채널에 활용하기’(이유와 함께 비활성), 그 아래 버전 기록을 둔다. 확정 뒤 저장한 현재 글이 있으면 확정본과 구분해 알리고, 확정본이 없으면 완료로 보이지 않는다. ‘작업 목록으로’는 `/work`다. 진입·이동은 아무것도 저장하지 않는다. 확정 소개글은 결과물 화면(`/assets/results`)에 넣지 않는다(API WU-03, 결정 전 기본). [모의 HTTP 검증](../docs/verification/server-writing/verify-export.cjs) · [격리 실서버 검증](../docs/verification/server-writing/live-export.cjs)(2026-11-27, mock 제공자, 실제 AI 호출 없음)
- 상품이 바뀐 작업(API WU-02, 결정 전 기본): 문서의 `productMatchesWork=false` 또는 409 `WORK_PRODUCT_CHANGED`면 본문을 읽기 전용으로 보이고 ‘이 소개글은 이전에 고른 상품으로 작성했어요. 0단계에서 상품을 되돌리거나 새 작업을 만들어 주세요.’를 안내한다.
- 충돌·유실: 문서 409 `VERSION_CONFLICT`는 제작 초안과 같이 입력을 ‘이전 입력’으로 남기고 ‘최신 저장본 불러오기’를 보인다. 쓰기 응답이 60초 안에 오지 않으면 다시 보내지 않고 EP-WR-03으로 현재 글이 보낸 제목·본문과 같은지 확인한다.
- 미저장 본문 임시 보관: 제작 초안과 같은 방식으로 이 탭의 sessionStorage `ax-coaching-platform:depth:work-document-recovery:<문서 ID>`에 `{ version: 1, documentId, input, stale }`(`input`·`stale` = `{ baseVersion, fields: { title, body }, at }`)를 보관한다. `baseVersion`이 지금 문서 version과 같을 때만 다시 채우고, 다르면 ‘이전 입력’으로 바꾸기·버리기를 고르게 한다. 이탈 대화상자·`beforeunload` 규칙도 제작 초안과 같다.
- 브라우저 시연 저장(IndexedDB 제작 초안)에는 4단계 이후 자료를 만들지 않는다. 서버 연동 화면만 이 기능을 쓴다.

### 제작 5단계 AI 검토·개선 제안 (W2-5A 응답 호환, W2-4 서버 보류·반영 API, W2-5B 검토 화면 연동 완료)

서버 계약은 [API.md B14장](../backend/API.md#writing-w2)이다. W2-1 저장 기반은 PR #34(`90eaf14`), W2-2의 W1 서버 응답 호환과 검토 이력·상세 조회(EP-RV-02·03)는 PR #35(`b52577e`)로 develop에 병합됐다. 결정 RU-01~06은 API.md B14.12절, 확정과 비동기 결과 보호는 B14.13절을 따른다. W2-3(EP-RV-01 접수·검토 실행·결과 저장)은 PR #37(`aa5ec3d`)로 develop에 병합됐다.

**W2-5A 현황(2026-12-01)**. `feat/frontend-review-applied-compatibility`에서 구현해 PR #36으로 develop에 병합했다(`1f0c59b`). `productDescriptions.js`가 `REVIEW_APPLIED`의 `aiJobId`·`sourceChanged`를 각각 명시적 null로 검증한다. 4단계의 현재 글·확정본, 5단계의 확인 대상, 7단계의 확정본, 전체·확정 버전 기록에 ‘검토 제안 반영’을 표시한다. 4단계의 반영된 현재 글, 5단계의 확인 대상과 반영 버전 상세에는 바뀐 문장의 사실을 직접 확인하라고 안내한다. 반영 버전 상세는 읽기 전용이다. `AI_GENERATED`만 초안 선택이 가능하고 기존 확정과 내보내기 흐름을 그대로 쓴다. 모의 HTTP와 격리 실서버로 W1 회귀를 검증했고, REVIEW_APPLIED 화면은 PC·태블릿·모바일·확대 해당 폭에서 스크롤·키보드로 확인했다. 실제 외부 AI 호출 0회, 스키마 변경 없음(API.md B14.15).

**이후 작업**. W2-3은 EP-RV-01 접수, 정규 스냅샷 256 KiB 초과 422 `INPUT_TOO_LARGE` 검사, `CONTENT_REVIEW` 작업 실행, mock·BAZE 제공자, 결과 검증 및 저장을 맡는다. W2-3 전체는 PR #37로 develop에 병합됐다. **W2-4(2026-12-04)는 보류·미결정(EP-RV-04)과 선택 제안 반영(EP-RV-05)의 서버 API를 구현·최종 검증했다.** 실제 EP-RV-05로 만든 `REVIEW_APPLIED` 버전을 기존 W1 화면이 읽는다는 점은 `docs/verification/server-writing/live-review-applied.cjs`로 확인했다.

**W2-5B 현황(2026-12-07, `feat/frontend-content-review`, 미커밋)**. 아래 검토 화면을 EP-RV-01~05·D-AI-01·02로 실제 연동했다. 새 파일은 `services/api/contentReviews.js`(EP-RV-01~05 호출·응답 검증), `app/workDocumentAiReview.js`(문서별 접수·추적·결과·보류·반영·검토 기록 상태), `components/work/ContentReviewPanel.jsx`(5단계 ‘추가 검토와 수정 의견’), `components/work/ReviewGenerationDialog.jsx`(`JobDialog` 재사용)다. 스타일은 `WorkFocus.module.css`의 `review*` 규칙에 둔다. 반영 뒤 재고정은 `workDocumentEditor.js`의 `refixAfterApply`, 화면 연결은 `WorkProjectPage.jsx`·`WorkConfirmSteps.jsx`의 `ReviewStep`이다. 반영 요청의 문서 409(`VERSION_CONFLICT`·`CURRENT_REVISION_CHANGED`)는 서버 문구 대신 반영 상황의 안내로 보이고 최신 글을 읽는다. 검증은 격리 실서버(Spring Boot·V13 격리 MySQL·Vite·Chromium·mock 제공자)의 `docs/verification/w2-5b/live-review.cjs`(14개 항목)와 반영 뒤 재조회 실패·복구 `live-review-refetch.cjs`(3개 항목)이며, 실제 외부 AI 호출은 0회다. W2-6에서 최종 통합 및 승인 범위의 실제 BAZE 호출을 검증한다.

**원본 동작(`task-flows.js` 5단계·`actions.js`)**: 5단계 ‘내용이 실제 상품과 맞나요?’의 본문 아래 접힌 영역 ‘추가 검토와 수정 의견’에 ‘문맥 검토 받기’(진행 대화상자 ‘문맥 검토·수정안’)가 있고, 의견마다 ‘적용’(적용됨)·‘보류’(보류됨) 버튼이 있다. 원본 의견은 고정 예시 문장 3개이고 ‘적용’은 의견을 본문 끝에 ‘확인 메모’로 덧붙인다. 다음 버튼은 ‘확인한 내용으로 저장’이며 검토 없이도 누를 수 있다.

**React의 차이와 이유**: 위치·버튼 이름·적용/보류 구분은 원본을 따른다. 원본 예시 문장은 옮기지 않고 서버 검토 결과만 보인다. 의견을 (1) 검토 요약, (2) 더 알려 주면 좋은 정보(`missingInformation`), (3) 직접 확인해야 할 표현(`factsToVerify`), (4) 원문 문장 치환 제안 0~3개로 나눈다. ‘적용’은 본문 끝에 메모를 덧붙이지 않고, 고른 제안을 서버가 한 번에 원문에 치환해 새 버전(`REVIEW_APPLIED`) 하나를 만든다(API B9.2·B14.3). 5단계의 확정 버튼 문구(‘이 버전으로 확정하기’)와 W1 확인·확정 규칙은 그대로다.

- **필수 아님**: 영역은 기본으로 접혀 있고(이 확인 대상의 검토 결과가 있거나 검토가 진행 중이면 펼쳐서 연다, 사용자가 접으면 그대로 둔다), 검토를 받지 않아도 ‘이 버전으로 확정하기’는 W1과 같이 쓸 수 있다. 검토 진행 중에도 확정·‘이전으로’를 막지 않는다(RU-06 결정, ‘검토가 끝나기 전에 확정해도 돼요. 결과는 검토 기록에 남아요.’). 늦게 끝난 검토는 저장만 되고 현재 글·확정본·확정 시각을 바꾸지 않으므로 화면도 확정 뒤 도착한 검토 결과로 확정본 표시를 바꾸지 않는다.
- **이름**: 기존 `useWorkDocumentEditor`의 `review`·`prepareReview`·`reviewValid`는 5단계 *확인 대상*이다. AI 검토 상태는 섞이지 않게 별도 훅(예: `app/workDocumentAiReview.js`의 `contentReview`)에 둔다.

**검토 요청(‘문맥 검토 받기’, 이 글의 검토가 이미 있으면 ‘다시 검토 받기’)**

- 대상은 4단계 ‘내용 확인하기’가 고정한 확인 대상(서버에 저장된 현재 글의 문서 ID·version·버전 ID)뿐이다. 5단계에는 편집 칸이 없고 확인 대상은 저장된 글이므로 **미저장 입력을 검토에 보내는 경로가 없다**(요청 본문에 제목·본문을 넣지 않음). 4단계에 남은 미저장 입력은 W1 규칙대로 탭 임시 보관에 그대로 둔다.
- 켜지는 조건: 확인 대상이 지금도 화면 기준 문서와 같음(`reviewValid`), 문서 `productMatchesWork=true`, 이 문서의 검토 작업이 진행 중이 아님, 저장·확정·반영·보류 요청이 진행 중이 아님. 꺼질 때는 버튼 곁 이유 문구를 `aria-describedby`로 잇는다(‘확인한 글이 바뀌어 검토할 수 없어요. 본문 단계에서 다시 확인해 주세요.’, ‘상품이 바뀐 작업이라 검토할 수 없어요.’, ‘검토를 진행하고 있어요.’).
- 누를 때마다 새 `Idempotency-Key`로 EP-RV-01 `{expectedVersion: 확인 대상 version, contentRevisionId: 확인 대상 버전 ID}`를 보낸다. 202는 ‘검토 요청을 접수했어요’로만 보이고 완료로 보이지 않는다. 응답을 모르는 접수(통신·시간 초과·5xx·응답 형식·503 `SERVICE_UNAVAILABLE`)는 자동으로 보내지 않고 ‘같은 요청 다시 보내기’(같은 키·같은 본문)를 보인다.
- 접수 거절: 409 `VERSION_CONFLICT`·`CURRENT_REVISION_CHANGED`·`DOCUMENT_EMPTY`는 확인 대상을 무효로 하고 W1 확정 409와 같이 EP-WR-03으로 최신 글을 읽어 4단계로 안내, `WORK_PRODUCT_CHANGED`는 W1 상품 변경 안내, 404는 중단(새 문서 없음), 503 `AI_NOT_CONFIGURED`·`AI_QUEUE_FULL`·429 `AI_RATE_LIMITED`(`Retry-After` 초)·422 `INPUT_TOO_LARGE`(‘본문이 길어 검토할 수 없어요’)는 거절 안내로 따로 보인다. `IDEMPOTENCY_KEY_REUSED`는 같은 요청을 다시 보내지 않고 새로 누르게 한다.
- 진행: 기존 `JobDialog`로 2초 간격 D-AI-01(서버 `pollAfterMs`). 기존 `createAiJobTracker`를 상품 소개글 초안과 다른 **검토 전용 인스턴스**로 탭에 하나 두고 받을 목적은 `CONTENT_REVIEW`만이다(`services/api/aiJobs.js`의 목적 인자). 표시는 `AiJob.simulated`로 ‘모의 검토’/‘AI 검토’, 단계 이름은 예: ‘글 확인’·‘자료와 대조’·‘의견 정리’. 조회 통신 오류는 실패가 아니라 ‘확인 중’이다(기존 추적 규칙).
- 결과 적용 중단: D-AI-02 ‘검토 결과 받지 않기’. AI 검토면 ‘이미 시작한 검토는 멈추지 않고 비용이 들 수 있어요. 끝나도 결과를 저장하지 않아요.’를 알린다. 실패·중단은 글·확정본·이전 검토를 그대로 두고 작업의 `errorMessage`와 ‘다시 검토 받기’(새 키)를 보인다.
- 화면 이탈·새로고침·다른 작업 열기: 취소가 아니다. 작업 추적 기록을 이 탭의 sessionStorage `ax-coaching-platform:depth:work-document-review:<문서 ID>`에 `{ version: 1, documentId, jobId, revisionId, revisionNo, pending }`(`revisionId`·`revisionNo` = 검토를 요청한 확인 대상 버전, `pending` = 응답을 모르는 접수의 `{ key, body, revisionNo }`)로 계정 범위 저장소에 남겨 다시 열면 이어서 조회하거나 같은 요청을 다시 보낸다(상품 소개글 초안의 `work-document-generation` 기록과 같은 방식, 결과 본문은 저장하지 않음). 끝난 작업의 결과는 서버 검토 기록에 남아 있으므로 기록이 없어져도 EP-RV-02로 찾는다. 작업이 끝났을 때 5단계가 아니면(4·6·7단계, 다른 화면에서 돌아옴) 작업 화면에 ‘v{번호} 검토가 끝났어요. 내용 확인 단계에서 볼 수 있어요.’(`role="status"`)를 보이고 화면을 옮기지 않는다. 결과 확인 경로는 API B14.13 ‘화면 이동·재접속 뒤 결과 확인’의 세 가지다.

**검토 결과 표시**

- 성공한 작업의 `result`가 `CONTENT_REVIEW`·같은 문서 ID·`/api/reviews/{검토 ID}`일 때만 EP-RV-03을 읽는다(아니면 응답 형식 오류로 보고 계속 조회). 응답은 검토의 문서 ID·원문 버전 ID가 추적한 요청과 같고, 제안은 0~3개·`sequenceNo` 1부터 오름차순·위치 `0 ≤ start < end`인지 검사한다. 조회 실패는 ‘검토 결과 다시 불러오기’이며 결과 없음으로 보이지 않는다.
- 보이는 순서: ① 검토 대상(‘v{번호} 검토 · 시각’, ‘모의 검토’/‘AI 검토’), ② 요약, ③ ‘더 알려 주시면 좋은 정보’(`missingInformation`, 없으면 영역 없음), ④ ‘직접 확인해 주세요’(`factsToVerify`, 주의 표시), ⑤ 개선 제안 목록, ⑥ ‘검토 기록’. 상단에 ‘AI 검토는 사실을 확인하지 않아요. 제안을 반영해도 내용이 맞는지는 직접 확인해 주세요.’를 늘 보인다(모의 검토 포함).
- 제안 하나: ‘지금 문장’(`originalText`)과 ‘바꿀 문장’(`replacementText`)을 위아래로 나란히 두고(색만으로 구분하지 않고 제목 글자로 구분, 긴 문장은 줄바꿈), 아래에 ‘바꾸는 이유’(`reason`). 상태 표시: 미결정·‘보류함’·‘반영함(v{번호})’. 위치 값은 화면에 숫자로 보이지 않는다. 반영 뒤 새 확인 대상 기사에서 바뀐 범위를 강조할 때만 쓴다(`<mark>`, 문자열 그대로의 UTF-16 위치에서 앞선 치환의 길이 차이를 더한 새 본문 위치, 본문과 맞지 않으면 강조하지 않음). 반영 전 원문 기사의 범위 강조는 하지 않는다.
- 제안이 0개면 ‘바꿀 문장 제안은 없어요.’와 요약·정보만 보인다.
- 반영할 수 있는 검토인지: `review.isCurrentRevision=true` · `review.sourceChanged=false` · 문서 `productMatchesWork=true` · 검토 원문 버전 = 확인 대상 버전. 아니면 제안의 선택·반영을 끄고 이유를 보인다: ‘이전 버전(v{번호})을 검토한 결과라 반영할 수 없어요. 지금 글로 다시 검토를 받아 주세요.’, ‘검토한 뒤 상품·공방 정보가 바뀌었어요. 다시 검토를 받아 주세요.’ 요약·정보는 참고로 계속 보인다.

**제안 선택·보류·반영**

- 선택: 제안마다 체크박스 ‘이 제안 반영하기’(화면 상태일 뿐 저장하지 않음). 미결정·보류 제안 모두 고를 수 있다(RU-04 결정: 보류를 먼저 풀지 않아도 사용자가 명시적으로 고르면 반영, 자동 반영 없음). 반영된 제안은 고를 수 없다.
- 보류: ‘보류’/‘보류 해제’는 EP-RV-04 `{expectedVersion: 제안 version, decision: 'DEFERRED'|'PENDING'}`. 성공 응답(같은 제안 ID·검토 ID, 요청한 결정, `decidedAt` 일치)으로만 상태를 바꾼다. 보류한 제안의 선택은 해제한다. 409 `VERSION_CONFLICT`·`SUGGESTION_ALREADY_APPLIED`는 EP-RV-03을 다시 읽어 보인다(다른 탭의 결정). 응답을 모르면 다시 보내지 않고 EP-RV-03으로 결정을 확인한다. 보류는 본문·확인 대상을 바꾸지 않는다. 오래된 검토의 제안도 보류는 할 수 있다.
- 반영: ‘선택한 제안 반영하기({n}개)’는 1~3개를 골랐을 때만 켜진다. 누르면 확인 대화상자(기존 `Dialog`)에 고른 제안의 지금 문장 → 바꿀 문장을 다시 보이고 ‘반영하면 새 버전이 만들어지고, 확정본은 그대로예요. 반영한 글은 다시 확인한 뒤 확정해요.’를 알린다. 확인하면 EP-RV-05 `{expectedDocumentVersion: 확인 대상 version, suggestions: [{contentReviewSuggestionId, expectedVersion}]}`를 한 번 보낸다(연속 클릭은 요청 하나).
- 201 성공 검사: 문서 ID 같음, `revision.sourceType=REVIEW_APPLIED`·`revision.isCurrent=true`·`document.currentRevisionId`=반영 버전, 확정 포인터는 요청 전과 같음, 문서 version이 1 증가, 고른 제안이 모두 `APPLIED`·같은 `appliedRevisionId`. 반복 200은 같은 검사에서 version 증가를 요구하지 않고, `revision.isCurrent`가 `document.currentRevisionId = revision.contentRevisionId`와 일치하는지 검사한다. 반영 버전이 지금 current가 아니면(그 뒤 다른 저장) 그 버전을 기준 저장본·현재 글·확인 대상으로 쓰지 않고, EP-WR-03으로 최신 글을 읽어 ‘제안은 이미 반영됐고 그 뒤 글이 바뀌었어요’와 함께 4단계에 보인다(API B14.3 4번). 409 `SUGGESTION_ALREADY_APPLIED`(최초 반영과 다른 제안 집합)는 EP-RV-03을 다시 읽어 반영된 제안과 남은 제안을 보인다.

**반영 이후(RU-01 결정: 5단계 유지·새 확인 대상 고정)**

- 반영 성공 즉시 기존 확인 대상(이전 버전)은 무효다. 확정 버튼을 끄고, 기존의 ‘확인하는 동안 서버의 상품 소개글이 바뀌었어요’ 경고 대신 ‘제안 {n}개를 반영해 새 버전 v{번호}을 만들었어요. 바뀐 본문을 확인한 뒤 확정해 주세요.’를 보인다(`role="status"`).
- 편집 상태의 기준 저장본을 응답의 문서·반영 버전으로 바꾸고(확정본은 기존 값, 포인터가 다르면 EP-WR-03 재조회), EP-WR-03·D-ON-01을 다시 읽어 새 현재 글을 **확인 대상으로 다시 고정**한다(`prepareReview`의 조회·고정 부분 재사용, 저장 요청 없음). 고정이 끝난 뒤에만 기사 영역을 새 본문으로 바꾸고 바뀐 범위를 강조하며 초점을 기사 제목으로 옮긴다. 그 뒤에야 확정 버튼이 새 버전을 대상으로 다시 켜진다. 반영 요청부터 고정이 끝날 때까지 확정 버튼은 꺼져 있고(이유 문구 ‘새 본문을 불러오는 중이에요’), 그동안 확정 요청을 보내지 않는다. **자동으로 확정하지 않는다.**
- 재조회가 실패하거나 그 사이 서버 글이 또 바뀌었으면 **이전 확인 대상으로 확정 요청을 보내지 않는다**. 5단계에 ‘반영은 저장됐어요(v{번호}). 새 본문을 불러오지 못해 확정할 수 없어요.’와 ‘본문 단계로 돌아가기’(4단계, 최신 글)를 보인다(API B14.13). EP-RV-05는 다시 보내지 않는다. 기준 저장본은 이미 반영 응답으로 바뀌어 있으므로 4단계 편집 칸은 반영 본문이고, ‘내용 확인하기’나 새로고침 뒤 4→5로 새 버전을 확인 대상으로 고정한다(`live-review-refetch.cjs`).
- 같은 검토의 남은 제안은 ‘이전 버전 기준’으로 바뀌어 선택·반영이 꺼진다(서버도 409). 다시 고치려면 ‘다시 검토 받기’.
- 4단계(편집 칸)·버전 기록·7단계에서 `REVIEW_APPLIED`는 ‘검토 제안 반영’으로 표시하고, 현재 글이면 ‘AI 검토 제안을 반영한 글이에요. 바뀐 문장의 사실을 직접 확인해 주세요.’를 보인다. ‘저장된 버전 보기’는 읽기 전용이며 ‘이 초안 쓰기’(EP-WR-09)는 보이지 않는다(서버도 422). 확정은 W1과 같이 EP-WR-10이다.
- 결정 근거(RU-01): 반영 뒤 4단계로 돌아가 편집 칸에서 다시 ‘내용 확인하기’를 누르게 하는 방식은 쓰지 않는다. 원본은 5단계에서 바뀐 본문을 바로 보이고 그 자리에서 확정하며, 새 확인 대상을 명시적으로 다시 고정하면 W1-4-3의 ‘고정한 version·버전 ID로만 확정’ 규칙을 그대로 지킬 수 있다. 4단계 이동은 재조회 실패·서버 글 변경 때의 안내로만 쓴다.

**반영 실패·충돌·응답 유실**

- 409 `VERSION_CONFLICT`(문서)·`CURRENT_REVISION_CHANGED`: 확인 대상 무효, EP-WR-03으로 최신 글을 읽어 4단계로 안내(W1 확정 409와 같음). 409 `VERSION_CONFLICT`(제안, `resourceType=CONTENT_REVIEW_SUGGESTION`)·`SUGGESTION_ALREADY_APPLIED`: EP-RV-03·EP-WR-03을 다시 읽어 지금 상태를 보이고 선택을 다시 하게 한다. `REVIEW_SOURCE_CHANGED`: ‘검토한 뒤 상품·공방 정보가 바뀌었어요. 다시 검토를 받아 주세요.’ `WORK_PRODUCT_CHANGED`: 상품 변경 안내. 422 `SUGGESTION_RANGE_INVALID`·`VALIDATION_FAILED`: ‘제안이 원문과 맞지 않아 반영하지 못했어요.’ 모두 글·확정본·선택 외의 입력을 그대로 둔다.
- 응답을 모르면(통신·시간 초과·5xx·응답 형식) 자동으로 다시 보내지 않는다. EP-RV-03을 읽어 고른 제안이 모두 `APPLIED`·같은 반영 버전이고 그 버전으로 반영된 제안 집합이 보낸 집합과 같으면 성공 처리(EP-WR-03으로 문서 확인 뒤 위 ‘반영 이후’), 모두 그대로이고 EP-WR-03의 version도 그대로면 ‘반영되지 않았어요’와 ‘다시 반영하기’(같은 값; 서버 반복 규칙으로 안전), 그 밖이면 충돌로 본다. 재조회도 실패하면 ‘반영됐는지 다시 확인하기’(조회만)를 보인다.
- 사용자 입력 보호: 반영·보류·검토는 4단계 편집 칸의 미저장 입력과 탭 임시 보관(`work-document-recovery`)을 지우거나 덮지 않는다. 반영으로 기준 저장본이 바뀌면 W1 규칙대로 그 입력은 ‘이전 본문’ 판단을 받는다(5단계 진입 전 저장했으므로 보통 없음).

**검토 기록(EP-RV-02)**

- ‘추가 검토와 수정 의견’ 안의 ‘검토 기록’을 펼칠 때만 한 페이지(20개, `createdAt` 최신순, ‘더 보기’로 다음 페이지)를 읽는다. 5단계 진입 때는 확인 대상 버전의 최신 검토를 `contentRevisionId` 필터로 첫 항목만 읽어 보인다(있으면 ‘다시 검토 받기’).
- 항목: ‘v{원문 번호} 검토’·시각·‘모의 검토’/‘AI 검토’·제안 수·태그(‘지금 글을 검토함’=`isCurrentRevision`, ‘이전 버전을 검토함’, ‘검토 뒤 자료 바뀜’=`sourceChanged`). ‘이 검토 보기’는 EP-RV-03으로 같은 패널에 그 검토를 연다(별도 대화상자 없음). 반영은 위 ‘반영할 수 있는 검토’ 조건을 만족할 때만 켜지고, 아니면 선택·반영을 끄고 이유를 보인다.
- 로딩·빈 기록(‘아직 받은 검토가 없어요’)·조회 실패(빈 기록으로 보지 않음, ‘검토 기록 다시 불러오기’)를 나눈다. 문서가 바뀐 뒤 늦게 온 목록은 버리고, 검토 작업이 끝나거나 반영·보류 뒤 펼친 목록을 다시 읽는다. 서버 기록을 브라우저 저장소로 대신하지 않는다.

**재사용 범위**

| 기존 | W2에서의 쓰임 |
| --- | --- |
| `components/questions/JobDialog` | 검토 진행·실패·중단 대화상자(문구·단계 이름만 다름) |
| `app/aiJobTracker.js` `createAiJobTracker` | 검토 전용 인스턴스(종료 뒤 EP-RV-03 읽기) |
| `services/api/aiJobs.js` | 목적 인자에 `CONTENT_REVIEW`, 결과 검증에 `CONTENT_REVIEW` 링크 추가 |
| `app/workDocumentGeneration.js` | 접수·멱등 키·응답 유실 재전송·sessionStorage 추적 기록 방식을 본뜸(인스턴스·키는 별도) |
| `app/workDocumentEditor.js` | 기준 저장본 교체(`adopt` 규칙: 같은 문서의 더 오래된 version 무시)·확인 대상 고정·무효 판정 재사용, 반영 뒤 재고정 함수 추가 |
| `components/work/WorkConfirmSteps.jsx` `ReviewStep` | 본문 아래에 검토 패널(새 `ContentReviewPanel`)을 넣고 반영 뒤 안내를 구분 |
| `components/work/RevisionHistory.jsx`·`WorkDocumentEditor.jsx`·`GeneratedDraftDialog.jsx` | `REVIEW_APPLIED` 표시(읽기 전용) |
| `components/work/WorkFocusParts` `More`·`Summary`, `components/questions/Dialog` | 접힌 영역·요약·확인/상세 대화상자 |
| `services/api/productDescriptions.js` | ContentRevision 검증에 `REVIEW_APPLIED`(`aiJobId`·`sourceChanged` null) 추가. EP-WR-08 201의 `MANUAL_EDIT` 검사와 EP-WR-09의 `AI_GENERATED` 검사는 그대로이며, EP-WR-08 no-op 200은 현재 글이 `REVIEW_APPLIED`여도 받는다(API B14.9) |

- 단계별 병합(API B14.14): `REVIEW_APPLIED` 표시·검증 호환(위 표의 `productDescriptions.js`·`RevisionHistory`·`WorkDocumentEditor`·`WorkConfirmSteps`의 출처 표시·`GeneratedDraftDialog`)은 **W2-5A**로 따로 만들어 서버 W2-4(반영 API)보다 먼저 develop에 병합한다. 검토 화면 전체는 W2-5B다.
- 새 파일(W2-5B): `services/api/contentReviews.js`(EP-RV-01~05와 응답 검증: 10진 문자열 ID·version, 제안 개수·순번·위치, 결정 상태 조합), `app/workDocumentAiReview.js`, `components/work/ContentReviewPanel.jsx`, `components/work/ReviewGenerationDialog.jsx`(스타일은 `WorkFocus.module.css`).
- 접근성: 결과 도착·반영 완료는 `role="status"`, 실패는 `role="alert"`, 체크박스·보류 버튼은 제안별 이름(보이는 글자는 ‘이 제안 반영하기’·‘보류’, 접근 가능한 이름은 ‘제안 2 반영하기’·‘제안 2 보류’/‘제안 2 보류 해제’), 반영 확인 대화상자는 초점 가두기와 닫으면 원래 버튼으로 복귀(기존 `Dialog`). 데스크톱·태블릿·모바일·키보드·200% 확대에서 확인한다.
- 검증(W2-5·W2-6): 모의 HTTP와 격리 실서버(mock 제공자, 실제 AI 호출 0건)로 API.md B14.10 RV-S01~S35 중 화면 흐름(검토 요청·진행·중단·재접속, 결과 표시, 0개 제안, 보류·해제, 일괄 반영, 반영 뒤 재고정·확정, 검토 생략 확정, 반영 충돌·유실, 오래된 검토 반영 막기, W1 회귀)을 확인한다. 실제 BAZE 검토는 사용자 승인 뒤 별도로 한다.

## 첨부본 기준 변경 또는 신규 구현 필요

### 진입과 자료 분리

- `index.html`은 `depth-account:offline-questions-20261119`에서 읽고 없으면 `seed(false)`로 시작한다. hash가 없으면 미완료는 `questionResume()`, 완료는 `/work`다. 완료 버튼은 `/home`을 요청하지만 최종 `studio.js`가 두 주소를 같은 제작 화면에 연결한다.
- `management.html`은 `depth-account:management-demo-compact`에서 읽고 없으면 `seed(true)`로 예시를 만든다. 완료 판정을 강제로 통과시키고 기본 `/work`를 연다. 이 부트스트랩은 독립 시연용이다. 실제 문답 완료 시 HTML을 바꾸거나 데모를 병합하지 않는다.
- 기본 키 외에도 `account.js`는 공용 `depth-active-account`를 읽어 현재 상태를 교체한다. `workshop.js`도 활성 공방 스냅샷을 읽고 시작 시 다시 저장한다. 이 코드를 옮기면 기존 문답 대신 예시를 표시하거나 잘못된 공간에 변경을 쓸 수 있다. React는 단일 창작자의 기존 v2 기록·사진을 유지한다. 예시를 보여줄 경우 사용자 저장소와 읽기·쓰기 경로를 분리한다.
- React는 원본 `index.html`처럼 완료 사용자의 루트 진입을 항상 `/work`로 한다(구현됨, 저장된 `managementPath`·`mode` 무시). 미완료 가드·문답 재개는 유지한다. `/home`은 원본처럼 제작 화면으로 이어지되 주소를 남기지 않도록 `/work`로 replace 이동한다(사용자 확정 요구사항, 이전의 ‘/home 유지’ 방침 폐기). 기존 문답 재개 규칙의 출처는 React의 데이터 보호·호환 동작이다.

### 관리 화면의 후속 업무 기능 (후속 목표)

관리 셸·첫 화면·빈 상태는 위 ‘관리 셸과 화면’에 구현했다. 아래는 원본 hash에서 확인한 각 화면의 업무 동작으로, 아직 구현하지 않은 후속 목표다. 관리 대시보드와 한 과업에 집중하는 단계 화면을 구분한다.

| 진입 | 화면·주소 | 후속 React 동작 |
| --- | --- | --- |
| 제작 | `/work`, `/work/new`, `/work/library`, `/work/projects/:projectId` | 작성 중 작업 이어가기와 유형·상품·이름·이야기·구성 방향 입력·저장은 구현했다(위 ‘제작 작업 초안’). 상품 소개글 본문·확인·확정·활용은 위 ‘제작 4~7단계 상품 소개글’로 구현했다(develop 병합). 후속은 5단계 AI 검토·개선 제안(위 ‘제작 5단계 AI 검토·개선 제안’에 계약, 프론트 검토 화면 연동 예정; 서버 조회 API는 develop 병합), 나머지 유형의 본문. 3단계 AI 구성 제안은 W3-2에서 연결했다. ‘나중에 이어하기’는 해당 작업의 단계와 편집을 보존 |
| 상품과 결과물 | `/assets/products`, 상품·사진 상세, `/assets/results`, `/work/exports`, `/flow/export/:id` | 상품 기본값과 검수한 사진 참조, 확정 결과 선택 → 형식·규격 선택 → 미리보기·다운로드 또는 복사 |
| 발행 | `/work/publishing`, `/work/messages` 및 상세, `/work/approvals`, `/work/calendar` | 소식과 일정 조회, 동의 수신자 조회, 초안 편집·승인, 예약과 발행·발송 연동 |
| 판매 | `/growth/sales`, `/growth/report`, `/settings/channels` | 채널 연결·자료 수집, 조회 결과에 따른 기간별 집계와 리포트 파일 제공 |
| 기회 | `/growth/opportunities` 및 상세, `/growth/documents/new`, 문서 목록·상세 | 공고 조회·보관, 참가 조건 확인, 사업계획서·IR·협업 제안서 작성·검토 연동 |
| 공방 | `/workshop`, `/brand/document?edit=1`, `/brand/design`, `/brand/changes` | 확정 브랜드·디자인 견본, 대표 사진·달력, 현재 문장, 실제 문서 이력과 내보내기를 제공한다. |
| 보조 기능 | `/account/settings/profile`, `/settings/billing`, `/help/inquiries` 및 상세, 설정·도움 | 프로필과 월 판매 목표는 기존 문답에서 편집한다. 요금제·잔액·운영팀 문의는 미연동 상태를 표시한다. |

원본은 상품 안에 사진·요청안·검수 상태를 두고, 브랜드 `layers`와 디자인 `items`에 본문·후보·선택·확정을 둔다. 제작 `projects`와 사업 `documents`의 상품 참조·편집 단계, 발행 `messages`의 승인 상태, 확정 `results`의 출처·버전은 수명이 다르다. React는 문답 확정값을 읽어 작업 초안을 만들고 확정 시 버전을 남긴다. 공방 기준을 수정할 때 과거 결과를 덮어쓰지 않는다. 파일 생성·복사·인쇄는 실제 브라우저 동작이다. AI 생성·합성, 판매 수집·게시·문자·결제는 예시 결과와 실패·재시도 UI까지만 구현한다.

### 공통 스타일과 반응형

- `css/base.css`의 브라운 `#635043`, 차콜 `#30302C`, 포레스트 `#000C00`, 세이지 `#818E88`, 흰색을 바탕으로 공통 텍스트·배경·테두리·상태 토큰을 대응한다. 공방이 고른 팔레트는 작품 견본에 적용하고 플랫폼 로고는 정적 자산을 사용한다. 첨부 TTF와 기존 SUITE 파일은 SHA-256이 같다.
- 문답은 상시 관리 메뉴 없이 한 번에 한 결정을 보여준다. 제작 등 집중 작업은 글쓰기·선택·검토 화면에 진행 상태와 고정 하단 이전·다음 행동을 둔다. 관리 본문은 대시보드 카드·목록, 공방은 견본 보드를 쓴다.
- 최종 `workshop.css`에서 1024px 이상은 화면 왼쪽 트리거의 hover·키보드 초점으로 사이드바를 연다. 그 미만은 하단 메뉴를 사용한다(구현됨, 위 ‘관리 셸과 화면’). 관리 셸의 키보드 메뉴 열기·이동·Escape·초점 복귀, 터치 열기·닫기, 긴 한글, 200% 확대(720·640px), reduced motion(사이드바 전환 없음)은 검증했다. 후속 업무 화면도 같은 기준으로 화면별로 검증한다.
- React에서는 `src/styles/tokens.css`, `src/styles/fonts.css`, `src/index.css`와 페이지별 CSS Modules로 적용한다. 원본 CSS 전체 로드, 전역 함수 재정의, DOM 이벤트 위임·hash 라우팅을 이식하지 않는다.

## 서버 연동 목표(계약 작성됨, A부 연결 구현)

현재 화면의 브라우저 저장 동작을 서버로 옮기는 계약은 API.md A부(DEPTH 1차 연결)와 ERD.md 4.0절의 1차 테이블에 있다(기준 `origin/develop` `7a15d8d`). 아래는 연결 작업에서 프론트가 지킬 목표이며, `feat/frontend-server-integration`에서 A부 29개 API로 구현했다(현황은 맨 위 ‘A부 서버 연동 작업 브랜치’). 브라우저 시연용 저장은 업무 자료로 읽지 않고 보존만 한다. [API 대응표](../backend/API.md#depth-impact) · [저장 구조 대응표](../backend/ERD.md#depth-storage)

- 진입: 루트·가드·완료 화면은 `GET /api/onboarding`의 `status.complete`로 판단한다. 완료면 항상 `/work`, 미완료면 서버의 `lastQuestionPath`를 지금처럼 `resolveQuestionLocation`으로 맞춰 재개한다. 200 빈 상태(초기 행만 있음)는 신규 사용자로 소개부터 시작하고, 조회 실패·503·네트워크 오류는 신규 사용자(소개)로 보내지 않고 다시 시도 안내를 보인다. 관리 주소 저장·복원 API는 없고 관리 주소 직접 접근·새로고침 규칙은 바꾸지 않는다.
- 기존 브라우저 자료(결정, API.md 10장): 1차 서버 연동은 문답 v2·사진·제작 초안을 서버로 옮기지 않는다. 연동 모드의 성공 저장본은 서버가 원본이며, 브라우저 자료를 지우거나 자동 병합·덮어쓰지 않고, 서버 조회 실패를 브라우저 자료로 대신 보여주지 않는다. **서버 연동 첫 화면에 ‘이 브라우저의 시연 자료는 자동으로 옮겨지지 않아요’ 안내가 필요하다.** 안내를 위해 기존 키·DB의 존재 여부만 확인하고 내용은 쓰지 않는다. 수동 반입은 별도 작업이다. 문답 일부 화면만 먼저 서버로 바꾸지 않고(원본이 나뉨) 서버의 문답 전체 조회가 준비된 뒤 한 연결 작업에서 바꾼다.
- 저장: 문답 입력은 디바운스해 필드 단위 API로 저장하고, ‘다음으로’ 등 단계 이동은 저장 성공(커밋) 뒤에 한다. 쓰기 응답에는 완료 판정이 없으므로 단계 이동·확정·정리 확인 뒤 판정이 필요하면 `GET /api/onboarding`을 다시 읽는다. 저장 대기 중인 입력은 제작 초안처럼 탭별 sessionStorage에 임시 보관한다. 409는 입력을 지우지 않고 ‘이전 입력’으로 남긴 뒤 최신 저장본을 보여준다. 입력 필드에는 서버와 같은 길이·범위 상한을 적용한다(초과 입력을 잘라 저장하지 않음).
- 모의 생성: 후보 3안은 서버 AI 작업(서버 설정의 mock 제공자는 ‘모의 생성’, BAZE 제공자는 ‘AI 생성’ 표시: `AiJob.simulated`)과 2초 폴링으로 바꾸고 `JobDialog`의 중단은 ‘결과 적용 중단’ 요청이 된다. 생성 중 항목이나 그 근거(이야기 답·공방 이름·확정 브랜드 문장)가 바뀌면 결과를 적용하지 않고 지금의 `staleJobMessage`처럼 다시 준비를 안내한다. 실패·중단 뒤에는 기존 후보·편집·선택·확정이 그대로다. 답변 정리·생각을 꺼내는 질문·단계 정리·사진 요청안은 서버의 결정적 조합(동기)이라 진행 대화상자가 필요 없다. 사진 배경 분리·합성은 계속 요청안 미리보기다.
- 생성 요청: 상품·사진·제작 작업·후보 생성은 사용자 행동마다 `Idempotency-Key`를 만들고 네트워크 재전송에는 같은 키·같은 내용을 쓴다. 사진 여러 장은 파일마다 새 키로 한 요청씩 보내고 성공·실패를 파일별로 보여준다.
- 사진(결정): 상품당 현재 사진은 최대 10장이다. 파일 선택 한 번에 5장 제한은 그대로이며, 남은 칸보다 많이 고르면 넘친 파일을 파일별로 안내한다. 사진 바꾸기는 장수를 늘리지 않는다. 바꾸기 전 원본은 서버에 기록되지만 화면에는 보이지 않고 대표 사진 후보가 아니다.
- 의도적으로 달라지는 점: 브랜드 문서·디자인 자산 결과 버전은 그룹 전체가 확정 상태가 되는 모든 확정에서 기록한다(현재는 마지막 항목 확정 때만). 앞 항목만 고쳐 다시 확정해도 문장이 달라졌으면 새 버전이고, A → B → A로 돌아와도 직전 B와 다르므로 새 버전이다. 같은 문장이면 버전이 늘지 않는다. 결과물은 출처(`source`)마다 버전을 잇고 분류(`type`)는 목록 필터일 뿐이다(지금과 같음). 후보를 다시 준비해도 이전 후보·편집문은 서버에 보존된다(화면에는 새 후보만, 복원 화면 없음). 정리 서명은 같은 파일명으로 바꾼 사진도 감지한다.
- 결정 필요(API.md 12장): 실제 AI 제공자·비용 상한(U-06), 배포 접근 범위(U-07). 1차 서버 연결은 이 결정 없이 진행할 수 있다. 상품 소개글(W1)의 작업 유형 범위·상품 변경 처리·결과물 화면 표시·금지 표현 목록은 API.md B13.11절(WU-01~04)이며 W1-4는 결정 전 기본 동작으로 구현했다. AI 검토·개선 제안(W2)의 반영 뒤 흐름·무효 제안 처리·삭제 제안·보류 제안 반영·금지 표현·검토 중 확정은 API.md B14.12절(RU-01~06)이며 2026-11-27 사용자가 초안의 기본안대로 확정했다.

주문·고객 반응의 출처, 발송 동의·승인과 외부 실행 실패 처리는 해당 업무 화면을 만들 때 계약을 정한다. 제작 4단계 이후 상품 소개글의 입력 스냅샷·상품/브랜드 버전 참조는 API.md B13.5절에 정했고 W1에서 구현했다(작성 당시 미구현). 5단계 검토의 스냅샷은 같은 출처를 쓰며 API.md B14.5절에 정했다(미구현). 브라우저 시연은 이 결정에 앞서 진행할 수 있다.

첫 구현 단위인 `/work`의 **읽기 전용 제작 첫 화면**은 구현했다(`origin/develop` `0976a4e` 기준). 기존 완료 가드·재개·관리 주소 기억은 그대로이며 빈 기록·긴 이름, 원본과 같은 뷰포트의 시각 비교, 업무 데이터와 이동 상태를 나눈 저장 전후 비교를 브라우저에서 확인했다. 이어서 완료 후 기본 관리 진입 `/work`를 구현했다(`origin/develop` `73ccfca` 기준). 완료 버튼·복원 실패 기본값만 바꿨고 `/home` 라우트·메뉴·저장값은 유지하며, 신규·진행 중·완료 해제·손상·저장 실패 상태의 진입과 뒤로·앞으로 이동을 업무 데이터·사진 원본 전후 비교와 함께 브라우저에서 확인했다. 이어서 제작 작업 초안의 생성·저장·재개(`/work/new`, `/work/projects/:projectId`, `/work/library`)를 구현했다(`origin/develop` `271506b` 기준). 격리한 브라우저 프로필과 검증용 데이터로 최초·수정 저장과 ID 유지, 연속 클릭·재시도 중복 없음, 새로고침·직접 URL 복원, 저장 실패·재시도, 손상·미래 버전 쓰기 차단, 없는 ID, 이탈 안내, 다른 탭 충돌, 미완료 가드, 관리 경로 복원, 문답 업무 데이터·사진 원본 보존, 데스크톱·태블릿·모바일 배치와 키보드 조작, 원본과 같은 뷰포트의 시각 비교를 확인했다. 이어서 같은 기준에서 보완했다. 수정 전 구현에서 브라우저 뒤로·앞으로와 다른 작업 열기 뒤 미저장 입력 유실, 그리고 읽기와 쓰기 사이 간격을 벌린 두 탭의 동시 저장에서 같은 작업의 조용한 덮어쓰기·다른 작업 변경 소실·동시 생성 작업 소실을 재현했다. 저장을 IndexedDB 트랜잭션으로 옮기고 미저장 입력의 탭별 복구를 더한 뒤, 같은 조건에서 직렬화(늦은 탭의 쓰기는 앞선 커밋 뒤에 실행)와 충돌 안내·입력 보존, 간격을 벌리지 않은 동시 저장 20회의 조용한 덮어쓰기 0회, 이동·새로고침·다른 탭·이전 입력·보관 실패의 복구 동작, 생성 동일성 검사, 이전 localStorage 기록 이관을 브라우저에서 확인했다. 브라우저 시연용 모델은 서버 계약이 아니며, 실제 연동 때 작업 입력 스냅샷·중간 단계·상품/브랜드 버전 참조를 API·ERD에서 정한다. 이어서 관리 영역을 첨부본 최종 화면으로 개편했다(`origin/develop` `43cacd2` 기준, `feat/depth-management-layout`). 관리 셸(가장자리 트리거 사이드바·하단 메뉴)과 제작·발행·판매·기회·공방·승인함·채널·서류·결과물·상품 첫 화면을 옮기고, 완료 사용자의 루트 진입을 `/work`로 고정하고 `/home` 등 이전 주소를 replace 이동으로 정리했다. 격리한 브라우저 프로필과 검증용 자료로 진입 규칙(신규·미완료·완료·mode·managementPath·복구 query·404), 메뉴 이동·직접 접근·새로고침, 키보드·터치 메뉴 조작, 제작 초안 생성·저장·재개·미저장 입력 복구·저장 실패, 업무 데이터·사진 원본 불변, 관리 CSS의 문답 화면 비적용, 1440~320px와 200% 확대의 넘침·하단 메뉴 가림, 원본과 같은 자료·뷰포트의 화면 비교를 확인했다([검증 스크립트·결과](../docs/verification/management-layout/README.md)). 다음 단위는 제작 4단계(본문 작성)부터의 모의 생성·편집·검토·확정과 발행·판매 업무 화면이다.

### 결과물 화면: 확정 상품 소개글 (W2-7)

**현황(2026-12-07, `feat/result-library-integration`, 미커밋)**. 서버 계약은 API.md B16장이다. 결과물 화면(`/assets/results`·`/work/exports`, `ResultsPage`)은 기존 D-RS-01 호출 하나로 문답 결과물과 확정한 상품 소개글을 함께 읽는다. 새 API·새 라우트·새 저장소는 없다.

- **유형 탭**: ‘상품 소개글’이 기존 유형(브랜드 문서·디자인 자산·단계 정리) 탭 줄에 더해진다(서버 응답에 있는 유형만, ←/→ 키 이동 유지). 서버에 확정한 소개글이 없으면 탭이 없다.
- **카드**: 기존 카드 그대로 `상품 소개글 · 확정 v{버전}`, 서버의 `latestConfirmed`가 true면 ‘최신’, 출처가 검토 제안 반영이면 ‘검토 제안 반영’을 덧붙인다. 목록 순서는 서버 순서(확정 시각 오름차순)이며 소개글이라고 따로 묶거나 정렬하지 않는다. 확정하지 않은 글(현재 글·AI 초안·검토 반영 직후 미확정 글)은 서버가 보내지 않으므로 화면 어디에도 없다.
- **상세**(기존 대화상자 재사용, 읽기 전용): 선택한 확정 버전의 제목·본문 전체, 버전 출처, 확정 시각, 연결 상품 이름(D-ON-01 상품 목록에서 `productId`로 찾을 수 있을 때만), ‘작업 화면에서 보기’(`/work/projects/:workProjectId`) 링크, 같은 `documentId`의 확정 이력 버튼(눌러 버전을 오가며 각 버전의 확정 당시 본문을 본다). 본문을 고치거나 과거 버전을 덮는 기능은 없다. 연결 상품 이름은 현재 상품의 이름이며 과거 확정본의 제목·본문은 다시 만들지 않는다.
- **내보내기**: 소개글은 기존 `ExportDialog`의 `single` 대상(고정 확정 버전)으로 열고 같은 `exportService`가 TXT 등 파일을 만든다(제목·본문·버전은 목록 행 값). 열고 받는 동안 서버 쓰기·AI 요청이 없다. 문답 결과물은 기존처럼 `results`·`heads`·`initialSource`로 열며 소개글 행은 그 목록에서 뺀다.
- **모델**: `services/api/results.js`가 `resultSource`가 null인 소개글 행(`validDescriptionResult`)과 문답 행(`validResultVersion`)을 따로 검증한다. 소개글은 `documentId`로 문서를 구분하고(같은 제목·같은 버전 번호도 다른 문서), `readResultHistory`의 `resultHeads` 일치 확인은 문답 행에만 적용한다.
- **상태**: 불러오는 중·오류(재시도 버튼)·빈 목록을 구분하며 조회 실패를 0개로 보이지 않는다. 서버가 보내지 않은 자료를 localStorage·IndexedDB의 옛 모의 자료로 보충하지 않는다. 계정 전환·로그아웃 뒤 이전 계정의 목록·본문은 화면과 저장소에 남지 않는다(실서버 확인).
- **검증**: `docs/verification/w2-7/live-results.cjs`(실서버·격리 MySQL·mock AI, 13개 PASS 줄) — 기존 문답 결과물·내보내기, 소개글 v1 확정, 검토 반영 v2(미확정)는 목록에 없고 확정 뒤 포함, 과거 v1 본문 보호, 상세·확정 이력, 필터·키보드, TXT 내보내기(v1·v2·문답), 새로고침·500 오류·재시도, 390px, 계정 A·B 격리(직접 접근 404, 로그아웃·다른 계정 로그인 뒤 잔존 없음), 실제 외부 AI 호출 0회. 노드 단위 시험 `frontend/tests/results.test.js`. W1 실서버 스크립트(`server-writing/live*.cjs`)의 ‘결과 목록 불변’ 단언은 문답 결과만 비교하도록 고쳤으나 이 스크립트들은 이번에 실행하지 않았다(UI-7).
