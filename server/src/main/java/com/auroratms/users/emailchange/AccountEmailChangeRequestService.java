package com.auroratms.users.emailchange;

import com.auroratms.profile.UserProfile;
import com.auroratms.profile.UserProfileService;
import com.auroratms.users.emailchange.AccountEmailChangeDtos.*;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.*;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

/** Coordinates account matching, request persistence, rate limiting, review, and administrator decisions. */
@Service
public class AccountEmailChangeRequestService {
    private static final Duration REQUEST_WINDOW = Duration.ofHours(24);
    private static final Duration NOTIFICATION_CLAIM_LEASE = Duration.ofMinutes(5);
    private static final int MAX_REQUESTS_PER_ACCOUNT = 2;
    private static final Pattern EMAIL_PATTERN = Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");

    private final AccountEmailChangeRequestRepository requestRepository;
    private final AccountEmailChangeLimitRepository limitRepository;
    private final UserProfileService profileService;
    private final TransactionTemplate transactionTemplate;
    private final int pendingRetentionDays;

    /**
     * Creates the service with database access, account lookup, transaction handling, and retention policy.
     * @param requestRepository reads and persists email-change requests
     * @param limitRepository stores and locks per-account request counters
     * @param profileService looks up and updates account profiles
     * @param transactionManager transaction manager used to make database changes atomic
     * @param pendingRetentionDays number of days a request may remain available for review
     */
    public AccountEmailChangeRequestService(AccountEmailChangeRequestRepository requestRepository,
                                            AccountEmailChangeLimitRepository limitRepository,
                                            UserProfileService profileService,
                                            PlatformTransactionManager transactionManager,
                                            @Value("${account.email-change.pending-retention-days:30}") int pendingRetentionDays) {
        this.requestRepository = requestRepository;
        this.limitRepository = limitRepository;
        this.profileService = profileService;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.pendingRetentionDays = pendingRetentionDays;
    }

    /**
     * Validates a public submission, matches the name and phone to an account, and stores the request.
     * @param input user-supplied name, phone, and replacement email
     * @return request outcome, including matching result and whether an administrator should be notified
     */
    public SubmissionResult submit(Submission input) {
        Submission normalized = normalizeAndValidate(input);
        List<UserProfile> sameName = findSameNameProfiles(normalized.firstName(), normalized.lastName());
        String phone = normalizePhone(normalized.phone());
        List<UserProfile> exact = sameName.stream()
                .filter(profile -> Objects.equals(phone, normalizePhone(profile.getMobilePhone())))
                .toList();
        AccountEmailChangeRequest.MatchType matchType = exact.size() == 1
                ? AccountEmailChangeRequest.MatchType.EXACT
                : exact.size() > 1 ? AccountEmailChangeRequest.MatchType.MULTIPLE
                : AccountEmailChangeRequest.MatchType.NONE;
        UserProfile matched = exact.size() == 1 ? exact.get(0) : null;
        String profileId = matched == null ? null : matched.getUserId();
        String oldEmail = matched == null ? null : matched.getEmail();

        return transactionTemplate.execute(status -> persistSubmission(normalized, matchType, profileId, oldEmail));
    }

