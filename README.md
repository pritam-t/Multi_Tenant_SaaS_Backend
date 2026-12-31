# Multi-Tenant SaaS Backend

[![CI](https://github.com/pritam-t/Multi_Tenant_SaaS_Backend/actions/workflows/ci.yml/badge.svg)](https://github.com/pritam-t/Multi_Tenant_SaaS_Backend/actions/workflows/ci.yml)

The backend foundation of a SaaS product: many companies (tenants) share one application and one
PostgreSQL database, but each company's data lives in its **own database schema**. It covers the
parts every SaaS needs before its first business feature: tenant provisioning, login, sessions,
roles and permissions, auditing and rate limiting.

**Java 25 · Spring Boot 4.1 · Spring Security 7 · Hibernate 7 · PostgreSQL 18 · Flyway · Testcontainers · Docker**

- **Schema-per-tenant isolation** through Hibernate's multi-tenancy SPI, tested with parallel requests from two tenants that share a pool of two connections.
- **Provisioning as a state machine**: a half-created tenant is visible and can be retried, never silently broken.
- **JWT access tokens and rotating refresh tokens** with reuse detection and immediate revocation.
- **Permission-based access control** with rules against privilege escalation, checked for every endpoint.
- **Append-only audit log**, enforced by database triggers.
- **Rate limits** on logins and per tenant, so one busy company cannot slow down the others.
- **321 automated tests**, the integration tests against a real PostgreSQL 18.

## Try it without building

The image is on [Docker Hub](https://hub.docker.com/r/pritam2005/saas-backend) for Intel/AMD and ARM. With
Docker installed, download [compose.demo.yaml](compose.demo.yaml) and run:

```bash
docker compose -f compose.demo.yaml up -d --wait
docker compose -f compose.demo.yaml exec app cat /secrets/BOOTSTRAP_ADMIN_PASSWORD
```

The first command starts PostgreSQL and the application, with random keys generated on your computer.
The second prints the password for `admin@example.com`. The API is at `http://localhost:8080`; the
requests below show what to do next. To remove everything: `docker compose -f compose.demo.yaml down -v`.

## Build it from source

You need Docker, nothing else.

```bash
cp .env.example .env      # then fill in the values; the file explains each one
docker compose up --build
```

The API is at `http://localhost:8080`. The first start creates the platform administrator from
`BOOTSTRAP_ADMIN_EMAIL` and `BOOTSTRAP_ADMIN_PASSWORD`; empty both afterwards.

```bash
# 1. Log in as platform administrator
curl -X POST localhost:8080/platform/auth/login -H 'Content-Type: application/json' \
  -d '{"email":"<BOOTSTRAP_ADMIN_EMAIL>","password":"<BOOTSTRAP_ADMIN_PASSWORD>"}'

# 2. Create a tenant: schema, tables, default roles and its first administrator
curl -X POST localhost:8080/platform/tenants -H 'Authorization: Bearer <accessToken>' \
  -H 'Content-Type: application/json' \
  -d '{"name":"Acme","slug":"acme","adminEmail":"admin@acme.example","initialPassword":"<10+ characters>"}'

# 3. Log in as that tenant's administrator
curl -X POST localhost:8080/t/acme/auth/login -H 'Content-Type: application/json' \
  -d '{"email":"admin@acme.example","password":"<the same password>"}'
```

For a full tour, import [the Postman collection](docs/postman/saas-backend.postman_collection.json),
set `platformEmail` and `platformPassword`, and run it from top to bottom. Its 31 requests create two
tenants, try to cross between them, replay a stolen refresh token, suspend a tenant and read the audit log.

## Architecture

```mermaid
flowchart LR
    PA[Platform admin] -->|"/platform/**"| PC
    TU[Tenant user] -->|"/t/**"| TC

    subgraph app[Spring Boot application]
        PC["Platform security chain<br/>own signing key and audience"]
        TC["Tenant security chain<br/>own signing key and audience"]
        CTX["TenantContext<br/>set from the token, cleared in finally"]
        SVC[Services]
        CP["SchemaConnectionProvider<br/>sets search_path, resets it on return"]
        PC --> SVC
        TC --> CTX --> SVC
        SVC --> CP
    end

    subgraph db[One PostgreSQL database]
        PUB[("public<br/>tenants, platform_users, permissions,<br/>refresh_tokens, audit_log")]
        A[("t_3f9a1c07b2de<br/>users, roles")]
        B[("t_81c04de77a90<br/>users, roles")]
    end

    CP --> PUB
    CP --> A
    CP --> B
```

It is a modular monolith, with packages organised by capability: `tenant`, `tenantuser`, `role`,
`permission`, `platformuser`, `security`, `audit`, `ratelimit`, `common`.

### Why one schema per tenant

| | Shared tables with `tenant_id` | **Schema per tenant** | Database per tenant |
|---|---|---|---|
| Code that forgets the tenant | leaks other tenants' rows | finds no table | cannot happen |
| Connection pool | shared | shared, but must be reset | one per tenant |
| Migrations | once | once per tenant | once per tenant |
| Export or delete one tenant | filter every table | one schema | one database |
| Practical scale | very large | thousands of tenants | hundreds |

Schema-per-tenant gives a strong boundary without running a database per customer. The price is
that migrations run once per tenant, and that a pooled connection remembers its last tenant.

### The dangerous part: the connection pool

A connection is pointed at a tenant with `search_path`. If it went back to the pool like that, the
next request could read the wrong company's data. Therefore:

- `search_path` is set through a bind parameter each time a connection is borrowed, and reset when it is returned.
- An unfinished transaction is rolled back first. A connection that cannot be reset is destroyed.
- Tenant tables do not exist in `public`, so code that forgets the tenant gets an error, not data.
- Schema names are generated by the server (`t_` + 12 hex characters) and checked in Java and by a database constraint.

The tests themselves were checked by breaking the code on purpose: with the reset removed, 4 of the 8
routing tests fail; with `search_path` set only once per connection, all 5 isolation tests fail.

### Creating a tenant

Creating a schema, migrating it and adding the first administrator is not one transaction, so the
tenant's status records the progress:

```mermaid
stateDiagram-v2
    [*] --> PROVISIONING: POST /platform/tenants
    PROVISIONING --> ACTIVE: schema, migrations, roles, first admin
    PROVISIONING --> PROVISIONING_FAILED: any step fails
    PROVISIONING_FAILED --> PROVISIONING: retry-provisioning
    ACTIVE --> SUSPENDED: suspend
    SUSPENDED --> ACTIVE: activate
    ACTIVE --> MIGRATION_FAILED: startup migration fails
    MIGRATION_FAILED --> ACTIVE: a later start succeeds
```

Every step can be repeated safely. The first administrator, the `ACTIVE` status and the audit entry
are committed together. At startup every tenant schema is migrated, and one broken tenant does not
stop the others.

## Security

**Two separate realms.** Platform and tenant tokens have different signing keys and audiences.
A token of one realm is worthless in the other.

**The tenant comes from the token only**, never from a header, body or path. A platform administrator
reaches into a tenant only through `/platform/tenants/{tenantId}/...`, and each such access is audited.

**Sessions**
- Access tokens last 15 minutes and carry no permissions. Those are looked up on the server, so a role change applies to the next request.
- Refresh tokens are random, stored only as SHA-256 hashes, and replaced on every use. Using an old one again ends the whole login, including its access tokens.
- Changing a password, changing roles or disabling a user invalidates that user's access tokens at once.

**Login.** Passwords are hashed with BCrypt. Unknown users and wrong passwords get the same answer and
cost the same hashing work. Attempts are limited to 20 per IP address and 10 per account per minute;
beyond that the answer is `429` with `Retry-After`.

**One tenant cannot starve the others.** All tenants share the application, so each gets the same request
budget: 600 requests per minute for all its users together (`RATELIMIT_TENANT_REQUESTS`). Only requests
with an accepted token count, so nobody outside a tenant can use up its budget. Platform administrators
and logins are not affected.

**Privilege escalation**
- Nobody can grant, take away or edit a role that holds permissions they do not have themselves.
- Nobody can disable or delete a user more powerful than they are, or their own account.
- A tenant always keeps one active administrator, even when two administrators remove each other at the same moment.

**Audit log.** Logins, user and role changes, tenant changes and cross-tenant access are recorded.
Triggers reject `UPDATE`, `DELETE` and `TRUNCATE`. It is append-only, not tamper-evident: a database
superuser could still disable the triggers.

**Container.** Runs as a non-root user on a read-only file system without Linux capabilities. The
database port is not published. Compose refuses to start without the secrets.

### Who can do what

| | TENANT_USER | TENANT_ADMIN | Platform SUPER_ADMIN |
|---|:-:|:-:|:-:|
| Own profile and password | ✓ | ✓ | – |
| View, create, disable, delete users of the tenant | | ✓ | ✓ audited |
| Create, change, delete and assign roles | | ✓ | ✓ audited |
| View the tenant's configuration | | ✓ | ✓ |
| Create, rename, suspend tenants | | | ✓ |
| Read the audit log and metrics | | | ✓ |

Tenants can define their own roles from eight permissions: `USER_READ`, `USER_CREATE`, `USER_UPDATE`,
`USER_DELETE`, `ROLE_READ`, `ROLE_MANAGE`, `ROLE_ASSIGN` and `TENANT_READ`. A user can have several roles.

## API

| Method | Path | Needs |
|---|---|---|
| POST | `/platform/auth/login`, `/t/{tenantSlug}/auth/login` | – |
| POST | `/auth/refresh` | refresh token |
| POST | `/platform/auth/logout`, `/t/auth/logout` | login |
| POST, GET | `/platform/tenants` | SUPER_ADMIN |
| GET, PATCH | `/platform/tenants/{tenantId}` | SUPER_ADMIN |
| POST | `/platform/tenants/{tenantId}/retry-provisioning` | SUPER_ADMIN |
| as under `/t` | `/platform/tenants/{tenantId}/users/**`, `/platform/tenants/{tenantId}/roles/**` | SUPER_ADMIN |
| GET | `/platform/permissions` | SUPER_ADMIN |
| GET | `/platform/audit?tenantId=&action=&from=&to=&page=&size=` | SUPER_ADMIN |
| GET, PUT | `/t/me` | login |
| PUT | `/t/me/password` | login |
| GET | `/t/users`, `/t/users/{userId}` | `USER_READ` |
| POST | `/t/users` | `USER_CREATE` |
| PATCH | `/t/users/{userId}` | `USER_UPDATE` |
| DELETE | `/t/users/{userId}` | `USER_DELETE` |
| PUT | `/t/users/{userId}/roles` | `ROLE_ASSIGN` |
| GET | `/t/roles`, `/t/permissions` | `ROLE_READ` |
| POST | `/t/roles` | `ROLE_MANAGE` |
| PUT, DELETE | `/t/roles/{roleId}` | `ROLE_MANAGE` |
| GET | `/t/tenant` | `TENANT_READ` |
| GET | `/actuator/health` | – |
| GET | `/actuator/metrics` | SUPER_ADMIN |

All errors have the same shape, with a stable `code` for clients:

```json
{ "timestamp": "…", "status": 409, "code": "LAST_TENANT_ADMIN",
  "message": "The tenant must keep at least one active administrator",
  "path": "/t/users/…/roles", "fieldErrors": [] }
```

## Tests

```bash
./mvnw verify      # needs a JDK 25 and a running Docker
```

Testcontainers starts a PostgreSQL 18, and Flyway builds the schema from empty. Nothing about the
database, migrations or security is mocked. Some of what is covered:

| Area | Example |
|---|---|
| Isolation | two tenants with the *same user id*: 8 threads send 480 requests over 2 connections and switch tenant every time |
| Authorization | a matrix of endpoints and permissions; the build fails if a new endpoint is missing from it |
| Concurrency | parallel creation of one slug, parallel retries, two administrators removing each other |
| Tokens | tampered, unsigned, expired, wrong realm, wrong audience, replayed refresh token |
| Failure | provisioning interrupted at different steps, one tenant's migration broken |

One bug these tests exposed: parallel failed logins could use up the connection pool, because each
login held a connection while the audit entry waited for a second one. On a pool of two, 8 out of 8
such logins returned `500`. Passwords are now checked without holding a connection.

## Known limits

- **One application instance.** Caches (30 seconds) and rate limits live in memory. Several instances would need a shared store such as Redis.
- **Client addresses.** Behind a reverse proxy all clients appear as one IP address until forwarded headers are configured.
- **Logout** ends the refresh token at once, but the access token stays valid until it expires (15 minutes at most).
- **The request budget is shared inside a tenant.** One very active user can use it up for their colleagues.
- **Rate limiting per account** means an attacker can slow down someone's login, though never lock the account.
- **Restoring one tenant alone** is not possible without `public.permissions`, which role permissions refer to.
- **Database user.** The Compose setup connects as the PostgreSQL superuser. A production setup should use a restricted one.
- **Scale.** Thousands of schemas are fine; tens of thousands strain the catalog, backups and startup migrations.
- **Not built:** deleting a tenant, managing further platform administrators through the API, a view of the audit log for tenants.

## Running without Docker Compose

Create a PostgreSQL 18 database named `saas_backend`, export the variables from `.env.example`, then:

```bash
./mvnw spring-boot:run
./mvnw spring-boot:run -Dspring-boot.run.profiles=dev   # also logs SQL
```

Design decisions and their reasons are in [docs/PROJECT_SPEC.md](docs/PROJECT_SPEC.md).
