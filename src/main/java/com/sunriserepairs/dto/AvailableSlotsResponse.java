package com.sunriserepairs.dto;

import java.util.List;

public record AvailableSlotsResponse(
        String date,
        List<String> availableSlots
) {
}
