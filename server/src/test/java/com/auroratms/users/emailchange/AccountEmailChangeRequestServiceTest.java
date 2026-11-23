package com.auroratms.users.emailchange;

import com.auroratms.AbstractServiceTest;
import com.auroratms.profile.UserProfile;
import com.auroratms.profile.UserProfileService;
import com.auroratms.users.emailchange.AccountEmailChangeDtos.Submission;
import com.auroratms.users.emailchange.AccountEmailChangeRequest.MatchType;
import com.auroratms.users.emailchange.AccountEmailChangeRequest.Status;
import java.util.List;
import java.util.UUID;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Date;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.BeanOverrideTestExecutionListener;
import org.springframework.test.context.TestExecutionListeners;
import org.springframework.transaction.annotation.Transactional;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Integration tests for account matching, per-account limits, and administrator decisions. */
@Transactional
@TestExecutionListeners(listeners = BeanOverrideTestExecutionListener.class,
        mergeMode = TestExecutionListeners.MergeMode.MERGE_WITH_DEFAULTS)
class AccountEmailChangeRequestServiceTest extends AbstractServiceTest {

    @Autowired
    private AccountEmailChangeRequestService service;
    @Autowired
    private AccountEmailChangeRequestRepository requestRepository;
    @Autowired
    private AccountEmailChangeLimitRepository limitRepository;
    @MockitoBean
    private UserProfileService profileService;

    @Test
    void exactNameAndPhoneMatchStoresProfileAndOldEmail() {
        UserProfile profile = profile("profile-" + UUID.randomUUID(), "Jane", "Doe", "630-251-8860", "old@example.com");
        profile.setDateOfBirth(Date.from(LocalDate.of(1980, 1, 2).atStartOfDay().toInstant(ZoneOffset.UTC)));
        when(profileService.searchByName("Jane", "Doe")).thenReturn(List.of(profile));
        when(profileService.getCurrentProfile(profile.getUserId())).thenReturn(profile);

        var result = service.submit(new Submission(" Jane ", " Doe ", "(630) 251-8860", "new@example.com"));

        assertTrue(result.accepted());
        assertEquals(MatchType.EXACT, result.matchType());
        assertEquals(profile.getUserId(), requestRepository.findByRequestId(result.requestId()).orElseThrow().getOktaProfileId());
        assertEquals("old@example.com", result.currentEmail());
        assertEquals("1980-01-02", service.getReview(result.requestId()).accountDateOfBirth());
    }

    @Test
    void preservesMultiwordAndPunctuatedNamesWhenMatching() {
        UserProfile profile = profile("profile-" + UUID.randomUUID(), "José María", "O'Connor-Smith",
                "630-251-8860", "old@example.com");
        when(profileService.searchByName("José María", "O'Connor-Smith")).thenReturn(List.of(profile));

        var result = service.submit(new Submission("  José María  ", " O'Connor-Smith ",
                "630-251-8860", "new@example.com"));

        assertEquals(MatchType.EXACT, result.matchType());
        assertEquals("José María", result.firstName());
        assertEquals("O'Connor-Smith", result.lastName());
    }

    @Test
    void sameNameDifferentPhoneIsNotAnExactMatch() {
        UserProfile profile = profile("profile-" + UUID.randomUUID(), "Jane", "Doe", "630-111-2222", "old@example.com");
        when(profileService.searchByName("Jane", "Doe")).thenReturn(List.of(profile));

        var result = service.submit(new Submission("Jane", "Doe", "630-251-8860", "new@example.com"));

        assertEquals(MatchType.NONE, result.matchType());
        assertNull(requestRepository.findByRequestId(result.requestId()).orElseThrow().getOktaProfileId());
    }

    @Test
    void thirdChangedEmailRequestWithin24HoursIsSuppressed() {
        UserProfile profile = profile("profile-" + UUID.randomUUID(), "Jane", "Doe", "630-251-8860", "old@example.com");
        when(profileService.searchByName("Jane", "Doe")).thenReturn(List.of(profile));

        var first = service.submit(new Submission("Jane", "Doe", profile.getMobilePhone(), "one@example.com"));
        var second = service.submit(new Submission("Jane", "Doe", profile.getMobilePhone(), "two@example.com"));
        var third = service.submit(new Submission("Jane", "Doe", profile.getMobilePhone(), "three@example.com"));

        assertTrue(first.accepted());
        assertTrue(second.accepted());
        assertFalse(third.accepted());
        assertEquals(Status.SUPERSEDED, requestRepository.findByRequestId(first.requestId()).orElseThrow().getStatus());
        assertEquals(2, limitRepository.findById(profile.getUserId()).orElseThrow().getAcceptedRequests());
    }

