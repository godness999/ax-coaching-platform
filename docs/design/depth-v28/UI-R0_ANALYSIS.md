# UI-R0 — DEPTH v28 원본 중심 재구성 사전 분석

작성 2026-12-06, 브랜치 `feat/frontend-depth-v28`, HEAD `3b07b3d`(변경 없음). 이 문서는 분석·계획이며 제품 코드는 바꾸지 않았다.

재구성 원칙: **UI·디자인은 DEPTH v28 원본, 기능·데이터는 현재 프로젝트.** 이 원칙은 AGENTS.md, frontend/DESIGN.md, SCREEN_MAP.md, IMPLEMENTATION_PLAN.md의 디자인 방향보다 우선한다. 이들 문서의 기능·API 계약은 그대로 유효하다.

## 1. 원본과 비교 환경

- 원본: `C:/dev/reference/DEPTH_MAIN_Onboarding_All_v28(3).zip`. SHA-256 `3f9079b4…55fc3e`로 SCREEN_MAP.md 기록과 같다. 압축은 저장소 밖 `%TEMP%/v28x/DEPTH_complete_v28/`에 풀었다.
  - 진입 파일: `DEPTH_MAIN_v26.html`, `DEPTH_onboarding_v26.html`
  - 실제 렌더링: `source/main/index.html`, `source/onboarding/index.html`
  - 원본 JS 25개, CSS 12개(MAIN 기준), `assets/fonts`, `assets/images`
- 실제로 읽은 원본 코드:
  - `main-v25.js` 전체. mxShell, mxPage, focusShell, mxReadableBody를 포함한다.
  - `main-v25.css`
  - `question-grid-spec.js`, `question-grid.js`, `question-grid.css`, `question-grid-tokens.css`
  - `task-flows.js`의 `focusProjectView` 0~7단계
  - welcome 애니메이션 CSS
  - 원본 문서: README, GRID.md, `final-visual-review.md`
- 원본 상태 주입: 원본 자체 QA 방식(`main-qa.js`, `render-grid-fixtures.js`)을 그대로 썼다. 전역 `state`·`route`를 설정한 뒤 `render()`를 호출하거나, `questionShell()`을 넣고 `DEPTH_GRID.layout()`을 실행한다. AI 로더는 `job` 설정 뒤 `renderJob()`으로 띄웠다.
- React 쪽 조건:
  - Vite dev(127.0.0.1:5199)
  - 모든 `/api`는 Playwright route 모의다. 문답은 ui-3b checkpoint fake, 제작은 D-WK·B13 문서 fake, 결과물은 D-RS-01 fake를 썼고 인증은 모의 세션이다.
  - 실제 서버·DB·외부 AI는 쓰지 않았다.
- 브라우저: Playwright-core + Chromium 1248, deviceScaleFactor 1, 크기 1280×720·1920×1080·390×844.
- 측정: 양쪽에 같은 함수(`measure.cjs`)를 썼다. 클래스 이름에 의존하지 않고 다음을 읽는다.
  - getBoundingClientRect, getComputedStyle
  - 고정·sticky 영역, h1, 글자 범위, 컨트롤, 입력, 이미지
- 스크립트(저장소 `docs/verification/ui-r0/`):
  - `capture-original.cjs`, `fixtures-original.cjs`
  - `capture-react.cjs`
  - `compare.cjs`
  - `measure.cjs`
- 산출물(저장소 밖 `%TEMP%/ui-r0/`):
  - `orig/<크기>/<id>.png|.full.png|.json`
  - `react/<크기>/…`
  - `compare/<크기>/<id>.png`(원본·React 나란히)
  - `compare.json`, `table.txt`

## 2. 화면 수

- 원본: 85개 상태 × 3크기 = 255장. 원본 쪽 페이지 오류는 0이다.
  - A 인증 1
  - B 문답 36. welcome 시점 4, AI 로더 1 포함
  - C 홈·셸·대화상자 7
  - D 제작 18. 내보내기 3단계 포함
  - E 관리 23
- React: 대응 상태 83개 × 3크기 = 249장. 경로 패턴은 44개(query 포함 61개), App.jsx의 `<Route>`는 47개다.
  - 원본 `m-export-1`·`m-export-2`(내보내기 2·3단계 화면)는 React에 대응 화면이 없다. React는 같은 기능을 `ExportDialog` 안의 단계로 처리한다.
- React 쪽 쓰기 요청은 모두 모의 route로 갔다. 기존 동작은 다음과 같다.
  - 문답 위치 저장 PUT `/api/onboarding/progress`
  - `o-loading` 단계의 요약·후보 생성 POST
  - `m-ai-loading` 단계의 EP-WR-05 POST
  - `m-project-6` 단계의 EP-WR-10 PUT

## 3. 화면별 결과(1280 기준 + 3크기 문서 높이)

