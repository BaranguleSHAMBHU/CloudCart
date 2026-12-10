# Phase 6 — Razorpay payment lifecycle

## Status
Source implementation and unit tests added. Not yet compiled or run: Java 21 is available in the editing environment, but Maven is not installed and the wrapper cannot download Maven. No external service or real payment was contacted. Use Razorpay TEST mode only.

## Design
- POST `/api/orders` (JWT) validates stock, creates a local PENDING order, reserves stock, requests the Razorpay order, persists its ID, and clears the cart in a transaction. Gateway creation errors roll back local changes. A successful external create followed by local commit failure can leave an orphan gateway order; reconciliation remains pending.
- GET `/api/orders` (JWT) now returns `razorpayOrderId`, `razorpayPaymentId`, `paymentExpiresAt`, `paidAt`, along with existing fields. Times in new orders use UTC; older `createdAt` values may be local time.
- POST `/api/webhooks/payments/razorpay` is public but requires HMAC-SHA256 of the raw request bytes in `X-Razorpay-Signature`. Use a distinct webhook secret. `order.paid` and `payment.captured` check captured status, persisted gateway ID, INR and exact expected amount. `payment.failed` changes PENDING to PAYMENT_FAILED, not a terminal cancellation. An order-level database write lock and stored payment ID prevent repeated successful processing.
- PAID triggers the existing `OrderCreatedEvent` only after commit. Product cache invalidation also runs after commit. Delivery is best effort, NOT atomic with PostgreSQL; a durable outbox and consumer retry/deduplication remain necessary.
- Local reservation expiry defaults to 30 minutes; a scheduled task checks every 60 seconds and releases stock once. A capture while stock is still reserved is accepted even if the deadline elapsed. A capture after stock release becomes PAYMENT_REVIEW with the payment ID recorded; do not fulfill it. A human must reconcile/refund in Razorpay. This local expiry does not cancel the external Razorpay order. Failed/expired orders can be viewed through order history; their cart is not restored automatically. Customers need to re-add items after expiry.
- Existing orders lacking gateway IDs cannot be matched safely or expired by the scheduler. Reconcile them manually before using the new flow on existing data. Do not assume they were unpaid.

## Local setup
1. Back up your existing project and database. Copy changes into your local Git working tree, retaining your own `.git` and `.env`. No private `.env` or Git history is included in the delivered ZIP.
2. Java 21 and Maven 3.9.x. Wrapper URL pinned to Maven 3.9.11. On Windows use `mvnw.cmd`; on Unix use `bash mvnw`.
3. Copy `.env.example` to `.env` if needed; set your own test credentials. The existing application has a local PostgreSQL password and JWT configuration that require hardening before deployment. Do not publish real secrets.
4. Start PostgreSQL, Redis and Kafka using the existing local setup / Docker Compose. Check that the mail configuration is valid. Use a fresh development database if possible. The project still uses `ddl-auto: update`.
5. On an existing PostgreSQL database Hibernate may not update the old enum check constraint. Inspect it before starting checkout: `SELECT conname, pg_get_constraintdef(oid) FROM pg_constraint WHERE conrelid = 'orders'::regclass;` Back up first. For the usual generated `orders_status_check`, after the new columns exist, update the constraint in a transaction (adjust name if different):

```sql
BEGIN;
ALTER TABLE orders DROP CONSTRAINT IF EXISTS orders_status_check;
ALTER TABLE orders ADD CONSTRAINT orders_status_check CHECK (status IN ('PENDING','PAYMENT_FAILED','PAID','EXPIRED','PAYMENT_REVIEW','CONFIRMED','SHIPPED','DELIVERED','CANCELLED'));
COMMIT;
```

Ensure new unique constraints exist for gateway order/payment IDs; verify generated schema. Do not run this blindly against production data. Formal Flyway migrations are still pending.

## Build and tests
```powershell
.\mvnw.cmd -Dtest=PaymentLifecycleServiceTest,PaymentWebhookControllerTest,OrderCheckoutTest test
.\mvnw.cmd spring-boot:run
```
Unix: use `bash mvnw` instead. Existing `contextLoads()` may need full external configuration. Tests added cover signature rejection, exact paise conversion, wrong amount/currency, failed retry, duplicate capture, expiry, late capture and paid-order protection. They are mock-based; database concurrency and real rollback still require integration tests.

## End-to-end test checklist
1. Register/login and add an in-stock product to the cart with a positive quantity. POST `/api/orders` with Bearer JWT. Expect 201, PENDING and a non-null gateway ID. Confirm GET `/api/orders` returns the same ID and stock decreased once.
2. In Razorpay test dashboard configure the HTTPS webhook URL `/api/webhooks/payments/razorpay`, using a tunnel to your local port 8080 if needed. Set the same secret in `.env`; subscribe to `order.paid`, `payment.captured`, `payment.failed`. Enable automatic payment capture in the test account.
3. Use Razorpay test Checkout with the public test key ID and returned order ID (never expose key secret). Complete a test payment. GET orders should now show PAID and a payment ID. Check Kafka and email logs. No frontend checkout is included yet.
4. Replay the same signed event; expect HTTP 200 with no second confirmation publication. Invalid/missing signatures should return 401. A correctly signed mismatched amount/currency should return 400; missing local order or a processing/database failure should return 503 so the gateway can retry.
5. Test a failed attempt and retry with the same order before expiry. Test expiry (temporarily set reservation-minutes to 1), inspect stock restoration, and verify a late capture is PAYMENT_REVIEW without sending an order confirmation. Do not fulfill or ignore late captures; reconcile and refund in test mode.
6. Simulate gateway failure and simultaneous checkout/payment/expiry to verify real database locking and rollback. Revert shorter expiration after testing.

## Remaining
Production readiness requires durable payment reconciliation/refunds and outbox, robust error handling, administrative authorization, secret management, migrations, database integration tests and checkout UI. The current scheduler can release stock even when a gateway capture has occurred but the webhook is delayed; that payment enters review instead of fulfillment. This is an explicit interim tradeoff, not automated refund handling.

Razorpay docs: https://razorpay.com/docs/webhooks/ ; https://razorpay.com/docs/webhooks/validate-test/ ; https://razorpay.com/docs/webhooks/orders/ .
