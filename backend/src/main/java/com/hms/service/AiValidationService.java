package com.hms.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hms.config.FileStorageConfig;
import com.hms.dto.request.AiValidateRequest;
import com.hms.dto.response.AiValidationResponse;
import com.hms.entity.Visit;
import com.hms.exception.BusinessRuleException;
import com.hms.exception.ResourceNotFoundException;
import com.hms.repository.VisitRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
public class AiValidationService {

    private final VisitRepository visitRepository;
    private final FileStorageConfig fileStorageConfig;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    @Value("${litellm.base-url}")
    private String litellmBaseUrl;

    @Value("${litellm.api-key}")
    private String litellmApiKey;

    @Value("${litellm.model}")
    private String litellmModel;

    public AiValidationService(VisitRepository visitRepository,
                               FileStorageConfig fileStorageConfig,
                               ObjectMapper objectMapper) {
        this.visitRepository = visitRepository;
        this.fileStorageConfig = fileStorageConfig;
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newHttpClient();
    }

    public AiValidationResponse validate(Long visitId, AiValidateRequest req) {
        Visit visit = visitRepository.findById(visitId)
                .orElseThrow(() -> new ResourceNotFoundException("Visit not found: " + visitId));

        if (visit.getPrescriptionPath() == null) {
            throw new BusinessRuleException("No prescription available for this visit");
        }

        String base64Pdf = readPrescriptionAsBase64(visit.getPrescriptionPath());
        String rawJson = callLiteLLM(base64Pdf, req);
        return parseValidationResponse(rawJson);
    }

    private String readPrescriptionAsBase64(String relativePath) {
        try {
            byte[] bytes = Files.readAllBytes(fileStorageConfig.load(relativePath));
            return Base64.getEncoder().encodeToString(bytes);
        } catch (Exception e) {
            throw new BusinessRuleException("Could not read prescription PDF: " + e.getMessage());
        }
    }

    private String callLiteLLM(String base64Pdf, AiValidateRequest req) {
        try {
            String tests = req.testNames().isEmpty() ? "None" : String.join(", ", req.testNames());
            String equipment = req.equipmentNames().isEmpty() ? "None" : String.join(", ", req.equipmentNames());
            String resources = req.resourceNames().isEmpty() ? "None" : String.join(", ", req.resourceNames());

            String promptText = """
                    The lab technician has selected the following items for this patient:
                    Tests: %s
                    Equipment: %s
                    Resources: %s

                    Review the attached prescription and for each selected item determine its verdict:
                    - APPROPRIATE: matches or is clinically supported by the prescription
                    - UNNECESSARY: not indicated by the prescription
                    Also list any MISSING items: things the prescription mentions that were not selected.

                    Respond ONLY with valid JSON, no markdown, no extra text:
                    {
                      "summary": "Brief overall assessment in one sentence.",
                      "items": [
                        {"name": "...", "category": "test|equipment|resource", "verdict": "APPROPRIATE|UNNECESSARY", "reason": "One sentence."}
                      ],
                      "missing": [
                        {"name": "...", "reason": "One sentence."}
                      ]
                    }
                    If nothing is missing return an empty missing array.
                    """.formatted(tests, equipment, resources);

            List<Map<String, Object>> contentBlocks = new ArrayList<>();

            Map<String, Object> docSource = new LinkedHashMap<>();
            docSource.put("type", "base64");
            docSource.put("media_type", "application/pdf");
            docSource.put("data", base64Pdf);

            Map<String, Object> docBlock = new LinkedHashMap<>();
            docBlock.put("type", "document");
            docBlock.put("source", docSource);
            contentBlocks.add(docBlock);

            Map<String, Object> textBlock = new LinkedHashMap<>();
            textBlock.put("type", "text");
            textBlock.put("text", promptText);
            contentBlocks.add(textBlock);

            Map<String, Object> message = new LinkedHashMap<>();
            message.put("role", "user");
            message.put("content", contentBlocks);

            Map<String, Object> body = new LinkedHashMap<>();
            body.put("model", litellmModel);
            body.put("max_tokens", 1024);
            body.put("messages", List.of(message));

            String requestBody = objectMapper.writeValueAsString(body);

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(litellmBaseUrl.stripTrailing() + "/anthropic/v1/messages"))
                    .header("x-api-key", litellmApiKey)
                    .header("anthropic-version", "2023-06-01")
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(requestBody))
                    .build();

            HttpResponse<String> response = httpClient.send(request,
                    HttpResponse.BodyHandlers.ofString());

            if (response.statusCode() != 200) {
                throw new BusinessRuleException("AI service returned status " + response.statusCode()
                        + ": " + response.body());
            }

            // Anthropic response: { "content": [{ "type": "text", "text": "..." }] }
            JsonNode root = objectMapper.readTree(response.body());
            String content = root.path("content").get(0).path("text").asText();
            content = content.replaceAll("(?s)^```[a-zA-Z]*\\s*", "").replaceAll("(?s)\\s*```$", "").strip();
            return content;

        } catch (BusinessRuleException e) {
            throw e;
        } catch (Exception e) {
            throw new BusinessRuleException("Failed to call AI service: " + e.getMessage());
        }
    }

    private AiValidationResponse parseValidationResponse(String rawJson) {
        try {
            JsonNode root = objectMapper.readTree(rawJson);

            String summary = root.path("summary").asText("Validation complete.");

            List<AiValidationResponse.ValidationItem> items = new ArrayList<>();
            root.path("items").forEach(node -> items.add(new AiValidationResponse.ValidationItem(
                    node.path("name").asText(),
                    node.path("category").asText(),
                    node.path("verdict").asText(),
                    node.path("reason").asText()
            )));

            List<AiValidationResponse.MissingItem> missing = new ArrayList<>();
            root.path("missing").forEach(node -> missing.add(new AiValidationResponse.MissingItem(
                    node.path("name").asText(),
                    node.path("reason").asText()
            )));

            String status = resolveStatus(items, missing);
            return new AiValidationResponse(status, summary, items, missing);

        } catch (Exception e) {
            String snippet = rawJson != null && rawJson.length() > 300
                    ? rawJson.substring(0, 300) : rawJson;
            return new AiValidationResponse(
                    "ERROR",
                    "Parse error: " + e.getMessage() + " | Raw: " + snippet,
                    List.of(), List.of()
            );
        }
    }

    private String resolveStatus(List<AiValidationResponse.ValidationItem> items,
                                 List<AiValidationResponse.MissingItem> missing) {
        boolean hasUnnecessary = items.stream()
                .anyMatch(i -> "UNNECESSARY".equalsIgnoreCase(i.verdict()));
        if (hasUnnecessary || !missing.isEmpty()) return "WARNINGS";
        return "OK";
    }
}
