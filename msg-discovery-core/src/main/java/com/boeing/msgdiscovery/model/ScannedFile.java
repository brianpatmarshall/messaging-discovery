package com.boeing.msgdiscovery.model;

/**
 * A file that ended up in the graph, with the metadata the UI needs to display it.
 *
 * <p>Only files that produced at least one finding become nodes. A 40,000-file monorepo
 * where 300 files touch messaging should yield 300 File nodes, not 40,000 - the graph is a
 * map of the messaging estate, not a mirror of the filesystem.
 *
 * @param path        absolute path, and the node's unique key
 * @param fileName    display name
 * @param fileType    JAVA, PROPERTIES, YAML, XML, BUILD
 * @param fqn         fully qualified type name for Java files, else null
 * @param packageName Java package, else null
 * @param module      best-guess owning module - the directory holding the nearest pom.xml
 */
public record ScannedFile(
    String path,
    String fileName,
    String fileType,
    String fqn,
    String packageName,
    String module
) {

    /** Derives display metadata from a raw path, for non-Java files with nothing to parse. */
    public static ScannedFile fromPath(String path, String module) {
        String normalized = path.replace('\\', '/');
        int slash = normalized.lastIndexOf('/');
        String fileName = slash >= 0 ? normalized.substring(slash + 1) : normalized;
        return new ScannedFile(path, fileName, fileTypeOf(fileName), null, null, module);
    }

    public static String fileTypeOf(String fileName) {
        String lower = fileName.toLowerCase();
        if (lower.endsWith(".java")) return "JAVA";
        if (lower.endsWith(".properties")) return "PROPERTIES";
        if (lower.endsWith(".yml") || lower.endsWith(".yaml")) return "YAML";
        if (lower.equals("pom.xml") || lower.endsWith(".gradle") || lower.endsWith(".gradle.kts")) return "BUILD";
        if (lower.endsWith(".xml")) return "XML";
        return "OTHER";
    }
}
