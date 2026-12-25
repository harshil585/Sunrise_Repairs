package com.sunriserepairs;

import static org.assertj.core.api.Assertions.assertThat;

import com.sunriserepairs.dto.BookingResponse;
import com.sunriserepairs.dto.CreateBookingRequest;
import com.sunriserepairs.entity.BookingStatus;
import com.sunriserepairs.repository.BookingRepository;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class BookingConcurrencyIntegrationTest {

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private BookingRepository bookingRepository;

    private LocalDate futureDate;

    @BeforeEach
    void setUp() {
        bookingRepository.deleteAll();
        futureDate = LocalDate.now().plusDays(2);
    }

    @Test
    void shouldAllowOnlyOneBookingOutOf20SimultaneousRequestsForSameSlot() throws Exception {
        int threadCount = 20;
        LocalTime targetTime = LocalTime.of(10, 0);
        String dateStr = futureDate.toString();
        String timeStr = "10:00";

        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        CountDownLatch readyLatch = new CountDownLatch(threadCount);
        CountDownLatch startLatch = new CountDownLatch(1);
        List<Callable<Integer>> tasks = new ArrayList<>();

        for (int i = 0; i < threadCount; i++) {
            final int index = i;
            tasks.add(() -> {
                CreateBookingRequest request = new CreateBookingRequest(
                        dateStr,
                        timeStr,
                        "AC",
                        "Customer " + index,
                        String.format("98765432%02d", index),
                        "concurrent-key-" + index
                );
                readyLatch.countDown();
                startLatch.await();

                ResponseEntity<String> response = restTemplate.postForEntity(
                        "/api/bookings", request, String.class
                );
                return response.getStatusCode().value();
            });
        }

        List<Future<Integer>> futures = new ArrayList<>();
        for (Callable<Integer> task : tasks) {
            futures.add(executor.submit(task));
        }

        assertThat(readyLatch.await(10, TimeUnit.SECONDS)).isTrue();
        startLatch.countDown();

        List<Integer> statusCodes = new ArrayList<>();
        for (Future<Integer> future : futures) {
            statusCodes.add(future.get(30, TimeUnit.SECONDS));
        }
        executor.shutdown();
        assertThat(executor.awaitTermination(10, TimeUnit.SECONDS)).isTrue();

        long createdCount = statusCodes.stream().filter(code -> code == HttpStatus.CREATED.value()).count();
        long conflictCount = statusCodes.stream().filter(code -> code == HttpStatus.CONFLICT.value()).count();

        assertThat(statusCodes).hasSize(threadCount);
        assertThat(createdCount)
                .as("Expected exactly 1 HTTP 201 Created, got statuses: %s", statusCodes)
                .isEqualTo(1);
        assertThat(conflictCount)
                .as("Expected 19 HTTP 409 Conflict, got statuses: %s", statusCodes)
                .isEqualTo(19);

        long activeBookingsInDb = bookingRepository.countByBookingDateAndSlotTimeAndStatus(
                futureDate, targetTime, BookingStatus.CONFIRMED
        );
        assertThat(activeBookingsInDb).isEqualTo(1);
    }

    @Test
    void shouldHandleConcurrentRetriesWithSameIdempotencyKeyCleanly() throws Exception {
        int threadCount = 10;
        String dateStr = futureDate.toString();
        String timeStr = "15:00";

        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        CountDownLatch readyLatch = new CountDownLatch(threadCount);
        CountDownLatch startLatch = new CountDownLatch(1);
        List<Callable<ResponseEntity<BookingResponse>>> tasks = new ArrayList<>();

        for (int i = 0; i < threadCount; i++) {
            tasks.add(() -> {
                CreateBookingRequest request = new CreateBookingRequest(
                        dateStr,
                        timeStr,
                        "FRIDGE",
                        "Retry Customer",
                        "9876543299",
                        "same-concurrent-key"
                );
                readyLatch.countDown();
                startLatch.await();
                return restTemplate.postForEntity("/api/bookings", request, BookingResponse.class);
            });
        }

        List<Future<ResponseEntity<BookingResponse>>> futures = new ArrayList<>();
        for (Callable<ResponseEntity<BookingResponse>> task : tasks) {
            futures.add(executor.submit(task));
        }

        assertThat(readyLatch.await(10, TimeUnit.SECONDS)).isTrue();
        startLatch.countDown();

        List<ResponseEntity<BookingResponse>> responses = new ArrayList<>();
        for (Future<ResponseEntity<BookingResponse>> future : futures) {
            responses.add(future.get(30, TimeUnit.SECONDS));
        }
        executor.shutdown();
        assertThat(executor.awaitTermination(10, TimeUnit.SECONDS)).isTrue();

        long createdCount = responses.stream()
                .filter(r -> r.getStatusCode() == HttpStatus.CREATED)
                .count();
        long okReplayCount = responses.stream()
                .filter(r -> r.getStatusCode() == HttpStatus.OK)
                .count();

        assertThat(createdCount).isEqualTo(1);
        assertThat(okReplayCount).isEqualTo(threadCount - 1);

        List<Long> bookingIds = responses.stream()
                .map(r -> r.getBody().bookingId())
                .distinct()
                .toList();
        assertThat(bookingIds).hasSize(1);
    }
}
