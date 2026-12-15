# APK signer integrity validation

The store consumes signer evidence only from the scanner report for the exact app, release tag, and APK asset name.

Before a download is marked ready, the client:
1. Uses the scanner's SHA-256 only when that exact asset is marked `integrity_verified`.
2. Uses signer fingerprints only when the same asset is integrity-verified and the scanner reports `apk_signature: verified`.
3. Reads the downloaded APK's current signer certificates through Android PackageManager.
4. Compares the complete certificate SHA-256 set, independent of signer order.
5. Rejects the downloaded file if the supplied signer evidence is malformed, incomplete, absent from the APK, or different.

Android 9 and later use `SigningInfo.apkContentsSigners`; Android 7–8 use the legacy `PackageInfo.signatures` API.

## Compatibility

Older reports without signer evidence retain their previous behavior. SHA-256 validation remains independent. The scanner's trust percentage and findings remain advisory and do not disable the user's install choice.

## Trust boundary

This is a consistency check between the APK scanned for a specific release asset and the APK delivered to the device. It is not a permanent trusted-publisher pin. A maliciously replaced release that is scanned and reported as a new release can still present a new signer fingerprint. A separate per-app trusted signer baseline and an explicit signer-rotation process are needed to detect and govern that case.