표기: `React 문서 높이/하단 고정 영역 높이`. **원본은 85개 상태, 3크기 모두 문서 높이 = 뷰포트(스크롤 없음)이고, 하단 고정 영역이 없다.** `h1 y`는 1280에서 원본→React 값이다.

| 화면 | 1280×720 | 1920×1080 | 390×844 | h1 y | 분류 |
| --- | --- | --- | --- | --- | --- |
| a-login | 720/0 | 1080/0 | 844/0 | 354→223 | EX-07 |
| o-welcome-1s·3s·5s·7s | 720/0 | 1080/0 | 844/0 | 시점별→327 | P1-01 |
| o-about-0·1·4 | 720~725/0 | 1080/0 | 844/0 | 197→230~294 | P0-05·06 |
| o-about-5 | 962/0 | 1080/0 | 1325/0 | 197→294 | P0-05 |
| o-story-0 / summary | 807·720/0 | 1080/0 | 913·844/0 | 197→294·230 | P0-05·06 |
| o-direction-choose·review | 801·787/0 | 1080/0 | 1275·857/0 | 197→230 | P0-05, P1-08 |
| o-brand-intro-0 | 720/0 | 1080/0 | 844/0 | 197→230 | P0-05 |
| o-brand-0-choose·review | 1030·1097/0 | 1080·1097/0 | 1317·1175/0 | 197→294 | P0-05, P1-08 |
| o-design-0~4-choose, 2-review | 851~1011/0 | 1080/0 | 957~1807/0 | 197→294 | P0-05, P1-08 |
| o-products, o-product, details-0 | 720~883/0 | 1080/0 | 844~977/0 | 197→230~294 | P0-05 |
| o-photos·photo·request·review | 761~1322/0 | 1080~1322/0 | 844~1282/0 | 197→230~294 | P0-05, P1-09 |
| o-checkpoint-about·design | 720·901/0 | 1080/0 | 844·1145/0 | 197→294 | P0-05, P1-10 |
| o-complete | 1018/0 | 1080/0 | 1322/0 | 197→326 | P0-05, P1-10 |
| o-loading(AI 로더) | 720/720 | 1080/1080 | 844/844 | — | P2-01 |
| m-home(+empty) | 877/0 | 1080/0 | 1305/0 | 92→157 | P0-04, P1-05, P2-03 |
| m-nav-open | 877/0 | 1080/0 | 1305/0 | 92→157 | P1-04 |
| m-dlg-notifications·settings·help | 877·1565/0 | 1080·1641/0 | 1305~3070/844 | — | P1-14 |
| m-work(+empty) | 977·805/0 | 1080/0 | 1503·1166/0 | 92→157 | P0-04, P1-12 |
| m-library | 1273/0 | 1289/0 | 1266/0 | 92→157 | P1-12 |
| m-new | 953/142 | 1116/142 | 939/132 | 163→183 | P0-01·02·03 |
| m-project-0~7 | 756~1592/142 | 1116~1591/142 | 880~1646/132 | 163→210 | P0-01·02·03, EX-09 |
| m-ai-loading | 1570/142+로더 | 1568/142+로더 | 1580/132+로더 | — | P2-01 |
| m-exports(+empty) | 720/0 | 1080/0 | 844/0 | 92→157 | P0-04, P1-05 |
| m-export-0 / 1 / 2 | 대화상자 / 없음 / 없음 | 〃 | 〃 | 163→157 | P1-07, EX-08 |
| m-products, m-product-0, m-photo-0 | 807·1012·1203 | 1080·1116·1224 | 1023·1138·1032 | 92·163→157·188 | P0-01(상세), P1-13 |
| m-publishing(+empty), m-calendar | 808/0 | 1080/0 | 1056/0 | 92→157 | P1-13, P2-05 |
| m-messages, m-message-0 | 728·756/142 | 1080·1116/142 | 1244·880/132 | 92·163→173·164 | P0-01(상세), P1-13 |
| m-approvals(+empty) | 720/0 | 1080/0 | 901/0 | 92→173 | P1-13 |
| m-sales(+empty), m-customers, m-report-0 | 1056·720·756 | 1080·1080·1116 | 1275·1028·880 | 92→157~188 | P1-13, P2-05 |
| m-channels | 760/0 | 1080/0 | 1631/0 | 92→173 | P1-13 |
| m-opportunities(+empty), m-opportunity-0 | 791·756/142 | 1080·1116/142 | 1163·880/132 | 92·163→157·164 | P0-01(상세), P1-13 |
| m-documents, m-document-new | 720·756/142 | 1080·1116/142 | 1380·880/132 | 92·163→173·164 | P0-01(상세), P1-13 |
| m-workshop(+empty) | 1565/0 | 1641/0 | 3070/0 | 92→173 | P1-13 |
| m-brand-edit, m-design, m-changes | 1133·1151·720 | 1149·1167·1080 | 1734·1733·1062 | 163·92→157·173 | P1-13 |
| m-profile, m-billing, m-support | 720·815·859 | 1080 | 1090·1535·1323 | 92→157 | P1-13 |

