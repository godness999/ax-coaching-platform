# Railway 배포 안내 (DEPLOY-1)

2026-12-10 기말 시연까지 Railway 무료 체험(Trial, 크레딧 $5·30일)에서 DEPTH를 운영하기 위한 절차다. 장기 운영·대규모 트래픽은 고려하지 않는다.
이 문서와 저장소의 배포 파일은 **실제 Railway에서 아직 검증하지 않았다**(DEPLOY-1은 로컬 Docker 격리 환경까지 확인, 실제 배포 검증은 DEPLOY-2).
Railway 화면 이름은 2026-12-08에 확인한 공식 문서(docs.railway.com) 기준이며 바뀔 수 있다.

## 1. 구성

```
브라우저 ──HTTPS──▶ Railway Edge ──▶ frontend (Nginx, PORT=8080)  ← 공개 도메인은 여기 하나
                                       │  /            → React 빌드(SPA, 모르는 경로는 index.html)
                                       │  /healthz     → 200 ok (Railway 상태 확인용)
                                       └─ /api/*       → http://backend.railway.internal:8080 (사설망)
                                                           backend (Spring Boot, Java 21, PORT=8080)
                                                           │  볼륨 /data → 사진 /data/product-images
                                                           └─ jdbc:mysql://mysql.railway.internal:3306/railway (사설망)
                                                              MySQL (Railway 템플릿, 자체 볼륨)
```

| 서비스 이름(그대로 쓸 것) | 출처 | Root Directory | 빌드 | 공개 도메인 | 볼륨 |
| --- | --- | --- | --- | --- | --- |
| `MySQL` | Railway MySQL 템플릿 | - | 템플릿 이미지 | 만들지 않음(TCP Proxy 없음) | 템플릿이 자동 생성 |
| `backend` | GitHub 저장소 | `/backend` | `backend/Dockerfile` | **만들지 않음** | `/data` |
| `frontend` | GitHub 저장소 | `/frontend` | `frontend/Dockerfile` | 생성(HTTPS) | 없음 |

- 브라우저는 frontend 도메인 하나만 본다. `/api`가 같은 출처이므로 세션 쿠키·CSRF 헤더가 그대로 동작하고 CORS 설정이 필요 없다.
- 서비스 이름을 바꾸면 아래 참조 변수(`${{MySQL.…}}`, `${{backend.…}}`)의 이름도 같이 바꿔야 한다.
- Railway의 Config as Code(`railway.toml`)는 공식 문서에서 사용 중단(deprecated)으로 안내하므로 쓰지 않는다. 모든 설정은 서비스 Settings·Variables 화면에서 한다.
- Railway가 `Dockerfile`(대문자 D)을 Root Directory 바로 아래에서 찾으므로 `RAILWAY_DOCKERFILE_PATH`는 설정하지 않는다.

## 2. 저장소의 배포 파일

| 파일 | 역할 |
| --- | --- |
| `backend/Dockerfile` | JDK 21에서 Gradle Wrapper `bootJar` → JRE 21 실행 이미지. `SPRING_PROFILES_ACTIVE=prod`, 메모리 옵션 `JAVA_OPTS` |
| `backend/deploy/docker-entrypoint.sh` | 사진 경로 확인(절대 경로·볼륨 안·쓰기 가능) 뒤 비특권 사용자 `app`으로 서버 실행 |
| `backend/src/main/resources/application-prod.properties` | 컨테이너 전용 설정: `::` 바인딩, `PORT`, Secure 쿠키, 프록시 헤더 신뢰 범위, 스레드·연결 풀 |
| `backend/.dockerignore`, `frontend/.dockerignore` | 이미지에 `.env`·빌드 산출물·`node_modules`를 넣지 않음 |
| `frontend/Dockerfile` | `npm ci` → `npm run build` → Nginx 1.28 |
| `frontend/deploy/nginx/default.conf.template` | SPA·`/api` 프록시·`/healthz`·오류 envelope |
| `frontend/deploy/nginx/18-depth-config.envsh` | 시작 시 `PORT`·`BACKEND_URL` 확인, 시연용 Basic Auth 준비 |

