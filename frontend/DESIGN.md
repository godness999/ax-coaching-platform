# DEPTH 화면과 동작의 React 구현 기준

## 기준 자료

사용자 확정 요구사항 → 2026-11-19 첨부본 → 기존 문서 순으로 적용한다. 원본 파일명은 `DEPTH_latest.zip`, SHA-256은 `156789e462dcc6fb193fd6fa27045ab99db65415d0890bedb4e48f260fc720ed`다. 비교한 React 코드는 `origin/develop`의 `859e20d38d7806076d63f522c00f5ed190193237`이다. 아래 비교는 소스 정적 분석이며 이번 개정에서 앱을 실행하지 않았다. 단, `/work` 제작 첫 화면은 `0976a4e55c1053c8f4358b704545898f5d80fabb` 위의 구현을 원본 `management.html`의 최종 `/work`와 같은 뷰포트에서 실행해 비교했다. [원본 디렉터리](../docs/reference/depth-2026-11-19/) · [과거 v3.23 보관본](../docs/reference/depth-v3.23/)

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

`src/App.jsx`와 `src/app/navigation.js`에서 문답과 관리를 분리한다. 신규 방문은 소개로 보내고, 문답 모드에서는 마지막 위치와 query를 선행 조건에 맞춰 복원한다. 재개 위치를 해석할 수 없으면 소개를 연다. 미완료 상태의 관리 직접 접근은 가장 먼저 필요한 문답으로 보낸다. 완료 화면의 관리 진입 버튼과 완료 후 소개 화면의 ‘관리 화면으로’는 기본 관리 화면 `/work`(`navigation.js`의 `managementDefaultPath`)를 연다. 관리 모드로 루트에 재접속하면 유효한 마지막 관리 주소와 query를 복원하고(이미 저장된 `/home` 포함), 없거나 등록된 관리 경로가 아니거나 복구용 query가 붙어 있으면 `/work`를 연다. 완료 상태에서 `/home` 등 등록된 관리 주소를 직접 열면 그 화면을 그대로 보여주고, 미등록 주소는 404 안내를 유지한다.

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
| `src/components/layout/`, `src/components/common/`, `src/components/questions/` | 문답과 관리 Layout, 메뉴, 폼, 버튼, 상태 표시, 모달과 초점 복귀를 공유 |

인식 가능한 v1 기록은 첫 v2 저장 전에 기존 백업이 없을 때 `:v1-backup`으로 원문을 보존한다. `stages`가 객체인 v2는 필드별 정규화를 적용한다. 읽을 수 없는 기록과 미래 버전은 자동 쓰기를 막는다. 저장 실패 시 입력을 유지하고 화면에 시연용 저장 상태를 표시한다.

현재 관리 메뉴는 홈·브랜드·작업·성장·자산함이다. `HomePage`는 작가명, 확정 브랜드 버전, 대표 상품명을 문답 자료로 표시한다. `/work`의 `WorkPage`는 첨부본의 최종 제작 화면(`studio.js`가 `workListView`·`homeView`에 할당한 `studioWorkView`, `studio.css`·`workshop.css`의 최종 `.st-page`·`.st-work-*`)을 읽기 전용으로 옮겼다. 공방명·호칭, 대표 상품과 사진(검수한 원본 우선, IndexedDB), 최신 확정 브랜드 문서 버전, 확정한 컬러 팔레트, 상품 수, 확정 결과물 수를 문답 자료에서 읽는다. 진입·새로고침은 업무 데이터(단계 답변·후보·확정·상품·사진 메타데이터·정리 확인·결과)와 사진 원본을 바꾸지 않으며, 기존 관리 주소 기억에 따라 이동 상태 `managementPath`만 갱신될 수 있다. 확정 기록이 없으면 ‘확정본 없음’, 색 항목이 미확정이면 빈 견본을 표시한다. 제작 작업 저장·신규 작업 생성(`/work/new`)·작업 목록은 아직 없어 ‘만들던 자료’는 빈 상태이고 작업 만들기 버튼 세 개는 이유 문구와 함께 비활성이다. 기준 링크는 `/brand/document`(원본 `/brand` 보드 별칭)·`/assets/products`·`/work/exports`로 이동하며 대상 본문은 준비 중이다. 나머지 등록된 관리·상세 주소는 준비 중 본문이다. `/products`는 `/assets/products`, `/profile`은 `/brand/document?panel=profile`로 이동한다. `/funding`은 호환용 준비 중 화면이다.

