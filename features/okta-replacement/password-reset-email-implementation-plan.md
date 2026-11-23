# Password Reset Email: Implementation Plan

## Purpose

Turn the [password reset email SDD](password-reset-email-sdd.md) into ordered implementation increments. Okta continues to issue and validate recovery tokens and set passwords; the application sends the email. Secret questions and registration changes remain deferred.

## Agreed implementation boundaries

- `UsersController` remains the public API boundary unless implementation shows a dedicated workflow service is warranted.
- Okta remains authoritative for account lookup, recovery token issuance/validation, recovery policy, and password changes.
- `EmailService` sends the application-owned reset email. Raw Okta recovery tokens are passed only as needed to build and send the link; they are not stored or logged.
- Preserve the current no-account user experience: map Okta's `Resource not found` response to stable `USER_NOT_FOUND`, show the no-account message, and retain **Create Account** and **Try Again** actions.
- Keep the current reset form and completion route where practical. Do not introduce secret-question registration fields or modify account creation as part of this plan.

## Phase 0 — Confirm Okta recovery behavior

1. Verify the target Okta org and SDK behavior for the Forgot Password operation with `sendEmail=false`, including the response field containing the recovery token, token expiry, and errors for unknown users.
2. Using a non-production account, trace Authn API remediation from `/api/v1/authn/recovery/token` through password reset under the target org's recovery policy.
3. Determine whether the recovery token permits password reset without `/api/v1/authn/recovery/answer`. Do not treat the existing fixed `spinach` answer as proof of identity or add a registration secret question as a workaround.
4. Confirm the unknown-account error exposed by the deployed Java SDK/org and whether it contains `Resource not found`; retain stable `USER_NOT_FOUND` mapping in the client and adjust the mapping source if needed.

**Completion gate:** the app can obtain a usable token without Okta email, complete password reset under the configured policy, and reliably distinguish the no-account response. If a user recovery factor is required, stop for a separate product/security decision.

## Phase 1 — Backend reset-email flow

1. Change `UsersController.forgotPasswordStart` to call the supported Okta forgot-password operation with `sendEmail=false`, validate the returned `resetPasswordUrl` host, and extract the token without logging it.
2. Keep the public no-account response distinguishable. Map Okta's documented error code/message to the stable application code `USER_NOT_FOUND`; do not return raw provider errors to the client for other failures.
3. Construct the reset link using `client.host.url` and the existing `/ui/resetpassword/:resetPasswordToken` route. Encode the recovery token safely as a path segment.
4. Add an application-owned Thymeleaf reset email template under `server/src/main/resources/mail-templates/` and send it through `EmailService`.
5. State token expiry based on the target Okta policy, avoid promising an unverified duration or single-use behavior, and include a way to request another link.
6. Do not write the raw token or complete reset URL to logs, persistent storage, or unrelated notifications. Sanitize provider error logging.
7. Apply source and account-key request throttling to limit abuse and mail flooding using Hazelcast-shared maps and HMAC-SHA256 keys. Initial limits are 20 requests per source per five minutes and five requests per account per fifteen minutes.
8. Keep mail delivery outside any database transaction. If mail fails, return a retryable generic failure; do not report `USER_NOT_FOUND` unless Okta explicitly returned that condition.

**Completion gate:** a valid request obtains an Okta token without Okta sending email and delivers the application email; unknown-account behavior is preserved, and provider/mail failures do not expose internal details.

## Phase 2 — Client response mapping and UX

1. In `AuthenticationService.forgotPassword`, map Okta's `Resource not found` response (including HTTP error-body form if applicable) to `errorCode: USER_NOT_FOUND`.
2. Update `ResetPasswordStartComponent` to branch on `USER_NOT_FOUND`, not provider-specific error text.
3. Preserve the existing no-account explanation and the **Create Account** (`/ui/login/register`) and **Try Again** actions.
4. Keep success confirmation for sent reset email. Show other errors as retryable failures without raw Okta error details or tokens.
5. Keep the URL construction, route parameter, and client component aligned so the email link opens the existing reset form.

**Completion gate:** response behavior remains correct for successful requests, `USER_NOT_FOUND`, and other failures, with no Okta wording dependency in the component.

## Phase 3 — Recovery completion and operational verification

1. Keep password submission on the existing Okta Authn API path. Adjust the recovery-answer step only as necessary to follow the verified target-org remediation sequence; do not use the fixed answer as an identity factor.
2. Verify valid, invalid, expired, and reused token behavior, password policy errors, and retries in a non-production org.
3. Verify delivery to controlled mailboxes and confirm the reset link uses the configured public HTTPS client URL.
4. After Okta confirms password reset success, send separate confirmation messages to the user and the administrator mailbox configured by `spring.mail.username`. Include the account name/email in the administrator notice, never the password, token, or reset URL.
5. Treat confirmation delivery as best effort: attempt both recipients independently, log sanitized failures with a correlation ID, and preserve the successful password-reset response.
6. Confirm logs contain no reset token, full reset URL, or password. The existing request identity logging may include the email/name as separately requested, but must never include the recovery token.
7. Deploy with a reversible path to Okta-sent email until application-managed delivery is confirmed reliable. Monitor sanitized mail/provider outcomes and `USER_NOT_FOUND` counts.

**Completion gate:** end-to-end reset succeeds through the app email and Okta, the existing no-account/Create Account experience works, and operational logs remain free of reset secrets.

## Decisions to resolve during implementation

- Confirm target-org `sendEmail=false` response schema and recovery-token lifetime.
- Confirm recovery-token Authn API remediation and whether a recovery-answer step is required.
- Confirm exact Okta SDK error representation for an unknown user and stable server-side mapping.
- Confirm that `HttpServletRequest.getRemoteAddr()` represents the originating client IP behind the production proxy; the current Hazelcast source limit uses that value.
- Confirm email subject, copy, sender, and configured reset URL in each environment.
