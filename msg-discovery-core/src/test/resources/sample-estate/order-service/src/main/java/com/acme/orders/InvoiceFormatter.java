package com.acme.orders;

import java.util.ArrayDeque;
import java.util.Queue;

/**
 * The control case. This file has a Queue, a Message and a send() method and has nothing
 * whatsoever to do with messaging. If the scanner reports this file, the generic-name
 * resolution rules have a bug.
 */
public class InvoiceFormatter {

    /** Not a JMS message. */
    public record Message(String subject, String body) {}

    private final Queue<Message> pending = new ArrayDeque<>();

    public void send(Message message) {
        pending.add(message);
    }

    public String format(Message message) {
        return "Kafka-style formatting is not the same as Kafka: " + message.subject();
    }
}
