package com.example.cloud_cart.controller;

import com.example.cloud_cart.service.PaymentLifecycleService;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import java.nio.charset.StandardCharsets;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PaymentWebhookControllerTest {
    @Test void rawSignatureIsVerifiedAndTamperingRejected() {
        byte[] body = "The quick brown fox jumps over the lazy dog".getBytes(StandardCharsets.UTF_8);
        String signature = "f7bc83f430538424b13298e6aa6fb143ef4d59a14946175997479dbc2d1a3cd8";
        assertTrue(PaymentWebhookController.validSignature(body, signature, "key"));
        assertFalse(PaymentWebhookController.validSignature(body, signature, "wrong"));
        assertFalse(PaymentWebhookController.validSignature(body, null, "key"));
        assertFalse(PaymentWebhookController.validSignature(body, "z".repeat(64), "key"));
    }

    @Test void invalidSignatureDoesNotCallPaymentService() {
        PaymentLifecycleService lifecycle = mock(PaymentLifecycleService.class);
        PaymentWebhookController controller = new PaymentWebhookController(lifecycle);
        ReflectionTestUtils.setField(controller, "webhookSecret", "test-secret");
        assertEquals(401, controller.handleRazorpayWebhook("{}".getBytes(StandardCharsets.UTF_8), "bad").getStatusCode().value());
        verifyNoInteractions(lifecycle);
    }
}