React 페이지 오류는 0이고 가로 스크롤은 3크기 모두 없다. 측정된 원값은 `%TEMP%/ui-r0/table.txt`와 `compare.json`에 있다.

## 4. 불일치 목록

공통 필드:

- **원본**: 원본 파일·선택자와 원본 쪽 동작
- **React**: React 파일·컴포넌트와 현재 구현
- **차이 / 방향**: 실제 차이와 수정 방향
- **재사용**: 재사용 또는 재작성
- **기능 영향**: 기존 기능에 미치는 영향
- **후속**: 후속 단계 ID

### P0 — 화면 정체성을 바꾸는 구조 차이

**P0-01 집중 작업 하단 고정 푸터**
- 대상 화면: /work/new, /work/projects/:id 0~7, 상품·사진·문자·공고·서류·보고서 상세 집중 화면
- 원본: `main-v25.js` focusShell, `question-grid.css` `.wf-navigation`·`.wf-nav-arrow`·`.wf-skip`. 푸터가 없다. 본문 위 5행(c5 span4)에 40px 흰 원형 화살표 2개를 두고, 그 사이에 '나중에 이어하기' 14px를 둔다.
- React: `components/work/WorkFocusShell.jsx`의 `footer`, `WorkFocus.module.css`. 화면 맨 아래에 고정 푸터가 있다.
  - 1280: 142px, y=578
  - 390: 132px
  - 배경 rgba(23,36,44,.98), padding 18px 0
  - 텍스트 버튼(103×54, 176×54, radius 10)과 저장 상태 줄
- 차이 / 방향: 11장 참고. 푸터를 없애고, 원형 화살표 내비게이션을 설명 아래 그리드 슬롯으로 옮긴다. 저장 상태는 진행 표시 옆이나 '+' 상세 줄로 옮긴다.
- 재사용: 셸은 재작성한다. 이동 handler는 재사용한다.
- 기능 영향: 버튼이 호출하는 기존 함수(단계 저장, 검증, 이탈 확인, 확정)는 그대로 쓴다. 위치와 표현만 바뀐다.
- 후속: R1(공통 내비게이션), R4

**P0-02 집중 작업 머리말**
- 원본: `.mx-task-progress-track`. 8열(c3 span8, 2행) 진행 선과 점만 있고, 제목은 4행 c4 span6이다. 1280에서 h1은 y=163, 26px/700이다.
- React: `WorkFocusShell` header. 유형·작업 제목, 'NN / 08', 진행 점, 오른쪽 위 '나중에 이어하기 ↗'가 있다. h1은 y=210이다.
- 차이 / 방향: 원본처럼 진행 선만 남긴다. 작업 제목·유형과 '나중에 이어하기'는 원본 위치(내비게이션 가운데)로 옮긴다.
- 재사용: 재작성한다.
- 기능 영향: 없음. 작업 제목 표시 위치가 바뀐다. 표시를 유지할지는 EX-09에서 정한다.
- 후속: R4

**P0-03 집중 작업 본문 넘침**
- 원본: `main-v25.js` mxReadableBody. `details.focus-more`가 `.mx-task-detail` '+' 줄이 되고, 누르면 대화상자가 열린다. `.mx-task`는 min 100dvh에 overflow hidden이다.
- React: `WorkProjectPage`, `WorkDocumentEditor`, `RevisionHistory`, `WorkConfirmSteps`. 문서 상태 카드, 제목 칸, 본문, AI 안내, 버전 기록, 오류가 모두 본문에 바로 펼쳐진다. 문서 높이는 1280에서 최대 1592px이다.
- 차이 / 방향: 원본처럼 한 화면에 핵심 입력 하나와 주 동작만 둔다. 나머지는 '+' 상세 줄 → 대화상자로 옮긴다. 배치는 EX-06·EX-09 승인 후 정한다.
- 재사용: 내부 컴포넌트는 재사용하고 배치는 재작성한다.
- 기능 영향: 상태 훅·API는 그대로다. 오류·충돌 안내가 대화상자 뒤에 숨지 않도록 '항상 보이는 안내'로 남길 항목은 승인 범위에서 정한다.
- 후속: R4

**P0-04 MAIN 관리 셸 프레임**
- 원본: mxShell `.mx-frame`. 크기는 min(1520px, …)×100dvh이다. grid 행은 56px / 1fr / 24px이고 padding 32px 0 20px, gap 24px이다.
  - 상단 줄: 햄버거 `mx-nav-toggle`, '작업 공간 / X', 공방 표시, 알림, 프로필 이니셜
  - `.mx-footer`: 11px 문구
