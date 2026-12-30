package com.payflow.wallet;

import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface AccountRepository extends JpaRepository<Account, UUID> {

    Optional<Account> findByUserId(UUID userId);

    /**
     * Fetches only the id. Loading the whole account before locking it would leave an old
     * balance in Hibernate's memory, and the lock would not refresh it.
     */
    @Query("select a.id from Account a where a.userId = :userId")
    Optional<UUID> findIdByUserId(UUID userId);

    /**
     * SELECT ... FOR UPDATE. Always in id order, so two opposite transfers queue up
     * for the same first row and cannot deadlock.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from Account a where a.id in :ids order by a.id")
    List<Account> lockInOrder(Collection<UUID> ids);
}
