package com.boeing.msgdiscovery.model;

/**
 * A queue, topic or Kafka topic named somewhere in the source.
 *
 * <p>Destinations are the payload of a messaging audit. Once you know that
 * {@code ORDER.SUBMIT.Q} is produced in one service and consumed in four others, the
 * dependency map draws itself - and it is a map no import graph can give you, because the
 * producer and the consumer share nothing but a string.
 *
 * <p>Detection is necessarily heuristic: destination names arrive as string literals, JNDI
 * names, or {@code @KafkaListener(topics = ...)} attributes. We keep what we can prove and
 * mark the rest UNKNOWN rather than guessing at the kind.
 *
 * @param name       the destination name as written, e.g. {@code ORDER.SUBMIT.Q}
 * @param kind       queue, topic, or unknown when the API call did not say
 * @param system     the system it belongs to, if determinable from the surrounding code
 * @param filePath   file the reference was found in
 * @param className  enclosing type
 * @param lineNumber 1-based line
 * @param snippet    source context for display
 */
public record DestinationRef(
    String name,
    DestinationKind kind,
    MessagingSystem system,
    String filePath,
    String className,
    int lineNumber,
    String snippet
) {

    public enum DestinationKind {
        /** Point-to-point: {@code createQueue}, {@code queue/...} JNDI, {@code @JmsListener(destination=)}. */
        QUEUE,
        /** Publish-subscribe: {@code createTopic}, {@code topic/...}, every Kafka topic. */
        TOPIC,
        /** Named like a destination but the call site did not reveal which. */
        UNKNOWN
    }

    public DestinationRef {
        snippet = snippet == null ? "" : snippet.replaceAll("\\s+", " ").trim();
        if (snippet.length() > 200) {
            snippet = snippet.substring(0, 200) + "...";
        }
    }
}
