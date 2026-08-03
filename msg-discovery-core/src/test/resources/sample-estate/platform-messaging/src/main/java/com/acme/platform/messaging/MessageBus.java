package com.acme.platform.messaging;

import javax.jms.Connection;
import javax.jms.ConnectionFactory;
import javax.jms.Destination;
import javax.jms.MessageProducer;
import javax.jms.Session;
import javax.jms.TextMessage;
import org.apache.activemq.ActiveMQConnectionFactory;

/**
 * The in-house front door to messaging. Application code calls publish() and has no idea
 * ActiveMQ is underneath - which is exactly the situation the discovery tool exists to
 * untangle.
 */
public class MessageBus {

    private static final String BROKER_URL = "failover:(tcp://mq-prod-01:61616,tcp://mq-prod-02:61616)";

    private final ConnectionFactory connectionFactory;
    private Connection connection;
    private Session session;

    public MessageBus() {
        this.connectionFactory = new ActiveMQConnectionFactory(BROKER_URL);
    }

    public void publish(String destinationName, String payload) throws Exception {
        Destination destination = session.createQueue(destinationName);
        MessageProducer producer = session.createProducer(destination);
        TextMessage message = session.createTextMessage(payload);
        producer.send(message);
    }

    public String receive(String destinationName) throws Exception {
        Destination destination = session.createQueue(destinationName);
        return session.createConsumer(destination).receive().toString();
    }
}
