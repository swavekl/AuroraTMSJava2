# Password Reset Email: Task List

Tracks implementation of the [password reset email plan](password-reset-email-implementation-plan.md) and [SDD](password-reset-email-sdd.md). Secret questions and registration-screen changes are deferred.

## Status

The application-managed happy path is implemented and the user confirmed the final end-to-end reset test passed. Remaining unchecked work covers edge cases, confirmation-email receipt, log review, and rollout monitoring.

## Phase 0 — Confirm Okta recovery behavior

- [x] Call Forgot Password with `sendEmail=false` for `swaveklorenc+andrew2@gmail.com`; the SDK returned `resetPasswordUrl` (not a `recoveryToken` field). Recovery token was handled in memory only.
- [x] Verify application-managed reset email delivery and successful use of its link end to end; the application reset flow was manually confirmed working.
- [x] Trace token exchange: `/api/v1/authn/recovery/token` returned `status=RECOVERY`, a state token, and `_links.next.name=answer`.
- [x] Confirm the existing configured answer `spinach` advances this account's recovery state to `PASSWORD_RESET`; no password was submitted or changed. This is a compatibility step, not an independent user verification factor.
- [x] Confirm an unknown-account call through this SDK/org returns an error containing `Resource not found`.
- [ ] Confirm the recovery-token expiry and target org's recovery policy settings through Okta Admin or documented API.
- [x] Keep secret-question enrollment and registration changes deferred; document that the current flow requires the existing pre-populated answer step.

## Phase 1 — Backend reset-email flow

- [x] Change `UsersController.forgotPasswordStart` to call Okta Forgot Password with `sendEmail=false`.
- [x] Extract the recovery token from Okta's `resetPasswordUrl` in memory; validate the host and do not log or persist the token or returned URL.
- [x] Map Okta's unknown-user response to stable application error code `USER_NOT_FOUND`; keep provider and email delivery failures separate.
- [x] Keep the no-account response compatible with the current client explanation and **Create Account** / **Try Again** actions.
- [x] Build the link from `client.host.url` and the existing `/ui/resetpassword/:resetPasswordToken` route; URL-encode the token path segment.
- [x] Add an application-owned Thymeleaf password-reset email template under `server/src/main/resources/mail-templates/`.
- [x] Send the message through `EmailService`; omit an unverified expiry duration and tell users to request a new email if the link expires.
- [x] Add Hazelcast-shared source and account-key limits: 20 requests per source per five minutes and five per account per fifteen minutes, configurable in each application profile.
- [x] Return a retryable generic response for provider and mail failures without exposing raw Okta details.
- [x] Ensure the new flow does not log recovery tokens, full reset URLs, provider response bodies, or passwords.

## Phase 2 — Client mapping and reset UX

- [x] Map Okta `Resource not found` responses to stable `USER_NOT_FOUND` in `AuthenticationService.forgotPassword` for response-body and HTTP error forms.
- [x] Have `ResetPasswordStartComponent` branch on `USER_NOT_FOUND` rather than checking Okta's raw error text.
- [x] Preserve the no-account explanation and **Create Account** and **Try Again** actions.
- [x] Ensure other provider and mail errors show a retryable message without raw Okta details or reset secrets.
- [x] Preserve the successful reset-email confirmation.
- [x] Confirm the generated reset link opens the existing reset form with the token intact after URL decoding through the successful end-to-end flow.
- [x] Disable the new-password **Submit** button while its request is active and use the shared linear progress service.

## Phase 3 — Completion and rollout verification

- [x] Complete a password reset end to end using the application-delivered email and Okta in the configured Preview org.
- [x] User confirmed the final end-to-end password reset test passed after the progress-bar and success-notification changes.
- [ ] Verify invalid, expired, reused, and renewed-token behavior along with password-policy errors.
- [ ] Verify the no-account response still displays **Create Account** and **Try Again**.
- [ ] Verify non-account provider failures and email delivery failures are distinguishable from `USER_NOT_FOUND` and can be retried safely.
- [x] Send a reset message to a controlled mailbox and verify its configured public HTTPS link through the successful end-to-end flow.
- [x] After Okta reports a successful password change, send a confirmation email to the account address.
- [x] Send a separate successful-reset notice with account name and email to the administrator address configured as `spring.mail.username`.
- [x] Attempt user and administrator notifications independently; notification failures do not change the password-reset result.
- [ ] Verify both success confirmations arrive in controlled mailboxes after an end-to-end reset.
- [ ] Review server logs to confirm there are no tokens, full reset URLs, or passwords; verify sanitized delivery/provider outcomes are observable.
- [ ] Deploy with a reversible fallback to Okta-sent messages until application email delivery is reliable.
- [ ] Monitor delivery failures, Okta recovery failures, throttling, and `USER_NOT_FOUND` responses after rollout.

## Deferred

- [ ] Decide whether users should enroll a recovery factor in a separate SDD covering existing-account migration, enrollment UX, storage, abuse resistance, and support procedures.
