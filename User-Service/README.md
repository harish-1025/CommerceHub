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

## Profile resources

All self-service routes derive ownership from the access token's issuer and subject. POST /api/v1/users returns 201 for a new profile and 200 on a matching retry. A conflicting identity or email returns 409. A deleted profile remains reserved. A retry never overwrites later edits.

| Resource | Operations | Request fields |
| --- | --- | --- |
| /api/v1/users/me/addresses | POST, GET list | line1, city, countryCode (two uppercase letters), optional line2, region and postalCode |
| /api/v1/users/me/addresses/{id} | GET, PUT, DELETE | PUT replaces the address fields |
| /api/v1/users/me/seller-profile | POST, GET, PUT, DELETE | displayName, optional description |

A seller needs the **seller.profile** token scope and an existing customer profile. Creating a seller profile records storefront metadata. Auth controls permission issuance. There is one seller profile per user and multiple addresses per user. Access to another customer's address returns 404. Soft-deleting the owning user also hides their addresses and seller metadata from these endpoints.
