# Security policy

- All API traffic must use HTTPS.
- Session cookies are encrypted at rest with an AES-GCM key held by Android Keystore.
- Account passwords are never persisted.
- Stream tokens are kept in memory and are sent only to the configured Jetsam server.
- Do not commit signing keys, passwords, session cookies, or device credentials.
- Report vulnerabilities privately to the repository maintainers. Do not publish exploit details before a fix is available.
