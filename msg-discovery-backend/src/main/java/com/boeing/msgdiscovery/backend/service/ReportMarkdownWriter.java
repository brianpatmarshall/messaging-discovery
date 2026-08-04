package com.boeing.msgdiscovery.backend.service;

import com.boeing.msgdiscovery.backend.dto.ReportResponse;
import org.springframework.stereotype.Component;

import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * Renders a report as Markdown.
 *
 * <p>Markdown because that is where these reports end up: a pull request description, a
 * Confluence page, a ticket, a README in the migration branch. Rendering it server-side
 * means the download, the clipboard copy and any future CLI all emit the same document,
 * rather than three drifting implementations of the same tables.
 *
 * <p>Paths are printed in full. A report is read away from the tool, often by someone who
 * did not run the scan, and a bare file name they cannot locate is worse than useless.
 */
@Component
public class ReportMarkdownWriter {

    /** Enum id of the in-house pseudo-system, which needs its own wording. */
    private static final String HOME_GROWN = "HOME_GROWN";

    private static final DateTimeFormatter TIMESTAMP =
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    public String write(ReportResponse report) {
        StringBuilder out = new StringBuilder(8192);

        header(out, report);
        summary(out, report);
        systems(out, report);
        wrappers(out, report);
        actionItems(out, report);
        footer(out);

        return out.toString();
    }

    // ------------------------------------------------------------------

    private void header(StringBuilder out, ReportResponse report) {
        out.append("# Messaging Estate Report\n\n");
        out.append("_Generated ")
           .append(report.generatedAt().format(TIMESTAMP))
           .append(" by Messaging Discovery._\n\n");

        if (!report.projects().isEmpty()) {
            out.append("**Scanned:**\n\n");
            for (ReportResponse.ProjectInfo project : report.projects()) {
                out.append("- `").append(project.rootPath()).append("` — ")
                   .append(project.filesWithFindings()).append(" files with findings\n");
            }
            out.append('\n');
        }
    }

    private void summary(StringBuilder out, ReportResponse report) {
        ReportResponse.Summary s = report.summary();

        out.append("## Summary\n\n");
        out.append("| | |\n|---|---:|\n");
        row(out, "Messaging systems in use", s.systemsCovered());
        row(out, "Files that **define** messaging", s.definingFiles());
        row(out, "Files that **use** messaging", s.usingFiles());
        row(out, "…of which reach it only via an in-house wrapper", s.viaWrapperFiles());
        row(out, "In-house wrappers", s.wrappers());
        row(out, "Queues / topics", s.destinations());
        row(out, "Modules involved", s.modules());
        out.append('\n');

        // The one-paragraph read of the numbers, so a reader who stops here still leaves
        // with the conclusion rather than a table.
        int direct = s.usingFiles() - s.viaWrapperFiles();
        out.append("**What this means.** ")
           .append(s.definingFiles())
           .append(" file(s) stand messaging up — those are the ones a broker change rewrites. ")
           .append("Of the ").append(s.usingFiles()).append(" consuming file(s), ")
           .append(s.viaWrapperFiles())
           .append(" reach the broker only through an in-house wrapper and would survive a swap untouched, while ")
           .append(direct)
           .append(" touch a vendor API directly and would need review.\n\n");
    }

    private void systems(StringBuilder out, ReportResponse report) {
        out.append("---\n\n## Systems\n\n");

        if (report.systems().isEmpty()) {
            out.append("_No messaging systems found._\n\n");
            return;
        }

        for (ReportResponse.SystemReport system : report.systems()) {
            out.append("### ").append(system.displayName())
               .append("  \n`").append(system.system()).append("` · ")
               .append(system.vendor()).append(" · ")
               .append(system.category().toLowerCase().replace('_', ' '))
               .append("\n\n");
            out.append(system.description()).append("\n\n");
            out.append("**").append(system.definingCount()).append("** defining file(s), **")
               .append(system.usingCount()).append("** using file(s)");
            if (system.viaWrapperCount() > 0) {
                out.append(" (").append(system.viaWrapperCount()).append(" via a wrapper)");
            }
            out.append(".\n\n");

            definingTable(out, system.definingFiles(), system.system());
            usingTable(out, system.usingFiles());
            destinationTable(out, system.destinations());
        }
    }

