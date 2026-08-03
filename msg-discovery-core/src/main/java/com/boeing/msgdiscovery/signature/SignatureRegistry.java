package com.boeing.msgdiscovery.signature;

import com.boeing.msgdiscovery.model.MessagingSystem;
import com.boeing.msgdiscovery.model.UsageRole;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The knowledge base: how each supported messaging system shows up in Java source,
 * config files and build files.
 *
 * <p>This is the one file to edit when detection misses something in your estate. Every
 * detector in the tool reads from here and nowhere else, so a new package prefix or an
 * in-house broker port added below immediately changes what the scanner finds.
 *
 * <h2>On generic names</h2>
 * JMS and the vendor clients fight over the same nouns. {@code ConnectionFactory} exists in
 * {@code javax.jms}, {@code com.rabbitmq.client} and {@code com.ibm.mq.jms};
 * {@code Queue}, {@code Message}, {@code Session} and {@code Connection} appear in ordinary
 * business code that has nothing to do with messaging. Those names live in
 * {@code importOnlyTypes} and are attributed only when an import says where they came from.
 * A false "this file uses IBM MQ" costs far more reviewer trust than a missed weak signal.
 *
 * <h2>On ports</h2>
 * The port patterns ({@code :61616}, {@code :9092}, {@code :1414}, {@code :1099}) are the
 * single most reliable way to find hardcoded broker endpoints, which is exactly the list a
 * migration wants on day one. They are also the most likely to produce the odd false
 * positive, which is why they land as {@code STRING_LITERAL} evidence - visible, weighted
 * low, and always shown with the surrounding snippet so a human can dismiss it in a glance.
 */
public final class SignatureRegistry {

    private SignatureRegistry() {
    }

    /**
     * Package prefixes that are messaging-related but too broad to attribute to one vendor.
     * Used to keep {@code javax.naming} JNDI lookups from being read as evidence on their own.
     */
    private static final List<String> JNDI_PREFIXES = List.of("javax.naming", "jakarta.naming");

