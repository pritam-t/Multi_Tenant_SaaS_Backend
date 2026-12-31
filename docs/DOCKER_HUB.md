# Multi-Tenant SaaS Backend

Many companies (tenants) share one application and one PostgreSQL database, but each company's data
lives in its own database schema. Includes tenant provisioning, login with rotating refresh tokens,
roles and permissions, an append-only audit log and rate limits per tenant and for logins.

**Java 25 · Spring Boot 4.1 · PostgreSQL 18 · 321 automated tests**

Source code and design: https://github.com/pritam-t/Multi_Tenant_SaaS_Backend

## Run it

It needs a PostgreSQL database, so use Docker Compose rather than `docker run`.

1. Save the file at the bottom of this page as `compose.demo.yaml`.
2. Start it:

```
docker compose -f compose.demo.yaml up -d --wait
```

3. Print the generated administrator password:

```
docker compose -f compose.demo.yaml exec app cat //secrets/BOOTSTRAP_ADMIN_PASSWORD
```

4. Open http://localhost:8080/actuator/health. It should show `"status":"UP"`.

This is an API without web pages. Log in as `admin@example.com`:

```
curl -X POST http://localhost:8080/platform/auth/login -H "Content-Type: application/json" -d '{"email":"admin@example.com","password":"<password from step 3>"}'
```

The GitHub README shows how to create a tenant next, and includes a Postman collection.

Port 8080 already in use? Set `APP_PORT` to another port. To remove everything:
`docker compose -f compose.demo.yaml down -v`

## Tags

- `1.1.0`, `latest`: adds a request limit per tenant
- `1.0.0`: first release

All tags support `linux/amd64` and `linux/arm64`.

The container runs as a non-root user on a read-only file system. The setup below is a local demo and
can be reached only from your own computer.

## compose.demo.yaml

```yaml
# Try the published image. Needs only Docker and this file:
#   docker compose -f compose.demo.yaml up -d --wait
#   docker compose -f compose.demo.yaml exec app cat //secrets/BOOTSTRAP_ADMIN_PASSWORD
# Then log in as admin@example.com at http://localhost:8080. For local demos only.
name: saas-backend-demo

services:
  # Runs once: creates random keys and passwords, so none are published or shared between users.
  secrets:
    image: pritam2005/saas-backend:1.1.0
    user: root
    network_mode: none
    healthcheck:
      disable: true
    volumes:
      - secrets:/secrets
    entrypoint: ["sh", "-ec"]
    command:
      - |
        random() { head -c "$$2" /dev/urandom | od -An -tx1 | tr -d ' \n' > "/secrets/$$1"; }
        [ -f /secrets/READY ] && exit 0
        random DB_PASSWORD 16
        random JWT_PLATFORM_SECRET 32
        random JWT_TENANT_SECRET 32
        random BOOTSTRAP_ADMIN_PASSWORD 8
        chmod 444 /secrets/*
        touch /secrets/READY

  db:
    image: postgres:18
    depends_on:
      secrets:
        condition: service_completed_successfully
    environment:
      POSTGRES_DB: saas_backend
      POSTGRES_PASSWORD_FILE: /secrets/DB_PASSWORD
    volumes:
      - secrets:/secrets:ro
      - db-data:/var/lib/postgresql
    healthcheck:
      test: ["CMD", "pg_isready", "-h", "127.0.0.1", "-U", "postgres", "-d", "saas_backend"]
      interval: 3s
      timeout: 3s
      retries: 20

  app:
    image: pritam2005/saas-backend:1.1.0
    depends_on:
      db:
        condition: service_healthy
    environment:
      DB_URL: jdbc:postgresql://db:5432/saas_backend
      BOOTSTRAP_ADMIN_EMAIL: admin@example.com
      # Spring reads every file in this folder as a property, for example DB_PASSWORD.
      SPRING_CONFIG_IMPORT: configtree:/secrets/
    volumes:
      - secrets:/secrets:ro
    ports:
      # Reachable from this computer only.
      - "127.0.0.1:${APP_PORT:-8080}:8080"
    read_only: true
    tmpfs:
      - /tmp
    cap_drop: [ALL]
    security_opt: ["no-new-privileges:true"]

volumes:
  secrets:
  db-data:
```
