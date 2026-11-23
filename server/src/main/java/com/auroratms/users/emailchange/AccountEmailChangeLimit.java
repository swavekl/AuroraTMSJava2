package com.auroratms.users.emailchange;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/**
 * Stores a cached summary of the rolling request window for one matched account, keyed by its Okta profile ID.
 *
 * <p>This is separate from {@link AccountEmailChangeRequest}, which records each submission and its
 * review outcome. The limit applies to the account across multiple submissions, so storing its
 * counter on every request would duplicate per-account state and risk inconsistent values. This
 * single row also provides a database lock that serializes simultaneous submissions for the same
 * account, including when the account has no request row yet. The request timestamps remain the
 * source of truth for rolling-window eligibility; this row's count and oldest timestamp are a
 * summary updated under the lock. Unmatched submissions have no profile ID and therefore do not
 * use a per-account counter.</p>
 */
@Entity
@Table(name = "account_email_change_limit")
public class AccountEmailChangeLimit {
    @Id
    @Column(name = "profile_id", length = 64)
    private String profileId;

    @Column(name = "window_started_at", nullable = false)
    private Instant oldestRequestAt;

    @Column(name = "accepted_requests", nullable = false)
    private int acceptedRequests;

    /** JPA-only constructor used when loading an existing counter row. */
    protected AccountEmailChangeLimit() { }

    /**
     * Creates an empty rolling-window summary for a matched account.
     * @param profileId internal Okta profile ID used as this row's key
     * @param now initial timestamp for the empty window summary
     */
    public AccountEmailChangeLimit(String profileId, Instant now) {
        this.profileId = profileId;
        this.oldestRequestAt = now;
        this.acceptedRequests = 0;
    }

    /**
     * Updates the cached summary from accepted request timestamps still inside the rolling window.
     * The caller must hold this account's database row lock while updating the summary.
     * @param oldestRequestAt oldest accepted request timestamp still inside the rolling window,
     *                        or the current time when no request is in the window
     * @param acceptedRequests number of accepted request records still inside the rolling window
     */
    public void updateRollingWindow(Instant oldestRequestAt, int acceptedRequests) {
        this.oldestRequestAt = oldestRequestAt;
        this.acceptedRequests = acceptedRequests;
    }

    /** @return internal profile ID this counter belongs to */
    public String getProfileId() { return profileId; }

    /** @return oldest accepted request timestamp in the current rolling window */
    public Instant getOldestRequestAt() { return oldestRequestAt; }

    /** @return number of accepted requests in the current window */
    public int getAcceptedRequests() { return acceptedRequests; }
}