`WorkPage` 본문의 배치·크기·글자·간격·모서리·그림자·배경·테두리와 반응형 경계(1199/860/600px)는 원본 계산값에 맞춰 `WorkPage.module.css`의 페이지 범위 변수로만 적용했다. 공통 토큰은 바꾸지 않았고 머리말은 `PageHeader`의 `className`으로 덮어쓴다. 의도적으로 남긴 차이는 다음과 같다. 기존 `AppLayout`(고정 사이드바·상단바·관리 안내·작업 하위 메뉴 ‘작업 목록’·페이지 여백과 배경)을 유지해 1024px 이상에서 본문 폭이 원본보다 좁다. 원본 사이드바 공방 항목의 작가 정보는 머리말에 ‘공방명 · 호칭’으로 표시한다. 사진이 없으면 칠보 팔찌 AI 콘셉트 이미지 대신 원본 상품 빈 사진(`.st-product-empty`) 구성으로 대표 상품명을 안내한다. 작업 만들기 버튼은 비활성 색이며 머리말 버튼 아래 이유 문구 때문에 600px 이하에서 본문이 22px 내려간다. 히어로 보조 문장과 빈 작업 목록 설명은 비활성 이유로 바꿨다. 보조 글자색(원본 `#77796f`·`#83867a`, 원본 배경에서도 대비 3.2~4.4:1)은 같은 색조에서 배경별 WCAG AA 4.5:1을 넘도록 조금 어둡게 했다.

## 첨부본 기준 변경 또는 신규 구현 필요

### 진입과 자료 분리

- `index.html`은 `depth-account:offline-questions-20261119`에서 읽고 없으면 `seed(false)`로 시작한다. hash가 없으면 미완료는 `questionResume()`, 완료는 `/work`다. 완료 버튼은 `/home`을 요청하지만 최종 `studio.js`가 두 주소를 같은 제작 화면에 연결한다.
- `management.html`은 `depth-account:management-demo-compact`에서 읽고 없으면 `seed(true)`로 예시를 만든다. 완료 판정을 강제로 통과시키고 기본 `/work`를 연다. 이 부트스트랩은 독립 시연용이다. 실제 문답 완료 시 HTML을 바꾸거나 데모를 병합하지 않는다.
- 기본 키 외에도 `account.js`는 공용 `depth-active-account`를 읽어 현재 상태를 교체한다. `workshop.js`도 활성 공방 스냅샷을 읽고 시작 시 다시 저장한다. 이 코드를 옮기면 기존 문답 대신 예시를 표시하거나 잘못된 공간에 변경을 쓸 수 있다. React는 단일 창작자의 기존 v2 기록·사진을 유지한다. 예시를 보여줄 경우 사용자 저장소와 읽기·쓰기 경로를 분리한다.
- React는 완료 후 첫 관리 화면과, 복원할 관리 주소가 없거나 유효하지 않을 때 제작 `/work`를 연다(구현됨). 유효한 저장 주소·query와 미완료 가드는 유지한다. 원본과 달리 `/home`은 관리 홈 화면으로 유지하며, 직접 접근과 이미 저장된 `/home` 복원은 제작 화면으로 바꾸지 않는다(사용자 확정 요구사항). 기존 문답 재개 규칙의 출처는 React의 데이터 보호·호환 동작이다.

### 관리 메뉴와 화면 대응

아래 주소는 원본 hash에서 화면 목적을 확인한 BrowserRouter 대응이다. 최상위 메뉴는 제작·발행·판매·기회와 공방 진입이다. 관리 대시보드와 한 과업에 집중하는 단계 화면을 구분한다.

| 진입 | 화면·주소 | 후속 React 동작 |
| --- | --- | --- |
| 제작 | `/work`, `/work/new`, `/work/library`, `/work/projects/:projectId` | 작성 중 작업 이어가기, 유형·상품·용도 선택, 후보 비교, 본문 편집, 검토·확정. ‘나중에 이어하기’는 해당 작업의 단계와 편집을 보존 |
| 상품과 결과물 | `/assets/products`, 상품·사진 상세, `/assets/results`, `/work/exports`, `/flow/export/:id` | 상품 기본값과 검수한 사진 참조, 확정 결과 선택 → 형식·규격 선택 → 미리보기·다운로드 또는 복사 |
| 발행 | `/work/publishing`, `/work/messages` 및 상세, `/work/approvals`, `/work/calendar` | 캘린더, 주제·매체·동의 수신자 선택, 초안 편집·승인 후 모의 게시·발송. 초안 변경 시 승인 버전을 다시 확인 |
| 판매 | `/growth/sales`, `/growth/report`, `/settings/channels` | 기간·채널별 판매와 고객의 말, 보고서 단계, 연결·수집 모의 상태. 기록 없는 공방에는 빈 상태 표시 |
| 기회 | `/growth/opportunities` 및 상세, `/growth/documents/new`, 문서 목록·상세 | 공고 자격·마감 확인 → 준비 작업 선택 → 사업계획서·제안 자료 작성·검토 |
| 공방 | `/workshop`, `/brand/document?edit=1`, `/brand/design`, `/brand/changes` | 공방명으로 표시하는 보드에서 컬러·서체·마크·응용 견본과 브랜드 문장 확인. 편집·이력·설정·도움으로 연결. 원본의 `/account`, `/brand`, 편집 없는 `/brand/document`는 보드 별칭 |
| 보조 기능 | `/settings/billing`, `/help/inquiries` 및 상세, 알림·프로필 패널 | 잔액·충전·문의는 모의 상태로 구분. 실제 인증, 계정·공방 전환과 새 공방 생성은 단일 공방 서비스에서 제외 |

