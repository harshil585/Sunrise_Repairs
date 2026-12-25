package com.sunriserepairs.controller;

import com.sunriserepairs.dto.AvailableSlotsResponse;
import com.sunriserepairs.service.BookingService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/slots")
public class SlotController {

    private final BookingService bookingService;

    public SlotController(BookingService bookingService) {
        this.bookingService = bookingService;
    }

    @GetMapping
    public ResponseEntity<AvailableSlotsResponse> getAvailableSlots(@RequestParam("date") String date) {
        return ResponseEntity.ok(bookingService.getAvailableSlots(date));
    }
}
