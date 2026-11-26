# Ratings Central Support Specs

This folder contains focused specifications for adding Ratings Central (RC) support to AuroraTMS. Shared architecture, API findings, and implementation dependencies are in [README.md](README.md).

## Feature specs

1. [Import tournament entries from CSV](csv-entry-import/SPEC.md)
2. [Configure tournament rating provider](tournament-rating-provider/SPEC.md)
3. [Nightly Ratings Central player and club list import](ratings-central-import/SPEC.md)
4. [Ratings Central profile and onboarding](profile-onboarding/SPEC.md)
5. [Use the rating provider in tournament operations](rating-provider-operations/SPEC.md)
6. [Export and submit results to Ratings Central](ratings-central-results-export/SPEC.md)

## Suggested delivery order

1. Define the rating-provider and identity model, preserving USATT behavior.
2. Implement nightly RC list import and provider-backed tournament operations.
3. Update profile and onboarding flows to support RC identities and RC-only profiles.
4. Extend the existing entry-import wizard with CSV ingestion and account/email resolution.
5. Add RC report generation, review, submission, and permanent-ID reconciliation.

