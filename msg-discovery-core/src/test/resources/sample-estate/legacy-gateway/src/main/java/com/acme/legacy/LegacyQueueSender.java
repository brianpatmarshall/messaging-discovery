package com.acme.legacy;

import java.util.Hashtable;
import javax.jms.QueueConnection;
import javax.jms.QueueConnectionFactory;
import javax.jms.QueueSender;
import javax.jms.QueueSession;
import javax.naming.Context;
import javax.naming.InitialContext;

/**
 * The classic 2004 shape: JNDI lookup against a JBoss naming provider, generic JMS
 * everywhere else. The only thing tying this to JBossMQ is the jnp:// URL.
 */
public class LegacyQueueSender {

    private static final String PROVIDER_URL = "jnp://legacy-jboss-01:1099";
    private static final String FACTORY = "org.jnp.interfaces.NamingContextFactory";

    public void send(String payload) throws Exception {
        Hashtable<String, String> env = new Hashtable<>();
        env.put(Context.INITIAL_CONTEXT_FACTORY, FACTORY);
        env.put(Context.PROVIDER_URL, PROVIDER_URL);

        InitialContext context = new InitialContext(env);
        QueueConnectionFactory factory = (QueueConnectionFactory) context.lookup("ConnectionFactory");
        QueueConnection connection = factory.createQueueConnection();
        QueueSession session = connection.createQueueSession(false, QueueSession.AUTO_ACKNOWLEDGE);
        QueueSender sender = session.createSender(session.createQueue("queue/LEGACY.ORDERS"));
        sender.send(session.createTextMessage(payload));
    }
}