- React: `components/layout/AppLayout.jsx`·`.module.css`. 높이는 내용에 맡긴다. 상단에 36px 서버 안내 띠(`ServerEntry`)가 있고 상단 줄에 로그아웃 버튼이 있다. 푸터와 햄버거가 없다.
- 차이 / 방향: 1280에서 상단 줄 하단이 원본 68px, React 133px이다. 원본 프레임 grid로 재작성하고 푸터 행을 복원한다(문구만, EX-04).
- 재사용: 재작성한다.
- 기능 영향: 로그아웃(EX-02)과 안내 띠(EX-01) 위치를 승인받아야 한다. 라우팅·가드는 바뀌지 않는다.
- 후속: R3

**P0-05 문답 12×12 그리드 캔버스**
- 원본: `question-grid-spec.js`·`question-grid.js`(DEPTH_GRID).
  - 1920×1080 기준 12열×12행, marginX 200, marginY 40, gap 20
  - 슬롯: 진행 c3 span8 r2, 제목 c4 span6 r4, 설명·내비 c5 span4 r5, 내용 c4 span6 r6~12, 선택지·정리·문서 c3 span8 r6~12
  - scale = min(w/1920, 1). 767px 이하는 1이다.
  - 스크롤이 없다. 넘치면 pagination, 근거는 대화상자로 연다.
- React: `components/layout/QuestionLayout.jsx`와 각 문답 페이지. 머리말(숫자 1~5 진행, 단계 이름, 로그아웃) 아래로 흐름 배치이고, 하단에 테두리 있는 이동 줄이 있다.
- 차이 / 방향:
  - 1280에서 h1은 원본 197, React 230~294다.
  - 390에서 React 문서 높이는 최대 1807px이다(원본 844).
  - 공통 그리드 캔버스 컴포넌트로 재작성하고, 각 페이지는 슬롯에 내용만 넣는다.
- 재사용: 셸은 재작성한다. 내부 입력·후보 컴포넌트는 재사용한다.
- 기능 영향: 가드, 경로, `?step=` 등 query, 저장·복구는 그대로다.
- 후속: R1, R2

**P0-06 문답 내비게이션**
- 원본: `.wf-navigation`. 지역 grid는 [26, 1fr, 26], 높이 26이다. 화살표와 가운데 건너뛰기·이어하기를 설명 바로 아래 5행에 둔다.
- React: QuestionLayout 하단 이동 줄. '이전/다음' 텍스트 버튼이다.
- 차이 / 방향: P0-01과 같은 공통 `GridNavigation`으로 바꾼다.
- 재사용: 재작성한다.
- 기능 영향: 다음 단계 검증과 저장 호출은 그대로다.
- 후속: R1, R2

### P1 — 화면 단위 배치·동작 차이

**P1-01 시작 화면 연출**
- 원본: welcome CSS. 4개 프레임이 전체 그리드에 겹친다. `wf-welcome-intro 2s`(15%까지 나타남, 80~100% 사라짐)를 0/2/4초 지연으로 적용하고, `wf-welcome-final .5s 6s`로 마지막 화면이 남는다.
- React: `WelcomePage`(UI-3A). 묶음이 차례로 한 번 나타난다.
- 차이 / 방향: 3초 시점에 보이는 프레임이 다르고 마지막 화면 구성도 다르다. 원본 시퀀스로 재작성하고, 모션 감소 시 마지막 화면만 표시한다.
- 재사용: 재작성한다.
- 기능 영향: 없음. 시작 버튼 동작은 같다.
- 후속: R2

**P1-02 문답 진행 표시**
- 원본: 점 5px, 현재 점 10px, 나머지 opacity .28. hover나 focus-within일 때 드러난다.
- React: 숫자 1~5와 단계 이름.
- 방향: 원본 점 진행으로 재작성하고, 단계 이름은 접근성 이름으로 유지한다.
- 재사용: 재작성한다.
- 기능 영향: 없음.
- 후속: R2

**P1-03 문답 머리말의 로그아웃·단계 이름**
- 원본에는 둘 다 없다. React QuestionLayout에는 있다.
- 방향: EX-02에 따른다.
- 재사용: 재작성한다.
- 기능 영향: 로그아웃 기능은 유지한다.
- 후속: R2

**P1-04 MAIN 메뉴 열기**
- 원본: 상단 줄 햄버거와 왼쪽 가장자리 hover, 두 가지로 연다.
- React: `Sidebar`. 24×128 트리거만 있다.
- 방향: 햄버거를 추가하고, 기존 키보드·inert 규칙은 유지한다.
- 재사용: 재사용하고 보강한다.
- 기능 영향: 없음.
- 후속: R3

