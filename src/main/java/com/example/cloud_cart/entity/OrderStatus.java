package com.example.cloud_cart.entity;

public enum OrderStatus {
    PENDING,
    PAYMENT_FAILED,
    PAID,
    EXPIRED,
    PAYMENT_REVIEW,
    CONFIRMED,
    SHIPPED,
    DELIVERED,
    CANCELLED
}