로컬 개발 방식은 그대로다: `backend`에서 `./gradlew bootRun`(127.0.0.1:8080, 루트 `.env`), `frontend`에서 `npm run dev`(Vite 프록시). `prod` 프로필은 Docker 이미지 안에서만 켜진다.

## 3. 환경 변수

`🔒`는 Railway에서 **Sealed**로 저장할 값이다(값 오른쪽 메뉴 → Seal; 이후 화면·API에서 다시 볼 수 없으므로 원본은 따로 안전하게 보관). 비밀값을 문서·커밋·스크린샷·채팅에 남기지 않는다.

### backend

| 이름 | 값(그대로 입력) | 설명 |
| --- | --- | --- |
| `DB_URL` | `jdbc:mysql://${{MySQL.MYSQLHOST}}:${{MySQL.MYSQLPORT}}/${{MySQL.MYSQLDATABASE}}` | 사설망 주소. `MYSQL_PUBLIC_URL`을 쓰지 않는다 |
| `DB_USERNAME` | `${{MySQL.MYSQLUSER}}` | |
| `DB_PASSWORD` | `${{MySQL.MYSQLPASSWORD}}` | 참조 변수라 값이 직접 노출되지 않는다 |
| `PORT` | `8080` | 직접 지정해 frontend의 `BACKEND_URL`·Healthcheck 포트를 고정 |
| `PRODUCT_IMAGE_STORAGE_ROOT` | `/data/product-images` | 볼륨(`/data`) 안의 하위 폴더. 시작 스크립트가 만들고 쓰기를 확인 |
| `AI_PROVIDER` | `mock` (시연 직전에 `baze`) | `mock`은 외부 호출·과금 없음 |
| `BAZE_API_KEY` 🔒 | (발급받은 키) | `AI_PROVIDER=baze`일 때만 필요 |
| `BAZE_BASE_URL` | `https://api.baze.co/v1/gateway` | 키를 발급한 환경의 게이트웨이(다르면 401) |
| `BAZE_MODEL` | (`GET {BAZE_BASE_URL}/models/`로 확인한 ID) | 기본값 없음 |

선택 변수(설정하지 않으면 아래 기본값):

| 이름 | 기본값 | 설명 |
| --- | --- | --- |
| `SESSION_COOKIE_SECURE` | `true` (prod) | HTTPS에서만 세션 쿠키 전송. 로컬 HTTP로 이미지를 시험할 때만 `false` |
| `JAVA_OPTS` | `-XX:+UseSerialGC -Xms64m -Xmx400m -XX:MaxMetaspaceSize=192m -XX:ReservedCodeCacheSize=64m -XX:MaxDirectMemorySize=64m -XX:+ExitOnOutOfMemoryError` | 메모리 상한. 바꾸면 전체 값을 다시 적는다 |
| `AI_RATELIMIT` | `5` | 모든 계정 합산 60초당 AI 접수 수(`ai.rate-limit`). 환경 변수 이름에는 하이픈 없이 `AI_RATELIMIT` |
| `AI_MAXUNFINISHED` / `AI_MAXRUNNING` | `10` / `2` | 전체 미완료·동시 실행 한도(`ai.max-unfinished`·`ai.max-running`) |
| `BAZE_REQUEST_TIMEOUT` 등 | `.env.example` 참고 | |

`SPRING_PROFILES_ACTIVE=prod`는 이미지에 들어 있으므로 설정하지 않는다. `.env` 파일은 이미지에 없고 필요도 없다(`spring.config.import=optional:file:../.env`).

### frontend

