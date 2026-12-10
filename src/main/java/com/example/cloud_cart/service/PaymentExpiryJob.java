package com.example.cloud_cart.service;

import com.example.cloud_cart.repository.OrderRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import java.time.Clock;
import java.time.LocalDateTime;

@Component
@RequiredArgsConstructor
@Slf4j
public class PaymentExpiryJob {
    private final OrderRepository orders;
    private final PaymentLifecycleService lifecycle;

    @Scheduled(fixedDelayString = "${cloudcart.payment.expiry-check-ms:60000}")
    public void expireReservations() {
        LocalDateTime now = LocalDateTime.now(Clock.systemUTC());
        for (Long id : orders.findExpiredIds(PaymentLifecycleService.RETRYABLE, now, PageRequest.of(0, 100))) {
            try { lifecycle.expire(id, now); }
            catch (RuntimeException e) { log.error("Could not expire order {}", id, e); }
        }
    }
}
