package com.acme.orders;

import org.apache.kafka.clients.producer.ProducerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

/** Straightforward Spring Kafka usage - both a producer and a listener in one class. */
@Component
public class OrderEventPublisher {

    private final KafkaTemplate<String, String> kafkaTemplate;

    public OrderEventPublisher(KafkaTemplate<String, String> kafkaTemplate) {
        this.kafkaTemplate = kafkaTemplate;
    }

    public void publishCreated(String orderId) {
        kafkaTemplate.send("orders.created", orderId);
    }

    public void publishRaw(String orderId) {
        ProducerRecord<String, String> record = new ProducerRecord<>("orders.raw", orderId);
        kafkaTemplate.send(record);
    }

    @KafkaListener(topics = {"orders.shipped", "orders.cancelled"}, groupId = "order-service")
    public void onOrderEvent(String payload) {
        System.out.println(payload);
    }
}