**P1-05 관리 화면 머리말**
- 원본: `.mx-page`는 grid 96px 머리말 / 1fr이다. h1은 clamp(28px, 2.1vw, 40px)이고 1280에서 y=92다.
- React: `StudioPage`·`PageHeader`. h1이 y=157~173이다.
- 방향: 프레임 재작성(P0-04)에 맞춰 96px 머리말 행으로 재배치한다.
- 재사용: StudioParts를 재사용하고 수정한다.
- 기능 영향: 없음.
- 후속: R3, R5

**P1-07 내보내기 흐름**
- 원본: 집중 작업 3단계(형식 6칸 → 옵션 → 완료).
- React: `ExportDialog`(모달 안 1/3~3/3)와 `DescriptionExportDialog`.
- 방향:
  - 기본안: 같은 단계 구성을 집중 그리드 화면 모양으로 바꾼다.
  - 대안: 대화상자를 유지하고 내부만 원본 카드 배치로 바꾼다.
  - EX-08에서 승인받는다.
- 재사용: `exportService`와 단계 상태는 재사용한다.
- 기능 영향: 내보내기 대상 고정(EP-WR-03 확인)은 그대로다.
- 후속: R4

**P1-08 후보 선택 화면**
- 원본: 선택지 슬롯 c3 span8 r6~12에 넣고, 넘치면 pagination한다.
- React: `ChoiceStep` 카드 목록. 1280 문서 높이 1030, 390에서 1807이다.
- 방향: 카드 내용은 재사용하고 슬롯·페이지로 배치한다.
- 재사용: 재사용한다(배치만 재작성).
- 기능 영향: 선택·편집·확정·재시도는 그대로다.
- 후속: R2

**P1-09 사진 단계(목록·사진·요청안·검수)**
- 원본: 내용 슬롯 안에 한 화면으로 들어간다.
- React: `ProductPhotoPage`. 문서 높이 최대 1322px이다.
- 방향: 검수 항목을 '+' 상세나 페이지로 나눈다.
- 재사용: `PhotoImage`를 재사용한다.
- 기능 영향: 업로드와 120초 확인 규칙은 그대로다.
- 후속: R2

**P1-10 정리 확인·완료**
- 원본: 정리 슬롯 c3 span8에 항목|값 행을 둔다.
- React: `CheckpointPage`, `CompletePage`(UI-3B 선 구획). 문서 높이 901, 1018이다.
- 방향: 슬롯 배치로 바꾼다. 완료 화면의 견본·내보내기는 '+' 상세로 옮긴다.
- 재사용: 재사용한다(배치만 재작성).
- 기능 영향: 확정과 완료 조건은 그대로다.
- 후속: R2

**P1-12 제작 메인·전체 목록**
- 원본: `mxWork`. 한 화면이다.
- React: `WorkPage`(977), `WorkLibraryPage`(1273).
- 방향: 원본 배치에 맞춘다. 목록이 넘치면 원본 규칙(페이지 단위)을 따른다.
- 재사용: `WorkDraftList`를 재사용한다.
- 기능 영향: 목록 조회 페이지 규칙(API 3.3)은 그대로다.
- 후속: R4

**P1-13 기타 관리 화면**
- 대상: 발행·판매·기회·서류·공방·브랜드·설정 등 23개 상태
- 원본: `studio.js`, `workshop.js`, `main-v25.js` mxPage. 모두 한 화면 높이다.
- React: `pages/management/*`. 1280 문서 높이 720~1565, 390에서 최대 3070(공방)이다.
- 방향: 프레임(P0-04) 적용 뒤 화면별로 원본 패널 배치를 맞춘다. 넘침 처리(내부 스크롤, 페이지, 상세)는 화면별로 정한다.
- 재사용: StudioParts를 재사용한다(배치만 재작성).
- 기능 영향: 비활성 이유 문구(`aria-describedby`)와 빈 상태는 유지한다.
- 후속: R5

**P1-14 공방 설정·도움·알림 대화상자**
- 원본: 패널 대화상자(`mxPanel`).
- React: 공방 화면 위의 `Dialog`(390에서 고정 844).
- 방향: 원본 패널 크기와 배치를 맞춘다.
- 재사용: `Dialog`를 재사용한다.
- 기능 영향: `?panel=` 주소 규칙은 그대로다.
- 후속: R3

### P2 — 세부 차이(구조는 맞음)

**P2-01 AI 로더**
- 원본: `dialog.wf-loader`. 전체 화면에 motion ring과 단계 trace 목록이 있고, 시연용 '결과 바로 보기' 버튼이 있다.
- React: `JobDialog`. MAIN·문답 모두 구조가 비슷하고, trace 목록 대신 단계 표시를 쓴다.
- 방향: trace 표현만 맞춘다. '결과 바로 보기'는 넣지 않는다(EX-04).
- 재사용: 재사용한다.
- 기능 영향: 폴링·결과 적용 중단은 그대로다.
- 후속: R2, R4

