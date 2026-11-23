package com.auroratms.users.emailchange;

import com.auroratms.users.emailchange.AccountEmailChangeDtos.SubmissionResult;
import com.auroratms.utils.EmailService;
import jakarta.mail.MessagingException;
import java.util.HashMap;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/** Sends the private request details and review link to the configured administrator mailbox. */
@Service
public class AccountEmailChangeNotificationService {
    private final EmailService emailService;
    private final String administratorEmail;
    private final String administratorPhone;
    private final String publicBaseUrl;

    /**
     * Creates the notification sender using the Gmail account configured for Spring Mail.
     * @param emailService Thymeleaf email sender
     * @param administratorEmail configured recipient from {@code spring.mail.username}
     * @param administratorPhone configured support phone shown in the user confirmation
     * @param publicBaseUrl public application base URL used to build the admin review link
     */
    public AccountEmailChangeNotificationService(EmailService emailService,
                                                 @Value("${spring.mail.username}") String administratorEmail,
                                                 @Value("${account.email-change.admin-phone:+1-630-251-8860}") String administratorPhone,
                                                 @Value("${client.host.url}") String publicBaseUrl) {
        this.emailService = emailService;
        this.administratorEmail = administratorEmail;
        this.administratorPhone = administratorPhone;
        this.publicBaseUrl = publicBaseUrl;
    }

    /**
     * Sends a request notification containing only an opaque request ID in its review URL.
     * @param submission accepted request data returned by the request service
     * @throws MessagingException if the configured mail sender cannot deliver the message
     */
    public void sendAdministratorNotification(SubmissionResult submission) throws MessagingException {
        if (submission.requestId() == null) {
            throw new IllegalArgumentException("A persisted request ID is required for notification.");
        }
        Map<String, Object> templateModel = new HashMap<>();
        templateModel.put("firstName", submission.firstName());
        templateModel.put("lastName", submission.lastName());
        templateModel.put("phone", submission.phone());
        templateModel.put("newEmail", submission.newEmail());
        templateModel.put("currentEmail", submission.currentEmail());
        templateModel.put("matchType", submission.matchType().name());
        templateModel.put("createdAt", submission.createdAt());
        templateModel.put("reviewUrl", buildReviewUrl(submission.requestId()));

        emailService.sendMessageUsingThymeleafTemplate(administratorEmail, null,
                "Account email change request", "account-email-change/request-notification.html", templateModel);
    }

    /**
     * Sends the post-approval confirmation to the new address, with password-reset instructions.
     * Mail errors are logged and do not undo the completed account change.
     * @param newEmail newly approved primary email address
     */
    public void sendChangeConfirmation(String newEmail) {
        String signInUrl = StringUtils.trimTrailingCharacter(publicBaseUrl, '/') + "/ui/login/signin";
        Map<String, Object> templateModel = Map.of("newEmail", newEmail,
                "administratorPhone", administratorPhone, "signInUrl", signInUrl);
        try {
            emailService.sendMessageUsingThymeleafTemplate(newEmail, null,
                    "Your TTAurora account email was changed",
                    "account-email-change/approved-new-address.html", templateModel);
        } catch (MessagingException | RuntimeException error) {
            org.slf4j.LoggerFactory.getLogger(AccountEmailChangeNotificationService.class)
                    .error("Could not send account email change confirmation to the new address");
        }
    }

    /**
     * Builds the authenticated admin review URL using only the opaque request ID.
     * @param requestId persisted request ID
     * @return absolute review URL
     */
    private String buildReviewUrl(String requestId) {
        String baseUrl = StringUtils.trimTrailingCharacter(publicBaseUrl, '/');
        return baseUrl + "/ui/admin/account-email-change-request/" + requestId;
    }
}
