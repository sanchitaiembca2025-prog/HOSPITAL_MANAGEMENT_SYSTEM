package com.hms.dto.request;

import jakarta.validation.constraints.NotNull;
import java.util.List;

public record AiValidateRequest(
        @NotNull List<String> testNames,
        @NotNull List<String> equipmentNames,
        @NotNull List<String> resourceNames
) {}