**P2-02 글자 크기 세부**
- '나중에 이어하기'가 원본 14px, React 13px이다. 라벨 크기도 조금씩 다르다.
- 방향: 재작성하는 셸에서 원본 값을 쓴다.
- 기능 영향: 없음.
- 후속: R2~R5

**P2-03 홈**
- 원본: mxHome.
- React: `HomePage`(UI-4B). 구성(인사, 대표 사진 카드, 지금 할 일, 요약 3칸)이 거의 같다. 다른 점은 프레임 위치와 '준비 중' 표기다(실제 자료 기준).
- 방향: 셸만 바꾸고 재사용한다.
- 기능 영향: 없음.
- 후속: R3

**P2-04 아이콘**
- 원본은 인라인 SVG, React는 `Icon`·`StudioIcons`·`WorkIcons`다.
- 방향: 원본 화살표·'+'·체크 모양에 맞춘 아이콘만 추가한다.
- 기능 영향: 없음.
- 후속: R1

**P2-05 데이터 없는 관리 화면**
- 원본은 예시 주문·리뷰·공고를 표시한다. React는 빈 상태를 표시한다(의도).
- 방향: 빈 상태 표현만 원본 패널 틀에 맞춘다. 예시 자료는 옮기지 않는다.
- 기능 영향: 없음.
- 후속: R5

### EXCEPTION — 원본을 그대로 따르면 기능·사실·접근성과 충돌한다(승인 필요)

| ID | 내용 | 제안 |
| --- | --- | --- |
| EX-01 | 모든 화면 위의 36px 안내 띠 '이 브라우저의 시연 자료는 서버로 자동 이전되지 않아요.'(`ServerEntry`). 원본에는 없다. API.md 10장과 DESIGN.md는 첫 서버 연동 화면에서 알리도록 요구한다. | 첫 진입 한 번만 알리고(닫으면 다시 보이지 않음), 공방 설정 '+' 상세에 남긴다. |
| EX-02 | 로그아웃. 원본에는 없지만 인증 기능상 필수다. | MAIN은 프로필 이니셜 버튼의 메뉴 안에 둔다. 문답은 내비 바깥 오른쪽 위에 작은 글자로 둔다. 동작·CSRF는 바꾸지 않는다. |
| EX-03 | 원본 '자동 저장' 표시와 '예시 공방' 태그. 사실이 아니다(저장은 명시 동작 + 미저장 보관). | 넣지 않는다. 공방 이름은 실제 값으로 표시한다. |
| EX-04 | 원본 시연 전용 요소: 푸터 '공방 자료 백업' 버튼, 계정 전환, '결과 바로 보기', 예시 자료. | 넣지 않는다. 푸터는 문구만 둔다. |
| EX-05 | 문답 1280 화면의 1920 기준 축소(0.667배). 라벨이 9~11px가 된다. | 원본 그대로 하되 최소 배율과 글자 하한(예: 12px)을 둔다. 승인 시 R1에서 수치를 정한다. |
| EX-06 | 스크롤 없음·overflow hidden. 실제 입력 길이, 오류, 200% 확대, 작은 높이에서 내용이 잘릴 위험이 있다. | 원본의 pagination·대화상자를 기본으로 하되, 넘치면 해당 슬롯만 세로 스크롤을 허용한다. |
| EX-07 | 로그인·회원가입. 원본의 인증 화면은 숨겨진 옛 화면(전화 인증, 소개 패널) 하나뿐이다. | 현재 `AuthSurface`(UI-2)를 유지하고, 그리드 캔버스 위에 같은 슬롯 규칙으로만 맞춘다. |
| EX-08 | 내보내기: 원본은 집중 3단계 화면, React는 대화상자. | P1-07 기본안(집중 화면 모양) 또는 대안 중 선택한다. |
| EX-09 | 원본에 없는 제작 화면 요소: 4단계 소개글 제목 칸, 문서 상태, 저장 상태, 버전 기록, AI 결과·충돌 안내, 오류. | 제목·본문·주 동작은 본문에 둔다. 상태·버전 기록은 '+' 상세로 옮긴다. 충돌·오류·실패는 본문 위 안내로 항상 보이게 둔다. |
| EX-10 | 원본 견본 사진(촬영자·재배포 근거 미확인, SCREEN_MAP 140행). | 사용자 업로드 사진, 없으면 중립 표면. |

### 건수

- P0: 6건(P0-01~06)
- P1: 12건(P1-01~05, P1-07~10, P1-12~14)
- P2: 5건
- EXCEPTION: 10건

## 5. 하단 푸터 분석(/work 상세 화면)

