# Auth Service — Authentication & Authorization Flow

**Service:** `auth-service`
**Port:** `8081`
**Registered As:** `auth-service` (Eureka)

---

## 1. Authentication Flow

### Overview

Authentication is handled exclusively by `auth-service`. It exposes two public REST endpoints consumed by `bff-service`, which proxies them to the frontend. On success, both endpoints return a signed JWT that the client must include in subsequent requests.

### Endpoints

| Method | Path | Description |
|--------|------|-------------|
| `POST` | `/api/auth/register` | Create a new user account and receive a JWT |
| `POST` | `/api/auth/login` | Authenticate an existing user and receive a JWT |

### Registration Flow

```
Client → POST /api/auth/register
         { "username": "...", "password": "..." }
```

1. `AuthBffController` (BFF, port `8080`) receives the request and forwards it via OpenFeign to `auth-service`.
2. `AuthController` delegates to `AuthService.register()`.
3. A new `User` entity is created with the provided username and a **BCrypt-encoded** password.
4. The role is hardcoded to `ROLE_USER` for all new registrations.
5. The user is persisted to the H2 in-memory database (`authdb`).
6. `JwtService.generateToken()` is called to produce a signed JWT.
7. The token is returned inside an `AuthResponse` record: `{ "token": "<jwt>" }`.

### Login Flow

```
Client → POST /api/auth/login
         { "username": "...", "password": "..." }
```

1. `AuthBffController` (BFF) forwards the request to `auth-service` via OpenFeign.
2. `AuthController` delegates to `AuthService.login()`.
3. The user is looked up by username from the database (`UserRepository.findByUsername`).
4. The submitted password is verified against the stored BCrypt hash using `PasswordEncoder.matches()`.
5. If either the user is not found or the password does not match, a `RuntimeException` is thrown (both cases return the same generic message to avoid username enumeration).
6. On success, a new JWT is generated and returned as `{ "token": "<jwt>" }`.

### Request / Response DTOs

All DTOs are defined in the shared `api-contracts` module (`com.finsight.common.dto`):

```java
record RegisterRequest(String username, String password)
record LoginRequest(String username, String password)
record AuthResponse(String token)
```

---

### Token Issuance — JWT Structure

Tokens are issued by `JwtService` using **JJWT 0.12.5** with **HS256** (HMAC-SHA256).

**JWT Header**

```json
{
  "alg": "HS256"
}
```

**JWT Payload (Claims)**

| Claim | Value | Description |
|-------|-------|-------------|
| `sub` | `username` | Subject — the authenticated user's username |
| `role` | `ROLE_USER` | The user's assigned role |
| `iat` | Unix timestamp | Issued-at time |
| `exp` | Unix timestamp | Expiry time (`iat + 86400000 ms`) |

**Example decoded payload:**

```json
{
  "sub": "john.doe",
  "role": "ROLE_USER",
  "iat": 1745236800,
  "exp": 1745323200
}
```

**Signing**

The token is signed with an HMAC-SHA256 key derived from the `JWT_SECRET` environment variable:

```yaml
jwt:
  secret: ${JWT_SECRET:change-me-use-a-long-random-secret-for-production-min-256-bits}
  expiration-ms: 86400000
```

The secret must be at least 32 characters (256 bits) to satisfy the HS256 minimum key length. In production the `JWT_SECRET` environment variable **must** be set to a securely generated random value.

---

## 2. Authorization

### Role Model

The current implementation uses a flat, single-role model. All users registered through `auth-service` are assigned `ROLE_USER` unconditionally:

```java
user.setRole("ROLE_USER");
```

The role is embedded directly in the JWT `role` claim at token issuance time. There is no runtime role lookup — the role is read from the token itself by downstream services.

### RBAC Status

Full RBAC (Role-Based Access Control) is **not yet implemented**. The groundwork is in place:

- The `User` entity has a `role` column.
- The JWT carries the `role` claim.
- Downstream services can extract and act on the claim.

What is currently absent:

- Admin or elevated roles (only `ROLE_USER` exists).
- Role assignment on registration (roles are hardcoded, not selectable).
- Per-endpoint authorization annotations (`@PreAuthorize`, `@Secured`) in any service.
- A role-management API for assigning or modifying user roles.

### BFF Authorization Layer

`bff-service` currently has a permissive security configuration — **all incoming requests are allowed** without JWT validation:

```java
.authorizeHttpRequests(a -> a.anyRequest().permitAll())
```

Token validation and role enforcement are expected to be introduced at the BFF or a future API Gateway layer.

---

## 3. Integration

### Service Discovery