| 이름 | 값(그대로 입력) | 설명 |
| --- | --- | --- |
| `BACKEND_URL` | `http://${{backend.RAILWAY_PRIVATE_DOMAIN}}:${{backend.PORT}}` | 결과는 `http://backend.railway.internal:8080`. `https`·경로·끝 `/` 없이 |
| `PORT` | `8080` | 공개 도메인의 Target Port와 같게 |
| `BASIC_AUTH_USER` | (시연용 아이디, `:` 없이) | 둘 다 설정하면 사이트 전체에 Basic Auth, 둘 다 비우면 끔 |
| `BASIC_AUTH_PASSWORD` 🔒 | (시연용 비밀번호) | 하나만 설정하면 컨테이너가 시작을 거부 |

`BACKEND_URL`은 컨테이너 시작 때 Nginx 설정에 들어가며 빌드 결과물(JS)에는 들어가지 않는다. 브라우저는 백엔드 주소를 모른다.

### MySQL

템플릿이 만든 변수(`MYSQLHOST`·`MYSQLPORT`·`MYSQLUSER`·`MYSQLPASSWORD`·`MYSQLDATABASE`·`MYSQL_URL` 등)를 그대로 둔다. 직접 고치지 않는다.

## 4. 따라 하기

### 4.1 프로젝트와 MySQL

1. https://railway.com → **New Project** → **Deploy MySQL**(또는 빈 프로젝트에서 **+ Create → Database → MySQL**).
2. 서비스 이름이 `MySQL`인지 확인한다(다르면 Settings에서 `MySQL`로 바꾼다).
3. MySQL 서비스 → **Settings → Networking**에 Public Networking(TCP Proxy)이 **없는지** 확인한다. 템플릿은 기본이 사설이며, 있다면 삭제한다(외부 트래픽은 과금되고 DB가 인터넷에 노출된다).
4. **Deploy Logs**에서 `ready for connections. Version: '…'`를 찾아 MySQL 버전을 기록한다. 로컬 개발·시험은 8.0.44, DEPLOY-1 Docker 검증은 8.4.13이다. 9.x이면 Flyway 기동 로그의 경고를 확인한다(5.4절).

### 4.2 backend

1. 프로젝트 캔버스 → **+ Create → GitHub Repo** → `godness999/ax-coaching-platform`(처음이면 Railway GitHub App에 저장소 접근 허용).
2. 생성된 서비스 이름을 `backend`로 바꾼다(Settings 맨 위).
3. **Settings → Source**
   - Root Directory: `/backend`
   - Branch: 배포할 브랜치(발표용으로 병합한 브랜치. 이 작업은 `chore/railway-deployment`에 있고 아직 커밋·병합 전)
4. **Settings → Build**: Builder가 Dockerfile로 잡히는지 확인(Root Directory에 `Dockerfile`이 있으면 자동).
5. **볼륨**: 캔버스에서 backend 서비스를 오른쪽 클릭(또는 ⌘K/Ctrl+K) → **Attach Volume**(Create Volume) → Mount Path `/data`.
   - 볼륨이 없으면 시작 스크립트가 `No volume is attached…`로 멈춘다(재배포 때 사진이 사라지는 것을 막기 위함).
6. **Variables**: 3장의 backend 표를 입력한다. Raw Editor에 붙일 때는 아래 형식(비밀값은 붙인 뒤 Seal):
   ```
   DB_URL=jdbc:mysql://${{MySQL.MYSQLHOST}}:${{MySQL.MYSQLPORT}}/${{MySQL.MYSQLDATABASE}}
   DB_USERNAME=${{MySQL.MYSQLUSER}}
   DB_PASSWORD=${{MySQL.MYSQLPASSWORD}}
   PORT=8080
   PRODUCT_IMAGE_STORAGE_ROOT=/data/product-images
   AI_PROVIDER=mock
   BAZE_BASE_URL=https://api.baze.co/v1/gateway
   ```
7. **Settings → Deploy**
   - Healthcheck Path: `/actuator/health` (응답 200 `{"groups":["liveness","readiness"],"status":"UP"}`, DB 연결까지 확인, 상세 정보 없음)
   - Healthcheck Timeout: 기본 300초 유지(Flyway V1~V13 + 기동에 여유)
   - Restart Policy: On Failure
   - Replicas: 1(볼륨이 있으면 복제본을 쓸 수 없다)
   - Serverless(앱 슬리핑): **끈다**(발표 중 첫 요청 지연·502 방지)
