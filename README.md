# AccessFlow — Enterprise Access Management Platform

[![CI](https://github.com/ehan5000/AccessFlow/actions/workflows/ci.yml/badge.svg)](https://github.com/ehan5000/AccessFlow/actions/workflows/ci.yml)

AccessFlow is a full-stack access-governance app. Employees request access to internal applications, databases, repositories, environments and services. Resource owners approve or reject the requests. Grants expire on schedule or are revoked, and every change is written to an append-only audit log with before/after state.

**Stack:** Java 21 · Spring Boot 4.2 (Spring Security 7, Spring Data JPA / Hibernate 7) · PostgreSQL 17 · Flyway · Angular 22 + TypeScript + Angular Material · JUnit 5 · Mockito · Testcontainers · Vitest · Playwright · Docker · Terraform (AWS ECS Fargate, RDS, ALB, ECR, Secrets Manager, CloudWatch) · GitHub Actions

![Admin dashboard](docs/screenshots/dashboard-admin.png)

## Contents

- [Features](#features)
- [Architecture](#architecture)
- [Data model](#data-model)
- [Security](#security)
- [Running locally](#running-locally)
- [Demo accounts](#demo-accounts)
- [API](#api)
- [Testing](#testing)
- [AWS deployment](#aws-deployment)
- [CI/CD](#cicd)
- [Screenshots](#screenshots)

## Features

| Area | What it does |
| --- | --- |
| Authentication | Email/password login with BCrypt. Short-lived JWT access tokens (15 min) plus rotating refresh tokens in an HttpOnly cookie, with reuse detection. Accounts lock after 5 failed attempts. |
| Roles | `EMPLOYEE` < `APPROVER` < `ADMIN` hierarchy. Checks run at three layers: URL rules, `@PreAuthorize`, and service rules (for example, only the resource owner or an admin may review). |
| Resources | Applications, databases, repositories, environments and internal services, with sensitivity levels, owners and optional maximum grant duration (required for high/critical). |
| Request lifecycle | Submit → approve / reject / cancel → grant → revoke / expire / supersede. The backend enforces every transition and blocks self-approval, duplicate pending requests, duplicate active grants and stale updates (optimistic locking). |
| Expiry | A scheduled job expires time-bound grants in batches using `FOR UPDATE SKIP LOCKED`, so several instances can run it safely. |
| Audit | Every security-relevant action records actor, timestamp, IP, request id, entity, and JSON before/after state. Database triggers reject `UPDATE`, `DELETE` and `TRUNCATE` on the audit table. |
| Analytics | KPIs, request trends, resource utilization and access-by-type charts, all computed from live data. Search, filters, sorting, pagination and CSV export (with formula-injection protection) for requests, grants and audit events. |
| UI | Responsive Angular Material 3 app with a custom theme, role-aware navigation, dialogs, loading and empty states, and readable error messages mapped from RFC 9457 problem responses. |

## Architecture

```mermaid
flowchart LR
  subgraph Browser
    SPA[Angular 22 SPA<br/>guards · interceptor · signals]
  end
  subgraph Web["Web tier (nginx, non-root)"]
    NGINX[Static files + CSP<br/>/api reverse proxy]
  end
  subgraph API["Spring Boot 4 modular monolith"]
    direction TB
    SEC[Security filter chain<br/>JWT · role rules · headers]
    AUTH[auth]
    RES[resource]
    REQ[request]
    GRANT[grant]
    AUD[audit]
    DASH[dashboard]
    USER[user]
    SEC --> AUTH & RES & REQ & GRANT & DASH & USER
    REQ -- "RequestApproved event" --> GRANT
    AUTH & RES & REQ & GRANT & USER -. audit entries .-> AUD
  end
  DB[(PostgreSQL 17<br/>Flyway migrations)]
  SPA --> NGINX --> SEC
  API --> DB
```

- **Modular monolith.** The backend is split into feature packages (`auth`, `user`, `resource`, `request`, `grant`, `audit`, `dashboard`, `common`, `security`), each with controller → service → repository layers. [ArchUnit](backend/src/test/java/com/accessflow/ArchitectureTest.java) tests enforce the layering and keep modules from reaching into each other's internals. Cross-module side effects (for example, approval creating a grant) go through Spring application events inside the same transaction.
- **Frontend** ([frontend/src/app](frontend/src/app)): `core/` holds the API clients, auth service, interceptor, guards and models; `shared/` holds reusable components and pipes; `features/` holds lazy-loaded pages.
- **Consistency.** IDs are UUIDv7. All time logic uses an injected `Clock`. Decisions take a pessimistic row lock, and the client must send the version it saw. Partial unique indexes guarantee one pending request and one active grant per user, resource and level, even under concurrency.

## Data model

```mermaid
erDiagram
  app_user ||--o{ protected_resource : owns
  app_user ||--o{ access_request : requests
  app_user ||--o{ access_request : reviews
  protected_resource ||--o{ access_request : "is requested"
  access_request ||--o| access_grant : "creates"
  app_user ||--o{ access_grant : holds
  protected_resource ||--o{ access_grant : "is granted"
  app_user ||--o{ refresh_token : has
  app_user {
    uuid id PK
    text email UK "lower-case"
    text role "EMPLOYEE | APPROVER | ADMIN"
    int failed_login_attempts
    timestamptz locked_until
    bigint version
  }
  protected_resource {
    uuid id PK
    text name UK "case-insensitive"
    text type
    text sensitivity
    int max_grant_days "required for HIGH/CRITICAL"
    uuid owner_id FK
  }
  access_request {
    uuid id PK
    uuid requester_id FK
    uuid resource_id FK
    text permission_level
    text status "PENDING | APPROVED | REJECTED | CANCELLED"
    uuid reviewer_id FK "never the requester"
  }
  access_grant {
    uuid id PK
    uuid user_id FK
    uuid resource_id FK
    text status "ACTIVE | REVOKED | EXPIRED | SUPERSEDED"
    timestamptz expires_at
    uuid source_request_id FK
  }
  refresh_token {
    uuid id PK
    varchar token_hash "SHA-256 hex, never the raw token"
    uuid family_id
    text revoked_reason
  }
  audit_event {
    bigint id PK
    text action
    text actor_email
    jsonb before_state
    jsonb after_state
  }
```

The schema lives in [V1__initial_schema.sql](backend/src/main/resources/db/migration/V1__initial_schema.sql). Business rules are also enforced as database constraints: no self-review, consistent decision fields, time-bound sensitive resources, one pending request and one active grant, and append-only audit.

## Security

- **Tokens.** The access token is held only in memory in the SPA. The refresh token is opaque, stored server-side as a SHA-256 hash, rotated on every use, and sent in an `HttpOnly; Secure; SameSite=Strict` cookie scoped to `/api/v1/auth`. Presenting an already-rotated token revokes the whole token family and writes an audit event and a WARN log, which a CloudWatch alarm watches.
- **Authorization.** The backend enforces every rule. The UI hides pages as a convenience only, and the e2e suite checks that the API still returns 403 when the UI is bypassed.
- **Errors.** Responses are RFC 9457 `application/problem+json` with a stable `code` (for example `SELF_APPROVAL_FORBIDDEN`, `CONCURRENT_MODIFICATION`). Stack traces and SQL are never returned, and login failures don't reveal which part was wrong.
- **Headers.** The API sends a strict CSP, `X-Frame-Options: DENY`, `Referrer-Policy: no-referrer`, and HSTS behind HTTPS. nginx sends a CSP for the SPA (`script-src 'self'`, no inline scripts).
- **Configuration.** No secrets in the repo: `JWT_SECRET` and database credentials come from the environment, which is a local `.env` or AWS Secrets Manager. The app refuses to start without a 256-bit or longer signing key.
- **Containers.** Containers run as non-root. The API container runs on a read-only filesystem.

## Running locally

### Option A — Docker Compose (everything)

```bash
cp .env.example .env
# set JWT_SECRET, e.g.:  openssl rand -base64 48
docker compose up --build
```

Open <http://localhost:8080>. The API docs are at <http://localhost:8080/swagger-ui.html>.

### Option B — run the parts directly

Requirements: JDK 21, Node 24, and PostgreSQL 17 with a database and user both named `accessflow`.

```bash
# API on :8080 (the local profile seeds demo data and uses an ephemeral JWT key)
cd backend && ./mvnw spring-boot:run -Dspring-boot.run.profiles=local

# SPA on :4200, proxying /api to :8080
cd frontend && npm ci && npm start
```

## Demo accounts

These are synthetic accounts, created only when demo seeding is enabled on an empty database. The password for all of them is `AccessFlow#2026`.

| Role | Email |
| --- | --- |
| Administrator | `admin@accessflow.demo` |
| Approver (resource owner) | `approver@accessflow.demo` |
| Employee | `employee@accessflow.demo` |

The seeder also creates 21 more synthetic users and about 200 historical requests, so the dashboards have data.

## API

The OpenAPI 3 document is generated by springdoc. It is served at `/v3/api-docs`, with Swagger UI at `/swagger-ui.html`. All routes are under `/api/v1`:

| Area | Endpoints |
| --- | --- |
| Auth | `POST /auth/login` · `POST /auth/refresh` · `POST /auth/logout` · `GET /auth/me` |
| Catalog | `GET /catalog` (resources plus the caller's grant and pending request for each) |
| Requests | `GET/POST /access-requests` · `GET /access-requests/{id}` · `POST /access-requests/{id}/approve \| reject \| cancel` · `GET /access-requests/export` |
| Grants | `GET /grants` · `GET /grants/{id}` · `POST /grants/{id}/revoke` · `GET /grants/export` |
| Resources (admin writes) | `GET/POST /resources` · `GET/PUT /resources/{id}` · `POST /resources/{id}/archive` |
| Users (admin) | `GET/POST /users` · `GET /users/{id}` · `PATCH /users/{id}/role` · `PATCH /users/{id}/status` |
| Audit (admin) | `GET /audit-events` · `GET /audit-events/export` |
| Dashboard | `GET /dashboard/summary \| trends \| activity \| utilization` |

Example:

```bash
TOKEN=$(curl -s localhost:8080/api/v1/auth/login -H 'Content-Type: application/json' \
  -d '{"email":"approver@accessflow.demo","password":"AccessFlow#2026"}' | jq -r .accessToken)
curl -s "localhost:8080/api/v1/access-requests?scope=REVIEW&status=PENDING" -H "Authorization: Bearer $TOKEN" | jq '.content[0]'
```

## Testing

| Suite | Tooling | Result (latest local run) |
| --- | --- | --- |
| Backend unit | JUnit 5, Mockito, AssertJ, ArchUnit | **121 passed** |
| Backend integration | Spring Boot Test, MockMvc, real PostgreSQL 17 (Testcontainers in CI) | **92 passed** |
| Frontend unit | Vitest (Angular 22 builder), HttpTestingController | **37 passed** |
| End-to-end | Playwright (Chromium) against the running stack | **12 passed** |

**Coverage.** Backend line coverage is **92.2%** (1,493 of 1,620 lines) and branch coverage is **75.9%**, from merged unit and integration runs. The build fails below 80% lines; the demo-data seeder and `main` class are excluded. Frontend line coverage is 60.1%, concentrated on the auth, HTTP, request-workflow and dialog logic rather than layout code.

**Do the tests catch real bugs?**

- Mutation testing (PIT, `./mvnw -Pmutation test-compile org.pitest:pitest-maven:mutationCoverage`) reported 90% test strength for the unit suite. Surviving mutants led to the targeted tests added in commit `b4ccb6a`.
- Frontend: disabling single-flight refresh, flattening the role hierarchy, or removing form validation each made the matching unit test fail.
- End-to-end: disabling the route guard made the authorization e2e test fail.
- The integration suite found a real bug: a replayed token that had already been revoked was logged as a second reuse incident. That is fixed and covered by a test.

What the integration tests cover:

- **Concurrency** (`ConcurrencyIT`): parallel approvals of the same request, and duplicate submissions racing each other.
- **Constraints** (`DatabaseConstraintsIT`): database constraints hold even when service checks are bypassed.
- **Audit immutability** (`AuditLogIT`): `UPDATE`, `DELETE` and `TRUNCATE` on the audit table are rejected.
- **Refresh-token reuse** (`AuthenticationIT`): replaying a rotated token is detected.
- **Authorization** (`AuthorizationIT`): the full role-by-endpoint matrix.
- **API contract** (`ApiContractIT`): checks the generated OpenAPI document.

Running the suites:

```bash
cd backend && ./mvnw verify                 # unit + integration + coverage gate (needs Docker for Testcontainers,
                                            # or set ACCESSFLOW_TEST_DB_URL to an existing PostgreSQL database)
cd frontend && npm test                     # or: npm run test:coverage
cd e2e && npm ci && npx playwright test --project=e2e   # needs the stack running (E2E_BASE_URL, default :4200)
```

## AWS deployment

[infra/terraform](infra/terraform) describes the production setup:

```mermaid
flowchart LR
  U[Users] --> ALB[Application Load Balancer<br/>HTTPS · path routing]
  ALB -- "/api/*, /swagger-ui*" --> API[ECS Fargate: API<br/>autoscaling 1–3, circuit-breaker rollback]
  ALB -- "/*" --> WEB[ECS Fargate: web nginx]
  API --> RDS[(RDS PostgreSQL 17<br/>encrypted · private subnets)]
  SM[Secrets Manager<br/>JWT key · RDS-managed credentials] -.-> API
  API & WEB -.-> CW[CloudWatch Logs + alarms → SNS]
  ECR[ECR images<br/>scan on push · immutable tags] -.-> API & WEB
  GH[GitHub Actions] -- OIDC role --> ECR & API & WEB
```

- **Network.** The VPC has public subnets for the ALB and NAT gateway only. Tasks and the database sit in private subnets, and security groups allow only ALB → tasks → database.
- **Database.** RDS generates and stores the database master password in Secrets Manager (`manage_master_user_password`), so it never appears in Terraform state or variables. The tasks receive it through ECS secrets.
- **Alarms.** CloudWatch alarms cover API 5xx errors, unhealthy targets, p95 latency, database CPU and storage, and refresh-token reuse.
- **Deploy access.** GitHub deploys through an OIDC role limited to `main` of this repository, so there are no long-lived AWS keys.

> **Status:** this configuration is checked with `terraform fmt` and `terraform validate` in CI. It has **not been applied**: no AWS environment was provisioned for this project, because doing so creates billable resources (NAT gateway, RDS, ALB, Fargate).

To deploy it yourself:

```bash
cd infra/terraform
cp terraform.tfvars.example terraform.tfvars        # region, repo, optional ACM certificate
terraform init
terraform apply -target=aws_ecr_repository.app       # 1. create the registries
# 2. build and push both images tagged with the commit SHA (see .github/workflows/deploy.yml)
terraform apply -var image_tag=<sha>                 # 3. everything else
```

Then set the repository variables `AWS_DEPLOY_ROLE_ARN` (from the `github_deploy_role_arn` output), `AWS_REGION` and `ENVIRONMENT`. After that, the **Deploy to AWS** workflow can be run manually.

## CI/CD

[`ci.yml`](.github/workflows/ci.yml) runs on every push and pull request:

1. **Backend:** `./mvnw verify`, which runs unit and Testcontainers integration tests, enforces the JaCoCo gate, and uploads reports.
2. **Frontend:** Vitest with coverage, a production build, and `npm audit` on production dependencies.
3. **End-to-end:** builds both Docker images, starts the Compose stack, runs Playwright against it, and checks the security headers.
4. **Terraform:** `fmt -check` and `validate`.
5. **Dependabot** proposes grouped weekly minor and patch updates for Maven, npm, Actions and Docker base images.

[`deploy.yml`](.github/workflows/deploy.yml) is run manually. It assumes the OIDC role, builds and pushes immutable SHA-tagged images, registers new task definition revisions, and waits for the ECS services to become stable.

## Screenshots

| | |
| --- | --- |
| ![Sign in](docs/screenshots/login.png) | ![Review queue](docs/screenshots/approvals.png) |
| Sign in | Approver review queue |
| ![Catalog](docs/screenshots/catalog.png) | ![Request dialog](docs/screenshots/request-dialog.png) |
| Resource catalog | Requesting access |
| ![Audit log](docs/screenshots/audit-log.png) | ![Grants](docs/screenshots/grants.png) |
| Audit log with before/after diff | Access grants |
| ![Employee dashboard](docs/screenshots/dashboard-employee.png) | ![Users](docs/screenshots/admin-users.png) |
| Employee dashboard | User administration |

## Project layout

```
backend/    Spring Boot API (Maven) — src/main/java/com/accessflow/<module>
frontend/   Angular SPA — src/app/{core,shared,layout,features}
e2e/        Playwright tests and screenshot capture
infra/      Terraform for AWS
.github/    CI, deploy and Dependabot configuration
```

## License

[MIT](LICENSE). All names, users and data in this project are fictional.
