package com.auroratms.users.emailchange;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Database queries for locating, locking, and updating email-change requests. */
public interface AccountEmailChangeRequestRepository extends JpaRepository<AccountEmailChangeRequest, Long> {
    /**
     * Finds a request using the opaque ID included in the administrator's review link.
     * @param requestId request ID from the review URL
     * @return the matching request, or empty when no such request exists
     */
    Optional<AccountEmailChangeRequest> findByRequestId(String requestId);

    /**
     * Finds and locks a request while an administrator performs an update.
     * @param requestId request ID being reviewed or decided
     * @return the locked request, or empty when it does not exist
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select request from AccountEmailChangeRequest request where request.requestId = :requestId")
    Optional<AccountEmailChangeRequest> findByRequestIdForUpdate(@Param("requestId") String requestId);

    /**
     * Finds the latest recent request for the same account and replacement email to suppress duplicates.
     * @param profileId matched account's internal profile ID
     * @param newEmail normalized requested replacement email
     * @param cutoff oldest creation time that still counts as a recent request
     * @return latest matching request after the cutoff, if one exists
     */
    Optional<AccountEmailChangeRequest> findFirstByOktaProfileIdAndNewEmailAndCreatedAtAfterOrderByCreatedAtDesc(
            String profileId, String newEmail, Instant cutoff);

    /**
     * Counts every accepted submission for an account created inside the rolling request window.
     * Request status is intentionally not filtered: rejecting or superseding a request does not
     * erase the fact that the submission consumed a slot.
     * @param profileId matched account's internal profile ID
     * @param cutoff earliest creation time included in the rolling window
     * @return number of requests created after the cutoff
     */
    long countByOktaProfileIdAndCreatedAtAfter(String profileId, Instant cutoff);

    /**
     * Finds the oldest accepted submission still inside the rolling request window.
     * @param profileId matched account's internal profile ID
     * @param cutoff earliest creation time included in the rolling window
     * @return oldest in-window request, if any
     */
    Optional<AccountEmailChangeRequest> findFirstByOktaProfileIdAndCreatedAtAfterOrderByCreatedAtAsc(
            String profileId, Instant cutoff);

    /**
     * Finds and locks pending requests for an account so a replacement request can supersede them safely.
     * @param profileId matched account's internal profile ID
     * @return pending requests for that account, each locked for the current transaction
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select request from AccountEmailChangeRequest request where request.oktaProfileId = :profileId " +
            "and request.status = com.auroratms.users.emailchange.AccountEmailChangeRequest.Status.PENDING")
    List<AccountEmailChangeRequest> findPendingByProfileIdForUpdate(@Param("profileId") String profileId);
}
