package com.slotsure.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import java.util.Map;

public class TestApiClient {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private final TestRestTemplate rest;

    public TestApiClient(TestRestTemplate rest) {
        this.rest = rest;
    }

    public ResponseEntity<String> get(String path, String token) {
        return exchange(HttpMethod.GET, path, null, token);
    }

    public ResponseEntity<String> post(String path, Object body, String token) {
        return exchange(HttpMethod.POST, path, body, token);
    }

    public ResponseEntity<String> patch(String path, Object body, String token) {
        return exchange(HttpMethod.PATCH, path, body, token);
    }

    public ResponseEntity<String> delete(String path, String token) {
        return exchange(HttpMethod.DELETE, path, null, token);
    }

    public String signup(String username, String password) {
        ResponseEntity<String> res = post("/api/auth/signup", Map.of("username", username, "password", password), null);
        if (res.getStatusCode().value() != 201) {
            throw new IllegalStateException("Signup failed: " + res);
        }
        return tokenFrom(res.getBody());
    }

    public String login(String username, String password) {
        ResponseEntity<String> res = post("/api/auth/login", Map.of("username", username, "password", password), null);
        if (res.getStatusCode().value() != 200) {
            throw new IllegalStateException("Login failed: " + res);
        }
        return tokenFrom(res.getBody());
    }

    public long createSlot(String adminToken, String name, InstantPair times) {
        ResponseEntity<String> res = post("/api/admin/slots", Map.of(
                "name", name,
                "description", "test slot",
                "startTime", times.start(),
                "endTime", times.end()
        ), adminToken);
        if (res.getStatusCode().value() != 201) {
            throw new IllegalStateException("Create slot failed: " + res);
        }
        try {
            JsonNode json = MAPPER.readTree(res.getBody());
            return json.get("id").asLong();
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }

    public String tokenFrom(String body) {
        try {
            return MAPPER.readTree(body).get("token").asText();
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }

    private ResponseEntity<String> exchange(HttpMethod method, String path, Object body, String token) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (token != null) {
            headers.setBearerAuth(token);
        }
        String json = null;
        if (body != null) {
            try {
                json = MAPPER.writeValueAsString(body);
            } catch (Exception ex) {
                throw new IllegalStateException(ex);
            }
        }
        return rest.exchange(path, method, new HttpEntity<>(json, headers), String.class);
    }

    public record InstantPair(String start, String end) {
    }
}
