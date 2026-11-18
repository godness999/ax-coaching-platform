# DEPTH — AX Coaching Platform 프론트 구현 기준

개정일: 2026-11-18 · 대조한 `origin/develop` 커밋: `50a493677c4aa087ef5b9b277c3922320b44add2`
현재 단계: **DEPTH v3.23 화면·디자인·모의 동작 재현**. 이 문서는 구현 기준이며 React 전환 완료나 실제 서비스 연동 완료를 뜻하지 않는다.

## 1. 범위와 자료 우선순위

명장님 한 분이 로그인 없이 사용한다. 회원가입·로그인·로그아웃·계정 복구·계정 전환을 구현하지 않는다. 소개·문답으로 진입하고 완료 후 관리 화면을 연다. 실제 백엔드 저장, AI API, 외부 채널, 문자, 결제 연동은 후속 단계다. 기존 API/ERD에 없는 기능도 DEPTH 화면과 모의 동작의 구현 대상이다.

자료 우선순위는 사용자 확정 요구사항 → DEPTH v3.23 상세 화면·동작 → 스타일 가이드 1.4 공통 시각 규칙 → 전체 흐름도의 업무 흐름이다. 현재 서비스 명칭·정적 로고는 DEPTH다. 이전 IEUM 시각 규칙·메뉴 제한·Must/Should/Could 화면 축소 방침은 이 문서로 교체한다.

참고 루트는 `docs/reference/depth-v3.23/`, 아래 표의 프로토타입 상대 경로는 그 안의 `DEPTH_Prototype/` 기준이다. 원본을 수정하거나 앱 코드로 실행하지 않는다. 필수 자료가 누락되면 경로와 누락 항목을 보고하고 내용을 추정하지 않는다.

| 자료 | 사용하는 내용 |
| --- | --- |
| `README.txt`, `index.html`, `DEPTH_Prototype.html` | v3.23 범위·실행 구조·모의/미연결 경계; 단일 HTML은 참고용 |
| `questions.js`, `question-panels.js`, `question-checkpoints.js` | 문답 이동·후보 선택·편집·정리 확인·완료 조건 |
| `engine.js`, `views.js`, `actions.js`, `app.js` | 상태·예시 응답·관리 화면·검토/승인·저장·진입 가드 |
| `region-map.js`, `asset-data.js` | 지역 선택과 내장 자산 참조 |
| `QUESTION_UI_GUIDELINE.md`, `CHECKPOINT_FLOW.md` | 한 화면의 결정 단위, 읽기 전용 정리와 원답 수정 |
| `style-rules.json`, `styles/`, `app.css`, `assets/` | 토큰·공통 UI·문답 스타일·로고·SUITE 원본 |
| `coverage.json`, `flow-data.json`, `flow-data.js` | feature ID·화면·경로·핸들러 추적. 완료 증명으로 사용하지 않음 |
| `integration-contracts.json` | 미래 연동 시 검토할 초안. 현 API/ERD나 인증 정책을 대체하지 않음 |
| 참고 루트의 `DEPTH_Style_Guide.html` | 스타일 가이드 1.4의 공통 시각 규칙 |
| 참고 루트의 `플로우.png` | 문답 → 브랜드 → 사진 → 디자인 → 제작·발행·성과 → 브랜드 갱신의 업무 흐름 |
| `backend/API.md`, `backend/ERD.md` | 기존 단일 창작자 서비스의 실제 연동 계약 참고. DEPTH 전체 기능의 확정 계약 아님 |

### 자료 간 차이와 적용 결정