    private static final List<MessagingSignature> SIGNATURES = List.of(

        // ------------------------------------------------------------------
        // Apache ActiveMQ (Classic 5.x and Artemis)
        // ------------------------------------------------------------------
        new MessagingSignature(
            MessagingSystem.ACTIVEMQ,
            List.of(
                "org.apache.activemq",
                "org.apache.qpid.jms"            // Qpid JMS is the usual AMQP client against Artemis
            ),
            Set.of(
                "ActiveMQConnectionFactory", "ActiveMQXAConnectionFactory",
                "ActiveMQQueueConnectionFactory", "ActiveMQTopicConnectionFactory",
                "ActiveMQConnection", "ActiveMQSession", "ActiveMQDestination",
                "ActiveMQQueue", "ActiveMQTopic", "ActiveMQTextMessage",
                "ActiveMQObjectMessage", "ActiveMQBytesMessage", "ActiveMQMapMessage",
                "ActiveMQMessageProducer", "ActiveMQMessageConsumer",
                "ActiveMQInitialContextFactory", "ActiveMQSslConnectionFactory",
                "PooledConnectionFactory", "JmsPoolConnectionFactory",
                "BrokerService", "BrokerFactory", "EmbeddedActiveMQ", "ActiveMQServer",
                "ActiveMQServers", "ServerLocator", "ClientSessionFactory",
                "ActiveMQJMSClient", "TransportConnector", "RedeliveryPolicy",
                "JmsConnectionFactory"           // org.apache.qpid.jms
            ),
            Set.of(),
            Set.of(
                "ActiveMQConnectionFactory", "ActiveMQXAConnectionFactory",
                "ActiveMQQueueConnectionFactory", "ActiveMQTopicConnectionFactory",
                "ActiveMQSslConnectionFactory", "ActiveMQInitialContextFactory",
                "PooledConnectionFactory", "JmsPoolConnectionFactory",
                "BrokerService", "BrokerFactory", "EmbeddedActiveMQ", "ActiveMQServer",
                "ActiveMQServers", "ServerLocator", "ClientSessionFactory",
                "ActiveMQJMSClient", "TransportConnector", "RedeliveryPolicy"
            ),
            Map.of(),
            List.of(
                Pattern.compile("(?i)failover:"),
                Pattern.compile("(?i)\\bvm://"),
                Pattern.compile("(?i)\\bnio://"),
                Pattern.compile("(?i)\\bdiscovery:"),
                Pattern.compile(":6161[6-9]\\b"),        // 61616 openwire, 61617 ssl
                Pattern.compile(":5445\\b"),             // Artemis core
                Pattern.compile("(?i)\\bactivemq\\b")
            ),
            List.of(
                "spring.activemq", "activemq.broker", "brokerurl", "broker-url",
                "broker.url", "artemis.", "spring.artemis"
            ),
            List.of(
                "org.apache.activemq", "activemq-client", "activemq-broker",
                "activemq-pool", "activemq-camel", "artemis-jms-client",
                "artemis-server", "spring-boot-starter-activemq",
                "spring-boot-starter-artemis"
            ),
            Set.of("createConnection", "setBrokerURL", "getBrokerURL", "setTrustAllPackages")
        ),

        // ------------------------------------------------------------------
        // Apache Kafka (plain clients, Spring Kafka, Streams)
        // ------------------------------------------------------------------
        new MessagingSignature(
            MessagingSystem.KAFKA,
            List.of(
                "org.apache.kafka",
                "org.springframework.kafka",
                "io.confluent.kafka",
                "kafka.javaapi",                 // ancient Scala-era client, still in the wild
                "kafka.consumer",
                "kafka.producer"
            ),
            Set.of(
                "KafkaProducer", "KafkaConsumer", "MockProducer", "MockConsumer",
                "ProducerRecord", "ConsumerRecord", "ConsumerRecords", "RecordMetadata",
                "ProducerConfig", "ConsumerConfig", "StreamsConfig", "AdminClientConfig",
                "KafkaTemplate", "ReplyingKafkaTemplate", "RoutingKafkaTemplate",
                "ProducerFactory", "ConsumerFactory",
                "DefaultKafkaProducerFactory", "DefaultKafkaConsumerFactory",
                "ConcurrentKafkaListenerContainerFactory", "KafkaListenerContainerFactory",
                "KafkaMessageListenerContainer", "ConcurrentMessageListenerContainer",
                "ContainerProperties", "KafkaAdmin", "AdminClient", "KafkaAdminClient",
                "NewTopic", "TopicPartition", "OffsetAndMetadata",
                "KafkaStreams", "StreamsBuilder", "KStream", "KTable", "GlobalKTable",
                "SendResult", "KafkaHeaders", "Acknowledgment",
                "StringSerializer", "StringDeserializer", "JsonSerializer", "JsonDeserializer",
                "ByteArraySerializer", "ByteArrayDeserializer"
            ),
            Set.of(),
            Set.of(
                "KafkaProducer", "KafkaConsumer", "ProducerConfig", "ConsumerConfig",
                "StreamsConfig", "AdminClientConfig", "DefaultKafkaProducerFactory",
                "DefaultKafkaConsumerFactory", "ConcurrentKafkaListenerContainerFactory",
                "KafkaListenerContainerFactory", "KafkaAdmin", "AdminClient",
                "KafkaAdminClient", "NewTopic", "KafkaStreams", "StreamsBuilder",
                "ProducerFactory", "ConsumerFactory", "KafkaTemplate"
            ),
            Map.of(
                "KafkaListener", UsageRole.USES,
                "KafkaHandler", UsageRole.USES,
                "RetryableTopic", UsageRole.USES,
                "DltHandler", UsageRole.USES,
                "EnableKafka", UsageRole.DEFINES,
                "EnableKafkaStreams", UsageRole.DEFINES
            ),
            List.of(
                Pattern.compile("bootstrap\\.servers"),
                Pattern.compile("(?i)bootstrap-servers"),
                Pattern.compile(":909[2-4]\\b"),
                Pattern.compile("(?i)\\bkafka\\b")
            ),
            List.of(
                "spring.kafka", "bootstrap.servers", "bootstrap-servers",
                "kafka.", "schema.registry"
            ),
            List.of(
                "org.apache.kafka", "kafka-clients", "kafka-streams", "kafka_2.",
                "spring-kafka", "io.confluent", "kafka-avro-serializer"
            ),
            Set.of("send", "poll", "subscribe", "commitSync", "commitAsync", "seekToBeginning")
        ),

        // ------------------------------------------------------------------
        // JBossMQ / JBoss Messaging / HornetQ - the legacy stack
        // ------------------------------------------------------------------
        new MessagingSignature(
            MessagingSystem.JBOSSMQ,
            List.of(
                "org.jboss.mq",
                "org.jboss.jms",
                "org.jboss.messaging",
                "org.jboss.naming",
                "org.jnp",
                "org.hornetq"
            ),
            Set.of(
                // JBossMQ's client classes are all Spy* - a gift to static analysis
                "SpyConnectionFactory", "SpyXAConnectionFactory", "SpyQueueConnectionFactory",
                "SpyTopicConnectionFactory", "SpyConnection", "SpySession",
                "SpyDestination", "SpyQueue", "SpyTopic", "SpyMessage", "SpyTextMessage",
                "UILServerILService", "UILClientILService", "OILServerILService",
                "JBossMQProvider", "JBossConnectionFactory", "JBossQueue", "JBossTopic",
                "HornetQConnectionFactory", "HornetQXAConnectionFactory",
                "HornetQJMSClient", "HornetQQueue", "HornetQTopic", "HornetQDestination",
                "TransportConfiguration", "NettyConnectorFactory",
                "NamingContextFactory", "JBossRemotingConnectionFactory"
            ),
            Set.of(),
            Set.of(
                "SpyConnectionFactory", "SpyXAConnectionFactory", "SpyQueueConnectionFactory",
                "SpyTopicConnectionFactory", "UILServerILService", "OILServerILService",
                "JBossMQProvider", "JBossConnectionFactory",
                "HornetQConnectionFactory", "HornetQXAConnectionFactory", "HornetQJMSClient",
                "TransportConfiguration", "NettyConnectorFactory", "NamingContextFactory"
            ),
            Map.of(),
            List.of(
                Pattern.compile("(?i)\\bjnp://"),
                Pattern.compile("org\\.jnp\\.interfaces"),
                Pattern.compile(":1099\\b"),             // JNP naming
                Pattern.compile(":8093\\b"),             // JBossMQ UIL2
                Pattern.compile(":544[45]\\b"),          // HornetQ / Netty acceptor
                Pattern.compile("(?i)ConnectionFactory\\b(?=[^\"]*jboss)"),
                Pattern.compile("(?i)\\bjbossmq\\b"),
                Pattern.compile("(?i)\\bhornetq\\b")
            ),
            List.of(
                "java.naming.provider.url", "java.naming.factory.initial",
                "jboss.naming", "jbossmq", "hornetq", "jboss.bind.address"
            ),
            List.of(
                "org.jboss.mq", "jbossmq", "jbossall-client", "jboss-messaging",
                "jnp-client", "org.hornetq", "hornetq-jms-client", "hornetq-core-client",
                "jboss-client", "org.jboss.naming"
            ),
            Set.of("lookup", "createQueueConnection", "createTopicConnection")
        ),

        // ------------------------------------------------------------------
        // RabbitMQ / AMQP
        // ------------------------------------------------------------------
        new MessagingSignature(
            MessagingSystem.RABBITMQ,
            List.of(
                "com.rabbitmq",
                "org.springframework.amqp"
            ),
            Set.of(
                "RabbitTemplate", "AmqpTemplate", "RabbitAdmin", "AmqpAdmin",
                "RabbitListenerContainerFactory", "SimpleRabbitListenerContainerFactory",
                "DirectRabbitListenerContainerFactory", "SimpleMessageListenerContainer",
                "TopicExchange", "DirectExchange", "FanoutExchange", "HeadersExchange",
                "BindingBuilder", "MessageProperties",
                "Jackson2JsonMessageConverter", "AmqpException", "ConnectionNameStrategy"
            ),
            Set.of("ConnectionFactory", "CachingConnectionFactory", "Channel",
                   "Connection", "Queue", "Binding", "Exchange", "Message"),
            Set.of(
                "RabbitTemplate", "RabbitAdmin", "CachingConnectionFactory",
                "SimpleRabbitListenerContainerFactory", "DirectRabbitListenerContainerFactory",
                "RabbitListenerContainerFactory", "SimpleMessageListenerContainer",
                "TopicExchange", "DirectExchange", "FanoutExchange", "HeadersExchange"
            ),
            Map.of(
                "RabbitListener", UsageRole.USES,
                "RabbitHandler", UsageRole.USES,
                "EnableRabbit", UsageRole.DEFINES
            ),
            List.of(
                Pattern.compile("(?i)\\bamqps?://"),
                Pattern.compile(":567[12]\\b"),
                Pattern.compile("(?i)\\brabbitmq\\b")
            ),
            List.of("spring.rabbitmq", "rabbitmq.", "amqp."),
            List.of(
                "com.rabbitmq", "amqp-client", "spring-rabbit", "spring-amqp",
                "spring-boot-starter-amqp"
            ),
            Set.of("convertAndSend", "basicPublish", "basicConsume", "queueDeclare", "exchangeDeclare")
        ),

        // ------------------------------------------------------------------
        // IBM MQ (WebSphere MQ / MQSeries)
        // ------------------------------------------------------------------
        new MessagingSignature(
            MessagingSystem.IBMMQ,
            List.of(
                "com.ibm.mq",
                "com.ibm.msg.client",
                "com.ibm.jms"
            ),
            Set.of(
                "MQQueueConnectionFactory", "MQTopicConnectionFactory", "MQConnectionFactory",
                "MQXAQueueConnectionFactory", "MQQueueManager", "MQQueue", "MQTopic",
                "MQMessage", "MQEnvironment", "MQGetMessageOptions", "MQPutMessageOptions",
                "MQException", "MQConstants", "MQDestination", "MQQueueConnection",
                "MQSession", "JmsFactoryFactory", "JmsConnectionFactory", "WMQConstants",
                "MQQueueBrowser"
            ),
            Set.of(),
            Set.of(
                "MQQueueConnectionFactory", "MQTopicConnectionFactory", "MQConnectionFactory",
                "MQXAQueueConnectionFactory", "MQQueueManager", "MQEnvironment",
                "JmsFactoryFactory", "JmsConnectionFactory"
            ),
            Map.of(),
            List.of(
                Pattern.compile(":1414\\b"),
                Pattern.compile("(?i)\\bSYSTEM\\.(DEF|DEFAULT|ADMIN)\\."),
                Pattern.compile("(?i)\\bwebsphere\\s*mq\\b"),
                Pattern.compile("(?i)\\bibm\\s*mq\\b")
            ),
            List.of(
                "ibm.mq", "mq.queuemanager", "mq.queue-manager", "mq.channel",
                "com.ibm.mq", "mq.conn-name", "mq.connname"
            ),
            List.of(
                "com.ibm.mq", "com.ibm.msg.client", "mq-jms-spring",
                "com.ibm.mqjms", "wmq.jmsra"
            ),
            Set.of("accessQueue", "put", "get", "createQueueManager")
        ),

        // ------------------------------------------------------------------
        // Vendor-neutral JMS - the spec itself, plus Spring's JMS support
        // ------------------------------------------------------------------
        new MessagingSignature(
            MessagingSystem.JMS_GENERIC,
            List.of(
                "javax.jms",
                "jakarta.jms",
                "org.springframework.jms"
            ),
            Set.of(
                "JmsTemplate", "JmsMessagingTemplate",
                "DefaultMessageListenerContainer", "SimpleMessageListenerContainer",
                "DefaultJmsListenerContainerFactory", "JmsListenerContainerFactory",
                "SingleConnectionFactory", "UserCredentialsConnectionFactoryAdapter",
                "JmsTransactionManager", "MessageConverter", "MappingJackson2MessageConverter",
                "JmsException", "JMSException", "DestinationResolver",
                "DynamicDestinationResolver", "JndiDestinationResolver"
            ),
            // Nouns the JMS spec shares with the rest of the Java world. Import required.
            Set.of(
                "ConnectionFactory", "QueueConnectionFactory", "TopicConnectionFactory",
                "XAConnectionFactory", "XAQueueConnectionFactory", "XATopicConnectionFactory",
                "Connection", "QueueConnection", "TopicConnection",
                "Session", "QueueSession", "TopicSession", "XASession",
                "MessageProducer", "MessageConsumer", "QueueSender", "QueueReceiver",
                "TopicPublisher", "TopicSubscriber", "QueueBrowser",
                "Destination", "Queue", "Topic", "TemporaryQueue", "TemporaryTopic",
                "Message", "TextMessage", "ObjectMessage", "BytesMessage",
                "MapMessage", "StreamMessage", "MessageListener",
                "CachingConnectionFactory", "JMSContext", "JMSProducer", "JMSConsumer",
                "DeliveryMode", "CompletionListener", "ExceptionListener"
            ),
            Set.of(
                "JmsTemplate", "JmsMessagingTemplate", "DefaultJmsListenerContainerFactory",
                "JmsListenerContainerFactory", "DefaultMessageListenerContainer",
                "SimpleMessageListenerContainer", "SingleConnectionFactory",
                "CachingConnectionFactory", "UserCredentialsConnectionFactoryAdapter",
                "JmsTransactionManager", "ConnectionFactory", "QueueConnectionFactory",
                "TopicConnectionFactory", "XAConnectionFactory"
            ),
            Map.of(
                "JmsListener", UsageRole.USES,
                "MessageDriven", UsageRole.USES,
                "EnableJms", UsageRole.DEFINES,
                "JMSDestinationDefinition", UsageRole.DEFINES,
                "JMSConnectionFactoryDefinition", UsageRole.DEFINES
            ),
            List.of(
                Pattern.compile("^(java:)?(comp/env/)?(jms|queue|topic)/"),
                Pattern.compile("(?i)\\bConnectionFactory\\b")
            ),
            List.of("spring.jms", "jms.", "jndi.name", "java.naming"),
            List.of(
                "javax.jms", "jakarta.jms", "jms-api", "spring-jms",
                "javaee-api", "jakarta.jakartaee"
            ),
            Set.of(
                "createConnection", "createSession", "createProducer", "createConsumer",
                "createQueue", "createTopic", "createTextMessage", "createObjectMessage",
                "createBytesMessage", "createMapMessage", "createDurableSubscriber",
                "createBrowser", "onMessage", "receive", "receiveNoWait", "acknowledge"
            )
        )
    );

