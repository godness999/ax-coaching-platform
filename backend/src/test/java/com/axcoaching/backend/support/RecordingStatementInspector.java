package com.axcoaching.backend.support;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import org.hibernate.resource.jdbc.spi.StatementInspector;

/**
 * Test-only Hibernate {@link StatementInspector} (registered by a test context's
 * {@code hibernate.session_factory.statement_inspector} property): records the SQL Hibernate prepares on the calling
 * thread while {@link #start()} is active, unchanged. Used to show the order of locking and plain reads inside one
 * transaction; it sees every statement Hibernate issues (JPQL, derived and native queries, INSERT/UPDATE).
 */
public class RecordingStatementInspector implements StatementInspector {
    private static final ThreadLocal<List<String>> RECORDED = new ThreadLocal<>();
    /**
     * W2-2-3: 이 스레드가 조건에 맞는 SQL을 처음 준비할 때 한 번 실행할 동작. 새 Spring 문맥(그만큼의 DB 연결 풀)을 만들지 않고
     * 서비스 트랜잭션 도중에 다른 스레드의 커밋을 끼워 넣기 위한 것이다. 등록한 스레드에서만 실행된다.
     */
    private static final ThreadLocal<Hook> HOOK = new ThreadLocal<>();

    /** 조건과 실행할 동작 한 쌍. */
    private record Hook(Predicate<String> match, Runnable action) {}

    /**
     * W2-2-3: 이 스레드에서 {@code match}에 맞는 SQL이 처음 준비될 때(실행 직전) {@code action}을 한 번 실행하도록 등록한다.
     * 실행 뒤에는 자동으로 해제된다. 동작 안에서 다른 스레드가 실행하는 SQL에는 영향이 없다.
     */
    public static void beforeFirst(Predicate<String> match, Runnable action) {
        HOOK.set(new Hook(match, action));
    }

    /** 실행되지 않은 끼워 넣기 동작을 지운다(테스트 정리용). */
    public static void clearHook() {
        HOOK.remove();
    }

    public static void start() {
        RECORDED.set(new ArrayList<>());
    }

    /** The statements recorded on this thread since {@link #start()}, lower-cased; recording stops. */
    public static List<String> stop() {
        List<String> recorded = RECORDED.get();
        RECORDED.remove();
        return recorded == null ? List.of() : recorded.stream().map(String::toLowerCase).toList();
    }

    @Override
    public String inspect(String sql) {
        Hook hook = HOOK.get();
        if (hook != null && hook.match().test(sql.toLowerCase())) {
            HOOK.remove();
            hook.action().run();
        }
        List<String> recorded = RECORDED.get();
        if (recorded != null) recorded.add(sql);
        return sql;
    }
}
