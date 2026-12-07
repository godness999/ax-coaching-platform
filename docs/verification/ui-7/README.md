# UI-7 최종 실서버 통합 검증 (2026-12-07~08)

HEAD `8a786cf`(origin/develop과 같음, PR #44 병합 직후)의 `fix/final-integration-verification`에서 수행했다. 제품 코드·마이그레이션·보안 설정·프론트 소스 변경은 없다(시험 코드·검증 스크립트·문서만 변경). 실제 외부 AI 호출은 0회이며 서버 AI는 mock(`AI_PROVIDER=mock`, `BAZE_API_KEY` 비움)이다.

## 시험 환경 (UI-7A)

- 스키마: `ax_coaching_auth_isolated_test`(Flyway V1~V13, `lib.cjs`의 `SCHEMA`). 새 전용 스키마는 만들지 않았다(`ax_isolated_test` 계정에 `CREATE DATABASE` 권한 없음). 대신 **라이브 서버와 Gradle 통합 시험을 같은 스키마에서 동시에 돌리지 않았다**: 라이브 흐름 → 서버·Vite 종료 → Gradle 시험 순서다.
- `ax_coaching_isolated_test`(V9 계열 이름이지만 현재 V13): `ai_job` AUTO_INCREMENT가 BIGINT 최대(9223372036854775807)에 도달해 새 작업 행을 더 만들 수 없다. 이 스키마는 DROP·TRUNCATE·ALTER하지 않았고 이번 시험에도 쓰지 않았다. **별도 정리가 필요하다**(소유자 승인 뒤 스키마 재생성 또는 AUTO_INCREMENT 재설정). 같은 값이 필요한 시험은 `TEST_DB_URL`을 `ax_coaching_auth_isolated_test`로 바꿔 실행한다(`TEST_DB_URL`의 기본 사용자 환경 변수는 아직 `ax_coaching_isolated_test`를 가리킨다).
- `ProductDescriptionDocumentMysqlTest`: V1~V9 고정 기대값 2건(`containsExactly("1"..."9")`)을 `startsWith(V1~V9)`로 바꿨다. 체크섬 검증·미적용 없음·V1~V9 선두 순서 검사는 그대로라 마이그레이션 누락·변경 감지 목적은 유지된다. 라이브 서버가 꺼진 `ax_coaching_auth_isolated_test`에서 이 클래스 7건과 W2-7에서 간헐 실패하던 `ProductDescriptionSourceChangedMysqlTest` 5건이 모두 통과했다(원인은 라이브 서버 워커가 시험의 PENDING 작업을 가져간 것으로 확인: 서버 종료 뒤 통과).

## 실행 절차

`../auth-frontend/lib.cjs` 머리말과 같다. 이번 실행: 백엔드 `java -jar backend-0.0.1-SNAPSHOT.jar --ai.provider=mock --ai.mock-delay=PT3S --ai.rate-limit=200 --ai.max-unfinished=50`(DB·사진 저장 폴더는 환경 변수로 지정), Vite 5187.

```
PW_CORE=<playwright-core> BASE=http://127.0.0.1:5187 OUT=<git 제외 폴더> node e2e-flow.cjs --isolated
```

`OUT`에 대표 화면 1280×720·390×844 사진과 내려받은 TXT가 남는다(쿠키·토큰은 기록하지 않음). 이번 사진은 `tmp/ui-7-evidence/`(git 제외)에 복사했다.

## 결과

| 검증 | 결과 |
| --- | --- |
| `e2e-flow.cjs` (UI-7B~D, 13개 PASS 줄) | **PASS**. 첫 실행 3회는 스크립트 결함으로 실패했고(디자인 화면 로딩 경쟁, 사진 바이너리 요청의 `Accept: application/json` → 400) 제품 결함은 아니다. 고친 뒤 처음부터 다시 실행해 통과했다. |
| `auth-frontend/account-isolation.cjs` (7단계) | **PASS**. 첫 실행은 UI-R4 이후 사라진 `footer` 선택자 때문에 실패해 선택자만 현재 구조로 고쳤다(기대값·검증 목적 불변). |
| `w2-7/live-results.cjs` (13 PASS 줄) | **PASS** (수정 없음) |
| `server-writing/verify-export.cjs` (모의 HTTP, 모든 PASS 줄 + 마지막 `PASS verify-export`) | **PASS**. 내보내기 3단계 마법사(형식 → 옵션·확인 → 파일 받기)에 맞춰 조작 순서·선택자만 고쳤고 검증 목적(확정본·선택 버전 보호·미확정 제외·파일 본문 정확성·쓰기 요청 방지)은 그대로다. 모의 서버에 W2-5B·W3-2 이후 화면이 읽는 두 GET의 빈 응답을 더했다. |
| Gradle `integrationTest`(위 2개 클래스 12건) | PASS (0 FAIL·0 SKIP) |
| `npm test` 14건·`npm run lint`·`npm run build`·`bootJar`·`git diff --check` | PASS |

`e2e-flow.cjs`가 확인하는 것: 비인증 보호 화면·API 401, 화면 가입·로그인, 미완료 계정의 관리 화면 6곳 차단, 문답 서버 완료와 사진 저장, `/home`·새로고침·재로그인·공방·상품 사진·브랜드 디자인·결과물 화면의 실제 자료, `/work/new` 생성·저장·재개, 3단계 AI 구성 제안(접수 1회·3중 팔각형·후보 선택 저장), 4단계 AI 초안(`AI_GENERATED`)과 직접 수정(`MANUAL_EDIT`), 5단계 AI 검토와 제안 반영(`REVIEW_APPLIED`, 과거 버전 보존, 자동 확정 없음), 사용자 확정 → 6·7단계, TXT 내보내기, 결과물 목록(미확정 제외·상품 소개글 탭·과거/최신 확정본 구분·상세·작업 복귀·과거 버전 내보내기), 계정 B의 목록·직접 접근(11건 모두 404)·사진·비인증(401)·같은 탭 계정 전환의 화면·저장소 격리.

## 실행하지 않은 검증 (NOT RUN)

- `server-writing/live.cjs`·`live-editor.cjs`·`live-flow.cjs`·`live-confirm.cjs`·`live-export.cjs`·`live-generation.cjs`·`live-zoom.cjs`·`live-results.cjs`·`live-review-applied.cjs`, `server-products/*`: 인증 도입 전의 `server-products/common.cjs`(로그인 세션 없음, 스키마 `ax_coaching_isolated_test` 고정)를 쓴다. 완전한 현대화는 별도 작업이라 하지 않았다. 생성·편집·확정·내보내기는 `e2e-flow.cjs`와 `w2-7/live-results.cjs`가 같은 목적을 충족한다.
- `server-work/verify.cjs`·`management-layout/verify-flows.cjs`·`server-entry`·`server-checkpoints`·`server-choices` 등 기존 노후 스크립트: UI-7 핵심 검증에 필요하지 않아 수정·실행하지 않았다.
- `w2-6/live-baze-*.cjs`·`server-writing/live-baze.cjs`: 실제 BAZE 호출이라 실행하지 않았다.
- 백엔드 전체 `test`·`integrationTest`, `FlywayEmptySchemaServerMysqlTest`·`FlywayV9UpgradeMysqlTest`(전용 스키마 없음).

## 남은 위험

- `ax_coaching_isolated_test`의 `ai_job` AUTO_INCREMENT 소진(위): 사용자 승인 뒤 정리 필요.
- 시험 환경에서 MySQL `max_connections`(151) 여유가 작다는 이전 기록(W2-4)은 이번에도 해소하지 않았다. 이번 실행에서는 연결 거절을 관찰하지 않았다.
- 실제 외부 AI 품질 검증은 이전 W1·W2-6·W3-2 기록의 범위다. 이번 mock 검증 화면을 실제 AI 품질의 증거로 쓰지 않는다.
