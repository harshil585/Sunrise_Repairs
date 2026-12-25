package com.sunriserepairs.dto;

import com.sunriserepairs.entity.Booking;
import java.time.format.DateTimeFormatter;

public record BookingResponse(
        Long bookingId,
        String date,
        String time,
        String service,
        String customerName,
        String phone,
        String status,
        String idempotencyKey,
        String createdAt
) {
    private static final DateTimeFormatter TIME_FORMATTER = DateTimeFormatter.ofPattern("HH:mm");

    public static BookingResponse from(Booking booking) {
        return new BookingResponse(
                booking.getId(),
                booking.getBookingDate().toString(),
                booking.getSlotTime().format(TIME_FORMATTER),
                booking.getService().name(),
                booking.getCustomerName(),
                booking.getPhone(),
                booking.getStatus().name(),
                booking.getIdempotencyKey(),
                booking.getCreatedAt().toString()
        );
    }
}
