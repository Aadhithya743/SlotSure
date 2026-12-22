package com.slotsure;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.slotsure.model.Role;
import com.slotsure.model.User;
import com.slotsure.repository.BookingRepository;
import com.slotsure.repository.UserRepository;
import com.slotsure.support.TestApiClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class AuthAndSlotIntegrationTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Autowired private TestRestTemplate restTemplate;
    @Autowired private UserRepository userRepository;
    @Autowired private BookingRepository bookingRepository;
    @Autowired private PasswordEncoder passwordEncoder;

    private TestApiClient api;
    private String adminToken;

    @BeforeEach
    void setUp() {
        api = new TestApiClient(restTemplate);
        if (!userRepository.existsByUsername("admin")) {
            userRepository.save(new User("admin", passwordEncoder.encode("admin123"), Role.ADMIN));
        }
        adminToken = api.login("admin", "admin123");
    }

    @Test
    void signupCreatesUserRoleAndRejectsDuplicatesAndInvalidInput() {
        String username = unique("user");

        ResponseEntity<String> signup = api.post("/api/auth/signup",
                Map.of("username", username, "password", "secret123"), null);
        assertThat(signup.getStatusCode().value()).isEqualTo(201);
        assertThat(signup.getBody()).contains("\"role\":\"USER\"");
        assertThat(userRepository.findByUsername(username).orElseThrow().getRole()).isEqualTo(Role.USER);
        assertThat(userRepository.findByUsername(username).orElseThrow().getPassword()).isNotEqualTo("secret123");

        assertThat(api.post("/api/auth/signup", Map.of("username", username, "password", "secret123"), null)
                .getStatusCode().value()).isEqualTo(409);
        assertThat(api.post("/api/auth/signup", Map.of("username", "x", "password", "123"), null)
                .getStatusCode().value()).isEqualTo(400);
    }

    @Test
    void loginReturnsJwtAndRejectsBadCredentials() {
        String username = unique("login");
        api.signup(username, "secret123");

        ResponseEntity<String> ok = api.post("/api/auth/login",
                Map.of("username", username, "password", "secret123"), null);
        assertThat(ok.getStatusCode().value()).isEqualTo(200);
        assertThat(api.tokenFrom(ok.getBody())).isNotBlank();

        assertThat(api.post("/api/auth/login", Map.of("username", username, "password", "wrong"), null)
                .getStatusCode().value()).isEqualTo(401);
    }

    @Test
    void authAndRoleRulesAreEnforced() {
        String userToken = api.signup(unique("viewer"), "secret123");

        assertThat(api.get("/api/slots", null).getStatusCode().value()).isEqualTo(401);
        assertThat(api.get("/api/slots", "not.a.valid.jwt").getStatusCode().value()).isEqualTo(401);
        assertThat(api.post("/api/admin/slots", Map.of(
                "name", "Should fail",
                "startTime", futureTimes().start(),
                "endTime", futureTimes().end()
        ), userToken).getStatusCode().value()).isEqualTo(403);
        assertThat(api.get("/api/admin/slots", userToken).getStatusCode().value()).isEqualTo(403);
    }

    @Test
    void adminCanCreatePatchAndDeleteSlot() throws Exception {
        var times = futureTimes();
        ResponseEntity<String> created = api.post("/api/admin/slots", Map.of(
                "name", "Interview slot",
                "description", "30 minutes",
                "startTime", times.start(),
                "endTime", times.end()
        ), adminToken);
        assertThat(created.getStatusCode().value()).isEqualTo(201);
        long slotId = MAPPER.readTree(created.getBody()).get("id").asLong();

        assertThat(api.post("/api/admin/slots", Map.of(
                "name", "Bad slot",
                "startTime", times.end(),
                "endTime", times.start()
        ), adminToken).getStatusCode().value()).isEqualTo(400);

        assertThat(api.patch("/api/admin/slots/" + slotId, Map.of("status", "CLOSED"), adminToken)
                .getStatusCode().value()).isEqualTo(200);
        assertThat(api.get("/api/slots/" + slotId, adminToken).getBody()).contains("\"status\":\"CLOSED\"");

        assertThat(api.delete("/api/admin/slots/" + slotId, adminToken).getStatusCode().value()).isEqualTo(204);
        assertThat(api.get("/api/slots/" + slotId, adminToken).getStatusCode().value()).isEqualTo(404);
    }

    @Test
    void bookCancelReopensSlotAndOnlyOwnerCanCancel() throws Exception {
        String aliceToken = api.signup(unique("alice"), "secret123");
        String bobToken = api.signup(unique("bob"), "secret123");
        long slotId = api.createSlot(adminToken, "Bookable slot", futureTimes());

        ResponseEntity<String> booked = api.post("/api/slots/" + slotId + "/book", null, aliceToken);
        assertThat(booked.getStatusCode().value()).isEqualTo(201);
        long bookingId = MAPPER.readTree(booked.getBody()).get("id").asLong();

        assertThat(api.post("/api/slots/" + slotId + "/book", null, bobToken)
                .getStatusCode().value()).isEqualTo(409);
        assertThat(api.get("/api/slots/" + slotId, bobToken).getBody()).contains("\"booked\":true");
        assertThat(api.get("/api/bookings/me", aliceToken).getBody()).contains("\"id\":" + bookingId);
        assertThat(api.delete("/api/bookings/" + bookingId, bobToken).getStatusCode().value()).isEqualTo(403);

        assertThat(api.delete("/api/bookings/" + bookingId, aliceToken).getStatusCode().value()).isEqualTo(204);
        assertThat(bookingRepository.existsBySlotId(slotId)).isFalse();

        assertThat(api.post("/api/slots/" + slotId + "/book", null, bobToken)
                .getStatusCode().value()).isEqualTo(201);
        assertThat(bookingRepository.existsBySlotId(slotId)).isTrue();
    }

    private static String unique(String prefix) {
        return prefix + UUID.randomUUID().toString().substring(0, 8);
    }

    private static TestApiClient.InstantPair futureTimes() {
        Instant start = Instant.now().plus(1, ChronoUnit.HOURS).truncatedTo(ChronoUnit.SECONDS);
        return new TestApiClient.InstantPair(start.toString(), start.plus(30, ChronoUnit.MINUTES).toString());
    }
}
