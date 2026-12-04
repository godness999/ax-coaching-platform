package com.axcoaching.backend.support;

import com.axcoaching.backend.auth.service.AuthRequestLimits;
import java.lang.reflect.Field;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * 격리 MySQL 시험의 계정 준비(AUTH-1-2B). 계정과 세션은 실제 로그인 API로만 얻고, 여기서는 그 전 단계만 맡는다.
 *
 * <ul>
 *   <li>{@link #bind}: 기존 시험 자료가 쓰는 프로필(시작 초기화의 프로필 1 등)에 로그인 계정을 붙인다. 운영 가입
 *   ({@code SignupService})은 항상 새 프로필을 만들기 때문에, 프로필 1의 기존 자료를 인증된 HTTP로 다루려면 이 방법이
 *   필요하다. 비밀번호는 운영과 같은 {@link PasswordEncoder}로 해시한다.</li>
 *   <li>{@link #resetLoginLimits}: {@link AuthRequestLimits}는 JVM 메모리에 IP·계정별 분당 횟수를 센다. 시험마다 계정을
 *   다시 만들고 로그인하므로 앞 시험들의 횟수만 지운다. 제한 판정 코드와 값은 그대로이며 인증·CSRF 검사와 무관하다. 같은
 *   JVM의 빈에만 쓸 수 있고 자식 서버 JVM의 제한은 건드리지 않는다.</li>
 * </ul>
 */
public final class TestAccounts {
    /** 시험 계정 비밀번호(15자 이상, 운영 규칙과 같음). 실제 비밀값이 아니다. */
    public static final String PASSWORD = "isolated-test-password";
    private static final AtomicInteger SEQUENCE = new AtomicInteger();

    private TestAccounts() {}

    /** 이 JVM에서 겹치지 않는 로그인 아이디(소문자·숫자·하이픈, 4~32자). */
    public static String loginId(String prefix) {
        return (prefix + "-" + Long.toString(System.nanoTime() % 1_000_000_000L, 36) + SEQUENCE.incrementAndGet())
                .toLowerCase(java.util.Locale.ROOT);
    }

    /** {@code profileId}에 계정을 붙이고 로그인 아이디를 돌려준다. 격리 스키마가 아니면 거절한다. */
    public static String bind(JdbcTemplate jdbc, PasswordEncoder encoder, long profileId, String loginId) {
        IsolatedMysqlInitializer.requireConnectedSchema(jdbc.queryForObject("SELECT DATABASE()", String.class));
        jdbc.update("INSERT INTO user_account (login_id, password_hash, creator_profile_id, created_at, updated_at) "
                + "VALUES (?, ?, ?, UTC_TIMESTAMP(6), UTC_TIMESTAMP(6))", loginId, encoder.encode(PASSWORD), profileId);
        return loginId;
    }

    /** 앞 시험의 가입·로그인 횟수를 지운다(같은 JVM의 빈만). */
    public static void resetLoginLimits(AuthRequestLimits limits) {
        try {
            Field attempts = AuthRequestLimits.class.getDeclaredField("attempts");
            attempts.setAccessible(true);
            synchronized (limits) {
                ((Map<?, ?>) attempts.get(limits)).clear();
                Field window = AuthRequestLimits.class.getDeclaredField("window");
                window.setAccessible(true);
                window.setLong(limits, Long.MIN_VALUE);
            }
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("AuthRequestLimits fields changed", e);
        }
    }
}
