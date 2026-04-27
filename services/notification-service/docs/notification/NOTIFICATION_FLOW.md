# Notification Service — Flow Documentation

## 1. Event Consumption

### Current State

The notification-service does **not yet consume Kafka events directly**. In the current implementation, notifications are triggered exclusively via an inbound REST call to `POST /api/notifications/email`. The BFF layer (or any upstream service) is responsible for calling this endpoint when a notification should be dispatched.

```
Upstream caller (BFF / other service)
        │
        ▼
POST /api/notifications/email
        │
        ▼
NotificationController.send()
        │
        ▼
NotificationService.send()   ← stub: log.info only
```

### Intended Event-Driven Architecture

The service is designed to become a Kafka consumer that reacts to domain events published by other services. The primary event of interest is `DocumentStatusEvent` on the `doc.status` topic (produced by the ingestion-service whenever a document transitions to `INDEXED` or `FAILED`).

A future `@KafkaListener` would subscribe to `doc.status` under consumer group `notification-service` and trigger the appropriate notification channel based on the event's `status` field.

| Topic | Event Type | Consumer Group | Trigger Condition |
|---|---|---|---|
| `doc.status` | `DocumentStatusEvent` | `notification-service` | `status == INDEXED` or `status == FAILED` |

The `DocumentStatusEvent` fields relevant to notification:

| Field | Type | Description |
|---|---|---|
| `documentId` | `String` | Unique identifier for the document |
| `status` | `String` | `PROCESSING`, `INDEXED`, or `FAILED` |
| `chunkCount` | `Integer` | Number of indexed chunks (on success) |
| `errorMessage` | `String` | Failure reason (on error) |

---

## 2. Notification Channels

### Email

The only channel currently wired into the service. `NotificationController` exposes a single endpoint that accepts a `NotificationRequest` payload:

```java
public record NotificationRequest(String email, String subject, String body) {}
```

`NotificationService.send()` is a **stub** — it logs the recipient and subject at `INFO` level and performs no actual delivery.

```java
log.info("Mock email to {} with subject {}", request.email(), request.subject());
```

To activate real email delivery, the following additions are required:

1. Add `spring-boot-starter-mail` to `pom.xml`.
2. Configure SMTP properties in `application.yml` (`spring.mail.host`, `port`, `username`, `password`).
3. Inject `JavaMailSender` into `NotificationService` and replace the stub with `MimeMessage` construction and `mailSender.send(...)`.

### SMS

Not yet implemented. The `NotificationRequest` DTO carries no phone number field. SMS delivery would require:

- Adding a `phoneNumber` field to `NotificationRequest` (or a dedicated DTO).
- Integrating a provider SDK (e.g. Twilio, AWS SNS).
- Registering a `SmsNotificationService` bean alongside the existing email service.

### Push / Webhook (Other)

Not yet implemented. Future channels (Slack webhooks, in-app push notifications) would follow the same pattern: a dedicated channel service implementing a common `NotificationChannel` interface, selected at runtime based on the event type or user preference.

---

## 3. Trigger Logic

### REST Trigger (Current)

Notifications are triggered synchronously when `POST /api/notifications/email` is called. The controller delegates immediately to `NotificationService.send()` and returns `200 OK` once the (stub) send completes.

```
POST /api/notifications/email  { email, subject, body }
        │
        ▼
NotificationController.send(request)
        │
        ▼
NotificationService.send(request)
        │
        └─► log.info("Mock email to {} ...", email, subject)
        │
        ▼
ResponseEntity.ok().build()  → 200 OK
```

### Event-Driven Trigger (Intended)

Once Kafka consumption is wired up, the trigger logic should evaluate the incoming `DocumentStatusEvent` and decide:

| Condition | Notification |
|---|---|
| `status == INDEXED` | Success email: document processed, `chunkCount` chunks indexed |
| `status == FAILED` | Failure email: document processing failed, `errorMessage` included |
| `status == PROCESSING` | No notification (intermediate state, no action needed) |

The resolved recipient address should be looked up by `documentId` from a user/document ownership store, or carried directly in the event payload if the event schema is extended to include `userEmail`.

---

## 4. Error Handling

### Input Validation

The current `NotificationController` performs no explicit null checks on the incoming `NotificationRequest`. If any field (`email`, `subject`, `body`) is null, `NotificationService.send()` will log a partial entry without throwing — this is safe only because the current implementation is a stub. Once real delivery is added, null-field guards must be introduced before constructing the mail message.

### SMTP / Delivery Failures

Once `JavaMailSender` is integrated, `send()` may throw `MailException` (a `RuntimeException` subclass). Without a surrounding try/catch, this exception propagates to the controller and results in an unhandled `500 Internal Server Error` response. A minimal robust implementation should:

1. Catch `MailException` in `NotificationService.send()`.
2. Log the failure at `ERROR` level with the recipient and exception message.
3. Return a structured error response or re-throw a domain-specific exception for the controller to translate into a `503 Service Unavailable`.

### Kafka Consumer Failures (Future)

When the Kafka listener is introduced, failed notification attempts inside the listener must not cause the event to be re-consumed indefinitely. The recommended strategy:

- Wrap the delivery attempt in a try/catch inside the listener method.
- On `MailException` or other delivery failure, log the error and **do not re-throw** — this acknowledges the Kafka message and prevents infinite retry loops.
- For critical notifications (e.g. `FAILED` document status), publish a `NOTIFICATION_FAILED` event or write to a dead-letter topic so failures can be monitored and replayed.

### Missing Kafka / Mail Configuration

The service starts cleanly without Kafka or mail dependencies (`pom.xml` contains neither `spring-kafka` nor `spring-boot-starter-mail`). Any attempt to add these without corresponding `application.yml` entries will cause a `BeanCreationException` at startup. All new infrastructure beans should be guarded with `@ConditionalOnProperty` to allow the service to start in degraded/stub mode when credentials are absent.
