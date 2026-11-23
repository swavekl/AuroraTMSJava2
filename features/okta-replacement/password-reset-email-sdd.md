# Application Managed Password Reset Email: Spec Driven Development

## Status

Implemented; the successful reset path has been manually verified end to end. This spec replaces Okta's password reset email delivery with the application's existing email service. Okta remains the identity provider and remains responsible for validating the recovery token and changing the password. Secret questions are deferred. Edge-case and rollout verification remains open in the task list.

## Problem

The public forgot-password endpoint in `UsersController` calls `UserCredApi.forgotPassword(email, true)`, requesting that Okta send the recovery email. Users report not receiving those messages. The response is discarded, so the application has no way to send a replacement message through its own mail path.

The application already has a reset form and Okta-backed completion path. The goal is to obtain a recovery token from Okta without asking Okta to email it, then send the user a link using `EmailService` and an application-owned template.

## Goals

- Keep Okta responsible for issuing and validating recovery tokens and changing passwords.
- Send password reset links using the application's `EmailService` / Thymeleaf mail path.
- Keep the current public reset page and password submission endpoint where practical.
- After Okta confirms a password change, email a confirmation to the user and a separate completion notice to the administrator mailbox.
- Preserve the existing user experience when Okta reports that no account matches: explain that no account was found and offer **Create Account** and **Try Again**.
- Never store or log raw recovery tokens or include them in administrative notifications.
- Use Okta's supported password recovery API behavior; verify the `sendEmail=false` response against current Okta documentation and the target org before implementation.

## Out of scope

- Replacing Okta authentication, password storage, or password policy.
- Introducing application-owned password reset tokens or directly setting passwords through the Management API.
- Asking users to configure a security question and answer during registration.
- Changing the account creation screen or migrating existing accounts' recovery factors.
- Redesigning the password reset form or password policy UX.

## Current behavior and relevant code

- Historically, `UsersController.forgotPasswordStart` at `GET /api/users/forgotpassword/{email}` called `UserCredApi.forgotPassword(email, true)` and discarded the response. It now requests `sendEmail=false`, extracts the recovery token from `resetPasswordUrl`, and sends the application email.
- `UsersController.resetPassword` completes the Okta recovery sequence. After Okta returns `SUCCESS`, it now sends separate user and administrator confirmation messages.
- When Okta returns an error containing `Resource not found`, the client currently recognizes that text, explains that no user was found for the submitted email, and offers **Create Account** and **Try Again** actions. **Create Account** navigates to `/ui/login/register`.
- `client/src/app/user/reset-password-start/reset-password-start.component.ts` collects the address and calls this endpoint.
- `client/src/app/user/reset-password/reset-password.component.ts` submits the token from `/ui/resetpassword/:resetPasswordToken` and the new password.
- `UsersController.resetPassword` exchanges the recovery token at `/api/v1/authn/recovery/token`, then calls `/api/v1/authn/recovery/answer` with the constant answer `spinach`, then calls `/api/v1/authn/credentials/reset_password`.
- `UsersController.createUser` currently writes a recovery question and answer (`What is the food you least liked as a child?` / `spinach`) into new Okta users' credentials. Registration does not ask the user to choose or remember these values.
- `EmailService.sendMessageUsingThymeleafTemplate` is already used for application-managed account email. `client.host.url` provides the configured client base URL.

The fixed recovery answer is not a user verification factor. It is a compatibility step required by the configured target-org recovery sequence and must not be mistaken for a security control. Do not expand the registration screen as part of this work.

## Phase 0 verification observations

On 2026-11-22, a temporary probe used the configured Okta Preview org (`dev-758120.oktapreview.com`) and the authorized account `swaveklorenc+andrew2@gmail.com`. The probe called the Okta SDK Forgot Password operation with `sendEmail=false`; the SDK response exposed `resetPasswordUrl` (not a `recoveryToken` property). The recovery token was extracted in memory from that URL and was never printed or persisted.

Posting the token to `/api/v1/authn/recovery/token` returned `status=RECOVERY`, a `stateToken`, and `_links.next.name=answer`. Posting the current account-creation recovery answer (`spinach`) to `/api/v1/authn/recovery/answer` returned `status=PASSWORD_RESET`. The probe did not submit a new password, so the test account's password was not changed. This confirms that the configured flow currently requires the answer step before password reset. The answer is pre-populated by the application for accounts; it is not a user-selected recovery factor and adds no independent assurance beyond possession of the emailed recovery token.

An unknown-account request through the same SDK produced an error containing `Resource not found`, which is what the client currently recognizes. The request used `sendEmail=false`; the API operation returned a reset URL for the existing account. The probe did not inspect the user's mailbox, so absence of an email delivery was not independently verified. Recovery-token expiry and the org's recovery policy settings were not read from Okta Admin.

The application-managed flow was subsequently tested manually and confirmed working end to end. The user confirmed successful reset through the application-delivered email and existing Okta reset path.

## Okta API behavior to confirm

Okta's Users API **Forgot Password** operation supports a `sendEmail` query parameter. With email sending disabled, the configured SDK returned a `resetPasswordUrl` containing the recovery token. The application extracts the token from that Okta URL and sends a link to its own reset page. The target policy's recovery-token lifetime still needs confirmation:

