package com.sunriserepairs.service;

import com.sunriserepairs.config.SlotSchedule;
import com.sunriserepairs.dto.AvailableSlotsResponse;
import com.sunriserepairs.dto.BookingResponse;
import com.sunriserepairs.dto.CreateBookingRequest;
import com.sunriserepairs.entity.Booking;
import com.sunriserepairs.entity.BookingStatus;
import com.sunriserepairs.entity.ServiceType;
import com.sunriserepairs.exception.BadRequestException;
import com.sunriserepairs.exception.ConflictException;
import com.sunriserepairs.exception.NotFoundException;
import com.sunriserepairs.repository.BookingRepository;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.sqlite.SQLiteErrorCode;
import org.sqlite.SQLiteException;

@Service
public class BookingService {

    private static final DateTimeFormatter DATE_FORMATTER = DateTimeFormatter.ofPattern("uuuu-MM-dd")
            .withResolverStyle(ResolverStyle.STRICT);
    private static final DateTimeFormatter TIME_FORMATTER = DateTimeFormatter.ofPattern("HH:mm")
            .withResolverStyle(ResolverStyle.STRICT);
    private static final Pattern PHONE_PATTERN = Pattern.compile("^\\d{10}$");

    private final BookingRepository bookingRepository;
    private final TransactionTemplate transactionTemplate;

    public BookingService(BookingRepository bookingRepository, TransactionTemplate transactionTemplate) {
        this.bookingRepository = bookingRepository;
        this.transactionTemplate = transactionTemplate;
    }

    public record BookingResult(BookingResponse booking, boolean created) {
    }

    @Transactional(readOnly = true)
    public AvailableSlotsResponse getAvailableSlots(String rawDate) {
        LocalDate date = parseDate(rawDate);

        Set<LocalTime> bookedTimes = bookingRepository
                .findByBookingDateAndStatus(date, BookingStatus.CONFIRMED)
                .stream()
                .map(Booking::getSlotTime)
                .collect(Collectors.toSet());

        List<String> availableSlots = SlotSchedule.getDailySlots().stream()
                .filter(slot -> !bookedTimes.contains(slot))
                .map(slot -> slot.format(TIME_FORMATTER))
                .toList();

        return new AvailableSlotsResponse(date.toString(), availableSlots);
    }

    public BookingResult createBooking(CreateBookingRequest request) {
        LocalDate bookingDate = parseDate(request.date());
        if (bookingDate.isBefore(LocalDate.now())) {
            throw new BadRequestException("Booking date cannot be in the past");
        }

        LocalTime slotTime = parseSlotTime(request.time());
        ServiceType serviceType = parseService(request.service());
        String customerName = validateCustomerName(request.customerName());
        String phone = validatePhone(request.phone());
        String idempotencyKey = validateIdempotencyKey(request.idempotencyKey());

        LocalDateTime now = LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS);
        Booking newBooking = new Booking(
                bookingDate,
                slotTime,
                serviceType,
                customerName,
                phone,
                idempotencyKey,
                now
        );

