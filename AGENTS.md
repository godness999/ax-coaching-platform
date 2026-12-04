# AX Coaching Platform 개발 지침

저장 위치: 프로젝트 루트 `AGENTS.md`  
사용자 로컬 루트: `C:\dev\project\ax-coaching-platform`  
개정 기준은 2026-11-20에 fetch한 `origin/develop` (`43cacd28690b71d4751cfda7da95091b91f77338`, 제작 작업 초안 생성·저장·재개 포함)과 그 위에 더한 관리 영역 개편(`feat/depth-management-layout`: 첨부본 최종 관리 셸·제작·발행·판매·기회·공방 화면, 완료 사용자의 루트 진입 `/work` 고정, `/home` 호환 이동) 변경이다. 아래 구현 현황은 이 상태에서 확인했다. 2026-11-27 fetch한 `origin/develop` `00e17e6`(PR #32, W1 상품 소개글 프론트 병합)에서 2장 4항·6장의 B부 현황을 다시 확인했다. 2026-12-01 fetch한 `origin/develop` `b52577e`(PR #35, W2-2 병합)와 작업 브랜치 `feat/frontend-review-applied-compatibility`(W2-5A, 시작 HEAD `f74d835`)에서 2장 4항·3장·6장의 W2 현황을 다시 확인했다. 이후 PR #36이 병합된 `origin/develop` `1f0c59b`를 기준으로 `feat/api-content-review-generation`에서 W2-3-1~6을 구현했다.

## 1. 목적과 범위

- 개발자 2명이 로컬에서 개발하는 공방 한 곳·창작자 한 명 전용 서비스다. 개발자 수와 서비스 사용자 수를 혼동하지 않는다.
- 유기 명장님 한 분이 로그인 없이 사용한다. 현재 단계는 **DEPTH 프론트 화면 및 모의 동작 구현**이다. 서비스 명칭·정적 로고·화면·동작은 [2026-11-19 첨부본](docs/reference/depth-2026-11-19/README.txt)을 기준으로 한다.
- 회원가입·로그인·로그아웃·계정 복구·계정 전환·JWT·이메일 인증·관리자 기능은 만들지 않는다. 인증 대신 소개·문답으로 진입한다. 향후 서버의 `creator_profile`도 회원 계정이 아니며 ID=1을 사용한다.
- 최신 사용자 요구사항이 기존 IEUM 화면과 과거 Must/Should/Could 화면 제한보다 우선한다. 기존 API/ERD에 없는 디자인·사진 준비·일정·문자·채널·성장·내보내기 화면도 DEPTH의 화면·모의 동작 구현 대상이다.
- 실제 백엔드 저장·AI API·외부 채널·문자·결제 연동은 후속 단계다. 현재 단계에서 실제 주문·발송·게시·결제나 숨은 유료 호출을 수행하지 않는다. API/ERD의 과거 제외 규칙으로 해당 모의 화면을 삭제하지 않는다.
- 2026년 12월 10일 기말 시연을 목표로 하며 배포는 검토 대상이다. EC2/RDS, Docker, CI/CD, 운영 인증 체계, 배포 문서를 현재 협업의 필수 선행 작업으로 추가하지 않는다.
- 현재 단계의 모의 구현 규칙과 후속 실제 연동 규칙을 구분한다. 개별 요청의 파일 제한·테스트 금지를 다른 작업에 영구 적용하지 않는다.

## 2. 작업 전 확인과 문서 기준

1. 현재 사용자 요청의 목적, 작업 모드, 허용 파일과 완료 조건을 확인한다.
2. `git status --short`와 현재 브랜치를 확인하고 사용자가 작성한 변경을 보존한다.
3. 이 파일과 대상 경로에 실제로 존재하는 하위 `AGENTS.md`를 확인한다.
4. 사용자 확정 요구사항 → `docs/reference/depth-2026-11-19/` → 기존 문서 순으로 적용한다. [화면 대응표](frontend/DESIGN.md)를 함께 읽는다. `docs/reference/depth-v3.23/`은 과거 비교 자료이며 첨부본의 공백을 보완할 때만 출처와 적용 이유를 표시한다. DESIGN.md의 현재 React 구조와 목표 진입·재개·관리 흐름을 구분하고, 원본에서 동작하는 기능도 React 코드에 없으면 후속 구현으로 본다. `backend/API.md`와 `backend/ERD.md`는 실제 연동 계약이다. A부(DEPTH 1차 연결: 문답·상품·사진·제작 초안·확정 결과물·모의 생성. 서버 API 29개와 프론트 화면 연결 모두 develop에 병합, 프론트 연결은 PR #25 `15047c5`)와 B부(후속: 상품 소개글·진단·검토·펀딩·SNS·고객 반응. 첫 구현 범위인 제작 작업의 상품 소개글은 B13장 W1 계약. W1-1 문서 준비·조회(EP-WR-12·13·03, Flyway V8)는 PR #28로 develop 병합 `1d0a8a9`, W1-2 직접 수정·버전·확정(EP-WR-06·07·08·10)은 PR #29로 develop 병합 `fe1c7df`, W1-3 AI 초안 생성·작업 실행·이력 보존·초안 선택(EP-WR-05·09, 작업 상태 조회·결과 적용 중단은 D-AI-01·02 재사용, 공통 AI 접수 게이트)은 `feat/api-writing-ai-generation`에서 구현해 PR #31로 develop 병합 `a68f3ba`(mock·루프백 모의 BAZE로 검증, 실제 BAZE 호출 검증 전), W1-4 프론트 연결 중 W1-4-1(문서 준비·조회 API 모듈, 3→4단계 진입·재개, 4·7단계 읽기 전용 화면)은 `feat/frontend-writing-api-integration`에서 구현(모의 HTTP·격리 실서버 브라우저 검증, mock 제공자), W1-4-2-1(4단계 제목·본문 직접 편집, EP-WR-08 저장·EP-WR-03 확인, 충돌·응답 유실 처리, 문서별 sessionStorage 미저장 본문 보관)은 같은 브랜치에서 구현(모의 HTTP·격리 실서버 브라우저 검증, mock 제공자, AI 호출 없음), W1-4-2-2(4단계 AI 초안 받기: EP-WR-05 접수·행동마다 새 Idempotency-Key·응답 유실은 같은 키·같은 본문 재전송, 저장 후/저장하지 않고 받기 확인, D-AI-01 폴링·D-AI-02 결과 적용 중단은 기존 `aiJobTracker`의 상품 소개글 전용 인스턴스, 접수 거절 구분, 성공 뒤 EP-WR-03 재조회와 오래된 version 저장 멈춤, 문서별 sessionStorage 작업 추적 기록)는 같은 브랜치에서 구현(모의 HTTP·격리 실서버 브라우저 검증, mock 제공자, 실제 AI 호출 없음), W1-4-2-3(4단계 AI 결과 반영: 결과 버전 ID와 EP-WR-03 `currentRevisionId`로만 현재 글 판정, 현재 글이면 편집 칸 반영(EP-WR-08 없음)·고친 입력은 이전 본문(그 자리에 다른 입력이 있으면 덮지 않고 편집 칸에 유지), 기록에만 남은 초안 안내·EP-WR-07 보기·EP-WR-09 고르기(응답 유실은 EP-WR-03 확인), sourceChanged 안내, 저장 중 도착한 결과는 저장 뒤 판정·오래된 재조회 응답 무시)는 같은 브랜치에서 구현(모의 HTTP·격리 실서버 브라우저 검증, mock 제공자, 실제 AI 호출 없음), W1-4-3(4·7단계 전체 버전 기록 EP-WR-06: 펼칠 때만 20개씩·전체/확정 이력·목록 값으로만 현재 글·확정본 표시·늦은 목록 응답 무시, 버전 보기 EP-WR-07·목록의 AI 초안만 EP-WR-09로 고르기, 4→5 ‘내용 확인하기’: 칸 검사·미저장 입력만 EP-WR-08·EP-WR-03·D-ON-01 재조회 뒤 확인 대상 고정, 5단계 읽기 전용 확인·EP-WR-10 확정: 고정한 version·버전 ID만·409는 4단계에서 최신 글·응답 유실은 EP-WR-03 확인·확인 무효화, 6단계 최소 화면)는 같은 브랜치에서 구현해 `5bcfb6e`로 커밋(모의 HTTP·격리 실서버 브라우저 검증, mock 제공자, 실제 AI 호출 없음), W1-4-4(6단계 활용: 파일로 받기 → 7단계와 내보내기 창·저장하고 마치기 → 7단계·판매 채널 비활성+이유, 요청 없음; 7단계 완료: 작업·결과물·확정 글 제목·확정 버전·확정 시각, 본문 수정하기·파일 내보내기·버전 기록; 내보내기는 열 때 EP-WR-03으로 이 작업 문서의 `confirmedRevision`만 확인·고정해 기존 `ExportDialog`(선택적 `single` 대상)·`exportService`로 브라우저 파일·복사, 쓰기 요청 없음·D-RS-01 불변)는 같은 브랜치에서 구현(모의 HTTP·격리 실서버 브라우저 검증, mock 제공자, 실제 AI 호출 없음), W1-4-5-A(최종 통합·회귀 검증: 모의 HTTP·격리 실서버 전체 흐름 live-flow·확대 live-zoom, mock 제공자·실제 AI 호출 0건; 늦게 온 EP-WR-12·13 응답이 반영된 AI 초안 기준을 되돌리던 결함과 내보내기 표현(SVG·PNG 긴 제목 줄 나눔, HTML·PDF 공백 보존, SVG 제어 문자) 수정)는 같은 브랜치에서 수행, W1-4-5-B(상품 소개글 실제 BAZE 생성 검증: 사용자 승인 아래 실제 외부 요청 1회, `claude-sonnet-5-5` SUCCEEDED, 생성 글의 편집 칸 반영·수정·버전 기록·확정·TXT 내보내기·다시 열기를 격리 실서버 화면으로 확인, 코드 변경 없음, `live-baze.cjs`)는 같은 브랜치에서 수행(위 W1-4 단위 기록은 작성 시점 기준). **W1-4 전체는 PR #32로 develop 병합 `00e17e6`**(2026-11-27 확인): develop에서 상품 소개글의 생성·편집·저장·버전 기록·확정·내보내기·재개가 동작한다. **W2(상품 소개글 AI 검토·개선 제안: EP-RV-01~05, `CONTENT_REVIEW` 작업, `REVIEW_APPLIED` 버전, coaching 소유 `content_review`·`content_review_suggestion`, Flyway V9)는 W2-0에서 계약을 정리했고(`docs/align-content-review-contract`, PR #33으로 develop 병합 `2dfa86e`; API.md B14장·ERD 4.13·4.14·DESIGN.md ‘제작 5단계 AI 검토·개선 제안’; 결정 RU-01~06은 2026-11-27 사용자 확정(API.md B14.12), 병합 순서 W2-1 → W2-2 → W2-5A(프론트 `REVIEW_APPLIED` 응답 호환) → W2-3 → W2-4 → W2-5B → W2-6(API.md B14.14), 실제 BAZE 검토 호출은 W2-6에서 승인 범위로만)**, W2-1(Flyway V9, coaching `ContentReview`·`ContentReviewSuggestion` Entity, 검토·제안 Repository와 제안 비관적 잠금 조회, writing `ContentRevision.reviewApplied` 팩터리와 현재·확정 포인터의 `REVIEW_APPLIED` 허용, `IsolatedRows`·`reset-isolated.js` V9 대응)은 `feat/api-content-review-foundation`에서 구현·검증했고(2026-11-30; 기존 V8 → V9 업그레이드·빈 스키마 V1~V9 신규 설치·Hibernate validate·W1 브라우저 회귀 통과, mock·실제 AI 호출 0회, API.md B14.15) **PR #34로 develop 병합 `90eaf14`**(2026-12-01 확인). W2-2(W2-2-1 W1 서버 응답의 `REVIEW_APPLIED` 호환 `493f4f3`, W2-2-2 coaching 조회 DTO·`ReviewListQuery` `d90e2e4`, W2-2-3 writing 좁은 읽기 계약 `ProductDescriptionReviewSupport`·`ContentReviewSnapshot` 읽기·검증(W2-3에서 앞당김)·`ContentReviewQueryService` `cfce813`, W2-2-4 `ContentReviewController`로 **EP-RV-02 `GET /api/documents/{documentId}/reviews`·EP-RV-03 `GET /api/reviews/{reviewId}`** `accad24`)는 `feat/api-content-review-query`에서 구현하고 W2-2-5 최종 검증을 마쳐 **PR #35로 develop에 병합됐다(`b52577e`)**(2026-12-01, 스키마 변경 없음, 아래 수치는 W2-2-5 당시 실행 결과다. `test` 869건 868 PASS·1 SKIP, `integrationTest` 461건 454 PASS·7 SKIP, W1 브라우저 회귀 모의 HTTP 6개·격리 실서버 8개 모두 첫 실행 PASS, mock·실제 AI 호출 0회, API.md B14.15). **W2-5A는 `feat/frontend-review-applied-compatibility`에서 완료했고 PR #36으로 develop에 병합됐다(`1f0c59b`).** `REVIEW_APPLIED` 응답의 `aiJobId`·`sourceChanged`를 명시적 null로 검증하고, 4·5·7단계 및 버전 기록에 ‘검토 제안 반영’을 표시한다. 4·5단계와 버전 상세에는 바뀐 문장의 사실 확인을 안내한다. 버전 상세는 읽기 전용이며 `AI_GENERATED`만 초안으로 고를 수 있다. 기존 W1 흐름은 모의 HTTP·격리 실서버로 회귀 검증했다(API.md B14.15, 실제 외부 AI 호출 0회, 스키마 변경 없음). **W2-3-1은 작업 브랜치에서 검토 요청 DTO와 저장 원문·W1 출처 기반 스냅샷 생성까지 구현했다.** 신규 스냅샷은 정규 JSON UTF-8 256 KiB 초과 시 422 `INPUT_TOO_LARGE`다. **W2-3-2는 같은 브랜치에서 검토 출력의 엄격 JSON 파싱과 mock·BAZE 공통 결과 검증을 구현했다.** 검증은 B14.5.1 상한, 스냅샷 본문 기준 UTF-16 위치·겹침, 위치 순 순번, 금지 표현 검사를 포함하며 위반 시 결과 전체가 `INVALID_AI_OUTPUT`이다(`ValidatedContentReview`; DB 저장·작업 상태 변경 없음). **W2-3-3은 같은 브랜치에서 검토 제공자 계약과 `content-review-template-v1` Mock을 구현했다.** 고정 스냅샷으로 보완 정보·사실 확인 안내·공백 정리 제안 0~3개를 만들고 공통 검증 결과와 `AiJobUsage.NONE`을 반환한다. **W2-3-4는 같은 작업 브랜치에서 BAZE 검토 제공자와 접수·실행 선택 계약을 구현했다.** `content-review-baze-v1`은 저장 원문과 출처 값만 JSON 자료 블록으로 보내고 엄격 `content_review` 스키마를 요청한다. 접수 때 고정할 모델을 제공하고 실행에서는 그 모델·제공자·프롬프트 버전을 사용한다. 구조화 출력이 꺼지면 접수 후보에서 제외하고 실행은 `PROVIDER_UNAVAILABLE`로 끝낸다. 공통 `BazeChatClient`로 요청 1회·재시도 0회, 공통 검증 결과와 보고된 토큰만 반환한다. 루프백 검증 52건 통과, 실제 외부 AI 호출 0회. **W2-3-5는 `ContentReviewJobs`로 공통 실행기에서 `CONTENT_REVIEW` 실행·결과 저장·조회·취소·복구를 연결했다.** 저장 스냅샷과 기록된 제공자·모델로 트랜잭션 밖에서 실행한다. `ai_job` 잠금 뒤 W1 원문을 일반 조회하고 검토·제안 0~3개와 성공 상태·보고 토큰을 함께 커밋한다. 오래된 검토도 보존하며 D-AI-01·02의 결과 링크와 검토 조회의 `sourceChanged`가 같은 W1 출처 해시 기준을 쓴다. 격리 MySQL에서 INSERT 뒤 롤백·취소·복구를 검증했고 실제 외부 AI 호출은 0회다. **W2-3-6은 EP-RV-01 접수를 연결했다.** `ReviewRequest`의 정규 요청 해시와 W1의 사전 조회·작업 공유 잠금·문서 쓰기 잠금, 공통 접수 게이트·멱등 처리·전역 한도를 사용한다. 저장 원문과 W1 출처를 고정한 PENDING 작업을 커밋한 뒤 202를 반환한다. 격리 MySQL에서 게이트 뒤 첫 일반 SELECT, HTTP 접수부터 Mock·루프백 BAZE 결과 저장까지 검증했다. 실제 외부 AI 호출은 0회다(API.md B14.15). 복합 경합 검증·전역 RUNNING 한도 보정(W2-3-7A, 조정된 기준 PASS)과 브라우저 전체 회귀·최종 통합(W2-3-7B, PASS)을 마쳤고 W2-3은 develop 병합 전 상태다(제6장, API.md B14.15). 보류·반영 EP-RV-04·05(W2-4), 검토 화면 실제 연동(W2-5B), 최종 통합 및 승인 범위 실제 BAZE 검증(W2-6)이 남았다. 그 밖의 B부 후속 기능(진단·펀딩·SNS·고객 반응, 3단계 AI 구성 제안, 상품 소개글의 결과물 목록 연동 WU-03, 나머지 제작 유형, 판매 채널 연동)은 미완료. 목록 query의 시작 위치 상한(`page × size` ≤ 2147483647, 넘으면 422)은 API.md 3.3절 공통 규칙)로 나뉘며, 비활성 관리 화면(발행·판매·기회 등)의 계약은 아직 없다. 두 문서의 ‘미결정 사항’은 확정 계약이 아니다. 현재 화면 범위를 이 두 문서로 축소하지 않는다.
5. 관련 구현·호출부·설정·테스트를 먼저 확인한다. `rg`로 범위를 좁히고 대형 문서와 저장소 전체를 반복해서 읽지 않는다.
6. 수정할 파일과 구현 순서를 짧게 설명한 뒤 작업한다. 단순한 구현 선택마다 확인을 요청하지 않는다.

사용자가 명시한 최신 요구사항을 우선 반영하되, API/DB 계약 변경이 필요한 경우 영향과 변경 이유를 밝힌다. 문서와 코드가 다르면 실제 사용처·검증·데이터 영향을 비교하여 문서 오류인지 구현 누락인지 판단한다. 어느 한쪽을 무조건 덮어쓰지 않는다. 데이터 의미나 기능 범위를 바꾸는 미확정 사항만 질문하고, 독립적으로 가능한 작업은 계속한다.

없는 README, DEPLOYMENT.md, 문서 동기화 스크립트를 필수 파일이나 실행 가능한 명령처럼 취급하지 않는다. README의 Vite 예시가 생겨도 서비스 요구사항으로 해석하지 않는다.

두 개발자는 새 작업을 시작할 때 `git fetch origin develop`로 원격 기준을 확인하고, 확인한 `origin/develop`을 기준으로 작업별 기능 브랜치를 만든다. 기존 기능 작업은 해당 브랜치에서 이어간다. 다른 브랜치에서도 `git show origin/develop:<경로>`로 기준 코드를 읽고, 기능 브랜치에만 있는 변경은 `develop` 현황에 포함하지 않는다. fetch 실패 시 사용한 로컬 참조와 한계를 보고한다. 브랜치나 미커밋 변경으로 기준이 불명확하면 상태를 보고하며 강제 전환·reset·stash하지 않는다.

## 3. 실제 기술과 경로

| 구분 | 확인한 기준 |
| --- | --- |
| 프론트 | React `^19.3.1`, Vite `^8.3.5`, JavaScript, npm; 실제 설치 버전은 package-lock.json 확인 |
| 진입점 | `frontend/src/main.jsx`, `frontend/src/App.jsx` |
| 라우팅 | react-router-dom `7.18.5`, `frontend/src/App.jsx`의 BrowserRouter와 중첩 Route. 메뉴·단계·관리 경로 메타데이터는 `frontend/src/app/navigation.js` |
| 공통 Layout | `src/components/layout/`의 문답 `QuestionLayout`, 관리 `AppLayout`(첨부본 최종 studio-shell: 상단바 없음, 배경 `#f8f8f5`)·`Sidebar`(1024px 이상 왼쪽 가장자리 트리거로 여는 200px 사이드바)·`MobileNavigation`(1023px 이하 하단 메뉴 5개); Outlet 사용. 집중 작업 화면(`/work/new`, `/work/projects/:projectId`)은 관리 셸 밖 |
| 페이지 | `WelcomePage`(소개), 문답 단계 연결 `QuestionPage`와 단계 화면 `AboutQuestionPage`·`StoryQuestionPage`·`ChoiceItemsPage`(브랜드·디자인)·`ProductQuestionPage`·`ProductPhotoPage`·`CheckpointPage`·`CompletePage`, `WorkPage`(`/work` 제작), `WorkLibraryPage`(`/work/library`), 집중 작업 `work/WorkNewPage`·`work/WorkProjectPage`, 관리 화면 `pages/management/`의 `PublishingPage`(`/work/publishing`·`/work/calendar`·`/work/messages`), `ApprovalsPage`, `SalesPage`(`/growth/sales?tab=`)·`ChannelsPage`, `OpportunitiesPage`·`DocumentsPage`, `WorkshopPage`(`/workshop`), `ResultsPage`(`/work/exports`·`/assets/results`), `AssetProductsPage`(`/assets/products`), `StudioPreparationPage`(관리 셸 안의 준비 중 화면), `NotFoundPage`(미등록 경로 안내) |
| 현재 스타일·폰트 | `src/index.css`, `src/styles/tokens.css`, `fonts.css`, 컴포넌트별 CSS Modules, `src/assets/fonts/suite-variable.ttf`; App.css 없음 |
| 현재 공통 UI | `components/brand/BrandLogo`와 정적 DEPTH SVG; `components/common/`의 PageHeader, Button, LinkButton, FormField, Card, StatusBadge, Icon; 관리 화면 공통 `components/studio/`의 studio.module.css(첨부본 .st-page·.st-panel·.btn 덮어쓰기 값), StudioParts(StudioPage(머리말 버튼 곁 비활성 이유 `note`)·BasePage(원본 `page()` 가운데 머리말: 채널 연결·사업 서류)·Panel·Pill·ActionLink·PendingButton·PendingNote·PendingAction·EmptyState·BrandMark·Poster), PublishCalendar, StudioIcons; 문답 공통 `components/questions/`의 ChoiceStep(후보 비교·선택 후 편집·확정), QuestionParts, Dialog, JobDialog(모의 작업 진행·실패·재시도·중단), RegionMap, PhotoImage, ExportDialog, BrandSample; 제작 작업 공통 `components/work/`의 WorkFocusShell(집중 작업 셸: 진행·나중에 이어하기·고정 하단 이동·저장 상태), WorkFocusParts(요약·펼침), WorkDocumentEditor(4단계 소개글 편집 칸·본문 안내), DocumentGenerationDialog(초안 받기 진행·거절·중단 안내, JobDialog 재사용), GeneratedDraftDialog(기록에 남은 AI 초안·저장된 버전 보기, AI 초안 고르기, Dialog 재사용), RevisionHistory(4·7단계 버전 기록 EP-WR-06), WorkConfirmSteps(5단계 확인·확정 안내, 6단계 활용·7단계 완료), DescriptionExportDialog(6·7단계 확정본 내보내기: EP-WR-03 확인·대상 고정, ExportDialog 재사용), WorkDraftList, WorkStorageAlert, WorkIcons |
| 문답 상태·모의 서비스 | `src/app/`의 onboardingModel(데이터·완료·정리 확인 판정), questionRoutes(경로 가드·세부 위치), onboardingState·onboardingStorage(localStorage v2), photoAssetStorage(IndexedDB 사진), MockJobProvider, studioModel(관리 화면이 읽는 공방·팔레트·슬로건·확정 상태 조회, 읽기 전용); `src/services/mock/`, `src/services/exportService.js` |
| 제작 작업 상태 | `src/app/`의 workDraftModel(초안 레코드·단계 확인·정렬·생성 동일성), workDraftStorage(IndexedDB `ax-coaching-platform-depth-work` 어댑터: readwrite 트랜잭션 하나에서 읽기·revision 비교·쓰기, 이전 localStorage 기록 이관), workDraftState·WorkDraftProvider(최초·수정 저장, 충돌 감지, BroadcastChannel로 다른 탭 갱신), workDraftRecovery(미저장 입력의 탭별 sessionStorage 임시 보관); 상품 소개글 본문은 workDocumentModel(입력 검사·응답 합성)·workDocumentRecovery(문서별 sessionStorage)·workDocumentEditor(편집 상태 훅: EP-WR-08 저장·충돌·유실 확인, AI 결과 판정·반영 `applyGenerated`, 이력 초안·버전 보기와 고르기 EP-WR-07·09, 4→5 확인 대상 고정 `prepareReview`·확정 `confirmReview` EP-WR-10·유실 확인)·workDocumentRevisions(버전 기록 EP-WR-06 조회 상태)·workDocumentGeneration(AI 초안 받기: EP-WR-05 접수·멱등 키, 상품 소개글 전용 aiJobTracker 인스턴스, 종료 뒤 EP-WR-03 재조회, 문서별 sessionStorage 작업 추적 기록) |
| 현재 미설치 | styled-components, Axios, React Query |
| 백엔드 | Java 21, Spring Boot 4.1.2, Gradle Wrapper 9.8.2, Web MVC, JPA, Validation, Flyway, Actuator, MySQL 드라이버 |
| 기본 패키지 | `com.axcoaching.backend` |
| 소스 루트 | `backend/src/main/java/com/axcoaching/backend` |
| 설정 | `backend/src/main/resources/application.properties`, 루트 `.env` |
| 로컬 주소 | 프론트 `http://127.0.0.1:5173`, 백엔드 `http://127.0.0.1:8080` |
| API 연결 | Vite가 `/api`를 백엔드로 프록시; `/api/v1`을 추가하지 않음 |
| DB | 로컬 MySQL, `ddl-auto=validate`, Flyway 활성화 |

**현재 프론트 구현**

- A부 서버 연동(`feat/frontend-server-integration`, PR #25로 develop 병합 `15047c5`): 문답·상품·사진·제작·결과물 화면이 API.md A부 29개 API를 쓰고(`src/services/api/`, `src/app/`의 serverDraft·choiceSync·checkpointSync·productWrites·workDraftState), 업무 자료는 서버 응답으로만 보인다. 아래 localStorage v2·사진 IndexedDB·제작 초안 IndexedDB 설명은 연동 전 브라우저 시연 저장이며, 연동 화면은 이 자료의 존재 여부만 확인하고 읽거나 옮기지 않는다(API.md 10장). 저장하지 않은 입력은 탭별 sessionStorage에 보관한다. 쓰기 요청은 응답이 없으면 60초(사진 120초) 뒤 ‘반영 여부 불명’으로 다뤄 재조회 또는 같은 키·같은 본문으로 확인한다.
- DEPTH 공통 디자인 토큰·정적 로고와 로컬 SUITE를 적용했다. 문답은 숫자형 5단계 내비게이션을 쓴다. 관리 영역은 첨부본 최종 화면(`studio.js`·`workshop.js` 적용 후)의 셸을 따른다: 상단바 없이 본문만, 1024px 이상은 화면 왼쪽 가장자리 트리거(hover·초점·클릭/탭, Escape·바깥 누르기·초점 이탈로 닫힘, `aria-expanded`)로 여는 사이드바(로고 → `/work`, 제작·발행·판매·기회, 알림, 공방 진입), 1023px 이하는 하단 메뉴(제작·발행·판매·기회·공방). 옛 홈·브랜드·작업·성장·자산함 메뉴와 홈 벤토(`HomePage`)는 삭제했다. 메뉴 활성은 `navigation.js`의 `getManagementMenu`(원본 `groupFor` 최종값: 발행=`/work/publishing`·`/work/messages`·`/work/approvals`·`/work/calendar`, 제작=그 밖의 `/work/*`·`/assets/*`·`/settings/billing`, 판매=`/growth/sales`·`/settings/channels`, 기회=그 밖의 `/growth/*`·`/funding`(원본에 없는 이전 주소), 공방=`/workshop`·`/brand*`·`/help/*`·`/account*`)로 정한다. 원본 고유 화면을 옮긴 관리 화면: `/work` 제작(문답 자료·제작 초안), `/work/publishing`·`/work/calendar`(같은 발행 화면)·`/work/messages`(문자판), `/work/approvals`, `/growth/sales`(전체·쿠팡·스마트스토어·인스타그램·고객 반응 탭, `?tab=`), `/settings/channels`, `/growth/opportunities`, `/growth/documents`, `/workshop`(공방 보드·설정/도움 대화상자 `?panel=settings|help`), `/work/exports`·`/assets/results`(확정 결과물 + 기존 내보내기), `/assets/products`(문답 상품·IndexedDB 사진). 판매 채널·주문·소식·공고·서류 기록이 없으므로 각 화면은 원본의 빈 상태를 보이고, 실행할 수 없는 버튼은 원본 위치에 비활성으로 두고 버튼 바로 곁의 짧은 이유 문구를 `aria-describedby`로 연결한다(머리말과 첫 카드 사이에 안내를 두지 않는다). 원본 예시 공고·주문·리뷰·매출·칠보 예시 문장·AI 촬영 콘셉트 사진은 옮기지 않았다. 상세·편집·보조 주소(`/work/messages/:id`, `/growth/opportunities/:id`, `/growth/documents/:id`, `/assets/products/:productId`(사진 하위 포함), `/brand/design`, `/brand/changes`, `/brand/document?edit=1`, `/settings/billing`, `/help/inquiries`(상세 포함), `/funding`)는 관리 셸 안의 준비 중 화면이며, 고칠 수 있는 기존 기능(문답의 브랜드·디자인·상품 단계)으로 링크한다. 관리 화면을 열거나 메뉴를 옮겨 다니는 것만으로는 아무것도 저장하지 않는다.
- 루트 `/`는 신규 방문 시 `/questions/welcome`으로, 완료 전(완료 뒤 답을 바꿔 조건이 풀린 경우 포함)에는 마지막 문답 위치를 선행 조건에 맞춰 재개한다(없거나 해석할 수 없으면 소개). 완료 조건(`flowComplete`)을 갖추었으면 저장된 `mode`(`questions` 포함)·`managementPath`와 관계없이 항상 `/work`를 연다(`questionRoutes.js`의 `getEntryPath`). `managementPath`·`mode` 필드는 지우거나 이관하지 않고 그대로 두며, 관리 화면 방문으로 더 이상 갱신하지 않는다. 완료 화면의 ‘관리 화면으로 이동’과 완료 사용자의 소개 화면 ‘관리 화면으로’는 `/work`로 간다(완료 화면 자동 이동 없음, 견본·내보내기 유지). 완료 사용자가 등록된 관리 주소를 직접 열거나 새로고침하면 그 화면과 유효한 query를 그대로 보여준다. 미완료 사용자의 관리 주소는 처음 막힌 문답으로 돌려보낸다(신규는 소개). 복구 query(`recovery`, `panel=recovery`)는 위 루트 진입 판단으로 한 번 이동한다. 호환 주소는 replace 이동한다: `/home` → `/work`, `/brand`·`/account`·편집 없는 `/brand/document` → `/workshop`, `/account/settings`·`/profile`·`/brand/document?panel=profile` → `/workshop?panel=settings`, `/account/help` → `/workshop?panel=help`, `/products` → `/assets/products`. 제작 작업 경로는 `/work/new`·`/work/library`·`/work/projects/:projectId`만 등록했으며 그 밖의 미등록 주소(임의의 `/work/*` 포함)는 관리 셸 안의 404다. 기본 관리 목적지는 `navigation.js`의 `managementDefaultPath` 하나로 정의한다.
- 초기 문답 전체를 모의 서비스로 구현했다: 작가 소개(필수 2항목 + 선택 6화면), 처음 이야기 5문답과 첫 방향 3안, 브랜드 안내 3장과 7영역, 첫 상품 기본·선택 상세·사진(한 번에 최대 5장, 0장 진행 가능, 요청안·원본 검수), 디자인 5항목, 5개 정리 확인, 완료 화면의 견본·내보내기. 단계 안 세부 위치는 `?step=`, `?q=&pane=`, `?view=`, `?intro=`, `?item=&view=` query로 URL에 둔다.
- 문답 자료는 localStorage v2(키 `ax-coaching-platform:depth:onboarding`)에, 사진 원본 Blob은 IndexedDB에 시연용으로 저장한다. 인식 가능한 v1은 v2로 이관하고 첫 저장 전에 기존 백업이 없으면 같은 키의 `:v1-backup` 접미사에 원문을 보관한다. 읽을 수 없는 JSON·형식과 미래 버전은 자동 쓰기를 막는다. `stages`가 객체인 v2는 내부 필드를 정규화해 다음 저장에 반영하며 원문을 따로 백업하지 않는다. 완료 조건(작가 정보·첫 방향·브랜드 7영역·상품 필수값·디자인 5항목·5개 정리 확인) 전에는 관리 URL을 처음 막힌 문답으로 돌려보내고(신규는 소개), 완료 후에는 요청한 관리 경로를 연다. 원답이 바뀌면 해당 정리 확인만 풀리고 다른 단계 입력은 보존한다. 관리 화면의 업무 기능(발행·판매 수집·공고·서류·상품 편집 등)은 아직 없고 화면·탐색·빈 상태·비활성 이유까지 구현했다.
- 제작 작업 초안은 문답 v2·사진 DB와 분리한 IndexedDB `ax-coaching-platform-depth-work`(저장소 `records`, 키 `drafts`, 값 `{ version: 1, works: [] }`)에 시연용으로 저장한다. 초안은 AI가 쓴 글이 아니라 작가가 입력한 준비 정보이며, 레코드는 `id`(`work-` + UUID)·`type`·`title`·`productId`(문답 상품 ID 참조만, 상품 스냅샷·사진 Blob·base64 없음)·`context`·`concept`·`status: 'draft'`·`step`(재개 위치 0~3)·`revision`·`createdAt`·`updatedAt`(UTC ISO, 화면은 Asia/Seoul)이다. 모든 쓰기(최초 저장·수정 저장·기록 보관 후 재시작·이관)는 readwrite 트랜잭션 하나에서 읽기 → revision 비교 → 쓰기를 하며, 브라우저가 탭 사이의 같은 저장소 readwrite 트랜잭션을 차례로 실행하므로 동시 저장에서도 다른 작업·새 작업이 사라지지 않고 같은 작업은 늦은 쪽이 충돌로 멈춘다. 저장 완료는 커밋 후에만 표시하고, BroadcastChannel로 다른 탭에 다시 읽기를 알린다. 이전 단계의 localStorage `ax-coaching-platform:depth:work-drafts` v1 기록은 IndexedDB 기록이 없을 때 한 번 옮기고 원문은 지우지 않는다. 새 작업 화면을 열기만 해서는 저장하지 않고 ‘이 작업 시작하기’에서 최초 저장한다. 같은 선택의 재시도는 같은 요청(같은 ID·생성 시각)을 보내 기존 작업을 돌려받고, 같은 ID에 다른 내용이 있으면 성공으로 표시하지 않고 새 ID로 다시 만든다. 이후 ‘다음으로’(원본 단계 검증)·‘이전으로’·‘지금 저장하기’·‘저장하고 나가기’에서 같은 ID로 수정 저장하며, 임시 저장에는 필수값을 강제하지 않는다. 쓰기 실패 시 입력과 기존 저장본을 유지하고 재시도를 안내한다. 손상·구조 오류·미래 버전(이전 localStorage 기록 포함)은 빈 목록으로 보지 않고 쓰기를 막으며, 사용자가 요청할 때만 원문을 `:unreadable-<시각>` 접미사 키에 보관한 뒤 새로 시작한다. DB를 열 수 없으면(사용 중 연결 끊김 포함) 빈 목록 대신 저장소 오류로 안내하고 생성·수정·이관을 하지 않으며, 열린 편집 화면은 입력과 임시 보관을 유지한다. 원인이 해소되면 ‘다시 저장하기’ 또는 새로고침으로 이어간다. 초안은 확정 결과물 수(`results`)에 넣지 않는다. 이 모델은 브라우저 시연용이며 서버 계약(API.md·ERD.md)이 아니다.
- 저장하지 않은 입력은 작업마다 이 탭의 sessionStorage(`ax-coaching-platform:depth:work-draft-recovery:<작업 ID>`)에 입력할 때마다 임시 보관한다. 브라우저 뒤로·앞으로, 다른 작업 열기, 새로고침 뒤 다시 열면 같은 저장본(revision)에서 시작한 입력만 다시 채우고 ‘아직 저장하지 않았어요’로 표시한다. 그 뒤 저장본이 바뀌었으면 자동으로 채우지 않고 ‘이전 입력’으로 보여 바꾸기·버리기를 고르게 한다. 저장 성공, ‘복구한 입력 버리기’, ‘저장하지 않고 나가기’ 뒤에 정리하고, 보관 실패와 읽을 수 없는 보관 입력(지우기 전에는 덮어쓰지 않음)은 화면에 알린다. 탭마다 따로 보관해 다른 탭과 섞이지 않으며 탭을 닫으면 사라진다. 미저장 상태의 ‘나중에 이어하기’·‘목록으로’는 이탈 대화상자를, 새로고침·창 닫기는 `beforeunload` 확인을 띄운다. 다른 탭의 저장 뒤 ‘최신 저장본 불러오기’를 누르면 화면에서 고친 내용을 이전 입력으로 남긴다.

백엔드 API 구현 현황은 `backend/API.md` 머리말을 따른다. 스키마는 `db/migration`의 Flyway V1~V7(`creator_profile`, `onboarding_progress`·`story_answer`, `product`, `ai_job`·`choice_item`·`choice_candidate`, `product_image`·`product_image_original`, `work_project`, `content_document`·`content_revision`·`onboarding_checkpoint`)와 V8(`content_document.work_project_id`, W1)이다. V9(`content_review`·`content_review_suggestion`, W2-1)는 PR #34로 develop에 병합됐다(W2-2는 마이그레이션을 더하지 않음). DB 없는 테스트는 `test`(`mysql` 태그 제외), DB 테스트는 `integrationTest`(`application-isolated.properties`, `IsolatedMysqlInitializer`가 로컬 `ax_coaching_isolated_test`와 `*_test` 계정만 허용, 행 정리는 `IsolatedRows`)로 실행한다. H2는 없다. MySQL 실제 버전은 DB 작업 시 확인하고 ERD의 8.4 제안만 보고 자동 업그레이드하지 않는다.

디자인 적용에는 JavaScript·React·Vite·BrowserRouter·CSS Modules와 기존 공통 스타일, Java·Spring Boot·Gradle·JPA·MySQL을 유지한다. 잠금 기준 React/React DOM 19.3.1, Vite 8.3.5, react-router-dom 7.18.5다. 이 개편을 위해 의존성을 변경하거나 TypeScript로 전환하지 않는다. 룸메이트 프로젝트의 Spring Security·JWT·SMTP·WebSocket·Jsoup·FullCalendar·패키지명은 복사하지 않는다. 기능에 필요한 의존성만 추가하고 잠금 파일도 함께 관리한다.

## 4. 구현과 2인 협업

- 기존 구조가 생긴 뒤에는 그 구조를 재사용한다. 현재 없는 기능 구조는 관련 작업 범위 안에서 최소한으로 만든다.
- 백엔드 신규 도메인은 ERD의 `profile`, `onboarding`, `product`, `ai`, `writing`, `work`, `coaching`, `funding`, `marketing`을 기준으로 `도메인/entity|repository|dto|service|controller`에 둔다. 전역 오류·설정 등은 필요한 시점에 `global`로 분리한다.
- 도메인 구분을 팀원이나 Module A/B 배정으로 단정하지 않는다. 담당자는 두 개발자가 정하며 기능마다 주 담당자와 검토자를 구분하는 것을 권장한다.
- 기능별 작업 브랜치를 사용하고 기존 브랜치 명명 규칙이 있으면 따른다. 요청하지 않은 커밋·push·merge·강제 push는 수행하지 않는다.
- 두 작업이 `App.jsx`, 공통 상태·저장 형식, 의존성 파일, 공통 응답, AI 공통부, API/ERD, 마이그레이션을 함께 수정하면 먼저 변경 내용을 공유하고 병합 순서를 정한다. 다른 작업의 코드를 삭제하거나 되돌리지 않는다.
- 레이어 순서는 Entity → Repository → DTO → Service → Controller를 기본으로 한다. 사용자가 특정 레이어/파일로 한정한 때만 그 제한을 적용한다. 일반 기능 구현에는 필요한 연관 레이어와 검증·문서 변경을 포함한다.
- 파일 제한 밖의 선행 요소가 없으면 필요한 파일과 이유를 보고한다. 허용되지 않은 파일을 몰래 수정하거나 더미 구현으로 성공을 가장하지 않는다.
- Controller는 HTTP/DTO/Validation, Service는 업무 검증·트랜잭션, Repository는 영속화, Entity는 상태를 담당한다. Entity를 응답으로 직접 반환하지 않는다.
- writing과 funding 서비스가 서로 주입되는 순환 의존성을 만들지 않는다. 좁은 조회 계약이나 상위 조정 로직을 사용한다.
- profile은 onboarding을 주입·import하지 않는다(의존 방향은 onboarding → profile). D-PF-02의 문답 루트 선행 잠금은 profile의 `ProfileWriteLock` 인터페이스를 onboarding의 `OnboardingRootProfileWriteLock`이 구현한다.

프론트 목표 흐름은 소개 → 작가 소개 → 처음 이야기 → 브랜드 정리 → 상품·사진 → 디자인 → 완료 → 관리 화면이다. 각 큰 단계에 정리·확인을 두며 완료 전 관리 진입을 막고 문답을 재개한다. 후속 관리 화면은 제작·발행·판매·기회와 공방으로 구성하고 문답에서 확정한 자료를 이어 쓴다. 첨부본의 예시 계정 ID, 공방 생성·전환, 예시 자료를 불러오는 초기화 코드를 이식하지 않는다. 상세 순서와 경로는 DESIGN.md를 따른다. 후속 백엔드 구현에서만 Entity → Repository → DTO → Service → Controller 순서와 FK 선행 테이블을 적용한다.

## 5. 후속 실제 연동: API와 데이터 무결성

아래는 실제 API/DB 연결 작업의 규칙이다. 연결 전 DEPTH와 기존 계약의 차이를 검토하고 필요한 API/ERD 개정과 서버 검증을 같은 작업 범위에 포함한다. 현재 모의 화면에 서버 구현을 선행 조건으로 추가하지 않는다.

- 필드·DTO·상태 코드·오류 envelope는 API.md를 따른다. 별도 ApiResponse 형식을 임의 도입하지 않는다.
- ID·version·금액은 API에서 10진 문자열이다. JS Number로 변환해 정밀도를 잃지 않는다. Java ID는 Long, 금액은 BigDecimal 등 명세에 맞는 정확한 타입을 사용한다.
- PATCH 생략은 유지, nullable 필드의 null은 비우기다. DTO 단계에서 두 경우를 구분하며 최종 병합 상태를 검증한다. 읽기 전용·미허용 필드·중복 JSON 키 등은 API 계약대로 거절한다.
- expectedVersion, 부모/자식 관계, 숨김 여부, 확정본 자격은 서버에서 확인한다. 로그인 부재가 업무 관계 검증 생략을 뜻하지 않는다.
- 변경·부모 version 증가·확인 상태 초기화는 같은 트랜잭션으로 처리한다. no-op과 반복 요청도 API.md의 버전 검사 순서를 따른다.
- 문서의 현재 버전과 확정 버전은 구분한다. 본문 수정은 새 revision이며 과거 본문을 덮어쓰지 않는다. 가장 큰 revisionNo가 현재 버전이라고 가정하지 않는다.
- 파생 상태·집계·sourceChanged를 편의상 새 영속 컬럼으로 만들지 않는다. 명세에 없는 테이블/필드가 필요하면 API·ERD 영향부터 검토한다.
- localStorage는 서버 저장의 대체가 아니다. 저장 완료는 DB 커밋 후에 표시하며 새로고침·재조회로 확인한다.
- 연결 후 성공 저장본은 서버가 소유하고, 저장하지 않은 입력의 탭별 임시 보관(sessionStorage)은 유지한다. 1차 연동은 기존 브라우저 자료(문답 v2·사진·제작 초안)를 서버로 반입하지 않으며(API.md 10장, 수동 반입은 별도 작업), 브라우저 자료를 지우거나 자동 병합·덮어쓰지 않는다. 조회 실패를 빈 목록·신규 사용자로 처리하거나 브라우저 자료로 대체하지 않는다.
- 문의 수 null과 0, 날짜와 시각, 초안과 확정본을 구분한다. UTC 시각은 UI에서 Asia/Seoul로 표시하고 날짜 전용 값은 시간대 변환하지 않는다.

## 6. 후속 실제 연동: AI 기능

2026-12-03 작업 브랜치의 W2-3-7A는 실제 MySQL 1062·1205와 두 JVM의 공통 AI 접수 경합, 업무 변경·검토 접수, 동일 작업 실행·완료·취소 및 루프백 BAZE 실패를 검증했다(API.md B14.15). 미완료 10개·60초 5개는 두 JVM에서 유지됐다. 두 워커 JVM을 동시에 활성화하면 한 스키마에서 RUNNING 3개가 관찰됐다. 판정은 FAIL이며 전역 실행 한도는 별도 보완으로 남았다. 전체 백엔드 회귀는 통과했고 실제 외부 AI 호출은 0회다. W2-3-7B의 브라우저 전체 회귀·최종 통합은 남아 있다.

같은 날 W2-3-7A-R1-2에서 RUNNING 최대 2개(`ai.max-running`)를 같은 DB를 쓰는 모든 워커의 전역 합산 한도로 고쳤다(스키마 변경 없음). `AiJobExecution`의 실행 예약은 작업 행 `FOR UPDATE` → `creator_profile` 게이트 → RUNNING 수 → PENDING → RUNNING 순서의 짧은 트랜잭션이다. 제공자는 커밋 뒤 트랜잭션 밖에서 호출하며, 슬롯이 없으면 작업을 바꾸지 않고 PENDING으로 둔다. 게이트를 먼저 잡도록 순서를 바꾸지 않는다. 같은 DB를 쓰는 JVM은 같은 `ai.max-running`을 써야 한다. 격리 MySQL로 슬롯 부족·마지막 슬롯 경합·중복 예약·슬롯 반환을 검증했고, 두 워커 JVM의 W1·W2·문답 교차 실행에서 RUNNING 최대 2를 확인했다(API.md B14.15). 전체 `test`·`integrationTest`가 통과했고 실제 외부 AI 호출은 0회다. 강제 종료·고아 RUNNING 복구·교착 집중·실행 예약 1205·지연 측정은 R1-3에 남아 있으며, W2-3-7A 전체는 아직 PASS가 아니다.

같은 날 W2-3-7A-R1-3에서 테스트와 검증 기록만 더해(제품 코드·스키마 변경 없음) 다음을 확인했다. 실제 워커 JVM 두 개의 W1·W2·문답 혼합 5회 반복(성공 응답 저장 포함)에서 RUNNING 최대 2, 정상 구간 루프백 동시 진행 최대 2였다. JVM 교차 실행 중 취소는 호출이 돌아올 때까지 슬롯을 차지했다. 자식 JVM을 강제 종료하자 고아 RUNNING이 남았고, 살아 있는 JVM의 복구가 이를 `WORKER_INTERRUPTED`로 닫은 뒤 슬롯을 돌려줬다. 실행 예약 경로의 실제 1205는 롤백되어 작업이 PENDING으로 남았고 다음 배정에서 성공했다. 접수·취소·예약·결과 반영·복구·FK 공유 잠금 조합에서 1213은 관찰되지 않았다(증명 아님). 지연을 측정했고 워커 사전 조회는 도입하지 않는 것을 권고했다. 장애 구간에는 끊긴 클라이언트의 루프백 요청이 남아 처리 중 요청이 DB RUNNING보다 많았다(3). 실제 외부 제공자의 처리·과금은 보장 범위 밖이다. 전체 `test`·`integrationTest`가 통과했고 실제 외부 AI 호출은 0회다(API.md B14.15). W2-3-7A의 처음 FAIL 기록(두 워커 JVM에서 RUNNING 3개)은 그대로 둔다. 그 원인 분석과 잠금 순서 선정(R1-1, `ai_job` → `creator_profile`)을 R1-2가 구현해 해결했고 R1-3이 장애·교착·성능을 검증했다. 같은 날 W2-3-7A-R1-4가 최종 작업 트리(수정 20·미추적 6, HEAD `12d7cd8` 위 미커밋)를 코드 변경 없이 강제 재실행으로 회귀했다. `test` 1,064 PASS·0 FAIL·1 SKIP이다. `integrationTest`는 3회 중 1회 584 PASS·0 FAIL·7 SKIP이고, 2회는 R1-2·R1-3이 건드리지 않은 기존 시험 `ProductDescriptionOnboardingConcurrencyMysqlTest`가 간헐적으로 1건 실패했다(단독 6회·대조 실행은 통과, 원인 미확정). 강제 종료 복구 시험은 3회 모두 통과했다. R1-4 판정은 **PARTIAL**이며 W2-3-7A 전체 PASS로 확정하지 않는다. 운영상 제약과 성능 재측정 조건은 API.md B14.15에 있다. 다음 작업은 W2-3-7B(브라우저 전체 회귀·최종 통합)이며 W2-3 전체 완료나 develop 병합 가능 상태가 아니다.

같은 날 W2-3-7A-R1-4-R1이 위 R1-4의 간헐 실패를 분석하고 시험 1개만 보강했다(제품 코드·스키마·프론트 변경 0, 실제 외부 AI 호출 0회). 실패한 시험은 `ProductDescriptionOnboardingConcurrencyMysqlTest`의 `preparationIsNotBlockedByAConfirmationHoldingTheOnboardingRoot`·`preparationAtItsInsertAndConfirmationBothFinish`이다. 코드상 `awaitRootHeld`·`awaitBlocked`가 락 시도를 대기 없이 20회로만 제한해, 요청 스레드가 락에 닿기 전에 관측이 끝날 수 있었다. 수정 전 시험은 인위적 CPU 부하(PowerShell 스핀 프로세스 40개)에서 3회 중 2회 같은 증상으로 실패했다(부하 18개·무부하 1회는 통과). 수정 뒤 부하 없는 단독 5회에서는 락 관측 40건 중 10건이 20회를 넘는 시도(최대 147회·3.1초)가 필요했다. 다만 R1-4 당시 실패 로그는 남아 있지 않아 그 실패가 정확히 이 경로였는지는 직접 확인하지 못했고, 이전 단독 6회 통과와 이번 분포의 차이는 실행 환경 차이로 추정할 뿐이다. 보강은 시도 횟수 대신 최대 10초의 시간 기준 폴링(요청이 먼저 끝나면 즉시 실패, 실패 시 경과·시도·요청 상태·세션·연결 풀 진단)이며 기존 잠금 assertion은 그대로다(+71/−12). 수정 뒤 부하 40 조건 5회 검증은 시스템이 메모리 부족으로 중단해 증거로 쓰지 않았고, 인위적 고부하·R1-2 이전 기준 비교는 재개 범위에서 제외했다(고부하에서의 안정성은 검증하지 않았다). 재개 뒤 결과: 단독 5회·혼합 3회(온보딩 + 다중 JVM + 잠금 순서·타임아웃·RUNNING 한도, 39건) 모두 통과, `test` 1,065건 1,064 PASS·0 FAIL·1 SKIP, `compileJava`·`bootJar` 성공, `integrationTest` 3회 중 2회 591건 584 PASS·0 FAIL·7 SKIP이다. **3회차는 다른 계열로 실패했다**(AiJobAcceptanceTwoServersMysqlTest 클래스 초기화 1건·AiJobMultiJvmExecutionMysqlTest 4건, 모두 ‘자식 서버가 35·45초 안에 시작하지 않음’; 대상 온보딩 클래스는 7/7 통과). 같은 실행의 다른 자식 JVM 시험은 통과했고 자식 서버 로그가 남지 않아 원인은 미확정이다(호스트 일시 지연 또는 기동 중 DB 대기 가설, 둘 다 미확인). 판정: R1-4-R1은 **PARTIAL**, W2-3-7A는 **PASS로 확정하지 않는다**(3회 연속 통과 기준 미충족). 앞선 FAIL·PARTIAL 기록은 유지한다. 자식 JVM 기동 지연의 원인 확인 여부와 W2-3-7B(브라우저 전체 회귀·최종 통합) 착수는 사용자가 정하며, W2-3 전체 완료나 develop 병합 가능 상태가 아니다.

같은 날 W2-3-7A-R1-4-R2가 R1-4-R1 재개 중 나온 자식 JVM 기동 실패를 진단했다(제품 코드·스키마·프론트 변경 0, 실제 외부 AI 호출 0회, 시험 지원 코드와 시험만 변경). 기존 두 실행 도구(`ChildServerJvm` 45초, `AiJobAcceptanceTwoServersMysqlTest`의 인라인 시작 35초)는 기동 실패 때 `server.log`가 든 자식 홈 디렉터리를 먼저 지워 증거가 남지 않았다. 새 `ChildStartDiagnostics`가 실패 직후(삭제 전) `build/child-start-failures/<실행ID>`(덮어쓰지 않음)에 보고서·민감값을 가린 자식 로그·살아 있는 자식의 `jcmd` 스레드 덤프·기동 단계·호스트 메모리/CPU·Java 프로세스·MySQL 연결 수와 세션을 보존하고, 성공한 기동은 PID·포트·준비까지 걸린 시간을 `W2-3-7A-R2 child JVM started` 한 줄로 남긴다(기동 제한 35·45초는 바꾸지 않음). 통제된 실패 2건(2초 제한 초과·잘못된 `server.port` 값으로 종료)으로 보존을 검증하는 `ChildServerStartDiagnosticsMysqlTest`(2건)를 더했다. 집중 검증(TwoServers·MultiJvm·진단 시험) 2회는 **둘 다 실패**했고 각각 9건의 증거가 보존됐다: 자식은 죽거나 DB에서 막힌 것이 아니라 **느리게 기동 중**이었다(스레드 덤프의 `main`은 RUNNABLE로 클래스 로딩 중 `File.exists`, 락 대기·포트 충돌·종료 없음, 호스트 CPU 약 15%·메모리 약 3.7~4.0GB, DB 연결 11/21개). 성공한 1건의 기동이 43.2초였고 실패 9건은 35~45초에 도달 전이었다. 이 PC의 파일 메타데이터 호출이 호출당 약 120~270µs로 느렸으며(프로젝트·TEMP·System32·JDK·Gradle 캐시 모두, 루프 자체는 8.7µs), 실시간 보호가 켜져 있으나 원인이 그것인지는 미확정이다(호스트 설정은 바꾸지 않음). 이전 정상 기동 시간의 기준 자료가 없어 ‘언제부터 느렸는지’는 모른다. 실행 전 MySQL의 `Max_used_connections`는 150(`max_connections` 151)이었고 한도 초과 거절(`Connection_errors_max_connections`)은 0이어서 이번 실패의 원인은 아니지만 여유는 1개다. `test` 1,065건 1,064 PASS·0 FAIL·1 SKIP, `compileJava`·`bootJar` 성공이다. 전체 `integrationTest`는 집중 검증이 통과하지 못해 실행하지 않았다(새 시험 2건으로 591+2건 예상). 판정: R1-4-R2는 **PARTIAL**(원인 확인·보존 장치 완료, 필수 통과 실행은 호스트 속도 제약으로 달성 못 함; 재현된 기동 실패가 미해결이라는 점에서 FAIL 조항에도 걸림), W2-3-7A는 **PASS로 확정하지 않는다**. 제안(미적용, 사용자 승인 필요): 기동 제한을 `FlywayEmptySchemaServerMysqlTest`의 기존 선례(120초)로 맞추는 것. 앞선 FAIL·PARTIAL 기록과 3회 연속 전체 회귀 기준 미충족은 그대로 유지한다. W2-3-7B 착수와 develop 병합 가능 여부는 별도 판단이며 지금은 병합 가능 상태가 아니다.

2026-12-04 W2-3-7A-R1-4-R3에서 사용자가 위 제안을 승인해 **시험용** 자식 JVM 기동 제한(`ChildServerJvm.DEFAULT_START_LIMIT` 45초, `AiJobAcceptanceTwoServersMysqlTest` 인라인 시작 35초)을 모두 120초로 바꿨다(제품 코드·스키마·프론트·진단 기능·진단 시험의 2초 제한 변경 0, 실제 외부 AI 호출 0회). 120초는 최대 대기이며 준비되면 즉시 진행하고 자식이 종료되면 바로 실패한다. 집중 검증(TwoServers·MultiJvm·진단 시험 28건) 2회가 모두 통과했고(자식 JVM 기동 10.9~12.2초·11.0~11.4초) 전체 회귀가 통과했다: `test` 1,065건 1,064 PASS·0 FAIL·1 SKIP, `integrationTest` 593건 586 PASS·0 FAIL·7 SKIP(합계 1,650 PASS, SKIP 8은 기존 사유와 같고 신규 0; `compileJava`·`bootJar`는 UP-TO-DATE로 실행 수에 넣지 않음). 전체 실행 중 자식 기동은 16.1~24.7초, MySQL `Threads_connected` 관측 최대 91, `Max_used_connections` 150 유지(새 최고치 없음), 한도 초과 오류 0이다. R2의 증거 9건은 해시가 동일하게 보존됐다. **이번 통과는 120초 조정의 효과를 입증하지 않는다**: 기동이 모두 이전 제한(35·45초) 안이었고 R2의 느린 호스트 상태(성공 43.2초)는 재현되지 않았으며, 호스트가 느렸던 근본 원인은 여전히 미확정이다. 앞선 FAIL·PARTIAL 기록과 원래의 ‘3회 연속 전체 회귀’ 기준 미충족은 유지하고, 사용자가 조정한 기준(120초 적용·집중 2회·전체 1회·신규 FAIL/SKIP 0·변경 0·증거 보존 등)에서만 **W2-3-7A를 PASS**로 본다. 다음 작업은 W2-3-7B(브라우저 전체 회귀·최종 통합)이며 W2-3 전체 완료나 develop 병합 가능 상태는 아니다.

2026-12-04 W2-3-7B(브라우저 전체 회귀·최종 통합)를 HEAD `c8be522`에서 실제 브라우저·실서버·격리 MySQL·서버 mock 제공자로 수행해 **PASS**했다(제품 코드·시험 코드·스키마·프론트 소스 변경 0, 실제 외부 AI 호출 0회). 7A에서 시험한 `src/main`·`src/test`·`frontend/src`와 파일별 해시가 같아 7A의 백엔드 결과를 활용하고 백엔드 전체 시험은 반복하지 않았다. 온보딩·제작 작업 라이브 회귀(문답 후보 `server-choices` 단계 1·2, `server-writes`, `server-checkpoints`, `server-products` 정상·`live-faults`·`live-reload`, `server-hang`, `live-paging`), W1 상품 소개글 모의 HTTP 6개(101 PASS 줄)와 라이브 8개(55), `REVIEW_APPLIED` 호환(21, 접근성 27)이 통과했다(`live-baze.cjs`는 실제 외부 호출이라 실행하지 않음). W2 검토 API(EP-RV-01~03, D-AI-01·02)는 격리 MySQL로 접수 거절 9건·202와 멱등 재전송·키 재사용 409·상태 전이·결과 링크·상세와 이력·다시 검토·`sourceChanged`·취소·접수 뒤 직접 수정한 늦은 결과 저장(현재 글·확정 포인터 불변)·제안 상한 3개와 UTF-16 위치·루프백 BAZE 실패(FAILED, 검토 행 없음)·키 없음 503을 확인했다. `npm run lint`·`npm run build` 성공(`test` 스크립트 없음). **첫 실행 실패 3건**은 기록으로 남긴다: `server-choices` 단계 1은 이 작업의 도구 결함(서버 인자 누락)이라 고쳐 다시 통과했고, `verify-results`(모의 HTTP)와 `server-checkpoints/live.cjs`는 재실행에서 통과했지만 **원인은 확인하지 못했다**(재현되지 않음, 호스트 부하 또는 요청 집계 경합 가능성만 추정). 확인된 신규 제품 결함은 0건이다. 실제 유료 BAZE 검토 생성 호출은 하지 않았으므로 실호출 검증은 완료되지 않았다(W2-6). W2-3 개발 범위는 완료로 보며 `origin/develop`이 HEAD의 조상이라 충돌 없이 병합할 수 있으나 병합·PR은 사용자가 요청할 때만 한다. 다음 개발 작업은 W2-4(EP-RV-04·05, `REVIEW_APPLIED` 생성)다. 상세는 API.md B14.15에 있다.

프론트 화면의 AI 동작은 서버 AI 작업만 쓴다. 서버 후보 생성 제공자는 `AI_PROVIDER`로 명시 선택하며 기본은 mock(외부 호출 없음)이고, `baze`(BAZE Gateway, `BAZE_API_KEY`·`BAZE_MODEL`, API.md 4.1절)는 `feat/ai-provider-foundation`에서 구현해 PR #26으로 develop에 병합했다(`1427a5a`, 2026-11-26 세 목적 각 1회 실호출 검증). B부 상품 소개글(W1)도 같은 제공자 선택·작업 수명주기를 재사용한다(API.md B13장, AI 초안 생성 W1-3은 `feat/api-writing-ai-generation`에서 구현해 PR #31로 develop 병합(`a68f3ba`); 상품 소개글의 BAZE 실패 경로는 루프백 모의 게이트웨이로만 검증했고, 성공 경로는 W1-4-5-B에서 2026-11-27 실제 BAZE 1회 호출로 검증함(`feat/frontend-writing-api-integration`, 이후 PR #32로 develop 병합 `00e17e6`). W2 상품 소개글 검토(`CONTENT_REVIEW`)도 같은 제공자 선택·작업 수명주기·공통 접수 게이트를 재사용하며 늦게 끝난 검토는 저장하되 현재 글을 바꾸지 않는다(API.md B14장; W2-1 스키마·Entity·Repository는 develop 병합, W2-2의 W1 서버 응답 호환·조회 EP-RV-02·03은 PR #35로 develop 병합 `b52577e`, W2-5A 프론트 응답 호환은 PR #36으로 develop 병합 `1f0c59b`, W2-3-1 요청 DTO·입력 스냅샷 생성, W2-3-2 출력 파싱·결과 검증, W2-3-3 검토 제공자 계약·결정적 Mock, W2-3-4 BAZE 제공자·엄격 스키마·제공자 선택, W2-3-5 작업 실행·결과 저장, W2-3-6 EP-RV-01 접수는 작업 브랜치 구현). 아래 외부 호출·작업 상태 규칙은 실제 제공자에 적용하며, 사실을 지어내지 않기·기존 편집 보존·모의 결과 표시 원칙은 mock에도 적용한다.

- 외부 AI 호출과 비밀키는 백엔드에만 둔다. 프론트에 모델 키나 임의 프롬프트를 실행하는 범용 API를 제공하지 않는다.
- 명장 타이틀·수상·역사·효능·소재 비율을 만들어내지 않는다. 사용자 입력과 확인된 근거를 구분하고 부족한 정보는 보완 요청으로 처리한다.
- 입력 스냅샷·템플릿 버전·중복 방지 키·requestHash·상태 전이는 API/ERD 계약을 따른다. PENDING → RUNNING → SUCCEEDED/FAILED/CANCELLED와 복구 규칙을 유지한다. 취소는 결과 적용 중단이며 이미 시작한 외부 호출을 끊었다고 표시하지 않는다. 결정적 조합으로 충분한 정리·요약은 AI를 호출하지 않는다.
- 짧은 DB 트랜잭션으로 예약/스냅샷을 처리하고 외부 호출은 트랜잭션 밖에서 한다. 결과 검증·결과 저장·성공 상태는 함께 커밋한다.
- 형식·길이·허용 코드·원문 위치를 검증한다. 생성 결과는 신뢰할 수 있는 명령이나 검증된 사실로 취급하지 않는다.
- 늦게 도착한 결과가 사용자 편집본을 덮어쓰지 않도록 현재 포인터·버전을 검사한다. 실패 시 기존 글과 확정본을 보존한다.
- UI는 접수 응답과 생성 완료를 구분한다. 폴링 간격·종료·화면 이탈 처리는 API 계약을 따른다. 화면 이탈은 서버 작업 취소가 아니다.
- 네트워크 재전송은 같은 Idempotency-Key, 사용자가 새로 생성하는 작업은 새 키를 사용한다. 자동 무한 재시도나 숨은 유료 호출을 하지 않는다.
- 테스트는 mock/fake 제공자를 사용한다. 실제 AI 호출은 사용자가 실호출 검증을 요청한 범위에서만 수행하고, 키가 없으면 미설정 상태를 보고한다. 실제 API를 더미 성공으로 위장하지 않는다.

## 7. 프론트 작업 모드

### 공통

- `frontend/DESIGN.md`를 읽고 `.jsx` 진입점·기존 실제 파일·설치된 라이브러리를 기준으로 작업한다. `App.js`를 별도로 만들지 않는다.
- 기존 BrowserRouter와 중첩 Route를 활용한다. 문답과 관리 Layout을 분리하고 기존 경로는 DESIGN.md의 유지·이동·리다이렉트 방침을 따른다.
- 페이지·스타일 파일은 현재 규칙을 확인해 역할이 드러나는 이름으로 생성한다. `[PageName]`을 실제 이름으로 사용하지 않는다.
- 신규 스타일 기본은 페이지별 CSS Modules(`ProductPage.jsx`, `ProductPage.module.css`)다. 기존 전역 CSS는 기반 정비 작업에서만 필요한 범위로 수정한다. styled-components 전환은 명시적인 선택이 있을 때 한다.
- 기존 QuestionLayout·AppLayout·Sidebar·MobileNavigation을 재사용한다. 공통 디자인 토큰·컴포넌트를 공유하고 화면별 스타일은 분리한다.
- 첨부 HTML 전체 삽입, iframe 앱 대체, 전역 DOM 조작 코드 단순 복사를 구현 방식으로 삼지 않는다. React 상태·이벤트·컴포넌트로 재구성하고 원본은 참고 자료로 보존한다.

### 현재 단계: DEPTH 화면·모의 동작

- 입력·탭·모달·후보 비교·선택·편집·확정·실패·재시도·취소를 모의 서비스로 재현한다. 백엔드 저장·실제 AI·외부 실행은 호출하지 않는다.
- 모의 AI·외부 실행을 실제 서비스 성공으로 표시하지 않는다. 브라우저 저장은 ‘이 브라우저에 시연용 저장’으로 구분한다. 예시 공방·상품·경력·매출을 명장님의 실제 데이터로 취급하지 않는다.
- 입력, 진행 위치, 후보별 선택·편집 내용, 정리·확인 상태를 복원하기 위해 localStorage 또는 IndexedDB 사용을 허용한다(저장하지 않은 입력의 탭별 임시 보관은 sessionStorage). 브라우저 저장은 시연용이며 서버 저장이나 인증의 대체가 아니다. 저장 실패를 성공으로 표시하지 않는다.
- 기존 사용자 데이터를 임의 초기화하지 않는다. 저장 스키마 변경은 보존·이관 방안을 먼저 정하고 손상·용량 부족 시 입력을 보존한다. 원본 프로토타입의 계정 namespace를 계정 전환 기능으로 복사하지 않는다.
- 모의 데이터, 저장 어댑터, 생성·외부 실행 서비스, 화면 상태와 업무 데이터를 분리해 실제 API로 교체 가능하게 한다. 기존 API와 겹치는 데이터 의미는 참고하되 미정인 DEPTH 기능을 기존 DTO에 억지로 맞추지 않는다.
- 진입·재개·완료 상태를 구현할 때는 신규 작업을 소개·문답으로, 미완료 작업을 저장된 위치로 보낸다. 5개 단계 정리·확인 및 브랜드 7영역·디자인 5항목 확정 후 완료 화면에서 관리로 진입한다. 이전 답변 변경 시 관련 확인 상태를 갱신하며 입력과 후보별 편집을 보존한다.
- Editable Files가 명시되면 정확히 그 범위만 수정한다. 공통 컴포넌트/전역 스타일 생성 금지는 해당 시안 작업 범위에 한정한다.
- 테스트 작성/실행 금지가 명시되면 따른다. 테스트와 빌드/lint는 구분하되 모든 실행을 금지했다면 실행하지 않고 미검증으로 보고한다.

### 실제 기능/API 연결 요청인 경우

- 더미 데이터를 실제 요청으로 교체한다. 현재는 추가 HTTP 라이브러리 없이 fetch를 사용할 수 있다. 기존 공통 호출 계층이 생기면 재사용한다.
- `/api` 상대 경로와 Vite 프록시를 사용한다. 프론트에 백엔드 주소·키를 반복 하드코딩하지 않는다.
- 로딩·빈 결과·유효성 오류·409 충돌·네트워크 오류·재시도를 구분하고 입력 내용을 보존한다.
- 재사용이 필요한 UI와 API 모듈은 요청 범위 안에서 공통화할 수 있다. 시안 단계의 공통 컴포넌트 금지를 영구 규칙으로 확대하지 않는다.

## 8. 비밀정보 보호와 후속 로컬 DB 작업

현재 모의 단계는 DB 실행·초기화·마이그레이션을 요구하지 않는다. 비밀정보·기존 데이터 보호는 모든 단계에 적용하며 아래 DB·서버 업로드 규칙은 실제 연동 시 적용한다.

- 실행은 backend 디렉터리에서 한다. 현재 설정은 루트 `.env`를 `file:../.env[.properties]`로 읽는다. DB_URL/DB_USERNAME/DB_PASSWORD와 사진 저장소 PRODUCT_IMAGE_STORAGE_ROOT(이미 있는 저장소 밖 절대 경로, `.env`에는 슬래시 표기, 미설정 시 대체 없이 503; [API.md 6.7절](backend/API.md))를 사용한다.
- `.env`, AI 키, DB 비밀번호, 실제 개인 데이터는 출력·커밋하지 않는다. `.env.example`에는 변수명과 비밀이 아닌 예시만 둔다. VITE_ 변수는 공개 클라이언트 값이므로 비밀키를 넣지 않는다.
- 바인딩 `127.0.0.1`을 유지한다. 로컬 기능 작업을 위해 임의로 0.0.0.0·터널·공개 인터넷 노출을 설정하지 않는다.
- Flyway와 validate를 유지한다. 테이블 생성 오류를 피하려고 update/create/create-drop으로 바꾸지 않는다. 스키마는 `src/main/resources/db/migration`의 버전 SQL로 관리한다.
- 이미 적용된 공유 마이그레이션을 수정하지 말고 후속 파일을 만든다. 두 개발자는 번호 충돌을 확인한다. clean·baseline·repair·DB 삭제로 오류를 숨기지 않는다.
- Flyway는 현재 시작 시 활성화된다. bootRun/context 테스트 전 실제 대상 DB를 확인한다. 기존 데이터에 영향을 주는 초기화·삭제·마이그레이션은 영향과 대상을 확인하지 않고 실행하지 않는다.
- 개발 DB와 테스트 DB를 분리한다. 프로필 ID=1·브랜드 초기화는 ERD에 맞게 재실행 가능하게 설계하고 기존 입력을 덮어쓰지 않는다. 임의의 명장 경력·상품 사실을 실제 기본값으로 넣지 않는다.
- 업로드는 로컬 파일 저장과 DB 메타데이터를 연결한다. 실제 포맷·크기·경로를 검증하고 임의 경로 접근을 막는다. 업로드 파일·로그·빌드 산출물은 Git 추적에서 제외한다.

## 9. 검증과 완료 보고

contextLoads와 DB 테스트는 `mysql` 태그로 `integrationTest`에서만 격리 스키마에 실행한다. 프로필 이름만 지정해 안전하다고 주장하지 않는다. 새 DB 테스트는 이 격리 설정과 `IsolatedRows` 정리 범위를 재사용하고, 새 테이블은 FK 순서대로 정리 대상에 더한다. H2는 현재 설치되지 않았으며 도입하더라도 MySQL FK/CHECK/잠금 검증을 대체하지 않는다. Docker/Testcontainers를 필수로 강제하지 않는다.

| 작업 | 확인 명령 및 조건 |
| --- | --- |
| 백엔드 컴파일·패키징 | backend에서 `./gradlew.bat compileJava bootJar` (PowerShell), `./gradlew compileJava bootJar` (bash) |
| 백엔드 테스트 | backend에서 DB 없는 `./gradlew.bat test` / `./gradlew test`; 격리 MySQL은 `TEST_DB_URL`·`TEST_DB_USERNAME`·`TEST_DB_PASSWORD` 확인 후 `./gradlew.bat integrationTest` / `./gradlew integrationTest` |
| 프론트 | frontend에서 `npm run lint`, `npm run build` |
| 프론트 기능 | 구성된 테스트가 있으면 관련 테스트; 현재 npm test 스크립트는 없음 |
| 로컬 수동 확인 | 필요한 경우 `npm run dev`, backend의 `./gradlew.bat bootRun`; DB 대상과 마이그레이션 확인 후 |

의존성 설치가 필요하면 잠금 파일을 확인하고 npm ci를 사용한다. 명령은 실제 셸에 맞게 실행한다. 관련 테스트와 빌드가 통과한 뒤 이유 없이 전체 검증을 반복하지 않는다. 문서만 변경한 경우 문서 간 경로·계약·범위 정합성 검토로 충분하다.

업무 로직 변경은 API/ERD의 해당 검증 시나리오를 적용한다. 특히 저장 후 재조회, 버전 충돌, AI 중복 요청/실패/늦은 응답, 확정본 보존, 트랜잭션 롤백을 검증한다. 단순 스타일 변경에 구현을 그대로 반복하는 테스트를 새로 만들지 않는다.

위 API/DB 검증은 후속 실제 연동에 해당한다. 프론트 변경은 `npm run lint`, `npm run build`와 작업 범위에서 구현한 DESIGN.md의 사용자 흐름을 검증한다. 소개부터 완료까지, 관리 진입 제한·왕복, 건너뛰기·이전 이동, 재접속 입력 복원, 확인 무효화, 모의 실패·재시도·취소는 해당 동작 구현 후 확인한다. 화면 변경은 데스크톱·태블릿·모바일 및 키보드 접근성을 확인한다. 원본 README의 검사 통과 기록을 React 앱의 통과 결과로 인용하지 않는다.

완료 보고에는 변경 파일, 해결한 동작, 실행한 검증과 결과, 미검증/남은 문제를 구분한다. 실행하지 않은 테스트를 통과했다고 쓰지 않는다. 장시간 작업을 중단해야 하면 마지막 완료 지점·다음 작업·관련 파일·미해결 사항을 남긴다. API/ERD와 실제 기능이 바뀌면 관련 문서도 같은 작업에서 맞춘다.