8. **Settings → Networking**: Public Networking에 도메인을 **만들지 않는다**. Private Networking에 `backend.railway.internal`이 보이면 된다.
9. **Deploy**. Deploy Logs에서 순서대로 확인한다.
   - `[entrypoint] photo storage ready: /data/product-images`
   - Flyway `Successfully applied 13 migrations`(첫 배포) 또는 `Schema … is up to date`
   - `The following 1 profile is active: "prod"`, `Tomcat started on port 8080`
   - Healthcheck 성공 뒤 상태가 Active

### 4.3 frontend

1. **+ Create → GitHub Repo** → 같은 저장소 → 이름 `frontend`.
2. Root Directory `/frontend`, Branch는 backend와 같은 브랜치.
3. **Variables**:
   ```
   BACKEND_URL=http://${{backend.RAILWAY_PRIVATE_DOMAIN}}:${{backend.PORT}}
   PORT=8080
   BASIC_AUTH_USER=<시연용 아이디>
   BASIC_AUTH_PASSWORD=<시연용 비밀번호>   ← 저장 후 Seal
   ```
4. **Settings → Deploy**: Healthcheck Path `/healthz`, Restart Policy On Failure, Replicas 1, Serverless 끔.
5. **Settings → Networking → Public Networking → Generate Domain** → Target Port `8080`. `https://<이름>.up.railway.app`이 생긴다.
6. Deploy Logs에서 `[depth] Basic Auth is on.`과 Nginx 시작을 확인한다. `[depth] BACKEND_URL …`로 멈추면 변수 형식을 고친다.

### 4.4 배포 순서와 재배포

- 첫 배포: **MySQL → backend(볼륨·변수·Healthcheck) → frontend(변수·도메인)**. frontend는 backend 주소를 요청 때마다 다시 찾으므로 backend가 나중에 재배포돼도 frontend를 다시 배포할 필요가 없다.
- 변수를 바꾸면 Railway가 변경 사항을 보여 주고 **Deploy**를 눌러야 적용된다.
- 볼륨이 붙은 서비스(backend·MySQL)는 재배포할 때 잠깐 끊긴다. 발표 직전에는 재배포하지 않는다.
- GitHub 브랜치에 push하면 자동 재배포된다. 발표 직전에는 push하지 않는다.

## 5. 배포 뒤 확인(DEPLOY-2)

### 5.1 기본 흐름

1. 공개 도메인을 연다 → Basic Auth 창 → 시연용 계정 입력.
2. 회원가입 → 로그인 → 문답 → 사진 업로드 → 새로고침해 사진이 다시 보이는지.
3. `https://<도메인>/work/new` 같은 하위 주소를 직접 열고 새로고침해도 화면이 뜨는지(SPA 처리).
4. 브라우저 개발자 도구 → Application → Cookies: `JSESSIONID`가 `HttpOnly`·`Secure`·`SameSite=Lax`인지.
5. `https://<도메인>/healthz` → `ok`(Basic Auth 없이). `https://<도메인>/actuator/health`는 SPA 화면이 나와야 정상(백엔드 상태 경로는 외부에 열려 있지 않음).
6. backend를 한 번 재배포한 뒤 이전에 올린 사진이 그대로 보이는지(볼륨 확인).

### 5.2 실제 BAZE 연결(과금)

1. backend Variables: `AI_PROVIDER=baze`, `BAZE_API_KEY`(Seal), `BAZE_BASE_URL`, `BAZE_MODEL` → Deploy.
2. 화면에서 AI 기능을 **한 번만** 실행해 결과가 오는지 본다. backend Deploy Logs에 키가 찍히지 않는지도 본다.
3. 실패하면 오류 코드로 구분한다: `AI_NOT_CONFIGURED`(키·모델 누락), BAZE 401(게이트웨이 환경 불일치), 연결 실패(아래 Limited Trial).
4. 리허설이 끝나면 발표 전까지 `AI_PROVIDER=mock`으로 되돌려 두는 것을 권장한다.

