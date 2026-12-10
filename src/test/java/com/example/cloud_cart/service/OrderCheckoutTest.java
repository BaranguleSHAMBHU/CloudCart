package com.example.cloud_cart.service;

import com.example.cloud_cart.dto.OrderResponseDto;
import com.example.cloud_cart.entity.*;
import com.example.cloud_cart.event.InventoryChangedEvent;
import com.example.cloud_cart.event.OrderCreatedEvent;
import com.example.cloud_cart.repository.*;
import com.example.cloud_cart.service.impl.OrderServiceImpl;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import java.math.BigDecimal;
import java.util.Optional;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class OrderCheckoutTest {
    @Test void gatewayIdIsPersistedAndReturnedBeforeConfirmation() throws Exception {
        CartItemRepository cartItems = mock(CartItemRepository.class);
        OrderRepository orders = mock(OrderRepository.class);
        CartRepository carts = mock(CartRepository.class);
        UserRepository users = mock(UserRepository.class);
        ProductRepository products = mock(ProductRepository.class);
        ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
        PaymentService payment = mock(PaymentService.class);
        OrderServiceImpl service = new OrderServiceImpl(cartItems, orders, carts, users, products, events, payment);
        User user = new User(); user.setUserId(1L);
        Cart cart = new Cart(); cart.setUserId(1L);
        CartItem item = new CartItem(); item.setProductId(2L); item.setQuantity(2); item.setCart(cart);
        cart.getItems().add(item);
        Product product = new Product(); product.setProductId(2L); product.setName("Test item");
        product.setPrice(new BigDecimal("50.00")); product.setAvailableQuantity(5);
        when(users.findByEmail("customer@example.test")).thenReturn(Optional.of(user));
        when(carts.lockByUserId(1L)).thenReturn(Optional.of(cart));
        when(products.findById(2L)).thenReturn(Optional.of(product));
        when(orders.saveAndFlush(any(Order.class))).thenAnswer(invocation -> {
            Order order = invocation.getArgument(0); order.setOrderId(3L); return order;
        });
        when(payment.createRazorpayOrder(3L, new BigDecimal("100.00"))).thenReturn("order_test123");
        OrderResponseDto result = service.placeOrder("customer@example.test");
        assertEquals("order_test123", result.getRazorpayOrderId());
        assertEquals("PENDING", result.getStatus());
        assertEquals(3, product.getAvailableQuantity());
        assertTrue(cart.getItems().isEmpty());
        assertNotNull(result.getPaymentExpiresAt());
        var captor = org.mockito.ArgumentCaptor.forClass(Order.class);
        verify(orders).saveAndFlush(captor.capture());
        Order saved = captor.getValue();
        assertEquals("order_test123", saved.getRazorpayOrderId());
        when(orders.findByUserIdOrderByCreatedAtDesc(1L)).thenReturn(List.of(saved));
        assertEquals("order_test123", service.getUserOrders("customer@example.test").getFirst().getRazorpayOrderId());
        verify(events).publishEvent(any(InventoryChangedEvent.class));
        verify(events, never()).publishEvent(any(OrderCreatedEvent.class));
    }
}
