package com.axcoaching.backend.support;

import java.util.ArrayList;
import java.util.List;
import org.hibernate.resource.jdbc.spi.StatementInspector;

/**
 * Test-only Hibernate {@link StatementInspector} (registered by a test context's
 * {@code hibernate.session_factory.statement_inspector} property): records the SQL Hibernate prepares on the calling
 * thread while {@link #start()} is active, unchanged. Used to show the order of locking and plain reads inside one
 * transaction; it sees every statement Hibernate issues (JPQL, derived and native queries, INSERT/UPDATE).
 */
public class RecordingStatementInspector implements StatementInspector {
    private static final ThreadLocal<List<String>> RECORDED = new ThreadLocal<>();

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
        List<String> recorded = RECORDED.get();
        if (recorded != null) recorded.add(sql);
        return sql;
    }
}
