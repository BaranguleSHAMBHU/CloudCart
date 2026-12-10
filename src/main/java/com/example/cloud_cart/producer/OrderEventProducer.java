package com.example.cloud_cart.producer;

import com.example.cloud_cart.event.OrderCreatedEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;

@lombok.extern.slf4j.Slf4j
@Service
@RequiredArgsConstructor
public class OrderEventProducer {

    private static final String TOPIC = "order-events";
    
    private final KafkaTemplate<String, Object> kafkaTemplate;

    public void sendOrderCreatedEvent(OrderCreatedEvent event) {
        kafkaTemplate.send(TOPIC, String.valueOf(event.getOrderId()), event)
                .whenComplete((result, error) -> {
                    if (error != null) log.error("Kafka publish failed for order {}", event.getOrderId(), error);
                    else log.info("Published confirmation for order {}", event.getOrderId());
                });
    }
}