    /** All signatures, in the order they are evaluated. */
    public static List<MessagingSignature> all() {
        return SIGNATURES;
    }

    /** The signature for a given system, or null when none is registered. */
    public static MessagingSignature forSystem(MessagingSystem system) {
        return SIGNATURES.stream()
            .filter(sig -> sig.system() == system)
            .findFirst()
            .orElse(null);
    }

    /**
     * Attribute an import to a system.
     *
     * <p>Longest-prefix wins: {@code org.springframework.kafka.core.KafkaTemplate} must land
     * on Kafka, not on some shorter {@code org.springframework} prefix, and
     * {@code org.apache.qpid.jms} must land on ActiveMQ rather than generic JMS.
     */
    public static Optional<MessagingSystem> systemForImport(String importName) {
        MessagingSystem best = null;
        int bestLength = -1;
        for (MessagingSignature signature : SIGNATURES) {
            for (String prefix : signature.importPrefixes()) {
                if (importName.startsWith(prefix) && prefix.length() > bestLength) {
                    best = signature.system();
                    bestLength = prefix.length();
                }
            }
        }
        return Optional.ofNullable(best);
    }

    /** True for JNDI packages, which corroborate messaging but never prove it alone. */
    public static boolean isJndiImport(String importName) {
        return JNDI_PREFIXES.stream().anyMatch(importName::startsWith);
    }

