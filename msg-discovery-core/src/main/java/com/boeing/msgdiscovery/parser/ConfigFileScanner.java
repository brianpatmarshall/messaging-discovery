package com.boeing.msgdiscovery.parser;

import com.boeing.msgdiscovery.model.EvidenceKind;
import com.boeing.msgdiscovery.model.MessagingEvidence;
import com.boeing.msgdiscovery.model.MessagingSystem;
import com.boeing.msgdiscovery.model.UsageRole;
import com.boeing.msgdiscovery.signature.MessagingSignature;
import com.boeing.msgdiscovery.signature.SignatureRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds messaging configuration in .properties, .yml and .xml files.
 *
 * <p>Half the answer to "which broker does this application actually talk to?" never
 * appears in Java at all. It sits in {@code spring.activemq.broker-url}, in a
 * {@code java.naming.provider.url=jnp://prod-jboss:1099}, or in a Spring XML bean
 * declaring an {@code ActiveMQConnectionFactory}. A discovery tool that reads only source
 * will confidently tell you the estate uses "generic JMS" and leave you no better off.
 *
 * <p>Deliberately line-oriented rather than a real parser. Properties, YAML, Spring XML,
 * JBoss service descriptors and Artemis broker configs have nothing in common structurally,
 * but they all put the interesting text on a line with a recognisable key or a URL on it.
 * Scanning lines handles all of them, tolerates malformed files, and gives an exact line
 * number to link to - which a DOM parse would have to work to preserve.
 */
public class ConfigFileScanner {

    private static final Logger log = LoggerFactory.getLogger(ConfigFileScanner.class);

    /** Files above this size are almost certainly data, not configuration. */
    private static final long MAX_FILE_BYTES = 2_000_000L;

    /** {@code key = value}, {@code key: value}, or {@code <property name="key">value</property>}. */
    private static final Pattern PROPERTY_LINE = Pattern.compile(
        "^\\s*[\"']?([A-Za-z0-9_.\\-]+)[\"']?\\s*[:=]\\s*(.*)$");

    /** {@code name="key" value="val"} as Spring and JBoss XML both write it. */
    private static final Pattern XML_ATTRIBUTE_PAIR = Pattern.compile(
        "name\\s*=\\s*[\"']([^\"']+)[\"'](?:[^>]*?value\\s*=\\s*[\"']([^\"']*)[\"'])?",
        Pattern.CASE_INSENSITIVE);

    /** Any URL with a scheme, which is how every broker endpoint is written. */
    private static final Pattern URL_LIKE = Pattern.compile(
        "\\b([a-z][a-z0-9+.\\-]{1,15})://[^\\s\"'<>,]+", Pattern.CASE_INSENSITIVE);

    /** A bare {@code host:port} endpoint, the Kafka bootstrap-servers shape. */
    private static final Pattern HOST_PORT = Pattern.compile(
        "\\b[A-Za-z0-9._\\-]+:(\\d{4,5})\\b");

    /**
     * Scan one configuration file.
     *
     * @param filePath the file to read
     * @return evidence found, possibly empty; never null
     */
    public List<MessagingEvidence> scan(Path filePath) {
        List<MessagingEvidence> evidence = new ArrayList<>();
        String path = filePath.toString();

        List<String> lines;
        try {
            if (Files.size(filePath) > MAX_FILE_BYTES) {
                return evidence;
            }
            lines = Files.readAllLines(filePath, StandardCharsets.UTF_8);
        } catch (IOException | RuntimeException e) {
            // Binary content, a bad encoding, a permissions problem: skip and move on.
            log.debug("Skipping config file {}: {}", path, e.getMessage());
            return evidence;
        }

        String fileName = filePath.getFileName().toString();
        boolean isXml = fileName.toLowerCase().endsWith(".xml");

        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            if (line.isBlank() || isComment(line)) {
                continue;
            }
            int lineNumber = i + 1;

            if (isXml) {
                scanXmlLine(line, lineNumber, path, fileName, evidence);
            } else {
                scanPropertyLine(line, lineNumber, path, fileName, evidence);
            }
            scanEndpoints(line, lineNumber, path, fileName, evidence);
        }

        return evidence;
    }

    // ------------------------------------------------------------------

    private void scanPropertyLine(String line, int lineNumber, String path,
                                  String fileName, List<MessagingEvidence> evidence) {
        Matcher matcher = PROPERTY_LINE.matcher(line);
        if (!matcher.matches()) {
            return;
        }
        String key = matcher.group(1);
        String value = matcher.group(2).trim();
        matchConfigKey(key, value, lineNumber, path, fileName, evidence);
    }

    private void scanXmlLine(String line, int lineNumber, String path,
                             String fileName, List<MessagingEvidence> evidence) {
        // Spring/JBoss style <property name="brokerURL" value="tcp://..."/>
        Matcher attributes = XML_ATTRIBUTE_PAIR.matcher(line);
        while (attributes.find()) {
            String key = attributes.group(1);
            String value = attributes.group(2) == null ? "" : attributes.group(2);
            matchConfigKey(key, value, lineNumber, path, fileName, evidence);
        }

        // Bean class declarations: class="org.apache.activemq.ActiveMQConnectionFactory"
        for (MessagingSignature signature : SignatureRegistry.all()) {
            for (String prefix : signature.importPrefixes()) {
                if (line.contains(prefix)) {
                    evidence.add(MessagingEvidence.of(path, fileName, signature.system(),
                        UsageRole.DEFINES, EvidenceKind.CONFIG_KEY, prefix, line, lineNumber));
                    break;
                }
            }
        }
    }

    private void matchConfigKey(String key, String value, int lineNumber, String path,
                                String fileName, List<MessagingEvidence> evidence) {
        String lowercaseKey = key.toLowerCase();
        for (MessagingSignature signature : SignatureRegistry.all()) {
            String fragment = signature.matchConfigKey(lowercaseKey);
            if (fragment == null) {
                continue;
            }
            // A config file that names a broker is defining where the system lives, even
            // when the Java code that reads it has no idea which vendor it is talking to.
            evidence.add(MessagingEvidence.of(path, fileName, signature.system(),
                UsageRole.DEFINES, EvidenceKind.CONFIG_KEY,
                key + (value.isEmpty() ? "" : "=" + value),
                (key + "=" + value), lineNumber));
        }
    }

    /**
     * Catch broker endpoints that no recognised key introduced - a raw
     * {@code jnp://prod:1099} under some in-house property name, which is exactly the
     * case a key-based matcher misses and a migration cares about most.
     */
    private void scanEndpoints(String line, int lineNumber, String path,
                               String fileName, List<MessagingEvidence> evidence) {
        Matcher urls = URL_LIKE.matcher(line);
        while (urls.find()) {
            attributeEndpoint(urls.group(), lineNumber, path, fileName, line, evidence);
        }
        Matcher hostPorts = HOST_PORT.matcher(line);
        while (hostPorts.find()) {
            attributeEndpoint(hostPorts.group(), lineNumber, path, fileName, line, evidence);
        }
    }

    private void attributeEndpoint(String endpoint, int lineNumber, String path,
                                   String fileName, String line, List<MessagingEvidence> evidence) {
        for (MessagingSignature signature : SignatureRegistry.all()) {
            if (signature.matchLiteral(endpoint) != null) {
                evidence.add(MessagingEvidence.of(path, fileName, signature.system(),
                    UsageRole.DEFINES, EvidenceKind.STRING_LITERAL, endpoint, line, lineNumber));
            }
        }
    }

    private boolean isComment(String line) {
        String trimmed = line.trim();
        return trimmed.startsWith("#") || trimmed.startsWith("//") || trimmed.startsWith("<!--");
    }
}
