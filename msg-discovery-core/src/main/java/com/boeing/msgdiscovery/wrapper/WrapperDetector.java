package com.boeing.msgdiscovery.wrapper;

import com.boeing.msgdiscovery.model.MessagingSystem;
import com.boeing.msgdiscovery.model.WrapperType;
import com.boeing.msgdiscovery.parser.FileAnalysis;
import com.boeing.msgdiscovery.parser.MessagingJavaParser;
import com.boeing.msgdiscovery.parser.TypeCandidate;
import com.boeing.msgdiscovery.signature.SignatureRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Finds the in-house classes that stand between application code and the real broker.
 *
 * <p>This is the part of the tool that pays for itself. Grep for "activemq" across a
 * fifteen-year-old estate and you will find twelve files. The other four hundred that
 * depend on ActiveMQ go through {@code MessageBus}, {@code QueueHelper} or
 * {@code JmsGatewaySupport}, and no amount of text search will connect them. Identify the
 * wrapper and the connection is restored: every caller of the wrapper is a caller of
 * ActiveMQ, whether it knows it or not.
 *
 * <h2>What counts as a wrapper</h2>
 * A type declared <em>in the scanned project</em> that shows evidence of a real messaging
 * system inside it and exposes a messaging-shaped API to everyone else. Each of those
 * clauses matters:
 * <ul>
 *   <li><b>declared in the project</b> - if we parsed its source, it is not a vendor class;</li>
 *   <li><b>messaging inside</b> - it holds vendor types as fields, constructs them, or its
 *       body references the API;</li>
 *   <li><b>messaging-shaped API</b> - public methods named with the verbs callers use:
 *       send, publish, receive, subscribe, dispatch.</li>
 * </ul>
 * Naming conventions contribute, but only as a tiebreak. A class called
 * {@code MessageFormatter} is not a wrapper, and a class called {@code Dispatcher} that
 * holds a {@code Session} field is one regardless of what it is called.
 */
public class WrapperDetector {

    private static final Logger log = LoggerFactory.getLogger(WrapperDetector.class);

    /** Score at which a type is reported as a wrapper. Tuned to favour precision. */
    private static final int WRAPPER_THRESHOLD = 45;

    /**
     * Names that read like a messaging abstraction. Contributes points, never decides
     * alone - the noun and the suffix must both fit, so {@code MessageBus} and
     * {@code QueueManager} score while {@code MessageFormat} and {@code TopicModel} do not.
     */
    private static final Pattern WRAPPER_NAME = Pattern.compile(
        "(?i).*(jms|mq|amqp|kafka|queue|topic|message|messaging|event|notification|broker|" +
        "publish|subscri|producer|consumer|channel)" +
        ".*(bus|gateway|adapter|wrapper|facade|helper|util|utils|manager|service|sender|" +
        "receiver|publisher|subscriber|producer|consumer|client|factory|template|broker|" +
        "dispatcher|handler|listener|support|provider|connector|proxy|delegate|bridge)$");

    /** Packages that mean the "project" contains vendored third-party source. Never wrappers. */
    private static final List<String> VENDORED_PACKAGE_PREFIXES = List.of(
        "org.apache.activemq", "org.apache.kafka", "org.springframework",
        "com.rabbitmq", "com.ibm.mq", "com.ibm.msg", "org.jboss", "org.jnp",
        "org.hornetq", "javax.jms", "jakarta.jms"
    );

    /**
     * Scan every type declared in the project and return those that wrap a messaging system.
     *
     * @param analyses first-pass results for all Java files
     */
    public List<WrapperType> detect(List<FileAnalysis> analyses) {
        List<WrapperType> wrappers = new ArrayList<>();

        for (FileAnalysis analysis : analyses) {
            if (!analysis.parsed()) {
                continue;
            }
            for (TypeCandidate type : analysis.types()) {
                WrapperType wrapper = score(type, analysis);
                if (wrapper != null) {
                    wrappers.add(wrapper);
                }
            }
        }

        log.info("Wrapper detection: {} in-house messaging abstractions found across {} files",
            wrappers.size(), analyses.size());
        return wrappers;
    }

