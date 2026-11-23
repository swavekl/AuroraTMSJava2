package com.auroratms.users.emailchange;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Database operations for safely enforcing the per-account request limit. */
public interface AccountEmailChangeLimitRepository extends JpaRepository<AccountEmailChangeLimit, String> {
    /**
     * Creates a zeroed counter row if one does not exist yet; safe when concurrent requests arrive.
     * @param profileId matched account's internal profile ID
     * @param now timestamp to store as the initial window start
     * @return number of rows inserted, or zero if the row already existed
     */
    @Modifying
    @Query(value = "insert ignore into account_email_change_limit (profile_id, window_started_at, accepted_requests) " +
            "values (:profileId, :now, 0)", nativeQuery = true)
    int ensureRow(@Param("profileId") String profileId, @Param("now") java.time.Instant now);

    /**
     * Loads and locks one account's counter row until the surrounding transaction completes.
     * @param profileId matched account's internal profile ID
     * @return the locked counter when the row exists
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select limitRow from AccountEmailChangeLimit limitRow where limitRow.profileId = :profileId")
    java.util.Optional<AccountEmailChangeLimit> findByIdForUpdate(@Param("profileId") String profileId);
}
