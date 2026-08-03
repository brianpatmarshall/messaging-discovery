package com.boeing.msgdiscovery.parser;

import com.boeing.msgdiscovery.model.DestinationRef;
import com.boeing.msgdiscovery.model.EvidenceKind;
import com.boeing.msgdiscovery.model.MessagingEvidence;
import com.boeing.msgdiscovery.model.MessagingSystem;
import com.boeing.msgdiscovery.model.UsageRole;
import com.boeing.msgdiscovery.signature.MessagingSignature;
import com.boeing.msgdiscovery.signature.SignatureRegistry;
import com.github.javaparser.JavaParser;
import com.github.javaparser.ParseResult;
import com.github.javaparser.ParserConfiguration;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.ImportDeclaration;
import com.github.javaparser.ast.Modifier;
import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.NodeList;
import com.github.javaparser.ast.body.ClassOrInterfaceDeclaration;
import com.github.javaparser.ast.body.EnumDeclaration;
import com.github.javaparser.ast.body.FieldDeclaration;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.body.Parameter;
import com.github.javaparser.ast.body.VariableDeclarator;
import com.github.javaparser.ast.expr.AnnotationExpr;
import com.github.javaparser.ast.expr.ArrayInitializerExpr;
import com.github.javaparser.ast.expr.Expression;
import com.github.javaparser.ast.expr.MarkerAnnotationExpr;
import com.github.javaparser.ast.expr.MemberValuePair;
import com.github.javaparser.ast.expr.MethodCallExpr;
import com.github.javaparser.ast.expr.NameExpr;
import com.github.javaparser.ast.expr.NormalAnnotationExpr;
import com.github.javaparser.ast.expr.ObjectCreationExpr;
import com.github.javaparser.ast.expr.SingleMemberAnnotationExpr;
import com.github.javaparser.ast.expr.StringLiteralExpr;
import com.github.javaparser.ast.type.ClassOrInterfaceType;
import com.github.javaparser.ast.type.Type;
import com.github.javaparser.ast.visitor.VoidVisitorAdapter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads one Java file and reports which messaging systems it defines, which it uses,
 * and on what grounds.
 *
 * <h2>How attribution works</h2>
 * The parser resolves a simple type name in three steps, in descending order of certainty:
 * <ol>
 *   <li>an explicit import binds the name outright - {@code import javax.jms.Queue} makes
 *       every later {@code Queue} unambiguous;</li>
 *   <li>the name is distinctive enough to stand alone - nothing but ActiveMQ ships an
 *       {@code ActiveMQConnectionFactory};</li>
 *   <li>the name is generic ({@code Connection}, {@code Session}, {@code Message}) and is
 *       claimed by several systems, so it is attributed only when exactly one of those
 *       systems is imported in this file. Two claimants and no tiebreak means we say
 *       nothing.</li>
 * </ol>
 * Step three is the one that matters. Guessing here is how a discovery tool ends up
 * reporting that the invoice printer uses IBM MQ because it has a class called
 * {@code Message}, and one such report is enough for a team to stop trusting the output.
 *
 * <h2>Corroboration</h2>
 * Weak findings - a bare {@code send()} call, the word "kafka" inside a log message - are
 * held back and only reported for a system the file is already independently implicated
 * in. That keeps log strings and comments out of the graph while still letting them add
 * useful line-level detail once a real signal exists.
 */
public class MessagingJavaParser {

    private static final Logger log = LoggerFactory.getLogger(MessagingJavaParser.class);

    /** Positions kept per referenced name. Enough to link to; not enough to bloat memory. */
    private static final int MAX_REFS_PER_NAME = 3;

    /** JNDI-style destination names: {@code java:comp/env/jms/OrderQueue}, {@code queue/ORDERS}. */
    private static final Pattern JNDI_DESTINATION = Pattern.compile(
        "^(?:java:)?(?:/?comp/env/)?(jms|queue|topic)/(.+)$", Pattern.CASE_INSENSITIVE);

    /** A hostname:port or scheme://host - the shape of a broker endpoint. */
    private static final Pattern BROKER_ENDPOINT = Pattern.compile("(://)|(:\\d{4,5}\\b)");

    /** Shop-floor destination naming conventions: {@code ORDER.SUBMIT.Q}, {@code TOPIC.PRICES}. */
    private static final Pattern DESTINATION_CONVENTION = Pattern.compile(
        "^(?:(QUEUE|TOPIC)\\.[A-Z0-9._-]{2,}|[A-Z0-9._-]{2,}\\.(Q|QUEUE|T|TOPIC))$");

