package com.slotsure;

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
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Load / concurrency test: many different users try to book the same slot at the
 * exact same instant. Exactly ONE request must succeed and all others must get 409.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ConcurrentBookingTest {

    private static final int USERS = 20;
    private static final int ROUNDS = 5;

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
    void exactlyOneBookingSucceedsUnderSimultaneousRequests() throws Exception {
        List<String> tokens = new ArrayList<>();
        for (int i = 0; i < USERS; i++) {
            tokens.add(api.signup("racer" + UUID.randomUUID().toString().substring(0, 8), "secret123"));
        }

        ExecutorService executor = Executors.newFixedThreadPool(USERS);
        try {
            for (int round = 1; round <= ROUNDS; round++) {
                long slotId = api.createSlot(adminToken, "Race slot " + round, futureTimes(round));
                CountDownLatch ready = new CountDownLatch(USERS);
                CountDownLatch start = new CountDownLatch(1);
                List<Future<Integer>> futures = new ArrayList<>();

                for (String token : tokens) {
                    futures.add(executor.submit(() -> {
                        ready.countDown();
                        start.await();
                        ResponseEntity<String> response = api.post(
                                "/api/slots/" + slotId + "/book", null, token);
                        return response.getStatusCode().value();
                    }));
                }

                assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
                start.countDown();

                int created = 0;
                int conflicts = 0;
                int unexpected = 0;
                for (Future<Integer> future : futures) {
                    int status = future.get(30, TimeUnit.SECONDS);
                    if (status == 201) created++;
                    else if (status == 409) conflicts++;
                    else unexpected++;
                }

                assertThat(created).as("round %d: exactly one booking must succeed", round).isEqualTo(1);
                assertThat(conflicts).as("round %d: all others must get 409", round).isEqualTo(USERS - 1);
                assertThat(unexpected).as("round %d: no unexpected errors", round).isZero();
                assertThat(bookingRepository.findBySlotId(slotId)).isPresent();
            }
        } finally {
            executor.shutdownNow();
        }
    }

    private static TestApiClient.InstantPair futureTimes(int roundOffsetHours) {
        Instant start = Instant.now().plus(2 + roundOffsetHours, ChronoUnit.HOURS)
                .truncatedTo(ChronoUnit.SECONDS);
        return new TestApiClient.InstantPair(start.toString(), start.plus(30, ChronoUnit.MINUTES).toString());
    }
}
