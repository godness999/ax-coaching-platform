# DEPTH v28 프런트엔드 구현 계약

2026-12-05 UI-0에서 확정한 목표다. 현재 기준은 `origin/develop` 및 `feat/frontend-depth-v28`의 `54cb39e73effac405dbac96d9b487bace99d62dc`다. 목표 발표일은 2026-12-10이다. 화면·데이터·원본 경로는 [화면 대응표](SCREEN_MAP.md), 기존 제품 계약은 [기존 화면 문서](../../../frontend/DESIGN.md)와 [API 명세](../../../backend/API.md)를 따른다.

## 승인된 변경과 적용 시점

| 승인 사항 | 계약 | 적용 |
| --- | --- | --- |
| 인증 | `#1C2A31` 단색, 가로·세로 중앙, DEPTH 로고·SUITE·기존 ID/비밀번호/확인 필드. 필드 검증·보기·오류·중복 제출 방지 유지. | UI-2 |
| 기본 진입 | 별도 홈 대시보드 `/home`, 제작 `/work` 유지. 완료·재개·보호 경로 정책은 아래 표를 따른다. | UI-4B에서 라우트와 기본값을 같은 변경으로 적용 |
| 영역별 테마 | 인증·온보딩·온보딩 처리 창은 단색. 홈·관리·제작 집중 화면·MAIN 처리 창은 MAIN 그라데이션. 사진·문서·브랜드 결과·기능 상태는 해당 표면을 사용한다. | UI-1A/1B 기반, 소유 화면 단계에서 적용 |
| 메뉴 | 기본 숨김과 마우스 즉시 이탈, 본문 고정, 키보드 접근·포커스 복귀, 모바일 하단. | UI-4A |
| 미구현 화면 | 신규 화면의 배치·빈 상태와 이미 존재하는 준비 UI를 적용. 실제 자료를 표시할 수 있는 화면은 기존 기능 유지. 판매·발행·공고·주문·고객 반응 빈 상태, 채널·결제·발송 미연동 표시. | UI-4B·5C·6A·6B |

Spring Boot·MySQL·Flyway V1~V12와 API/ERD 계약을 사용한다. React·Vite·CSS Modules 구조에서 기존 컴포넌트와 상태 계층을 쓴다. 라이브러리 도입, 원본 Vanilla JS 또는 전역 선택자/iframe 이식, 발표 범위 밖 backend 및 새 외부 연동은 이 작업 범위에 포함되지 않는다.

## 디자인 시스템 구현 계약

### 테마 경계와 우선순위