    /** Method names that carry a destination as their first string argument. */
    private static final Set<String> SEND_METHODS = Set.of(
        "send", "convertAndSend", "sendAndReceive", "convertSendAndReceive",
        "publish", "sendDefault", "basicPublish"
    );

    /** Verbs that make a method look like part of a messaging API rather than a getter. */
    private static final Pattern MESSAGING_VERB = Pattern.compile(
        "(?i)^(send|post|publish|emit|dispatch|enqueue|produce|write|push|" +
        "receive|consume|subscribe|unsubscribe|listen|poll|read|fetch|dequeue|" +
        "onMessage|handleMessage|processMessage|acknowledge|commit|browse)\\w*$");

    /*
     * Parse at the newest language level JavaParser supports rather than its default.
     * The default rejects records, sealed types and switch expressions outright, which on
     * a modern codebase means silently skipping the files most likely to be new messaging
     * code. Older syntax still parses fine under a newer level, so there is no downside.
     */
    private final JavaParser javaParser = new JavaParser(
        new ParserConfiguration().setLanguageLevel(ParserConfiguration.LanguageLevel.BLEEDING_EDGE));

    /**
     * Parse and analyse a single Java file.
     *
     * <p>Never throws for bad input. A file that will not parse - generated sources, a
     * newer language level, an editor swap file - yields a {@code parsed=false} analysis
     * and the scan continues. One unparseable file should not cost you the other 40,000.
     */
    public FileAnalysis analyze(Path filePath) {
        String path = filePath.toString();
        try {
            ParseResult<CompilationUnit> result = javaParser.parse(filePath);
            if (result.isSuccessful() && result.getResult().isPresent()) {
                return analyze(path, result.getResult().get());
            }
            log.debug("Could not parse {}: {}", path, result.getProblems());
        } catch (IOException e) {
            log.warn("Could not read {}: {}", path, e.getMessage());
        } catch (RuntimeException e) {
            log.warn("Parser failed on {}: {}", path, e.toString());
        }
        return emptyAnalysis(path);
    }

    /** Analyse an already-parsed compilation unit. Exposed for tests. */
    public FileAnalysis analyze(String path, CompilationUnit cu) {
        Detector detector = new Detector(path, cu);
        cu.accept(detector, null);
        return detector.toAnalysis();
    }

    private FileAnalysis emptyAnalysis(String path) {
        return new FileAnalysis(path, null, "", null, false,
            Set.of(), List.of(), List.of(), List.of(), Map.of(), Set.of());
    }

    // ------------------------------------------------------------------
    // The visitor
    // ------------------------------------------------------------------

    private final class Detector extends VoidVisitorAdapter<Void> {

        private final String path;
        private final String packageName;
        private final String primaryType;

        /** Simple name -> system, from explicit single-type imports. The strongest binding. */
        private final Map<String, MessagingSystem> importedNames = new HashMap<>();
        /** Systems present via any import, wildcard or not. Used to break generic-name ties. */
        private final Set<MessagingSystem> importedSystems = new LinkedHashSet<>();
        /** Every imported FQN, so the wrapper pass can match an import exactly. */
        private final Set<String> importedFqns = new LinkedHashSet<>();
        /** True when this file does JNDI lookups - corroborates JMS but proves nothing alone. */
        private boolean usesJndi;

        /** Variable/field/parameter name -> the system its declared type belongs to. */
        private final Map<String, MessagingSystem> varSystems = new HashMap<>();

        /** Findings strong enough to put this file in the graph on their own. */
        private final List<MessagingEvidence> strong = new ArrayList<>();
        /** Findings that need the file to be implicated by something else first. */
        private final List<MessagingEvidence> weak = new ArrayList<>();

        private final List<DestinationRef> destinations = new ArrayList<>();
        private final List<TypeCandidate> types = new ArrayList<>();
        private final Map<String, List<FileAnalysis.NameRef>> typeRefs = new LinkedHashMap<>();

        private final Deque<TypeScope> scopes = new ArrayDeque<>();

        Detector(String path, CompilationUnit cu) {
            this.path = path;
            this.packageName = cu.getPackageDeclaration()
                .map(pd -> pd.getNameAsString())
                .orElse("");
            this.primaryType = cu.getPrimaryTypeName()
                .orElseGet(() -> cu.getTypes().isEmpty() ? null : cu.getTypes().get(0).getNameAsString());
            indexImports(cu);
        }

