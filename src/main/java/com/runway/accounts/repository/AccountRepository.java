package com.runway.accounts.repository;

import com.runway.accounts.domain.Account;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface AccountRepository extends JpaRepository<Account, String> {

    List<Account> findAllByUserIdAndActiveTrueOrderByNameAsc(
            String userId
    );

    Optional<Account> findByIdAndUserId(
            String accountId,
            String userId
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT a
            FROM Account a
            WHERE a.id = :accountId
              AND a.userId = :userId
            """)
    Optional<Account> findByIdAndUserIdForUpdate(
            @Param("accountId") String accountId,
            @Param("userId") String userId
    );

    boolean existsByNameIgnoreCaseAndUserId(
            String name,
            String userId
    );
}