        try {
            // Insert directly inside a dedicated write transaction so SQLite's
            // unique constraints are the single atomic authority under concurrency.
            Booking saved = transactionTemplate.execute(status -> bookingRepository.saveAndFlush(newBooking));
            return new BookingResult(BookingResponse.from(saved), true);
        } catch (DataAccessException ex) {
            if (!isConstraintViolation(ex)) {
                throw ex;
            }
            Optional<Booking> existingByKey = bookingRepository.findByIdempotencyKey(idempotencyKey);
            if (existingByKey.isPresent()) {
                Booking existing = existingByKey.get();
                if (matchesRequest(existing, bookingDate, slotTime, serviceType, customerName, phone)) {
                    return new BookingResult(BookingResponse.from(existing), false);
                }
                throw new ConflictException(
                        "Idempotency key '" + idempotencyKey + "' was already used with different booking details"
                );
            }
            throw new ConflictException(
                    "Slot " + slotTime.format(TIME_FORMATTER) + " on " + bookingDate + " is already booked"
            );
        }
    }

    @Transactional
    public BookingResponse cancelBooking(Long bookingId) {
        Booking booking = bookingRepository.findById(bookingId)
                .orElseThrow(() -> new NotFoundException("Booking not found with id: " + bookingId));

        if (booking.getStatus() == BookingStatus.CONFIRMED) {
            booking.cancel(LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS));
            bookingRepository.saveAndFlush(booking);
        }

        return BookingResponse.from(booking);
    }

    private boolean matchesRequest(
            Booking existing,
            LocalDate bookingDate,
            LocalTime slotTime,
            ServiceType serviceType,
            String customerName,
            String phone
    ) {
        return existing.getBookingDate().equals(bookingDate)
                && existing.getSlotTime().equals(slotTime)
                && existing.getService() == serviceType
                && existing.getCustomerName().equals(customerName)
                && existing.getPhone().equals(phone);
    }

    private LocalDate parseDate(String rawDate) {
        if (rawDate == null || rawDate.isBlank()) {
            throw new BadRequestException("date is required (expected YYYY-MM-DD)");
        }
        try {
            return LocalDate.parse(rawDate.trim(), DATE_FORMATTER);
        } catch (DateTimeParseException ex) {
            throw new BadRequestException("Invalid date format. Expected YYYY-MM-DD");
        }
    }

    private LocalTime parseSlotTime(String rawTime) {
        if (rawTime == null || rawTime.isBlank()) {
            throw new BadRequestException("time is required (expected HH:mm)");
        }
        LocalTime parsed;
        try {
            parsed = LocalTime.parse(rawTime.trim(), TIME_FORMATTER);
        } catch (DateTimeParseException ex) {
            throw new BadRequestException("Invalid time format. Expected HH:mm");
        }
        if (!SlotSchedule.isValidSlot(parsed)) {
            throw new BadRequestException(
                    "Invalid slot time. Supported slots: " + SlotSchedule.supportedSlotsText()
            );
        }
        return parsed;
    }

    private ServiceType parseService(String rawService) {
        if (rawService == null || rawService.isBlank()) {
            throw new BadRequestException(
                    "Invalid service. Supported services: " + ServiceType.supportedValues()
            );
        }
        try {
            return ServiceType.valueOf(rawService.trim());
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException(
                    "Invalid service. Supported services: " + ServiceType.supportedValues()
            );
        }
    }

    private String validateCustomerName(String rawName) {
        if (rawName == null || rawName.isBlank()) {
            throw new BadRequestException("customerName is required");
        }
        String trimmed = rawName.trim();
        if (trimmed.length() < 2 || trimmed.length() > 100) {
            throw new BadRequestException("customerName must be between 2 and 100 characters");
        }
        return trimmed;
    }

    private String validatePhone(String rawPhone) {
        if (rawPhone == null || rawPhone.isBlank()) {
            throw new BadRequestException("phone is required");
        }
        String trimmed = rawPhone.trim();
        if (!PHONE_PATTERN.matcher(trimmed).matches()) {
            throw new BadRequestException("Invalid phone number. Expected a 10-digit number");
        }
        return trimmed;
    }

    private String validateIdempotencyKey(String rawKey) {
        if (rawKey == null || rawKey.isBlank()) {
            throw new BadRequestException("idempotencyKey is required");
        }
        String trimmed = rawKey.trim();
        if (trimmed.length() > 128) {
            throw new BadRequestException("idempotencyKey must not exceed 128 characters");
        }
        return trimmed;
    }

    private boolean isConstraintViolation(Throwable throwable) {
        Throwable current = throwable;
        while (current != null) {
            if (current instanceof DataIntegrityViolationException
                    || current instanceof ConstraintViolationException) {
                return true;
            }
            if (current instanceof SQLiteException sqliteEx) {
                int primaryCode = sqliteEx.getResultCode().code & 0xFF;
                if (primaryCode == SQLiteErrorCode.SQLITE_CONSTRAINT.code) {
                    return true;
                }
            }
            current = current.getCause();
        }
        return false;
    }
}
