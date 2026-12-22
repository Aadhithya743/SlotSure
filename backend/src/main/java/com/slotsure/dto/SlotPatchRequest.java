package com.slotsure.dto;

import com.slotsure.model.SlotStatus;
import jakarta.validation.constraints.Size;

import java.time.Instant;

/** All fields are optional; only provided fields are updated. */
public record SlotPatchRequest(
        @Size(max = 120) String name,
        @Size(max = 1000) String description,
        Instant startTime,
        Instant endTime,
        SlotStatus status
) {
}