    /**
     * Persists a validated request and enforces duplicate and per-account submission limits.
     * @param input normalized submission data
     * @param matchType result of matching the submitted name and phone
     * @param profileId uniquely matched account ID, or null when no unique account was found
     * @param oldEmail current email of a uniquely matched account, or null otherwise
     * @return submission outcome after persistence or rate-limit evaluation
     */
    private SubmissionResult persistSubmission(Submission input, AccountEmailChangeRequest.MatchType matchType,
                                               String profileId, String oldEmail) {
        Instant now = Instant.now();
        AccountEmailChangeLimit limit = null;
        long acceptedInWindow = 0;
        Instant oldestAcceptedAt = now;
        if (profileId != null) {
            // Lock one stable row per account before checking requests, so concurrent submissions
            // cannot both observe a free slot and exceed the cap.
            limitRepository.ensureRow(profileId, now);
            limit = limitRepository.findByIdForUpdate(profileId)
                    .orElseThrow(() -> new IllegalStateException("Could not initialize request limit"));

            Instant cutoff = now.minus(REQUEST_WINDOW);
            acceptedInWindow = requestRepository.countByOktaProfileIdAndCreatedAtAfter(profileId, cutoff);
            oldestAcceptedAt = requestRepository
                    .findFirstByOktaProfileIdAndCreatedAtAfterOrderByCreatedAtAsc(profileId, cutoff)
                    .map(AccountEmailChangeRequest::getCreatedAt)
                    .orElse(now);
            limit.updateRollingWindow(oldestAcceptedAt, (int) Math.min(acceptedInWindow, Integer.MAX_VALUE));

            // Check for an identical retry while holding the lock, so simultaneous copies remain idempotent.
            Optional<AccountEmailChangeRequest> duplicate = requestRepository
                    .findFirstByOktaProfileIdAndNewEmailAndCreatedAtAfterOrderByCreatedAtDesc(
                            profileId, input.newEmail().toLowerCase(Locale.ROOT), cutoff);
            if (duplicate.isPresent()) {
                limitRepository.save(limit);
                AccountEmailChangeRequest existing = duplicate.get();
                return result(existing, existing.getNotificationSentAt() == null, true);
            }

            if (acceptedInWindow >= MAX_REQUESTS_PER_ACCOUNT) {
                limitRepository.save(limit);
                return new SubmissionResult(null, false, false, matchType, input.firstName(),
                        input.lastName(), input.phone(), input.newEmail(), oldEmail, null);
            }

            for (AccountEmailChangeRequest pending : requestRepository.findPendingByProfileIdForUpdate(profileId)) {
                if (!pending.getNewEmail().equalsIgnoreCase(input.newEmail())) {
                    pending.supersede(now);
                }
            }
        }

        AccountEmailChangeRequest request = new AccountEmailChangeRequest(input.firstName(), input.lastName(),
                input.phone(), input.newEmail().toLowerCase(Locale.ROOT), profileId, matchType, oldEmail, now);
        requestRepository.saveAndFlush(request);
        if (limit != null) {
            Instant windowOldest = acceptedInWindow == 0 ? now : oldestAcceptedAt;
            limit.updateRollingWindow(windowOldest, (int) acceptedInWindow + 1);
            limitRepository.save(limit);
        }
        return result(request, true, true);
    }

    /**
     * Builds the public submission result from the stored request.
     * @param request persisted request to summarize
     * @param notify whether the administrator should receive a notification
     * @param accepted whether this request was accepted
     * @return response data for the submission endpoint
     */
    private SubmissionResult result(AccountEmailChangeRequest request, boolean notify, boolean accepted) {
        return new SubmissionResult(request.getRequestId(), notify, accepted, request.getMatchType(),
                request.getFirstName(), request.getLastName(), request.getPhone(), request.getNewEmail(),
                request.getCurrentEmail(), request.getCreatedAt());
    }

    /**
     * Claims an administrator email send, preventing concurrent retries from delivering duplicates.
     * A claim older than five minutes is treated as abandoned so a later retry can recover it.
     * @param requestId opaque ID of the request to notify
     * @return a claim token for the sender, or null if the request is already notified or actively claimed
     */
    public NotificationClaim claimAdministratorNotification(String requestId) {
        return transactionTemplate.execute(status -> {
            AccountEmailChangeRequest request = requireLocked(requestId);
            if (request.getNotificationSentAt() != null) return null;
            Instant now = Instant.now();
            Instant claimedAt = request.getNotificationClaimedAt();
            if (claimedAt != null && claimedAt.plus(NOTIFICATION_CLAIM_LEASE).isAfter(now)) return null;

            String token = UUID.randomUUID().toString();
            request.claimNotification(token, now);
            return new NotificationClaim(requestId, token);
        });
    }

    /**
     * Marks the administrator notification sent if the caller still owns the claim.
     * @param claim send claim returned by {@link #claimAdministratorNotification(String)}
     * @throws IllegalStateException if the claim expired or was replaced
     */
    public void markAdministratorNotificationSent(NotificationClaim claim) {
        transactionTemplate.executeWithoutResult(status -> {
            AccountEmailChangeRequest request = requireLocked(claim.requestId());
            if (!request.markNotificationSent(claim.claimToken(), Instant.now())) {
                throw new IllegalStateException("Administrator notification claim is no longer active");
            }
        });
    }

    /**
     * Releases a failed notification send so an identical public retry can attempt delivery again.
     * @param claim failed send claim to release
     */
    public void releaseAdministratorNotificationClaim(NotificationClaim claim) {
        transactionTemplate.executeWithoutResult(status -> {
            requestRepository.findByRequestIdForUpdate(claim.requestId()).ifPresent(request ->
                    request.releaseNotificationClaim(claim.claimToken(), Instant.now()));
        });
    }