1. 승인된 영역 구분 및 접근성·실제 기능 → 단일 HTML의 최종 표시 → 편집 소스의 최종 표시 → CSS/JS 우선순위 → 최신 README·시각 검토 → 이전 자료 순서로 판정한다. [원본 로드 순서](SCREEN_MAP.md#원본의-실행-구조)
2. UI-1A는 `tokens.css`에 공통 의미 역할과 세 테마의 값을 정의한다. 예시 역할은 `--surface-app`, `--surface-default`, `--surface-inset`, `--text-primary`, `--text-secondary`, `--border-control`, `--action-primary`, `--action-primary-text`, `--focus-outline`이다. 테마 CSS의 로컬 루트에서 기존 의미 토큰을 덮어써 공통 컴포넌트가 상속받게 한다. 인증/온보딩은 캔버스 값을 공유하며 전용 입력·시작 레이아웃을 쓸 수 있다. MAIN에서는 관리·집중·처리 표면을 같은 팔레트로 연결한다.
3. 실제 적용 루트는 UI-2 `AuthSurface`, UI-3A `QuestionLayout`의 문답·소개와 `ServerEntry` 대기 화면, UI-4A `AppLayout`, UI-5A/5B `WorkFocusShell`과 새 작업 화면이다. 화면 밖에 그려지는 대화상자가 추가되면 호출 영역과 동일한 테마 값을 명시해 전달한다. `Dialog.showModal()`을 쓰는 기존 DOM 배치는 상속에 그대로 이용할 수 있다. 문서/사진/견본의 국소 표면은 자체 변수·모듈에서 지정한다.
4. `index.css`에는 reset, 글꼴 초기화, 공통 접근성 유틸리티만 둔다. 기존 `color-scheme: light`의 전역 전환을 피하고 새 영역에서만 네이티브 위젯 스타일을 검증한다. 브라우저 배경 비침은 해당 화면 루트, 대기 및 에러 화면에서 해결한다. 주제 적용용 전역 `button`, `a:visited`, `dialog`, `input` 덮어쓰기는 금지한다.

### 역할별 기본값과 시각 근거

원본 CSS 수치와 UI-0 Chromium 대표 측정값을 기록했다. 제품 접근성을 위해 정한 값은 ‘제품’으로 표시한다. 같은 역할이라도 온보딩, 일반 관리, 집중 작업, 문서/사진 미리보기의 차이를 유지한다.

| 역할 | 최종 적용 계약 | 원본 규칙 또는 측정 |
| --- | --- | --- |
| 색상과 배경 | 인증·온보딩 캔버스 `#1C2A31`. MAIN 캔버스 `linear-gradient(160deg,#1c2a31 0%,#23363e 55%,#30474f 100%)`. MAIN 본문/보조 `#F7FBFC/#B9C5CA`, 집중 작업 글자 `#FF`. | `onboarding-surface.css`가 html/body/app/문답/loader/backdrop의 배경 이미지를 해제. MAIN `.mx-shell`, `.mx-task`, 열린 loader의 실제 그라데이션 일치. MAIN 원본 body의 `#132430`은 바깥 fallback이다. |
| 텍스트 | SUITE Variable normal 300–900 swap. MAIN 본문 16/25.6·400, 설명 15/24.75·400, 관리 제목 `clamp(28px,2.1vw,40px)`/1.3·600, 모바일 26/35.1. 집중 제목 26–32/1.35·700 및 설명 15/24. 문답 제목 32/40·700, 모바일 24/30. 본문 보조 12–15px로 역할 유지. | `.mx-shell`의 자간 −.015em, 관리 제목 −.045em. 1920에서 40/52와 집중 32/43.2, 1280에서 집중 26/35.1. 읽는 문서의 긴 본문은 기존 `--leading-document` 계열 유지. [폰트 근거](SCREEN_MAP.md#에셋과-재배포) |
| 관리 프레임 | 최대 1520px, 데스크톱 가로 여백 `clamp(32px,5vw,96px)` 기준의 중앙 배치. 외곽 간격 24px, 모바일 16px. 높이가 작은 화면·긴 입력·배율 확대에서 세로 스크롤 허용. | MAIN 최종 `.mx-frame`: 1920에서 x=200·폭 1520, 1280에서 x=64·폭 1152. 상단바 56px/푸터 24px(1920). 원본 CSS 고정 높이는 레이아웃 참조 값. |
| 12열·집중 작업 | 1920px 최대 캔버스에서 제목·설명·본문 `3 / span 8`, 이전/다음 `5 / span 4`의 양끝. 중간 768–1100px 이전/다음 `4 / span 6`, 모바일 <768px 전체 폭. CSS grid·`minmax(0,1fr)`, 키보드 조작에 필요한 크기와 내용에 따른 높이 사용. | `main-v25.css` 최종 `.mx-task-canvas`: 1920 열 108.33px, 열 간격 20, 가로 패딩 200, 8열 1006.67, 내비 493.33×40. 1280 8열 671.11, 내비 328.89×40. 모바일 390에서 16px 인셋·358px 폭. `transform:none`. |
| 문답 그리드와 이전/다음 | 문답 전용 그리드, 다섯 단계 숫자 진행, 문항에 맞는 중심 슬롯. 첫 문답에서 폭 6열 폼/제목, 내비 4열. 선택·사진·정리에서 해당 슬롯 사용. 모바일 전체 사용 폭과 충분한 터치 표면. | `question-grid-tokens.css`·`question-grid.css`·`question-grid.js`의 1920 설계 캔버스. 첫 문항 1920 제목/필드 750px, 1280 원본 스케일 적용폭 500px, 390에서 358px. 제품은 1280에서도 실제 읽기 크기와 기존 단계 이동·고정 동작을 보존한다. |
| 주요/보조 버튼 | MAIN 기본 `#FFF/#173541`, 보조 투명·밝은 글자·테두리, quiet 투명. `:any-link`, 방문·호버·포커스·활성 상태와 자식 텍스트·화살표까지 색상 일관. 인증·온보딩 CTA에도 흰색 계열과 읽을 수 있는 짙은 레이블. | `main-v25.css` 최종 `a.mx-action.is-primary`, 자식 fill/stroke 규칙. 실제 링크 클릭→뒤로→포커스 후 레이블·채움·stroke 모두 rgb(23,53,65). 온보딩 시작 CTA `#142A34`, 44px·14/24·6px 모서리. |
| 입력 컨트롤 | 투명 컨트롤, 1px 테두리·6px 모서리. 래퍼는 배경/테두리/그림자 제거, 집중 라벨 간격 12px·설정 8px. 검증·비활성·읽기 전용·자동완성·포커스를 각 로컬 변형에서 제공. 포커스 표시를 유지하고 밝게 전환하는 표면이면 전경·placeholder·caret을 함께 전환한다. | 집중 본문 기본 흰색 전경/흰색 .42 테두리, 16/26. 설정 기본은 투명·흰색·.48 테두리, 44px(390 원본 38). 실제 클릭과 전환 경과 뒤 MAIN 프로필은 흰색·`#173541`·3px 밝은 링, Tab에서도 같았다. 온보딩 첫 입력은 기본 .42 테두리에서 포커스 시 흰색·`#142A34`·2px 흰색 .3 아웃라인으로 바뀐다. 원본의 `main-v25.css` 및 `question-grid.css` 포커스 규칙과 세 크기 실측이 일치했다. 제품 폼 상호작용은 44px 이상을 기본으로 한다. |
| 카드·선택 | 일반 카드 8px, 집중 선택 카드 10px, 구획 간격 12/16/24/40px. 선택 카드는 아이콘/견본→제목→설명→체크, 선택 상태는 테두리·체크·`aria-pressed`. 768–1100px의 집중 3안은 세로로, 모바일 길이에 맞춰 재배치 및 스크롤. | MAIN 집중 선택 카드의 기본·호버·선택 테두리는 흰색 .28·.75·.85다. `main-v25.css` 뒤쪽 선언과 단일 HTML 실측의 배경은 각각 `rgb(27 44 53 / .65)`, `rgb(48 67 77 / .85)`, `rgb(53 76 88 / .9)`다. 1920 카드 제목 18/26·600, 설명 13/21. 홈 요약은 흰색 .035/테두리 .16, 사진 카드 대체 표면은 `#1C3941`이며 실제 사진 위 오버레이를 유지한다. |
| 대화상자 | MAIN 기본 패널 `#263B45`, 흰색 .35 테두리·8px·오버레이, 대표 폭 최대 720px. 모바일 상세 입력 창은 안쪽 여백·내용 높이, 설정처럼 섹션이 많은 패널은 전체 높이 사용 가능. 긴 내용은 내부 스크롤. 제목·닫기·Escape·초점 회복, 중복 모달 없이 상세 입력 작업을 AI 처리 창으로 이어간다. | 초기 `#193F4D`가 뒤쪽 `.dialog:not(.wf-loader)` 규칙으로 바뀜. 1920 설정은 720×723px, 390 설정은 390×844px였다. 상세 창 전환은 `main-v25.js`의 패널 처리 및 최종 시각 검토 참조. 문답의 색/미리보기 표면은 해당 국소 변수 적용. |
| 상태·포커스 | 오류·경고·성공·대기·미연동 역할과 아이콘/문구. 오류 컨트롤의 `aria-invalid`, 자세한 내용 `aria-describedby`, 상태는 기존 `role=status/alert`. 제품 예시 오류 전경 `#FFB4BD`/테두리 `#FF9EA7`, 성공 `#C2E8D3`, 주의 `#FFE0A3`, 대기 `#B9C5CA`; 해당 반투명 배경에 대비 확인. `:focus-visible` 2px 링, 3–5px 간격, 밝은 표면에는 짙은 링. | 원본 `tech-renewal.css`의 오류색과 MAIN 밝은 링. `.mx-action` 2px `#B9CBD4`/4px. 컨트롤·선택의 시각 대비는 포커스·오류·비활성·방문 후 포함. 토스트 예 `#2B424E/#F4F8FA`와 흰색 .25 테두리. |
| AI 처리 | 온보딩 단색 및 같은 backdrop, MAIN 그라데이션. 화면 중앙 로고·상태 묶음 최대 720px, 로고 `clamp(84px,16vh,140px)`, 제목 24/32·600, 설명 14/22. 취소/실패/재시도/닫기 상태와 스크린리더 라이브 영역, 모바일·낮은 높이 스크롤 보장. | 1920/1280/390에서 로고 약 140/115/135px. MAIN/온보딩 loader 배경 실측 일치. 시연의 진행 텍스트 애니메이션은 제품의 서버 단계로 해석하지 않는다. |
| 전환 | 시작은 중앙의 로고→제목→설명→시작 묶음. 제품에서 motion 감소 시 즉시 마지막 시작 CTA, 그 외 프레임 크기가 바뀌어도 화면 중심 유지. 메뉴 열림 모션과 입력의 짧은 전환은 국소화하고 닫힌 메뉴의 포인터·키보드 차단은 즉시 적용. | `welcome-center.css`의 전체 12행·`grid-row:1/-1`와 QG 정렬. 제목 40/52·700, 설명 28/40, 마지막 문구 24/36, 원본 프레임 지연 0·2·4·6초. 세 크기에서 마지막 문구·버튼 묶음의 중심 오차는 0.01 CSS px 이하였다. 메뉴 transform 220ms·opacity 160ms, 입력 140–180ms. |

긴 제목·가격·상품명·원문/오류는 필요한 줄바꿈과 스크롤로 읽을 수 있게 한다. 문서의 문단·연속 공백, 가격·규격·제작 기간, 카드 선택 체크, 고정 이동 컨트롤, 모바일 safe area를 덮거나 잘라내지 않는다. 달력 일정 표면과 사진 비교를 지나치게 축소하지 않는다. 진동·플래시 없이 motion 감소 설정을 지킨다.

### 기존 토큰과 공통 컴포넌트

- `var(--…)`를 사용하는 프런트 CSS는 33개 파일이다. 기존 베이지/갈색은 `tokens.css`의 `--brown-*`, `--brand-*`와 `--surface-*`, `--text-*`, `--border-*`, `--action-*`, `--feedback-*`에 연결된다. `index.css`, `AuthPage.module.css`, `QuestionLayout.module.css`·`Question.module.css`·`WelcomePage.module.css`, 공통 Button/FormField/Card/StatusBadge, `Dialog.module.css`·`JobDialog.module.css`, `WorkFocus.module.css`, `AppLayout.module.css`·`Sidebar.module.css`, `studio.module.css`, 상품·결과물·공방 모듈이 직접/상속 및 하드코딩 값을 쓴다. 해시 색을 일괄 치환하면 `BrandSample`·`ChoiceVisual`·상품 사진과 공방 자체 견본까지 바뀔 수 있다.
- UI-1A에서 기존 `--font-ui`와 의미 이름을 재사용하고 슬레이트 공통값, `--surface-app`·`--surface-ai` 영역 배경, 텍스트/테두리/상태/초점 역할, 공통 간격 4·8·12·16·20·24·32·40, 반지름 6·8·10, 버튼·터치 높이 44를 정의한다. 선택/보조/미리보기 용도처럼 기존 역할로 표현이 부족한 곳에서만 의미 토큰 추가. 700/701, 767/768, 1100/1101 및 낮은 높이 800 기준을 CSS Modules의 대응 규칙에서 같이 관리한다. CSS 변수로 미디어 쿼리 조건을 동적으로 덮어쓰지 않는다.
- 전환 중 레거시 역할의 기본값을 유지하고 각 루트 적용 시 해당 모듈의 색상 상속과 하드코딩을 걷는다. UI-7에서 실제 참조가 0개인 토큰만 제거하고 미리보기/브랜드 데이터의 변수는 계속 사용한다. 기존 1024 셸 분기를 바꿀 때 CSS와 `AppLayout`의 JS 미디어 판정을 같은 변경에 넣는다.
- UI-1B는 `Button`·`LinkButton`의 shared class와 variant, `FormField`의 ID·오류·도움말·endAction, `Card`·`StatusBadge`·`PageHeader`, `StudioParts`의 Panel·ActionLink·PendingAction·EmptyState를 재사용한다. `BrandLogo`·정적 로고는 밝고 어두운 표면에서 대비가 있는 변형을 클래스/속성으로 제공한다. `Dialog`와 `JobDialog`, `SaveStatus`에서 테마·상태 표시를 제공한다. `ChoiceJob`과 `DocumentGenerationDialog`는 기존 작업 추적을 유지하고 표현만 공유한다. 공통 속성·콜백은 기존 호출부 기본값을 보존한다.
- `BrandSample`, `ChoiceVisual`, `ResultsPage.Cover`, `WorkshopPage` 견본, `PhotoImage`와 문서 본문에 UI 토큰을 전역 주입하지 않는다. 실제 팔레트·로고·서체가 있으면 그 값을 읽고 견본은 견본으로 표시한다.

### 인증 폼 목표와 현재 동작

`AuthSurface`는 화면 전체 단색과 중앙 콘텐츠 그리드를 사용한다. 폼 묶음 최대 448px, 모바일 인셋 16–20px, 로고 112px 기준과 제목 28–32/1.3, 입력 16px·최소 높이 44px, 필드 간 16px, 기본 버튼 전체 폼 폭을 제품 치수로 정한다. 로고·제목·폼·보조 링크는 동일 중심선에 놓고, 필드 라벨·검증 문구는 왼쪽 정렬한다. 기존 카드의 흰색 배경은 없애고 텍스트·테두리·포커스 대비로 구획을 나눈다. 창이 낮거나 가입 오류가 길면 폼 전체를 스크롤할 수 있다. 브라우저 비밀번호 관리 기능 및 eye 버튼의 이름·조작 영역을 유지한다.

현재 `AuthPage.module.css`의 배경은 `#F4F0EC`와 흰 패널이고 1280에서 패널 폭 448px, 390에서 351px를 확인했다. 인증 기준은 실제 React `AuthPage`, `AuthSurface`, `LogoutButton`, `authInputs.js`, `AuthProvider.jsx`, `authState.js`, `services/api/auth.js`다. 아이디 ASCII 4–32자·소문자, 비밀번호 15–128 Unicode 코드 포인트, 가입 확인, 중복 아이디·인증 오류·429, 진행 중 입력/제출 제한, 첫 오류 입력으로 포커스, autocomplete는 계약을 유지한다. 성공한 가입은 로그인으로 replace하고 가입 완료 안내를 둔다. 서버 세션·CSRF·소유권 검사·30분 유휴 만료를 유지한다. 원본 `events.js`는 로그인/가입 hash를 작가 소개로 렌더링하며 `views.authView`의 휴대폰·간편 로그인·계정 찾기 및 로컬 계정 코드는 제품 대상에서 제외한다.

## 홈과 인증 후 진입

| 조건 | 목표 경로 또는 동작 |
| --- | --- |
| 최초 확인 중, 조회 오류 | 현재 주소에서 인증 상태/재확인. 업무 Provider는 미마운트. |
| 미인증, 정상 로그아웃, 확인된 세션 만료 | 보호 주소는 `/login`. 공개 `/signup`은 직접 열 수 있음. 가입 성공은 `/login`. |
| 로그인 성공, 신규 | `SessionRoutes`가 `/`로 replace한 뒤 `/questions/welcome`. |
| 로그인 성공, 미완료 | `/` 및 저장 위치의 검증된 문답 재개. 위치 없고 저장 자료만 있으면 첫 부족 단계. |
| 로그인 성공 및 완료, 완료 CTA, 완료자가 루트/복구 진입 | `/home`. 추가 관리 위치 저장 없음. |
| 로그인 후 특정 보호 URL 직접 접속 | 완료자는 유효 주소에 그대로 진입. 미완료 관리 진입은 기존 `ManagementGuard`가 보호. 직접 열린 문답 주소는 `resolveQuestionLocation` 적용. |
| 인증 및 완료 뒤 `/work` | 독립 제작 화면. 홈으로의 리다이렉트 없음. |

**UI-4B 변경점**

- `app/navigation.js`에서 `managementAliases`의 `/home` 행을 제거, `managementDefaultPath`를 `/home`으로 변경, `getManagementMenu`의 홈 분류와 메뉴 메타데이터 완성. `App.jsx`에서 `ManagementGuard → WorkDraftProvider → AppLayout` 아래 `/home` 실라우트 추가. UI-4A가 먼저 적용될 때 홈 메뉴 링크를 활성화하는 변경은 UI-4B와 함께 한다.
- `questionRoutes.js#getEntryPath`→`onboardingState.js`/OnboardingProvider→`App.jsx.EntryRoute` 및 `RecoveryBoundary`, `SessionRoutes`의 인증 후 `/` replace, `CompletePage` 이동, `WelcomePage` 완료자 관리 링크가 같은 상수를 따르는지 확인한다. `Sidebar` 로고와 `NotFoundPage`는 목적지와 레이블을 함께 홈으로 바꾼다. `navigation.js`의 제작, 결과물·작업 복귀의 명시적 `/work`는 제작 목적을 유지한다.
- `authRoutes.js`의 판단, `getResumePath`, `getQuestionResumePath`, `progressSync.js`는 문답 주소와 세부 위치만 저장하는 구조를 유지한다. `/start/brand`, `/products`, `/profile`와 관리 별칭은 보존한다. 기존 `docs/verification/server-entry/verify.cjs`와 `auth-frontend/auth-basics.cjs`, `account-isolation.cjs`에서 완료/루트 기대값과 의도적인 제작 링크를 구분해 갱신한다. 테스트 fixture의 오래된 `managementPath`는 제품 입구로 복원하지 않는다. `docs/verification/management-layout/verify-flows.cjs`는 구 저장소를 쓰는 옛 기록이다. 재사용할 때 `/home → /work` 단언과 인증 없는 준비 방식을 이 기준에 맞게 교체한다.
- 홈은 대표 작업/실제 사진과 이어가기, 준비 목록, 작업·발행·판매 요약으로 구성한다. 1920 원본 홈 상단은 2:1과 40px 간격, 요약은 3열·126px, 모바일은 쌓이는 카드와 하단 메뉴 여유다. D-ON-01과 D-WK-01을 기존 Provider에서 읽고 대표 작업의 실제 창작자·파일만 사용한다. 전체 작업의 진행 여부 판정을 위해 작업마다 문서를 조회하지 않는다. [홈 데이터와 빈 상태](SCREEN_MAP.md#홈과-관리-화면의-데이터-출처)

## 데스크톱 사이드바와 모바일 메뉴

현재 `Sidebar.jsx`의 `pinned`와 `leave` 안의 `document.activeElement` 검사 때문에 마우스로 클릭하거나 메뉴에 초점이 남으면 포인터가 떠나도 상태가 열려 있다. 현재 `AppLayout`은 1024px에서 분기하고 200px 메뉴·하단 5개 항목을 렌더링한다. 원본은 MAIN 데스크톱 701px 이상, 모바일 700px 이하의 6항목(홈·제작·발행·판매·기회·공방)이며 `.mx-sidebar` 하나를 하단 배치에도 사용한다. React에서는 기존 데스크톱/모바일 컴포넌트를 활용한다.

- 데스크톱은 기본 닫힘. 좌측 중앙 24×128px 트리거와 약 148px 고정 오버레이 패널을 기준으로 한다. 패널 열림 전후 프레임 폭·좌우 여백 고정. 메뉴와 트리거는 연결된 포인터 영역으로 취급한다. 두 영역을 벗어나는 포인터 이동·창 이탈에 즉시 닫고 `aria-hidden=true`·`inert` 또는 미마운트를 적용한다. 마우스로 메뉴를 클릭하거나 링크에 포커스가 남아도 이탈/닫기에 우선권을 주지 않는다. 닫을 때 포인터를 본문 클릭으로 기다리지 않는다.
- 키보드 모드에서 보이는 진입 버튼으로 Tab 및 Enter/Space 조작, 순서대로 링크 이용, 현재 섹션 `aria-current`, 메뉴 `aria-controls`·`aria-expanded`를 제공한다. Escape로 닫고 열었던 조작부로 포커스를 복귀시키며 재열림을 억제한다. 메뉴 밖으로 Tab 이동하면 닫는다. 포인터 모드 전환·라우트 변경·뷰포트 분기 시 이전 열림 상태를 정리한다. 호버 없이 쓰는 넓은 터치 화면은 명시적 버튼이 열고 바깥 탭/Escape로 닫힌다.
- 모바일은 6개 링크 하단 배치, 원본 390에서 좌우·아래 12px와 58px 높이. safe area 포함 본문 아래 여유 및 각 링크 터치 영역을 확보한다. 데스크톱·모바일에 중복 포커스 가능한 메뉴를 표시하지 않는다. MAIN 상단의 DEPTH·현재 위치·알림·공방 설정 진입을 필요한 범위에서 적용한다. 원본의 자동 저장 표식은 실제 저장 상태를 오인시키지 않게 기존 저장 장소에서만 표시한다. 공방 백업·시연 계정 전환 동작은 적용 대상 밖이다.
- 필수 실측은 가장자리 진입→메뉴 링크 클릭 후 초점 유지→포인터 본문 이동→본문 `pointerdown` 전에 `inert`/숨김, 본문 x좌표 동일, 브라우저 창 이탈, 키보드 Escape/복귀와 숨김 링크 Tab 건너뛰기, 700/701 및 모바일 터치다. 원본 두 형태에서 1920·1280의 마우스 이동을 재현하고 x=200/64 고정과 닫힘을 확인했다. 원본 Escape는 상단 토글로 돌아갔고 제품은 실제 열었던 조작부를 기억한다.

## 기능과 데이터 보호

- `AuthProvider`에서 `authState`가 계정/세션 문맥 교체 때 이전 transport를 닫고 `revision`을 바꾼다. `App.SessionRoutes`는 해당 키로 `OnboardingProvider`를 마운트하고 관리 보호 뒤 `WorkDraftProvider`를 연다. `session.js`가 세션별 abort 신호·`X-Session-Context`·CSRF를 제공하며 통합 API, multipart, 사진 blob 조회에 사용한다. 401 또는 세션 문맥 불일치·탭 신호에서 재확인, 403 CSRF 쓰기 자동 재전송 없음. 계정별 BroadcastChannel과 탭별 복구, 이미지 객체 URL 폐기, 늦게 온 응답·폴링 분리 유지. 브라우저 작업 추적 중단은 서버 AI 취소 요청을 의미하지 않는다.
- 인증이 확인된 뒤 서버 D-ON-01과 관리 범위의 업무 API로만 자료를 보여 준다. 시연 저장소 `onboardingStorage`·`workDraftStorage`·`photoAssetStorage`, `services/mock/` 및 `MockJobProvider`의 시연 HTML 입력을 실제 자료에 가져오지 않는다. `browserDemoPresence.js`는 옛 저장소 존재 안내, 계정별 `sessionStorage`는 미저장 값·재시도/추적의 복구용이다. 비밀번호/토큰을 기록하지 않는다.
- 문답 입력/후보/정리, 상품·사진, 제작 작업 0–3, 상품 소개글 W1은 기존 저장 훅의 충돌·멱등·타임아웃·재조회·단계 판정 위에 표시를 변경한다. 60초/사진 multipart 120초 쓰기 응답 유실의 반영 여부 확인, 같은 요청 키·같은 본문, 409, 취소·오래된 응답 무시는 보존한다. 목록/상세 오류가 있어도 기존 입력과 확정본을 지키고 최신 상태 재확인과 복귀를 제공한다.
- `JobDialog` 호출부의 AI 상태는 `choiceSync`와 `workDocumentGeneration`의 별도 `aiJobTracker`를 따른다. D-AI-01·02, 소스 변경 고지, W1 초안 버전의 현재 적용/이력에만 남음/직접 고르기, 확정본과 소스 변경 이후의 재확인을 유지한다. UI-5B는 5단계 `ReviewStep` 주변에 W2-5B 공용 UI 연결 위치를 남긴다. W2-4 서버 EP-RV-01~05 및 W2-5A의 `REVIEW_APPLIED` 타입, `aiJobId/sourceChanged` 명시적 null 및 ‘검토 제안 반영’ 안내는 보존한다. W2-5B, W2-6, 3단계 AI 구성 제안, 소개글의 통합 결과물 목록 연동은 독립 작업이다.
- `exportService.js`의 HTML 인라인 CSS/PDF 인쇄, SVG 색·서체 문자열, PNG canvas 렌더링은 UI CSS 변수 참조가 없다. PNG는 `document.fonts.ready` 뒤 동일 SUITE를 명시하므로 UI-1A에서 폰트 파일·이름을 유지한다. PDF/HTML 및 SVG에서 지금의 폰트 fallback과 문서 배경을 유지한다. `ExportDialog.module.css`의 미리보기/폼이나 공방 견본은 UI 변수 소비가 있어 화면 UI와 출력 표면을 분리하고 대표 파일을 비교한다. W1 내보내기는 EP-WR-03 확정 리비전을 열 때 고정하고, 일반 결과물은 D-RS-01 확정 버전이다. 각 호출의 확정본 검증, 본문 공백·가격·긴 제목·복사·TXT/HTML/PDF/SVG/PNG/ZIP 지원과 기존 오류 표시를 보호한다.
- 발행·메시지·결제·판매/채널·SNS·펀딩/공고·외부 지원·문의 전송 경로를 구현하지 않는다. 인증 보안 설정, V1~V12, 업무 데이터 작업의 저장·이관·쓰기 계약은 변경 범위 밖이다. UI 검증의 AI는 격리 서버 mock과 HTTP fixture를 사용한다.

## 단계별 구현 계획

각 작업의 예상 파일은 기준 HEAD의 경로다. 표에서 `frontend/`·`docs/`·`AGENTS.md`로 시작하는 경로는 저장소 루트 기준이며 `styles/`, `pages/`, `components/`, `app/`, `App.jsx`, `index.css`는 `frontend/src/` 기준이다. 변경 금지는 위 기능·데이터 공통 계약에 더한 단계별 범위다. 작업량은 한 명 기준의 구현·해당 단계 검증 시간이며 동시 작업/일정 여유는 포함하지 않는다. UI-1A→1B는 공통 기반, UI-4A→4B는 보호된 홈과 메뉴, UI-5A→5B→5C는 제작 동선 순이다. 공통 기반 뒤 인증/문답과 관리의 파일이 갈리면 작업을 나눌 수 있다.

| 작업 | 목표·선행 | 예상 수정 파일 | 신규 파일 후보 | 단계의 변경 금지 및 보호 기능 | 필수 검증·완료 기준 | 작업량 |
| --- | --- | --- | --- | --- | --- | --- |
| UI-1A | 공통 글꼴·토큰. UI-0 완료 | `styles/tokens.css`, `styles/fonts.css`, `index.css` 최소 범위 | 필요한 경우 폰트 저작권/OFL 전문 `frontend/public/licenses/` 내 안내 파일 | 루트 레거시 값, 선택/문서/사진 표면, 기존 레이아웃·라우트·로직 보존 | 지역 상속·기본값, SUITE 실제 로드와 대비를 확인. 세 영역 토큰 및 규격·원본 근거 사용 가능, 린트/빌드는 해당 변경에 대해 한 번 | 3–4시간 |
| UI-1B | 공통 UI 변형과 AI 처리. UI-1A | `components/common/` Button/LinkButton/FormField/Card/StatusBadge/PageHeader 및 모듈, `components/brand/BrandLogo.*`, `components/questions/` Dialog/JobDialog/SaveStatus 및 모듈, `components/studio/StudioParts.jsx`·`studio.module.css`, `components/work/DocumentGenerationDialog.jsx` | 기존 Dialog/JobDialog 분화로 충분하면 없음 | 훅·전송·콜백·포커스 반환·모달 동작·출력 렌더러 보존 | 버튼 상태·방문 링크 자식 stroke·입력 기본/포커스/오류/비활성·모바일 Dialog·두 로딩 테마·감소 모션. 기존 호출부 안전 | 5–7시간 |
| UI-2 | 인증으로 인가 전 단색 화면. UI-1B | `pages/auth/AuthPage.jsx`·`AuthPage.module.css`·`LogoutButton.jsx`의 표현, 필요시 `App.jsx` 인증 상태 Surface | 없음 | authInputs/AuthProvider/authState/세션 API와 /home 정책 보존. 세션·CSRF·확인 필드·오류·요청 제한 유지 | 가입→로그인, 실 브라우저 또는 기존 mock으로 검증·보기·중복 방지·429·401·키보드/짧은 화면. 제품 UI 중앙 및 업무 미마운트 확인 | 3–4시간 |
| UI-3A | 초대 4프레임 및 문답 공통 레이아웃. UI-1B | `pages/questions/WelcomePage.*`, `components/layout/QuestionLayout.*`·`ServerEntry.jsx`, `components/questions/QuestionParts.jsx`·`Question.module.css` | 없음 | 실제 문답 저장·가드·경로 기본값 유지 | 중앙 정렬/시작/이어하기, 크기·모션 감소·안내 오류·다섯 단계 조작 확인 | 4–6시간 |
| UI-3B | 문답 전 단계 및 완료. UI-3A | `pages/questions/` About/Story/Question/ChoiceItems/ProductQuestion/ProductPhoto/Checkpoint/Complete 및 모듈, `components/questions/` ChoiceStep/ChoiceVisual/RegionMap/PhotoImage·필요한 CSS | 없음 | 저장·후보 작업·단계 확인 무효화·사진 교체/검수·내보내기 보존, 기본 입구는 UI-4B에서 적용 | 신규→문답→다섯 정리→완료, 이전 이동·새로고침·입력 오류·후보 실패/취소, 대표 문항의 모바일·키보드 확인 | 7–10시간 |
| UI-4A | MAIN 셸·메뉴. UI-1B | `components/layout/` AppLayout/Sidebar/MobileNavigation와 CSS, `app/navigation.js`, `components/studio/StudioIcons.jsx` | 없음 | 보호 경로·탭·기존 알림 안내·제작 집중 셸 분리. 홈 활성화는 UI-4B | 실제 포인터·Tab/Escape·창 이탈·700/701·모바일 safe area·본문 좌표 실측. 4A 단독 적용 상태에서도 메뉴 유효 | 5–7시간 |
| UI-4B | 독립 홈과 기본 진입. UI-4A·UI-3A | `App.jsx`, `app/navigation.js`·`questionRoutes.js`, `pages/questions/CompletePage.jsx`·`WelcomePage.jsx`, `pages/NotFoundPage.jsx` 및 셸 레이블. 기존 진입/인증 검증 스크립트의 해당 단언 | `pages/HomePage.jsx`·`HomePage.module.css` | 새 dashboard API·관리 주소 저장 추가 없음. 직접 URL 보호, 실제 제작·복구·양 계정 자료 보존 | 승인된 모든 입구, 작업/사진 있음·없음·오류, 계정 A/B 및 폴링 정리, 홈/제작 독립 확인 | 5–7시간 |
| UI-5A | 제작 메인·전체 목록·새 작업. UI-1B·UI-4A | `pages/WorkPage.*`·`WorkLibraryPage.jsx`·`pages/work/WorkNewPage.*`, `components/work/WorkDraftList.*`·`WorkFocusShell.jsx`·`WorkFocus.module.css` | 없음 | 유형·기존 저장/재개·계정별 작업 유지. 빠른 카드에 원본의 즉시 저장 이식 금지 | 전체 목록·첫 작업·유형별 0단계 저장·동일 키 재확인·리로드. 빈 목록/실패·320–390와 데스크톱 카드 확인 | 4–5시간 |
| UI-5B | 0–7 단계와 W1 문서. UI-5A | `pages/work/WorkProjectPage.jsx`, `components/work/` WorkFocusParts/WorkFocusShell/WorkDocumentEditor/WorkConfirmSteps/RevisionHistory/GeneratedDraftDialog/DocumentGenerationDialog·WorkFocus CSS | 없음, W2 UI는 후속 | W1 API·AI 추적/반영·확정·복구, 기존 0–3 서버 단계와 모든 작업 유형, REVIEW_APPLIED 유지 | 8열/4열·모바일, 실제 초안 저장/생성·이력/충돌·확정·완료·재개 및 취소를 mock 공급자/HTTP로 확인. 3단계 AI 및 5단계 검토 신규 호출 0 | 7–10시간 |
| UI-5C | 상품·사진·결과물·내보내기. UI-3B·UI-5B | `pages/management/AssetProductsPage.*`·`ResultsPage.*`·`StudioPreparationPage.*`, `components/questions/` PhotoImage/ExportDialog/BrandExportDialog 및 CSS, `components/work/DescriptionExportDialog.jsx` | 기존 문답 링크·공통 모듈로 충분하면 없음 | 내보내기 서비스/파일 의미, 확정 대상, 파일 읽기 소유권, 기존 문답 관리 경유 보존 | 상품·사진 빈/실제·오류, 교체 후 읽기, 일반/개별 확정 내보내기·긴 문서·각 지원 출력 확인 | 4–6시간 |
| UI-6A | 발행·판매·기회. UI-4A·UI-1B | `pages/management/PublishingPage.*`·`ApprovalsPage.jsx`·`SalesPage.*`·`OpportunitiesPage.jsx`·`StudioPreparationPage.*`, `components/studio/PublishCalendar.*`, `App.jsx`·`app/navigation.js` | `pages/management/GrowthReportPage.jsx`·`GrowthReportPage.module.css`, 새 제출 자료는 공통 준비 화면 재사용 가능 | 새 판매/발행/수집/지원·결제·CRM API 없음. 기존 탭과 캘린더 이동 유지 | 발행·판매·주문·고객 반응·공고·서류 빈 상태 및 채널 미연동. 새 /growth/report·/growth/documents/new와 상세 복귀, 비활성 동작 확인 | 5–7시간 |
| UI-6B | 공방·설정·요금·문의·프로필·변경 이력. UI-4A·UI-5C | `pages/management/WorkshopPage.*`·`StudioPreparationPage.*`, `app/navigation.js`·`App.jsx`, 필요한 StudioParts | `pages/management/WorkshopProfilePage.jsx`·`WorkshopProfilePage.module.css` | 설정의 기존 로그아웃, 실제 확정 공방 자료·브랜드 내보내기, 별칭 보존. 실결제·접수·이력 엔진·계정 전환 없음 | 프로필 표시→기존 수정 동선, 설정·도움·로그아웃, 공방 실제/빈 데이터, 문의·요금·이력 미연동과 모바일 Dialog 확인 | 5–7시간 |
| UI-7 | 필수 통합 확인·문서 현행화. UI-2~6B | `frontend/DESIGN.md`, `AGENTS.md`, 이번 계획/대응표 필요 부분, 관련 `docs/verification/` 파일 및 발견된 프런트 회귀 범위 | 필요한 특정 재현 스크립트만 | 배포·마이그레이션·backend 수정·실제 외부 AI 없음, 무관한 회귀 반복 금지 | 아래 통합 범위 PASS, 기존 기능 다시 열기·독립 계정·없음과 실패 분리, 변경 범위·검증 결과 기록 | 6–8시간 |

합계 **63–88시간** 추정이다. 제품 코드 관련 검증은 작업별 위험 변경에 묶고, UI-7은 결합된 진입·대표 업무 흐름을 한 번 확인한다. 12월 10일까지의 가용 인력과 시간은 별도 일정으로 계산한다.

## 필수 검증

- UI-0에서 ZIP CRC/구조·인라인 패키징 차이·실행 및 CSS 우선순위·필수 React/서버 계약/route·문서 경로를 확인했다. Chromium에서 MAIN과 온보딩 각 단일/소스 HTML을 1920×1080·1280×720·390×844에서 열었다. 대표 홈/제작·관리·집중 화면, 단색·그라데이션과 SUITE, 시작 버튼으로 첫 질문 진입, 처리 UI, 실제 hover 이탈, 방문 버튼 레이블·화살표는 직접 확인했다. 라우트 탐색에 따른 DOM 확인과 원본 소스/fixture가 제공하는 세부 상태의 정적 근거를 구분한다. 기존 React 로그인/가입은 로컬 Vite와 모의 401로 같은 세 크기에서 필드와 오류 포커스를 확인했다. 기존 백엔드와 DB는 기동하지 않았다.
- UI-7에서는 `npm run lint`, `npm run build`, `npm test` 및 관련 브라우저 시나리오를 사용한다. 인증·계정 격리는 [auth-frontend](../../verification/auth-frontend/README.md)의 격리 서버/mock AI 조건, 홈·온보딩 진입은 [server-entry](../../verification/server-entry/verify.cjs)와 기존 문답 서버 검증, W1은 [server-writing](../../verification/server-writing/), 결과물은 [확정본 내보내기 검증](../../verification/server-writing/live-export.cjs)을 활용한다. 3개 대표 크기와 700/701·767/768·1100/1101, 키보드·방문 링크·모션 감소·확대/긴 데이터, 로딩/0건/실패를 검증한다.
- 인증 재확인·가입→로그인·로그아웃·401·CSRF 403 한 번 거절 및 재실행·429·두 계정의 응답/임시 키/AI 추적 분리, 보호 URL과 모든 홈 진입, 문답 진행·재개, 상품·사진, 제작 저장·AI 초안·충돌/응답 유실·버전·확정·파일 내보내기를 대표 사용자 흐름에서 확인한다. UI-0에서는 전체 프런트/백엔드 회귀, 실제 인증/DB, 브라우저별 접근성 전수, 원본의 기존 116×6 QA, 실제 외부 AI를 실행하지 않았다. UI-7에서 격리 mock 서버를 쓰고 실제 외부 AI 호출은 0회로 유지한다.

## 위험과 UI-1A 착수 기준

| 확인할 사항 | 처리 |
| --- | --- |
| 원본 CSS가 범용 포커스와 화면별 입력 규칙을 겹쳐 적용 | 컴포넌트 변형별 계산값·텍스트 대비를 UI-1B/2/3B/6B에서 검증. 제품의 접근 가능한 포커스 표시를 명시적으로 구성. |
| 스크롤/스케일과 밀집 카드 | 원본의 일정·문서·사진·체크 내용을 살리면서 200% 확대와 모바일 키보드에서 실제 조작 가능 여부 확인. |
| 홈의 최신 작업/집계 | 생성순 목록과 최신 수정 CTA를 구별. 확정 문서가 있다는 사실은 실제 문서 응답이나 결과물로만 판단. |
| 샘플 사진·아이콘 이용 조건 | 기존 제품 에셋과 실제 업로드 사진을 사용. 출처 미확인 ZIP 사진의 배포는 보류. SUITE의 저작권 및 OFL 전문 동봉은 UI-1A 확인. |
| 역사적 문서의 단일 사용자·/work·W2-4 상태 기록 | 기존 기록 보존. 이 기준의 PR #38·39와 새 홈은 각각 현재 구현과 승인된 목표로 문서 연결. |
| 남은 결정 | 이 범위의 추가 사용자 승인 항목은 없다. 제안한 전용 화면 파일명, 표 안에서 함께 묶은 하위 상태와 대비/길이 조정은 기존 기능을 보존하는 구현 선택이다. |

### UI-1A 완료 (2026-12-05)

- `tokens.css`에 `data-depth-theme="onboarding"`과 `"main"`을 정의했다. 인증은 온보딩 값을 공유한다. `"legacy"`는 중첩된 문서·사진·브랜드 미리보기에서 기본 의미 토큰을 다시 제공한다. 이후 화면 모듈은 해당 표면의 `background` 및 `color`를 명시하고 사용자 팔레트와 견본 서체를 적용한다. 운영 화면은 각 적용 단계에서 테마 속성을 붙인다.
- 제품 대비값은 입력 포커스의 자리표시자 `#5B707A`(흰색에서 5.19:1), 테마의 밝은 입력 포커스 링, 충분히 밝은 비활성 문구와 기능 상태 전경을 사용한다. MAIN 입력의 3px 링과 온보딩 입력의 2px 링을 유지한다. 원본 입력용 연한 링과 두 원본 포커스 자리표시자의 대비를 보강했다.
- `--v28-breakpoint-*` 수치는 화면 모듈이 공유하는 계약이다. MAIN 메뉴 700/701px, 작업·문답 그리드 767/768px, 집중 내비게이션 1100/1101px, 낮은 높이 800px을 기록한다. UI-4A에서 메뉴 CSS와 JS 분기를 함께 적용한다.
- Chromium에서 8개 폭의 상속·경계·입력·카드, 원본 단일 HTML 카드 상태, `/login`·`/work`의 기존 계산 스타일 일치를 확인했다. `lint`, `build`, 단위 테스트 10건과 `git diff --check`가 통과했다. SUITE의 동일 해시·실제 로드와 TTF의 저작권·OFL 1.1 표기를 확인했다. 배포 산출물의 별도 OFL 전문은 기존 패키징에 없었다.

### UI-1B 완료 (2026-12-05)

- 공통 컴포넌트가 UI-1A 역할 토큰을 읽는다. 기존 범위의 값은 그대로이며 `tokens.css`에는 버튼 안쪽 여백·대화상자 테두리/안쪽 여백·세이지 연한 표면 토큰만 보완했다. 새 공통 컴포넌트는 만들지 않았다.
- Button: 위험 변형, 방문 링크 색, `aria-busy`·비활성 상태, 온보딩·MAIN의 44px(모바일 포함). FormField: 포커스 때 표면·글자·자리표시자(#5B707A)·링을 함께 바꾸고 읽기 전용·비활성·자동 완성 보정. Card: 호출부가 `data-selectable`·`data-selected="true"`·`aria-disabled`를 주면 선택 카드(✓ 표시, MAIN 표면값). StatusBadge: success·danger·ai 톤과 기호. BrandLogo: 테마 안에서 자동 흰색, `tone="dark"`로 보존, `inverse` 호환. StudioParts: `--st-*` 색 모음과 테마 재정의(견본·포스터 보존).
- Dialog·JobDialog는 Portal이 아니라 호출한 자리의 네이티브 `<dialog>`라 상속으로 테마를 받는다. 테마가 없는 곳에서 열 때만 선택 prop `theme`을 쓴다(`legacy` 지정 가능). 온보딩·MAIN 안의 JobDialog는 전체 화면 처리 화면(온보딩 단색, MAIN 그라데이션)이며 회전 모양은 진행률이 아닌 장식이다. 실제 화면의 적용은 UI-3·UI-5에서 한다.
- 검증: 격리 하네스(`docs/verification/ui-1b/`)로 기본·온보딩·MAIN 범위의 계산 스타일 310개 확인과 기존 컴포넌트 대비 기본 범위 계산 스타일 동일 확인(1280×720, 390×844, 감소 모션), `/login`(모의 401) 확인, `lint`·`build`·단위 테스트 10건·`git diff --check` 통과. 실제 외부 AI 호출 0회.

### UI-2 완료 (2026-12-05)

- `AuthSurface`(로그인·회원가입·로그인 상태 확인·확인 실패 공통)에 `data-depth-theme="onboarding"`를 켜고 `#1C2A31` 단색·가로·세로 중앙·흰 DEPTH 로고(112px)·최대 448px 폼으로 바꿨다. 테마는 `<main>`에만 걸며 `html`·`body`에는 걸지 않는다. 기존 Button·FormField(endAction)·BrandLogo를 재사용하고 페이지 CSS에는 토큰만 쓴다. 고정 높이·`overflow:hidden`이 없어 낮은 화면·모바일 키보드에서 스크롤로 닿는다.
- 변경 파일은 `pages/auth/AuthPage.jsx`(`AuthSurface` 테마 속성 한 줄)·`AuthPage.module.css`뿐이다. `App.jsx`·`LogoutButton.jsx`·인증 입력·Provider·API·라우팅은 변경하지 않았다. 비밀번호 보기 아이콘은 입력 포커스(밝은 표면)에서 어두운 색으로 바뀐다. 오류·안내는 색과 함께 테두리·문구로 구분한다.
- 검증(모의 HTTP, 실제 Chromium, `docs/verification/ui-2/verify.cjs`): 1280×720·390×844의 로그인·회원가입 계산 스타일(배경·로고·SUITE·버튼·44px·중앙·포커스 대비), 이동 링크, 보기·숨기기, 입력 오류·포커스, 확인 불일치, 중복 아이디, 긴 오류 줄바꿈, 가입 성공 안내(자동 로그인 없음), 401·429·500, 요청 중 중복 제출 1건, 로그인 상태 확인 중·실패·다시 확인하기, 낮은 높이(390×640·1280×360) 15개 시나리오 PASS. 실서버 인증 검증은 하지 않았고 UI-7 통합 확인에서 `docs/verification/auth-frontend/` 도구로 한다. 실제 외부 AI 호출 0회.

### UI-3A 완료 (2026-12-06)

- `QuestionLayout` 루트와 `ServerEntry` 대기·오류 화면에 `data-depth-theme="onboarding"`를 켰다. `html`·`body`에는 걸지 않았고, 관리 화면에서는 서버 연동 안내가 기존 값을 유지한다(문답 주소·문답을 불러오는 동안만 테마 적용). 서버 연동 안내와 화면을 세로 흐름 하나로 묶어(`.entry`) 안내 줄 때문에 문답 화면이 한 화면보다 길어지던 문제를 없앴다. 건너뛰기 링크는 반투명 표면 대신 주요 버튼 색을 쓰고, 문답 셸 안의 제목(h1)은 낭독용 프로그램 초점의 상자를 그리지 않는다.
- 시작 화면: 로고(기호 한 번 + 글자, 원본처럼 로고 SVG의 글자 부분만) → 제목(40/52) → 설명(28/40) → 시작 묶음(24/36, 시작 버튼 44px)이 같은 중심에 겹쳐 프레임당 1.3초로 차례로 나타난다(원본은 2초 간격이며 재방문 대기를 줄이려 단축). 프레임은 `opacity`만 바꿔 숨겨진 동안에도 DOM·낭독 순서가 같고, 시작 버튼에 키보드로 닿으면 마지막 묶음이 즉시 보인다. 모션 감소 설정에서는 모든 내용을 한 번에 위에서 아래로 보여 준다. 기존 시작·이어하기·관리 화면 링크의 문구와 이동 조건은 그대로다.
- 공통 셸: 다섯 단계 숫자 진행은 현재 단계(굵은 글자·밑줄·`aria-current`)와 지나온 단계(`data-passed`, 경로 위치 기준의 표시일 뿐 완료 판정이 아님)를 구분하고, 단계 이름과 위치는 가운데 한 줄로 둔다. 안내·저장 문제·로그아웃 오류는 색과 함께 테두리로 구분하고 긴 문구는 줄을 바꾼다. 공통 `Question.module.css`의 문답 표면은 온보딩·MAIN 테마 안에서 카드 테두리·배경 없이 캔버스 위에 직접 놓인다(테마 밖 대화상자의 값은 유지).
- 변경 범위: `components/layout/QuestionLayout.jsx`·`.module.css`·`ServerEntry.jsx`, `components/questions/Question.module.css`, `pages/questions/WelcomePage.jsx`·`.module.css`. 상태·저장·가드·API·인증은 변경하지 않았고 공통 컴포넌트는 수정하지 않았다(`QuestionParts.jsx`도 변경 없음).
- 검증(모의 HTTP, 실제 Chromium, `docs/verification/ui-3a/verify.cjs`, 35 PASS 줄): 1280×720·390×844·390×640의 시작 화면(테마·SUITE·로고·프레임 차례·같은 중심·44px 시작 버튼·가로 스크롤 없음·낮은 화면 스크롤 접근), 시작→첫 문답, 문답 공통 레이아웃(제목 32/24·다섯 단계·건너뛰기 링크), 입력 저장·이전/다음·위치 저장·지나온 단계 표시, 이어하기, 키보드 즉시 표시, 모션 감소, LogoutButton 긴 오류 문구(두 크기·두 화면)와 재시도, 위치 저장 실패 안내와 재시도, 서버 오류·로딩 화면, 로그인 화면 영향 없음. 이 검증은 실제 서버 인증·MySQL이 아니며 실서버 통합은 UI-7에서 한다. 개별 문답 화면의 세부 디자인은 UI-3B 범위다.

### UI-3B 완료 (2026-12-06)

- 개별 문답·후보 선택·정리·완료 화면의 표면을 원본(`question-grid.css`)에 맞췄다. 카드 상자·배경을 없애고 `--border-choice`·`--border-control` 선으로 구획한다. 후보 카드는 아래 선이며 선택 후보는 선이 밝고 굵으며(박스 그림자로 레이아웃 이동 없음) "방향 N · 선택함" 문구와 `aria-pressed`가 함께 선택을 알린다. 후보 요약의 3줄 말줄임을 풀어 긴 문구를 줄바꿈으로 보인다. 정리는 데스크톱에서 항목명|값 두 열 행(모바일은 한 열)이고, 선택 후 검토·이야기 정리·상품 목록·사진 업로드 영역·완료 요약도 선으로 구획한다. 지역 지도와 시·군·구 선택, 슬라이더·체크박스의 강조색을 어두운 캔버스에 맞췄다. 완료 표시는 원형 윤곽선이다.
- 변경 범위: `components/questions/Question.module.css`·`RegionMap.module.css`, `pages/questions/StoryQuestionPage.module.css`·`ProductQuestionPage.module.css`·`CompletePage.module.css`(모두 온보딩·MAIN 테마 범위의 규칙을 파일 끝에 추가, 테마 밖 값은 유지)와 `WelcomePage.jsx`의 안내 문구 한 줄. 구현과 맞지 않던 "연결 준비 중이에요" 문구를 현재 저장 범위에 맞게 바꿨다. JSX 구조·상태·저장·가드·API·인증·완료 조건·공통 컴포넌트·토큰은 변경하지 않았다. 시작 화면의 1.3초 프레임 간격·중심 위치·LogoutButton은 UI-3A 그대로다.
- 원본과 다르게 둔 부분: 원본은 1920×1080 고정 12×12 단일 화면(`overflow:hidden`, 긴 내용은 쪽 나눔)이고 진행 표시를 마우스를 올릴 때 펼치지만, 제품은 UI-3A의 숫자 진행·세로 스크롤 흐름을 유지해 낮은 화면·모바일·확대에서 모든 버튼에 닿게 했다. 컨트롤은 원본 40px 대신 44px 이상이다. 선택 체크 표시(✓)는 원본에도 없어 넣지 않았다. 후보 미선택 선은 원본의 흰색 대신 흐린 선(`--border-control`)으로 선택과 구분한다.
- 검증(모의 HTTP, 실제 Chromium, `docs/verification/ui-3b/verify.cjs`, 13 PASS 줄): 28개 화면(작가 소개 5·이야기 2·방향 2·브랜드 3·상품 6·디자인 6·정리 3·완료 1)을 1280×720·390×844·390×640에서 온보딩 테마(`#1C2A31`, html/body 미적용)·SUITE·가로 스크롤 없음·화면 밖 요소 없음·마지막 이동 컨트롤 접근·페이지 오류 없음으로 확인, 필수 누락 오류와 입력 포커스 색·저장 뒤 이동·이전·새로고침 복원, 지역 선택 표시, 후보 선택(마우스·키보드, 서버 저장·새로고침 복원, 포커스 링), 선택 표시 구분, 후보 준비 작업 화면(진행·실패·다시 준비·한도 안내), 긴 문구, 정리의 실제 입력값 표시와 수정 이동, 완료 조건 유지(디자인 정리 확인 전에는 완료 화면 없음)·실제 상품 요약·견본 창·`/work` 이동, 로그인 화면 회귀. UI-2(15개)·UI-3A(35 PASS 줄) 스크립트 회귀 통과, `lint`·`build`·`npm test` 10건·`git diff --check` 통과. 이 검증은 실서버 인증·MySQL이 아니며 실제 외부 AI 호출은 0회다. 스크린샷은 저장소 밖(`SHOTS`)에 두었다. 알려진 점: 후보가 없는 브랜드 항목은 화면에 들어오면 서버 작업을 접수하는 기존 동작이며 이번에 바꾸지 않았다.

### UI-4A 완료 (2026-12-06)

- `AppLayout`이 `data-depth-theme="main"`(`html`·`body`에는 걸지 않음)로 MAIN 그라데이션(`linear-gradient(160deg,#1c2a31,#23363e 55%,#30474f)`)을 쓰고, 상단 줄(`작업 공간 / 현재 메뉴`·알림·공방 진입·기존 `LogoutButton`)과 본문 프레임(최대 1520px, 가로 여백 `clamp(32px,5vw,96px)`, 모바일 16px)을 둔다. 원본의 100dvh 고정 프레임과 자동 저장 표식·공방 백업 버튼은 옮기지 않았고 높이는 내용에 맡겨 긴 화면이 잘리지 않는다. 서버 연동 안내(`ServerEntry`)는 관리 화면에서 MAIN 테마로 이어 붙이고 집중 작업 화면(`/work/new`, `/work/projects/*`)은 UI-5 전까지 기존 값을 유지한다.
- 왼쪽 메뉴(701px 이상)는 `Sidebar`가 원본 값(트리거 24×128px 왼쪽 가운데, 148px 오버레이·왼쪽 16px, 링크 48px·10px 모서리, 현재 메뉴 `rgb(255 255 255/.1)`)으로 연다. 마우스는 트리거·메뉴를 이어진 영역으로 보고 벗어나는 즉시(창 이탈 포함, 초점·링크 클릭과 무관) 닫는다. 키보드는 트리거에 Tab으로 닿아 Enter/Space로 열고 닫으며, 초점만으로는 열리지 않아 Escape 뒤 트리거로 초점을 돌려줘도 다시 열리지 않는다. 메뉴 밖 Tab·바깥 누르기·화면 이동·700/701 분기 변화에서 닫고, 닫힌 메뉴는 `inert`·`aria-hidden`이라 Tab에서 건너뛴다. 700px 이하는 `MobileNavigation`(좌우·아래 12px, 58px, safe area 반영). 홈 메뉴는 4B와 함께 더한다.
- 원본과 다르게 구현한 값: ① 닫힌 메뉴를 화면 밖(-120%)에서 밀어 넣지 않고 16px만 밀어 넣는다(트리거에서 링크로 빠르게 이동해도 열리는 동안 메뉴가 포인터 아래에 있어 닫히지 않게 함). ② 비활성 링크 색은 원본 `.55` 흰색을 유지하되 모든 글자의 대비를 자동 검사했다. ③ 로그아웃 실패 문구는 상단 줄을 밀지 않도록 버튼 아래 불투명 팝오버로 보인다. ④ 메뉴 도움 링크는 원본의 `workshop-help` 대신 기존 `/workshop?panel=help`로 연결한다.
- 4A에서 새로 그리지 않는 화면(`WorkPage`·`WorkDraftList`·`WorkStorageAlert`·`WorkshopPage`·`AssetProductsPage`·`ResultsPage`·`SalesPage`·`PublishingPage`·`PublishCalendar`·`studio.module.css`의 `.page` 프레임)은 어두운 표면에서 읽히도록 각 CSS 모듈 끝에 MAIN 범위 색·프레임 보정만 더했다. 공방 보드 카드·결과물 표지 등 밝은 표면은 그대로이며 상세 디자인은 UI-5A·5C·6A·6B로 이관한다.
- 검증(모의 HTTP, 실제 Chromium, `docs/verification/ui-4a/verify.cjs`, 17 PASS 줄): 대표 관리 화면 14개를 1280×720·390×844·390×640에서 MAIN 셸·활성 메뉴·가로 스크롤/잘림 없음·글자 대비 AA(그라데이션 3지점), 메뉴 포인터·키보드·700/701·모바일 하단 메뉴(값·터치 영역≥44·본문 끝 간격), 새로고침 유지, 완료 사용자 진입과 온보딩·MAIN 테마 분리, 비인증 접근 제한, 알림·공방 설정 대화상자, 로딩·오류·빈 상태, 로그아웃 정상·실패(긴 문구)·재시도, 긴 상품 이름, 쓰기·AI 요청 0건. UI-2 15개·UI-3A 35 PASS 줄 회귀 통과. `lint`·`build`·`npm test` 10건·`git diff --check` 통과. 실서버 인증·MySQL 통합과 `env(safe-area-inset-bottom)` 실측(헤드리스 Chromium은 0)은 UI-7로 넘긴다. 실제 외부 AI 호출은 0회이며 UI-3B의 자동 서버 작업 접수 위험은 이번 범위에서 변경하지 않았다(UI-7 확인).
- UI-4A 완료가 UI-4 전체 완료는 아니다. 다음은 UI-4B(독립 홈과 기본 진입)다.

### UI-4B 완료 (2026-12-06)

- `pages/HomePage.jsx`·`HomePage.module.css`를 더하고 `App.jsx`의 `ManagementGuard → WorkDraftProvider → AppLayout` 아래에 `/home`을 등록했다. `navigation.js`는 `managementDefaultPath`를 `/home`으로, `managementAliases`에서 `/home → /work`를 제거하고 `homeMenu`·`mainMenus`(홈·제작·발행·판매·기회·공방)·`getManagementMenu`의 홈 분류·`NavIcon` 홈 아이콘을 더했다. `Sidebar`와 `MobileNavigation`이 같은 `mainMenus`를 쓰고 하단 메뉴는 6열이다. 루트·복구 진입(`getEntryPath`), `CompletePage`, `WelcomePage`의 관리 링크, 사이드바·상단 로고, `NotFoundPage`('홈으로')는 같은 상수를 따른다. 로그인 성공·완료는 `/` → `/home`이고 신규·미완료·보호 경로 규칙은 그대로다. `/work`는 홈으로 되돌리지 않는 독립 화면이며 제작 집중 화면의 나가기·제작 링크도 `/work`다.
- 홈은 원본(`mxHome`)의 구성(왼쪽 2fr 이어갈 작업·대표 사진, 오른쪽 1fr 지금 할 일 4단계, 아래 3열 요약, 상단 간격 40px)을 읽기 전용으로 옮겼다. 읽는 자료는 `useOnboarding`(D-ON-01)과 `useWorkQuery`(D-WK-01)뿐이다. 이어갈 작업은 목록 첫 항목이 아니라 `updatedAt`이 가장 늦은 작업이고, 사진은 작업과 연결된 사용 가능한 상품 → 대표 상품 → 사진 있는 다른 상품 순으로 `useServerPhoto`(D-IM-03)로 받는다. 작업이 없으면 '새 작업 만들기' 링크만 두고 생성·저장은 하지 않는다. 지금 할 일은 확인된 신호만 쓴다(브랜드 7영역·디자인 5항목 확정, 상품 기본 정보와 사진, 문답 확정 결과물 D-RS-01의 소개 자료, 발행 준비는 항상 미연동). 요약의 '저장한 작업'은 서버 목록 수이고, 발행 전 확인·이번 달 판매는 '준비 중', 목록 조회 중에는 '…', 실패하면 '확인 못 함'과 '다시 불러오기'다(0과 미연동·실패를 구분). 작업별 문서(EP-WR-12·13)·AI 작업은 조회·접수하지 않는다.
- 원본과 다르게 구현한 값: ① 원본의 100dvh 고정 프레임·126px 요약 행 대신 높이를 내용에 맡긴다(낮은 화면은 스크롤). ② 사진 없을 때 원본의 예시 이미지 대신 중립 표면과 '등록한 상품 사진 없음'. ③ 요약 표면은 원본의 흰색 .14·어두운 글자 대신 본 계획의 흰색 .035/테두리 .16과 밝은 글자. ④ 상세페이지 확정 여부(EP-WR-13)는 표시하지 않는다(미조회가 미확정의 증거가 아니므로 후속 선택 사항). ⑤ 원본의 예시 판매 기록·예시 공고·예시 사진은 옮기지 않았다.
- 검증(모의 HTTP, 실제 Chromium, `docs/verification/ui-4b/verify.cjs`, 13 PASS 줄): 루트 → `/home`·MAIN·SUITE·html/body 무테마·2:1·40px, 직접·새로고침, 상단 위치 '홈', 데스크톱 메뉴(홈 첫 항목·활성, 포인터 이탈·Enter·Escape 초점 복귀·Tab 이탈 닫기·inert), 390×844·390×640 하단 메뉴 6개·58px·터치 44↑·본문 가림 없음·가로 스크롤 없음·대비, 700/701 경계 정리, 홈 ↔ 이어가기·요약·메뉴·기존 관리 화면 8곳·404·완료 CTA·소개 링크, 비인증·신규·진행 중·미완료 접근 제어, 로그인 성공 → `/home`, 로딩·빈·오류(재시도)·사진 없음·긴 이름, 관리 화면에서 나간 쓰기·문서·AI 요청 0건. UI-4A 스크립트는 홈 메뉴 추가와 `/home` 기본 진입에 따른 기대값(진입·완료 CTA·메뉴 목록 6개·Tab 순서 7개·로고 이름·대표 화면에 홈 추가)만 바꿔 17 PASS 줄, UI-3B는 완료 CTA 기대값만 바꿔 13 PASS 줄, UI-2 15개·UI-3A 35 PASS 줄도 통과했다. `lint`·`build`·`npm test` 10건·`git diff --check` 통과. 실서버 인증·MySQL·계정 A/B 격리·폴링 정리는 UI-7로 넘기고, 실제 외부 AI 호출은 0회다.
- UI-4A·UI-4B가 완료돼 UI-4 전체가 완료다. UI-4A의 `/work` 화면 어두운 표면 보정은 UI-5A에서 새로 그렸다.

### UI-5A 완료 (2026-12-06)

- `pages/WorkPage.*`를 원본 `mxWork`로 새로 그렸다: 머리말(제목·설명·새 작업 만들기) → 결과물 유형 링크 4개(`/work/new?type=<코드>`; 원본의 클릭 즉시 작업 생성은 이식하지 않음, 유형만 미리 고르고 저장 없음) → 이어갈 작업·대표 사진(서버 목록 첫 항목, 사진 위 어두운 겹침)과 만들던 작업 목록(최근 3개, 전체·확정한 결과물·상품과 사진·브랜드 기준 링크)이 1:1 두 열. 목록 조회 중·실패·빈 상태는 이어하기·시작 CTA를 구분해 보이며 실패는 다시 불러오기 1회 조회다. `WorkLibraryPage`는 같은 레코드 목록 모듈로 전체 작업을 줄이지 않고 보인다. `WorkDraftList`는 유형 · 상태 → 제목 → 저장 시각(원본 `mxProjectRow`), 서버 값만 사용하며 번호 열(`numbered`)은 없앴다. `WorkStorageAlert`는 표면·붉은 테두리·밝은 글자로 구분하고 긴 문구를 줄바꿈한다.
- 새 작업 `/work/new`: `WorkFocusShell`이 `screen==='gallery'`일 때만 `data-depth-theme="main"`을 켜고(`WorkFocus.module.css`의 `.shell[data-screen=gallery]` 범위가 역할 토큰으로 배경·진행선·제목 700·하단 이동 줄·안내를 바꿈), `WorkNewPage.module.css`가 선택 카드(투명 어두운 표면·흰색 계열 테두리, 선택은 굵은 테두리·체크·`aria-pressed`)를 그린다. 견본 그림(문서·SNS·웹·인쇄)은 견본 표면으로 유지한다. `ServerEntry`는 `/work/new`의 서버 안내를 MAIN으로 잇는다(UI-4A에서 이관한 항목 처리). 집중 작업 공통 셸을 바꿨지만 `gallery` 범위에만 적용되어 `/work/projects/*`(0~7단계)의 값·구조는 그대로이며, 제작 프로젝트 화면이 기존 값(`#fafaf8` 배경·MAIN 아님)인지 모의 HTTP로 대표 확인했다.
- 변경하지 않은 것: 작업 목록·생성(멱등 키·응답 유실 재확인·확정 실패 구분)·저장·재개 로직, API 모듈, 인증·라우트(`/home` 기본 진입, `/work` 독립 화면), 제작 0~7단계, 백엔드·스키마. 화면을 열거나 유형 카드를 누르는 것만으로는 저장·AI 접수가 없다.
- 원본과 다르게 둔 값: ① 100dvh 고정 프레임 대신 높이를 내용에 맡김(낮은 화면은 스크롤). ② 최근 작업 3개(원본 4개, 기존 동작 유지). ③ 원본의 유형 3개에 웹 시안을 더해 4개(`workTypes`와 같게). ④ '작업에 쓰는 기준' 카드(팔레트·상품 수)는 링크로 대체. ⑤ 사진 없을 때 원본 예시 이미지 대신 중립 표면·문구. ⑥ 새 작업 하단 이동 줄은 고정이라 낮은 화면에서 본문이 스크롤된다.
- UI-5B로 넘긴 것: 제작 0~7단계(`WorkProjectPage`·`WorkFocusParts`·`WorkDocumentEditor`·`WorkConfirmSteps`·`RevisionHistory`·두 대화상자)의 MAIN 테마와 세부 디자인, `WorkFocus.module.css`의 기존(밝은) 값 정리. 실서버 인증·MySQL·계정 A/B 격리, 폴링 정리, 실제 AI 호출 0회 확인은 UI-7.
- 검증(모의 HTTP, 실제 Chromium, `docs/verification/ui-5a/verify.cjs`, 22 PASS 줄): 1280×720·390×844·390×640과 1100·320px 경계에서 MAIN·SUITE·가로 스크롤·잘림·대비·하단 메뉴·눌림 44px, `/work`·`/work/library`·`/work/new`의 목록·빈·오류·로딩, 이어하기·새로고침 재조회, 생성 중복 제출 방지·422·5xx·응답 유실(같은 키·본문)·생성 뒤 재개, 접근 제한(비인증·신규·미완료), 쓰기는 생성 POST뿐·문서/AI 요청 0건. UI-4B 13·UI-4A 17(제작 오류 문구 기대값만 갱신)·UI-2 15·UI-3A 35 PASS 줄 회귀 통과, `lint`·`build`·`npm test` 10건·`git diff --check` 통과. `server-work/flow.cjs`(UI-7 실서버용)의 빈 상태 문구 기대값도 현재 문구로 정적 갱신했다(미실행).
- UI-5A 완료가 UI-5 전체 완료는 아니다. 다음은 UI-5B(0–7 단계와 W1 문서)다.

### UI-5B 완료 (2026-12-06)

- 집중 작업 셸 `WorkFocusShell`이 모든 화면(새 작업·제작 0~7단계)에서 `data-depth-theme="main"`을 켠다(`html`·`body`에는 걸지 않음). `WorkFocus.module.css`를 역할 토큰으로 다시 썼다: MAIN 그라데이션 배경, 본문은 12열 격자의 가운데 8열(`--v28-task-column`, 767px 이하 전체 폭), 가운데 정렬 700 제목, 하단 이동 줄은 `--nav-bg`와 같은 12열 격자. 입력 칸은 `FormField`와 같은 규칙(초점 시 흰 바탕·어두운 글자, 읽기 전용 점선, 오류 2px 위험색), 요약·확정 글·안내·경고·선택지·버전 기록 필터를 MAIN 토큰으로 바꿨다. 강제 색상·모션 감소 규칙을 더했다. 새 작업(`data-screen=gallery`)은 UI-5A 값을 같은 파일의 범위 규칙으로 보존한다.
- 진행 표시: 여러 단계 작업은 원본 `.mx-task-progress-track`처럼 단계마다 점을 두고 현재 단계만 크게 그린다(지나온 단계를 완료로 표시하지 않음, 점은 장식·이동 버튼 아님, 위치는 `progressbar` 값과 숫자로 알림). 한 단계 화면은 기존 막대.
- `WorkProjectPage`는 편집 화면을 `.scope`(`display: contents`) + `data-depth-theme="main"`으로 감싸 셸 바깥 형제인 대화상자(초안 받기 전 확인·이탈 확인·AI 진행·초안/버전 보기·내보내기)도 MAIN을 상속한다. `JobDialog`·`Dialog`는 고치지 않았고 MAIN에서 기존의 전체 화면 처리 화면·어두운 대화상자 규칙을 쓴다. `ServerEntry`는 문답 밖의 서버 안내를 모두 MAIN으로 잇는다(프로젝트 경로 예외 제거).
- 변경하지 않은 것: 작업·문서·버전·AI 작업 API와 상태(멱등 키·응답 유실 확인·폴링·결과 적용 중단·충돌·현재 글 판정·확정·복구), `REVIEW_APPLIED` 표시와 EP-WR-09 보호, 3단계 구성 제안 비활성, 다른 유형의 본문 단계 차단, 6단계 판매 채널 비활성, 관리 셸·`/work/new`의 값. 새 API·쓰기·AI 접수 없음.
- 원본과 다르게 둔 값: ① 하단 이동 버튼 묶음은 이름 있는 버튼 두 개라 8열(원본 4열). ② 가운데 제목은 프로젝트 화면만(새 작업은 UI-5A의 왼쪽 정렬). ③ 진행 점은 누를 수 없음(원본 focus-jump 없음, 이동 조건은 하단 버튼만). ④ 요약은 고정 3열 대신 auto-fit. ⑤ 100dvh 고정 대신 스크롤·고정 하단 줄 유지.
- 남은 것: W2-5B 검토 화면(EP-RV-01~05 프론트 연결)과 3단계 AI 구성 제안은 연결하지 않았다(5단계 `ReviewStep` 주변이 W2-5B 연결 위치). `ExportDialog`의 두 열 칸에서 한쪽에만 안내가 있으면 다른 쪽 선택 칸이 늘어나는 기존 표현 결함은 공용 컴포넌트라 UI-5C로 넘긴다. 실서버 인증·MySQL·계정 격리, 폴링 정리, 실제 AI 호출 0회는 UI-7.
- 검증 보조: auth 병합(PR #39) 뒤 기존 W1 모의 HTTP 스크립트가 변경 전 기준(HEAD `2411eb8`)에서 이미 실패해, 시험 지원만 고쳤다(`server-products/common.cjs`의 `mockAuth`: 모의 `/api/auth/me`·`/api/auth/csrf`, `accountStoragePrefix`; W1 7개 스크립트의 계정 범위 저장소 키·API 함수의 `transport` 첫 인자·훅 검사의 `AuthContext`). 기대값·조건은 바꾸지 않았다.
- 검증(모의 HTTP, 실제 Chromium, `docs/verification/ui-5b/verify.cjs`, 7 PASS 줄): 1280×720·390×844·390×640에서 0~7단계 MAIN·SUITE·8열·진행 점·가로 스크롤·잘림·대비 AA·고정 하단 줄 비가림, 단계 저장·새로고침 복구·상품 미선택 차단, 4단계 직접 저장·복원·실패(500 → 서버 확인 ‘저장되지 않음’)·거절(422 긴 오류·칸 오류)·재시도, AI 초안 접수·대기·실행·성공 반영·실패·미저장 보호·중단(CANCELLED)·연속 클릭 1건·가짜 진행률 없음·모션 감소, 버전 기록·`REVIEW_APPLIED` 상세 읽기 전용, 5단계 확인(쓰기 0)·확정 1건·6단계·7단계·내보내기 창, 다른 유형 차단·Tab 초점·나중에 이어하기·이탈 확인·재개. 요청 집계: 작업 저장 4·문서 준비 1·본문 저장 4·AI 초안 4·중단 1·확정 1·초안 고르기 0·검토 API 0, 정의되지 않은 요청·페이지 오류 0. W1 모의 HTTP 회귀 101 PASS 줄(verify 5·editor 13·generation 15·results 17·confirm 29·export 22)·`verify-review-applied` 21, UI-5A 22(제작 프로젝트 MAIN 기대값만 갱신)·UI-4B 13·UI-4A 17·UI-2 15·UI-3A 35·UI-3B 13 PASS 줄, `lint`·`build`·`npm test` 10건·`git diff --check` 통과. 실제 외부 BAZE 호출 0회. 스크린샷은 저장소 밖(`%TEMP%/ui5b-shots`).
- UI-5B 완료로 UI-5A·5B가 끝났고 UI-5 전체는 UI-5C(상품·사진·결과물·내보내기)가 남았다.

## UI-7 완료 기록 (2026-12-08)

- UI-7(최종 실서버 통합 검증)을 수행했다. 제품 코드·스키마·프론트 소스 변경 없이 시험 코드·검증 스크립트·문서만 바꿨다. 실제 브라우저·Vite·Spring Boot(mock AI)·격리 MySQL(V1~V13)에서 `docs/verification/ui-7/e2e-flow.cjs`(신규 계정 가입 → 문답 → 홈 → 3단계 AI 구성 제안 → 4단계 AI 초안·수정 → 5단계 AI 검토·반영 → 확정 → 7단계 → 결과물·내보내기, 계정 B 격리)를 통과했고, `account-isolation.cjs`·`w2-7/live-results.cjs`·모의 HTTP `verify-export.cjs`(내보내기 마법사 조작에 맞춰 수정)도 통과했다. `npm test`·`lint`·`build`·`bootJar`·`git diff --check` 통과, 실제 외부 AI 호출 0회.
- 실행하지 않은 것: 인증 도입 전 구조의 W1 `live-*.cjs`·`server-products/*`·`server-work/verify.cjs`·`management-layout/verify-flows.cjs`, 실제 BAZE 호출 스크립트, 백엔드 전체 `test`·`integrationTest`. 자세한 근거와 남은 위험은 `docs/verification/ui-7/README.md`.
