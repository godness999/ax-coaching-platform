package com.axcoaching.backend.auth.repository;

import com.axcoaching.backend.auth.entity.UserAccount;
import java.util.Optional;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.repository.Repository;

public interface UserAccountRepository extends Repository<UserAccount, Long> {
    Optional<UserAccount> findById(Long userAccountId);

    @EntityGraph(attributePaths = "creatorProfile")
    Optional<UserAccount> findByLoginId(String normalizedLoginId);

    boolean existsByLoginId(String normalizedLoginId);

    UserAccount save(UserAccount account);
}
