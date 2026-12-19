# Lumen-Inspired Improvements for Idol Store

This document records the approved implementation scope derived from the comparison with Lumen Store. It is a development record, not a claim that every item below is already implemented.

## Completed in this change

- Release builds now fail early when any required signing secret is missing.
- Release keystore is checked with `keytool` before building.
- Every generated APK receives a SHA-256 checksum manifest.
- The checksum manifest is verified in CI before publication.
- Tagged releases receive a GitHub build-provenance attestation.
- APK and checksum manifest are uploaded as workflow artifacts and attached to tagged GitHub Releases.
- CI permissions are declared explicitly at workflow and job scope.

## Approved next implementation stages

### 1. Installed-app inventory and update matching
- Read installed package metadata using Android's package visibility rules.
- Match package names against the Idol Store catalog without requiring manual IDs.
- Compare installed version codes with the latest stable catalog release.
- Keep notifications opt-in and retain the existing six-hour schedule.
- Do not silently install or bypass Android's user confirmation.

### 2. Multi-source release resolver
- Add source adapters for GitHub first, then GitLab and Codeberg.
- Add F-Droid repository metadata support as a separate adapter.
- Keep the existing catalog as the curated, trusted discovery layer.
- Make source failures isolated so one provider cannot break the whole store.
- Do not add arbitrary mirrors without explicit catalog metadata and HTTPS validation.

### 3. ABI-aware APK selection
- Detect device-supported ABIs.
- Prefer a compatible split APK when the release provides a complete compatible set.
- Prefer universal APK when split installation cannot be performed safely.
- Validate package name, version code, APK structure and signing certificate before install.
- Never treat an ABI match as proof that an APK is trustworthy.

### 4. Supply-chain and publisher verification
- Verify SHA-256 against trusted release metadata.
- Verify GitHub artifact attestations where available.
- Compare APK signing certificate fingerprints against publisher-approved metadata.
- Keep source-to-binary reproducibility as a separate confidence signal; do not claim exact source matching without reproducible-build evidence.
- Keep scan output as a reliability percentage with coverage details; no binary safe/unsafe verdict and no forced install block.

### 5. Catalog and publisher workflow
- Preserve current admin and role controls.
- Add automated repository intake only after Cloudflare/account deployment is available and tested.
- Validate repository license, source presence, package identity, release assets, permissions and dependency risk.
- Require explicit publisher identity proof before granting a verified-publisher marker.
- Promote approved submissions to the catalog only after all required checks pass.

### 6. UX improvements
- Add installed-app backup/export and restore/import with user confirmation.
- Add repository README, release notes and maintainer metadata to app details.
- Keep Persian RTL and existing navigation behavior.
- Do not import Lumen code wholesale; implement compatible features against Idol Store's Kotlin architecture and current security model.

## Verification required before a production release

- Run JVM unit tests and Android lint/build checks.
- Test on Android 7 through current supported Android versions.
- Test ARM64, ARMv7 and x86/x86_64 package selection where devices/emulators are available.
- Test failed, partial and resumed downloads.
- Test checksum mismatch, invalid APK, package mismatch and signing-certificate mismatch.
- Test offline mode, GitHub rate limiting and provider outage behavior.
- Verify that update notifications remain six-hour, opt-in and non-blocking.

## Release policy

This branch does not create or move a version tag. The existing v1.0.29 release remains untouched. A new production version must be tagged only after CI and device-level verification pass.
