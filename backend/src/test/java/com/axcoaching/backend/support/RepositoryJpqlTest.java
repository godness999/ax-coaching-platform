package com.axcoaching.backend.support;

import com.axcoaching.backend.ai.entity.AiJob;
import com.axcoaching.backend.ai.repository.AiJobRepository;
import com.axcoaching.backend.onboarding.entity.ChoiceCandidate;
import com.axcoaching.backend.onboarding.entity.ChoiceItem;
import com.axcoaching.backend.onboarding.entity.OnboardingCheckpoint;
import com.axcoaching.backend.onboarding.entity.OnboardingProgress;
import com.axcoaching.backend.onboarding.entity.StoryAnswer;
import com.axcoaching.backend.onboarding.repository.ChoiceCandidateRepository;
import com.axcoaching.backend.onboarding.repository.ChoiceItemRepository;
import com.axcoaching.backend.onboarding.repository.OnboardingCheckpointRepository;
import com.axcoaching.backend.onboarding.repository.OnboardingProgressRepository;
import com.axcoaching.backend.onboarding.repository.StoryAnswerRepository;
import com.axcoaching.backend.profile.entity.CreatorProfile;
import com.axcoaching.backend.product.entity.Product;
import com.axcoaching.backend.product.entity.ProductImage;
import com.axcoaching.backend.product.repository.ProductImageRepository;
import com.axcoaching.backend.product.repository.ProductRepository;
import com.axcoaching.backend.profile.repository.CreatorProfileRepository;
import com.axcoaching.backend.work.entity.WorkProject;
import com.axcoaching.backend.work.repository.WorkProjectRepository;
import com.axcoaching.backend.writing.entity.ContentDocument;
import com.axcoaching.backend.writing.entity.ContentRevision;
import com.axcoaching.backend.writing.repository.ContentDocumentRepository;
import com.axcoaching.backend.writing.repository.ContentRevisionRepository;
import jakarta.persistence.EntityManager;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import org.hibernate.SessionFactory;
import org.hibernate.cfg.Configuration;
import org.junit.jupiter.api.Test;
import org.springframework.data.jpa.repository.Query;
import static org.assertj.core.api.Assertions.*;

/**
 * DB-free semantic check of every JPQL {@code @Query} in the repositories against the entity metamodel
 * (Hibernate boots with the MySQL dialect and no JDBC access; no connection is opened). Spring Data
 * validates these only when the JPA context starts, which needs MySQL. Native SQL, constraints,
 * locking and results still need the isolated MySQL tests.
 */
class RepositoryJpqlTest {
    private static final List<Class<?>> ENTITIES = List.of(CreatorProfile.class, OnboardingProgress.class,
            StoryAnswer.class, ChoiceItem.class, ChoiceCandidate.class, AiJob.class, Product.class,
            ProductImage.class, OnboardingCheckpoint.class, WorkProject.class, ContentDocument.class,
            ContentRevision.class);
    private static final List<Class<?>> REPOSITORIES = List.of(CreatorProfileRepository.class,
            OnboardingProgressRepository.class, StoryAnswerRepository.class, ChoiceItemRepository.class,
            ChoiceCandidateRepository.class, AiJobRepository.class, ProductRepository.class,
            ProductImageRepository.class, OnboardingCheckpointRepository.class, ContentDocumentRepository.class,
            ContentRevisionRepository.class, WorkProjectRepository.class);

    @Test void everyJpqlQueryParsesAgainstTheEntityModel() {
        Configuration configuration = new Configuration();
        ENTITIES.forEach(configuration::addAnnotatedClass);
        configuration.setProperty("hibernate.dialect", "org.hibernate.dialect.MySQLDialect");
        configuration.setProperty("hibernate.boot.allow_jdbc_metadata_access", "false");
        configuration.setProperty("hibernate.hbm2ddl.auto", "none");
        configuration.setProperty("jakarta.persistence.validation.mode", "none");

        List<String> checked = new ArrayList<>();
        try (SessionFactory factory = configuration.buildSessionFactory();
             EntityManager em = factory.createEntityManager()) {
            assertThatThrownBy(() -> em.createQuery("select i.noSuchAttribute from ChoiceItem i"))
                    .as("control: semantic analysis is active without a connection").isInstanceOf(RuntimeException.class);
            for (Class<?> repository : REPOSITORIES) {
                for (Method method : repository.getDeclaredMethods()) {
                    Query query = method.getAnnotation(Query.class);
                    if (query == null || query.nativeQuery()) continue;
                    String name = repository.getSimpleName() + "." + method.getName();
                    assertThatCode(() -> em.createQuery(query.value())).as(name).doesNotThrowAnyException();
                    checked.add(name);
                    if (!query.countQuery().isEmpty()) {
                        assertThatCode(() -> em.createQuery(query.countQuery())).as(name + " count")
                                .doesNotThrowAnyException();
                        checked.add(name + " count");
                    }
                }
            }
        }
        assertThat(checked).contains("ChoiceItemRepository.findSelectionsByGroup",
                "ChoiceItemRepository.findByPendingAiJobIdForUpdate",
                "ChoiceCandidateRepository.findByItemAndIdForUpdate", "ChoiceCandidateRepository.findMaxGenerationNo",
                "AiJobRepository.findIdsByStatusStartedBefore", "ChoiceItemRepository.findGroupForUpdate",
                "OnboardingCheckpointRepository.findByProfileAndStageForUpdate",
                "ContentDocumentRepository.findResultDocumentForUpdate", "ContentRevisionRepository.findMaxRevisionNo",
                "ContentRevisionRepository.findByIdAndDocumentId", "ContentRevisionRepository.findResults",
                "ContentRevisionRepository.findResults count", "ContentRevisionRepository.findResultById",
                "ProductRepository.findAllByCreatorProfileIdInCreationOrder",
                // D-ON-01 reads
                "ChoiceItemRepository.findAllByProfileInDisplayOrder",
                "ChoiceCandidateRepository.findCurrentBundlesByProfile",
                "OnboardingCheckpointRepository.findAllByProfileInStageOrder",
                "ProductImageRepository.findCurrentPhotosByCreatorProfileId",
                "ContentDocumentRepository.findResultHeads",
                // W1-1-2 product descriptions and the work share lock
                "ContentDocumentRepository.findProductDescriptionByWorkProjectId",
                "ContentDocumentRepository.findProductDescriptionById",
                "ContentDocumentRepository.findProductDescriptionByIdForUpdate",
                "WorkProjectRepository.findByIdAndCreatorProfileIdForShare",
                "WorkProjectRepository.findPageByCreatorProfileId", "WorkProjectRepository.findPageByCreatorProfileId count",
                "WorkProjectRepository.findByIdAndCreatorProfileIdForUpdate",
                // W1-2-2 version list (count queries are derived by Spring Data, checked in MySQL)
                "ContentRevisionRepository.findPageByDocumentId",
                "ContentRevisionRepository.findConfirmedPageByDocumentId");
    }
}
