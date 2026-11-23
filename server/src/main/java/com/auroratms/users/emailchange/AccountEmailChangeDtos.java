package com.auroratms.users.emailchange;

import java.time.Instant;
import java.util.List;

/** Request and response shapes exchanged by the account email change API. */
public final class AccountEmailChangeDtos {
    /** Prevents instances of this namespace class; each nested record is created directly instead. */
    private AccountEmailChangeDtos() { }

    /**
     * Information a user submits to ask an administrator to change their account email.
     * A record is a compact immutable data carrier: Java generates its constructor, component
     * accessors (for example, {@code firstName()}), and value-based {@code equals},
     * {@code hashCode}, and {@code toString} methods.
     * @param firstName user's first name
     * @param lastName user's last name
     * @param phone phone number the administrator can use to verify the request
     * @param newEmail email address the user wants on the account
     */
    public record Submission(String firstName, String lastName, String phone, String newEmail) { }

    /**
     * Outcome returned after a request is validated, matched, and stored.
     * @param requestId opaque ID used to review this request; null when the request was rate limited
     * @param notifyAdministrator whether a new administrator notification should be sent
     * @param accepted whether this submission was accepted for review
     * @param matchType result of matching the name and phone against account profiles
     * @param firstName normalized first name submitted by the user
     * @param lastName normalized last name submitted by the user
     * @param phone phone number submitted by the user
     * @param newEmail requested replacement email
     * @param currentEmail existing account email, when one unique account was matched
     * @param createdAt time the request was recorded
     */
    public record SubmissionResult(String requestId, boolean notifyAdministrator, boolean accepted,
                                   AccountEmailChangeRequest.MatchType matchType, String firstName,
                                   String lastName, String phone, String newEmail, String currentEmail,
                                   Instant createdAt) { }

    /**
     * Short-lived claim proving that one request handler owns the administrator email send attempt.
     * @param requestId opaque request ID being notified
     * @param claimToken random token required to mark delivery or release the claim
     */
    public record NotificationClaim(String requestId, String claimToken) { }

    /** Generic response for the public form; it deliberately contains no account match details. */
    public record PublicSubmissionResponse(String status, String adminPhone, Instant retryAt) { }

    /**
     * Minimal account details shown to an administrator when selecting a same-name candidate.
     * @param profileId internal profile ID used only by the authenticated admin interface
     * @param firstName candidate's first name
     * @param lastName candidate's last name
     * @param email candidate's current email
     * @param phone candidate's account phone number
     * @param city candidate's city
     * @param state candidate's state
     */
    public record Candidate(String profileId, String firstName, String lastName, String email,
                            String phone, String city, String state) { }

    /**
     * Details displayed on the administrator's review page.
     * @param requestId opaque ID of the request under review
     * @param firstName requester's first name
     * @param lastName requester's last name
     * @param phone phone number supplied for verification
     * @param newEmail requested replacement email
     * @param currentEmail current account email, if an account is associated
     * @param profileId associated internal profile ID, if one has been selected
     * @param accountPhone phone number stored on the associated account
     * @param accountDateOfBirth date of birth stored on the associated account in ISO {@code yyyy-MM-dd} format
     * @param matchType automatic account matching result
     * @param status current lifecycle state of the request
     * @param createdAt time the request was submitted
     * @param notificationSent whether the administrator notification was sent
     * @param candidates same-name accounts available for manual association
     */
    public record Review(String requestId, String firstName, String lastName, String phone,
                         String newEmail, String currentEmail, String profileId, String accountPhone,
                         String accountDateOfBirth,
                         AccountEmailChangeRequest.MatchType matchType,
                         AccountEmailChangeRequest.Status status, Instant createdAt,
                         boolean notificationSent, List<Candidate> candidates) { }

    /**
     * Admin command to associate a pending request with a selected same-name account.
     * @param profileId selected account's internal profile ID
     */
    public record Associate(String profileId) { }

    /**
     * Admin command to approve a pending request after completing phone verification.
     * @param phoneVerified true only when the administrator has verified the requester by phone
     */
    public record Approve(boolean phoneVerified) { }

    /**
     * Result of applying an administrator's approval.
     * @param status decision result, normally {@code APPROVED}
     * @param profileId internal profile ID whose email was changed
     * @param oldEmail email previously on the account
     * @param newEmail email now on the account
     */
    public record Decision(String status, String profileId, String oldEmail, String newEmail) { }
}