    /**
     * Loads request details and candidate accounts for the administrator review page.
     * @param requestId opaque ID from the administrator review link
     * @return details of the request, associated account if any, and same-name candidates if needed
     */
    public Review getReview(String requestId) {
        AccountEmailChangeRequest request = requireRequest(requestId);
        List<Candidate> candidates = List.of();
        String currentEmail = request.getCurrentEmail();
        String accountPhone = null;
        String accountDateOfBirth = null;
        if (request.getOktaProfileId() != null) {
            UserProfile profile = profileService.getCurrentProfile(request.getOktaProfileId());
            currentEmail = profile.getEmail();
            accountPhone = profile.getMobilePhone();
            accountDateOfBirth = formatDateOfBirth(profile);
        } else if (request.getMatchType() != AccountEmailChangeRequest.MatchType.EXACT) {
            candidates = findSameNameProfiles(request.getFirstName(), request.getLastName()).stream()
                    .limit(100)
                    .map(this::toCandidate)
                    .toList();
        }
        return new Review(request.getRequestId(), request.getFirstName(), request.getLastName(), request.getPhone(),
                request.getNewEmail(), currentEmail, request.getOktaProfileId(), accountPhone, accountDateOfBirth,
                request.getMatchType(),
                request.getStatus(), request.getCreatedAt(), request.getNotificationSentAt() != null, candidates);
    }

    /**
     * Associates a manually selected account with an unresolved request when both names match ignoring case.
     * @param requestId opaque ID of the request being reviewed
     * @param profileId internal profile ID selected by the administrator
     * @return refreshed review details after the association
     */
    public Review associate(String requestId, String profileId) {
        if (profileId == null || profileId.isBlank()) throw badRequest("Choose an account first.");
        UserProfile profile = profileService.getCurrentProfile(profileId);
        boolean requestPending = Boolean.TRUE.equals(transactionTemplate.execute(status -> {
            AccountEmailChangeRequest request = requireLocked(requestId);
            if (!requirePending(request)) return false;
            if (!trimName(request.getFirstName()).equalsIgnoreCase(trimName(profile.getFirstName()))
                    || !trimName(request.getLastName()).equalsIgnoreCase(trimName(profile.getLastName()))) {
                throw badRequest("The selected account does not match the request name.");
            }
            request.associate(profile.getUserId(), profile.getEmail(), Instant.now());
            return true;
        }));
        if (!requestPending) throw expiredRequest();
        return getReview(requestId);
    }

