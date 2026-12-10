package com.example.cloud_cart.service;

import com.razorpay.Order;
import com.razorpay.RazorpayClient;
import com.razorpay.RazorpayException;
import org.json.JSONObject;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;

@Service
public class PaymentService {

    @Value("${razorpay.key.id}")
    private String keyId;

    @Value("${razorpay.key.secret}")
    private String keySecret;

    public static long toPaise(BigDecimal amount) {
        if (amount == null || amount.signum() <= 0) {
            throw new IllegalArgumentException("Payment amount must be positive");
        }
        return amount.movePointRight(2).longValueExact();
    }

    // This creates an order on Razorpay's servers
    public String createRazorpayOrder(Long cloudCartOrderId, BigDecimal amount) throws RazorpayException {
        RazorpayClient razorpay = new RazorpayClient(keyId, keySecret);

        JSONObject orderRequest = new JSONObject();
        // Razorpay expects the amount in paise (multiply by 100)
        long amountInPaise = toPaise(amount);
        
        orderRequest.put("amount", amountInPaise);
        orderRequest.put("currency", "INR");
        orderRequest.put("partial_payment", false);
        orderRequest.put("receipt", "txn_" + cloudCartOrderId);

        Order order = razorpay.orders.create(orderRequest);
        
        // Return the Razorpay Order ID (starts with 'order_')
        return order.get("id");
    }
}