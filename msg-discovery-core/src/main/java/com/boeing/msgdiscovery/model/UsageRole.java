package com.boeing.msgdiscovery.model;

/**
 * The two edges the whole tool exists to draw: does this file <em>define</em> the
 * messaging system, or does it merely <em>use</em> it?
 *
 * <p>The distinction is what makes the graph actionable. On a migration you rewrite the
 * DEFINES files (a handful of factories and config classes) and you leave the USES files
 * alone - unless the USES files reach past the wrapper and touch the vendor API directly,
 * which is exactly the query everyone wants to run on day one.
 *
 * <p>A file can hold both roles. An in-house {@code JmsGateway} defines ActiveMQ (it
 * builds the connection factory) and uses generic JMS (it calls {@code session.createProducer}).
 * We record both rather than picking a winner.
 */
public enum UsageRole {

    /**
     * This file stands up, configures, or abstracts the messaging system:
     * constructs a connection factory, declares a messaging {@code @Bean}, extends a
     * vendor base class, holds the broker URL, or is itself the in-house wrapper.
     */
    DEFINES,

    /**
     * This file consumes messaging: sends, receives, listens, injects a template, or
     * calls into a home-grown wrapper that does any of the above on its behalf.
     */
    USES
}