    private void definingTable(StringBuilder out, List<ReportResponse.FileEntry> files, String systemId) {
        if (files.isEmpty()) {
            return;
        }
        out.append("#### Defines this system\n\n");
        // Home-Grown's "defining" files are the wrapper declarations themselves, not
        // connection factories, so the generic hint would be actively misleading there.
        out.append(HOME_GROWN.equals(systemId)
                ? "_The in-house classes that make up this abstraction layer._"
                : "_Connection factories, broker URLs, listener container configuration. "
                    + "These are the files a migration rewrites by hand._")
           .append("\n\n");
        out.append("| File | Module | Confidence | Why |\n|---|---|---:|---|\n");

        for (ReportResponse.FileEntry file : files) {
            out.append("| `").append(file.fileName()).append("` | ")
               .append(orDash(file.module())).append(" | ")
               .append(file.confidence()).append(" | ")
               .append(escape(file.topEvidence())).append(" |\n");
        }
        out.append('\n');

        detail(out, files);
    }

    private void usingTable(StringBuilder out, List<ReportResponse.FileEntry> files) {
        if (files.isEmpty()) {
            return;
        }
        out.append("#### Uses this system\n\n");
        out.append("| File | Module | Access | Confidence | Destinations |\n|---|---|---|---:|---|\n");

        for (ReportResponse.FileEntry file : files) {
            String access = "via wrapper".equals(file.access()) && !file.viaWrappers().isEmpty()
                ? "via `" + String.join("`, `", file.viaWrappers()) + "`"
                : file.access();
            out.append("| `").append(file.fileName()).append("` | ")
               .append(orDash(file.module())).append(" | ")
               .append(access).append(" | ")
               .append(file.confidence()).append(" | ")
               .append(file.destinations().isEmpty() ? "—" : "`" + String.join("`, `", file.destinations()) + "`")
               .append(" |\n");
        }
        out.append('\n');

        detail(out, files);
    }

    /**
     * Per-file evidence, collapsed behind a {@code <details>} block.
     *
     * <p>The line numbers are the point of the whole report — they are what turns "this
     * file uses Kafka" into somewhere to put the cursor. But inline they would triple the
     * document's length, so they fold away by default and stay one click from view. GitHub,
     * GitLab and Confluence all render this.
     */
    private void detail(StringBuilder out, List<ReportResponse.FileEntry> files) {
        boolean any = files.stream().anyMatch(f -> !f.evidence().isEmpty());
        if (!any) {
            return;
        }

        out.append("<details>\n<summary>Evidence and line numbers</summary>\n\n");
        for (ReportResponse.FileEntry file : files) {
            if (file.evidence().isEmpty()) {
                continue;
            }
            out.append("**`").append(file.path()).append("`**");
            if (!file.fqn().isEmpty()) {
                out.append("  \n`").append(file.fqn()).append('`');
            }
            out.append("\n\n");
            for (ReportResponse.EvidenceEntry evidence : file.evidence()) {
                out.append("- ");
                if (evidence.line() > 0) {
                    out.append("line ").append(evidence.line()).append(" — ");
                }
                out.append(evidence.kind()).append(": `")
                   .append(escape(evidence.detail())).append('`');
                if (!evidence.snippet().isEmpty()
                        && !evidence.snippet().equals(evidence.detail())) {
                    out.append("  \n  `").append(escape(evidence.snippet())).append('`');
                }
                out.append('\n');
            }
            out.append('\n');
        }
        out.append("</details>\n\n");
    }

    private void destinationTable(StringBuilder out, List<ReportResponse.DestinationEntry> destinations) {
        if (destinations.isEmpty()) {
            return;
        }
        out.append("#### Queues and topics\n\n");
        out.append("| Destination | Kind | Files | Modules |\n|---|---|---:|---|\n");
        for (ReportResponse.DestinationEntry destination : destinations) {
            out.append("| `").append(destination.name()).append("` | ")
               .append(destination.kind().toLowerCase()).append(" | ")
               .append(destination.referencedByFiles()).append(" | ")
               .append(destination.modules().isEmpty() ? "—" : String.join(", ", destination.modules()))
               .append(" |\n");
        }
        out.append('\n');
    }