### 5.3 무료 크레딧·메모리

- **Workspace → Usage**: 남은 크레딧과 예상 사용량. 필요하면 Usage Limit(하드 리밋)을 걸어 둔다(도달하면 서비스가 내려간다).
- 각 서비스 **Metrics**: Memory가 1 GB에 붙으면 위험하다. DEPLOY-1 로컬 측정은 7장 참고.
- Trial 한도: 서비스당 RAM 1 GB, 프로젝트당 서비스 5개, **볼륨 0.5 GB**. 사진 1장 최대 5 MB이므로 사진 볼륨에는 대략 100장 미만을 가정한다.
- 크레딧이 떨어지거나 30일이 지나면 서비스가 멈춘다. 이후 Free 플랜(서비스 0.5 GB RAM, 서비스 3개, 슬리핑)으로는 이 구성이 정상 동작한다고 보장할 수 없다.

### 5.4 대표 오류

| 증상(로그) | 원인 | 조치 |
| --- | --- | --- |
| backend `No volume is attached` | 볼륨 없음 | 4.2-5 볼륨 연결(Mount Path `/data`) |
| backend `must be a sub-directory of the volume mount path` | 경로 불일치 | `PRODUCT_IMAGE_STORAGE_ROOT=/data/product-images`, Mount Path `/data` |
| backend `Could not resolve placeholder 'DB_URL'` | 변수 누락 | 3장 backend 변수 입력 |
| backend `Communications link failure` | MySQL 미기동·이름 불일치 | MySQL Active 확인, 서비스 이름이 `MySQL`인지, `DB_URL` 참조 확인 |
| backend `Public Key Retrieval is not allowed` | MySQL 인증 방식 | `DB_URL` 끝에 `?sslMode=REQUIRED` 추가(그래도 안 되면 `&allowPublicKeyRetrieval=true`) |
| backend Flyway `Validate failed`/`checksum mismatch` | 다른 스키마 상태 | DB를 지우거나 `repair`하지 말고 로그를 보존해 보고 |
| Flyway `… is newer than this version of Flyway` 경고 | MySQL 9.x | 경고만이면 진행. 오류로 멈추면 보고 |
| backend 반복 재시작·`OutOfMemoryError` | 메모리 | Metrics 확인, `JAVA_OPTS`의 `-Xmx`를 360m로 낮춤 |
| Healthcheck 실패(backend) | 기동 지연·DB 실패 | Deploy Logs의 첫 오류. Timeout 300초 유지 |
| frontend `[depth] BACKEND_URL …` | 형식 오류 | `http://${{backend.RAILWAY_PRIVATE_DOMAIN}}:${{backend.PORT}}` |
| 화면 “잠시 후 다시 시도해 주세요”, frontend 로그 `upstream … connect() failed`/`could not be resolved` | backend 중지·이름·포트 | backend Active·`PORT=8080`·이름 `backend` 확인 |
| 로그인 직후 다시 로그인 화면 | Secure 쿠키를 HTTP로 접속 | `https://` 도메인으로 접속 |
| AI 호출이 연결 실패 | Limited Trial(미인증 체험)의 외부 통신 제한 | Railway 계정 인증 상태 확인, 안 되면 `AI_PROVIDER=mock` |
| 첫 요청이 느리거나 502 | Serverless 켜짐 | 각 서비스 Serverless 끄기 |

## 6. 보안·비용 남용 방지

