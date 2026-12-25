package com.sunriserepairs;

import static org.assertj.core.api.Assertions.assertThat;

import com.sunriserepairs.dto.AvailableSlotsResponse;
import com.sunriserepairs.dto.BookingResponse;
import com.sunriserepairs.dto.CreateBookingRequest;
import com.sunriserepairs.dto.ErrorResponse;
import com.sunriserepairs.entity.BookingStatus;
import com.sunriserepairs.repository.BookingRepository;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class BookingApiIntegrationTest {

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private BookingRepository bookingRepository;

    private String futureDate;

    @BeforeEach
    void setUp() {
        bookingRepository.deleteAll();
        futureDate = LocalDate.now().plusDays(1).toString();
    }

    @Test
    void shouldBookAvailableSlotSuccessfully() {
        CreateBookingRequest request = new CreateBookingRequest(
                futureDate, "10:00", "AC", "Rahul Sharma", "9876543210", "key-book-1"
        );

        ResponseEntity<BookingResponse> response = restTemplate.postForEntity(
                "/api/bookings", request, BookingResponse.class
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().bookingId()).isNotNull();
        assertThat(response.getBody().date()).isEqualTo(futureDate);
        assertThat(response.getBody().time()).isEqualTo("10:00");
        assertThat(response.getBody().service()).isEqualTo("AC");
        assertThat(response.getBody().customerName()).isEqualTo("Rahul Sharma");
        assertThat(response.getBody().phone()).isEqualTo("9876543210");
        assertThat(response.getBody().status()).isEqualTo("CONFIRMED");
        assertThat(response.getBody().idempotencyKey()).isEqualTo("key-book-1");
    }

    @Test
    void shouldListSlotsAndExcludeBookedSlot() {
        CreateBookingRequest request = new CreateBookingRequest(
                futureDate, "10:00", "FRIDGE", "Priya Kulkarni", "9876543211", "key-list-1"
        );
        ResponseEntity<BookingResponse> bookResponse = restTemplate.postForEntity(
                "/api/bookings", request, BookingResponse.class
        );
        assertThat(bookResponse.getStatusCode()).isEqualTo(HttpStatus.CREATED);

        ResponseEntity<AvailableSlotsResponse> slotsResponse = restTemplate.getForEntity(
                "/api/slots?date=" + futureDate, AvailableSlotsResponse.class
        );

        assertThat(slotsResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(slotsResponse.getBody()).isNotNull();
        assertThat(slotsResponse.getBody().date()).isEqualTo(futureDate);
        assertThat(slotsResponse.getBody().availableSlots())
                .containsExactly("09:00", "11:00", "12:00", "14:00", "15:00", "16:00", "17:00")
                .doesNotContain("10:00");
    }

    @Test
    void shouldCancelBookingAndMakeSlotAvailableAgainWithoutDeletingRecord() {
        CreateBookingRequest firstRequest = new CreateBookingRequest(
                futureDate, "14:00", "WASHING_MACHINE", "Amit Joshi", "9876543212", "key-cancel-1"
        );
        ResponseEntity<BookingResponse> created = restTemplate.postForEntity(
                "/api/bookings", firstRequest, BookingResponse.class
        );
        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        Long bookingId = created.getBody().bookingId();

        ResponseEntity<BookingResponse> cancelled = restTemplate.exchange(
                "/api/bookings/" + bookingId, HttpMethod.DELETE, null, BookingResponse.class
        );
        assertThat(cancelled.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(cancelled.getBody()).isNotNull();
        assertThat(cancelled.getBody().status()).isEqualTo("CANCELLED");

        // Record still exists in DB (soft cancel, not physical delete)
        assertThat(bookingRepository.findById(bookingId)).isPresent();
        assertThat(bookingRepository.findById(bookingId).get().getStatus())
                .isEqualTo(BookingStatus.CANCELLED);

        // Slot appears in available slots again
        ResponseEntity<AvailableSlotsResponse> slotsResponse = restTemplate.getForEntity(
                "/api/slots?date=" + futureDate, AvailableSlotsResponse.class
        );
        assertThat(slotsResponse.getBody().availableSlots()).contains("14:00");

        // Repeated cancellation returns 200 OK idempotently
        ResponseEntity<BookingResponse> repeatedCancel = restTemplate.exchange(
                "/api/bookings/" + bookingId, HttpMethod.DELETE, null, BookingResponse.class
        );
        assertThat(repeatedCancel.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(repeatedCancel.getBody().status()).isEqualTo("CANCELLED");

        // Another customer can now book the freed slot
        CreateBookingRequest rebookRequest = new CreateBookingRequest(
                futureDate, "14:00", "GEYSER", "Sneha Patil", "9876543213", "key-cancel-2"
        );
        ResponseEntity<BookingResponse> rebooked = restTemplate.postForEntity(
                "/api/bookings", rebookRequest, BookingResponse.class
        );
        assertThat(rebooked.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(rebooked.getBody().bookingId()).isNotEqualTo(bookingId);
    }

    @Test
    void shouldReturn404WhenCancellingNonexistentBooking() {
        ResponseEntity<ErrorResponse> response = restTemplate.exchange(
                "/api/bookings/999999", HttpMethod.DELETE, null, ErrorResponse.class
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().status()).isEqualTo(404);
        assertThat(response.getBody().error()).isEqualTo("Not Found");
    }

    @Test
    void shouldRejectInvalidInputs() {
        String pastDate = LocalDate.now().minusDays(1).toString();
        List<CreateBookingRequest> invalidRequests = List.of(
                new CreateBookingRequest(futureDate, "10:00", "TV", "Test Customer", "9876543210", "k1"),
                new CreateBookingRequest("2026-02-30", "10:00", "AC", "Test Customer", "9876543210", "k2"),
                new CreateBookingRequest("not-a-date", "10:00", "AC", "Test Customer", "9876543210", "k3"),
                new CreateBookingRequest(pastDate, "10:00", "AC", "Test Customer", "9876543210", "k4"),
                new CreateBookingRequest(futureDate, "13:00", "AC", "Test Customer", "9876543210", "k5"),
                new CreateBookingRequest(futureDate, "25:99", "AC", "Test Customer", "9876543210", "k6"),
                new CreateBookingRequest(futureDate, "10:00", "AC", "A", "9876543210", "k7"),
                new CreateBookingRequest(futureDate, "10:00", "AC", "   ", "9876543210", "k8"),
                new CreateBookingRequest(futureDate, "10:00", "AC", "Test Customer", "12345", "k9"),
                new CreateBookingRequest(futureDate, "10:00", "AC", "Test Customer", "abcdefghij", "k10"),
                new CreateBookingRequest(futureDate, "10:00", "AC", "Test Customer", "9876543210", " ")
        );

        for (CreateBookingRequest invalidRequest : invalidRequests) {
            ResponseEntity<ErrorResponse> response = restTemplate.postForEntity(
                    "/api/bookings", invalidRequest, ErrorResponse.class
            );
            assertThat(response.getStatusCode())
                    .as("Expected 400 for request %s", invalidRequest)
                    .isEqualTo(HttpStatus.BAD_REQUEST);
            assertThat(response.getBody()).isNotNull();
            assertThat(response.getBody().status()).isEqualTo(400);
            assertThat(response.getBody().message()).isNotBlank();
        }

        // Invalid date on GET /api/slots
        ResponseEntity<ErrorResponse> badSlotDate = restTemplate.getForEntity(
                "/api/slots?date=invalid", ErrorResponse.class
        );
        assertThat(badSlotDate.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void shouldReturnSameBookingIdForSameIdempotencyKeyAndSameRequest() {
        CreateBookingRequest request = new CreateBookingRequest(
                futureDate, "11:00", "GEYSER", "Vikram Deshmukh", "9876543214", "key-idem-1"
        );

        ResponseEntity<BookingResponse> first = restTemplate.postForEntity(
                "/api/bookings", request, BookingResponse.class
        );
        ResponseEntity<BookingResponse> second = restTemplate.postForEntity(
                "/api/bookings", request, BookingResponse.class
        );

        assertThat(first.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(second.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(second.getBody()).isNotNull();
        assertThat(second.getBody().bookingId()).isEqualTo(first.getBody().bookingId());
        assertThat(bookingRepository.countByBookingDateAndSlotTimeAndStatus(
                LocalDate.parse(futureDate), LocalTime.of(11, 0), BookingStatus.CONFIRMED
        )).isEqualTo(1);
    }

    @Test
    void shouldReturn409WhenReusingIdempotencyKeyWithDifferentDetails() {
        CreateBookingRequest first = new CreateBookingRequest(
                futureDate, "12:00", "AC", "Neha Nair", "9876543215", "key-conflict-reuse"
        );
        ResponseEntity<BookingResponse> created = restTemplate.postForEntity(
                "/api/bookings", first, BookingResponse.class
        );
        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.CREATED);

        CreateBookingRequest differentDetails = new CreateBookingRequest(
                futureDate, "15:00", "FRIDGE", "Neha Nair", "9876543215", "key-conflict-reuse"
        );
        ResponseEntity<ErrorResponse> conflict = restTemplate.postForEntity(
                "/api/bookings", differentDetails, ErrorResponse.class
        );

        assertThat(conflict.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(conflict.getBody()).isNotNull();
        assertThat(conflict.getBody().status()).isEqualTo(409);
    }

    @Test
    void shouldReturn409WhenDifferentIdempotencyKeysBookSameSlot() {
        CreateBookingRequest first = new CreateBookingRequest(
                futureDate, "16:00", "FRIDGE", "Customer One", "9876543216", "key-slot-1"
        );
        CreateBookingRequest second = new CreateBookingRequest(
                futureDate, "16:00", "AC", "Customer Two", "9876543217", "key-slot-2"
        );

        ResponseEntity<BookingResponse> firstResponse = restTemplate.postForEntity(
                "/api/bookings", first, BookingResponse.class
        );
        ResponseEntity<ErrorResponse> secondResponse = restTemplate.postForEntity(
                "/api/bookings", second, ErrorResponse.class
        );

        assertThat(firstResponse.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(secondResponse.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(secondResponse.getBody()).isNotNull();
        assertThat(secondResponse.getBody().status()).isEqualTo(409);
    }
}
