package com.example.cloud_cart.controller;

import com.example.cloud_cart.service.PaymentLifecycleService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.json.JSONException;
import org.json.JSONObject;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.GeneralSecurityException;
import java.util.HexFormat;

@RestController
@RequestMapping("/api/webhooks/payments")
@RequiredArgsConstructor
@Slf4j
public class PaymentWebhookController {
    private final PaymentLifecycleService lifecycle;
    @Value("${razorpay.webhook.secret}")
    private String webhookSecret;

    @PostMapping("/razorpay")
    public ResponseEntity<String> handleRazorpayWebhook(@RequestBody byte[] payload,
            @RequestHeader(value = "X-Razorpay-Signature", required = false) String signature) {
        if (!validSignature(payload, signature, webhookSecret)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body("Invalid signature");
        }
        try {
            JSONObject json = new JSONObject(new String(payload, StandardCharsets.UTF_8));
            String event = json.getString("event");
            if (!"order.paid".equals(event) && !"payment.captured".equals(event)
                    && !"payment.failed".equals(event)) return ResponseEntity.ok("Ignored");
            JSONObject payment = json.getJSONObject("payload").getJSONObject("payment").getJSONObject("entity");
            String gatewayId = payment.getString("order_id");
            if (gatewayId.isBlank()) throw new IllegalArgumentException("Missing gateway order ID");
            if ("payment.failed".equals(event)) {
                if (!"failed".equals(payment.getString("status"))) throw new IllegalArgumentException("Unexpected status");
                lifecycle.failed(gatewayId);
            } else {
                if (!"captured".equals(payment.getString("status"))) throw new IllegalArgumentException("Not captured");
                if ("order.paid".equals(event)) {
                    JSONObject order = json.getJSONObject("payload").getJSONObject("order").getJSONObject("entity");
                    if (!gatewayId.equals(order.getString("id")) || !"paid".equals(order.getString("status"))
                            || order.getLong("amount_due") != 0 || order.getLong("amount_paid") != payment.getLong("amount")) {
                        throw new IllegalArgumentException("Inconsistent paid order");
                    }
                }
                lifecycle.captured(gatewayId, payment.getString("id"), payment.getLong("amount"), payment.getString("currency"));
            }
            return ResponseEntity.ok("OK");
        } catch (JSONException | IllegalArgumentException e) {
            log.warn("Invalid signed payment event: {}", e.getClass().getSimpleName());
            return ResponseEntity.badRequest().body("Invalid payment event");
        } catch (RuntimeException e) {
            log.error("Payment webhook processing failed", e);
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body("Retry later");
        }
    }

    public static boolean validSignature(byte[] payload, String signature, String secret) {
        if (signature == null || secret == null || secret.isBlank() || signature.length() != 64) return false;
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return MessageDigest.isEqual(mac.doFinal(payload), HexFormat.of().parseHex(signature));
        } catch (GeneralSecurityException | IllegalArgumentException e) { return false; }
    }
}
