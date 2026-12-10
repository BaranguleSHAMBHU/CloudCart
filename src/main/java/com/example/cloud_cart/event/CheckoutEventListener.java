package com.example.cloud_cart.event;

import com.example.cloud_cart.producer.OrderEventProducer;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
@RequiredArgsConstructor
@Slf4j
public class CheckoutEventListener {
    private final OrderEventProducer producer;
    private final CacheManager cacheManager;

    @TransactionalEventListener
    public void afterPayment(OrderCreatedEvent event) {
        try { producer.sendOrderCreatedEvent(event); }
        catch (RuntimeException e) { log.error("Confirmation publication failed for order {}", event.getOrderId(), e); }
    }

    @TransactionalEventListener
    public void afterInventoryChange(InventoryChangedEvent event) {
        try {
            Cache cache = cacheManager.getCache("products");
            if (cache != null) cache.clear();
        } catch (RuntimeException e) { log.error("Product cache invalidation failed", e); }
    }
}