- **인증 유지**: 세션(서버 30분 만료)·HttpOnly·SameSite=Lax·CSRF(헤더)·계정별 데이터 격리는 그대로다. prod에서 세션 쿠키는 Secure다.
- **외부 노출**: 공개 도메인은 frontend 하나. backend·MySQL은 사설망만. backend의 `/actuator/health`는 인증 없이 열리지만(정확히 이 GET 경로만, 상세 정보 없음) Nginx가 `/api/`만 전달하므로 외부에서 닿지 않는다.
- **클라이언트 주소**: Nginx가 Railway의 `X-Real-IP`로 `X-Forwarded-For`를 덮어쓰고, backend는 사설 주소에서 온 요청의 이 헤더만 믿는다. 로그인·가입 요청 제한이 Nginx 한 주소로 묶이지 않는다. Railway가 브라우저가 보낸 `X-Real-IP`를 덮어쓰는지는 문서에 없어 DEPLOY-2에서 확인한다(위조돼도 전체 합산 한도 60회/분은 유지).
- **AI 비용**: 기존 한도는 모든 계정 합산이다(60초당 접수 5개, 미완료 10개, 동시 실행 2개). 동시에 몰리는 것은 막지만 누적 호출 수는 막지 못한다(이론상 시간당 최대 약 300회). 그래서
  1. 시연 기간에는 **Basic Auth를 켠다**(공개 URL을 아는 사람도 계정 없이 가입·AI 호출 불가).
  2. 리허설·발표 시간 외에는 `AI_PROVIDER=mock`.
  3. 필요하면 `AI_RATELIMIT`를 낮춘다(예: 2).
  4. BAZE 쪽 사용량·한도 설정이 있으면 함께 건다.
- Basic Auth 비밀번호와 BAZE 키는 Sealed 변수로만 넣는다. 저장소·이미지·로그에 없다(Basic Auth 해시는 컨테이너 안에서 시작 때 생성).

## 7. 메모리 기준(DEPLOY-1 로컬 Docker 측정)

2026-12-08 Docker Desktop(WSL2)에서 잰 값이며 Railway Metrics와 다를 수 있다.

| 서비스 | 측정 | 비고 |
| --- | --- | --- |
| backend | 기동·대표 요청 뒤 약 440 MiB(RSS 약 460 MB), 가입 24건 동시(Argon2 19 MiB씩) 최고 RSS 약 640 MB | 힙 400 MB 상한, SerialGC, Tomcat 스레드 64, Hikari 10 |
| frontend | 약 8 MiB | Nginx, 작업 프로세스는 CPU 한도에 맞춤 |
| MySQL 8.4 | 약 450 MiB | 공식 이미지 기본 설정. Railway 템플릿 설정·버전은 다를 수 있음 |

세 서비스 모두 서비스당 1 GB 안이다. backend가 Railway에서 800 MB를 넘게 유지되면 `JAVA_OPTS`의 `-Xmx`를 360m로 낮춘다. MySQL 설정 변경(버퍼 풀 축소 등)은 검증하지 않았으므로 Metrics에서 1 GB에 가까울 때만 검토한다.

## 8. 발표 뒤 백업과 비용 정리

1. **DB 백업**: MySQL 서비스의 **Backups** 탭에서 수동 백업을 만들 수 있다(Railway 안에만 보관). 로컬로 받으려면 잠시 MySQL Public Networking(TCP Proxy)을 켜고 `MYSQL_PUBLIC_URL`의 호스트·포트로 `mysqldump --single-transaction --routines --no-tablespaces -h <host> -P <port> -u <user> -p <database> > depth-railway.sql`, 끝나면 TCP Proxy를 다시 삭제한다(이 경로는 DEPLOY-2에서 확인).
2. **사진 백업**: backend 볼륨 `/data/product-images`. Railway CLI `railway ssh`로 접속해 압축·전송하는 방법은 DEPLOY-2에서 확인한다. 필요 없으면 생략.
3. **비용 정리**: 프로젝트 **Settings → Danger → Delete Project**(또는 서비스·볼륨 삭제). 체험이 끝나면 서비스는 멈추고 체험 볼륨은 만료 30일 뒤 삭제된다. 카드를 등록하지 않았다면 자동 결제는 없다. 결제 수단을 등록했다면 프로젝트 삭제와 Usage 화면의 사용량 0을 확인한다.
4. BAZE 키를 폐기·재발급할지 정한다.
