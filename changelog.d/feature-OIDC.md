### Changed (operation)
- **Tokens are verified through OIDC discovery instead of a mounted certificate.** New required variable
  `JWT_ISSUER_URI` (no default, the service does not start without it): the realm URL, exactly as in the `iss` claim.
  Billing must be able to reach it. `JWT_PUBLICKEYFILE` and the certificate mount are no longer used. A rotated realm
  key is picked up without a restart, and the issuer of a token is now checked.

### Changed (contract with eegfaktura-web and other callers)
- **A missing, invalid or expired token answers 401** instead of 403. A missing role and a refused tenant stay 403.
- **An unknown path answers 404** to an EEG admin instead of 403.

### Fixed
- **A tenant that is not in the token is refused with a plain 403** (`TenantAuthorizationFilter`), without the ERROR and
  the stack trace Tomcat wrote for each refusal.