- [Okta Users API: Forgot Password](https://developer.okta.com/docs/api/openapi/okta-management/management/tag/UserCred/#tag/UserCred/operation/forgotPassword)
- [Okta Authentication API: Recovery](https://developer.okta.com/docs/reference/api/authn/#forgot-password)

The generated SDK response exposes `resetPasswordUrl`; validate that it belongs to the configured Okta host, then extract the token from its query or final path segment. Do not log the returned URL or token. Do not construct an application reset link unless Okta returned a usable reset URL.

## Proposed flow

1. Accept and normalize the submitted email address. Apply request throttling by source and account address, storing only HMAC-SHA256 digests as Hazelcast keys.
2. Invoke Okta's supported forgot-password operation with `sendEmail=false`.
3. When Okta returns `resetPasswordUrl`, validate its host and extract the recovery token from its query or final path segment. Build a link to the existing `/ui/resetpassword/{token}` route using the configured `client.host.url` and URL-encode the token.
4. Send a concise password reset message through `EmailService` and a new application-owned Thymeleaf template. State that the link expires according to Okta's recovery-token validity and can be requested again. Do not invent an expiry duration; use the configured Okta policy/documented response.
5. Preserve the current no-account response. If Okta reports `Resource not found`, return a distinguishable error response that allows the client to show the existing no-account message and **Create Account** / **Try Again** actions. For other provider or delivery errors, show a retryable error without exposing internal details. Successful requests continue to show the reset-email confirmation.
6. On link submission, continue to exchange the token with Okta and set the new password through Okta. Do not persist the raw recovery token in the application database or logs.
7. Only after Okta returns `SUCCESS` for the password change, send a confirmation to the account email and a separate notice to the administrator mailbox configured as `spring.mail.username`. Include the user's name and email in the admin notice; never include the password, recovery token, reset URL, or state token.
8. Send both confirmations independently. A mail failure must not change the successful password-reset response or prevent attempting the other recipient; log a correlation ID and sanitized failure details. Do not send confirmations for failed or incomplete resets.
9. If reset-request email delivery fails, log a correlation ID and sanitized failure details only. Return a retryable failure response; do not misclassify it as an unknown account. Permit a safe retry subject to throttling.

## No-account response contract

Phase 0 confirmed the configured SDK/org reports an unknown account with `Resource not found`. The backend maps that provider error to the stable code `USER_NOT_FOUND`, and the client uses the code to preserve the no-account message and **Create Account** (route `/ui/login/register`) / **Try Again** actions. If the SDK version or Okta response changes its wording or shape, update the backend mapping from the documented provider response; do not make the UI depend on provider text.

This behavior intentionally reveals that the supplied address has no account, matching the current product experience. Do not silently change it to a generic success response as part of this SDD.

## Recovery factor / secret question decision

Secret questions are deferred. Do not add question or answer fields to registration and do not change account creation UX under this spec. The current target-org flow returns `RECOVERY` with `next=answer`; the pre-populated answer moves it to `PASSWORD_RESET`. Retaining this existing answer call is a protocol-compatibility step only, not an additional verification factor. Do not describe it to users as a security question. Any move to a user-selected recovery factor requires a separate spec covering account migration, enrollment, storage, reset UX, abuse resistance, and support for existing users.

## Email and link requirements

- Use an application-owned template under `server/src/main/resources/mail-templates/` and the existing `EmailService`.
- Keep the email neutral and concise; do not include the submitted address in a way that could disclose account details if forwarded.
- Link to the configured public client URL over HTTPS in production. Encode the token as a URL path segment or query parameter safely.
- Explain that the link is single-use if confirmed by Okta behavior, and tell users to request a new link if it has expired.
- Never include password values, Okta credentials, API tokens, or unrelated account data.

## Security and abuse controls

- Preserve the current distinguishable no-account response and **Create Account** / **Try Again** actions when Okta reports `Resource not found`.
- Rate-limit repeated requests by source and account key; prevent email flooding and token invalidation abuse.
- Do not log email recovery tokens, full reset URLs, passwords, or raw provider responses that may contain secrets.
- Do not persist the raw token. If retry/outbox support is required, design a protected short-lived delivery mechanism separately rather than storing it in plaintext.
- Keep other provider and mail failures distinct from the no-account case without exposing raw provider details to the user.
- Verify token replay, expiry, invalid-token, concurrent request, and throttling behavior against Okta in a non-production org.

## Acceptance criteria

- A reset request for an eligible account obtains an Okta recovery token without triggering Okta email and sends an application-branded email through `EmailService`.
- The email link opens the existing reset page and a valid token completes password reset through Okta.
- After a successful Okta password change, the user receives a confirmation and the configured administrator mailbox receives a separate notice identifying the account.
- Confirmation delivery failures do not report the password change as failed and do not prevent attempting delivery to the other recipient.
- Failed or incomplete password resets do not trigger success confirmation messages.
- Invalid, expired, and reused tokens are rejected safely; a new request can produce a usable link according to Okta's documented behavior.
- When Okta returns `Resource not found`, the user sees the existing no-account explanation and **Create Account** and **Try Again** actions.
- The no-account behavior is verified against the configured Okta SDK/org response; if provider wording differs, a stable server-side error mapping preserves the same UI behavior.
- Other Okta or email delivery failures are not presented as an unknown account and offer a retry path without exposing internal details.
- Request throttling limits abuse without exposing account existence.
- Neither logs nor persistent application storage contain raw recovery tokens or reset URLs.
- In the target non-production org, the reset succeeds without relying on the fixed `spinach` answer. If Okta policy requires a recovery factor, implementation remains blocked pending a separate product/security decision; registration changes are not introduced implicitly.

## Rollout and verification

First verify the Okta API response and Authn API state transitions in a non-production org configured like production, including its recovery factors and token expiration policy. Confirm the mail path can deliver to controlled inboxes and verify reset completion end to end. Deploy behind a reversible configuration switch if practical, monitor sanitized provider and mail delivery failures, and retain a rollback path to Okta-sent emails until application-managed delivery is proven reliable.
