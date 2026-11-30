package com.axcoaching.backend.coaching.repository;

import com.axcoaching.backend.coaching.entity.ContentReview;
import com.axcoaching.backend.coaching.entity.ContentReviewSuggestion;
import com.axcoaching.backend.product.entity.Product;
import com.axcoaching.backend.profile.entity.CreatorProfile;
import com.axcoaching.backend.work.entity.WorkProject;
import com.axcoaching.backend.writing.entity.ContentDocument;
import com.axcoaching.backend.writing.entity.ContentRevision;
import jakarta.persistence.EntityManager;
import org.hibernate.SessionFactory;
import org.hibernate.cfg.Configuration;
import org.junit.jupiter.api.Test;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactory;

import static org.assertj.core.api.Assertions.assertThat;

/** 기존 RepositoryJpqlTest와 같은 DB 없는 Hibernate 설정으로 Spring Data의 선언 쿼리 검증을 실행한다. */
class ContentReviewRepositoryQueryTest {

    /** 검토와 제안 Repository 프록시를 생성해 페이지의 count 쿼리를 포함한 JPQL을 매핑과 대조한다. */
    @Test
    void initializesRepositoriesAndValidatesQueriesWithoutJdbc() {
        Configuration configuration = new Configuration()
                .addAnnotatedClass(CreatorProfile.class)
                .addAnnotatedClass(Product.class)
                .addAnnotatedClass(WorkProject.class)
                .addAnnotatedClass(ContentDocument.class)
                .addAnnotatedClass(ContentRevision.class)
                .addAnnotatedClass(ContentReview.class)
                .addAnnotatedClass(ContentReviewSuggestion.class);
        configuration.setProperty("hibernate.dialect", "org.hibernate.dialect.MySQLDialect");
        configuration.setProperty("hibernate.boot.allow_jdbc_metadata_access", "false");
        configuration.setProperty("hibernate.hbm2ddl.auto", "none");
        configuration.setProperty("jakarta.persistence.validation.mode", "none");

        try (SessionFactory factory = configuration.buildSessionFactory();
             EntityManager entityManager = factory.createEntityManager()) {
            JpaRepositoryFactory repositories = new JpaRepositoryFactory(entityManager);
            assertThat(repositories.getRepository(ContentReviewRepository.class)).isNotNull();
            assertThat(repositories.getRepository(ContentReviewSuggestionRepository.class)).isNotNull();
        }
    }
}
