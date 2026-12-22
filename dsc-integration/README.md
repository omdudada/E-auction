# DSC Integration Handoff

## Selected providers

- Class-3 USB token bridge: eMudhra emBridge.
- Aadhaar eSign: CDAC e-Hastakshar.

## Current implementation

- Backend verifies detached PKCS#7/CMS signatures and certificate validity.
- Staff and bidder DSC bindings use short-lived, single-use Redis challenges tied to the authenticated account.
- Bid signatures require the bidder's bound certificate serial and the PAN in the certificate subject to match the registered profile.
- Production (`NODE_ENV=production` or `app.env=prod`) requires a configured CCA trust store and hard-fails when CRL/OCSP revocation validation cannot complete.
- Arbitrary Aadhaar transaction references are no longer treated as verified signatures. Aadhaar and local-token signing are unavailable in the UI until their real provider adapters are configured.

## Materials needed to finish provider integrations

Place vendor-issued, non-secret integration material in this folder:

1. **emBridge**
   - Supported emBridge version and official API/SDK guide.
   - Certificate-list and signing request/response examples.
   - Required payload encoding, digest algorithm, detached CMS format, TLS/origin rules, and error responses.
   - A non-production test certificate or sample CMS signature. Never include a token PIN or private key.
2. **CDAC e-Hastakshar**
   - Official ESP integration guide and sandbox endpoint details.
   - Request/response schema, signed response format, transaction-status verification, and test account onboarding instructions.
   - Keep credentials out of this folder and source control; configure them through local environment variables or a secret manager.
3. **CCA trust and revocation**
   - Official CCA root/intermediate certificate bundle.
   - Confirm certificate-profile rules for the PAN subject attribute and supported CRL/OCSP endpoints.

The public [eMudhra emBridge page](https://embridge.emudhra.com/) describes local REST APIs, but does not publish the integration contract needed to safely replace the project's former generic WebSocket request.

## Database and runtime setup

- For existing databases, apply [`database/004_dsc_identity_binding.sql`](../database/004_dsc_identity_binding.sql) before starting the updated backend. Fresh databases also receive the column and indexes from `database/001_schema.sql`.
- Configure `DSC_CCA_CERTS_DIR` to the official trust bundle directory. Production validation is fail-closed; local development can opt into chain/revocation checks with `DSC_REQUIRE_CCA_CHAIN` and `DSC_CHECK_REVOCATION`.
- The current bridge URL settings (`DSC_BRIDGE_WS_URL`, `DSC_BRIDGE_WSS_URL`) are not an emBridge integration and must not be treated as its API contract.