    private void wrappers(StringBuilder out, ReportResponse report) {
        if (report.wrappers().isEmpty()) {
            return;
        }
        out.append("---\n\n## In-house wrappers\n\n");
        out.append("_Local classes that hide a broker behind their own API. ")
           .append("Everything listed under them depends on that broker without naming it._\n\n");

        for (ReportResponse.WrapperReport wrapper : report.wrappers()) {
            out.append("### `").append(wrapper.simpleName()).append("`\n\n");
            out.append("- **Type:** ").append(wrapper.kind().toLowerCase().replace('_', ' ')).append('\n');
            out.append("- **Wraps:** ").append(String.join(", ", wrapper.wraps())).append('\n');
            out.append("- **Declared in:** `").append(wrapper.path()).append("`\n");
            if (!wrapper.apiMethods().isEmpty()) {
                out.append("- **API:** `").append(String.join("()`, `", wrapper.apiMethods())).append("()`\n");
            }
            out.append("- **Depended on by:** ").append(wrapper.dependentCount()).append(" file(s)\n\n");

            if (!wrapper.dependents().isEmpty()) {
                out.append("| Dependent file | Module | Call sites | First use |\n|---|---|---:|---:|\n");
                for (ReportResponse.DependentFile dependent : wrapper.dependents()) {
                    out.append("| `").append(dependent.fileName()).append("` | ")
                       .append(orDash(dependent.module())).append(" | ")
                       .append(dependent.callCount()).append(" | line ")
                       .append(dependent.firstLine()).append(" |\n");
                }
                if (wrapper.dependentCount() > wrapper.dependents().size()) {
                    out.append("\n_… and ")
                       .append(wrapper.dependentCount() - wrapper.dependents().size())
                       .append(" more. Run the **Wrapper Blast Radius** query for the full list._\n");
                }
                out.append('\n');
            }
        }
    }

    /** The part a developer acts on. Ordered by how much trouble each item causes. */
    private void actionItems(StringBuilder out, ReportResponse report) {
        boolean anything = !report.leakyAbstractions().isEmpty()
            || !report.hardcodedEndpoints().isEmpty()
            || !report.multiSystemFiles().isEmpty();
        if (!anything) {
            return;
        }

        out.append("---\n\n## Things worth looking at\n\n");

        if (!report.leakyAbstractions().isEmpty()) {
            out.append("### Files that bypass their own wrapper\n\n");
            out.append("_Each of these uses an in-house abstraction **and** reaches past it to the ")
               .append("vendor API. They are the files a broker change would break despite the wrapper._\n\n");
            out.append("| File | Module | System | Wrapper | Direct usage |\n|---|---|---|---|---|\n");
            for (ReportResponse.LeakFinding leak : report.leakyAbstractions()) {
                out.append("| `").append(leak.fileName()).append("` | ")
                   .append(orDash(leak.module())).append(" | ")
                   .append(leak.system()).append(" | `")
                   .append(leak.wrapper()).append("` | ")
                   .append(escape(leak.directUsage())).append(" |\n");
            }
            out.append('\n');
        }

        if (!report.hardcodedEndpoints().isEmpty()) {
            out.append("### Hardcoded broker endpoints\n\n");
            out.append("_Broker URLs and host:port pairs written into source or config. ")
               .append("Each one is a deployment that cannot move without a code change._\n\n");
            out.append("| System | Endpoint | File | Line |\n|---|---|---|---:|\n");
            for (ReportResponse.EndpointFinding endpoint : report.hardcodedEndpoints()) {
                out.append("| ").append(endpoint.system()).append(" | `")
                   .append(escape(endpoint.endpoint())).append("` | `")
                   .append(endpoint.fileName()).append("` | ")
                   .append(endpoint.line()).append(" |\n");
            }
            out.append('\n');
        }

        if (!report.multiSystemFiles().isEmpty()) {
            out.append("### Files touching more than one system\n\n");
            out.append("_Hardest to move, easiest to overlook._\n\n");
            out.append("| File | Module | Systems |\n|---|---|---|\n");
            for (ReportResponse.HotspotFile hotspot : report.multiSystemFiles()) {
                out.append("| `").append(hotspot.fileName()).append("` | ")
                   .append(orDash(hotspot.module())).append(" | ")
                   .append(String.join(", ", hotspot.systems())).append(" |\n");
            }
            out.append('\n');
        }
    }

    private void footer(StringBuilder out) {
        out.append("---\n\n");
        out.append("<sub>Findings are derived from static analysis: imports, type references, ")
           .append("annotations, broker URLs, config keys and build dependencies, plus in-house ")
           .append("wrapper resolution. Confidence reflects how many independent kinds of evidence ")
           .append("support a finding. Anything below 45 is worth a human glance — the ")
           .append("**Review Queue: Low Confidence** query lists exactly those.</sub>\n");
    }

    // ------------------------------------------------------------------

    private void row(StringBuilder out, String label, int value) {
        out.append("| ").append(label).append(" | ").append(value).append(" |\n");
    }

    private String orDash(String value) {
        return value == null || value.isEmpty() ? "—" : value;
    }

    /** Pipes would split a Markdown table cell; backticks would break inline code spans. */
    private String escape(String value) {
        if (value == null) {
            return "";
        }
        return value.replace("|", "\\|").replace("`", "'").replaceAll("\\s+", " ").trim();
    }
}
