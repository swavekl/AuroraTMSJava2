package com.auroratms.users.emailchange;

import com.auroratms.notification.EmailConfiguration;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.thymeleaf.context.Context;
import org.thymeleaf.spring6.SpringTemplateEngine;
import static org.junit.jupiter.api.Assertions.*;

/** Verifies the account email change Thymeleaf templates render with the application's mail resolver. */
class AccountEmailChangeEmailTemplateTest {
    private SpringTemplateEngine templateEngine;

    /** Initializes Thymeleaf with the same resolver configuration used by application emails. */
    @BeforeEach
    void setUp() {
        EmailConfiguration emailConfiguration = new EmailConfiguration();
        templateEngine = new SpringTemplateEngine();
        templateEngine.setTemplateResolver(emailConfiguration.thymeleafTemplateResolver());
    }

    /** Verifies the exact-match email includes the current email and only the opaque ID in its review link. */
    @Test
    void administratorExactMatchTemplateRendersRequestDetailsAndOpaqueReviewLink() {
        String requestId = "opaque-request-id";
        String html = render("account-email-change/request-notification.html", Map.of(
                "firstName", "Jane", "lastName", "Doe", "phone", "630-251-8860",
                "newEmail", "new@example.com", "currentEmail", "current@example.com",
                "matchType", "EXACT", "reviewUrl", "https://example.test/ui/admin/account-email-change-request/" + requestId));

        assertTrue(html.contains("Jane Doe"));
        assertTrue(html.contains("630-251-8860"));
        assertTrue(html.contains("new@example.com"));
        assertTrue(html.contains("current@example.com"));
        assertTrue(html.contains("Review Request"));
        assertTrue(html.contains("/" + requestId));
        String activationEmail = render("email-verification/account-activation.html", Map.of(
                "firstName", "Jane", "email", "jane@example.com",
                "activationUrl", "https://example.test/activate/token"));
        assertEquals(buttonStyle(activationEmail), buttonStyle(html),
                "Review Request should use the activation email's exact button color and size styles");
        assertFalse(html.contains("profile-id"));
    }

    /** Verifies multiple and no-match messages render without disclosing a candidate's email as current. */
    @Test
    void administratorAmbiguousAndNoMatchTemplatesRenderDistinctMessages() {
        for (String matchType : new String[] {"MULTIPLE", "NONE"}) {
            String html = render("account-email-change/request-notification.html", Map.of(
                    "firstName", "Jane", "lastName", "Doe", "phone", "630-251-8860",
                    "newEmail", "new@example.com", "currentEmail", "candidate@example.com",
                    "matchType", matchType, "reviewUrl", "https://example.test/request/id"));

            assertTrue(html.contains("Jane Doe"));
            assertTrue(html.contains("new@example.com"));
            assertFalse(html.contains("candidate@example.com"));
            if ("MULTIPLE".equals(matchType)) {
                assertTrue(html.contains("Multiple accounts matched"));
                assertFalse(html.contains("No exact account match was found"));
            } else {
                assertTrue(html.contains("No exact account match was found"));
                assertFalse(html.contains("Multiple accounts matched"));
            }
        }
    }

    /** Verifies the new-address confirmation contains password-reset guidance and configured support links. */
    @Test
    void approvedAddressTemplateRendersResetInstructionsAndConfiguredLinks() {
        String html = render("account-email-change/approved-new-address.html", Map.of(
                    "newEmail", "new@example.com", "administratorPhone", "+1-630-251-8860",
                "signInUrl", "https://example.test/ui/login/signin"));

        assertTrue(html.contains("new@example.com"));
        assertTrue(html.contains("RESET"));
        assertTrue(html.contains("Forgot password?"));
        assertTrue(html.contains("https://example.test/ui/login/signin"));
        assertTrue(html.contains("tel:+1-630-251-8860"));
    }

    /**
     * Processes one mail template with test data.
     * @param templateName Thymeleaf template path relative to the configured mail template prefix
     * @param model values substituted into the template
     * @return rendered HTML document
     */
    private String render(String templateName, Map<String, Object> model) {
        Context context = new Context();
        context.setVariables(model);
        return templateEngine.process(templateName, context);
    }

    /**
     * Extracts the inline style used by the first span-based email button.
     * @param html rendered email body containing a button span
     * @return the button span's inline CSS
     */
    private String buttonStyle(String html) {
        Matcher matcher = Pattern.compile("<span style=\"([^\"]+)\">").matcher(html);
        assertTrue(matcher.find(), "Expected a span-styled email button");
        return matcher.group(1);
    }
}
