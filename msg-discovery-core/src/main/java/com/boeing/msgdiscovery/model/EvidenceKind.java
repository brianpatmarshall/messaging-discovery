package com.boeing.msgdiscovery.model;

/**
 * What kind of proof did the detector actually find?
 *
 * <p>Every finding carries its kind all the way into Neo4J, because "this file uses
 * ActiveMQ" is not a useful answer on its own - the reviewer needs to know whether that
 * came from an import, a broker URL in a string literal, or a Maven dependency three
 * modules away. The weights are what turn a pile of findings into a confidence score.
 *
 * <p>Weights are deliberately coarse. Precision here is false comfort: the aim is to sort
 * "definitely calls ActiveMQ" above "mentions the word activemq in a comment-adjacent
 * string", not to produce a calibrated probability.
 */
public enum EvidenceKind {

    /** {@code import org.apache.activemq.ActiveMQConnectionFactory;} - the strongest single signal. */
    IMPORT(40, "Import"),

    /** A vendor type named in a declaration, parameter, generic argument or cast. */
    TYPE_REFERENCE(30, "Type reference"),

    /** {@code new ActiveMQConnectionFactory(...)} - construction means this file wires it up. */
    OBJECT_CREATION(45, "Object creation"),

    /** {@code @KafkaListener}, {@code @JmsListener}, {@code @EnableJms}, {@code @MessageDriven}. */
    ANNOTATION(40, "Annotation"),

    /** A call whose name and receiver are characteristic of the API ({@code send}, {@code createConsumer}). */
    METHOD_CALL(20, "Method call"),

    /** {@code extends}/{@code implements} against a vendor or spec type. */
    INHERITANCE(35, "Inheritance"),

    /** A broker URL or destination string in source: {@code tcp://}, {@code jnp://}, {@code amqp://}. */
    STRING_LITERAL(25, "String literal"),

    /** A recognised key in a .properties/.yml/.xml file, e.g. {@code spring.kafka.bootstrap-servers}. */
    CONFIG_KEY(25, "Config key"),

    /** A groupId/artifactId in pom.xml or build.gradle. Project-wide, so weak per file. */
    BUILD_DEPENDENCY(15, "Build dependency"),

    /** Reached only through an in-house wrapper - the calling file never names the vendor. */
    VIA_WRAPPER(30, "Via wrapper");

    private final int weight;
    private final String displayName;

    EvidenceKind(int weight, String displayName) {
        this.weight = weight;
        this.displayName = displayName;
    }

    public int weight()         { return weight; }
    public String displayName() { return displayName; }
}
