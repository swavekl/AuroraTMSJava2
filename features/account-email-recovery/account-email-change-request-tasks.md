# Account Email Change Request: Task List

Track implementation against the [SDD](account-email-change-request-sdd.md) and [implementation plan](account-email-change-request-implementation-plan.md).

## Decisions and integration checks

- [x] Confirm the source and completeness of first name, last name, and phone number in existing user profiles.
- [x] Define name and phone comparison: trim only outside whitespace from names while preserving spelling/internal spacing/punctuation; compare names case-insensitively; normalize phone to digits and remove a leading US country code.
- [x] Confirm the existing `UserProfileService.updateProfile` integration and its ACL SID update behavior; approval reuses it while preserving the old login value through that update.
- [x] Confirm the administrator notification address is `spring.mail.username`, inject it with `@Value`, use the configured public application base URL, and follow the existing Thymeleaf mail template convention.
- [x] Define pending, approved, rejected, superseded, and expired request states and how the administrator records a decision.
- [x] Configure pending requests to expire after 30 days; enforce a maximum of two accepted requests per matched account in a rolling 24-hour period.

## Server request and account lookup

- [x] Add persistence for account email change requests, including submitted first name, last name, callback phone, proposed email, matched Okta profile ID when unique, status, timestamps, and review outcome.
- [x] Add request input validation, trimming only outer name whitespace and preserving name spelling, internal spacing, and punctuation.
- [x] Implement combined lookup by first name, last name, and normalized phone; do not use name-only matching or accept a profile ID from the client.
- [x] Distinguish exactly one match, no match, and multiple matches; never choose arbitrarily among multiple matches.
- [x] For a uniquely matched profile ID, atomically allow at most two accepted requests in a rolling 24-hour window: the original request and one replacement with a changed proposed email.
- [x] Make an identical retry for the same account and normalized proposed email idempotent: do not create another request or consume another slot.
- [x] Send an administrator notification for an accepted request or changed-email replacement; reject further changed-email requests while two accepted requests remain in the rolling 24-hour window.
- [x] Allow another request once an accepted request has aged out of that account's rolling 24-hour window.
- [x] Add a public request endpoint that persists the request and returns a generic confirmation independent of match result; return no request ID or match result to the caller.
- [x] Add administrator-only operations for recording approval/rejection, including actor and timestamp.
- [x] Ensure request creation and status changes are safe to retry and failures are visible without leaking match results publicly; claim notification delivery and release the claim when mail delivery fails.
- [x] Keep personal data out of unnecessary application logs and escape it in all rendered content.

## Administrator notification

- [x] Add the agreed email wording with requester name, phone, current email from the unique profile match, requested new email, phone-review instruction, and Review Request button; send to the address injected from `spring.mail.username` via `@Value`.
- [x] For multiple exact matches, state that candidates need review; for no exact match, state that same-name candidates may be listed. Include submitted details but do not identify any candidate email as the current email.
- [x] Include the match result only in administrator email/review; never reveal it to the requester.
- [x] Build notification links from the configured public application base URL.
- [x] Add one **Review Request** button/link whose URL contains only a non-guessable account email change request ID; never include the Okta profile ID or proposed email in the link. The server loads the associated profile ID from the stored request after admin authorization.
- [x] Ensure opening notification links with GET never changes request/account state, because email security scanners may follow links.
- [x] For exactly one account match, associate the stored profile ID with the request; for zero or multiple matches, leave it unset and flag the request for manual association.
- [x] For zero or multiple matches, list same-first-and-last-name candidates on the admin-only review page; if there are no same-name candidates, provide a Manage Users fallback.
- [x] Show a concise candidate list with first name, last name, current email/login, stored phone, and city/state; omit birthdate, full address, and rating from the multi-candidate list.
- [x] After selecting a candidate, show one selected-account summary with its date of birth and other call-verification details, followed by a single Approve/Reject control set. Show date of birth for an exact match too, but omit it from the multi-candidate list. Do not place decision buttons beside each candidate.
- [x] Require the administrator to explicitly associate the selected profile with the request before approval; validate and persist the association server-side.
- [x] Treat DOB, address, and rating as supporting identification details only, never ownership proof by themselves.
- [x] Require verification of the selected profile's stored phone before approval; if it cannot be verified, leave pending or reject.
- [x] Do not include passwords, reset links, or account identifiers in the administrator notification link.
- [x] Preserve pending request state and provide a recoverable path if notification delivery fails.

## Sign-in entry point and request form