        // -- imports -----------------------------------------------------

        private void indexImports(CompilationUnit cu) {
            for (ImportDeclaration imp : cu.getImports()) {
                String name = imp.getNameAsString();
                importedFqns.add(name);

                if (SignatureRegistry.isJndiImport(name)) {
                    usesJndi = true;
                }

                Optional<MessagingSystem> system = SignatureRegistry.systemForImport(name);
                if (system.isEmpty()) {
                    continue;
                }
                MessagingSystem resolved = system.get();
                importedSystems.add(resolved);

                if (!imp.isAsterisk()) {
                    int lastDot = name.lastIndexOf('.');
                    String simple = lastDot >= 0 ? name.substring(lastDot + 1) : name;
                    // A static import binds a member, not a type; the enclosing type is
                    // still the meaningful name to record.
                    if (imp.isStatic() && lastDot >= 0) {
                        String withoutMember = name.substring(0, lastDot);
                        int prevDot = withoutMember.lastIndexOf('.');
                        simple = prevDot >= 0 ? withoutMember.substring(prevDot + 1) : withoutMember;
                    }
                    importedNames.put(simple, resolved);
                }

                int line = imp.getBegin().map(p -> p.line).orElse(0);
                // An import of a factory/broker type is the file taking responsibility for
                // wiring the system up; an import of a message type is just consumption.
                String simpleName = simpleNameOf(name);
                UsageRole role = SignatureRegistry.isDefiningType(resolved, simpleName)
                    ? UsageRole.DEFINES
                    : UsageRole.USES;
                strong.add(MessagingEvidence.of(path, primaryType, resolved, role,
                    EvidenceKind.IMPORT, name, imp.toString(), line));
            }
        }

        // -- type declarations -------------------------------------------

        @Override
        public void visit(ClassOrInterfaceDeclaration n, Void arg) {
            TypeCandidate.Kind kind = n.isInterface()
                ? TypeCandidate.Kind.INTERFACE
                : (n.isAbstract() ? TypeCandidate.Kind.ABSTRACT_CLASS : TypeCandidate.Kind.CLASS);

            TypeScope scope = pushScope(n.getNameAsString(), kind, n.isPublic(),
                n.getBegin().map(p -> p.line).orElse(0));

            recordSupertypes(n.getExtendedTypes(), scope, true);
            recordSupertypes(n.getImplementedTypes(), scope, false);

            super.visit(n, arg);
            popScope();
        }

        @Override
        public void visit(EnumDeclaration n, Void arg) {
            pushScope(n.getNameAsString(), TypeCandidate.Kind.ENUM, n.isPublic(),
                n.getBegin().map(p -> p.line).orElse(0));
            super.visit(n, arg);
            popScope();
        }

        private void recordSupertypes(NodeList<ClassOrInterfaceType> supers, TypeScope scope, boolean isExtends) {
            for (ClassOrInterfaceType type : supers) {
                String simple = type.getNameAsString();
                scope.supertypes.add(simple);

                MessagingSystem system = resolve(simple, type.toString());
                if (system == null) {
                    continue;
                }
                scope.systems.add(system);
                // Extending a vendor base class means this file becomes part of the
                // messaging plumbing. Implementing MessageListener means it consumes.
                boolean defining = isExtends && SignatureRegistry.isDefiningType(system, simple);
                strong.add(MessagingEvidence.of(path, scope.name, system,
                    defining ? UsageRole.DEFINES : UsageRole.USES,
                    EvidenceKind.INHERITANCE,
                    (isExtends ? "extends " : "implements ") + simple,
                    type.toString(),
                    type.getBegin().map(p -> p.line).orElse(scope.lineNumber)));
            }
        }

        // -- members -----------------------------------------------------

        @Override
        public void visit(FieldDeclaration n, Void arg) {
            TypeScope scope = scopes.peek();
            for (VariableDeclarator var : n.getVariables()) {
                String typeName = baseTypeName(var.getType());
                if (scope != null) {
                    scope.fieldTypes.add(typeName);
                }
                bindVariable(var.getNameAsString(), var.getType());
            }
            super.visit(n, arg);
        }

