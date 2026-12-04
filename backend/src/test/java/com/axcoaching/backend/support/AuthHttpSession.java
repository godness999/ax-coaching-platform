package com.axcoaching.backend.support;

import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 실제 HTTP 서버에 대한 한 계정·한 서버의 세션(AUTH-1-2B). 실제 인증 API만 쓴다:
 * {@code GET /api/auth/csrf} → {@code POST /api/auth/login}(CSRF 헤더) → 세션 ID 교체 뒤 CSRF 재조회.
 * 이후 요청에는 서버가 준 세션 쿠키, {@code X-Session-Context}, 변경 요청의 {@code X-CSRF-TOKEN}을 붙인다.
 *
 * <p>쿠키 저장소는 이 객체마다 따로다. 쿠키는 포트를 구분하지 않으므로, 같은 계정이라도 서버(JVM)마다 따로 로그인한 객체를
 * 써야 하고 다른 계정과 저장소를 공유하지 않는다. 세션은 서버 메모리에 있으며 JVM 사이에 공유되지 않는다.
 */
public final class AuthHttpSession {
    public static final String CSRF_HEADER = "X-CSRF-TOKEN";
    public static final String CONTEXT_HEADER = "X-Session-Context";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final HttpClient client;
    private final CookieManager cookies = new CookieManager(null, CookiePolicy.ACCEPT_ALL);
    private final int port;
    /** 로그인 직전(익명 CSRF 조회 뒤)의 세션 ID. 로그인이 세션 ID를 바꾸는지 확인하는 데만 쓴다(AUTH-2-2). */
    private String sessionIdBeforeLogin;
    private String csrf;
    private String context;
    private long profileId;
    private long accountId;

    private AuthHttpSession(int port) {
        this.port = port;
        this.client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).cookieHandler(cookies).build();
    }

    /** CSRF 토큰만 받은 비인증 세션(인증·CSRF 실패 시험용). */
    public static AuthHttpSession anonymous(int port) throws Exception {
        var session = new AuthHttpSession(port);
        session.csrf = session.fetchCsrf();
        return session;
    }

    /** 실제 로그인 API로 인증한 세션. 실패하면 상태와 오류 코드를 담아 실패한다. */
    public static AuthHttpSession login(int port, String loginId, String password) throws Exception {
        var session = anonymous(port);
        session.sessionIdBeforeLogin = session.sessionId();
        HttpResponse<String> response = session.client.send(HttpRequest.newBuilder(session.uri("/api/auth/login"))
                .timeout(Duration.ofSeconds(30)).header("Content-Type", "application/json").header(CSRF_HEADER, session.csrf)
                .POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(
                        java.util.Map.of("loginId", loginId, "password", password)))).build(),
                HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) {
            throw new AssertionError("login on port " + port + " failed: " + response.statusCode() + " " + response.body());
        }
        JsonNode data = JSON.readTree(response.body()).path("data");
        session.context = data.path("sessionContext").asString();
        session.profileId = Long.parseLong(data.path("creatorProfileId").asString());
        session.accountId = Long.parseLong(data.path("accountId").asString());
        session.csrf = session.fetchCsrf();   // 로그인이 이전 토큰을 비운다
        return session;
    }

    /** 세션 문맥 헤더와(변경 요청이면) CSRF 헤더를 붙인 사본. 쿠키는 이 객체의 클라이언트가 붙인다. */
    public HttpRequest sign(HttpRequest request) {
        HttpRequest.Builder builder = HttpRequest.newBuilder(request, (name, value) -> true);
        if (context != null) builder.header(CONTEXT_HEADER, context);
        if (!request.method().equals("GET")) builder.header(CSRF_HEADER, csrf);
        return builder.build();
    }

    public HttpResponse<String> send(HttpRequest request) throws Exception {
        return client.send(sign(request), HttpResponse.BodyHandlers.ofString());
    }

    public CompletableFuture<HttpResponse<String>> sendAsync(HttpRequest request) {
        return client.sendAsync(sign(request), HttpResponse.BodyHandlers.ofString());
    }

    /** {@link #send}와 같지만 본문을 바이트로 받는다(사진 파일 응답, AUTH-2-2). */
    public HttpResponse<byte[]> sendBytes(HttpRequest request) throws Exception {
        return client.send(sign(request), HttpResponse.BodyHandlers.ofByteArray());
    }

    /** 헤더를 덧붙이지 않고 이 세션의 쿠키만으로 보낸다(CSRF·문맥 헤더 누락 시험용). */
    public HttpResponse<String> sendUnsigned(HttpRequest request) throws Exception {
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }

    /** 실제 로그아웃 API. 이후 이 세션 쿠키는 서버에서 무효다. */
    public HttpResponse<String> logout() throws Exception {
        return send(HttpRequest.newBuilder(uri("/api/auth/logout")).timeout(Duration.ofSeconds(30))
                .POST(HttpRequest.BodyPublishers.noBody()).build());
    }

    public URI uri(String path) { return URI.create("http://127.0.0.1:" + port + path); }
    /** 지금 이 저장소의 {@code JSESSIONID} 값(없으면 null). 시험 단언용이며 출력하지 않는다. */
    public String sessionId() {
        return cookies.getCookieStore().getCookies().stream().filter(cookie -> cookie.getName().equals("JSESSIONID"))
                .map(java.net.HttpCookie::getValue).findFirst().orElse(null);
    }
    public String sessionIdBeforeLogin() { return sessionIdBeforeLogin; }
    public int port() { return port; }
    public long profileId() { return profileId; }
    public long accountId() { return accountId; }
    public String csrfToken() { return csrf; }
    public String sessionContext() { return context; }

    private String fetchCsrf() throws Exception {
        HttpResponse<String> response = client.send(HttpRequest.newBuilder(uri("/api/auth/csrf"))
                .timeout(Duration.ofSeconds(30)).GET().build(), HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) {
            throw new AssertionError("csrf on port " + port + " failed: " + response.statusCode() + " " + response.body());
        }
        JsonNode data = JSON.readTree(response.body()).path("data");
        if (!CSRF_HEADER.equals(data.path("headerName").asString())) {
            throw new AssertionError("unexpected CSRF header " + data.path("headerName"));
        }
        return data.path("token").asString();
    }
}