- [x] Add **Update your account email** and **UPDATE** directly below **Forgot password? RESET** on the sign-in screen.
- [x] Add a public route and request page describing the email-change request process.
- [x] Create a new request-page component and template modeled on Create Account's first name, last name, and email fields; use the registration page as a read-only reference.
- [x] Use Angular Material controls and Angular Flex Layout attributes consistent with existing pages.
- [x] Make the request and confirmation views responsive for mobile and desktop, stack controls on narrow screens, and make the administrator phone number tap-to-call on mobile.
- [x] Leave `register.component.html`, `register.component.ts`, and the existing Create Account flow unchanged.
- [x] Label the email field as the new email address and put the required phone number field immediately below it.
- [x] Omit password and account-creation fields from the request form.
- [x] Add required and format validation, disable duplicate submission while a request is in progress, and show useful retry messaging.
- [x] Show the same generic success confirmation whether an account matched or not.
- [x] Configure `account.email-change.admin-phone` as `630-251-8860` in every `application*.yml` file (default, dev, prod, and test), pass it to the confirmation page as a response property, and keep it configurable by environment.
- [x] On successful request and notification submission, show the agreed follow-up message, the configured public phone number, the before-10:00 p.m. Central Time call option, and next-day follow-up expectation for later requests.
- [x] Keep the phone contact/follow-up message off notification-failure states; show a retryable failure message instead.

## Administrator review and email update

- [x] Add an administrator-only review page that requires sign-in and returns the administrator to the request after login.
- [x] Show the request and matched-account summary on the admin review page with explicit Approve and Reject confirmation controls.
- [x] Require an authenticated POST and explicit phone-verification confirmation before approval; do not perform actions from email-link GET requests.
- [x] Before approval, require the administrator to call the phone number stored on the account profile and verify the requester.
- [x] On approval, use the profile ID stored on the request to update the account email through `UserProfileService.updateProfile`; keep the old login during the profile update so the existing service updates the ACL SID. Never trust a profile ID from the browser/email link.
- [x] After a successful update, record the admin actor, timestamp, old/new email, and approved status, then redirect to the affected profile screen.
- [x] On rejection, record rejected status, remove the request from the pending view, retain it for the configured audit period, and leave the account unchanged.
- [x] Synchronize the Okta profile through `UserProfileService.updateProfile`, check email uniqueness, and leave the request pending if the identity-provider update fails.
- [x] Make approval/rejection retries idempotent and prevent a handled request from applying a second change.
- [x] After approval, request Okta session and OAuth token revocation. Send no notification to the previous address.
- [x] After successful approval and email update, send a confirmation to the new email stating that the TTAurora primary email changed and explaining that the user can click **RESET** beside **Forgot password?** on the sign-in page if they also forgot the password.
- [x] Do not send a rejection email to the unverified proposed address; show the rejection outcome in the admin review page for phone follow-up. Do not send a notification to the old address.

## Implementation status

**Implementation is complete.** The public form, request persistence and matching, rate limits, administrator email and review page, approval/rejection flow, Okta profile update and session/token revocation, and confirmation to the new email are implemented. No email is sent to the old address.

The focused backend suite passed: 18 tests across `AccountEmailChangeRequestServiceTest`, `AccountEmailChangeControllerTest`, and `AdminAccountEmailChangeControllerTest`. The implementation tests cover matching, generic public responses, rate limits, admin access, decisions, and identity-provider failure handling. They do not send real email or verify rendered templates against a live mail server.

## Remaining before deployment

- [x] Render the administrator and post-approval confirmation Thymeleaf templates with the application resolver; verify exact, multiple, and no-match email variants and the review link. Focused template/controller/service tests pass (21 tests total).
- [ ] In the running dev application, submit exact-match, ambiguous-match, and no-match requests; confirm the requester sees the same generic confirmation and the administrator email shows the appropriate match details.
- [ ] Verify live administrator mail delivery, the Review Request link and authentication/return flow, approval and rejection, profile update, Okta session revocation, and confirmation delivery to the new address. Use a test account and mailbox.
- [ ] Confirm the production Vault value for `spring.mail.username`, production `client.host.url`, and production Okta API token are available; verify the token allows profile updates and session/OAuth-token revocation.
- [ ] Deploy the server and confirm Hibernate creates the request and limit tables successfully before making the public form available.
- [ ] Verify the deployed application uses `account.email-change.admin-phone` from `application-prod.yml` and that the production review link uses the HTTPS host.
- [ ] After rollout, monitor request volume, administrator email delivery, ambiguous matches, approval failures, and Okta session revocation failures.