모든 값은 같은 조건(m-project-4, 4단계 본문)에서 실측했다.

| 크기 | 원본 | React |
| --- | --- | --- |
| 1280×720 | 고정 영역 0, footer 요소 0. 이전 화살표 40×40 at (476,252), '나중에 이어하기' 14px at (597,261), 다음 화살표 40×40 at (764,252). 모두 흰 원형(50%). h1 y=163, 26px/700. | `footer` position fixed, y=578, **142px**. 배경 rgba(23,36,44,.98), padding 18px 0. '이전으로' 103×54 at y=598, '내용 확인하기' 176×54(흰색, radius 10). 저장 상태 줄 포함. '나중에 이어하기'는 오른쪽 위 y=157(13px). h1 y=210. |
| 1920×1080 | 화살표 40×40 at y=350, 이어하기 y=359. h1 y=225, 32px. | 고정 footer y=938, **142px**. 버튼 54px 높이. h1 y=223. |
| 390×844 | 화살표 **26×26** at y=325(x 16·348), 이어하기 y=327. h1 y=223, 24px. | 고정 footer y=712, **132px**. 배경 rgba(23,36,44,.78), padding 15px 0. 버튼 99×50·138×50. |

- 원본 기준값: 집중 작업 내비게이션은 지역 grid [26, 1fr, 26](`question-grid-spec.js` navigation), 높이 26(390) / 40px 원형(MAIN `wf-nav-arrow`)이다. 위치는 설명 바로 아래 5행(c5 span4)이고, 하단 고정 영역은 없다. 같은 형식의 문답 화면도 같다.
- 결론: React의 142/132px 푸터는 원본에 대응 요소가 없으므로 **높이를 줄이는 것이 아니라 없앤다.** 내비게이션은 원본 위치로 옮긴다. 1280 기준 화면 아래 142px를 본문에 돌려준다.
- 저장 상태는 진행 선 오른쪽 끝에 작은 글자로 둘지, '+' 상세에 둘지 R1 승인 때 정한다.
- 확정·내용 확인처럼 이름이 있는 주 동작은 원본처럼 오른쪽 화살표 하나로 대신하지 않는다. 원본 4단계의 '초안 다시 제안 받기'처럼 본문 아래 버튼으로 둘지 EX-09에서 함께 정한다.
- 같은 푸터를 쓰는 관리 상세 집중 화면(상품, 사진, 문자, 공고, 서류, 보고서)도 같은 처리를 한다.

## 6. 재사용·재작성 구분

**재사용**(내용·로직 유지, 배치만 조정):

- 상태·데이터: 모든 상태 훅·서비스·API 모듈(`src/app/*`, `src/services/*`)
- 문답 부품: `ChoiceStep`의 후보 카드 내용, `RegionMap`, `PhotoImage`, `DesignSpecimen`, `BrandSample`
- 대화상자: `JobDialog`(AI 로더), `Dialog`, `ExportDialog`의 단계 상태와 `exportService`
- 제작 부품: `GeneratedDraftDialog`, `DescriptionExportDialog`의 대상 고정 로직, `WorkDocumentEditor`의 입력 로직, `RevisionHistory`(위치만 '+' 상세로), `WorkDraftList`
- 홈·관리 부품: `HomePage`의 블록, StudioParts의 `Panel`·`Pill`·`EmptyState`·`PendingButton`, `PublishCalendar`
- 공통: `BrandLogo`, 아이콘 세트, `FormField`(외형만 맞춤), SUITE 폰트(원본과 바이트 동일)

**재작성**:

- 신규 공통 부품(R1, `components/grid/` 제안):
  - 그리드 캔버스: 12×12 슬롯, `--wf-scale`, 767px 분기
  - `GridNavigation`: 화살표 + 가운데 동작
  - `ProgressDots`, 집중 진행 선
  - `DetailRow`: '+' → 대화상자
  - 슬롯 넘침 처리
- 셸: `QuestionLayout`, `WorkFocusShell`(머리말·푸터), `AppLayout`(mx-frame·푸터), `Sidebar`(햄버거 추가), `ServerEntry` 안내 방식(EX-01)
- 페이지: `WelcomePage` 연출, 각 문답 페이지·`WorkProjectPage` 단계의 슬롯 배치, 관리 화면 머리말(StudioPage 96px 행)

## 7. 없는 에셋·애니메이션

- welcome 4프레임 시퀀스(`wf-welcome-intro`·`wf-welcome-final`)
- 진행 점 hover 드러남, 집중 진행 선의 마스크 끊김(`.mx-task-progress-track`)
- '+' 상세 줄(`.mx-task-detail`)과 대화상자 열림
- 원형 화살표 버튼, MAIN 푸터 행, 상단 햄버거
- 원본 견본 사진(`a864b0f2c135b636.jpg`, `1a3bcc80a65de0dc.png`): 권리 미확인이라 가져오지 않는다(EX-10).
- 이미 있는 것: 폰트(동일 파일), 로고, AI 로더 ring(JobDialog), 사이드바 hover 열림