원본은 상품 안에 사진·요청안·검수 상태를 두고, 브랜드 `layers`와 디자인 `items`에 본문·후보·선택·확정을 둔다. 제작 `projects`와 사업 `documents`의 상품 참조·편집 단계, 발행 `messages`의 승인 상태, 확정 `results`의 출처·버전은 수명이 다르다. React는 문답 확정값을 읽어 작업 초안을 만들고 확정 시 버전을 남긴다. 공방 기준을 수정할 때 과거 결과를 덮어쓰지 않는다. 파일 생성·복사·인쇄는 실제 브라우저 동작이다. AI 생성·합성, 판매 수집·게시·문자·결제는 예시 결과와 실패·재시도 UI까지만 구현한다.

### 공통 스타일과 반응형

- `css/base.css`의 브라운 `#635043`, 차콜 `#30302C`, 포레스트 `#000C00`, 세이지 `#818E88`, 흰색을 바탕으로 공통 텍스트·배경·테두리·상태 토큰을 대응한다. 공방이 고른 팔레트는 작품 견본에 적용하고 플랫폼 로고는 정적 자산을 사용한다. 첨부 TTF와 기존 SUITE 파일은 SHA-256이 같다.
- 문답은 상시 관리 메뉴 없이 한 번에 한 결정을 보여준다. 제작 등 집중 작업은 글쓰기·선택·검토 화면에 진행 상태와 고정 하단 이전·다음 행동을 둔다. 관리 본문은 대시보드 카드·목록, 공방은 견본 보드를 쓴다.
- 최종 `workshop.css`에서 1024px 이상은 화면 왼쪽 트리거의 hover·키보드 초점으로 사이드바를 연다. 그 미만은 하단 메뉴를 사용한다. 작은 화면에서 카드·후보가 재배치되고 고정 버튼이 본문을 가리지 않도록 한다. 키보드만으로 메뉴 열기·이동·모달 닫기·초점 복귀, 긴 한글과 200% 확대, reduced motion을 후속 화면별로 검증한다.
- React에서는 `src/styles/tokens.css`, `src/styles/fonts.css`, `src/index.css`와 페이지별 CSS Modules로 적용한다. 원본 CSS 전체 로드, 전역 함수 재정의, DOM 이벤트 위임·hash 라우팅을 이식하지 않는다.

## 정책·서버 계약 결정 필요

문답과 작업의 재개 범위, 후보별 편집·확정·과거 버전의 보존 단위, 사진 제한과 원본 수명, 주문·고객 반응의 출처, 발송 동의·승인과 외부 실행 실패 처리 정책은 실제 연동 전에 정한다. 브라우저 시연은 이 결정에 앞서 진행할 수 있다. [API 대응표](../backend/API.md#depth-impact) · [저장 구조 대응표](../backend/ERD.md#depth-storage)

첫 구현 단위인 `/work`의 **읽기 전용 제작 첫 화면**은 구현했다(`origin/develop` `0976a4e` 기준). 기존 완료 가드·재개·관리 주소 기억은 그대로이며 빈 기록·긴 이름, 원본과 같은 뷰포트의 시각 비교, 업무 데이터와 이동 상태를 나눈 저장 전후 비교를 브라우저에서 확인했다. 이어서 완료 후 기본 관리 진입 `/work`를 구현했다(`origin/develop` `73ccfca` 기준). 완료 버튼·복원 실패 기본값만 바꿨고 `/home` 라우트·메뉴·저장값은 유지하며, 신규·진행 중·완료 해제·손상·저장 실패 상태의 진입과 뒤로·앞으로 이동을 업무 데이터·사진 원본 전후 비교와 함께 브라우저에서 확인했다. 다음 단위는 제작 작업 저장 구조와 신규 작업 생성(`/work/new`, 작업 이어가기·목록)이다.
