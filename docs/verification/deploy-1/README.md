# DEPLOY-1 검증 기록 (2026-12-08)

브랜치 `chore/railway-deployment`(시작 HEAD `0ab0fdb` = `origin/develop`, 미커밋). 실제 Railway 배포는 하지 않았다(DEPLOY-2).
배포 절차는 [docs/deployment/RAILWAY.md](../../deployment/RAILWAY.md).

## 환경

- Docker Desktop 29.10.1(WSL2). 전용 네트워크 `depth-deploy1-net`, 새 MySQL `mysql:8.4`(8.4.13, 호스트 포트 없음), 이름 볼륨 `depth-deploy1-photos`.
  검증 뒤 컨테이너·네트워크·볼륨·시험 이미지를 모두 지웠다. 개발 DB·격리 시험 DB는 건드리지 않았다.
- Railway 값을 흉내 냄: backend `RAILWAY_PROJECT_ID`·`RAILWAY_VOLUME_MOUNT_PATH=/data`·`PORT=8080`·`AI_PROVIDER=mock`, 사설 이름 `backend`, frontend `BACKEND_URL=http://backend:8080`·Basic Auth 켬, `127.0.0.1:18080`에만 공개.
- DB 비밀번호·Basic Auth 비밀번호는 실행 때 무작위로 만들고 끝난 뒤 지웠다(파일·이미지 기록에 없음 확인).

## 결과

| 항목 | 결과 |
| --- | --- |
| `./gradlew compileJava bootJar test --tests 'com.axcoaching.backend.auth.*'` | 성공. `AuthControllerTest` 5건(새 `onlyTheExactHealthPathIsPublic` 포함) 등 auth 단위 시험 통과 |
| `npm run build`, `npm run lint` | 성공(기존 500 kB 청크 경고만) |
| `docker build` backend·frontend | 성공 |
| backend 시작 거부(5건) | 사진 경로 없음·상대 경로·Railway에서 볼륨 없음·볼륨 밖 경로·볼륨 루트 자체·쓰기 불가 → 모두 이유를 출력하고 종료 |
| frontend 시작 거부(3건) | `BACKEND_URL` 없음·경로 포함 `https` 주소·Basic Auth 값 하나만 → 종료 |
| 기동 | prod 프로필, 빈 MySQL 8.4에 Flyway V1~V13 적용, 8.5초, 사용자 `app`, 사진 폴더 `app` 소유 0750 |
| backend `/actuator/health`(사설망) | 200 `{"groups":["liveness","readiness"],"status":"UP"}`, `Set-Cookie` 없음. `/actuator/health/db`는 401 |
| `proxy-auth.mjs` | 25 PASS / 0 FAIL(첫 실행의 실패 2건은 스크립트 결함: 헤더 덮어쓰기 순서, 로그인 뒤 바뀐 CSRF 토큰. 제품 변경 없음) |
| `photo-ratelimit.mjs upload` | 상품 생성 201(상대 Location)·사진 업로드 201·같은 바이트 다운로드 |
| `photo-ratelimit.mjs ratelimit` | `X-Real-IP` A로 가입 5건 201·6번째 429(브라우저가 보낸 `X-Forwarded-For` 무시), B는 201 |
| backend 중지 | Nginx가 503 `SERVICE_UNAVAILABLE` JSON envelope(HTML 아님) |
| backend 컨테이너 교체(새 IP, frontend 재시작 없음) | `Schema … up to date`, 이전 사진 200 같은 바이트(볼륨 유지·이름 재조회) |
| Basic Auth 끔(변수 없음) | `/` 200, `/api/auth/csrf` 200 |
| `AI_RATELIMIT=0` | 기동 실패 `Property: ai.rate-limit / Origin: "AI_RATELIMIT"` → 환경 변수 이름이 실제로 연결됨 |
| 로컬 기본 프로필(bootJar, 임시 폴더의 `../.env`) | `127.0.0.1:8080`만 LISTEN, `.env` 읽음, 쿠키 `HttpOnly; SameSite=Lax`(Secure 없음), health 200 |
| 메모리 | backend 약 440 MiB, 가입 24건 동시 최고 RSS 약 640 MB, frontend 약 8 MiB, MySQL 약 450 MiB |
| `git diff --check`, 새 파일 공백·비밀 검색 | 문제 없음 |

`proxy-auth.mjs` 항목: `/healthz` 무인증 200, Basic Auth 401(없음·틀림·`/api`), index.html `no-cache`, SPA 하위 주소, 해시 자산 `immutable`, 없는 자산 404, 모르는 `/api` 경로가 백엔드 JSON, 외부 `/actuator/health`는 SPA, CSRF 발급, 쿠키 `Secure; HttpOnly; SameSite=Lax`, CSRF 없는 가입 403, 가입 201, 잘못된 비밀번호 401, 로그인 200·세션 ID 교체, `me` 200/401, 소유 API, 1 MiB 넘는 JSON은 백엔드 413, 7 MB 사진은 백엔드 413 `REQUEST_TOO_LARGE`, 5.5 MB 사진은 백엔드 413 `FILE_TOO_LARGE`, 17 MB는 Nginx 413 envelope, 로그아웃 뒤 401.

## 실행하지 않음

- 실제 Railway 배포·도메인·볼륨·사설망·Healthcheck·Edge 헤더(`X-Real-IP` 덮어쓰기 여부)·Railway MySQL 버전: DEPLOY-2.
- 실제 BAZE 호출(과금), 전체 `test`·`integrationTest`, 전체 화면 회귀: 이번 범위에서 제외(변경은 health 경로 허용 한 줄과 설정·배포 파일).
- MySQL 9.x에서의 Flyway 기동.

## 다시 실행

```bash
DEPTH_BASE_URL=https://<frontend 도메인> DEPTH_BASIC_USER=<아이디> DEPTH_BASIC_PASSWORD=<비밀번호> node docs/verification/deploy-1/proxy-auth.mjs
DEPTH_BASE_URL=... node docs/verification/deploy-1/photo-ratelimit.mjs upload   # after-redeploy | down | ratelimit
```

실제 서비스에서는 시험 계정이 DB에 남는다. `ratelimit`은 가입 7건을 만들고 해당 주소의 가입을 1분 막으므로 발표 직전에는 실행하지 않는다.
