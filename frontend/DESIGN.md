# IEUM — AX Coaching Platform UI 설계

권장 저장 위치: `frontend/DESIGN.md`  
분석 기준일: 2026-11-14  
상태: 첨부 시안의 기술·디자인 분석 및 React 이식 설계. 실제 UI 구현 완료 문서가 아니다.

## 1. 문서 기준과 적용 범위

이 문서는 IEUM의 시각적 정체성을 유지하면서 AX Coaching Platform의 기존 기능·데이터 계약에 맞게 화면을 구현하기 위한 기준이다. API.md·ERD.md·AGENTS.md는 이번 작업에서 수정하지 않았다. GitHub에 커밋·push하거나 프론트 소스를 변경하지 않았다.

| 기준 | 확인한 원본 | 적용 방식 |
| --- | --- | --- |
| API | GitHub `main/backend/API.md`, blob `470d9bc456586e2c7ca273bbbfe437afddd08b11` | URL, DTO, 상태, 검증, 기능 범위의 기준 |
| ERD | GitHub `main/backend/ERD.md`, blob `008f697c9461938536196cbf24e01736872ab60d` | 저장 구조, 문서 버전, 도메인 관계의 기준 |
| 개발 규칙 | 제공 파일에서 찾은 AX Coaching Platform용 `AGENTS.md`, 2026-11-10 작성본 | React/JavaScript, CSS Modules, 작업 모드, 협업 규칙 적용 |
| UI 원본 | 첨부 `IEUM_프론트엔드.zip`의 `IEUM-frontend/` | 색상·폰트·로고·배치·컴포넌트 표현 참고 |
| 실제 프론트 | `frontend/package.json`, `vite.config.js`, `src/App.jsx`, `src/index.css` | React/Vite 초기 코드 및 프록시 확인 |
| 실제 백엔드 | `backend/build.gradle` | Java 21, Spring Boot 4.1.2, JPA, Flyway, MySQL 드라이버 확인 |

**AGENTS.md 출처 주의:** 확인 시점 GitHub main의 전체 파일 트리에는 AGENTS.md가 없고 루트 파일 조회도 404였다. 위 개발 규칙은 별도로 확인한 AX 프로젝트용 파일을 사용했다. 사용자가 방금 추가한 프로젝트 파일과 이 11월 10일 작성본의 동일성은 확인하지 못했다. 실제 구현자는 로컬 루트의 최신 AGENTS.md를 먼저 읽고 차이가 있으면 이 문서의 해당 구현 지침을 재검토한다. 현재 문서는 확인 가능한 파일을 기준으로 작성한 설계다.

기능 계약과 첨부 화면이 다르면 **화면을 현재 계약에 맞춘다.** 디자인을 재현하려고 API/ERD에 없는 테이블·필드·엔드포인트를 만들지 않는다. 별도 기능 확장이 필요하면 먼저 요구사항 변경으로 구분한다.

## 2. 기술 구성 분석

### 2.1 결론

첨부 파일과 대상 프로젝트는 JavaScript·HTML·CSS라는 웹 기반 기술을 공유하지만 **프론트 구현 방식은 같지 않다.** 첨부는 Vanilla JavaScript 정적 시연이고 대상은 React + Vite 앱이다. 따라서 디자인·정적 자산은 재사용하고, 화면 렌더링·상태 관리·이벤트·저장 코드는 React와 API 계약에 맞게 재구성한다.

| 항목 | 첨부 IEUM | AX 저장소 | 판단 |
| --- | --- | --- | --- |
| 언어 | JavaScript | JavaScript, JSX | 언어 기반 호환. TypeScript 전환 불필요 |
| UI | HTML 문자열, `innerHTML`, 직접 DOM 조작 | React `App.jsx`와 `main.jsx` | React 컴포넌트로 이식 필요 |
| 실행 | 정적 서버 또는 독립 HTML 열기 | npm/Vite 개발 서버·빌드 | 실행 구조 다름 |
| 패키지 | ZIP에 package.json·npm 잠금 파일 없음 | react/react-dom `^19.3.1`, vite `^8.3.5` 선언 | 정확한 설치 버전은 잠금 파일 기준 |
| 스타일 | 단일 app.css, 전역 클래스, 미디어 쿼리 | 현재 전역 CSS; 신규 화면은 AGENTS에 따라 CSS Modules | 토큰은 공통화, 화면별 클래스 분리 |
| 상태 | 전역 D/U 객체, 직접 변경 | React 상태·props·hooks로 구성 예정 | 객체 직접 변경·전역 이벤트 위임 복사 금지 |
| 이동 | hash와 자체 화면 분기 | Router 미설치 | 라우팅을 신규 설계해야 함 |
| 저장 | localStorage `ieum-project-ia-v3` | Spring API → MySQL | 서버 저장으로 교체 |
| AI | 미연결, 예시·규칙 기반 처리 | 서버의 비동기 ai_job 계약 | 실제 생성은 백엔드 연결 필요 |
| 백엔드 | 없음 | Java/Spring Boot/JPA/Flyway/MySQL | 첨부가 백엔드 스택과 같다고 평가할 대상은 없음 |
| 로고 | SVG 문자열과 SVG 파일 | 현재 Vite/React 예시 자산 | SVG 자산은 직접 재사용 가능 |

