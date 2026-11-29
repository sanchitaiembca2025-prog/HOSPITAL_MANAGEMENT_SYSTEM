package com.hms.dto.response;

import java.util.List;

public record AiValidationResponse(
        String status,
        String summary,
        List<ValidationItem> items,
        List<MissingItem> missing
) {
    public record ValidationItem(String name, String category, String verdict, String reason) {}
    public record MissingItem(String name, String reason) {}
}
