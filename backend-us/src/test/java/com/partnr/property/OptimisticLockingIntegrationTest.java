package com.partnr.property;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.*;
import org.springframework.test.context.ActiveProfiles;

import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Integration test for concurrent property updates.
 * Simulates race conditions to validate req-optimistic-locking.
 *
 * NOTE: Requires running backend with actual DB (use docker-compose for full test).
 *       For unit testing, see @WebMvcTest variants.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class OptimisticLockingIntegrationTest {

    @LocalServerPort
    private int port;

    @Autowired
    private TestRestTemplate restTemplate;

    /**
     * req-optimistic-locking: Simulates two concurrent PUT requests
     * to the same property with the same version number.
     * Exactly one must succeed (200) and the other must fail (409).
     */
    @Test
    void concurrentUpdates_onlyOneSucceeds() throws InterruptedException {
        String baseUrl = "http://localhost:" + port;
        Long propertyId = 1L;

        // Get current version first
        String region = System.getenv("REGION") != null ? System.getenv("REGION") : "us";

        // Prepare two concurrent requests with the same version
        int currentVersion = 1; // assume freshly seeded
        String requestBody = String.format("{\"price\": 999999.00, \"version\": %d}", currentVersion);

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        HttpEntity<String> requestEntity = new HttpEntity<>(requestBody, headers);

        String url = baseUrl + "/" + region + "/properties/" + propertyId;

        AtomicInteger successCount = new AtomicInteger(0);
        AtomicInteger conflictCount = new AtomicInteger(0);
        AtomicInteger errorCount = new AtomicInteger(0);

        int threadCount = 5;
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        CountDownLatch latch = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(threadCount);

        for (int i = 0; i < threadCount; i++) {
            final int threadIndex = i;
            executor.submit(() -> {
                try {
                    latch.await(); // All threads start simultaneously
                    HttpHeaders threadHeaders = new HttpHeaders();
                    threadHeaders.setContentType(MediaType.APPLICATION_JSON);
                    threadHeaders.set("X-Request-ID", UUID.randomUUID().toString());
                    HttpEntity<String> entity = new HttpEntity<>(requestBody, threadHeaders);

                    ResponseEntity<String> response = restTemplate.exchange(
                            url, HttpMethod.PUT, entity, String.class);

                    if (response.getStatusCode() == HttpStatus.OK) {
                        successCount.incrementAndGet();
                    } else if (response.getStatusCode() == HttpStatus.CONFLICT) {
                        conflictCount.incrementAndGet();
                    } else {
                        errorCount.incrementAndGet();
                    }
                } catch (Exception e) {
                    errorCount.incrementAndGet();
                } finally {
                    done.countDown();
                }
            });
        }

        latch.countDown(); // Release all threads
        done.await(30, TimeUnit.SECONDS);
        executor.shutdown();

        System.out.println("Concurrent test results:");
        System.out.println("  Success (200): " + successCount.get());
        System.out.println("  Conflict (409): " + conflictCount.get());
        System.out.println("  Error: " + errorCount.get());

        // Exactly one should succeed
        assertThat(successCount.get()).isEqualTo(1);
        // The rest should be 409 conflicts
        assertThat(conflictCount.get()).isEqualTo(threadCount - 1);
        assertThat(errorCount.get()).isZero();
    }

    /**
     * req-idempotency: Same X-Request-ID sent twice should return 422 on second attempt.
     */
    @Test
    void duplicateRequestId_returns422() {
        String baseUrl = "http://localhost:" + port;
        String region = System.getenv("REGION") != null ? System.getenv("REGION") : "us";
        String requestId = UUID.randomUUID().toString();
        Long propertyId = 4L;

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("X-Request-ID", requestId);
        String body = "{\"price\": 300000.00, \"version\": 1}";
        HttpEntity<String> entity = new HttpEntity<>(body, headers);

        String url = baseUrl + "/" + region + "/properties/" + propertyId;

        // First request - should succeed
        ResponseEntity<String> first = restTemplate.exchange(url, HttpMethod.PUT, entity, String.class);
        assertThat(first.getStatusCode()).isEqualTo(HttpStatus.OK);

        // Second request with same X-Request-ID - should return 422
        ResponseEntity<String> second = restTemplate.exchange(url, HttpMethod.PUT, entity, String.class);
        assertThat(second.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(second.getBody()).contains("Duplicate request");
    }

    /**
     * req-health: Health endpoints respond 200.
     */
    @Test
    void healthEndpoint_returns200() {
        String region = System.getenv("REGION") != null ? System.getenv("REGION") : "us";
        String url = "http://localhost:" + port + "/" + region + "/health";
        ResponseEntity<String> response = restTemplate.getForEntity(url, String.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).contains("UP");
    }
}