    /** Returns a wrapper when the type clears the threshold, else null. */
    private WrapperType score(TypeCandidate type, FileAnalysis analysis) {
        if (isVendoredSource(type.fqn())) {
            return null;
        }

        Set<String> apiMethods = messagingMethods(type);
        Set<String> vendorFields = vendorFieldTypes(type, analysis);
        Set<MessagingSystem> systems = new LinkedHashSet<>(type.systemsInside());

        // An interface rarely names a vendor type; it inherits its meaning from the
        // implementations. Let the file's imports stand in for the interface's own body.
        if (systems.isEmpty() && type.kind() == TypeCandidate.Kind.INTERFACE && !apiMethods.isEmpty()) {
            systems.addAll(analysis.importedSystems());
        }
        if (systems.isEmpty()) {
            return null;
        }
        // A type whose only messaging is the JMS spec is still a wrapper - that is the
        // most common shape of all - but it must have a real API, not just an import.
        if (apiMethods.isEmpty() && vendorFields.isEmpty() && !type.constructsVendorTypes()) {
            return null;
        }

        int score = 0;
        if (!vendorFields.isEmpty())        score += 30;
        if (!apiMethods.isEmpty())          score += 25;
        if (type.constructsVendorTypes())   score += 20;
        if (matchesWrapperName(type.simpleName())) score += 15;
        if (type.isPublic())                score += 10;
        if (type.kind() == TypeCandidate.Kind.INTERFACE && !apiMethods.isEmpty()) score += 10;
        if (type.kind() == TypeCandidate.Kind.ABSTRACT_CLASS) score += 10;

        if (score < WRAPPER_THRESHOLD) {
            return null;
        }

        return new WrapperType(
            type.fqn(),
            type.simpleName(),
            type.filePath(),
            Set.copyOf(systems),
            classify(type, apiMethods),
            apiMethods,
            Math.min(100, score)
        );
    }

    /**
     * Which shape of wrapper is this? The distinction drives migration effort:
     * a FACADE is one file to rewrite, a BASE_CLASS drags its whole subtree along,
     * and a UTILITY of static methods is the worst of both.
     */
    private WrapperType.WrapperKind classify(TypeCandidate type, Set<String> apiMethods) {
        if (type.kind() == TypeCandidate.Kind.INTERFACE) {
            return WrapperType.WrapperKind.INTERFACE;
        }
        if (type.hasStaticApi()) {
            return WrapperType.WrapperKind.UTILITY;
        }
        if (type.kind() == TypeCandidate.Kind.ABSTRACT_CLASS) {
            return WrapperType.WrapperKind.BASE_CLASS;
        }
        boolean handsOutConnections = type.simpleName().toLowerCase().endsWith("factory")
            || apiMethods.stream().anyMatch(m -> m.toLowerCase().startsWith("create")
                                              || m.toLowerCase().startsWith("get"))
            && type.constructsVendorTypes();
        return handsOutConnections ? WrapperType.WrapperKind.FACTORY : WrapperType.WrapperKind.FACADE;
    }

    /** Public methods whose names read as "move a message", which is the wrapper's API. */
    private Set<String> messagingMethods(TypeCandidate type) {
        Set<String> methods = new LinkedHashSet<>();
        for (String method : type.methodNames()) {
            if (MessagingJavaParser.looksLikeMessagingMethod(method)) {
                methods.add(method);
            }
        }
        return methods;
    }

    /**
     * Fields whose type belongs to a messaging system. Generic names like
     * {@code Connection} only count when the declaring file imports the system that
     * claims them - the same rule the AST detector uses.
     */
    private Set<String> vendorFieldTypes(TypeCandidate type, FileAnalysis analysis) {
        Set<String> vendorTypes = new LinkedHashSet<>();
        for (String fieldType : type.fieldTypes()) {
            if (SignatureRegistry.systemForType(fieldType).isPresent()) {
                vendorTypes.add(fieldType);
                continue;
            }
            boolean claimedAndImported = SignatureRegistry.importOnlyClaimants(fieldType).stream()
                .anyMatch(analysis.importedSystems()::contains);
            if (claimedAndImported) {
                vendorTypes.add(fieldType);
            }
        }
        return vendorTypes;
    }

    private boolean matchesWrapperName(String simpleName) {
        return WRAPPER_NAME.matcher(simpleName).matches();
    }

    /** Guards against repos that check third-party source into their own tree. */
    private boolean isVendoredSource(String fqn) {
        if (fqn == null) {
            return true;
        }
        return VENDORED_PACKAGE_PREFIXES.stream().anyMatch(fqn::startsWith);
    }
}
