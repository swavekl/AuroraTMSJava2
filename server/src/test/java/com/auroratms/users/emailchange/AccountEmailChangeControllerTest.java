package com.auroratms.users.emailchange;

import com.auroratms.server.ServerApplication;
import com.auroratms.users.emailchange.AccountEmailChangeDtos.NotificationClaim;
import com.auroratms.users.emailchange.AccountEmailChangeDtos.Submission;
import com.auroratms.users.emailchange.AccountEmailChangeDtos.SubmissionResult;
import com.auroratms.users.emailchange.AccountEmailChangeRequest.MatchType;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** HTTP tests for public submission handled by the shared admin request controller. */
@SpringBootTest(classes = ServerApplication.class)
@ActiveProfiles("test")
class AccountEmailChangeControllerTest {
    @MockitoBean
    private AccountEmailChangeRequestService requestService;
    @MockitoBean
    private AccountEmailChangeNotificationService notificationService;
    @Autowired
    private WebApplicationContext context;
    private MockMvc mockMvc;

    /** Builds the secured MVC test client for each test. */
    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context)
                .apply(SecurityMockMvcConfigurers.springSecurity()).build();
    }

    /** Verifies accepted requests trigger notification but expose no match result to the caller. */
    @Test
    void acceptedRequestSendsAdminNotificationAndReturnsGenericConfirmation() throws Exception {
        SubmissionResult result = new SubmissionResult("opaque-request-id", true, true, MatchType.EXACT,
                "Jane", "Doe", "630-251-8860", "new@example.com", "old@example.com", Instant.now());
        when(requestService.submit(any())).thenReturn(result);
        when(requestService.claimAdministratorNotification("opaque-request-id"))
                .thenReturn(new NotificationClaim("opaque-request-id", "claim-token"));

        mockMvc.perform(post("/api/users/account-change-request").secure(true).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"firstName\":\"Jane\",\"lastName\":\"Doe\",\"phone\":\"630-251-8860\",\"newEmail\":\"new@example.com\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCESS"))
                .andExpect(jsonPath("$.adminPhone").value("+1-630-251-8860"))
                .andExpect(jsonPath("$.matchType").doesNotExist())
                .andExpect(jsonPath("$.requestId").doesNotExist());

        verify(requestService).submit(any(Submission.class));
        verify(notificationService).sendAdministratorNotification(result);
        verify(requestService).markAdministratorNotificationSent(new NotificationClaim("opaque-request-id", "claim-token"));
    }

    /** Verifies limited requests return a generic response and do not send an email. */
    @Test
    void rateLimitedRequestDoesNotRevealMatchOrSendNotification() throws Exception {
        when(requestService.submit(any())).thenReturn(new SubmissionResult(null, false, false, MatchType.EXACT,
                "Jane", "Doe", "630-251-8860", "new@example.com", "old@example.com", null));

        mockMvc.perform(post("/api/users/account-change-request").secure(true).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"firstName\":\"Jane\",\"lastName\":\"Doe\",\"phone\":\"630-251-8860\",\"newEmail\":\"new@example.com\"}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.status").value("RETRY_LATER"))
                .andExpect(jsonPath("$.matchType").doesNotExist());

        verifyNoInteractions(notificationService);
        verify(requestService, never()).claimAdministratorNotification(anyString());
    }
}
