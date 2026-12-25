package com.sunriserepairs.repository;

import com.sunriserepairs.entity.Booking;
import com.sunriserepairs.entity.BookingStatus;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BookingRepository extends JpaRepository<Booking, Long> {

    Optional<Booking> findByIdempotencyKey(String idempotencyKey);

    List<Booking> findByBookingDateAndStatus(LocalDate bookingDate, BookingStatus status);

    long countByBookingDateAndSlotTimeAndStatus(
            LocalDate bookingDate,
            LocalTime slotTime,
            BookingStatus status
    );
}