    @Test
    void rollingLimitCountsOnlyRequestsStillInsideTheLast24Hours() {
        UserProfile profile = profile("profile-" + UUID.randomUUID(), "Jane", "Doe", "630-251-8860", "old@example.com");
        when(profileService.searchByName("Jane", "Doe")).thenReturn(List.of(profile));
        Instant now = Instant.now();
        AccountEmailChangeRequest expired = new AccountEmailChangeRequest("Jane", "Doe", profile.getMobilePhone(),
                "expired@example.com", profile.getUserId(), MatchType.EXACT, "old@example.com", now.minus(Duration.ofHours(30)));
        AccountEmailChangeRequest recent = new AccountEmailChangeRequest("Jane", "Doe", profile.getMobilePhone(),
                "recent@example.com", profile.getUserId(), MatchType.EXACT, "old@example.com", now.minus(Duration.ofHours(1)));
        requestRepository.saveAndFlush(expired);
        requestRepository.saveAndFlush(recent);
        limitRepository.saveAndFlush(new AccountEmailChangeLimit(profile.getUserId(), now.minus(Duration.ofHours(30))));

        var third = service.submit(new Submission("Jane", "Doe", profile.getMobilePhone(), "third@example.com"));
        var fourth = service.submit(new Submission("Jane", "Doe", profile.getMobilePhone(), "fourth@example.com"));

        assertTrue(third.accepted(), "the request older than 24 hours must no longer consume a slot");
        assertFalse(fourth.accepted(), "the recent request and newly accepted request already consume both slots");
        AccountEmailChangeLimit limit = limitRepository.findById(profile.getUserId()).orElseThrow();
        assertEquals(2, limit.getAcceptedRequests());
        assertTrue(limit.getOldestRequestAt().isAfter(now.minus(Duration.ofHours(2))));
    }

    @Test
    void duplicateSameEmailIsIdempotentAndDoesNotConsumeAnotherSlot() {
        UserProfile profile = profile("profile-" + UUID.randomUUID(), "Jane", "Doe", "630-251-8860", "old@example.com");
        when(profileService.searchByName("Jane", "Doe")).thenReturn(List.of(profile));

        var first = service.submit(new Submission("Jane", "Doe", profile.getMobilePhone(), "same@example.com"));
        var notificationClaim = service.claimAdministratorNotification(first.requestId());
        assertNotNull(notificationClaim);
        service.markAdministratorNotificationSent(notificationClaim);
        var duplicate = service.submit(new Submission("Jane", "Doe", profile.getMobilePhone(), "SAME@example.com"));

        assertEquals(first.requestId(), duplicate.requestId());
        assertFalse(duplicate.notifyAdministrator());
        assertEquals(1, limitRepository.findById(profile.getUserId()).orElseThrow().getAcceptedRequests());
    }

    @Test
    void approvalRequiresPhoneVerificationAndThenChangesEmail() {
        UserProfile profile = profile("profile-" + UUID.randomUUID(), "Jane", "Doe", "630-251-8860", "old@example.com");
        when(profileService.searchByName("Jane", "Doe")).thenReturn(List.of(profile));
        when(profileService.getCurrentProfile(profile.getUserId())).thenReturn(profile);
        when(profileService.getUserProfileForEmail("new@example.com")).thenReturn(null);
        var submission = service.submit(new Submission("Jane", "Doe", profile.getMobilePhone(), "new@example.com"));

        clearInvocations(profileService);
        assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> service.approve(submission.requestId(), "admin", false));
        verify(profileService, never()).updateProfile(any());

        var decision = service.approve(submission.requestId(), "admin", true);

