# DEPTH v28 화면 대응표

기준은 2026-12-05 `git fetch origin` 직후 `origin/develop` 및 `feat/frontend-depth-v28`의 동일 HEAD `54cb39e73effac405dbac96d9b487bace99d62dc`다. 시작 시 작업 트리는 깨끗했고 병합·리베이스가 진행 중이지 않았다. 기준에는 PR #38의 W2-4와 PR #39의 계정 통합이 포함된다. v28의 제품 변경은 [구현 계약](IMPLEMENTATION_PLAN.md)에 정의한다. 현재 라우트와 동작은 [React 라우터](../../../frontend/src/App.jsx), [내비게이션](../../../frontend/src/app/navigation.js), [기존 화면 문서](../../../frontend/DESIGN.md), [API 명세](../../../backend/API.md)를 기준으로 기록했다.

## 원본의 실행 구조

- `C:/dev/reference/DEPTH_MAIN_Onboarding_All_v28(3).zip`의 157개 항목을 확인했고 CRC 검사 결과 오류는 없었다. SHA-256은 `3f9079b4d9249e3d3356d5b47dddf7e9d88bb8adf7ca5fc5976aec938555fc3e`다. 아래 원본 경로는 ZIP 안 `DEPTH_complete_v28/` 기준이다.
- `index.html`은 두 단일 HTML로 이동하는 런처다. `DEPTH_MAIN_v26.html` 및 `source/main/index.html`은 새 브라우저 컨텍스트에서 `#/home`을 연다. `js/bootstrap-main-v25.js`가 로컬 데모 세션과 준비된 시연 상태를 만든다. `DEPTH_onboarding_v26.html` 및 `source/onboarding/index.html`은 `#/questions/welcome`을 연다. `bootstrap-questions.js`는 독립적인 로컬 문답 위치를 복구하며 원본의 완료 기본값은 `#/work`다. 제품 목표의 완료 기본값은 `/home`이다.
- CSS 적용 순서는 양쪽 공통으로 `base → task-flows → task-design → studio → workshop → dark-refinement → tech-renewal → main-flow-v12 → bento-system-v12 → question-grid-tokens → question-grid`다. MAIN 끝에는 `main-v25.css`가, 온보딩 끝에는 `onboarding-surface.css → welcome-center.css`가 붙는다. MAIN은 마지막 JS가 `data-main-tone=v25`를 적용하고, 온보딩 HTML은 시작부터 `data-onboarding-surface=solid`를 가진다.
- JS는 `vendor/jszip → assets → visual-assets → flow-map → core → views → management → actions → region → questions → question-fields → checkpoints → bootstrap(main-v25 또는 questions) → events → task-flows → account → task-design → studio → workshop → question-grid-spec → question-grid → question-one-screen` 순서다. MAIN의 마지막 `main-v25.js`가 주요 관리 라우트와 집중 작업·패널의 표시를 덮어쓰며, 나머지는 앞선 `renderView` 체인에 맡긴다. 문답의 CSS 우선순위와 배치는 `question-grid.js`의 슬롯 구성 및 `question-one-screen.js`의 상태 정규화 결과까지 본다.
- 단일 HTML과 소스 진입점의 인라인/외부 블록을 순서대로 비교했다. 수정된 라인은 `base.css`의 폰트 URL, `visual-assets.js`의 사진 URL·fallback, `question-fields.js`의 사진 fallback, `studio.js`의 기본 사진 URL에서 상대 경로를 data URI로 치환한 부분이었다. 네 진입점을 세 크기에서 열어 대표 라우트·배경·그리드·처리 화면의 동등한 결과를 확인했다. 최초 애니메이션의 프레임별 opacity는 실행 경과 시점에 따라 달라졌다. `file:` 문서의 로컬 저장소 공유를 제품 복구 계약으로 삼지 않는다.
- `README.txt`, `source/main/README_MAIN.md`, `source/onboarding/README_SURFACE.md`, `README_CENTER.md` 및 MAIN `grid/final-visual-review.md`를 읽었다. MAIN의 `grid/v26-component-review.json`, `grid/main-qa-*.json`, `scripts/main-hover-regression-qa.js`, `main-fields-qa.js`는 검토 대상과 fixture를 식별하는 데 사용한다. 이전 README·`flow-map.js`의 설계 목록에는 가려진 인증과 실제 렌더러가 사용하는 경로가 함께 있다. 116개×6의 원본 QA 기록은 납품본의 과거 결과다.

## 표 읽는 법

총 **74개 화면·상태군**이다. 현재 React 대응점 66개 중 서버 연동 38개, 혼합 7개, 준비 21개다. 현재 전용 화면이 없는 신규 5개 중 홈·판매/반응 리포트·새 제출 자료·프로필 4개는 디자인 단계에서 만들고, AI 검토 1개는 W2-5B로 넘긴다. 원본의 시연 전용 3개 상태군은 제외한다. 한 행에 묶인 문답·단계·패널은 명시된 하위 위치를 모두 포함하며 개별 상태를 독립 라우트로 세지 않는다. 연동은 실제 서버 계약 사용, 혼합은 실제 저장/조회에 로컬 표현·정규 처리 또는 미연동 부분이 함께 있는 경우, 준비는 기존 경로와 안내 UI가 있는 경우다. 표의 D/EP 코드는 API 명세의 기존 코드다. `A-me/login/signup/logout`은 각각 `GET /api/auth/me`, `POST /api/auth/login|signup|logout`를 가리키며 변경 요청 전에 `GET /api/auth/csrf`를 사용한다.