        @Override
        public void visit(MethodDeclaration n, Void arg) {
            TypeScope scope = scopes.peek();
            if (scope != null && (n.isPublic() || n.isProtected() || scope.kind == TypeCandidate.Kind.INTERFACE)) {
                scope.methodNames.add(n.getNameAsString());
                if (n.isStatic() && MESSAGING_VERB.matcher(n.getNameAsString()).matches()) {
                    scope.staticMessagingMethods = true;
                }
            }
            for (Parameter parameter : n.getParameters()) {
                bindVariable(parameter.getNameAsString(), parameter.getType());
            }
            super.visit(n, arg);
        }

        @Override
        public void visit(VariableDeclarator n, Void arg) {
            bindVariable(n.getNameAsString(), n.getType());
            super.visit(n, arg);
        }

        /** Remember that {@code name} holds an object belonging to a messaging system. */
        private void bindVariable(String name, Type type) {
            MessagingSystem system = resolve(baseTypeName(type), type.toString());
            if (system != null) {
                varSystems.put(name, system);
            }
        }

        // -- type references ---------------------------------------------

        @Override
        public void visit(ClassOrInterfaceType n, Void arg) {
            String simple = n.getNameAsString();
            recordNameRef(simple, n);

            MessagingSystem system = resolve(simple, n.toString());
            if (system != null) {
                boolean defining = SignatureRegistry.isDefiningType(system, simple);
                addScoped(system, defining ? UsageRole.DEFINES : UsageRole.USES,
                    EvidenceKind.TYPE_REFERENCE, simple, n.toString(), lineOf(n), true);
            }
            super.visit(n, arg);
        }

        @Override
        public void visit(NameExpr n, Void arg) {
            recordNameRef(n.getNameAsString(), n);
            super.visit(n, arg);
        }

        @Override
        public void visit(ObjectCreationExpr n, Void arg) {
            String simple = n.getType().getNameAsString();
            MessagingSystem system = resolve(simple, n.getType().toString());
            if (system != null) {
                TypeScope scope = scopes.peek();
                if (scope != null) {
                    scope.constructsVendorTypes = true;
                }
                // Constructing a vendor object is the clearest "this file wires it up"
                // signal there is, short of a broker URL.
                boolean defining = SignatureRegistry.isDefiningType(system, simple);
                addScoped(system, defining ? UsageRole.DEFINES : UsageRole.USES,
                    EvidenceKind.OBJECT_CREATION, "new " + simple, n.toString(), lineOf(n), true);

                collectDestinationFromConstructor(n, simple, system);
            }
            super.visit(n, arg);
        }

        // -- annotations --------------------------------------------------

        @Override
        public void visit(MarkerAnnotationExpr n, Void arg) {
            handleAnnotation(n);
            super.visit(n, arg);
        }

        @Override
        public void visit(NormalAnnotationExpr n, Void arg) {
            handleAnnotation(n);
            super.visit(n, arg);
        }

        @Override
        public void visit(SingleMemberAnnotationExpr n, Void arg) {
            handleAnnotation(n);
            super.visit(n, arg);
        }

        private void handleAnnotation(AnnotationExpr annotation) {
            String name = annotation.getNameAsString();
            Map<MessagingSystem, UsageRole> claims = SignatureRegistry.annotationClaimants(name);
            for (Map.Entry<MessagingSystem, UsageRole> claim : claims.entrySet()) {
                addScoped(claim.getKey(), claim.getValue(), EvidenceKind.ANNOTATION,
                    "@" + name, annotation.toString(), lineOf(annotation), true);
                collectDestinationsFromAnnotation(annotation, claim.getKey());
            }
        }

        /**
         * Pull destination names out of listener annotations.
         * {@code @JmsListener(destination = "ORDER.Q")},
         * {@code @KafkaListener(topics = {"orders", "returns"})},
         * {@code @RabbitListener(queues = "billing")}.
         */
        private void collectDestinationsFromAnnotation(AnnotationExpr annotation, MessagingSystem system) {
            if (!(annotation instanceof NormalAnnotationExpr normal)) {
                return;
            }
            for (MemberValuePair pair : normal.getPairs()) {
                String member = pair.getNameAsString();
                DestinationRef.DestinationKind kind = switch (member) {
                    case "destination", "queues", "queuesToDeclare" -> DestinationRef.DestinationKind.QUEUE;
                    case "topics", "topicPattern", "topicPartitions" -> DestinationRef.DestinationKind.TOPIC;
                    default -> null;
                };
                if (kind == null) {
                    continue;
                }
                // Kafka has no queues; a "destination" there is always a topic.
                if (system == MessagingSystem.KAFKA) {
                    kind = DestinationRef.DestinationKind.TOPIC;
                }
                for (String value : stringValuesOf(pair.getValue())) {
                    addDestination(value, kind, system, lineOf(annotation), annotation.toString());
                }
            }
        }

