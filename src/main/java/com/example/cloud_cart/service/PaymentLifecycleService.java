package com.example.cloud_cart.service;

import com.example.cloud_cart.entity.*;
import com.example.cloud_cart.event.InventoryChangedEvent;
import com.example.cloud_cart.event.OrderCreatedEvent;
import com.example.cloud_cart.repository.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;

@Service
@RequiredArgsConstructor
@Slf4j
public class PaymentLifecycleService {
    private final OrderRepository orders;
    private final ProductRepository products;
    private final UserRepository users;
    private final ApplicationEventPublisher events;
    public static final List<OrderStatus> RETRYABLE = List.of(OrderStatus.PENDING, OrderStatus.PAYMENT_FAILED);

    @Transactional
    public void captured(String gatewayOrderId, String paymentId, long amount, String currency) {
        Order order = orders.findByRazorpayOrderId(gatewayOrderId)
                .orElseThrow(() -> new IllegalStateException("Unknown Razorpay order"));
        if (paymentId == null || paymentId.isBlank() || !"INR".equals(currency)
                || amount != PaymentService.toPaise(order.getTotalAmount())) {
            throw new IllegalArgumentException("Captured payment does not match local order");
        }
        if (order.getRazorpayPaymentId() != null) {
            if (paymentId.equals(order.getRazorpayPaymentId())) return;
            throw new IllegalStateException("Unexpected additional captured payment");
        }
        LocalDateTime now = LocalDateTime.now(Clock.systemUTC());
        if (order.getStatus() == OrderStatus.EXPIRED || order.getStatus() == OrderStatus.CANCELLED) {
            order.setRazorpayPaymentId(paymentId);
            order.setPaidAt(now);
            order.setStatus(OrderStatus.PAYMENT_REVIEW);
            log.error("Late capture for order {}; manual refund/reconciliation required", order.getOrderId());
            return;
        }
        if (!RETRYABLE.contains(order.getStatus())) {
            throw new IllegalStateException("Unexpected order state for capture");
        }
        order.setRazorpayPaymentId(paymentId);
        order.setPaidAt(now);
        order.setStatus(OrderStatus.PAID);
        User user = users.findById(order.getUserId()).orElseThrow();
        events.publishEvent(new OrderCreatedEvent(order.getOrderId(), order.getUserId(),
                order.getTotalAmount(), user.getEmail()));
    }

    @Transactional
    public void failed(String gatewayOrderId) {
        Order order = orders.findByRazorpayOrderId(gatewayOrderId)
                .orElseThrow(() -> new IllegalStateException("Unknown Razorpay order"));
        if (order.getStatus() == OrderStatus.PENDING) order.setStatus(OrderStatus.PAYMENT_FAILED);
    }

    @Transactional
    public void expire(Long id, LocalDateTime now) {
        Order order = orders.lockById(id).orElseThrow();
        if (!RETRYABLE.contains(order.getStatus()) || order.getPaymentExpiresAt() == null
                || order.getRazorpayOrderId() == null || order.getPaymentExpiresAt().isAfter(now)) return;
        releaseInventory(order);
        order.setStatus(OrderStatus.EXPIRED);
    }

    private void releaseInventory(Order order) {
        for (OrderItem item : order.getItems()) {
            Product product = products.findById(item.getProductId()).orElseThrow();
            product.setAvailableQuantity(Math.addExact(product.getAvailableQuantity(), item.getQuantity()));
        }
        events.publishEvent(new InventoryChangedEvent());
    }
}