## 8. 보호 범위(R1~R6 공통)

수정 금지:

- `backend/` 전체: API 계약, DB 스키마, Flyway, Entity·Repository·Service·Controller
- 인증·세션·CSRF, 계정 격리
- 프론트 `src/services/api/*` 요청 계약
- 상태·저장·조회·복구 로직: `src/app/*`의 모델·storage·state·provider, `workDocument*`, `aiJobTracker`
- 멱등 키, 응답 유실 확인, 폴링, 결과 적용 중단, 409 충돌 처리
- 라우트 경로·가드·query 규칙(`navigation.js`, `questionRoutes.js`의 판정)

재구성은 JSX 배치·CSS Modules·새 표현 컴포넌트만 바꾼다. 기존 기능을 새로 만들거나 빼지 않는다. 원본의 예시 자료, 가짜 AI·저장 동작은 옮기지 않는다.

## 9. R1~R6 계획

| 단계 | 범위 | 주요 파일 | 완료 조건 | 예상 |
| --- | --- | --- | --- | --- |
| R1 | 공통 그리드·내비·진행·상세 부품, EX 결정 반영 수치 | 신규 `components/grid/*`, `tokens.css`(원본 grid 토큰), 아이콘 | 원본 fixture와 같은 슬롯 좌표(±2px, 3크기), lint·build | 6시간 |
| R2 | 문답 전체 + welcome + 인증 화면 맞춤 | `QuestionLayout`, `WelcomePage`, `pages/questions/*`, `ChoiceStep` 배치, `CheckpointPage`, `CompletePage`, 사진 페이지, `AuthSurface` | 문답 36상태 비교 통과, ui-2·3a·3b 스크립트 갱신 통과 | 8시간 |
| R3 | MAIN 셸·홈·패널 | `AppLayout`, `Sidebar`, `MobileNavigation`, `ServerEntry`, `LogoutButton` 배치, `HomePage`, 공방 패널 | 상단 줄·푸터·메뉴 좌표 일치, ui-4a·4b 통과 | 4시간 |
| R4 | 제작: /work·library·new·projects 0~7·AI 로더·내보내기 | `WorkFocusShell`, `WorkProjectPage`, `WorkConfirmSteps`, `WorkDocumentEditor` 배치, `RevisionHistory` 위치, `WorkPage`, `WorkLibraryPage`, `WorkNewPage`, `ExportDialog`·`DescriptionExportDialog` | 푸터 제거, 0~7단계 한 화면, W1 모의 101줄·review-applied 21·ui-5a·5b 통과, 요청 집계 불변 | 8시간 |
| R5 | 기타 관리 화면 23상태 + 관리 상세 집중 화면 | `pages/management/*`, `components/studio/*`, 상품·사진·결과물 페이지 | 화면별 비교 통과, 비활성 이유·빈 상태 유지 | 6시간 |
| R6 | 통합 회귀·실서버 | 기존 검증 스크립트 전체, 실서버 인증·격리(UI-7 범위), 키보드·200% 확대·3크기 | 모든 기존 스크립트 PASS, 실제 외부 AI 0회 | 5시간 |

합계는 약 **37시간**이다. 발표일(2026-12-10)까지 남은 기간을 생각하면 R1~R4를 먼저 하고, R5는 화면 사용 빈도 순으로 나눌 것을 권한다.

## 10. 한계와 미검증

- React 쪽은 모의 fake 자료다.
  - fake에는 디자인 후보 attributes(견본 속성)가 일부 없어 디자인 견본 비교는 결론을 내지 않았다.
  - 이름 바꾸기 때문에 일부 화면에 '공방 이름이 바뀌었어요' 경고가 보인다.
  - 발행·판매 등은 React에 자료가 없도록 설계되어 빈 상태끼리만 비교했다.
- 원본은 예시 자료를 쓰므로 글자 길이가 다르다. 좌표 비교는 h1, 내비게이션, 고정 영역, 문서 높이 중심으로만 확정했다.
- hover·전환 애니메이션은 정지 시점 캡처와 CSS 코드 판독으로 확인했다. 프레임 단위 녹화는 하지 않았다.
- 원본 내보내기 2·3단계(`m-export-1`·`2`)는 React에 대응 화면이 없어 비교 이미지가 없다.
- 실서버·실제 MySQL·실제 인증은 이번 단계 범위가 아니다.
- 제한된 시간 안에서 3크기의 비교 이미지를 모두 열어 보지는 않았다. 1280 전체와 390·1920의 대표 화면만 봤고, 나머지는 수치표로 판단했다.
