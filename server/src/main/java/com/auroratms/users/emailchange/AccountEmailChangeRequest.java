package com.auroratms.users.emailchange;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

/** Persists a user's email-change request and the administrator's review outcome. */
@Entity
@Table(name = "account_email_change_request", indexes = {
        @Index(name = "ix_email_change_profile_created", columnList = "okta_profile_id, created_at"),
        @Index(name = "ix_email_change_status_created", columnList = "status, created_at")
})
public class AccountEmailChangeRequest {

    /** Describes how the submitted name and phone matched stored account profiles. */
    public enum MatchType {
        /** Exactly one account matched both the name and phone number. */ EXACT,
        /** More than one account matched both the name and phone number. */ MULTIPLE,
        /** No account matched both the name and phone number. */ NONE
    }

    /** Lifecycle state of an email-change request. */
    public enum Status {
        /** Awaiting administrator review. */ PENDING,
        /** Administrator approved and applied the new email. */ APPROVED,
        /** Administrator rejected the request. */ REJECTED,
        /** Replaced by a later request for a different email. */ SUPERSEDED,
        /** Retention period elapsed before review. */ EXPIRED
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "request_id", nullable = false, unique = true, length = 36)
    private String requestId;

    @Column(name = "first_name", nullable = false, length = 100)
    private String firstName;

    @Column(name = "last_name", nullable = false, length = 100)
    private String lastName;

    @Column(name = "phone", nullable = false, length = 40)
    private String phone;

    @Column(name = "new_email", nullable = false, length = 254)
    private String newEmail;

    @Column(name = "okta_profile_id", length = 64)
    private String oktaProfileId;

    @Enumerated(EnumType.STRING)
    @Column(name = "match_type", nullable = false, length = 16)
    private MatchType matchType;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 16)
    private Status status;

    @Column(name = "current_email", length = 254)
    private String currentEmail;

    @Column(name = "notification_sent_at")
    private Instant notificationSentAt;

    @Column(name = "notification_claimed_at")
    private Instant notificationClaimedAt;

    @Column(name = "notification_claim_token", length = 36)
    private String notificationClaimToken;

    @Column(name = "reviewed_by", length = 254)
    private String reviewedBy;

    @Column(name = "reviewed_at")
    private Instant reviewedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** JPA-only constructor used to hydrate a request stored in the database. */
    protected AccountEmailChangeRequest() { }

    /**
     * Creates a pending request and assigns its opaque request ID.
     * @param firstName normalized first name supplied by the requester
     * @param lastName normalized last name supplied by the requester
     * @param phone phone number supplied for administrator verification
     * @param newEmail requested replacement email
     * @param profileId matched account's internal profile ID, or null when not uniquely matched
     * @param matchType result of the automatic name and phone match
     * @param currentEmail existing email for a uniquely matched account, otherwise null
     * @param now submission timestamp used for creation and update times
     */
    public AccountEmailChangeRequest(String firstName, String lastName, String phone, String newEmail,
                                     String profileId, MatchType matchType, String currentEmail, Instant now) {
        this.requestId = UUID.randomUUID().toString();
        this.firstName = firstName;
        this.lastName = lastName;
        this.phone = phone;
        this.newEmail = newEmail;
        this.oktaProfileId = profileId;
        this.matchType = matchType;
        this.currentEmail = currentEmail;
        this.status = Status.PENDING;
        this.createdAt = now;
        this.updatedAt = now;
    }

    /** Supplies creation and update timestamps if persistence created the entity without them. */
    @PrePersist
    void prePersist() {
        Instant now = Instant.now();
        if (createdAt == null) createdAt = now;
        if (updatedAt == null) updatedAt = now;
    }

    /**
     * Links an unresolved request to an account selected by an administrator.
     * @param profileId selected account's internal profile ID
     * @param email current email stored on the selected account
     * @param now time the administrator associated the account
     */
    public void associate(String profileId, String email, Instant now) {
        this.oktaProfileId = profileId;
        this.currentEmail = email;
        this.updatedAt = now;
    }

    /**
     * Records successful delivery of the administrator notification.
     * @param now time the notification was sent
     */
    /**
     * Claims the administrator email send so concurrent duplicate submissions cannot send twice.
     * @param token random ownership token for this send attempt
     * @param now time the send attempt was claimed
     */
    public void claimNotification(String token, Instant now) {
        this.notificationClaimToken = token;
        this.notificationClaimedAt = now;
        this.updatedAt = now;
    }

    /**
     * Records successful notification delivery and clears its in-progress claim.
     * @param token claim token held by the sender
     * @param now time the notification was sent
     * @return true when this sender still owned the claim
     */
    public boolean markNotificationSent(String token, Instant now) {
        if (!java.util.Objects.equals(notificationClaimToken, token)) return false;
        this.notificationSentAt = now;
        this.notificationClaimToken = null;
        this.notificationClaimedAt = null;
        this.updatedAt = now;
        return true;
    }

    /**
     * Releases a failed send attempt so a later public retry can try delivery again.
     * @param token claim token held by the failed sender
     * @param now time the failed attempt was released
     * @return true when this sender still owned and released the claim
     */
    public boolean releaseNotificationClaim(String token, Instant now) {
        if (!java.util.Objects.equals(notificationClaimToken, token)) return false;
        this.notificationClaimToken = null;
        this.notificationClaimedAt = null;
        this.updatedAt = now;
        return true;
    }

    /** @return time of the active administrator email send claim, if one exists */
    public Instant getNotificationClaimedAt() { return notificationClaimedAt; }

    /** @return random token identifying the active email send claim, if one exists */
    public String getNotificationClaimToken() { return notificationClaimToken; }

    /**
     * Marks this request as replaced by a newer request for another email.
     * @param now time the request was superseded
     */
    public void supersede(Instant now) { this.status = Status.SUPERSEDED; this.updatedAt = now; }

    /**
     * Records administrator approval and the reviewer identity.
     * @param actor administrator username
     * @param now time approval was recorded
     */
    public void approve(String actor, Instant now) { this.status = Status.APPROVED; this.reviewedBy = actor; this.reviewedAt = now; this.updatedAt = now; }

    /**
     * Records administrator rejection and the reviewer identity.
     * @param actor administrator username
     * @param now time rejection was recorded
     */
    public void reject(String actor, Instant now) { this.status = Status.REJECTED; this.reviewedBy = actor; this.reviewedAt = now; this.updatedAt = now; }

    /**
     * Marks a request past its review retention period as expired.
     * @param now time expiration was recorded
     */
    public void expire(Instant now) { this.status = Status.EXPIRED; this.updatedAt = now; }

    public Long getId() { return id; }
    public String getRequestId() { return requestId; }
    public String getFirstName() { return firstName; }
    public String getLastName() { return lastName; }
    public String getPhone() { return phone; }
    public String getNewEmail() { return newEmail; }
    public String getOktaProfileId() { return oktaProfileId; }
    public MatchType getMatchType() { return matchType; }
    public Status getStatus() { return status; }
    public String getCurrentEmail() { return currentEmail; }
    public Instant getNotificationSentAt() { return notificationSentAt; }
    public String getReviewedBy() { return reviewedBy; }
    public Instant getReviewedAt() { return reviewedAt; }
    public Instant getCreatedAt() { return createdAt; }
}