        // -- calls and literals -------------------------------------------

        @Override
        public void visit(MethodCallExpr n, Void arg) {
            String method = n.getNameAsString();
            MessagingSystem system = systemOfCall(n, method);

            if (system != null) {
                // Weak on purpose: send() and receive() are the two most overloaded verbs
                // in enterprise Java. Only kept once the file is implicated some other way.
                addScoped(system, UsageRole.USES, EvidenceKind.METHOD_CALL,
                    method + "()", n.toString(), lineOf(n), false);
            }

            collectDestinationFromCall(n, method, system);
            super.visit(n, arg);
        }

        /** Which system, if any, does this call belong to? */
        private MessagingSystem systemOfCall(MethodCallExpr call, String method) {
            // Best case: the receiver is a variable whose type we already resolved.
            Optional<Expression> scope = call.getScope();
            if (scope.isPresent() && scope.get() instanceof NameExpr nameExpr) {
                MessagingSystem bound = varSystems.get(nameExpr.getNameAsString());
                if (bound != null) {
                    return bound;
                }
                MessagingSystem byType = resolve(nameExpr.getNameAsString(), nameExpr.getNameAsString());
                if (byType != null) {
                    return byType;
                }
            }
            // Otherwise: the verb belongs to an API this file imports.
            for (MessagingSignature signature : SignatureRegistry.all()) {
                if (signature.apiMethods().contains(method) && importedSystems.contains(signature.system())) {
                    return signature.system();
                }
            }
            return null;
        }

        private void collectDestinationFromCall(MethodCallExpr call, String method, MessagingSystem system) {
            NodeList<Expression> args = call.getArguments();
            if (args.isEmpty()) {
                return;
            }
            DestinationRef.DestinationKind kind = switch (method) {
                case "createQueue", "createQueueSession", "accessQueue", "queueDeclare" ->
                    DestinationRef.DestinationKind.QUEUE;
                case "createTopic", "createDurableSubscriber", "createDurableConsumer", "subscribe" ->
                    DestinationRef.DestinationKind.TOPIC;
                default -> SEND_METHODS.contains(method) ? DestinationRef.DestinationKind.UNKNOWN : null;
            };
            if (kind == null) {
                return;
            }
            // Kafka's send()/subscribe() always name a topic.
            if (system == MessagingSystem.KAFKA) {
                kind = DestinationRef.DestinationKind.TOPIC;
            }
            for (String value : stringValuesOf(args.get(0))) {
                addDestination(value, kind, system, lineOf(call), call.toString());
            }
        }

        /** {@code new ActiveMQQueue("ORDER.Q")} names its destination in the constructor. */
        private void collectDestinationFromConstructor(ObjectCreationExpr creation,
                                                       String typeName, MessagingSystem system) {
            if (creation.getArguments().isEmpty()) {
                return;
            }
            DestinationRef.DestinationKind kind;
            String upper = typeName.toUpperCase();
            if (upper.endsWith("QUEUE")) {
                kind = DestinationRef.DestinationKind.QUEUE;
            } else if (upper.endsWith("TOPIC")) {
                kind = DestinationRef.DestinationKind.TOPIC;
            } else {
                return;
            }
            for (String value : stringValuesOf(creation.getArguments().get(0))) {
                addDestination(value, kind, system, lineOf(creation), creation.toString());
            }
        }

        @Override
        public void visit(StringLiteralExpr n, Void arg) {
            String value = n.getValue();
            if (value.isBlank()) {
                super.visit(n, arg);
                return;
            }
            int line = lineOf(n);

            for (MessagingSignature signature : SignatureRegistry.all()) {
                String matched = signature.matchLiteral(value);
                if (matched == null) {
                    continue;
                }
                boolean isEndpoint = BROKER_ENDPOINT.matcher(value).find();
                // A broker endpoint in source is a configuration decision made in code -
                // exactly what a migration needs listed. A passing mention of the word
                // "kafka" in a log line is not, so it waits for corroboration.
                addScoped(signature.system(),
                    isEndpoint ? UsageRole.DEFINES : UsageRole.USES,
                    EvidenceKind.STRING_LITERAL, value, n.toString(), line, isEndpoint);
            }

            collectDestinationFromLiteral(value, line, n.toString());
            super.visit(n, arg);
        }