    /**
     * Attribute a bare type name that needs no import to be convincing.
     * Returns empty for generic nouns - those go through {@link #importOnlyClaimants}.
     */
    public static Optional<MessagingSystem> systemForType(String simpleName) {
        for (MessagingSignature signature : SIGNATURES) {
            if (signature.matchesType(simpleName)) {
                return Optional.of(signature.system());
            }
        }
        return Optional.empty();
    }

    /**
     * Which systems claim this generic name, given corroborating imports.
     * The caller intersects this with the file's actual imports before believing any of it.
     */
    public static List<MessagingSystem> importOnlyClaimants(String simpleName) {
        return SIGNATURES.stream()
            .filter(sig -> sig.matchesImportOnlyType(simpleName))
            .map(MessagingSignature::system)
            .toList();
    }

    /** True when this type, for this system, means the file wires the system up. */
    public static boolean isDefiningType(MessagingSystem system, String simpleName) {
        MessagingSignature signature = forSystem(system);
        return signature != null && signature.isDefiningType(simpleName);
    }

    /** Annotation name to (system, role), for the messaging annotations we recognise. */
    public static Map<MessagingSystem, UsageRole> annotationClaimants(String annotationName) {
        Map<MessagingSystem, UsageRole> claims = new LinkedHashMap<>();
        for (MessagingSignature signature : SIGNATURES) {
            UsageRole role = signature.annotationRole(annotationName);
            if (role != null) {
                claims.put(signature.system(), role);
            }
        }
        return claims;
    }

    /** True when the method name belongs to some messaging API's vocabulary. */
    public static boolean isMessagingApiMethod(MessagingSystem system, String methodName) {
        MessagingSignature signature = forSystem(system);
        return signature != null && signature.apiMethods().contains(methodName);
    }
}