`app.js`에는 이미지 내보내기를 위한 `fetch(src)`가 있다. 이것을 업무 API나 AI 서버 연동으로 해석하지 않는다. 첨부 실행 안내에도 AI·로그인·외부 채널·서버 미연결이라고 명시되어 있다.

### 2.2 검토한 파일과 역할

| 파일 | 역할 | 이식 처리 |
| --- | --- | --- |
| index.html | `#app`, 오버레이·토스트 루트, 일반 script 순차 로딩 | 기존 Vite index.html과 React 진입점을 유지 |
| app.js | 전체 화면·hash 이동·폼·편집·내보내기·브라우저 저장 | 화면/도메인별 React 코드로 다시 구성 |
| app.css | 색상·폰트·레이아웃·반응형·후반 덮어쓰기 규칙 | 최종 적용 규칙을 추려 토큰/CSS Modules로 분리 |
| brand.js | `BRAND_LOCKUP`, 아이콘 SVG 데이터 | 전체 로고 추출 또는 JSX 변환 |
| chat-panel.js | 일정 입력·자료 검색 보조 채팅 | 현재 기능 범위에서 제외 |
| calendar-input.js | 규칙 기반 자연어 일정 파싱 | 현재 기능 범위에서 제외 |
| calendar-data.js | 달력 표시 보조 데이터 | 현재 기능 범위에서 제외 |
| IEUM_IA_v3.html | 스타일·스크립트·자산을 담은 독립 시연본 | 참고용으로 보관. React 앱 진입점으로 사용하지 않음 |
| assets/mark.svg | 심볼만 있는 로고 | 작은 공간·파비콘 후보 |
| assets/ieum-horizon.ttf | Horizon 폰트 | 필요한 짧은 장식 문구에 한정 |
| assets/suite-variable.ttf | SUITE 가변 폰트 | 본문·입력·메뉴에 사용 |
| assets/*.jpg | 가상 공방/상품 예시 사진 | 실제 사용자 상품으로 자동 등록하지 않음 |

분석 범위는 기술 구성, 화면 구조, 시각 스타일, 로고, 저장 방식 및 계약 충돌 지점이다. 모든 이벤트 분기·내보내기 알고리즘에 대한 전수 코드 감사나 브라우저 실행 검증은 수행하지 않았다.

## 3. 제품 범위와 화면 대응

서비스는 공방 한 곳·창작자 한 명의 전용 사용을 전제한다. 프로필은 회원 계정이 아니다. 가입·로그인·로그아웃·사용자 전환을 만들지 않는다.

### 3.1 첨부 화면에서 가져올 것과 제외할 것

| 첨부 표현/기능 | AX에서의 처리 | 근거 |
| --- | --- | --- |
| 사이드바·공방 이름·홈 카드 | 시각 구조 재사용 | 기존 프로필·상품·글 조회로 구성 |
| 새 작업 시작 | 상품 소개글 / 펀딩글 선택으로 축소 | PRODUCT_DESCRIPTION, FUNDING_STORY |
| 상품·공방 정보 입력 | 필드명·검증을 DTO에 맞춰 재구성 | BR-01/02, SP-01 |
| 쌓인 정보 | 상품 중심 목록, 선택 상품의 사진·근거·글 | 범용 파일 보관함 API는 없음 |
| 설명 글 편집·기록 | 현재 글 / 확정본 / 버전 이력 UI로 재구성 | content_document, content_revision |
| 검토·보완 안내 | 진단 결과 및 글 검토 제안으로 구현 | AC-01/02 |
| 펀딩 콘텐츠 | 준비안·리워드·점검·펀딩글 | FD-01, WR-01 |
| 전체 일정·자연어 일정·외부 캘린더 | 현재 구현 제외, 주 메뉴에서 숨김 | 현 API/ERD에 일정 기능 없음 |
| 이음과 대화 | 현재 구현 제외 | 자유 대화 API·대화 저장 모델 없음 |
| 홍보 이미지·제작물 캔버스·템플릿 편집 | 현재 구현 제외 | MK-03 제외; 시각 편집 데이터 계약도 없음 |
| 납품 제안·지원사업·IR | 현재 구현 제외 | 허용 documentType 아님 |
| 계정·외부 채널 연결·사용량 | 프로필 설정만 제공 | 인증/OAuth/사용량 대시보드 API 없음 |
| PNG/SVG/PDF 제작물 내보내기 | 현재 구현 제외 | WR-04는 확정 글 복사/TXT에 한정 |
| 휴지통·복원·백업 가져오기 | 그대로 이식하지 않음 | 기존 숨김·삭제 API만 제공, 범용 복원 계약 없음 |
| SNS 주제·캡션 | 후속 Should 단계 | MK-01/02 |
| 고객 반응 | 후속 Could 단계 | MK-04 |

상품 사진 업로드는 이미지 생성 기능이 아니므로 Must에 포함한다. 브랜드 정적 SVG는 앱 자산이며, 상품 사진 업로드에서 SVG를 금지하는 규칙과는 별개다.

### 3.2 화면 구성 제안

아래는 새로 제안하는 프론트 화면 경로다. API 경로가 아니며 현재 구현되어 있다는 뜻이 아니다. React Router는 미설치이므로 실제 다중 화면 개발에서 의존성·잠금 파일 변경을 포함해 도입하거나, 명시적으로 선택한 경량 라우팅으로 구현한다.

| 화면 경로 제안 | 화면 | 주요 내용 | API ID |
| --- | --- | --- | --- |
| `/` | 홈 | 새 소개글 시작, 공방 입력 상태, 상품으로 이동 | PF-01, BR-01, PD-01 |
| `/profile` | 공방·브랜드 | 프로필, 말투, 피할 표현, 타이틀·역사 근거 | PF-01/02, BR-01~03 |
| `/products` | 상품 목록 | 검색, 페이지 이동, 등록, 숨김 필터 | PD-01/02 |
| `/products/:productId` | 상품 상세 | 기본 정보·사진·근거·확인 상태 | PD-03~06, IM-01~05, EV-01~05 |
| `/products/:productId/documents` | 글 목록 | 상품 소개글/펀딩글, 문서 만들기 | WR-01/02 |
| `/documents/:documentId` | 글 작업실 | 생성, 직접 수정, 검토, 확정, 버전 이력 | WR-03~10, RV-01~05, AI-01 |
| `/products/:productId/diagnoses` | 정보 진단 | 실행, 우선순위별 부족 정보, 이력 | DG-01~03, AI-01 |
| `/products/:productId/funding-plans` | 펀딩 준비안 목록 | 생성·목록·선택 | FD-01/02 |
| `/funding-plans/:planId` | 펀딩 준비 | 리워드, 배송, 목표, 점검, 펀딩글 시작 | FD-03~13, WR-01, AI-01 |

위 API ID에는 모두 `EP-` 접두어가 붙는다. 정확한 요청·응답은 API.md 해당 절을 따른다.

주 메뉴는 **홈 / 상품·글 / 펀딩 준비 / 공방·브랜드**를 제안한다. 펀딩 준비 진입 시 상품을 먼저 선택하게 하면 기존 상품별 준비안 목록 API를 사용할 수 있다. 진단은 상품 상세의 보완 버튼, 글 검토는 글 작업실 내부로 배치한다. 전역 문서 검색·전체 최근 글 대시보드 API는 없으므로 있다고 가정하지 않는다. 첫 홈은 상품 기반 진입과 선택 상품의 글 목록으로 구성하고 전역 집계를 요구하지 않는다.

## 4. 시각 디자인 기준

### 4.1 방향과 색상

차가운 회백색 배경, 밝은 카드, 짙은 회색 텍스트, 얇은 경계선과 여백을 사용한다. 장식보다 작업 단계·저장 상태·확인할 정보를 쉽게 구분하는 데 집중한다. 아래는 첨부 app.css에서 확인한 값이다.

| 토큰 | 값 | 용도 |
| --- | --- | --- |
| `--ink` | `#13161B` | 강조 텍스트·로고 |
| `--text` | `#23272C` | 본문·주요 버튼 |
| `--muted` | `#6C7177` | 보조 안내 |
| `--line` | `#D8DDE4` | 카드·입력 경계 |
| `--bg` | `#E8EDF4` | 전체 배경 |
| `--paper` | `#FAFCFF` | 카드·입력 면 |
| `--blue` | `#275D92` | 긍정/정보 상태 |
| `--orange` | `#A44B20` | 확인·주의 상태 |
| 사이드바 배경 | `#F2F7FC` | 내비게이션 |
| 주요 카드/hover | `#34383E` | 어두운 강조 면 |
| 패널 반경 | 16px, 모바일 14px | 카드 |
| 컨트롤 반경 | 8px | 버튼·입력 등 |

app.css 앞부분의 각진 스타일만 복사하지 않는다. 후반 `Softer bento surfaces` 규칙이 카드·컨트롤 반경을 덮어쓴다. 반응형 규칙도 여러 번 등장하므로 최종 cascade를 기준으로 정리한다.

원본과 같은 밝은 테마를 기본으로 한다. 현재 Vite 예제 index.css의 `color-scheme: light dark`, 시스템 다크 모드 규칙, `#root`의 1126px 폭·중앙 정렬은 공통 기반 정비 시 제거/조정해야 한다. 이 문서 작성 단계에서는 실제 CSS를 변경하지 않았다.

### 4.2 글꼴·배치

| 요소 | 기준 |
| --- | --- |
| 기본 글꼴 | SUITE, Arial, sans-serif; font-display: swap |
| 본문 | 원본 14px/1.6. 주요 입력은 가독성을 고려해 16px 권장 |
| 제목 | 원본 h1 34px, h2 21px, h3 16px; 모바일 h1 28px |
| 본문 너비 | 원본 main 최대 1600px |
| 데스크톱 사이드바 | 224px; 1250px 이하 196px |
| 주 영역 여백 | 32px 40px 64px; 중간 화면 28px; 모바일 24px 20px 48px |
| 카드 간격 | 보통 20px, 중간 16px, 큰 화면 24px |
| 패널 내부 | 기본 24px |
| 버튼 | 기본 최소 높이 40px. 모바일 핵심 터치 영역은 44px 이상 권장 |
| 입력 | 실제 label 제공, 오류·안내를 입력 가까이에 배치 |
| 그림 | 상품 썸네일 object-fit: cover; 원본 비율 보기 별도 가능 |

원본 반응형 분기 1250 / 1000 / 760px를 참고한다. 1000px 이하에서 편집·보조 패널은 위아래로 배치하고, 760px 이하에서 사이드바는 메뉴 버튼으로 연다. 모바일 메뉴의 최종 원본 top 값은 후반 규칙의 60px이며 앞부분 72px만 그대로 복사하지 않는다.

원본의 10~12px 보조 글자까지 무조건 복제하지 않는다. 중요한 저장 결과·오류·버튼은 읽기 쉬운 크기로 보완한다. 실제 색 대비·확대 화면·키보드 탐색은 구현 후 검증한다.

### 4.3 공통 UI

- `AppLayout`: 사이드바, 모바일 메뉴, 본문 영역. 기존에 존재한다고 가정하지 않고 기반 작업에서 생성한다.
- `BrandLogo`: 원본 전체 SVG 로고와 홈 이동.
- `PageHeader`, `Panel`, `Button`, `FormField`, `StatusBadge`: 제목·행동·필드·상태 표현 통일.
- `EmptyState`, `ErrorNotice`, `SaveStatus`, `ConfirmDialog`: 빈 데이터와 실패를 성공 화면과 구분.
- `AiJobStatus`: 대기/처리/완료/실패 표현. AI 응답 본문을 이 컴포넌트가 임의 생성하지 않음.
- `RevisionHistory`, `ReviewSuggestionCard`, `SourceChangedNotice`: 원문과 변경 출처를 명확히 표시.

아이콘만 있는 버튼은 accessible name을 제공한다. 현재 메뉴에는 aria-current, 비동기 결과에는 적절한 aria-live를 사용한다. 모달은 진입 포커스·포커스 순환·Escape·닫은 뒤 원위치 복귀를 구현하고, 색상만으로 상태를 구분하지 않는다.

## 5. 핵심 화면 동작

### 5.1 공방·브랜드와 상품

프로필은 creatorName, workshopName, region 등 API의 ProfilePatch 필드를 사용한다. 공방명은 프로필에만 저장한다. 브랜드 폼의 말투·피할 표현은 desiredTone, forbiddenExpressions로 전달하며, 원본의 임의 D.shop/D.tone 구조를 전송하지 않는다.

명장 타이틀 확인과 공방 역사 확인은 별도 계약이다. 타이틀은 전용 확인 API를 사용하고 역사 입력은 BrandPatch의 historyConfirmed 등 조건을 따른다. AI가 확인 완료를 대신 결정하지 않는다.

상품 폼은 name, material, sizeDescription, price, productionMethod, features, description, careInstructions에 맞춘다. 원본 `facts.set`, `rights`, `rev`를 임의 DTO 필드로 보내지 않는다. 특히 사진 사용 권리와 상품 사실 확인을 같은 상태로 취급하지 않는다. 사용 권리 저장 필드는 현 API에 없으므로 별도 저장 기능으로 만들지 않는다.

상품 사진은 한 번에 한 개, 5 MiB 이하, 상품당 10개, JPEG/PNG/WebP를 허용한다. 클라이언트 검사는 안내용이며 최종 판단은 서버가 한다. 업로드에는 expectedProductVersion을 보내고 응답의 새 부모 version을 반영한다. 사진·근거 변경 후 상품 확인이 초기화되는 것도 화면에 반영한다. 저장된 사진은 서버 imageUrl을 사용하고 base64를 브라우저 영구 저장소에 쌓지 않는다.

### 5.2 글 작업실

상품 소개글의 사용자 흐름은 **상품 선택 → 저장된 정보 확인 → AI 초안 생성 → 편집·저장 → 검토 → 최종 확정**이다. 원본의 콘셉트·디자인 캔버스 단계를 필수 과정으로 넣지 않는다.

1. 공방·브랜드·상품을 조회하고 누락 정보의 입력 화면으로 연결한다.
2. POST `/api/products/{productId}/documents`에 documentType을 보내 문서를 만든다. 이 단계는 AI 실행이 아니다.
3. POST `/api/documents/{documentId}/generations`에 expectedVersion, expectedCurrentRevisionId, additionalInstruction과 Idempotency-Key를 보낸다.
4. 202는 접수 상태다. statusUrl을 pollAfterMs에 따라 조회한다. 진행 중 기본 간격은 2000ms이다.
5. SUCCEEDED에서 결과와 문서 상세를 재조회한다. currentRevision과 생성 결과가 같은지 확인한다.
6. 늦은 생성 결과가 현재 글로 자동 선택되지 않았으면 덮어쓰지 않고 별도 결과로 보여준다. 사용자가 선택할 때만 WR-09 계약으로 현재 글을 변경한다.
7. 직접 수정은 WR-08로 새 revision을 저장한다. 현재 글이 없는 EMPTY 상태에서는 수동 revision 저장이 거절되므로 먼저 초안 생성 흐름을 제공한다.
8. 검토는 저장된 현재 contentRevisionId를 기준으로 요청한다. 미저장 본문을 검토 API에 임의 전달하지 않는다.
9. 확정은 WR-10으로 현재 버전을 지정해 수행한다. 화면의 체크 아이콘이나 단계 완료만으로 확정하지 않는다.

| 서버 문서 상태 | 사용자 표시 | 동작 |
| --- | --- | --- |
| EMPTY | 아직 생성한 글이 없어요 | 생성 또는 실패 작업 재시도; 기존 빈 문서 재사용 |
| DRAFT | 작성 중 | 저장·검토·확정 |
| CONFIRMED | 확정본 | 읽기, 새 수정본 작성; Should 구현 시 복사/TXT |
| DRAFT_WITH_CONFIRMED_VERSION | 새 초안 작성 중 · 이전 확정본 있음 | 현재 초안과 확정본을 구분해서 조회 |

버전 번호가 가장 크다고 현재 글로 판단하지 않는다. currentRevision/confirmedRevision 포인터 및 응답 state를 사용한다. 과거 확정본은 수정하지 않으며, 수정 후 새 초안이 생겨도 이전 확정본을 유지한다.

편집 기본은 평문 textarea이다. 미리보기는 React 텍스트 노드와 `white-space: pre-wrap`으로 줄바꿈을 유지한다. AI·사용자 본문을 innerHTML 또는 dangerouslySetInnerHTML로 삽입하지 않는다.

원본의 700ms localStorage 자동 저장은 그대로 이식하지 않는다. 첫 구현은 명시적인 저장 버튼으로 새 revision 생성 시점을 분명히 하고, 수정된 입력은 로컬 React 상태에 유지한다. 미저장 상태에서 화면을 떠나려 할 때 저장/이동 취소를 안내한다.

### 5.3 진단·검토

- 진단은 PROFILE / BRAND / PRODUCT / EVIDENCE와 HIGH / MEDIUM / LOW를 읽기 쉬운 한국어로 표시한다.
- 검토 제안은 최대 3개이며 원문·수정 이유·대체 문장을 함께 보여준다. 0개도 정상 결과다.
- 제안 반영은 서버 API를 통해 새 revision 하나를 만든다. 프론트에서 문자열 치환 결과만 저장하지 않는다.
- 원문 위치는 UTF-16 범위이므로 이모지가 포함된 문장도 자의적으로 바꾸지 않는다. 화면 하이라이트 역시 서버 범위를 따른다.
- 미저장 수정이 있거나 검토 기준/원문이 바뀌면 먼저 저장·재검토한다. sourceChanged 또는 isCurrentRevision을 확인한다.
- 보류는 본문 변경이 아니다. 일부 제안을 반영한 뒤 이전 검토의 나머지를 새 본문에 자동 적용하지 않는다.

### 5.4 펀딩 준비

준비안·리워드·배송 예정일·목표 금액을 저장하고, 점검 결과와 보완 상태를 분리한다. 미입력 상태도 명세가 허용하는 범위에서 저장 가능하며, 화면에서 모든 항목을 일괄 필수로 막지 않는다.

checkResult의 PASS/MISSING/NEEDS_VERIFICATION은 점검 결과다. 사용자가 MARKED_DONE을 선택해도 PASS로 바꾸지 않는다. 최신 점검 결과만 보완 상태를 수정하며 과거 이력은 읽기 전용이다. 펀딩글 생성에는 같은 상품의 fundingPlanId를 연결한다.

### 5.5 후속 기능

Should 구현을 요청받은 경우에만 확정 버전 복사/TXT 내보내기와 SNS 기능을 구현한다. 복사는 확정 버전 조회 결과를 클립보드에 쓰고 실제 성공 후 안내한다. TXT는 WR-11을 사용한다. 자동 게시나 PNG/PDF 출력으로 확대하지 않는다.

SNS는 확정 상품 소개글과 선택 주제를 연결한다. 고객 반응 Could 단계에서는 문의 수 null과 0을 구분하고 수동 기록·AI 분류·서버 집계만 사용한다. 외부 채널 수집 기능을 추정해 만들지 않는다.

## 6. API 연결·화면 상태 규칙

### 6.1 공통 계약

- 모든 요청은 `/api` 상대 경로. Vite의 기존 127.0.0.1:8080 프록시를 사용하고 `/api/v1`을 추가하지 않는다.
- 기본 HTTP 도구는 fetch. Axios·React Query가 이미 설치되었다고 가정하지 않는다.
- 성공 JSON은 data/meta, 오류는 error/meta를 읽는다. 이미지·TXT 파일 응답에는 JSON 파서를 사용하지 않는다.
- ID, version, 금액은 10진 문자열로 유지한다. 입력 금액을 Number로 바꾸지 않고 문자열 검증/표시를 사용한다. 표시를 위한 구분자도 전송값과 분리한다.
- PATCH에서 생략은 유지, nullable 필드 null은 비우기다. 폼 전체를 무조건 펼쳐 읽기 전용 필드까지 보내지 않는다.
- 목록에는 서버 페이지/검색 계약을 사용한다. 임의 sort 쿼리를 추가하거나 현재 페이지를 전체 데이터처럼 집계하지 않는다.
- 날짜는 YYYY-MM-DD 그대로 유지, 시각은 Asia/Seoul로 표시한다.
- 자식 변경 응답이 반환하는 부모 version과 확인 상태도 함께 갱신한다.

### 6.2 상태와 오류

| 상태 | 화면 동작 |
| --- | --- |
| 최초 로딩 | 작업 영역 로딩 표시; 데이터 없음으로 오인시키지 않음 |
| 빈 데이터 | 이유와 다음 행동: 상품 등록/글 생성 |
| 수정됨 | 미저장 변경 표시 |
| 저장 중 | 중복 클릭 방지; 입력 내용 유지 |
| 저장 성공 | 서버 성공 응답 후 저장됨 표시 |
| 네트워크 실패 | 입력 보존, 재조회·재시도 안내. 결과가 불명확한 일반 POST 무조건 재전송 금지 |
| 400/422 | error.message와 fieldErrors를 폼에 연결 |
| 409 | 입력 보존, 최신 데이터 비교/재조회 후 재작업. 강제 덮어쓰기 금지 |
| 413/415 | 허용 크기/형식 안내 및 파일 재선택 |
| 429 | Retry-After에 따라 대기 안내 |
| 503 | 미설정/일시 장애를 구분. 더미 결과로 대체하지 않음 |
| AI FAILED | HTTP 조회 성공과 작업 실패를 구분하고 이전 글 유지 |

AI 네트워크 재전송에는 동일 Idempotency-Key와 동일 요청을 사용한다. 사용자가 실패 후 새로 생성하면 최신 버전과 새 키를 사용한다. 화면 이탈·언마운트 시 타이머/진행 중 조회를 정리한다. 이것은 서버 작업 취소가 아니며 취소 버튼을 임의로 만들지 않는다. result.url은 같은 서버의 `/api/` 경로인지 확인한다.

업무 데이터의 기준은 서버다. localStorage를 DB 저장이나 사용자 식별 수단으로 사용하지 않는다. UI 모드/접힌 메뉴 같은 설정을 별도 저장하더라도 상품·글 영속 저장과 명확히 구분한다. 프로토타입 예시 데이터와 이전 브라우저 저장값은 실제 데이터로 자동 이관하지 않는다.

## 7. 로고 적용 방법

### 7.1 실제 로고의 위치

사이드바 로고는 app.js의 shell()이 삽입하는 **brand.js의 BRAND_LOCKUP**이다. `viewBox="0 0 660 150"`인 SVG 안에 심볼과 글자 모양의 path가 들어 있다. `<text>`가 없으므로 전체 로고 표시는 Horizon 폰트가 없어도 가능하다.

`assets/mark.svg`는 심볼만 담고 있으며 viewBox는 `100 146 168 114`다. 이 파일만 복사하면 IEUM 글자가 포함된 전체 로고를 재현할 수 없다. IEUM 글자를 일반 폰트로 새로 입력하거나 이미지를 캡처할 필요도 없다.

### 7.2 권장: 전체 SVG를 React 컴포넌트로 변환

1. brand.js의 BRAND_LOCKUP 문자열을 JSON 문자열로 해제하여 `<svg>...</svg>` 원문을 얻는다. brand.js 전체를 React 페이지에 script로 로딩하지 않는다.
2. 원본 viewBox, path, polygon, transform을 보존한다.
3. `class`는 `className`, `fill-rule`은 `fillRule` 등 필요한 SVG 속성만 JSX 표기로 바꾼다. `aria-*`는 그대로 둔다.
4. `BrandLogo.jsx`에서 정적 JSX로 렌더링하고 `fill="currentColor"`를 유지한다. 로고 바깥 홈 링크에 `aria-label="IEUM 홈"`을 준다.
5. 페이지별 로고 중복 구현 없이 AppLayout에서 재사용한다.

이 방식은 부모 CSS의 color로 로고 색을 조절할 수 있고 원형의 벡터 선명도를 유지한다. 브랜드 정적 도형을 JSX로 옮기는 것이며, 임의 사용자 입력을 HTML로 주입하는 방식은 사용하지 않는다.

### 7.3 간단한 대안: SVG 파일로 추출하여 import

추출한 전체 SVG를 `frontend/src/assets/brand/ieum-lockup.svg`에 둔다. 원본의 currentColor는 `<img>` 바깥 요소 색을 상속하지 않으므로, 이 방식에서는 SVG 내부 fill을 원하는 고정색 `#13161B`로 정한다. 접근성 표시는 img의 alt 또는 바깥 링크에서 제공한다.

```jsx
// frontend/src/components/brand/BrandLogo.jsx — 적용 예시
import logoUrl from '../../assets/brand/ieum-lockup.svg'
import styles from './BrandLogo.module.css'

export default function BrandLogo() {
  return (
    <a href="/" className={styles.link} aria-label="IEUM 홈">
      <img src={logoUrl} className={styles.logo} alt="" />
    </a>
  )
}
```

```css
/* BrandLogo.module.css */
.link { display: inline-flex; align-items: center; }
.logo { display: block; width: 176px; height: auto; }
@media (max-width: 1250px) {
  .logo { width: 158px; }
}
```

이는 독립 예시이며 라우터 도입 후에는 앱의 실제 홈 링크 컴포넌트로 대체한다. 원본 CSS의 로고 박스는 176×44px이지만 SVG 고유 비율은 660:150이다. 파일 방식에서는 width+height:auto로 비율을 유지하고 필요하면 부모에 44px 높이를 부여해 정렬한다.

### 7.4 심볼·파비콘·폰트

- 작은 메뉴/모바일 심볼에는 mark.svg를 사용한다. 전체 로고와 별도 파일로 관리한다.
- 파비콘을 바꾸려면 mark.svg를 `frontend/public/ieum-mark.svg`로 복사하고 내부 fill을 명시한 다음 frontend/index.html의 기존 favicon 링크를 교체한다. 작은 아이콘용 여백/비율은 실제 탭에서 확인한다.
- SUITE와 Horizon은 `frontend/src/assets/fonts/`로 옮기고 공통 CSS에서 상대 URL로 선언할 수 있다. 전체 SVG 로고만 적용할 때 폰트 복사는 필수가 아니다.
- ZIP에는 별도 라이선스 문서가 없다. 디자인 제공자의 로고·폰트·예시 사진 사용 범위를 배포 전 확인하며, 사진을 실상품 근거로 사용하지 않는다.

로고 적용에 백엔드·DB·API 수정은 필요 없다. 이번 작업은 적용 방법 제시이며 실제 저장소 로고를 교체하지 않았다.

## 8. React 이식 구조와 순서

### 8.1 구조 제안

아래는 향후 생성할 파일의 역할 제안이다. 현재 저장소에 이미 존재한다는 뜻이 아니며 한 번에 모든 파일을 만들 필요는 없다.

| 경로 | 역할 |
| --- | --- |
| `frontend/DESIGN.md` | 이 문서 |
| `frontend/src/App.jsx` | 화면 연결, 기존 진입점 유지 |
| `frontend/src/components/layout/` | 공통 사이드바/모바일 메뉴/본문 |
| `frontend/src/components/brand/` | 전체 로고/심볼 |
| `frontend/src/components/common/` | 반복 사용이 확인된 공통 UI |
| `frontend/src/pages/profile/`, `product/`, `writing/`, `coaching/`, `funding/` | 실제 요청된 화면과 CSS Modules |
| `frontend/src/api/` | 공통 fetch와 도메인별 API 호출 |
| `frontend/src/hooks/` | AI 폴링 등 반복되는 동작 |
| `frontend/src/assets/brand/`, `fonts/` | 정적 브랜드 자산 |
| `frontend/src/styles/tokens.css` | 색상·간격·기본 타이포 토큰 |

규모가 작을 때 불필요한 전역 상태 라이브러리는 추가하지 않는다. React state는 입력·선택·열림 상태를, API 응답은 서버 데이터 상태를 담당한다. 기존 구조가 생기면 이 제안보다 기존 규칙을 우선 재사용한다.

### 8.2 단계별 작업

1. **공통 기반:** 기존 Vite 예시 스타일 정리, IEUM 로고·폰트·토큰·Layout 도입. 이 단계의 App.jsx/index.css 변경은 명시적으로 함께 다룬다.
2. **프로필·상품:** 입력·사진·근거·확인·저장·재조회. 이후 AI가 사용할 실제 데이터를 준비한다.
3. **첫 완성 흐름:** 상품 소개글 생성 → 수정 → 확정 → 재접속 조회. 문서/current/confirmed 상태를 끝까지 연결한다.
4. **진단·검토:** 정보 보완과 검토 제안 반영, 충돌 및 원본 변경 처리.
5. **펀딩:** 준비안·리워드·점검·펀딩글 연결.
6. **후속 요청:** Should, 이후 Could. 마케팅은 1차 필수 경로에 넣지 않는다.

UI 시안 작업에서는 모의 저장·AI임을 표시하고 실제 호출을 하지 않는다. API 연결 작업에서는 더미 값을 실제 요청으로 교체한다. 원본 app.js를 iframe으로 감싸거나 innerHTML로 React 안에 통째로 넣는 것은 최종 통합 방식으로 사용하지 않는다.

## 9. 완료 기준과 검증

이번 문서 작업에서 수행한 검증은 ZIP 파일 목록·진입점·관련 코드 확인, GitHub 기술 설정과 API/ERD 대조, 확인 가능한 AGENTS.md 규칙 적용, SVG 구조·원본 CSS 값 확인이다. 실제 앱 실행·브라우저 시각 검사·React 빌드·백엔드 테스트는 수행하지 않았다.

아래는 **향후 구현 완료 판단 기준**이며 이번 작업에서 통과했다는 뜻이 아니다.

| 검증 | 기대 결과 |
| --- | --- |
| 로고 | 원본 전체 로고/심볼 구분, 형태·비율 유지, 홈 링크 이름 제공 |
| 화면 | 1440/1024/768/390px에서 메뉴·폼·작업실 사용 가능, 불필요한 가로 스크롤 없음 |
| 글꼴 | SUITE 로딩 확인, 실패 시 대체 글꼴, 전체 로고는 폰트 없이도 표시 |
| 범위 | 일정·채팅·캔버스·외부 자동 게시가 실제 기능으로 노출되지 않음 |
| 저장 | API 성공 후 표시, 새로고침·재접속 후 동일 내용 조회 |
| 숫자 | 긴 ID/version/금액 문자열 정밀도 유지 |
| AI | 접수와 완료 구분, 실패 시 기존 글 보존, 중복 키 재시도와 새 생성 구분 |
| 버전 | 현재 글과 확정본 분리, 생성 중 수정 시 덮어쓰기 없음 |
| 충돌 | 두 탭 저장 시 409 안내, 로컬 입력 보존 |
| 검토 | 저장된 원문 대상, 최대 3개, 변경된 기준은 재검토 |
| 펀딩 | 보완 완료와 PASS 분리, 과거 점검 읽기 전용 |
| 접근성 | 키보드·초점·모달·상태 안내·대비 확인 |
| 코드 | 해당 구현 후 `npm run lint`, `npm run build`; 현재 npm test는 없음 |

## 10. 원본 추적

- 저장소: https://github.com/godness999/ax-coaching-platform
- API: https://github.com/godness999/ax-coaching-platform/blob/main/backend/API.md
- ERD: https://github.com/godness999/ax-coaching-platform/blob/main/backend/ERD.md
- package.json: https://github.com/godness999/ax-coaching-platform/blob/main/frontend/package.json
- Vite 설정: https://github.com/godness999/ax-coaching-platform/blob/main/frontend/vite.config.js
- AGENTS 원본 식별: `AGENTS.md`, 2026-11-10 작성, 16,684 bytes, `libfile_1d71f28ea3d0819197983c62f1a53488`.
- 첨부 app.js SHA-256: `0978cdd16f71370257a11b15df430ed1c7352e1ed40fb90f489cd73edf8a551d`.
- 첨부 app.css SHA-256: `91c46fcbe13449aeebc7931cedcc8b85e5f94b1384eddf0bb00cb85d02635a19`.
- 첨부 brand.js SHA-256: `6d1d46e514a11efdc529f6a38899aae492a870c57ec0a7b79c03fc5388bef033`.

원본 ZIP과 기준 문서를 보존하고, 실제 구현 시 변경되는 화면만 이 문서와 대조한다. API/ERD/AGENTS를 자동 수정해 이 문서에 맞추지 않는다.
