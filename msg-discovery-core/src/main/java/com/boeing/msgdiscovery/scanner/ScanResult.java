package com.boeing.msgdiscovery.scanner;

import com.boeing.msgdiscovery.model.DestinationRef;
import com.boeing.msgdiscovery.model.MessagingEvidence;
import com.boeing.msgdiscovery.model.MessagingSystem;
import com.boeing.msgdiscovery.model.ScannedFile;
import com.boeing.msgdiscovery.model.WrapperType;
import com.boeing.msgdiscovery.model.WrapperUsage;

import java.util.List;
import java.util.Set;

/**
 * Everything one scan discovered, ready to be written into the graph.
 *
 * <p>Note {@link #files()} holds only files that produced a finding. A monorepo with
 * 40,000 files and 300 that touch messaging yields 300 entries. The graph is a map of the
 * messaging estate, not a mirror of the filesystem, and keeping it that way is what lets
 * the topology view stay readable.
 *
 * @param projectPath   root that was scanned
 * @param projectName   display name, taken from the root directory
 * @param files         files with at least one finding
 * @param evidence      every individual observation
 * @param links         the DEFINES/USES conclusions drawn from that evidence
 * @param wrappers      in-house messaging abstractions found
 * @param wrapperUsages call sites reaching into those wrappers
 * @param destinations  queue and topic names referenced anywhere
 * @param systemsFound  which systems appear at all
 * @param stats         counters for the scan summary
 */
public record ScanResult(
    String projectPath,
    String projectName,
    List<ScannedFile> files,
    List<MessagingEvidence> evidence,
    List<SystemLink> links,
    List<WrapperType> wrappers,
    List<WrapperUsage> wrapperUsages,
    List<DestinationRef> destinations,
    Set<MessagingSystem> systemsFound,
    ScanStats stats
) {

    /**
     * Counters for the scan summary panel.
     *
     * @param javaFilesScanned   .java files walked
     * @param configFilesScanned .properties/.yml/.xml files walked
     * @param buildFilesScanned  pom.xml/build.gradle files walked
     * @param filesWithFindings  how many of those produced anything
     * @param evidenceCount      total observations
     * @param linkCount          total DEFINES/USES relationships
     * @param wrapperCount       in-house abstractions found
     * @param wrapperUsageCount  call sites into them
     * @param destinationCount   distinct queue/topic names
     * @param durationMillis     wall-clock time of the scan
     */
    public record ScanStats(
        int javaFilesScanned,
        int configFilesScanned,
        int buildFilesScanned,
        int filesWithFindings,
        int evidenceCount,
        int linkCount,
        int wrapperCount,
        int wrapperUsageCount,
        int destinationCount,
        long durationMillis
    ) {}
}