원본 파일은 위의 각 HTML이 읽는 `source/main/js`, `source/main/css`, `source/onboarding/js`, `source/onboarding/css` 아래에 있다. 공통 이름의 파일은 해당 행의 영역을 기준으로 찾는다. 구체적인 치수와 최종 스타일의 우선순위는 [구현 계약의 디자인 시스템](IMPLEMENTATION_PLAN.md#디자인-시스템-구현-계약)을 따른다.

## 전체 화면 대응표

### 인증과 공통 진입

| 화면 ID | 화면 이름 | 원본 진입 경로 또는 hash | 원본 HTML·JS·CSS 근거 | 현재 React 라우트 | 현재 React 컴포넌트 | 기존 기능 구현 상태 | 목표 디자인 및 레이아웃 | 재사용할 API | 신규 구현 필요 여부 | 빈 상태 처리 | 담당 UI 작업 단계 | 주의사항 및 미확정 사항 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| A01 | 로그인 | 숨은 #/login | `views.js` views.authView / `events.js` render | `/login` | AuthPage | 연동 | 단색 중앙 폼 | A-login·CSRF | 재사용 | 필드·요청 오류 표시 | UI-2 | 원본 정상 런타임은 문답으로 우회 |
| A02 | 회원가입 | 숨은 #/signup | `views.js` views.authView / `events.js` render | `/signup` | AuthPage | 연동 | 단색 중앙 폼, 확인 칸 포함 | A-signup·CSRF | 재사용 | 중복 아이디·검증 안내 | UI-2 | 성공 시 로그인, 원본 휴대폰·간편 로그인 제외 |
| A03 | 로그인 상태 확인/서버 초기 로딩 | 해당 없음 | 승인 및 React App/ServerEntry | 모든 보호 경로 | SessionRoutes / AuthSurface / ServerEntry | 연동 | 중앙 상태 안내, 업무 열기 오류 구분 | A-me·D-ON-01 | 재사용 | 로딩과 실패·재시도 구분 | UI-1B·2 | 세션 확인 전에 업무 Provider 미마운트 |
| A04 | 인증 오류/재확인 | 옛 인증 오류 패널 (현재 숨음) | `views.js` views.authView / `events.js` | `/login·/signup 또는 현재 요청 주소` | AuthSurface / AuthPage | 연동 | 오류 문구와 필드 연결 | A-me·A-login·A-signup | 재사용 | 401·429·통신 실패 구분 | UI-2 | 오류만으로 입력을 잃지 않음 |
| A05 | 로그아웃/세션 만료 | 공방 설정의 로컬 전환 계열 | `workshop.js`·`workshop.css` / `account.js` | 공방 설정·문답 레이아웃·보호 URL | LogoutButton / SessionRoutes | 연동 | 확인 가능한 진행·실패 표시 | A-logout·CSRF·A-me | 재사용 | 실패 때 재시도 안내 | UI-2·4A·6B | 정상 로그아웃·확인된 만료는 /login |
| A06 | 미등록 주소/없는 자료 | 알 수 없는 hash | `views.js` renderView fallback / `task-flows.js`·`task-flows.css` | 보호 와일드카드·상품/작업 상세 | NotFoundPage / MissingRecord / WorkProjectPage | 연동 | 해당 테마의 안내와 복귀 링크 | 해당 조회 | 재사용 | 없는 자료와 통신 실패 구분 | UI-2·4B·5C | 완료자의 404 복귀는 홈 라벨·주소 함께 변경 |
| A07 | 계정 찾기·인증 수단 선택 시연 | 옛 #/login?panel=recovery | `views.js` views.authView / flow-map.js / `events.js` | 없음 | 없음 | 제외 | 기존 로그인·가입 화면만 제공 | 없음 | 제외 | 실제 복구 경로 없음 | UI-2 | events.js가 숨기는 옛 설계, 이메일·휴대폰·소셜 미도입 |

### 온보딩

| 화면 ID | 화면 이름 | 원본 진입 경로 또는 hash | 원본 HTML·JS·CSS 근거 | 현재 React 라우트 | 현재 React 컴포넌트 | 기존 기능 구현 상태 | 목표 디자인 및 레이아웃 | 재사용할 API | 신규 구현 필요 여부 | 빈 상태 처리 | 담당 UI 작업 단계 | 주의사항 및 미확정 사항 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| O01 | 초대 시퀀스 4프레임/시작 | `#/questions/welcome` | `questions.js`:11 / `welcome-center.css` | `/questions/welcome` | WelcomePage | 연동 | 로고→제목→설명→시작 문구·버튼, 중앙 | D-ON-01 | 재사용 | 신규 시작/재개 링크 | UI-3A | 인증 통과 후, 모바일·모션 감소에서 버튼 접근 |
| O02 | 작가명·작업 분야 | `#/questions/about 첫 화면` | `questions.js` / `question-fields.js` / `question-grid.js`·`question-grid.css` | `/questions/about?step=0` | AboutQuestionPage | 연동 | 제목·설명·두 필드 | D-PF-01·02·D-ON-02 | 재사용 | 필수 검증 | UI-3B | 선택 문항과 구별 |
| O03 | 작품·재료/기법·공방명·경력·지역·참고 링크 | `#/questions/about, 로컬 위치` | `questions.js` / `question-fields.js` / region.js / `question-grid.js`·`question-grid.css` | `/questions/about?step=1…6` | AboutQuestionPage / RegionMap | 연동 | 1문항·경력 조절·시도/시군구 선택 | D-PF-02·D-ON-02 | 재사용 | 선택 입력·건너뛰기 | UI-3B | 지도 키보드/선택 상태, 6개 하위 위치 |
| O04 | 처음 이야기 5문항 | `#/questions/start, 로컬 질문 인덱스` | `questions.js` / `question-fields.js` / `question-grid.js`·`question-grid.css` | `/questions/start?q=0…4` | StoryQuestionPage | 연동 | 시작·원칙·고객·인상·월 목표 입력 | D-ST-01·D-ON-02 | 재사용 | 건너뛰기/미입력 구분 | UI-3B | 목표는 사용자 입력 수량 |
| O05 | 이야기 추가 답·정리·생각 질문 | `#/questions/start 내부 동작` | `question-fields.js` / `events.js` / `question-grid.js`·`question-grid.css` | `/questions/start?q=…` | StoryQuestionPage | 혼합 | 보조 요청, 추가 입력, 결과·오류 | D-ST-01–03 | 재사용 | 결과 없으면 입력 유지 | UI-3B | 정리 결정적, 후속 질문 고정 문구 |
| O06 | 첫 방향 만들기·비교·선택·편집·확정 | `#/questions/start, 선택/확인 상태` | `questions.js` / `question-fields.js` / `question-grid.js`·`question-grid.css` | `/questions/start?view=choose 또는 review` | StoryQuestionPage / ChoiceStep | 연동 | 3안과 선택 확인, 근거·편집 | D-CH-02–05·D-AI-01·02 | 재사용 | 미생성/실패/취소 구분 | UI-3B | 재시도 키·저장 선행 확인 보존 |
| O07 | 브랜드 도입 안내 3장 | `#/questions/brand 도입 상태` | `questions.js` / `question-grid.js`·`question-grid.css` | `/questions/brand?intro=…` | QuestionPage.BrandIntro | 연동 | 카드/장 전환 | D-ON-02 | 재사용 | 첫 보기, 이미 본 계정 복원 | UI-3B | 별도 신규 가입 튜토리얼 없음 |
| O08 | 브랜드 7영역과 입·출력/선택 확인 | `#/questions/brand, 영역 인덱스·단계 상태` | `questions.js` / `question-grid.js`·`question-grid.css` / `question-one-screen.js` | `/questions/brand?item=…&view=…` | ChoiceItemsPage / ChoiceStep / ChoiceVisual | 연동 | 미션·에센스·스토리·타깃·포지셔닝·말투·시각 방향 | D-CH-02–05·D-ON-02·D-AI-01·02 | 재사용 | 영역별 미생성 또는 저장 필요 | UI-3B | 근거·선택 편집과 확정, 7개 하위 위치 |
| O09 | 상품 시작/상품 다시 열기 | `#/questions/products` | `questions.js`:98 / `question-grid.js`·`question-grid.css` | `/questions/products` | ProductQuestionPage.ProductStart | 연동 | 상품 목록·새 상품 CTA | D-ON-01·D-PD-02 | 재사용 | 첫 상품 등록 | UI-3B·5C | 연속 클릭·동일 키 재확인 |
| O10 | 상품 기본 이름·소재·가격 | `#/questions/products/:id` | `questions.js` / `question-grid.js`·`question-grid.css` | `/questions/products/:productId` | ProductQuestionPage.ProductBasic | 연동 | 기본 정보 필드·오류 | D-PD-04·D-ON-01 | 재사용 | 가격·이름·소재 검증 | UI-3B·5C | 숫자 단위·입력 유실 금지 |
| O11 | 상품 상세 규격·제작 방식·설명 | `#/questions/products/:id/details/:step` | `questions.js` / `question-grid.js`·`question-grid.css` | `/questions/products/:productId/details/:step` | ProductQuestionPage.ProductDetail | 연동 | 3문항·선택 입력 | D-PD-04·D-ON-02 | 재사용 | 선택 입력은 비워도 됨 | UI-3B·5C | 원본 화면 순서보다 기존 저장 계약 우선 |
| O12 | 사진 목록·컷 배정·업로드 | `#/questions/products/:id/photos` | `questions.js` / `question-grid.js`·`question-grid.css` | `/questions/products/:productId/photos` | ProductQuestionPage.ProductPhotos | 연동 | 컷 가이드, 파일 선택·목록 | D-IM-02·03·D-ON-01 | 재사용 | 사진 없어도 상품 완료 가능 | UI-3B·5C | 형식·크기·개수 및 실패/재시도 유지 |
| O13 | 사진 원본·교체·배경 분리 요청 | `#/questions/products/:id/photos/:photoId` | `questions.js` questionPhotoDetail / `question-grid.js`·`question-grid.css` | `/questions/products/:productId/photos/:photoId` | ProductPhotoPage / PhotoImage | 혼합 | 원본 크게, 교체·상태 안내 | D-IM-03·04·06 | 재사용 | 파일 오류·다시 불러오기 | UI-3B·5C | 배경 분리는 요청 기록, 가공본 위조 금지 |
| O14 | 사진 요청·합성안·비교·검수 | `#/questions/products/:id/photos/:photoId/:phase` | `questions.js` / `question-grid.js`·`question-grid.css` | 사진 상세의 /request·/review | ProductPhotoPage | 혼합 | 요청안 선택·미리보기·5항목 검수 | D-IM-03·05·07·08 | 재사용 | 원본 또는 비어 있는 후보, 검수 필요 | UI-3B·5C | 합성 요청안은 서버 미리보기, 검수 확정은 원본 |
| O15 | 디자인 5항목과 후보/확정 | `#/questions/design, 항목·단계 상태` | `questions.js` / `question-grid.js`·`question-grid.css` / `question-one-screen.js` | `/questions/design?item=…&view=…` | ChoiceItemsPage / ChoiceVisual | 연동 | 팔레트·서체·로고·판형·스타일 시트 | D-CH-02–05·D-ON-02·D-AI-01·02 | 재사용 | 확정된 기준만 결과 표시 | UI-3B | 사용자 브랜드 미리보기 테마 분리 |
| O16 | 단계 정리 및 확인 5개 | `#/questions/checkpoint/{about,start,brand,products,design}` | `checkpoints.js` / `question-grid.js`·`question-grid.css` | 동일 경로 | CheckpointPage | 연동 | 정리 목록·편집으로 복귀·확인 | D-CP-01·02·D-ON-01 | 재사용 | 준비 전 접근·최신화·실패 구분 | UI-3B | 이전 입력 변경 시 재확인, 결정적 정리 |
| O17 | 온보딩 AI 처리·성공·실패·취소 | 후보 생성 loader와 알림 | `events.js` / `question-grid.js`·`question-grid.css` / `onboarding-surface.css` | 문답 내부 Dialog | ChoiceJob / JobDialog | 연동 | 단색, 중앙 로고·상태, 보조 조작 | D-CH-02·D-AI-01·02 | 재사용 | 오류·한도·취소 결과 구분 | UI-1B·3B | 원본 타이머 로그를 서버 단계처럼 보이지 않게 |
| O18 | 온보딩 완료 | `#/questions/complete` | `questions.js`:105 / `question-grid.js`·`question-grid.css` | `/questions/complete` | CompletePage | 연동 | 브랜드·상품/사진·디자인 요약 | D-ON-01·D-RS-01(내보내기) | 재사용 | 실제 사진·확정 상태 표시 | UI-3B·4B | 완료 CTA는 UI-4B에서 /home |
| O19 | 디자인 견본·브랜드 문서 내보내기 | 완료 화면의 design-sample·brand-export | `questions.js` / `task-flows.js`·`task-flows.css` / `question-grid.js`·`question-grid.css` | 완료·문답 내부 Dialog | BrandSample / BrandExportDialog / ExportDialog | 연동 | 독립 미리보기 표면·옵션 | D-RS-01·브라우저 파일 | 재사용 | 확정본 없으면 다운로드 미제공 | UI-1B·3B·5C | 사용자 팔레트·서체와 내보내기 내용 보존 |

### MAIN, 제작과 자산

| 화면 ID | 화면 이름 | 원본 진입 경로 또는 hash | 원본 HTML·JS·CSS 근거 | 현재 React 라우트 | 현재 React 컴포넌트 | 기존 기능 구현 상태 | 목표 디자인 및 레이아웃 | 재사용할 API | 신규 구현 필요 여부 | 빈 상태 처리 | 담당 UI 작업 단계 | 주의사항 및 미확정 사항 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| M01 | 관리 셸·메뉴·알림 | MAIN 전역, notifications | `main-v25.js`·`main-v25.css` mxShell / nav JS·CSS / `workshop.js`·`workshop.css` | 관리 경로 공통 | AppLayout / Sidebar / MobileNavigation / Dialog | 혼합 | 상단 위치·조작, 비고정 오버레이, 모바일 하단 | 알림 API 없음 | 재사용 | 알림 없을 때 안내, 자동 저장 상시 문구 제외 | UI-4A | 셸은 구현됨, 알림 데이터 미연동 |
| M02 | 홈 대시보드 | `#/home` | `main-v25.js`·`main-v25.css` mxHome·mxFeatured·mxSummary / `bootstrap-main-v25.js` | `/home → /work 별칭` | 독립 화면 없음 | 신규 | 대표 사진/작업·준비·3개 요약 | D-ON-01·D-WK-01·D-IM-03, 제한적 EP-WR-13 | 신규 | 실제 0과 미연동·실패 구분 | UI-4B | 정보 출처는 아래 홈 계약 |
| M03 | 제작 메인 | `#/work` | `main-v25.js`·`main-v25.css` mxWork·mxFeatured | `/work` | WorkPage / WorkDraftList | 연동 | 빠른 제작 유형·대표 작업·최근 작업 | D-WK-01·D-ON-01·D-IM-03 | 재사용 | 첫 작업 CTA·로딩·조회 오류 | UI-5A | 웹 시안 유형·전체 목록 진입 유지 |
| M04 | 작업 전체 목록 | `#/work/library, mxWork 재사용` | `main-v25.js`·`main-v25.css` renderView / mxWork | `/work/library` | WorkLibraryPage / WorkDraftList | 연동 | 동일 카드 언어의 전체 목록 | D-WK-01 | 재사용 | 없음·조회 실패 구별 | UI-5A | 원본의 최근 4개로 축소 금지 |
| M05 | 새 작업과 유형 카드 | `#/work/new` | `task-flows.js`·`task-flows.css` focusNewView / `main-v25.js`·`main-v25.css` | `/work/new` | WorkNewPage | 연동 | 선택 카드·견본·하단 동선 | D-ON-01·D-WK-02·D-IM-03 | 재사용 | 상품 없이도 가능한 기존 조건 | UI-5A | 상세·SNS·웹·인쇄 유형, 유형 클릭으로 즉시 생성하는 원본 시연 제외 |
| M06 | 제작 0 상품 선택·건너뛰기/보완 | `#/work/projects/:id, step 0` | `task-flows.js`·`task-flows.css` focusProjectView / `main-v25.js`·`main-v25.css` | `/work/projects/:projectId` | WorkProjectPage / WorkFocusShell | 연동 | 8열 카드·상품 선택 상태 | D-WK-03·04·D-ON-01·D-IM-03 | 재사용 | 상품 없음·다른 곳 수정·사라진 상품 구분 | UI-5B | 저장·외부 링크 복귀 경로 유지 |
| M07 | 제작 1 작업명·브랜드 참고 | `동일 hash, step 1` | `task-flows.js`·`task-flows.css` / `main-v25.js`·`main-v25.css` | `/work/projects/:projectId` | WorkProjectPage | 연동 | 단일 필드·요약 | D-WK-03·04·D-ON-01 | 재사용 | 이름 오류 | UI-5B | 미저장 편집 복구 유지 |
| M08 | 제작 2 대상·상황 이야기 | `동일 hash, step 2` | `task-flows.js`·`task-flows.css` / `main-v25.js`·`main-v25.css` | `/work/projects/:projectId` | WorkProjectPage | 연동 | 입력·부가 정보 대화상자 | D-WK-03·04 | 재사용 | 현재 입력 및 선택 유지 | UI-5B | 재진입 시 서버값/이전 입력 분리 |
| M09 | 제작 3 소개 구성 | `동일 hash, step 3` | `task-flows.js`·`task-flows.css` / `main-v25.js`·`main-v25.css` | `/work/projects/:projectId` | WorkProjectPage | 혼합 | 구성 입력·선택 표현 | D-WK-03·04·EP-WR-12·13 | 재사용 | AI 구성 제안 준비 중 | UI-5B | 실제 구성 생성 없음, 상품 소개글 진입만 |
| M10 | 제작 4 상품 소개글 입력·저장 | `동일 hash, step 4` | `task-flows.js`·`task-flows.css` / `main-v25.js`·`main-v25.css` | `/work/projects/:projectId` | WorkDocumentEditor / WorkProjectPage | 연동 | 8열 본문·제목·출처 안내 | EP-WR-03·08, 진입 12·13 | 재사용 | 빈 편집/저장 실패·409·최신화 | UI-5B | DETAIL_PAGE만, 비어 있는 값은 샘플로 채우지 않음 |
| M11 | AI 초안 생성·추적·이력 결과 | step 4 버튼·처리 창 | `task-flows.js`·`task-flows.css` / `events.js` / `main-v25.js`·`main-v25.css` | 제작 4 내부 Dialog | DocumentGenerationDialog / GeneratedDraftDialog / JobDialog | 연동 | MAIN 처리 배경, 먼저 저장/저장 없이 선택 | EP-WR-05·03·07·09·D-AI-01·02 | 재사용 | 접수 거절·실패·취소·이력에만 남음 | UI-1B·5B | 같은 동작 재전송 키·늦은 응답 판정·자동 적용 조건 유지 |
| M12 | 전체/확정 버전 기록·상세 | v28 시연 버전·근거와 별도 W1 구현 | `task-flows.js`·`task-flows.css` / `main-v25.js`·`main-v25.css`, DESIGN W1 | 제작 4·7 내부 펼침 및 Dialog | RevisionHistory / GeneratedDraftDialog | 연동 | 버전 행·상세 읽기 전용 | EP-WR-06·07·09·03 | 재사용 | 미생성/목록 오류/추가 페이지 | UI-5B | AI_GENERATED만 고르기, REVIEW_APPLIED 표시 유지 |
| M13 | 제작 5 내용 확인·최종 확정 | `동일 hash, step 5` | `task-flows.js`·`task-flows.css` / `main-v25.js`·`main-v25.css` | `/work/projects/:projectId` | WorkConfirmSteps.ReviewStep | 연동 | 문서 표면·변경/사실 확인 고지 | EP-WR-03·08(필요시)·10·D-ON-01 | 재사용 | 충돌·유실·재확인 안내 | UI-5B | 고정한 문서 version·revision ID로 확정 |
| M14 | 향후 AI 검토·개선 제안 | step 5의 원본 점검은 시연 | `task-flows.js`·`task-flows.css` / `main-v25.js`·`main-v25.css`, DESIGN W2·API B14 | 제작 5 예정 슬롯 | 연동 화면 없음, ReviewStep와 공통 Dialog 후보 | 신규 | 저장 원문 검토 슬롯·이력/상세/보류/선택 반영 UI 자리 | EP-RV-01…05는 별도 W2 | 연기 | 필요시 준비 중 문구 또는 숨김 | UI-5B 위치만, 구현 W2-5B | W2-4 서버와 REVIEW_APPLIED 호환 보존 |
| M15 | 제작 6 활용 선택 | `동일 hash, step 6` | `task-flows.js`·`task-flows.css` / `main-v25.js`·`main-v25.css` | `/work/projects/:projectId` | WorkConfirmSteps.UseStep | 연동 | 파일·저장하고 마치기·채널 카드 | 새 쓰기 없음 | 재사용 | 확정본 없으면 안내·채널 비활성 | UI-5B | 발행·인쇄 일정 패널은 비연동 |
| M16 | 제작 7 완료·다시 열기 | `동일 hash, step 7` | `task-flows.js`·`task-flows.css` / `main-v25.js`·`main-v25.css` | `/work/projects/:projectId` | WorkConfirmSteps.DoneStep / RevisionHistory | 연동 | 확정본 문서·버전·시각·수정/내보내기 | EP-WR-13·03·06·07 | 재사용 | 확정본 없음/최신 응답 오류 표시 | UI-5B | 서버 step 상한 3, 문서의 CONFIRMED로 7 복구 |
| M17 | 상품 소개글 확정본 내보내기 | `#/flow/export/:resultId, 형식→옵션→다운로드` | `task-flows.js`·`task-flows.css` / `task-design.js`·`task-design.css` / `main-v25.js`·`main-v25.css` | 제작 6→7 또는 7 내부 Dialog | DescriptionExportDialog / ExportDialog | 연동 | 공통 옵션과 미리보기 | EP-WR-03·브라우저 파일 | 재사용 | 현재 작업 확정본 없으면 중단 | UI-5C | D-RS-01로 대체 금지, pin 확인본 유지 |
| M18 | 상품·사진 관리 목록 | `#/assets/products` | `main-v25.js`·`main-v25.css` mxProducts | `/assets/products` | AssetProductsPage | 연동 | 실제 사진+상품 요약 카드·등록 CTA | D-ON-01·D-IM-03 | 재사용 | 상품 없음/사진 없음/파일 오류 분리 | UI-5C | 첫 등록은 기존 문답 진입 |
| M19 | 관리 상품 상세 0~7 | `#/assets/products/:id` | `task-flows.js`·`task-flows.css` / `task-design.js`·`task-design.css` / `main-v25.js`·`main-v25.css` | `/assets/products/:productId` | StudioPreparationPage + 문답 ProductQuestionPage | 준비 | 이름·소재·가격·규격·제작법·설명·사진·저장 배열을 기존 편집기로 연결 | D-ON-01·D-PD-04(기존 문답) | 재사용 | 타인/없는 ID 및 준비 상태 | UI-5C | 기존 문답 기능에 연결, 별도 관리 쓰기 기능 범위 밖 |
| M20 | 관리 사진 상세 4단계 | `#/assets/products/:id/photos/:photoId` | `task-flows.js`·`task-flows.css` / `task-design.js`·`task-design.css` / `main-v25.js`·`main-v25.css` | `/assets/products/:productId/photos/:photoId` | StudioPreparationPage + 문답 ProductPhotoPage | 준비 | 업로드·가공 요청·비교/검수·확정의 기존 진입 재사용 | D-IM-02…08(기존 문답) | 재사용 | 파일 없음·처리 실패·가공 비연동 | UI-5C | 관리 모의 결과 없음 |
| M21 | 결과물 목록·상세/확정 저장본 | `#/assets/results·#/work/exports` | `main-v25.js`·`main-v25.css` mxResults / `task-design.js`·`task-design.css` | `/assets/results·/work/exports` | ResultsPage / Dialog | 연동 | 유형/버전 카드, 결과 표면 | D-RS-01 | 재사용 | 결과 없음·오류·로딩 분리 | UI-5C | 일반 목록에 W1 상품 소개글 합치기는 별도 |
| M22 | 브랜드·디자인 등 일반 내보내기/이력 | `#/flow/export/:resultId, export-history` | `task-flows.js`·`task-flows.css` / `task-design.js`·`task-design.css` / `main-v25.js`·`main-v25.css` | 결과물 또는 공방 내부 Dialog | ExportDialog / BrandExportDialog | 혼합 | 형식·판형·미리보기·다운로드 | D-RS-01·브라우저 파일 | 재사용 | 없으면 파일 생성 비활성 | UI-5C | 이력의 실제 영속 API 없음, 샘플 기록 없이 기존 다운로드 기능 |

### 나머지 관리와 운영

| 화면 ID | 화면 이름 | 원본 진입 경로 또는 hash | 원본 HTML·JS·CSS 근거 | 현재 React 라우트 | 현재 React 컴포넌트 | 기존 기능 구현 상태 | 목표 디자인 및 레이아웃 | 재사용할 API | 신규 구현 필요 여부 | 빈 상태 처리 | 담당 UI 작업 단계 | 주의사항 및 미확정 사항 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| G01 | 발행 보드·다음 소식 | `#/work/publishing` | `main-v25.js`·`main-v25.css` mxPublishing / `studio.js`·`studio.css` | `/work/publishing` | PublishingPage | 준비 | 달력+다음 소식 카드 | 없음 | 재사용 | 소식·일정 없음, 게시 미연동 | UI-6A | 발행 성공·기본 채널 수치 없음 |
| G02 | 별도 달력·일정 추가 및 상세 | `#/work/calendar, event-new·날짜 선택` | `main-v25.js`·`main-v25.css` mxPublishing / `studio.js`·`studio.css` / actions.js | `/work/calendar` | PublishingPage / PublishCalendar | 준비 | 월 이동·날짜와 빈 일정 | 없음 | 재사용 | 일정 추가·저장 준비 중 | UI-6A | Seoul 날짜·키보드 유지, 현재 빈 캘린더 |
| G03 | 소식/단골 문자 목록 | `#/work/messages` | `main-v25.js`·`main-v25.css` mxPublishing(공용) / `views.js` | `/work/messages` | PublishingPage(sms) | 준비 | 발행과 구별되는 문자 빈 상태 | 없음 | 재사용 | 문자·수신 자료·예약 없음 | UI-6A | React 전용 단골 문자 정보면 보존 |
| G04 | 게시·문자 상세 6단계 | `#/work/messages/:id, 매체별` | `task-flows.js`·`task-flows.css` focusMessageView / `main-v25.js`·`main-v25.css` | `/work/messages/:messageId` | StudioPreparationPage | 준비 | 제목·대상/주제·본문·검토/비용·예정 시각·완료의 참조 레이아웃 | 없음 | 재사용 | 검토할 소식 없음 | UI-6A | 예약/실행·수신 동의/충전은 시연 |
| G05 | 승인함/소식 검토 목록 | `#/work/approvals` | `main-v25.js`·`main-v25.css` mxApprovals | `/work/approvals` | ApprovalsPage | 준비 | 대기 카드의 빈 상태·복귀 | 없음 | 재사용 | 검토할 소식 없음 | UI-6A | 제품 소개글 확정과 별개 |
| G06 | 판매 총괄·채널 탭·출고/주문 | `#/growth/sales, 채널 탭/레거시` | `main-v25.js`·`main-v25.css` mxSales / `studio.js`·`studio.css` / `views.js` | `/growth/sales?tab=…` | SalesPage | 준비 | 추이·지표·출고 영역, 채널 탭 유지 | 없음 | 재사용 | 판매 기록·주문 없음, 미연결 안내 | UI-6A | 차트·매출·출고 수치 가공 금지 |
| G07 | 고객 반응·고객 문의/답변 | `#/growth/sales?tab=customer, customer-inquiry` | `main-v25.js`·`main-v25.css` mxCustomers / actions.js | `/growth/sales?tab=customer` | SalesPage.CustomerView | 준비 | 반응·미답변 카드, 실제 항목 있을 때 상세 자리 | 없음 | 재사용 | 반응 없음·문의 없음 | UI-6A | 운영팀 문의와 분리, 답변 작성·전송 미연동 |
| G08 | 판매/고객 반응 리포트 4단계 | `#/growth/report, sales-report·customer-report` | `task-flows.js`·`task-flows.css` focusReportView / `task-design.js`·`task-design.css` / `main-v25.js`·`main-v25.css` | 없음 | 없음 | 신규 | 기간·채널, 지표, 해석, 활용/내보내기의 공용 화면 자리 | 없음 | 신규 | 필터와 미연결 상태, 실제 리포트/AI 생성 버튼 비활성 | UI-6A | 같은 흐름 2종, 임의 차트/분석 문구 금지 |
| G09 | 판매 채널·연결 설명/상태 | `#/settings/channels, channel-open` | `main-v25.js`·`main-v25.css` mxChannels / actions.js | `/settings/channels` | SalesPage.ChannelsPage | 준비 | 채널 상태 카드·연결 안내 | 없음 | 재사용 | 미연동·기록 없음 | UI-6A | 외부 키 입력·수집·OAuth·연결 성공 모의 금지 |
| G10 | 기회·공고 목록/보관 | `#/growth/opportunities, ?saved=1` | `main-v25.js`·`main-v25.css` mxOpportunities / `studio.js`·`studio.css` | `/growth/opportunities` | OpportunitiesPage | 준비 | 공고 카드·빈 목록 | 없음 | 재사용 | 공고 없음, 필터는 의미 있을 때 | UI-6A | 원본 샘플 지원사업·마감일 제외 |
| G11 | 공고 상세·준비 3단계 | `#/growth/opportunities/:id` | `task-flows.js`·`task-flows.css` focusOpportunityView / `main-v25.js`·`main-v25.css` | `/growth/opportunities/:opportunityId` | StudioPreparationPage | 준비 | 공고·자격/마감·준비 자료의 프레임 | 없음 | 재사용 | 열 수 있는 공고 없음 | UI-6A | 실제 지원/일정 추가 없음 |
| G12 | 제출 자료 유형 및 목록 | `#/growth/documents` | `main-v25.js`·`main-v25.css` mxDocuments | `/growth/documents` | OpportunitiesPage.DocumentsPage | 준비 | 사업계획서·IR·협업 제안서 카드 | 없음 | 재사용 | 저장 문서 없음, 작성 준비 중 | UI-6A | 기존 제작 작업과 DTO 공유 가정 금지 |
| G13 | 새 제출 자료 유형 선택 | `#/growth/documents/new` | `task-flows.js`·`task-flows.css` focusNewView(true) / `main-v25.js`·`main-v25.css` | 등록 없음, 동적 :documentId 패턴만 매칭 | 전용 컴포넌트 없음 | 신규 | 집중 유형 선택의 준비 상태 | 없음 | 신규 | 만들기 비활성, 목록 복귀 | UI-6A | 정적 경로가 상세의 ID로 오인되지 않게 |
| G14 | 제출 자료 작성 상세 0~7 | `#/growth/documents/:id` | `task-flows.js`·`task-flows.css` focusProjectView(true) / `main-v25.js`·`main-v25.css` | `/growth/documents/:documentId` | StudioPreparationPage | 준비 | 문서 유형에 맞춘 단계 레이아웃 기준 | 없음 | 재사용 | 열 수 있는 서류 없음 | UI-6A | 실적·AI·버전·확정 데이터 만들지 않음 |
| G15 | 공방 보드/브랜드 기준 읽기 | `#/workshop·#/brand·#/account·#/brand/document` | `main-v25.js` mxWorkshop / `workshop.js` wsHome / 각 CSS | `/workshop` 및 별칭 | WorkshopPage / BrandDocumentRoute | 혼합 | 대표 작품과 브랜드 기준 두 열, 스타일·포스터·발행 일정·문장 보드 | D-ON-01·D-RS-01·D-IM-03 | 적용 | 기준 미확정, 사진 미등록·조회 실패 | UI-6B | 계정의 사진과 확정 데이터로 견본 표시 |
| G16 | 브랜드 기준 관리 편집/7영역 | `#/brand/document?edit=1` | `workshop.js` / `task-design.js` / `main-v25.js` | `/brand/document?edit=1` | BrandDocumentPage / 기존 문답 | 연동 | 영역별 확정 상태·문장, 수정·문서 내보내기 | D-ON-01·D-RS-01·D-CH-02…05(문답) | 적용 | 미확정 상태 안내 | UI-6B | 기존 정리 확인 재사용 |
| G17 | 디자인 기준 관리/5항목 및 견본 | `#/brand/design, sample 패널` | `task-design.js` / `main-v25.js` / `workshop.js` / 각 CSS | `/brand/design` | WorkshopDesignPage / DesignSpecimen / 기존 문답 | 연동 | 확정 색·서체·심벌·판형·스타일의 견본 | D-ON-01·D-IM-03·D-CH(문답) | 적용 | 미확정 상태 안내 | UI-6B | 색과 서체는 견본에 적용 |
| G18 | 설정·도움 대화상자 | `#/account/settings·#/account/help` | `workshop.js` wsSettings·workshop-help / `account.js` accountHelpView | `/workshop?panel=settings`·`?panel=help` 및 별칭 | WorkshopPage / Dialog / LogoutButton | 혼합 | 설정 링크·로그아웃·저장 및 내보내기 안내 | D-ON-01·A-logout | 적용 | 전체 자료 백업 준비 중 | UI-6B | Escape·닫기·초점 복귀 |
| G19 | 공방 프로필 | `#/account/settings/profile`·옛 brand panel=profile | `main-v25.js` mxProfile / `account.js` | `/account/settings/profile` 및 별칭 | WorkshopProfilePage / AboutQuestionPage / StoryQuestionPage | 연동 | 프로필과 월 목표 6개 행, 기존 문답 수정 | D-ON-01·D-PF-02·D-ST-01(문답) | 적용 | 미입력 표시 | UI-6B | 월 목표는 MONTHLY_GOAL 이야기 답변 |
| G20 | 요금 및 문자 잔액·충전 | `#/settings/billing` | `main-v25.js`·`main-v25.css` mxBilling | `/settings/billing` | BillingPage | 준비 | 이용 상태·요금제 3개·충전 선택·처리 이력 | 없음 | 적용 | 이용 데이터 미연동 및 행동 비활성 | UI-6B | 실결제와 지원 자격 조회 미연동 |
| G21 | 운영팀 문의 목록·작성 | `#/help/inquiries` | `main-v25.js`·`main-v25.css` mxSupport | `/help/inquiries` | SupportPage | 준비 | 유형·제목·본문, 목록·상태·답변 영역 | 없음 | 적용 | 등록과 조회 미연동 | UI-6B | 판매 고객 문의와 별개 |
| G22 | 운영팀 문의 상세 | `#/help/inquiries/:id` | `main-v25.js`·`main-v25.css` mxSupport | `/help/inquiries/:inquiryId` | SupportDetailPage | 준비 | 조회 불가 안내와 목록 복귀 | 없음 | 적용 | 조회 불가 | UI-6B | 답변 조회 미연동 |
| G23 | 브랜드 확정 문서 이력 | `#/brand/changes` | `main-v25.js`·`main-v25.css` mxChanges | `/brand/changes` | BrandChangesPage | 혼합 | 현재 기준과 실제 버전·확정 시각·본문 상세 | D-ON-01·D-RS-01 | 적용 | 결과 없음·조회 실패 | UI-6B | 변경 사유·전후 비교·수정 제안 준비 중 |
| G24 | 계정 전환·공방 백업/시연 자료 | `#/account/switch, workshop-switch·state-backup` | `workshop.js`·`workshop.css` / `account.js` / `events.js` / `main-v25.js`·`main-v25.css` mxShell | 없음 | 없음 | 제외 | 원본 버튼 자리에는 실제 도움·로그아웃 동선 사용 | A-logout(기존) | 제외 | 업무 자료/계정 백업 표시 없음 | UI-4A·6B | 브라우저 네임스페이스 전환·가짜 백업 제외 |
| G25 | 이전 펀딩 호환 화면 | 원본 최종 라우트 없음 | React navigation.preparationPages | `/funding` | StudioPreparationPage | 준비 | 준비 안내·기회로 복귀 | 없음 | 재사용 | 미연동 | UI-6A | 신규 펀딩 기능 없음 |
| G26 | 주문 상세·채널 연결 확인·결제 확인 패널 | 판매/채널/요금 액션 | `main-v25.js`·`main-v25.css` / `views.js` / `account.js` / actions.js | 판매·채널·요금 내 전용 패널 없음 | 없음 | 제외 | 상위 화면에서 빈 상태·미연동 안내 | 없음 | 제외 | 실제 데이터 없이 세부 패널 진입을 제공하지 않음 | UI-6A·6B | 판매/결제·채널 구현 없이 시연 패널만 추가하지 않음 |

## 하위 화면과 원본 전용 상호작용

- 제작 시연의 상세 패널에는 근거·추가 입력, 템플릿/판형 편집·미리보기, 사실 점검·제안 적용/보류, 판매 채널 미리보기·발행 확인, 인쇄 일정이 있다. `task-flows.js`·`task-design.js`·`actions.js`의 `project-layout`, `project-review`, `project-publish`, `print-schedule`로 식별한다. 공통 대화상자·미리보기 구성은 M08–M17에 대응한다. 시연 일정 등록이나 발행을 활성화하지 않고, 실제 검토 기능의 연결은 M14를 따른다.
- 발행 상세에는 일정 만들기/편집과 항목 이동, 수신 고객 가져오기/선택, 수신 동의·잔액 안내, 승인·예약·발송 결과가 있다. `actions.js`의 `event-open`, `contacts-import`, `approve-bulk`, `message-send`를 참조한다. G02–G05는 실제 일정 탐색과 빈 목록을 적용하며 연락처나 예약 결과를 생성하지 않는다.
- 판매·문의·기회·요금의 시연에는 주문 상세, 고객 의견 가져오기/분류, 답변 초안·전송, 공고 추천 이유·보관·일정·참가 준비, 지원 대상·문자 충전·결제, 문의 작성·후속 답변이 있다. 관련 `actions.js`의 `order-open`, `reviews-classify`, `inquiry-draft`, `op-reason`, `support-eligibility`와 `account.js`를 확인했다. G06–G14·G20–G22·G26은 근거가 있는 화면과 빈 상태 중심으로 적용한다.
- 공방의 도움말/FAQ, 자료 백업, 다른 공방 선택·추가, 브랜드의 변경 영향·이전 버전 상세, 디자인 견본은 G15–G24와 O19에 해당한다. 원본의 계정 전환·백업과 적용/복원 액션은 로컬 시연이며, 제품에는 확인된 자료·설정·도움·기존 로그아웃을 제공한다.

## 홈과 관리 화면의 데이터 출처

| 영역 | 현재 읽을 수 있는 자료 | UI 계약 |
| --- | --- | --- |
| 인사, 공방 정보 | `useOnboarding()` → D-ON-01, `studioModel.workshopProfile` | 작가명/공방명은 실제 저장값만 쓴다. 이름이 비면 ‘작가님’, ‘나의 공방’ 같은 일반 문구를 쓴다. |
| 이어가기 및 작업 요약 | `useWorkQuery()` → D-WK-01 전체 페이지, `workProjectPath(id)` | `ManagementGuard` 아래 기존 WorkDraftProvider를 사용한다. 최근 수정 기준으로 선택한다면 DTO의 `updatedAt`으로 명시적으로 비교한다. 서버 목록 순서는 생성 시각·ID 역순이다. 전 항목이 `DRAFT`이므로 총량은 ‘저장한 작업’으로 표시한다. 전체 미완료 개수를 이 데이터에서 추정하지 않는다. |
| 상세페이지 확정 여부 | 대표 작업이 `DETAIL_PAGE`이고 준비 단계 3이면 필요시 EP-WR-13 | 정확한 문서 상태가 필요할 때 대표 작업에 한해 읽는다. 확정이 확인되면 ‘확정본 보기’가 가능하다. 미조회·오류는 미확정 증거가 아니다. 홈이 EP-WR-12로 문서를 준비하거나 작업별 전체 조회를 팬아웃하지 않는다. |
| 대표 사진 | D-ON-01의 소유 상품·이미지 메타데이터, 기존 `PhotoImage`/`serverPhoto` → D-IM-03 | 작업과 연결된 사용 가능 상품의 실제 대표 사진 우선, 그다음 사진 있는 소유 상품. 사진이 없으면 중립 표면과 실제 작성 CTA, 파일 읽기 실패는 별도 재시도. DOM에 세션 없는 이미지 API URL을 직접 삽입하지 않는다. |
| 준비 상태 | D-ON-01의 단계 판정·확정 후보·`resultHeads`, `brandStatus`·`confirmedPalette` 및 상품/사진 값 | 브랜드·상품·사진·소개 자료를 확인된 신호로 표시한다. 사진 미등록과 온보딩 미완료를 동일하게 취급하지 않는다. 발행 준비 상태는 미연동으로 표시한다. |
| 확정 자료 | 일반 결과물 D-RS-01, 상품 소개글 EP-WR-03의 `confirmedRevision` | 결과물 목록과 개별 작업 확정본의 데이터 원천을 유지한다. 홈 카드에서 기존 화면으로 연결한다. |
| 발행·주문·판매·고객 반응·공고 | 현재 연결 없음 | 발행 전 확인·이번 달 판매는 상태 문구, 일정·공고·주문·고객 반응은 빈 목록. 사실인 0건과 데이터 미연동을 구별한다. 채널 미연결 상태에서 임의 0매출·예시 고객 반응·가짜 공방 및 사진을 채우지 않는다. |

로딩·조회 오류·권한이 없는 자료·빈 데이터를 다른 상태로 표시한다. 관리 화면의 기존 달력 탐색, 탭, 도움말, 복귀, 상품·사진 연결 및 내보내기는 계속 제공한다. 준비 중 버튼은 상태와 이유를 읽을 수 있게 표시하며 새로운 저장·발송·결제 상태를 만들지 않는다.

## 에셋과 재배포

- 양쪽 ZIP의 `assets/fonts/b4b0ce52ccc5c6a2.ttf`는 React `frontend/src/assets/fonts/suite-variable.ttf`와 바이트가 같다(SHA-256 `b4b0ce52ccc5c6a26feeac3f359f9bff20d3c5e8900396271d358270baf62a45`). TTF name table은 SUITE Variable 2.040, Sun 2023 및 OFL 1.1을 명시한다. `base.css`와 React `fonts.css`의 `@font-face`는 normal, 300–900, swap이다. UI-1A에서 로컬 파일을 재사용하고 배포물에 저작권·라이선스 전문 동봉을 확인한다. 변경한 폰트를 배포할 때 SUITE 예약명 조건을 확인한다. [공식 SUITE 라이선스](https://github.com/sun-typeface/SUITE/blob/main/LICENSE)
- ZIP의 두 JPG/PNG(`a864b0f2c135b636.jpg`, `1a3bcc80a65de0dc.png`)는 영역 간 동일하다. 로컬 견본·fallback이며 각 파일의 촬영자 및 재배포 근거는 확인되지 않았다. `question-fields.js`의 Pexels URL fallback 및 `assets.js`의 포함 이미지는 개별 파일의 권리·출처 매핑을 확인하기 전 제품에 재사용하지 않는다. 홈에는 소유한 업로드 사진이나 사진 없는 UI를 사용한다.
- DEPTH 서비스 로고·심벌은 기존 React `depth-logo.svg`·`depth-symbol.svg`와 `BrandLogo`를 재사용한다. ZIP 인라인 심벌·아이콘과 사진에는 별도 라이선스 파일이 없었다. 일반 아이콘은 기존 `Icon`·`StudioIcons`·`WorkIcons`의 현재 에셋을 우선 쓴다. 사용자 공방의 로고·사진·팔레트·서체 데이터는 서비스 로고와 독립적으로 표시한다. 원본의 JSZip과 생성 스크립트는 React 에셋에 추가하지 않는다.
