package com.example.cloud_cart.service;

import com.example.cloud_cart.entity.*;
import com.example.cloud_cart.event.OrderCreatedEvent;
import com.example.cloud_cart.event.InventoryChangedEvent;
import com.example.cloud_cart.repository.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Optional;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PaymentLifecycleServiceTest {
    private final OrderRepository orders = mock(OrderRepository.class);
    private final ProductRepository products = mock(ProductRepository.class);
    private final UserRepository users = mock(UserRepository.class);
    private final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
    private final PaymentLifecycleService service = new PaymentLifecycleService(orders, products, users, events);
    private final Order order = new Order();
    private final LocalDateTime now = LocalDateTime.of(2026, 1, 1, 12, 0);
    private final Product product = new Product();

    @BeforeEach
    void setup() {
        order.setOrderId(1L);
        order.setUserId(2L);
        order.setTotalAmount(new BigDecimal("199.99"));
        order.setRazorpayOrderId("order_test");
        order.setStatus(OrderStatus.PENDING);
        order.setPaymentExpiresAt(now.minusMinutes(1));
        OrderItem item = new OrderItem();
        item.setProductId(3L);
        item.setQuantity(2);
        order.getItems().add(item);
        product.setAvailableQuantity(5);
        User user = new User();
        user.setEmail("customer@example.test");
        when(orders.findByRazorpayOrderId("order_test")).thenReturn(Optional.of(order));
        when(orders.lockById(1L)).thenReturn(Optional.of(order));
        when(users.findById(2L)).thenReturn(Optional.of(user));
        when(products.findById(3L)).thenReturn(Optional.of(product));
    }

    @Test void failedAttemptCanBeRetriedAndCaptureIsIdempotent() {
        service.failed("order_test");
        assertEquals(OrderStatus.PAYMENT_FAILED, order.getStatus());
        service.captured("order_test", "pay_test", 19999L, "INR");
        service.captured("order_test", "pay_test", 19999L, "INR");
        service.failed("order_test");
        assertEquals(OrderStatus.PAID, order.getStatus());
        assertEquals("pay_test", order.getRazorpayPaymentId());
        assertNotNull(order.getPaidAt());
        verify(events, times(1)).publishEvent(any(OrderCreatedEvent.class));
        assertEquals(5, product.getAvailableQuantity());
    }

    @Test void wrongAmountOrCurrencyNeverMarksPaid() {
        assertThrows(IllegalArgumentException.class, () -> service.captured("order_test", "pay_test", 1, "INR"));
        assertThrows(IllegalArgumentException.class, () -> service.captured("order_test", "pay_test", 19999, "USD"));
        assertEquals(OrderStatus.PENDING, order.getStatus());
        verifyNoInteractions(events);
    }

    @Test void expiryRestoresInventoryOnceAndLateCaptureNeedsReview() {
        service.expire(1L, now);
        service.expire(1L, now);
        assertEquals(7, product.getAvailableQuantity());
        assertEquals(OrderStatus.EXPIRED, order.getStatus());
        service.captured("order_test", "pay_test", 19999, "INR");
        service.captured("order_test", "pay_test", 19999, "INR");
        assertEquals(OrderStatus.PAYMENT_REVIEW, order.getStatus());
        assertEquals("pay_test", order.getRazorpayPaymentId());
        assertEquals(7, product.getAvailableQuantity());
        verify(events, times(1)).publishEvent(any(InventoryChangedEvent.class));
        verify(events, never()).publishEvent(any(OrderCreatedEvent.class));
    }

    @Test void paidOrderIsNotExpired() {
        service.captured("order_test", "pay_test", 19999, "INR");
        service.expire(1L, now);
        assertEquals(OrderStatus.PAID, order.getStatus());
        assertEquals(5, product.getAvailableQuantity());
    }

    @Test void nonExpiredReservationIsUntouched() {
        order.setPaymentExpiresAt(now.plusMinutes(1));
        service.expire(1L, now);
        assertEquals(OrderStatus.PENDING, order.getStatus());
        assertEquals(5, product.getAvailableQuantity());
    }

    @Test void amountConversionIsExact() {
        assertEquals(19999, PaymentService.toPaise(new BigDecimal("199.99")));
        assertThrows(ArithmeticException.class, () -> PaymentService.toPaise(new BigDecimal("1.001")));
        assertThrows(IllegalArgumentException.class, () -> PaymentService.toPaise(BigDecimal.ZERO));
    }
}
