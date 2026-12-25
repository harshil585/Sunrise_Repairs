package com.sunriserepairs.config;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.stream.Collectors;

public final class SlotSchedule {

    private static final DateTimeFormatter TIME_FORMATTER = DateTimeFormatter.ofPattern("HH:mm");

    private static final List<LocalTime> DAILY_SLOTS = List.of(
            LocalTime.of(9, 0),
            LocalTime.of(10, 0),
            LocalTime.of(11, 0),
            LocalTime.of(12, 0),
            LocalTime.of(14, 0),
            LocalTime.of(15, 0),
            LocalTime.of(16, 0),
            LocalTime.of(17, 0)
    );

    private SlotSchedule() {
    }

    public static List<LocalTime> getDailySlots() {
        return DAILY_SLOTS;
    }

    public static boolean isValidSlot(LocalTime time) {
        return DAILY_SLOTS.contains(time);
    }

    public static String supportedSlotsText() {
        return DAILY_SLOTS.stream()
                .map(t -> t.format(TIME_FORMATTER))
                .collect(Collectors.joining(", "));
    }
}