        /** JNDI names and shop-floor naming conventions both give destinations away. */
        private void collectDestinationFromLiteral(String value, int line, String snippet) {
            Matcher jndi = JNDI_DESTINATION.matcher(value);
            if (jndi.matches()) {
                String prefix = jndi.group(1).toLowerCase();
                DestinationRef.DestinationKind kind = switch (prefix) {
                    case "queue" -> DestinationRef.DestinationKind.QUEUE;
                    case "topic" -> DestinationRef.DestinationKind.TOPIC;
                    default -> DestinationRef.DestinationKind.UNKNOWN;
                };
                addDestination(jndi.group(2), kind, null, line, snippet);
                return;
            }
            Matcher convention = DESTINATION_CONVENTION.matcher(value);
            if (convention.matches()) {
                boolean topic = value.startsWith("TOPIC.") || value.endsWith(".T") || value.endsWith(".TOPIC");
                addDestination(value,
                    topic ? DestinationRef.DestinationKind.TOPIC : DestinationRef.DestinationKind.QUEUE,
                    null, line, snippet);
            }
        }

        // -- bookkeeping ---------------------------------------------------

        private TypeScope pushScope(String name, TypeCandidate.Kind kind, boolean isPublic, int line) {
            String prefix = scopes.isEmpty() ? "" : scopes.peek().simpleChain + ".";
            TypeScope scope = new TypeScope(name, prefix + name, kind, isPublic, line);
            scopes.push(scope);
            return scope;
        }

        private void popScope() {
            TypeScope scope = scopes.pop();
            String fqn = packageName.isEmpty() ? scope.simpleChain : packageName + "." + scope.simpleChain;
            types.add(new TypeCandidate(
                scope.name, fqn, path, scope.kind, scope.isPublic,
                Set.copyOf(scope.fieldTypes), Set.copyOf(scope.methodNames),
                Set.copyOf(scope.supertypes), Set.copyOf(scope.systems),
                scope.constructsVendorTypes, scope.staticMessagingMethods, scope.lineNumber));
        }

        /** Add evidence, attributing it to the innermost enclosing type. */
        private void addScoped(MessagingSystem system, UsageRole role, EvidenceKind kind,
                               String detail, String snippet, int line, boolean qualifying) {
            TypeScope scope = scopes.peek();
            String className = scope != null ? scope.name : primaryType;
            if (scope != null) {
                scope.systems.add(system);
            }
            MessagingEvidence evidence = MessagingEvidence.of(
                path, className, system, role, kind, detail, snippet, line);
            (qualifying ? strong : weak).add(evidence);
        }

        private void addDestination(String name, DestinationRef.DestinationKind kind,
                                    MessagingSystem system, int line, String snippet) {
            if (name == null) {
                return;
            }
            String cleaned = name.trim();
            // Placeholders and format strings are not destination names.
            if (cleaned.isEmpty() || cleaned.length() > 200
                || cleaned.contains("%") || cleaned.contains("{")) {
                return;
            }
            TypeScope scope = scopes.peek();
            destinations.add(new DestinationRef(cleaned, kind, system, path,
                scope != null ? scope.name : primaryType, line, snippet));
        }

        private void recordNameRef(String name, Node node) {
            if (name.isEmpty() || !Character.isUpperCase(name.charAt(0))) {
                return;
            }
            List<FileAnalysis.NameRef> refs = typeRefs.computeIfAbsent(name, k -> new ArrayList<>());
            if (refs.size() >= MAX_REFS_PER_NAME) {
                return;
            }
            TypeScope scope = scopes.peek();
            refs.add(new FileAnalysis.NameRef(lineOf(node), snippetOf(node),
                scope != null ? scope.name : primaryType));
        }

