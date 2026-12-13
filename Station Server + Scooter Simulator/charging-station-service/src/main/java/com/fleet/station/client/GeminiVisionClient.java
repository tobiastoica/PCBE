package com.fleet.station.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fleet.station.client.dto.ParkingComplianceResult;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.Base64;
import java.util.List;
import java.util.Map;

@Slf4j
@Component
public class GeminiVisionClient {

    private static final String INSPECTION_PROMPT = """
            You are an automated municipal micro-mobility parking compliance inspector.
            Analyze the provided photograph of an electric scooter parked on an urban sidewalk or public space.

            Verify the following safety and municipal criteria strictly:
            1. Is the scooter standing upright on its kickstand? (Reject if tipped over or lying on the ground).
            2. Does the parked scooter obstruct pedestrian walkways, tactile paving, wheelchair curb ramps, doors, or fire hydrants?
            3. Is the scooter parked within designated painted bays or in a non-obstructive street corner area?

            Respond strictly in valid JSON matching this schema:
            {
              "compliant": boolean,
              "violationType": "SIDEWALK_OBSTRUCTION" | "WHEELCHAIR_RAMP_BLOCKED" | "TIPPED_OVER" | "FIRE_HYDRANT_BLOCKED" | "NONE",
              "confidence": number between 0.0 and 1.0,
              "reasoning": string
            }
            """;

    private final String apiKey;
    private final boolean mockEnabled;
    private final ObjectMapper objectMapper;
    private final RestClient restClient;

    public GeminiVisionClient(
            @Value("${gemini.api-key:}") String apiKey,
            @Value("${gemini.mock-enabled:true}") boolean mockEnabled,
            ObjectMapper objectMapper
    ) {
        this.apiKey = apiKey;
        this.mockEnabled = mockEnabled;
        this.objectMapper = objectMapper;
        this.restClient = RestClient.builder().build();
    }

    public ParkingComplianceResult inspectParking(byte[] imageBytes, String mimeType, String filename) {
        // 1. Mock fallback mode for local testing and offline execution
        if (mockEnabled || apiKey == null || apiKey.isBlank()) {
            return runMockInspection(filename);
        }

        // 2. Production invocation of Gemini Flash Vision API
        try {
            if (imageBytes == null || imageBytes.length == 0) {
                return ParkingComplianceResult.builder()
                        .compliant(false)
                        .violationType("SIDEWALK_OBSTRUCTION")
                        .confidence(1.0)
                        .reasoning("No parking verification photograph provided.")
                        .build();
            }

            String base64Image = Base64.getEncoder().encodeToString(imageBytes);
            String effectiveMime = (mimeType != null && !mimeType.isBlank()) ? mimeType : "image/jpeg";

            Map<String, Object> requestBody = Map.of(
                    "contents", List.of(
                            Map.of("parts", List.of(
                                    Map.of("text", INSPECTION_PROMPT),
                                    Map.of("inline_data", Map.of(
                                            "mime_type", effectiveMime,
                                            "data", base64Image
                                    ))
                            ))
                    ),
                    "generationConfig", Map.of(
                            "response_mime_type", "application/json"
                    )
            );

            String url = "https://generativelanguage.googleapis.com/v1beta/models/gemini-1.5-flash:generateContent?key=" + apiKey;

            String responseBody = restClient.post()
                    .uri(url)
                    .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                    .body(requestBody)
                    .retrieve()
                    .body(String.class);

            JsonNode root = objectMapper.readTree(responseBody);
            String rawJsonText = root.path("candidates").get(0).path("content").path("parts").get(0).path("text").asText();

            return objectMapper.readValue(rawJsonText, ParkingComplianceResult.class);

        } catch (Exception e) {
            log.warn("Gemini Flash Vision inspection encountered an error, falling back to graceful degradation: {}", e.getMessage());
            return ParkingComplianceResult.builder()
                    .compliant(true)
                    .violationType("NONE")
                    .confidence(0.5)
                    .reasoning("Inspection service unavailable; default grace policy applied.")
                    .build();
        }
    }

    private ParkingComplianceResult runMockInspection(String filename) {
        String lowerName = filename != null ? filename.toLowerCase() : "";

        if (lowerName.contains("violation") || lowerName.contains("ramp") || lowerName.contains("blocked")) {
            return ParkingComplianceResult.builder()
                    .compliant(false)
                    .violationType("WHEELCHAIR_RAMP_BLOCKED")
                    .confidence(0.94)
                    .reasoning("Scooter is parked horizontally obstructing a pedestrian wheelchair ramp.")
                    .build();
        }

        if (lowerName.contains("tipped") || lowerName.contains("fallen")) {
            return ParkingComplianceResult.builder()
                    .compliant(false)
                    .violationType("TIPPED_OVER")
                    .confidence(0.92)
                    .reasoning("Scooter is lying horizontally on the sidewalk rather than upright on its kickstand.")
                    .build();
        }

        return ParkingComplianceResult.builder()
                .compliant(true)
                .violationType("NONE")
                .confidence(0.96)
                .reasoning("Scooter is safely parked upright on its kickstand, clear of walkways.")
                .build();
    }
}
