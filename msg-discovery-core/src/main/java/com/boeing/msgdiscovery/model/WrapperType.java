package com.boeing.msgdiscovery.model;

import java.util.Set;

/**
 * An in-house type that hides a real messaging system behind a local API.
 *
 * <p>This is the node most estates care about. Application code rarely imports
 * {@code org.apache.activemq} - it imports {@code com.acme.platform.MessageBus}, and the
 * ActiveMQ underneath is invisible in a grep. A wrapper node plus its
 * {@code WRAPS} edges is what restores that link, and it is why
 * "which files use ActiveMQ?" can return hundreds of files that never say "activemq".
 *
 * @param fqn          fully qualified name; the graph key, since simple names collide
 * @param simpleName   type name as written at call sites
 * @param filePath     the file that declares it
 * @param systems      the messaging systems this wrapper was observed to sit on top of
 * @param kind         how it wraps - see {@link WrapperKind}
 * @param apiMethods   the public method names that carry messages, for display
 * @param confidence   0-100; how sure we are this is really a messaging abstraction
 */
public record WrapperType(
    String fqn,
    String simpleName,
    String filePath,
    Set<MessagingSystem> systems,
    WrapperKind kind,
    Set<String> apiMethods,
    int confidence
) {

    /**
     * The shapes an in-house messaging abstraction tends to take. Worth distinguishing
     * because they behave differently under migration: a FACADE can usually be re-pointed
     * at a new broker in one file, while a BASE_CLASS drags every subclass along with it.
     */
    public enum WrapperKind {
        /** Holds vendor objects as fields and exposes send/receive style methods. */
        FACADE,
        /** Hands out connections, sessions, producers - the estate's connection factory. */
        FACTORY,
        /** Abstract or concrete parent that subclasses inherit messaging behaviour from. */
        BASE_CLASS,
        /** An interface the estate codes against, with vendor-specific implementations. */
        INTERFACE,
        /** Static helper methods over a vendor API. Common, and the hardest to migrate. */
        UTILITY
    }
}