        /**
         * Three-step name resolution. See the class comment - this is where a discovery
         * tool earns or loses its credibility.
         */
        private MessagingSystem resolve(String simpleName, String fullText) {
            if (simpleName == null || simpleName.isEmpty()) {
                return null;
            }
            // 1. An import in this very file binds the name.
            MessagingSystem imported = importedNames.get(simpleName);
            if (imported != null) {
                return imported;
            }
            // 1b. Written fully qualified, so the text itself carries the package.
            if (fullText != null && fullText.contains(".")) {
                Optional<MessagingSystem> byPackage = SignatureRegistry.systemForImport(fullText);
                if (byPackage.isPresent()) {
                    return byPackage.get();
                }
            }
            // 2. Distinctive enough to need no help.
            Optional<MessagingSystem> distinctive = SignatureRegistry.systemForType(simpleName);
            if (distinctive.isPresent()) {
                return distinctive.get();
            }
            // 3. Generic noun: believe it only if exactly one claimant is imported here.
            List<MessagingSystem> claimants = SignatureRegistry.importOnlyClaimants(simpleName);
            if (claimants.isEmpty()) {
                return null;
            }
            MessagingSystem only = null;
            for (MessagingSystem claimant : claimants) {
                if (importedSystems.contains(claimant)) {
                    if (only != null) {
                        return null;   // two imported claimants: refuse to guess
                    }
                    only = claimant;
                }
            }
            return only;
        }

        /**
         * Assemble the analysis, applying the corroboration rule: weak findings survive
         * only for systems the file is independently implicated in.
         */
        FileAnalysis toAnalysis() {
            Set<MessagingSystem> corroborated = new LinkedHashSet<>();
            for (MessagingEvidence e : strong) {
                corroborated.add(e.system());
            }

            List<MessagingEvidence> merged = new ArrayList<>(strong);
            for (MessagingEvidence e : weak) {
                if (corroborated.contains(e.system())) {
                    merged.add(e);
                }
            }

            // JNDI plus generic JMS is the classic legacy shape; note it so the
            // "which broker is this really?" question is at least visible in the graph.
            if (usesJndi && corroborated.contains(MessagingSystem.JMS_GENERIC)) {
                merged.add(MessagingEvidence.of(path, primaryType, MessagingSystem.JMS_GENERIC,
                    UsageRole.USES, EvidenceKind.TYPE_REFERENCE, "JNDI lookup",
                    "javax.naming used to obtain JMS objects", 0));
            }

            List<MessagingEvidence> deduped = dedupe(merged);
            List<DestinationRef> resolvedDestinations = resolveDestinationSystems(deduped);

            String fqn = primaryType == null ? null
                : (packageName.isEmpty() ? primaryType : packageName + "." + primaryType);

            return new FileAnalysis(path, fqn, packageName, primaryType, true,
                Set.copyOf(importedSystems), deduped, resolvedDestinations,
                List.copyOf(types), Map.copyOf(typeRefs), Set.copyOf(importedFqns));
        }

        /** The same import can be reported by several visitor paths; keep one of each. */
        private List<MessagingEvidence> dedupe(List<MessagingEvidence> input) {
            Set<String> seen = new HashSet<>();
            List<MessagingEvidence> out = new ArrayList<>(input.size());
            for (MessagingEvidence e : input) {
                String key = e.system() + "|" + e.role() + "|" + e.kind() + "|"
                    + e.detail() + "|" + e.lineNumber();
                if (seen.add(key)) {
                    out.add(e);
                }
            }
            return out;
        }

        /**
         * Destinations found via bare string literals carry no system. Attribute them to
         * the file's dominant system, which is right far more often than it is wrong - a
         * single file rarely talks to two brokers.
         *
         * <p>A null system is left in place rather than dropped. Files that reach messaging
         * only through an in-house wrapper have no vendor evidence of their own at this
         * point, and their destinations are among the most valuable in the estate; the
         * scanner attributes them once wrapper resolution has run.
         */
        private List<DestinationRef> resolveDestinationSystems(List<MessagingEvidence> evidence) {
            MessagingSystem dominant = dominantSystem(evidence);
            List<DestinationRef> out = new ArrayList<>(destinations.size());
            Set<String> seen = new HashSet<>();

            // A JNDI name and its stripped form are the same destination seen twice:
            // createQueue("queue/ORDERS") yields both "queue/ORDERS" and "ORDERS".
            // Keep the stripped form, which is what the broker actually calls it.
            Set<String> strippedNames = new HashSet<>();
            for (DestinationRef ref : destinations) {
                if (!ref.name().contains("/")) {
                    strippedNames.add(ref.name());
                }
            }

            for (DestinationRef ref : destinations) {
                int slash = ref.name().lastIndexOf('/');
                if (slash >= 0 && strippedNames.contains(ref.name().substring(slash + 1))) {
                    continue;
                }
                MessagingSystem system = ref.system() != null ? ref.system() : dominant;
                String key = ref.name() + "|" + ref.kind() + "|" + system + "|" + ref.lineNumber();
                if (seen.add(key)) {
                    out.add(new DestinationRef(ref.name(), ref.kind(), system, ref.filePath(),
                        ref.className(), ref.lineNumber(), ref.snippet()));
                }
            }
            return out;
        }

