package com.auroratms.users.emailchange;

import com.auroratms.profile.UserProfileService;
import com.auroratms.users.UserRolesHelper;
import com.auroratms.users.emailchange.AccountEmailChangeDtos.*;
import jakarta.mail.MessagingException;
import java.time.Duration;
import java.time.Instant;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/** Provides the public request endpoint and authenticated administrator review and decision endpoints. */
@RestController
public class AdminAccountEmailChangeController {
    private static final String PUBLIC_REQUEST_PATH = "/api/users/account-change-request";
    private static final String ADMIN_REQUEST_PATH = "/api/admin/account-email-change-requests";

    private final AccountEmailChangeRequestService requestService;
    private final AccountEmailChangeNotificationService notificationService;
    private final UserProfileService profileService;
    private final String administratorPhone;

    /**
     * Creates the shared endpoint controller and injects request handling, email, profile, and contact dependencies.
     * @param requestService validates submissions and manages request/account decisions
     * @param notificationService sends administrator and post-approval emails
     * @param profileService revokes sessions after an approved email change
     * @param administratorPhone configured phone number returned to public requesters
     */
    public AdminAccountEmailChangeController(AccountEmailChangeRequestService requestService,
                                             AccountEmailChangeNotificationService notificationService,
                                             UserProfileService profileService,
                                             @Value("${account.email-change.admin-phone:+1-630-251-8860}") String administratorPhone) {
        this.requestService = requestService;
        this.notificationService = notificationService;
        this.profileService = profileService;
        this.administratorPhone = administratorPhone;
    }

    /**
     * Stores a public request and sends a notification to the configured Spring Mail account.
     * @param submission name, phone number, and requested replacement email
     * @return a generic response with no indication of whether an account matched
     */
    @PostMapping(PUBLIC_REQUEST_PATH)
    @PreAuthorize("permitAll()")
    public ResponseEntity<PublicSubmissionResponse> submit(@RequestBody Submission submission) {
        SubmissionResult result = requestService.submit(submission);
        if (!result.accepted()) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                    // Use a generic cooldown from this response time instead of exposing a retry
                    // time derived from a matched account's prior request history.
                    .body(new PublicSubmissionResponse("RETRY_LATER", administratorPhone,
                            Instant.now().plus(Duration.ofHours(24))));
        }

        if (result.notifyAdministrator()) {
            NotificationClaim claim = requestService.claimAdministratorNotification(result.requestId());
            if (claim != null) {
                try {
                    notificationService.sendAdministratorNotification(result);
                    requestService.markAdministratorNotificationSent(claim);
                } catch (MessagingException | RuntimeException deliveryError) {
                    requestService.releaseAdministratorNotificationClaim(claim);
                    throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                            "The request could not be delivered. Please try again.", deliveryError);
                }
            }
        }
        return ResponseEntity.ok(new PublicSubmissionResponse("SUCCESS", administratorPhone, null));
    }

    /**
     * Returns the information an administrator needs to review one request.
     * @param requestId opaque request ID from the review URL
     * @return request details and any same-name candidate accounts
     */
    @GetMapping(ADMIN_REQUEST_PATH + "/{requestId}")
    @PreAuthorize("isAuthenticated() and hasAuthority('Admins')")
    public Review review(@PathVariable String requestId) {
        return requestService.getReview(requestId);
    }

    /**
     * Associates an unresolved request with an account selected by the administrator.
     * @param requestId opaque request ID being reviewed
     * @param associate request body containing the selected profile ID
     * @return refreshed review details after association
     */
    @PostMapping(ADMIN_REQUEST_PATH + "/{requestId}/associate")
    @PreAuthorize("isAuthenticated() and hasAuthority('Admins')")
    public Review associate(@PathVariable String requestId, @RequestBody Associate associate) {
        return requestService.associate(requestId, associate.profileId());
    }

    /**
     * Approves the request after the administrator confirms phone verification.
     * @param requestId opaque request ID being approved
     * @param approve request body containing the phone-verification attestation
     * @return the result including the profile ID for navigation to its admin profile
     */
    @PostMapping(ADMIN_REQUEST_PATH + "/{requestId}/approve")
    @PreAuthorize("isAuthenticated() and hasAuthority('Admins')")
    public ResponseEntity<Decision> approve(@PathVariable String requestId, @RequestBody Approve approve) {
        Decision decision = requestService.approve(requestId, UserRolesHelper.getCurrentUsername(), approve.phoneVerified());
        profileService.revokeUserSessions(decision.profileId());
        notificationService.sendChangeConfirmation(decision.newEmail());
        return ResponseEntity.ok(decision);
    }

    /**
     * Rejects a pending request while retaining its audit record.
     * @param requestId opaque request ID being rejected
     * @return an empty successful response when rejection is recorded
     */
    @PostMapping(ADMIN_REQUEST_PATH + "/{requestId}/reject")
    @PreAuthorize("isAuthenticated() and hasAuthority('Admins')")
    public ResponseEntity<Void> reject(@PathVariable String requestId) {
        requestService.reject(requestId, UserRolesHelper.getCurrentUsername());
        return ResponseEntity.noContent().build();
    }
}
