package com.example.cloud_cart.service.impl;

import com.example.cloud_cart.dto.OrderItemResponseDto;
import com.example.cloud_cart.dto.OrderResponseDto;
import com.example.cloud_cart.entity.*;
import com.example.cloud_cart.repository.*;
import com.example.cloud_cart.service.OrderService;
import com.example.cloud_cart.service.PaymentService;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.beans.factory.annotation.Value;
import com.example.cloud_cart.event.InventoryChangedEvent;
import com.razorpay.RazorpayException;


import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class OrderServiceImpl implements OrderService {

    private final CartItemRepository cartItemRepository;
    private final OrderRepository orderRepository;
    private final CartRepository cartRepository;
    private final UserRepository userRepository;
    private final ProductRepository productRepository;
    private final ApplicationEventPublisher events;
    private final PaymentService paymentService;
    @Value("${cloudcart.payment.reservation-minutes:30}")
    private long reservationMinutes = 30;

    @Override
    @Transactional
    public OrderResponseDto placeOrder(String email) {
        User user = userRepository.findByEmail(email)
                .orElseThrow(() -> new RuntimeException("User not found"));

        Cart cart = cartRepository.lockByUserId(user.getUserId())
                .orElseThrow(() -> new RuntimeException("Cart not found"));

        if (cart.getItems().isEmpty()) {
            throw new RuntimeException("Cannot place order with an empty cart");
        }

        Order order = new Order();
        order.setUserId(user.getUserId());
        order.setStatus(OrderStatus.PENDING);
        order.setCreatedAt(LocalDateTime.now(java.time.Clock.systemUTC()));

        BigDecimal totalAmount = BigDecimal.ZERO;

        for (CartItem cartItem : cart.getItems()) {
            Product product = productRepository.findById(cartItem.getProductId())
                    .orElseThrow(() -> new RuntimeException("Product not found"));

            if (cartItem.getQuantity() == null || cartItem.getQuantity() <= 0 || product.getPrice().signum() <= 0) {
                throw new IllegalArgumentException("Invalid item quantity or price");
            }
            if (product.getAvailableQuantity() < cartItem.getQuantity()) {
                throw new RuntimeException("Insufficient stock for product: " + product.getName());
            }

            // Deduct inventory
            product.setAvailableQuantity(product.getAvailableQuantity() - cartItem.getQuantity());
            productRepository.save(product);

            OrderItem orderItem = new OrderItem();
            orderItem.setOrder(order);
            orderItem.setProductId(product.getProductId());
            orderItem.setQuantity(cartItem.getQuantity());
            orderItem.setPrice(product.getPrice());

            order.getItems().add(orderItem);
            totalAmount = totalAmount.add(product.getPrice().multiply(BigDecimal.valueOf(cartItem.getQuantity())));
        }

        order.setTotalAmount(totalAmount);
        // Flush inventory and the local order before contacting the gateway.
        Order savedOrder = orderRepository.saveAndFlush(order);
        try {
            String gatewayId = paymentService.createRazorpayOrder(savedOrder.getOrderId(), totalAmount);
            if (gatewayId == null || gatewayId.isBlank()) {
                throw new IllegalStateException("Razorpay returned no order ID");
            }
            savedOrder.setRazorpayOrderId(gatewayId);
            savedOrder.setPaymentExpiresAt(LocalDateTime.now(java.time.Clock.systemUTC())
                    .plusMinutes(reservationMinutes));
        } catch (RazorpayException e) {
            throw new IllegalStateException("Failed to initiate payment", e);
        }
        // Preserve the existing explicit deletion + orphan removal strategy.
        cartItemRepository.deleteAll(cart.getItems());
        cart.getItems().clear();
        events.publishEvent(new InventoryChangedEvent());
        return mapToResponseDto(savedOrder);
    }

    @Override
    @Transactional(readOnly = true)
    public List<OrderResponseDto> getUserOrders(String email) {
        User user = userRepository.findByEmail(email)
                .orElseThrow(() -> new RuntimeException("User not found"));

        return orderRepository.findByUserIdOrderByCreatedAtDesc(user.getUserId())
                .stream()
                .map(this::mapToResponseDto)
                .collect(Collectors.toList());
    }

    private OrderResponseDto mapToResponseDto(Order order) {
        OrderResponseDto dto = new OrderResponseDto();
        dto.setOrderId(order.getOrderId());
        dto.setTotalAmount(order.getTotalAmount());
        dto.setStatus(order.getStatus().name());
        dto.setCreatedAt(order.getCreatedAt());
        dto.setRazorpayOrderId(order.getRazorpayOrderId());
        dto.setRazorpayPaymentId(order.getRazorpayPaymentId());
        dto.setPaymentExpiresAt(order.getPaymentExpiresAt());
        dto.setPaidAt(order.getPaidAt());

        List<OrderItemResponseDto> itemDtos = new ArrayList<>();
        for (OrderItem item : order.getItems()) {
            Product product = productRepository.findById(item.getProductId()).orElse(null);

            OrderItemResponseDto itemDto = new OrderItemResponseDto();
            itemDto.setProductId(item.getProductId());
            itemDto.setProductName(product != null ? product.getName() : "Unknown Product");
            itemDto.setQuantity(item.getQuantity());
            itemDto.setPriceAtPurchase(item.getPrice());
            itemDtos.add(itemDto);
        }

        dto.setItems(itemDtos);
        return dto;
    }
}