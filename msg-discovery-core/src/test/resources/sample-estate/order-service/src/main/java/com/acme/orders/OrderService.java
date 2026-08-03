package com.acme.orders;

import com.acme.platform.messaging.MessageBus;

/**
 * A pure consumer of the in-house wrapper. Nothing in this file mentions ActiveMQ, JMS or
 * any broker - a text search for "activemq" across the estate would never surface it, yet
 * it is fully dependent on ActiveMQ.
 */
public class OrderService {

    private final MessageBus messageBus = new MessageBus();

    public void submit(String orderId) throws Exception {
        messageBus.publish("ORDER.SUBMIT.Q", orderId);
    }

    public String awaitConfirmation() throws Exception {
        return messageBus.receive("ORDER.CONFIRM.Q");
    }
}
