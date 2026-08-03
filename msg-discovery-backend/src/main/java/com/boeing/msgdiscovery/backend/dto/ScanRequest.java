package com.boeing.msgdiscovery.backend.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;

/**
 * Request to scan a codebase.
 *
 * @param projectPath absolute path to the project root, as seen by the backend. Under
 *                    Docker this is a container path such as {@code /src/my-app}.
 * @param clearFirst  wipe any previous results for this path before writing. Defaults to
 *                    true: a re-scan should reflect the code as it is now, not accumulate
 *                    findings for files that have since been deleted.
 */
@Schema(description = "Request to scan a Java codebase for messaging systems")
public record ScanRequest(

    @NotBlank(message = "projectPath is required")
    @Schema(description = "Absolute path to the project root",
            example = "/src/my-app", requiredMode = Schema.RequiredMode.REQUIRED)
    String projectPath,

    @Schema(description = "Remove previous results for this path before scanning",
            example = "true", defaultValue = "true")
    Boolean clearFirst
) {

    /** Null-safe accessor - the field is optional in the JSON payload. */
    public boolean shouldClearFirst() {
        return clearFirst == null || clearFirst;
    }
}
