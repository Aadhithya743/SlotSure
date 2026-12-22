package com.slotsure.dto;

import com.slotsure.model.Booking;

import java.time.Instant;

public record BookingResponse(
        Long id,
        Long slotId,
        String slotName,
        Instant startTime,
        Instant endTime,
        String username,
        Instant createdAt
) {
    public static BookingResponse from(Booking booking) {
        return new BookingResponse(
                booking.getId(),
                booking.getSlot().getId(),
                booking.getSlot().getName(),
                booking.getSlot().getStartTime(),
                booking.getSlot().getEndTime(),
                booking.getUser().getUsername(),
                booking.getCreatedAt()
        );
    }
}
