package com.slotsure.dto;

import com.slotsure.model.Slot;
import com.slotsure.model.SlotStatus;

import java.time.Instant;

public record SlotResponse(
        Long id,
        String name,
        String description,
        Instant startTime,
        Instant endTime,
        SlotStatus status,
        boolean booked,
        String bookedBy,
        Instant createdAt
) {
    public static SlotResponse from(Slot slot, boolean booked, String bookedBy) {
        return new SlotResponse(
                slot.getId(),
                slot.getName(),
                slot.getDescription(),
                slot.getStartTime(),
                slot.getEndTime(),
                slot.getStatus(),
                booked,
                bookedBy,
                slot.getCreatedAt()
        );
    }
}
