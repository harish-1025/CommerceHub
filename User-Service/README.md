# User Service

Run PostgreSQL with `docker compose up -d postgres` from the repository root. From this directory use JDK 21 and `bash mvnw spring-boot:run` (Windows: `mvnw.cmd spring-boot:run`). Set OIDC_ISSUER_URI to the HTTPS issuer URL and OIDC_AUDIENCE to the API audience configured in your identity provider. Configure the provider to issue signed JWT access tokens with a subject and to grant the users.admin scope only to staff. Send the access token as a bearer token. Local PostgreSQL connection defaults are in application.yml.

| Operation | Endpoint | Required caller |
| --- | --- | --- |
| Create own profile | POST /api/v1/users | Authenticated customer |
| Read, edit, deactivate own profile by soft deletion | GET, PUT, DELETE /api/v1/users/me | Profile owner |
| Search users, manage by numeric ID or change status | Existing collection GET and ID endpoints | Staff with users.admin scope |

Registration binds the issuer and subject from the verified token to one profile. Email edits preserve ownership. A database unique constraint prevents concurrent registrations for the same identity. Soft deletion keeps the binding and reserves the email. Existing rows with null identity columns remain accessible to staff. Link those records only after verifying identity ownership through a trusted administrative process.

Hibernate's existing update setting manages the local development schema. Before using an existing database, back it up and verify the phone_number width is 16, identity_issuer and identity_subject are nullable, and the pair has a unique constraint.

Run `bash mvnw verify` (Windows: `mvnw.cmd verify`) with Docker running. Testcontainers starts an isolated PostgreSQL 17 instance and supplies its connection settings. Mock JWT principals exercise the HTTP authorization filters and ownership checks. A deployment smoke test should separately verify token issuance, issuer discovery, audience and signature validation against your identity provider. GitHub Actions runs the same Maven build on PRs and pushes to main.
