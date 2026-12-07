# DEPTH | AX Coaching Platform

**1인 창작자와 공방을 위한 AI 기반 브랜드·콘텐츠 제작 코칭 플랫폼**

DEPTH는 자신의 작품과 제작 철학을 말로 표현하기 어려운 창작자가 브랜드 방향을 정리하고, 상품 소개글을 제작·개선할 수 있도록 돕는 서비스입니다. AI가 모든 결정을 대신하는 것이 아니라, 창작자가 제공한 정보를 바탕으로 후보와 개선 제안을 제공하고 최종 선택은 창작자가 직접 합니다.

- **프로젝트:** 융합창업종합설계 기말 시연용 MVP
- **시연 주소:** [DEPTH 서비스 접속](https://frontend-production-ec9bf865.up.railway.app/)
- **개발·배포 상태:** 2026-12-08 기준 발표 목표 범위 구현 및 Railway 배포 완료 ([PR #45](https://github.com/godness999/ax-coaching-platform/pull/45), [PR #46](https://github.com/godness999/ax-coaching-platform/pull/46)). 시연용 환경이므로 운영 기간과 AI 사용 가능 여부는 배포 상태에 따라 달라질 수 있습니다.

## 1. 프로젝트 배경

1인 창작자는 작품 제작뿐 아니라 브랜드 정립, 상품 설명, 홍보 준비까지 직접 담당해야 합니다. 일반적인 AI 채팅에서는 매번 공방과 상품 정보를 다시 설명해야 하고, 생성된 글의 출처나 수정 이력을 체계적으로 관리하기 어렵습니다.

DEPTH는 문답을 통한 브랜드 정보 축적, 상품별 콘텐츠 제작, AI 검토, 결과물 저장을 하나의 흐름으로 연결하여 반복 입력을 줄이고 창작자의 의사결정을 지원합니다.

## 2. 핵심 MVP

### MVP 1. 문답 기반 브랜드 구축

- 작가·공방 프로필과 제작 이야기 입력
- AI 기반 브랜드 방향, 브랜드 표현 및 디자인 후보 제안
- 후보 비교·선택·편집·확정 및 단계별 정리
- 상품 정보와 작품 사진 등록
- 문답 진행 상태 저장 및 이어하기

### MVP 2. AI 상품 소개글 제작 및 개선

- 등록된 공방·브랜드·상품 정보를 바탕으로 제작 작업 생성
- AI 구성 제안 후보 생성 및 선택
- 상품 소개글 AI 초안 생성 또는 직접 작성
- AI 검토를 통한 개선 제안 확인, 반영 또는 보류
- 수정 이력과 확정 버전 관리
- 확정 결과물 목록·상세 조회, 복사 및 파일 내보내기

### 사용자 흐름

```mermaid
flowchart TD
    A["회원가입 / 로그인"] --> B["작가·공방 문답"]
    B --> C["브랜드 방향 및 디자인 후보 확정"]
    C --> D["상품 정보·사진 등록 및 온보딩 완료"]
    D --> E["관리 홈"]
    E --> F["상품 소개글 제작 작업"]
    F --> G["AI 구성 제안·후보 선택"]
    G --> H["AI 초안 생성 / 직접 작성"]
    H --> I["AI 검토 및 개선 제안"]
    I --> J["제안 반영·보류 / 직접 수정"]
    J --> K["소개글 확정"]
    K --> L["결과물 조회·복사·내보내기"]
```

## 3. 기술 스택

| 영역 | 기술 |
| --- | --- |
| Frontend | React 19, Vite 8, React Router 7, JavaScript, CSS |
| Backend | Java 21, Spring Boot 4.1.2, Spring MVC, Spring Data JPA, Spring Security, Bean Validation |
| Build | Gradle Wrapper 9.8.2, npm |
| Database | MySQL 8.x (로컬 개발 기준), Flyway V1~V13 |
| AI | BAZE Gateway, 서버 내 Mock Provider |
| Authentication | Spring Security 세션 인증, Argon2id, CSRF |
| Infrastructure | Docker, Nginx 1.28, Railway, HTTPS, 영구 저장 볼륨 |
| Test | JUnit 5, 격리 MySQL 통합 테스트, Node.js Test Runner, 브라우저 E2E 검증 |
| Version Control | Git, GitHub, Pull Request |

## 4. 시스템 아키텍처

```mermaid
flowchart LR
    U["사용자 브라우저"] -->|HTTPS| E["Railway Edge"]
    E --> F["Frontend · Nginx / React"]
    F -->|"/api · 사설망"| B["Backend · Spring Boot"]
    B -->|JPA / JDBC| D[("MySQL")]
    B -->|사진 저장 및 조회| V[("영구 볼륨")]
    B -->|AI 요청| A["BAZE Gateway"]
    A -->|구조화된 AI 응답| B
```

- React SPA를 Nginx에서 제공하며, 업무 API 요청은 같은 출처의 `/api`를 통해 백엔드로 전달합니다.
- 백엔드와 MySQL은 사설 네트워크에 배치하고 프런트엔드만 공개하도록 구성합니다.
- DB 스키마는 Flyway 마이그레이션으로 관리하며, 상품 사진 파일은 별도의 저장 볼륨에 보존합니다.
- 실제 AI 호출은 서버에서만 수행합니다. API 키는 프런트엔드나 저장소에 포함하지 않습니다.

## 5. 데이터 설계

| 주요 테이블 | 역할 |
| --- | --- |
| `user_account`, `creator_profile` | 회원 계정 및 계정별 창작자 프로필 |
| `onboarding_progress`, `story_answer`, `onboarding_checkpoint` | 문답 진행·답변·단계별 정리 |
| `choice_item`, `choice_candidate` | 브랜드·디자인 후보와 선택 정보 |
| `product`, `product_image`, `product_image_original` | 상품·사진 및 교체 이전 원본 정보 |
| `work_project`, `work_composition_candidate` | 제작 초안 및 AI 구성 제안 |
| `ai_job`, `ai_job_acceptance_gate` | AI 작업 상태 및 접수·실행 동시성 제어 |
| `content_document`, `content_revision` | 콘텐츠 문서와 버전·확정 정보 |
| `content_review`, `content_review_suggestion` | AI 검토 이력과 개선 제안 |

상세 설계는 [ERD 문서](backend/ERD.md)와 [Flyway 마이그레이션](backend/src/main/resources/db/migration/)을 참고합니다.

## 6. AI 처리 및 신뢰성

```mermaid
flowchart TD
    A["인증된 사용자 요청"] --> B["저장된 업무 정보 및 입력 검증"]
    B --> C["AI 작업 접수 및 상태 관리"]
    C --> D["Mock / BAZE Provider 실행"]
    D --> E["응답 구조·업무 규칙 검증"]
    E -->|성공| F["후보·초안·검토 결과 저장"]
    E -->|실패| G["실패 상태 및 오류 반환"]
    F --> H["사용자 확인·선택·편집"]
    H --> I["확정 결과 및 버전 이력 저장"]
```

| 설계 요소 | 목적 |
| --- | --- |
| 저장 자료 기반 생성 | 공방·브랜드·상품의 기존 정보를 AI 입력에 활용 |
| 입력 스냅샷 및 구조 검증 | 검토 대상 원문과 생성 출처를 고정하고 잘못된 응답을 방지 |
| 비동기 AI 작업 및 상태 조회 | 외부 AI 응답을 기다리는 동안 진행·실패 상태 관리 |
| 멱등성 및 실행 제한 | 중복 접수와 과도한 동시 실행 방지 |
| 버전 관리 | 직접 수정·AI 생성·검토 반영 결과를 구분하여 보존 |
| 사용자 최종 결정 | AI 제안을 자동 확정하지 않고 선택·편집·반영 여부를 사용자가 결정 |

AI 결과는 내용의 사실성이나 품질을 완전히 보장하지 않으므로 최종 검토와 확정은 사용자가 수행합니다.

## 7. 보안 및 검증

- Argon2id 비밀번호 해시, 서버 세션 및 CSRF 보호
- 서버에서 결정한 창작자 프로필을 기준으로 계정별 업무 데이터 접근 제한
- 운영 환경 HTTPS·Secure·HttpOnly 세션 쿠키
- 외부 AI 호출 실패 처리, 입력·응답 검증, 전역 AI 작업 한도
- 백엔드 단위 테스트, 격리 MySQL 통합 검증, 프런트엔드 테스트 및 실서버 브라우저 검증

발표 목표 범위에 대한 최종 실서버 통합 검증은 [PR #45](https://github.com/godness999/ax-coaching-platform/pull/45), 실제 Railway 배포 확인 기록은 [PR #46](https://github.com/godness999/ax-coaching-platform/pull/46)을 참고합니다. 이 기록은 전체 운영 환경에 대한 보안 인증이나 AI 결과 품질 보증을 의미하지 않습니다.

## 8. 로컬 실행

### 사전 준비

- Git, Java 21, Node.js 24 및 npm
- MySQL 8.x 및 개발용 데이터베이스와 계정
- 저장소 밖에 생성한 상품 사진 저장 폴더

```powershell
git clone https://github.com/godness999/ax-coaching-platform.git
cd ax-coaching-platform
git switch develop
Copy-Item .env.example .env
```

루트의 `.env`를 개발 환경에 맞게 설정합니다. 아래는 예시이며 실제 DB 이름·계정·경로에 맞게 수정해야 합니다.

```dotenv
DB_URL=jdbc:mysql://127.0.0.1:3306/ax_coaching
DB_USERNAME=your_db_user
DB_PASSWORD=your_db_password
PRODUCT_IMAGE_STORAGE_ROOT=C:/ax-coaching-data/product-images
AI_PROVIDER=mock
```

MySQL 데이터베이스와 사진 디렉터리를 먼저 생성하고 접근 권한을 확인합니다. 신규 DB에는 서버 시작 시 Flyway가 스키마를 생성합니다. 기존 DB를 사용할 경우 마이그레이션 전 백업 및 호환성 확인이 필요합니다.

### 백엔드 실행

루트에서 별도 PowerShell을 열어 실행합니다.

```powershell
cd backend
.\gradlew.bat bootRun
```

백엔드 주소: `http://127.0.0.1:8080`

### 프런트엔드 실행

루트에서 다른 PowerShell을 열어 실행합니다.

```powershell
cd frontend
npm ci
npm run dev
```

서비스 주소: [http://127.0.0.1:5173](http://127.0.0.1:5173)

Vite 개발 서버는 `/api` 요청을 로컬 백엔드로 전달합니다.

### 실제 AI 연동 (선택)

기본 Mock 모드는 외부 AI 호출 없이 개발 및 기능 확인이 가능합니다. 실제 BAZE API를 사용하려면 루트 `.env`를 다음과 같이 설정하고 백엔드를 재시작합니다.

```dotenv
AI_PROVIDER=baze
BAZE_BASE_URL=https://api.baze.co/v1/gateway
BAZE_API_KEY=your_baze_api_key
BAZE_MODEL=your_available_model_id
```

키를 발급한 게이트웨이와 실제 사용 가능한 모델 ID를 설정해야 합니다. 외부 호출에는 비용이 발생할 수 있습니다. `.env`, API 키, 비밀번호는 커밋하지 않습니다.

### 테스트 및 빌드

백엔드 디렉터리:

```powershell
.\gradlew.bat test
.\gradlew.bat bootJar
```

MySQL 통합 테스트는 별도의 허용된 격리 테스트 스키마와 `TEST_DB_URL`, `TEST_DB_USERNAME`, `TEST_DB_PASSWORD` 설정이 필요합니다. 운영·일반 개발 DB에서 실행하지 않습니다.

```powershell
.\gradlew.bat integrationTest
```

프런트엔드 디렉터리:

```powershell
npm test
npm run lint
npm run build
```

## 9. 프로젝트 구조

```text
ax-coaching-platform/
├── backend/
│   ├── src/main/java/com/axcoaching/backend/
│   │   ├── ai/          # AI 작업 및 Provider
│   │   ├── auth/        # 회원가입·세션 인증
│   │   ├── coaching/    # 콘텐츠 검토·개선 제안
│   │   ├── onboarding/  # 문답·후보·진행 상태
│   │   ├── product/     # 상품·사진
│   │   ├── profile/     # 창작자 프로필
│   │   ├── work/        # 제작 작업
│   │   └── writing/     # 구성 제안·소개글·결과물
│   ├── src/main/resources/db/migration/
│   ├── src/test/
│   ├── API.md
│   ├── ERD.md
│   └── Dockerfile
├── frontend/
│   ├── src/
│   │   ├── app/
│   │   ├── components/
│   │   ├── pages/
│   │   ├── services/
│   │   └── styles/
│   ├── tests/
│   ├── DESIGN.md
│   └── Dockerfile
├── docs/
│   ├── deployment/
│   ├── design/
│   ├── reference/
│   └── verification/
├── .env.example
└── README.md
```

## 10. 배포 및 관련 문서

| 문서 | 내용 |
| --- | --- |
| [API 명세](backend/API.md) | 요청·응답, 오류, 인증·소유권 계약 |
| [ERD](backend/ERD.md) | 데이터 구조 및 저장 정책 |
| [프런트엔드 디자인](frontend/DESIGN.md) | 화면·컴포넌트 및 디자인 기준 |
| [Railway 배포 가이드](docs/deployment/RAILWAY.md) | Docker, 환경 변수, 네트워크 및 볼륨 설정 |
| [검증 기록](docs/verification/) | 기능별 테스트 및 통합 검증 기록 |
| [최종 실서버 검증](docs/verification/ui-7/README.md) | UI-7 핵심 사용자 흐름과 계정 격리 검증 |

배포 가이드는 DEPLOY-1 작성 시점의 절차를 담고 있으며, 실제 배포 완료 기록은 PR #46에 있습니다. AI 사용량 및 Railway 크레딧을 모니터링하고, 시연 후 필요한 데이터 백업과 비용 정리를 수행합니다.

## 11. 개발 범위 및 향후 확장

현재 MVP는 브랜드 구축, 상품 소개글 작성·검토·개선, AI 구성 제안 및 결과물 관리까지 구현했습니다. 일부 관리 메뉴에는 디자인 및 준비 화면이 존재하나 아래 기능은 발표 목표의 실제 서버 연동 범위에 포함되지 않습니다.

- 공방·상품 AI 진단
- 펀딩 준비 및 점검
- SNS 신규 콘텐츠 생성 및 자동 발행
- 외부 판매 채널 연동
- 고객 반응 분석 및 후속 운영 기능

현재는 교육·발표용 MVP이며, 장기 상용 운영을 위해서는 운영 모니터링, 백업·복구, 사용량 제한 및 추가 보안 검증이 필요합니다.
