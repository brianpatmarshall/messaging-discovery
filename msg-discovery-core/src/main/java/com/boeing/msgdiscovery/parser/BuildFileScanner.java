package com.boeing.msgdiscovery.parser;

import com.boeing.msgdiscovery.model.EvidenceKind;
import com.boeing.msgdiscovery.model.MessagingEvidence;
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

/**
 * Reads pom.xml and build.gradle for messaging client dependencies.
 *
 * <p>Build files answer a question source code cannot: what the application <em>could</em>
 * talk to. A module that declares {@code activemq-client} but shows no ActiveMQ code is
 * worth a look - it is either dead weight to be removed, or the usage is hiding behind a
 * wrapper the detector has not connected yet. Both are findings.
 *
 * <p>The dependency lands on the build file's own node, not on every Java file in the
 * module. Spraying a Maven coordinate across four hundred files would drown the real
 * per-file evidence, and the module relationship is already recoverable from the paths.
 */
public class BuildFileScanner {

    private static final Logger log = LoggerFactory.getLogger(BuildFileScanner.class);

    private static final long MAX_FILE_BYTES = 1_000_000L;

    /** True for the build files we understand. */
    public static boolean isBuildFile(String fileName) {
        String lower = fileName.toLowerCase();
        return lower.equals("pom.xml")
            || lower.equals("build.gradle")
            || lower.equals("build.gradle.kts")
            || lower.equals("ivy.xml");
    }

    /**
     * Scan one build file for messaging client coordinates.
     *
     * @return one piece of evidence per (system, matched coordinate) pair
     */
    public List<MessagingEvidence> scan(Path filePath) {
        List<MessagingEvidence> evidence = new ArrayList<>();
        String path = filePath.toString();
        String fileName = filePath.getFileName().toString();

        List<String> lines;
        try {
            if (Files.size(filePath) > MAX_FILE_BYTES) {
                return evidence;
            }
            lines = Files.readAllLines(filePath, StandardCharsets.UTF_8);
        } catch (IOException | RuntimeException e) {
            log.debug("Skipping build file {}: {}", path, e.getMessage());
            return evidence;
        }

        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i).trim();
            if (line.isEmpty() || line.startsWith("<!--") || line.startsWith("//")) {
                continue;
            }
            String lowercase = line.toLowerCase();

            for (MessagingSignature signature : SignatureRegistry.all()) {
                String fragment = signature.matchBuildArtifact(lowercase);
                if (fragment == null) {
                    continue;
                }
                // Depending on a client library is an infrastructure decision - the build
                // file is where this module declares it speaks the protocol.
                evidence.add(MessagingEvidence.of(path, fileName, signature.system(),
                    UsageRole.DEFINES, EvidenceKind.BUILD_DEPENDENCY, fragment, line, i + 1));
            }
        }

        return dedupe(evidence);
    }

    /**
     * A Maven coordinate spans several lines, so the same artifact matches on the
     * groupId line and again on the artifactId line. Keep the first hit per system and
     * fragment.
     */
    private List<MessagingEvidence> dedupe(List<MessagingEvidence> input) {
        List<MessagingEvidence> out = new ArrayList<>();
        List<String> seen = new ArrayList<>();
        for (MessagingEvidence e : input) {
            String key = e.system() + "|" + e.detail();
            if (!seen.contains(key)) {
                seen.add(key);
                out.add(e);
            }
        }
        return out;
    }
}