        assertEquals("APPROVED", decision.status());
        assertEquals(profile.getUserId(), decision.profileId());
        assertEquals("old@example.com", decision.oldEmail());
        assertEquals("new@example.com", profile.getEmail());
        assertEquals("old@example.com", profile.getLogin(), "keep the old login so UserProfileService can update the ACL SID");
        verify(profileService).updateProfile(profile);
        assertEquals(Status.APPROVED, requestRepository.findByRequestId(submission.requestId()).orElseThrow().getStatus());
    }

    /** Verifies an Okta update failure leaves the request pending and can be retried. */
    @Test
    void identityProviderFailureDoesNotApproveRequest() {
        UserProfile profile = profile("profile-" + UUID.randomUUID(), "Jane", "Doe", "630-251-8860", "old@example.com");
        when(profileService.searchByName("Jane", "Doe")).thenReturn(List.of(profile));
        when(profileService.getCurrentProfile(profile.getUserId())).thenReturn(profile);
        when(profileService.getUserProfileForEmail("new@example.com")).thenReturn(null);
        var submission = service.submit(new Submission("Jane", "Doe", profile.getMobilePhone(), "new@example.com"));
        doThrow(new IllegalStateException("Okta update failed")).when(profileService).updateProfile(profile);

        assertThrows(IllegalStateException.class,
                () -> service.approve(submission.requestId(), "admin", true));

        assertEquals(Status.PENDING, requestRepository.findByRequestId(submission.requestId()).orElseThrow().getStatus());
        verify(profileService).updateProfile(profile);
    }

    /** Verifies a repeated approval cannot apply a second profile update. */
    @Test
    void repeatedApprovalDoesNotUpdateProfileAgain() {
        UserProfile profile = profile("profile-" + UUID.randomUUID(), "Jane", "Doe", "630-251-8860", "old@example.com");
        when(profileService.searchByName("Jane", "Doe")).thenReturn(List.of(profile));
        when(profileService.getCurrentProfile(profile.getUserId())).thenReturn(profile);
        when(profileService.getUserProfileForEmail("new@example.com")).thenReturn(null);
        var submission = service.submit(new Submission("Jane", "Doe", profile.getMobilePhone(), "new@example.com"));

        service.approve(submission.requestId(), "admin", true);
        assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> service.approve(submission.requestId(), "admin", true));

        verify(profileService, times(1)).updateProfile(profile);
    }

    @Test
    void unmatchedRequestCanBeAssociatedOnlyWithSameNameAccount() {
        UserProfile profile = profile("profile-" + UUID.randomUUID(), "Jane", "Doe", "630-251-8860", "jane@example.com");
        when(profileService.searchByName("Jane", "Doe")).thenReturn(List.of());
        when(profileService.getCurrentProfile(profile.getUserId())).thenReturn(profile);
        var submission = service.submit(new Submission("Jane", "Doe", "312-555-0100", "new@example.com"));

        var review = service.associate(submission.requestId(), profile.getUserId());

        assertEquals(profile.getUserId(), review.profileId());
        assertEquals("jane@example.com", review.currentEmail());
        assertEquals(profile.getUserId(), requestRepository.findByRequestId(submission.requestId()).orElseThrow().getOktaProfileId());
    }

    @Test
    void rejectionRecordsActorAndPreventsFurtherDecision() {
        when(profileService.searchByName("Jane", "Doe")).thenReturn(List.of());
        var submission = service.submit(new Submission("Jane", "Doe", "312-555-0100", "new@example.com"));

        service.reject(submission.requestId(), "admin@example.com");

        var rejected = requestRepository.findByRequestId(submission.requestId()).orElseThrow();
        assertEquals(Status.REJECTED, rejected.getStatus());
        assertEquals("admin@example.com", rejected.getReviewedBy());
        assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> service.reject(submission.requestId(), "admin@example.com"));
    }

    @Test
    void expiredRequestIsMarkedExpiredBeforeReturningGoneResponse() {
        Instant createdAt = Instant.now().minus(Duration.ofDays(31));
        AccountEmailChangeRequest request = new AccountEmailChangeRequest("Jane", "Doe", "312-555-0100",
                "new@example.com", null, MatchType.NONE, null, createdAt);
        requestRepository.saveAndFlush(request);

        var error = assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> service.reject(request.getRequestId(), "admin@example.com"));

        assertEquals(410, error.getStatusCode().value());
        assertEquals(Status.EXPIRED, requestRepository.findByRequestId(request.getRequestId()).orElseThrow().getStatus());
    }

    /**
     * Creates the profile fixture returned by the mocked account search.
     * @param id internal account profile ID
     * @param firstName profile first name
     * @param lastName profile last name
     * @param phone profile phone number
     * @param email profile email address and login
     * @return populated profile fixture
     */
    private UserProfile profile(String id, String firstName, String lastName, String phone, String email) {
        UserProfile profile = new UserProfile();
        profile.setUserId(id);
        profile.setFirstName(firstName);
        profile.setLastName(lastName);
        profile.setMobilePhone(phone);
        profile.setEmail(email);
        profile.setLogin(email);
        return profile;
    }
}
