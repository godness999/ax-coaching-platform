package com.axcoaching.backend.support;

import com.axcoaching.backend.onboarding.service.OnboardingInitializer;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/** 초기화와 FK 순서 정리를 공유하는 검토 통합 테스트 기반이다. */
public abstract class ReviewMysqlTestSupport {
    @Autowired protected JdbcTemplate jdbc;
    @Autowired protected EntityManager em;
    @Autowired protected TransactionTemplate tx;
    @Autowired private OnboardingInitializer initializer;

    /** 각 테스트가 커밋한 자료도 격리 DB 범위 안에서 정리한다. */
    @BeforeEach
    @AfterEach
    void resetToStartupRows() {
        IsolatedRows.deleteAll(jdbc);
        initializer.afterSingletonsInstantiated();
    }
}
