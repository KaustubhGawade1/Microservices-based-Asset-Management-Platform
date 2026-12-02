package com.microservice.mcp_service.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.stream.Collectors;

@Service
public class McpToolService {

    private final RestClient assetRestClient;
    private final ObjectMapper objectMapper;

    public McpToolService(RestClient assetRestClient, ObjectMapper objectMapper) {
        this.assetRestClient = assetRestClient;
        this.objectMapper = objectMapper;
    }

    public List<Map<String, Object>> tools() {
        return List.of(
                tool("search_assets", "Search assets by filename or metadata.",
                        Map.of("query", Map.of("type", "string", "description", "Search text"))),
                tool("list_public_assets", "List assets marked as public.", Map.of())
        );
    }

    public Map<String, Object> call(String name, Map<String, Object> arguments) {
        if (!"search_assets".equals(name) && !"list_public_assets".equals(name)) {
            throw new UnknownToolException(name);
        }

        List<Map<String, Object>> assets = assetRestClient.get()
                .uri("/api/public/asset")
                .retrieve()
                .body(new org.springframework.core.ParameterizedTypeReference<>() {});

        if (assets == null) {
            assets = List.of();
        }

        if ("search_assets".equals(name)) {
            String query = String.valueOf(arguments.getOrDefault("query", "")).toLowerCase(Locale.ROOT);
            assets = assets.stream()
                    .filter(asset -> String.valueOf(asset.getOrDefault("filename", ""))
                            .toLowerCase(Locale.ROOT).contains(query))
                    .collect(Collectors.toList());
        }

        String result;
        try {
            result = objectMapper.writeValueAsString(assets);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Could not serialize public asset results", exception);
        }

        return Map.of(
                "content", List.of(Map.of("type", "text", "text", result)),
                "isError", false
        );
    }

    private Map<String, Object> tool(String name, String description, Map<String, Object> properties) {
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "object");
        schema.put("properties", properties);

        Map<String, Object> tool = new LinkedHashMap<>();
        tool.put("name", name);
        tool.put("description", description);
        tool.put("inputSchema", schema);
        return tool;
    }

    public static class UnknownToolException extends RuntimeException {
        public UnknownToolException(String name) {
            super("Unknown MCP tool: " + name);
        }
    }
}
