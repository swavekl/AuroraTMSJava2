package com.auroratms.users.emailchange;

import com.auroratms.server.ServerApplication;
import com.auroratms.profile.UserProfileService;
import com.auroratms.users.emailchange.AccountEmailChangeDtos.Review;
import com.auroratms.users.emailchange.AccountEmailChangeRequest.MatchType;
import com.auroratms.users.emailchange.AccountEmailChangeRequest.Status;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors;
import org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** HTTP-level tests for admin access control and controller-to-service delegation. */
@SpringBootTest(classes = ServerApplication.class)
@ActiveProfiles("test")
class AdminAccountEmailChangeControllerTest {

    @MockitoBean
    private AccountEmailChangeRequestService requestService;
    @MockitoBean
    private AccountEmailChangeNotificationService notificationService;
    @MockitoBean
    private UserProfileService profileService;
    @Autowired
    private WebApplicationContext context;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context)
                .apply(SecurityMockMvcConfigurers.springSecurity())
                .build();
    }

    @Test
    void reviewRequiresAdminRole() throws Exception {
        mockMvc.perform(get("/api/admin/account-email-change-requests/request-id")
                        .secure(true)
                        .with(SecurityMockMvcRequestPostProcessors.csrf())
                        .with(user("regular-user").authorities(() -> "Everyone")))
                .andExpect(status().isForbidden());
        verifyNoInteractions(requestService);
    }

    @Test
    void adminCanReadReviewAndGetDoesNotDecideRequest() throws Exception {
        when(requestService.getReview("request-id")).thenReturn(new Review("request-id", "Jane", "Doe",
                "630-251-8860", "new@example.com", "old@example.com", "okta-profile-id", "630-251-8860",
                "1980-01-02", MatchType.EXACT,
                Status.PENDING, Instant.parse("2026-11-22T12:00:00Z"), true, List.of()));

        mockMvc.perform(get("/api/admin/account-email-change-requests/request-id")
                        .secure(true)
                        .with(SecurityMockMvcRequestPostProcessors.csrf())
                        .with(user("admin").authorities(() -> "Admins")))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.profileId").value("okta-profile-id"))
                .andExpect(jsonPath("$.accountDateOfBirth").value("1980-01-02"))
                .andExpect(jsonPath("$.status").value("PENDING"));

        verify(requestService).getReview("request-id");
        verify(requestService, never()).approve(anyString(), anyString(), anyBoolean());
        verify(requestService, never()).reject(anyString(), anyString());
    }

    @Test
    void decisionEndpointsRequireAdminRole() throws Exception {
        mockMvc.perform(post("/api/admin/account-email-change-requests/request-id/approve")
                        .secure(true)
                        .with(SecurityMockMvcRequestPostProcessors.csrf())
                        .with(user("regular-user").authorities(() -> "Everyone"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phoneVerified\":true}"))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/admin/account-email-change-requests/request-id/reject")
                        .secure(true)
                        .with(SecurityMockMvcRequestPostProcessors.csrf())
                        .with(user("regular-user").authorities(() -> "Everyone")))
                .andExpect(status().isForbidden());

        verifyNoInteractions(requestService);
    }

    @Test
    void adminApprovalPassesPhoneVerificationAttestationToService() throws Exception {
        when(requestService.approve(eq("request-id"), anyString(), eq(true)))
                .thenReturn(new AccountEmailChangeDtos.Decision("APPROVED", "profile-id", "old@example.com", "new@example.com"));

        mockMvc.perform(post("/api/admin/account-email-change-requests/request-id/approve")
                        .secure(true)
                        .with(SecurityMockMvcRequestPostProcessors.csrf())
                        .with(user("admin").authorities(() -> "Admins"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phoneVerified\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"))
                .andExpect(jsonPath("$.profileId").value("profile-id"));

        verify(requestService).approve(eq("request-id"), anyString(), eq(true));
        verify(profileService).revokeUserSessions("profile-id");
        verify(notificationService).sendChangeConfirmation("new@example.com");
    }
}