    /**
     * Updates the associated account's email after the administrator confirms phone verification.
     * @param requestId opaque ID of the request being approved
     * @param adminUsername username of the administrator making the decision
     * @param phoneVerified true only after the administrator has verified the requester by phone
     * @return decision details, including the profile ID and old/new email addresses
     */
    public Decision approve(String requestId, String adminUsername, boolean phoneVerified) {
        if (!phoneVerified) throw badRequest("Confirm phone verification before approving.");
        Decision decision = transactionTemplate.execute(status -> {
            AccountEmailChangeRequest request = requireLocked(requestId);
            if (!requirePending(request)) return null;
            String profileId = request.getOktaProfileId();
            if (profileId == null) throw badRequest("Associate an account before approving.");

            UserProfile profile = profileService.getCurrentProfile(profileId);
            String oldEmail = profile.getEmail();
            UserProfile owner = profileService.getUserProfileForEmail(request.getNewEmail());
            if (owner != null && !owner.getUserId().equals(profileId)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "That email address belongs to another account.");
            }

            if (!request.getNewEmail().equalsIgnoreCase(profile.getEmail())
                    || !request.getNewEmail().equalsIgnoreCase(profile.getLogin())) {
                profile.setEmail(request.getNewEmail());
                profileService.updateProfile(profile);
            }
            request.approve(adminUsername, Instant.now());
            return new Decision("APPROVED", profileId, oldEmail, request.getNewEmail());
        });
        if (decision == null) throw expiredRequest();
        return decision;
    }

    /**
     * Records administrator rejection without deleting the request audit record.
     * @param requestId opaque ID of the request being rejected
     * @param adminUsername username of the administrator making the decision
     */
    public void reject(String requestId, String adminUsername) {
        boolean requestPending = Boolean.TRUE.equals(transactionTemplate.execute(status -> {
            AccountEmailChangeRequest request = requireLocked(requestId);
            if (!requirePending(request)) return false;
            request.reject(adminUsername, Instant.now());
            return true;
        }));
        if (!requestPending) throw expiredRequest();
    }

    /**
     * Loads a request without taking a write lock.
     * @param requestId opaque ID of the request to load
     * @return matching request
     * @throws ResponseStatusException when no request exists
     */
    private AccountEmailChangeRequest requireRequest(String requestId) {
        return requestRepository.findByRequestId(requestId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Request not found."));
    }

    /**
     * Loads and write-locks a request for a state-changing operation.
     * @param requestId opaque ID of the request to lock
     * @return locked request
     * @throws ResponseStatusException when no request exists
     */
    private AccountEmailChangeRequest requireLocked(String requestId) {
        return requestRepository.findByRequestIdForUpdate(requestId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Request not found."));
    }

    /**
     * Ensures that a request can still be acted on and marks overdue requests expired.
     * @param request request to check
     * @return true when the request remains pending; false when it was just marked expired
     * @throws ResponseStatusException when the request has already been handled
     */
    private boolean requirePending(AccountEmailChangeRequest request) {
        if (request.getStatus() != AccountEmailChangeRequest.Status.PENDING) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This request has already been handled.");
        }
        if (request.getCreatedAt().plus(Duration.ofDays(pendingRetentionDays)).isBefore(Instant.now())) {
            request.expire(Instant.now());
            return false;
        }
        return true;
    }

    /** Creates the HTTP error returned after an expired request's status update commits. */
    private ResponseStatusException expiredRequest() {
        return new ResponseStatusException(HttpStatus.GONE, "This request has expired.");
    }

    /**
     * Searches profiles by name and filters results to name matches that ignore letter case but retain internal spacing and punctuation.
     * @param firstName first name to match
     * @param lastName last name to match
     * @return profiles whose first and last names both match
     */
    private List<UserProfile> findSameNameProfiles(String firstName, String lastName) {
        return profileService.searchByName(firstName, lastName).stream()
                .filter(profile -> trimName(firstName).equalsIgnoreCase(trimName(profile.getFirstName()))
                        && trimName(lastName).equalsIgnoreCase(trimName(profile.getLastName())))
                .toList();
    }

    /**
     * Converts an account profile to the limited details shown in the candidate list.
     * @param profile account profile to expose in the admin review response
     * @return candidate information for the review page
     */
    private Candidate toCandidate(UserProfile profile) {
        return new Candidate(profile.getUserId(), profile.getFirstName(), profile.getLastName(), profile.getEmail(),
                profile.getMobilePhone(), profile.getCity(), profile.getState());
    }

    /**
     * Formats the profile's date of birth as a date-only string for the administrator review response.
     * @param profile account profile containing the birth date
     * @return ISO {@code yyyy-MM-dd} date, or null when the profile has no date of birth
     */
    private String formatDateOfBirth(UserProfile profile) {
        if (profile.getDateOfBirth() == null) return null;
        return profile.getDateOfBirth().toInstant().atZone(ZoneOffset.UTC).toLocalDate().toString();
    }

    /**
     * Trims and validates the public submission fields before matching or persistence.
     * @param input raw request body, which may be null
     * @return normalized submission with lowercase email
     * @throws ResponseStatusException when a required value is missing or malformed
     */
    private Submission normalizeAndValidate(Submission input) {
        if (input == null) throw badRequest("Enter the required information.");
        String firstName = trimName(input.firstName());
        String lastName = trimName(input.lastName());
        String phone = input.phone() == null ? "" : input.phone().trim();
        String email = input.newEmail() == null ? "" : input.newEmail().trim().toLowerCase(Locale.ROOT);
        if (firstName.isBlank() || firstName.length() > 100 || lastName.isBlank() || lastName.length() > 100
                || phone.length() > 40 || normalizePhone(phone).length() < 7 || normalizePhone(phone).length() > 15
                || email.length() > 254 || !EMAIL_PATTERN.matcher(email).matches()) {
            throw badRequest("Enter a valid first name, last name, phone number, and new email address.");
        }
        return new Submission(firstName, lastName, phone, email);
    }

    /**
     * Removes only whitespace around a name, preserving its spelling, internal spacing, and punctuation.
     * @param value name value to trim; null is treated as empty
     * @return name with only leading and trailing whitespace removed
     */
    private static String trimName(String value) {
        return value == null ? "" : value.trim();
    }

    /**
     * Removes phone formatting and drops an optional leading US country code.
     * @param value phone number to normalize; null is treated as empty
     * @return digits-only phone number, without a leading US country code when present
     */
    static String normalizePhone(String value) {
        if (value == null) return "";
        String digits = value.replaceAll("\\D", "");
        if (digits.length() == 11 && digits.startsWith("1")) return digits.substring(1);
        return digits;
    }

    /**
     * Creates a response exception for invalid public input or administrator action.
     * @param message explanation to include in the HTTP error response
     * @return a 400 Bad Request exception
     */
    private ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