        /** Highest total evidence weight wins; vendor systems beat the generic JMS spec on a tie. */
        private MessagingSystem dominantSystem(List<MessagingEvidence> evidence) {
            Map<MessagingSystem, Integer> scores = new LinkedHashMap<>();
            for (MessagingEvidence e : evidence) {
                scores.merge(e.system(), e.kind().weight(), Integer::sum);
            }
            MessagingSystem best = null;
            int bestScore = -1;
            for (Map.Entry<MessagingSystem, Integer> entry : scores.entrySet()) {
                int score = entry.getValue();
                if (entry.getKey() == MessagingSystem.JMS_GENERIC) {
                    score -= 1;   // the spec is the fallback, never the tiebreak winner
                }
                if (score > bestScore) {
                    bestScore = score;
                    best = entry.getKey();
                }
            }
            return best;
        }
    }

    /** Mutable accumulator for the type currently being visited. */
    private static final class TypeScope {
        final String name;
        final String simpleChain;
        final TypeCandidate.Kind kind;
        final boolean isPublic;
        final int lineNumber;
        final Set<String> fieldTypes = new LinkedHashSet<>();
        final Set<String> methodNames = new LinkedHashSet<>();
        final Set<String> supertypes = new LinkedHashSet<>();
        final Set<MessagingSystem> systems = new LinkedHashSet<>();
        boolean constructsVendorTypes;
        boolean staticMessagingMethods;

        TypeScope(String name, String simpleChain, TypeCandidate.Kind kind, boolean isPublic, int lineNumber) {
            this.name = name;
            this.simpleChain = simpleChain;
            this.kind = kind;
            this.isPublic = isPublic;
            this.lineNumber = lineNumber;
        }
    }

    // ------------------------------------------------------------------
    // Small helpers
    // ------------------------------------------------------------------

    /** Strips generics and array brackets down to the base type name. */
    private static String baseTypeName(Type type) {
        if (type instanceof ClassOrInterfaceType classType) {
            return classType.getNameAsString();
        }
        String text = type.asString();
        int generic = text.indexOf('<');
        if (generic > 0) {
            text = text.substring(0, generic);
        }
        text = text.replace("[]", "");
        int lastDot = text.lastIndexOf('.');
        return lastDot >= 0 ? text.substring(lastDot + 1) : text;
    }

    private static String simpleNameOf(String qualified) {
        int lastDot = qualified.lastIndexOf('.');
        return lastDot >= 0 ? qualified.substring(lastDot + 1) : qualified;
    }

    private static int lineOf(Node node) {
        return node.getBegin().map(p -> p.line).orElse(0);
    }

    private static String snippetOf(Node node) {
        String text = node.toString();
        return text.length() > 200 ? text.substring(0, 200) : text;
    }

    /**
     * Flattens an annotation member or argument into the string literals it contains,
     * so {@code topics = {"a", "b"}} and {@code destination = "a"} read the same.
     * Non-literal expressions (constants, {@code ${...}} placeholders) yield nothing -
     * we would only be guessing at their runtime value.
     */
    private static List<String> stringValuesOf(Expression expression) {
        if (expression instanceof StringLiteralExpr literal) {
            return List.of(literal.getValue());
        }
        if (expression instanceof ArrayInitializerExpr array) {
            List<String> values = new ArrayList<>();
            for (Expression element : array.getValues()) {
                values.addAll(stringValuesOf(element));
            }
            return values;
        }
        return List.of();
    }

    /** Exposed so callers can reuse the same heuristic when naming wrapper API methods. */
    public static boolean looksLikeMessagingMethod(String methodName) {
        return MESSAGING_VERB.matcher(methodName).matches();
    }

    /** Exposed for the wrapper detector's naming heuristic. */
    public static boolean isModifierPublic(Modifier.Keyword keyword) {
        return keyword == Modifier.Keyword.PUBLIC;
    }
}