| 구체적인 차이 | 이번 적용 |
| --- | --- |
| 흐름도 제목은 ‘이음’, 기존 React 홈·로고도 IEUM | 사용자 요구대로 DEPTH 명칭과 정적 SVG 사용 |
| `flow-data.json`의 로그인·가입 및 `/start/brand` 설명에는 가입 후 진입·중단 후 홈 진입이 남음 | v3.23 `app.js`·문답 가드를 우선. 소개 → 저장 위치 재개, 문답 완료 전 관리 진입 금지 |
| coverage A-01~A-04 인증 기록 및 원본의 계정 namespace·session 처리 | 인증 관련 부분은 의도적 제외. 한 공방의 로컬 시연 데이터만 유지하며 계정 기능을 복사하지 않음 |
| `integration-contracts.json`은 users·verified session·owner 검증을 가정 | 인증 기능 추가 근거로 쓰지 않음. 후속 서버 계약은 단일 창작자 전제에 맞게 별도 개정 |
| 흐름도는 촬영 5컷과 AI 합성, 바로 게시·발송 등을 연결 | v3.23처럼 사진 0장으로 진행 가능. 사진 요청·검수 및 외부 응답은 모의이며 실제 합성·게시·발송 성공으로 표시하지 않음 |
| 스타일 가이드의 B3 설명은 디자인 항목을 한 화면으로 묶지만 v3.23 문답은 항목별 작은 화면 | 초기 문답은 5항목별 생각 정리 → 비교 → 선택 후 편집. 관리 화면은 별도 작업 레이아웃 |
| `style-rules.json`의 font delivery/embedded 설명은 CDN·미동봉을 가정하지만 v3.23은 TTF 동봉 | `styles/01-typography.css` 및 assets의 로컬 SUITE를 기준으로 오프라인 로딩 |
| 공통 stepper 크기와 v3.23 문답 숫자 내비게이션이 다름 | 문답에는 `styles/09-question.css`의 최종 전용 배치 적용 |
| 가이드는 캡션 12px 하한이나 `09-question.css`의 `.question-topline-label small`은 `.6875rem` | 접근성 기준의 12px 하한을 유지하는 보정으로 기록하고 시각 비교 시 차이를 확인 |
| 소개 `questionWelcomeView()`는 wordmark 표시를 위해 viewBox를 잘라 쓰지만 원본 보존 요구가 있음 | 원본 전체 로고·심볼의 viewBox 비율 보존. 잘라낸 wordmark를 원본 로고로 대체하지 않음 |
| 상품 문답의 진행 조건·사진 선택 단위와 서버의 상품 초안·업로드 조건이 다름 | 현재 React는 문답 기준을 적용. 필드와 제한값은 [API.md 1.1절](../backend/API.md#depth-onboarding) 참조 |
| 기존 API/ERD는 외부 채널·이미지 생성 제외 및 일부 후순위 기능만 정의 | 현재 화면 범위를 제한하지 않음. 실제 연동은 계약 개정과 서버 검증 후 진행 |

지원 대상·무료 이용·문자 단가·결제·판매 수치·외부 채널 정책은 예시다. 화면을 재현한다고 실제 정책까지 확정한 것으로 해석하지 않는다.

## 2. 현재 React 구조와 재사용 기준

DEPTH 공통 디자인·문답/관리 Layout·메뉴·경로와 소개·관리 홈을 구현했다. 초기 문답 전체(4.1의 경로)와 5개 정리 확인, 완료 판정과 관리 진입 가드, 모의 생성(진행·실패·재시도·중단, 입력이 바뀌면 늦은 결과를 적용하지 않음), localStorage v2 문답 저장과 IndexedDB 사진 저장을 구현했다. 관리 하위 기능의 본문과 관리 쪽 자료 편집은 후속 구현이다.

| 현재 존재하는 파일/설정 | 상태와 활용 |
| --- | --- |
| `src/main.jsx`, `src/App.jsx`, `src/app/navigation.js` | 기존 BrowserRouter 유지, 문답/관리 중첩 Route 분리, 메뉴·단계 메타데이터. 루트의 문답 재개·관리 위치 복원은 5절 참조 |
| `package.json` | React/React DOM `^19.3.1`, Vite `^8.3.5`, react-router-dom `7.18.5`, JavaScript |
| `src/pages/HomePage.jsx`, `src/pages/questions/WelcomePage.jsx` | DEPTH 관리 홈 벤토(온보딩 작가명으로 인사하고 이 브라우저에 시연용으로 저장된 최신 확정 브랜드 문서 버전과 대표 상품명을 표시)와 문답 시작·이어가기를 제공하는 소개 화면 |
| `src/pages/ProductsPage.jsx`, `FundingPage.jsx`, `ProfilePage.jsx` | 상품·프로필은 대상 준비 중 경로로 replace 이동. 펀딩은 기존 호환 안내 유지 |
| `src/pages/questions/QuestionPage.jsx` 및 단계 페이지(`AboutQuestionPage`, `StoryQuestionPage`, `ChoiceItemsPage`, `ProductQuestionPage`, `ProductPhotoPage`, `CheckpointPage`, `CompletePage`) | QuestionPage는 경로별 단계 화면만 연결. 처음 이야기·브랜드·디자인은 공통 ChoiceStep, 다섯 정리 확인은 공통 CheckpointPage를 사용 |
| `src/pages/ManagementPage.jsx` | 관리 주요 경로는 준비 중 화면(문답 완료 후에만 진입) |
| `src/app/onboardingModel.js`, `questionRoutes.js`, `onboardingState.js`, `onboardingStorage.js`, `photoAssetStorage.js`, `MockJobProvider.jsx` | 업무 데이터·완료/정리 확인 판정, 경로 가드·세부 위치 정규화, localStorage v2(이관·쓰기 차단·필드 정규화는 5절 참조), IndexedDB 사진, 모의 작업 상태 |
| `src/services/mock/`, `src/services/exportService.js` | 모의 생성 결과·작업 실행기(시연용 실패 스위치 포함), 확정본 TXT·HTML·SVG·PNG·ZIP·PDF 인쇄·복사 내보내기 |
| `src/components/questions/` | ChoiceStep, QuestionParts, Dialog, JobDialog, RegionMap, PhotoImage, ExportDialog, BrandSample |
| `src/pages/NotFoundPage.jsx` | 미등록 경로 안내 유지 |
| `src/components/layout/AppLayout.jsx`, `Sidebar.jsx`, `MobileNavigation.jsx`, `QuestionLayout.jsx` | 관리의 사이드바/하단 5메뉴와 문답의 숫자형 5단계 내비게이션 분리. Outlet·본문 바로가기·경로 변경 시 제목 초점 유지 |
| `src/components/brand/BrandLogo.jsx`, `src/assets/brand/`, `public/depth-symbol.svg` | 원본 전체 viewBox의 DEPTH 로고·심볼, 파비콘. 어두운 배경의 img는 monochrome invert로 표시 |
| `src/components/common/` | 기존 공통 UI + Button, FormField, Card, StatusBadge. Button/LinkButton의 스타일 공유, CSS Modules 사용 |
| `src/index.css`, `src/styles/tokens.css`, `fonts.css` | IEUM 토큰 교체, DEPTH 원본 의미 토큰·반응형·접근성 기반, 로컬 SUITE 유지 |
| `src/assets/fonts/suite-variable.ttf` | 기존 SUITE 자산. 로컬 가변 서체 재사용 |
| `vite.config.js` | 127.0.0.1:5173, `/api` → 127.0.0.1:8080 프록시. 현재 모의 단계에는 업무 API를 호출하지 않음 |

React Router를 새로 설치하지 않는다. styled-components·Axios·React Query는 현재 의존성에 없으며 이번 구조에 필수로 추가하지 않는다. 버전 설치 상태는 잠금 파일을 따른다.

첫 구현의 원본 대비 보정: 관리 page box는 이 문서의 1440px를 적용한다(원본 `app.css` 최종 override는 1536px). 소개는 원본처럼 심볼 splash를 사용하되 잘라낸 wordmark 대신 전체 로고를 표시한다. 검토용 안내·관리 미리보기 링크를 추가하고, 문답 세부 표시는 12px 하한을 지킨다. 모달은 문답의 Dialog·JobDialog(native dialog, 초점 복귀)로 추가했고 드로어는 아직 없다.

검토 시작 경로는 `/questions/welcome`, `/questions/about`, `/home`이며 관리 하위 메뉴는 위 메타데이터에 모았다. 관리의 상품·사진 등 `:id` 상세 주소는 준비 중 화면으로만 열리며 실제 자료 존재 여부를 검증하지 않는다. 문답의 상품·사진 주소는 이 브라우저 자료에 없으면 복귀 안내를 보여준다. `?panel=profile`은 현재 프로필 준비 중 본문으로 표시하고 편집 패널은 후속 구현한다. 실행은 `frontend`에서 `npm run dev` 후 `http://127.0.0.1:5173`이다.

온보딩 저장 도입 전의 첫 화면 검증: 로컬 Chromium에서 직접 경로·리다이렉트·404, 메뉴·새로고침·뒤로가기, 320/390/767/768/1023/1024/1280/1440/1920px의 주요 화면, 원본 SVG 표시 비율, 긴 한글·200% 글자 크기, 키보드 초점·본문 바로가기·reduced-motion을 확인했다. 화면 이동 중 업무 API·외부 요청과 브라우저 저장은 발생하지 않았다. 원본 소개·홈을 별도 검토 프로필에서 열어 공통 색상·간격·배치를 비교했다. 실제 기기·Safari/Firefox·스크린리더 낭독과 문답 업무 흐름은 당시 검증 범위에서 제외했다.

문답 흐름 구현 검증(로컬 Chromium, Playwright 스크립트): 신규 방문 → 작가 소개 → 처음 이야기 → 브랜드 7영역 → 사진 0장 상품 → 디자인 5항목 → 다섯 정리 확인 → 완료 → 관리 홈; 세부 위치 새로고침·재접속 복원, 후보별 편집 보존, 원답 수정 시 관련 확인만 해제와 완료·관리 URL 복귀, 모의 실패·재시도·중단, 사진 일괄 선택(5장 제한)·IndexedDB 원본 복원·검수, 없는 상품·사진 주소 안내, TXT·ZIP 내보내기, 완료 후 관리 새로고침·문답 왕복·루트 재진입, v1 이관·읽을 수 없는 기록 보호·저장 실패 시 입력 유지, 390px 가로 넘침·키보드 조작, 기존 인증·호환 경로 정규화를 확인했다. PDF 인쇄 창·PNG·복사, 태블릿 폭, Safari/Firefox·실제 기기·스크린리더, 여러 탭 동시 사용은 미검증이다.

## 3. 디자인 시스템

### 3.1 플랫폼 로고와 공방 브랜드의 구분

`assets/depth-logo.svg`의 viewBox는 `0 0 4537 466`, `assets/depth-symbol.svg`는 `0 0 720 466`이다. 원본 path·형태·viewBox 비율을 유지하고 높이 자동 계산 또는 contain으로 표시한다. 심볼을 정사각형으로 잘라 쓰거나 DEPTH 글자를 일반 폰트로 다시 만들지 않는다. 로컬 정적 SVG import 또는 속성만 JSX 표기로 변환한 컴포넌트를 사용한다. currentColor는 img 바깥 색을 상속하지 않으므로 인라인 SVG 적용 여부를 일관되게 정한다. 홈 링크에 접근 가능한 이름을 제공하고 중복 alt 낭독은 피한다.

DEPTH 로고·SUITE·공통 팔레트는 **플랫폼 UI**다. 문답에서 만드는 공방 로고·컬러·서체·스타일 시트는 **사용자 결과물**이다. 공방 브랜드 선택으로 플랫폼 전체 테마나 DEPTH 로고를 바꾸지 않는다. 예시 공방 이름·상품·경력·매출은 실제 명장님 정보로 초기 등록하지 않는다.

### 3.2 색상과 상태

아래 값은 `style-rules.json`과 `styles/02-colors.css`에서 확인한 값이다. 화면별 hex 하드코딩 대신 의미 토큰을 사용한다. 색 단계 전체는 원본 color_ramps를 참조한다.

| 역할 | 원본 값/토큰 |
| --- | --- |
| Brown / Charcoal / Forest / White / Sage | `#635043` / `#30302C` / `#000C00` / `#FFFFFF` / `#818E88` |
| 주 행동 | `--action-primary`: Charcoal, 글자 White; hover Forest |
| 선택 면 | `--surface-selected`: Sage 100 `#E7ECE9`, 강조 글자 Forest |
| 앱/카드 면 | `--surface-app`: neutral-100, `--surface-default`: White |
| 긍정·완료 | Forest 500 `#4E805C`; 배경 50, 작은 글자 600, 경계 300 |
| 부정·오류 | Negative 500 `#AF5C5C`; 배경 50, 작은 글자 600, 경계 300 |
| 대기·주의 | Sage 대기, Brown 안내. 완료나 별도 오류 팔레트로 취급하지 않음 |

초안·중지·미연결은 기본 중립 상태다. AI 생성됨과 사용자 확정, 승인 대기와 실행 성공을 구분한다. 상태는 색과 함께 텍스트·아이콘으로 알린다. Sage 500 위에 작은 흰 글씨를 쓰지 않고, 그라데이션은 브랜드 소개에 한정해 입력·밀집 데이터 면에 쓰지 않는다.

### 3.3 타이포그래피·간격·크기

SUITE 가변 300–900, `font-display: swap`, 한국어 시스템 대체 폰트를 사용한다. 본문 16px/26px, 제목은 자연 높이와 유동 크기를 사용하며 캡션 하한 12px, 터치 입력 16px, 오류 안내 14px를 지킨다.

| 역할 | 크기 / 줄높이 / 굵기 (`style-rules.json`) |
| --- | --- |
| display | 32 / 40 / 600 |
| page | 28 / 36 / 700; 모바일 24 / 32 |
| section | 24 / 32 / 600; 모바일 20 / 28 |
| subsection | 20 / 28 / 600 |
| title / body | 16 / 24 / 600, 16 / 26 / 400 |
| ui / small / caption | 14 / 22 / 500, 13 / 20 / 400, 12 / 18 / 500 |
| 문답 제목·긴 답변 | 전용 가이드: 제목 약 26–36px 유동, 긴 답변 데스크톱 18px·모바일 16px |

간격 스케일(px)은 0·4·8·12·16·20·24·32·40·48·64·80·96이다. 부모 gap이 배치 간격을 소유하고 자식 margin을 중복하지 않는다. 원본 역할 예외인 도움 간격 6px도 공통 토큰으로 관리한다.

| 항목 | 원본 기준(px) |
| --- | --- |
| 페이지 여백 | 데스크톱 32, compact·태블릿 24, 모바일 16 |
| 카드 안쪽 / 필드 사이 / label-input / 버튼 그룹 | 24(축소 20, 모바일 16) / 20 / 8 / 12 |
| radius | 입력·버튼·탭 6, 태그 4, 내부 카드·미디어 8, 카드 12, 모달·벤토 16, 드로어 0 |
| 버튼·입력 높이 | 기본 44, 작은 데스크톱 버튼 36, 큰/모바일 버튼 48, 모바일 작은 버튼·아이콘 버튼 44; 긴 글자는 높이 확장 |
| textarea / 목록·표 행 | 최소 120 / 최소 56 |
| 아이콘 / 경계 / 선택 경계 | 16·20·24 / 1 / 2 |
| 포커스 | 외곽선 2, offset 3 |
| 모션 | fast 120ms, normal 180ms, panel 240ms; prefers-reduced-motion 존중 |

### 3.4 레이아웃·반응형·오버레이

| 구간(px) | 열 / gap / 여백 | 관리 내비게이션 |
| --- | --- | --- |
| 1280 이상 | 12 / 24 / 32 | sidebar 240, header 72 |
| 1024–1279 | 12 / 20 / 24 | sidebar 208, header 72; 보조 rail은 drawer |
| 768–1023 | 8 / 20 / 24 | sidebar 없음, header 64, bottom nav 72 |
| 767 이하 | 4 / 16 / 16 | header 64, bottom nav 72, 전체 화면 drawer |

관리 page box 최대 1440px(패딩 포함), 읽기 본문 704px, wizard 960px. 문답 전용 중심축 최대 1280px, 질문 카드·footer 최대 960px를 사용한다. 관리 벤토를 문답에 적용하지 않는다. 문답 비교는 데스크톱 동등 3열, 태블릿 2열 또는 1열, 모바일 1열이다. 카드 높이를 잘라 맞추지 않고 선택 버튼의 기준선을 맞춘다.

관리 홈 벤토는 나의 브랜드와 상품 → 목표 → 일정 → 채널 → 소식의 DOM 읽기 순서를 유지한다. 기본 최소 행 184px에서 내용에 맞게 늘린다. dense·CSS order로 시각 순서를 바꾸지 않는다. 긴 문서·폼·표·캘린더는 연속 작업 영역을 유지한다.

모달 기본 480px, 넓은 모달 720px, 비교 1080px, 드로어 420px; 뷰포트 여백 24px, 최대 높이 `100dvh - 48px`. 모바일 모달은 전체 화면·radius 0·본문 스크롤·고정 행동 영역을 사용한다. 레이어는 base 0, dropdown 20, sticky 30, scrim 40, drawer 50, dialog 60, toast 70, tooltip 80이다.

제품 사진 1:1 contain, 참고 이미지 4:3 contain, 사진 편집 16:10 contain을 기본으로 한다. 원본 상품 형태를 자르지 않는다. SNS 피드 1:1, 스토리 9:16은 결과물 규격이며 앱 전체를 고정 화면비로 자르지 않는다.

### 3.5 공통 컴포넌트와 접근성

- 버튼은 주·보조·조용한 행동·위험 행동을 구분한다. 입력은 실제 label, 도움·오류 연결, `aria-invalid`를 제공한다. 필수·선택을 구분하고 오류 시 입력을 지우지 않는다.
- 카드·후보 비교·선택 후 편집·상태 배지·토스트·모달·드로어·사진 원본 비교를 공통화한다. 페이지별 임의 크기·색·radius를 반복하지 않는다.
- 모달은 진입 초점, 내부 포커스 유지, Esc·닫기, 종료 후 원래 버튼 또는 결과 초점 복귀를 구현한다. native dialog도 React의 상태·수명 관리가 필요하다.
- 모의 AI 대기는 중앙 팔각 링, 텍스트형 3단계와 짧은 대기 문구를 사용한다. 추정 퍼센트·임의 소요 시간·중복 점 애니메이션을 넣지 않는다. 중지·실패·재시도와 입력 보호를 제공한다.
- reduced-motion에서는 반복 모션을 줄이거나 정지하고 상태 텍스트는 유지한다. 키보드만으로 후보 선택·편집·확정·메뉴·오버레이를 사용할 수 있어야 한다.
- 일반 텍스트 대비 4.5:1, 활성 컨트롤 경계 3:1, 기본 터치 대상 44px 기준을 검증한다. 긴 한글·URL·숫자·버튼 문구는 줄바꿈과 자연 높이로 처리하고 브라우저 확대를 막지 않는다.

`styles/depth.css`는 01 typography·02 colors·03 foundations·04 base·05 components·06 layout·08 bento를 불러온다. 실제 프로토타입은 뒤에 `app.css`, `09-question.css`를 적용한다. `07-guide.css`와 Style Guide HTML의 견본·스와치·설명용 CSS는 가이드 전용이며 앱에 통째로 넣지 않는다. 최종 cascade의 의미를 확인해 React 공통 토큰·기반 스타일·CSS Modules로 옮긴다.

## 4. 화면과 상태 흐름

### 4.1 초기 문답

아래 경로는 원본의 hash 뒤 경로를 React BrowserRouter 경로로 옮긴 기준이다. 아래 흐름을 모두 모의 동작으로 구현했다. 단계 안 세부 위치는 query(`?step=`, `?q=&pane=`, `?view=`, `?intro=`, `?item=&view=`)로 URL에 두어 뒤로가기·새로고침과 화면이 일치한다.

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

| 데이터 영역 (`engine.js`) | 문답 표시 (`questions.js`) |
| --- | --- |
| 미션·비전·가치 | 브랜드의 약속 |
| 에센스·퍼스널리티 | 브랜드의 성격 |
| 브랜드 스토리 | 시작한 이야기 |
| 타깃·제공 가치 | 고객과 전할 가치 |
| 포지셔닝 | 우리 작품을 고를 이유 |
| 말투·슬로건 | 말투와 문장 |
| 시각 방향 | 눈에 보이는 인상 |

디자인 5항목은 컬러 팔레트(색), 서체 조합(타이포그래피), 로고(이름·로고), 채널별 판형(사용할 곳), 스타일 시트(한눈에 보는 스타일)다. 플랫폼 DEPTH 로고 생성 기능과 혼동하지 않는다.

### 4.2 문답 공통 행동과 정리 확인

문답은 상시 GNB 없이 상단 5단계 내비게이션과 현재 세부 위치를 보여준다. 한 화면에는 한 결정만 요청한다. 이전은 하단 왼쪽, 다음·확정은 오른쪽에 배치한다. 선택 질문의 건너뛰기는 v3.23 화면별 위치를 따르며 작가 소개 등은 카드 우측 상단의 작은 행동으로 제공한다. 도움은 요청 후 열고 앞 답변은 접힌 근거 영역에서 확인한다.

후보 비교에서는 세 방향의 차이·짧은 적용 문장·선택 버튼을 동등하게 보여준다. 선택 후 선택한 결과만 검토하며 사용자가 요청하면 편집을 연다. 후보 사이를 왕복해도 각 후보의 편집 내용을 보존한다. 선택 자체가 새 AI 작업이나 자동 확정을 의미하지 않는다.

건너뛴 답의 초안은 보존하되 제안 근거에서는 제외한다. 모두 건너뛰었다면 정보 부족을 안내하고 사실을 주장하지 않는 표현 방향만 제안한다. 이전 이동·브라우저 뒤로가기·재접속에서도 입력과 진행 위치를 보존한다.

5개 checkpoint는 진입 시 답변 기반 모의 정리를 자동 준비하고 읽기 전용으로 보여준다. 화면 안에 직접 수정·재정리 버튼을 추가하지 않는다. 사실 수정은 이전 단계로 돌아가 원답을 바꾼 후 재진입한다. 실패 재시도는 작업 상태 UI에서 제공한다. 확인한 문서는 결과함에 기록하고 빈 선택 정보는 미입력으로 표시한다.

`question-checkpoints.js`의 source signature와 accepted 관계를 재현한다. 원답·선택·편집이 달라지면 관련 확인이 유효하지 않으며 이전 단계부터 필요한 정리를 다시 확인한다. 모든 downstream 입력을 삭제하는 방식으로 처리하지 않는다. 생성 시작 시 입력 버전을 기록해 늦은 모의 응답이 새 편집을 덮어쓰지 못하게 한다. 후속 관리 화면에서도 수정된 버전에 대해 검토·승인을 갱신해야 한다.

### 4.3 진입·재개·관리 화면

신규 작업은 소개, 진행 중 작업은 저장한 문답 위치로 재개한다. 작가 정보·첫 방향·브랜드 7영역·상품 조건·디자인 5항목과 5개 checkpoint 확인이 충족되어야 완료로 이동한다. 완료 전 관리 URL을 직접 열어도 필요한 문답 위치로 복귀한다. 로그인 가드로 구현하지 않는다.

완료 화면에서 관리 `/home`으로 이동하고, 관리의 ‘브랜드 질문 이어하기’는 마지막 문답 위치를 복원한다. 완료 후에는 유효한 관리 경로를 새로고침해도 유지한다. 루트의 모드별 재개 규칙은 5절을 따른다. 관리 이동 권한을 데이터 삭제나 가입 상태로 표현하지 않는다.

| 관리 메뉴 | 등록된 경로와 목표 기능(원본 flow-data 기준, 현재 구현 범위는 2절) |
| --- | --- |
| 홈 | `/home`: 할 일·목표·일정·채널·소식, 해당 작업으로 연결 |
| 브랜드 | `/brand/document`, `/brand/design`, `/brand/changes`: 문서·프로필 편집·디자인·변경 영향·이력·복원 |
| 작업 | `/work`, `/work/projects/:projectId`, `/work/publishing`, `/work/messages`, `/work/messages/:messageId`, `/work/approvals`, `/work/calendar`, `/work/exports` |
| 성장 | `/growth/sales`, `/growth/opportunities` 및 `/:opportunityId`, `/growth/documents` 및 `/:documentId` |
| 자산함 | `/assets/products` 및 `/:productId`, `/:productId/photos/:photoId`, `/assets/results` |

채널 연결(`/settings/channels`), 요금·문자 충전(`/settings/billing`), 운영팀 문의(`/help/inquiries` 및 상세)는 원본처럼 보조 진입으로 두고 상위 메뉴를 늘리지 않는다. 알림·공방 프로필·견본·변경 비교·내보내기 옵션·고객 문의 등은 호출 화면의 패널 또는 query 상태다. 인증·계정 전환 패널은 제거한다. 채널 키·결제 정보 등 실제 비밀정보를 입력받거나 저장하지 않는다.

제작 → 검토 → 사용자 확정 → 모의 실행 결과, 브랜드 변경 → 영향 확인 → 선택 대상 갱신 → 재검토의 흐름을 재현한다. 관리 본문을 구현할 때 문답의 확정 자료를 함께 사용한다. 예시 매출·반응·공고·고객 정보와 실제 입력을 명확히 구분한다.

## 5. React 구성과 경로 전환 방침

다음은 전체 개편 구성이다. 현재 구현한 부분은 2절에서 구분하며 후속 상태·서비스·저장 모듈의 빈 파일을 미리 만들지 않는다.

| 제안 위치 | 역할 |
| --- | --- |
| 기존 `App.jsx`, `components/layout/` 개편 + 신규 QuestionLayout | 진입/재개 분기, 문답 Layout과 관리 AppLayout 분리, 기존 Router 활용 |
| 신규 `pages/questions/` | Welcome·About·Story·Brand·ProductPhoto·Design·Checkpoint·Complete 페이지와 CSS Modules |
| 기존 HomePage 개편 + 신규 `pages/brand/`, `work/`, `growth/`, `assets/`, `settings/` | 관리 화면을 원본 기능별로 순차 구현 |
| 기존 `components/common/` 확장 | FormField, Button, CandidateComparison, SelectedCandidateEditor, StatusBadge, Dialog, Drawer, JobProgress, PhotoComparison 등 실제 반복 UI |
| 기존 `components/brand/BrandLogo` 개편, 신규 `assets/brand/` | DEPTH 원본 로고·심볼 앱 자산; 참고 원본은 그대로 보존 |
| 기존 `styles/tokens.css`, `fonts.css`, `index.css` 개편 | DEPTH 공통 토큰·SUITE·기반 접근성. 페이지 스타일은 CSS Modules |
| 신규 `features/` 또는 도메인별 상태 모듈 | 답변·상품·후보·revision·checkpoint·확인 무효화; UI 열림 상태와 업무 데이터 분리 |
| 신규 `services/mock/`, `fixtures/`, `storage/` | 모의 생성/외부 실행, 명시적 예시 데이터, localStorage/IndexedDB 어댑터 |

화면은 모의 서비스 계약을 호출하며 JSX에서 fixture 생성·브라우저 저장·지연 타이머를 뒤섞지 않는다. React state/reducer와 필요한 범위의 Context로 시작한다. 모의 서비스는 성공·실패·대기·취소를 표현하고 작업 식별자·입력 버전을 확인한다. 실제 API 교체 시 서비스 경계를 활용한다.

문답 입력·진행 위치·후보별 편집·확인 signature·관리 모드는 localStorage 키 `ax-coaching-platform:depth:onboarding`의 v2 기록에 저장한다. 사진 메타데이터는 이 기록에, 원본 Blob은 IndexedDB `ax-coaching-platform-depth`의 `photo-assets`에 저장한다. 시연용 저장임을 표시하고 브라우저 데이터 삭제 시 사라짐을 안내한다. 저장 실패 시 입력을 유지하며 저장 완료를 표시하지 않는다. 인식 가능한 v1에서는 작가 답변·확인 여부·마지막 경로를 이관한다. 첫 v2 쓰기 전에 `:v1-backup`을 붙인 키가 비어 있으면 v1 원문을 복사한다. 읽을 수 없는 JSON·인식할 수 없는 형식·미래 버전은 쓰기를 차단하고, 사용자가 원문을 별도 키에 보관하는 작업에 성공해야 저장을 재개한다. 반면 `version: 2`이고 `stages`가 객체이면 내부 필드를 정규화한다. 예를 들어 문자열이 아닌 작가 답변이나 ID가 잘못된 상품은 제외하고 다음 쓰기에 반영하므로 이 경우 원문 백업은 보장되지 않는다. 로컬 namespace는 인증·소유권의 근거가 아니다.

| 현재 경로 | 전환 방침 |
| --- | --- |
| `/` | 신규는 `/questions/welcome`. 문답 모드는 마지막 위치를 선행 조건에 맞춰 재개하며, 위치가 없거나 복원할 수 없으면 소개로 이동. 완료 상태이면서 관리 모드이면 저장된 관리 경로와 쿼리를 복원하고 경로가 없거나 등록된 관리 경로와 일치하지 않으면 `/home`으로 이동 |
| `/profile` | `/brand/document?panel=profile`로 replace 이동. 대상은 프로필 준비 중 화면 |
| `/products` | `/assets/products`로 replace 이동. 대상은 상품 준비 중 화면 |
| `/funding` | 원본에 동등한 펀딩 경로가 없어 기존 준비 중 안내를 호환 경로로 유지하고 새 주 메뉴에서는 제외. 성장 문서로 임의 매핑하지 않음 |
| `*` | NotFoundPage 유지; 복귀 행동은 현재 문답/관리 상태에 맞춤 |
| 원본 `/start/brand` | `/questions/start` 별칭으로 정규화하고 선행 단계 가드 적용 |
| 원본 `/login`, `/signup`, recovery query | `/`와 같은 진입 규칙 적용; 계정 복구 패널은 열지 않음 |

관리 경로를 직접 열면 신규 방문은 소개로, 문답 진행 중에는 처음 막힌 단계 또는 정리 확인으로 이동한다. 완료 후에는 요청한 경로를 연다. `/products`·`/profile`의 이동 대상과 `/funding`에도 이 가드를 적용한다. 미등록 문답 경로는 문답 Layout의 404, 나머지는 관리 가드를 거쳐 관리 Layout의 404로 처리한다.

## 6. 기능 추적과 완료 조건

`coverage.json`은 164개 기록(원본 AI 분류 34, 일반 130)과 화면·핸들러 대응을 담는다. **164개 기록은 실제 기능 164개 완성이나 실제 AI 34개 연동을 뜻하지 않는다.** 원본의 `production_connected`도 false다. 원본 README의 검사 통과 기록은 React 앱의 검증 결과가 아니다.

후속 구현 작업에서는 원본 feature_id를 유지한 대응표를 작업 기록에 관리한다. 각 행에 원본 화면/route/handler, React 화면·동작 위치, 화면 재현 상태, 모의 동작 상태, 실제 연동 상태, 의도적 제외 사유, 검증 시나리오·결과를 따로 기록한다. 미구현·부분 구현·검증 완료를 구분하고 원본 coverage 파일은 수정하지 않는다. 새 추적 파일은 실제 작업에서 필요할 때만 만든다.

A-01~A-04의 인증은 의도적 제외다. A-05 가게 기본 정보·A-08 프로필 같은 업무 정보는 작가 소개/프로필 편집으로 이동하므로 A 영역 전체를 제외하지 않는다. A-07은 가입 절차를 제외하고 소개→문답 진입으로 대체한다. A-06·X3-02 지원 대상/무료 적용은 실제 정책 미확정으로 명시하고 화면 예시만 재현한다. EXT-AUTH의 앱 인증은 제외, 채널 연결은 모의 결과만 제공한다. 계정 전환·로그아웃은 공통 핸들러에 숨어 있어도 이식하지 않는다.

현재 완료는 대상 화면의 시각 재현과 연결된 모의 행동·복원·오류 처리가 검증된 상태다. 실제 연동은 별도 상태로 계속 미연결로 표시한다. 내보내기는 원본의 확정본 기준과 TXT·HTML·SVG·PNG·ZIP·PDF용 인쇄 흐름을 참고하며 브라우저 파일 생성/인쇄 요청과 실제 파일 저장 완료를 구분한다. 공개 공유 링크나 실제 AI 이미지 변환을 완료했다고 표시하지 않는다.

### 검증 기준 (후속 프론트 구현 시 수행)

| 영역 | 완료 판단 |
| --- | --- |
| 기본 흐름 | 신규 소개 → 작가 소개 → 처음 이야기 → 브랜드 7영역 → 상품·사진 → 디자인 5항목 → 완료 → 관리, 각 5개 정리 확인 누락 없음 |
| 진입 | 완료 전 관리 직접 URL 차단·재개, 완료 후 관리 새로고침·문답 왕복, 인증 경로 정규화 |
| 선택·수정 | 이전 이동·선택 질문 건너뛰기, 후보별 편집 보존, 선택 후 편집·확정, 미확정/건너뛴 답 근거 제외 |
| 확인 상태 | 원답 변경 시 관련 확인 무효화, 재정리·재확인, 기존 입력·이력 보존, 늦은 결과의 덮어쓰기 방지 |
| 사진 | 0장 진행, 일괄 선택, 원본 보존·검수·다른 컷 복귀, 실제 합성 결과로 오인시키지 않음 |
| 복원 | 새로고침·브라우저 재접속 시 입력·위치·후보·편집·확인 복원; 저장 불가·손상·구버전 시 임의 초기화 없음 |
| 실패 처리 | 모의 AI/외부 실행의 대기·실패·재시도·취소, 중복 클릭, 대기 중 입력 변경, 취소 후 초점·입력 보존 |
| 관리 | 5개 메뉴·하위 작업·패널 이동, 문답 자료 공유, 수정 후 승인 무효화, 모의 실행 상태 구분 |
| 반응형 | 1440×900, 1920×1080, 390×844 및 1024/768/767px 경계 확인. 데스크톱·태블릿·모바일 메뉴·비교·드로어·긴 문서 넘침 검사 |
| 긴 내용 | 긴 한글 이름·답변·URL·금액·버튼·수동 줄바꿈, 200% 확대, SUITE 로딩 실패 대체 글꼴, 필수 내용 잘림 없음 |
| 접근성 | 키보드 탭 순서·가시 포커스·모달 포커스 유지/복귀·Esc·오류 연결·상태 낭독·reduced-motion |
| 정적 자산 | DEPTH 로고/심볼 원본 형태·비율, 플랫폼과 공방 결과물 분리, 예시와 실제 입력 구분 |
| 코드 | frontend의 실제 스크립트 `npm run lint`, `npm run build`. 현재 `npm test` 스크립트 없음 |

## 7. 후속 실제 연동과 남은 결정

실제 연동은 별도 요청 단계에서 API/ERD의 DEPTH 차이를 정리·개정한 뒤 진행한다. 서버의 단일 창작자 ID, 입력/관계 검증, ID·version·금액 문자열, PATCH 생략/null, 버전 충돌, 확정본 보존, 트랜잭션, AI 중복 방지·실패·늦은 응답을 검증해야 한다. 브라우저 저장을 DB 성공으로 대체하지 않는다. 실제 키와 외부 AI 호출은 백엔드에만 두고 인증 기능을 임의로 추가하지 않는다.

남은 결정은 실제 채널·문자·결제·지원 정책, DEPTH 데이터와 기존 DB/API의 매핑·사진/가격 계약 조정, 기존 펀딩 기능의 최종 위치다. 이러한 미정 사항은 현재 모의 화면 구현을 중단할 이유가 아니며 사실처럼 임의 확정하지 않는다.

다음 작업은 관리 하위 화면과 모의 작업을 구현하는 것이다. 이어서 원본 coverage와 대조하고 반응형·접근성·실패 처리·복원을 검증한다.

이번 문서 개정에서는 자료·코드·경로와 네 문서의 정합성을 검토했다. 패키지 설치·앱 실행·lint/build·브라우저 동작 검증·DB 테스트는 수행하지 않았으며 커밋·push·merge도 하지 않았다. 위 검증표는 향후 완료 조건이다.
