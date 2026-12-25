package com.sunriserepairs.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CreateBookingRequest(
        @NotBlank(message = "date is required (expected YYYY-MM-DD)")
        String date,

        @NotBlank(message = "time is required (expected HH:mm)")
        String time,

        @NotBlank(message = "service is required")
        String service,

        @NotBlank(message = "customerName is required")
        @Size(max = 100, message = "customerName must not exceed 100 characters")
        String customerName,

        @NotBlank(message = "phone is required")
        String phone,

        @NotBlank(message = "idempotencyKey is required")
        @Size(max = 128, message = "idempotencyKey must not exceed 128 characters")
        String idempotencyKey
) {
}