`auth-service` registers with the **Eureka** service registry under the name `auth-service`. All inter-service communication uses logical service names resolved via Eureka — no hardcoded hostnames or ports.

### BFF → Auth Service (OpenFeign)

`bff-service` is the sole entry point for frontend clients. It proxies authentication requests to `auth-service` via a declarative OpenFeign client:

```
[Frontend]
    │
    ▼  HTTP (port 8080)
[bff-service]
    │  OpenFeign → Eureka → auth-service:8081
    ▼
[auth-service]
    │
    ▼
[H2 Database (authdb)]
```

The Feign client definition in `bff-service`:

```java
@FeignClient(name = "auth-service")
public interface AuthClient {
    @PostMapping("/api/auth/register")
    AuthResponse register(@RequestBody RegisterRequest request);

    @PostMapping("/api/auth/login")
    AuthResponse login(@RequestBody LoginRequest request);
}
```

Eureka resolves `auth-service` to the running instance, so no URL is hardcoded.

### Token Propagation to Downstream Services

After authentication, the client holds the JWT and is expected to include it in the `Authorization` header for protected requests:

```
Authorization: Bearer <jwt>
```

The `auth-service` itself does **not** expose a token validation endpoint. Downstream services are responsible for validating the JWT independently using the shared secret (`JWT_SECRET`) or a dedicated validation utility. The `bff-service` currently passes the `Authorization` header through to downstream services (document, RAG, etc.) without inspecting it.

> **Note:** A centralized token introspection endpoint or a JWKS URI does not currently exist. Each service that needs to enforce authentication must share the `JWT_SECRET` and verify the signature locally.

---

## 4. Security Considerations

### Token Expiry

| Property | Value |
|----------|-------|
| Token lifetime | **24 hours** (`86,400,000 ms`) |
| Configurable via | `jwt.expiration-ms` in `application.yml` |
| Refresh token support | **Not implemented** |

Tokens are stateless and cannot be revoked before expiry. Once issued, a token remains valid until its `exp` claim is reached, regardless of logout or password change.

### Password Protection

- Passwords are hashed with **BCrypt** before storage (`BCryptPasswordEncoder`).
- Plain-text passwords are never persisted or logged.
- The `loginRequest` password is verified in-memory using `PasswordEncoder.matches()` — the raw value never touches the database.

### Secret Management

- The signing secret is read from the `JWT_SECRET` **environment variable** at startup.
- A fallback default is provided for local development only — it must never be used in staging or production environments.
- The key is materialized as a `javax.crypto.SecretKey` once at startup and reused for all token operations.

### CSRF

CSRF protection is **disabled** in both `auth-service` and `bff-service`. This is appropriate for stateless JWT APIs where the client does not rely on session cookies. If cookie-based auth is ever introduced, CSRF protection must be re-enabled.

### Session Management

`auth-service` does not explicitly configure `SessionCreationPolicy.STATELESS`. Spring Security may create HTTP sessions even though the service does not use them. This should be hardened by adding:

```java
.sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
```

### Exposed Actuator & H2 Console

Both `actuator` endpoints and the **H2 console** are publicly accessible without authentication:

```java
.requestMatchers("/api/auth/**", "/actuator/**", "/h2-console/**").permitAll()
```

These should be restricted or disabled entirely in non-development environments. The H2 console in particular should not be reachable in production (and is only relevant because the service uses an in-memory database).

### Token Absence of `jti` and `iss`

The current JWT payload does not include:

- **`iss` (issuer):** No issuer claim means any service with the shared secret could produce a valid token for any other service.
- **`jti` (JWT ID):** Without a unique token identifier, token replay detection and explicit revocation are not possible.

Adding these claims is recommended before production hardening.

### Known Gaps Summary

| Gap | Risk | Recommendation |
|-----|------|----------------|
| No refresh token | Users must re-authenticate every 24 h | Implement a `/api/auth/refresh` endpoint |
| No token revocation | Stolen tokens remain valid until expiry | Add a token denylist (Redis) or reduce token TTL |
| `JWT_SECRET` fallback in code | Dev secret could reach production | Fail fast on startup if env var is absent |
| H2 in-memory database | Data lost on restart; not production-grade | Migrate to PostgreSQL for persistent user storage |
| `anyRequest().permitAll()` in BFF | All BFF routes are unauthenticated | Add JWT validation filter to BFF security chain |
| No `iss` / `jti` claims | Replay attacks, cross-service token misuse | Add issuer and unique token ID to JWT payload |
| No `STATELESS` session policy | Unnecessary session memory | Configure `SessionCreationPolicy.STATELESS` |
| No input validation | Blank usernames/passwords accepted | Add `@Valid` + `@NotBlank` to DTOs and controllers |
