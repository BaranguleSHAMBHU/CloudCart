# CloudCart

A Java 21 and Spring Boot e-commerce API that tracks an order from cart checkout through payment confirmation. The interesting case is a delayed payment notification. The backend has to decide whether to confirm the order, ignore a duplicate or flag a late payment for review.

## Follow an order

1. **Build a cart.** Register and sign in through `/api/users`. Browse `GET /api/products`, add an item with `POST /api/cart/add` and inspect `GET /api/cart`.
2. **Check out.** Authenticated `POST /api/orders` validates the cart, reserves stock, creates a pending order and stores its Razorpay order ID. [Checkout implementation](src/main/java/com/example/cloud_cart/service/impl/OrderServiceImpl.java)
3. **Process the callback.** The [webhook controller](src/main/java/com/example/cloud_cart/controller/PaymentWebhookController.java) checks the signature against the raw request body and handles `order.paid`, `payment.captured` and `payment.failed`.
4. **Check the result.** Use `GET /api/orders` to inspect the payment state. The paid-order event feeds the Kafka notification flow after commit.

| Incoming event | Expected handling |
| --- | --- |
| Valid capture for the expected INR amount | Mark the order `PAID` and record the payment ID. |
| Same capture delivered again | Return without publishing a second paid-order event. |
| Failed attempt | A pending order becomes `PAYMENT_FAILED` and remains eligible for retry. |
| Payment window expires | Release reserved stock for eligible unpaid orders. A late capture requires review. |

See the [payment lifecycle](src/main/java/com/example/cloud_cart/service/PaymentLifecycleService.java) and [expiry job](src/main/java/com/example/cloud_cart/service/PaymentExpiryJob.java).

## Local setup

The application runs as one Spring Boot service. PostgreSQL stores the application data, Redis caches product data and Kafka carries events. Docker Compose starts Redis and Kafka. Run PostgreSQL separately.

1. Install JDK 21 and Docker Compose. Create an empty local PostgreSQL database named `cloudcart_db` on port 5432. Match your local credentials in [application.yml](src/main/resources/application.yml) and keep overrides private.
2. From a fresh clone, copy [.env.example](.env.example) to `.env`. Configure the AWS credentials for S3, SMTP settings and Razorpay **test** credentials. Use a separate webhook secret. Check the S3 region and bucket in the YAML before testing uploads.
3. Start the services from the repository root.

```sh
docker compose up -d
bash mvnw spring-boot:run
```

On Windows, run `.\mvnw.cmd spring-boot:run`. The API uses port 8080. For gateway testing, configure the test webhook to reach `/api/webhooks/payments/razorpay` over HTTPS.

## Test payment handling

```sh
bash mvnw -Dtest=PaymentLifecycleServiceTest,PaymentWebhookControllerTest,OrderCheckoutTest test
```

An external gateway request can succeed even when the local database commit fails. The [payment test plan and migration notes](PHASE6.md) describe this reconciliation gap and how to exercise the integration.
