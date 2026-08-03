package com.boeing.msgdiscovery.model;

/**
 * The messaging systems this tool knows how to recognise.
 *
 * <p>The enum constant is the graph key: every {@code (:MessagingSystem)} node in Neo4J
 * is MERGE'd on {@code id}, so adding a member here is all it takes to make a new
 * system addressable from a Cypher query.
 *
 * <p>{@link #HOME_GROWN} is deliberately part of the same list even though nobody ships
 * it. In a legacy estate the in-house "MessageBus" or "QueueHelper" class <em>is</em> the
 * messaging system as far as most application code is concerned; developers never see the
 * ActiveMQ underneath. Modelling it as a first-class system means the fan-out queries
 * ("who talks to messaging at all?") return honest answers, and the
 * {@code (:Wrapper)-[:WRAPS]->(:MessagingSystem)} edges then reveal what is really
 * underneath.
 *
 * <p>{@link #JMS_GENERIC} is the escape hatch for code written against
 * {@code javax.jms}/{@code jakarta.jms} only. Such a file is provably doing messaging but
 * the broker is chosen at deploy time by JNDI, so attributing it to a vendor would be a
 * lie. It shows up as its own bar on the dashboard, which is usually the most interesting
 * bar on a migration project.
 */
public enum MessagingSystem {

    ACTIVEMQ(
        "ActiveMQ",
        "Apache",
        "BROKER",
        "Apache ActiveMQ (Classic or Artemis) - openwire/tcp, failover transports, embedded brokers",
        "amber"
    ),

    KAFKA(
        "Kafka",
        "Apache",
        "STREAM",
        "Apache Kafka - producers, consumers, streams, Spring KafkaTemplate and @KafkaListener",
        "violet"
    ),

    JBOSSMQ(
        "JBossMQ",
        "JBoss / Red Hat",
        "LEGACY_BROKER",
        "Legacy JBossMQ, JBoss Messaging and HornetQ - jnp:// JNDI lookups, UIL2 transports",
        "ember"
    ),

    RABBITMQ(
        "RabbitMQ",
        "VMware",
        "BROKER",
        "RabbitMQ / AMQP - the amqp client, Spring AMQP, @RabbitListener",
        "coral"
    ),

    IBMMQ(
        "IBM MQ",
        "IBM",
        "BROKER",
        "IBM MQ (formerly WebSphere MQ / MQSeries) - com.ibm.mq and com.ibm.msg.client",
        "sky"
    ),

    JMS_GENERIC(
        "Generic JMS",
        "Jakarta / Java EE",
        "SPEC",
        "Vendor-neutral JMS API usage - the broker is bound at deploy time via JNDI",
        "steel"
    ),

    HOME_GROWN(
        "Home-Grown",
        "In-House",
        "WRAPPER",
        "In-house messaging abstractions that hide a real broker behind a local API",
        "lime"
    );

    private final String displayName;
    private final String vendor;
    private final String category;
    private final String description;
    private final String colorKey;

    MessagingSystem(String displayName, String vendor, String category,
                    String description, String colorKey) {
        this.displayName = displayName;
        this.vendor = vendor;
        this.category = category;
        this.description = description;
        this.colorKey = colorKey;
    }

    public String displayName() { return displayName; }
    public String vendor()      { return vendor; }
    public String category()    { return category; }
    public String description() { return description; }

    /**
     * Palette slot the frontend uses for this system. Kept on the server so the
     * dashboard, the graph view and the query tables all agree on what colour
     * "Kafka" is without three copies of the mapping drifting apart.
     */
    public String colorKey()    { return colorKey; }

    /**
     * Lenient lookup used when reading a system id back out of the graph or off a
     * query string. Returns {@code null} rather than throwing, because an unknown id
     * from user input is a 400, not a 500.
     */
    public static MessagingSystem fromId(String id) {
        if (id == null) {
            return null;
        }
        for (MessagingSystem system : values()) {
            if (system.name().equalsIgnoreCase(id)) {
                return system;
            }
        }
        return null;
    }
}
