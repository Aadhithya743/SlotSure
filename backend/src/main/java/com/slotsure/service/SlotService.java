package com.slotsure.service;

import com.slotsure.dto.SlotPatchRequest;
import com.slotsure.dto.SlotRequest;
import com.slotsure.dto.SlotResponse;
import com.slotsure.exception.BadRequestException;
import com.slotsure.exception.ConflictException;
import com.slotsure.exception.ResourceNotFoundException;
import com.slotsure.model.Slot;
import com.slotsure.model.SlotStatus;
import com.slotsure.repository.BookingRepository;
import com.slotsure.repository.SlotRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
public class SlotService {

    private final SlotRepository slotRepository;
    private final BookingRepository bookingRepository;

    public SlotService(SlotRepository slotRepository, BookingRepository bookingRepository) {
        this.slotRepository = slotRepository;
        this.bookingRepository = bookingRepository;
    }

    @Transactional
    public SlotResponse create(SlotRequest request) {
        validateTimeRange(request.startTime(), request.endTime());
        Slot slot = slotRepository.save(new Slot(
                request.name(),
                request.description(),
                request.startTime(),
                request.endTime(),
                SlotStatus.OPEN
        ));
        return SlotResponse.from(slot, false, null);
    }

    @Transactional(readOnly = true)
    public List<SlotResponse> list() {
        // One query for all bookings avoids an N+1 query per slot.
        Map<Long, String> bookedBy = bookingRepository.findAll().stream()
                .collect(Collectors.toMap(
                        b -> b.getSlot().getId(),
                        b -> b.getUser().getUsername()
                ));
        return slotRepository.findAllByOrderByStartTimeAsc().stream()
                .map(slot -> toResponse(slot, bookedBy))
                .toList();
    }

    @Transactional(readOnly = true)
    public SlotResponse getById(Long id) {
        Slot slot = findSlot(id);
        return bookingRepository.findBySlotId(id)
                .map(b -> SlotResponse.from(slot, true, b.getUser().getUsername()))
                .orElseGet(() -> SlotResponse.from(slot, false, null));
    }

    @Transactional
    public SlotResponse patch(Long id, SlotPatchRequest request) {
        Slot slot = findSlot(id);
        boolean hasBooking = bookingRepository.existsBySlotId(id);

        Instant newStart = request.startTime() != null ? request.startTime() : slot.getStartTime();
        Instant newEnd = request.endTime() != null ? request.endTime() : slot.getEndTime();
        if (hasBooking && (request.startTime() != null || request.endTime() != null)) {
            throw new ConflictException("Cannot change times of a booked slot; cancel the booking first");
        }
        validateTimeRange(newStart, newEnd);

        if (request.name() != null) slot.setName(request.name());
        if (request.description() != null) slot.setDescription(request.description());
        if (request.startTime() != null) slot.setStartTime(newStart);
        if (request.endTime() != null) slot.setEndTime(newEnd);
        if (request.status() != null) slot.setStatus(request.status());

        Slot saved = slotRepository.save(slot);
        return bookingRepository.findBySlotId(id)
                .map(b -> SlotResponse.from(saved, true, b.getUser().getUsername()))
                .orElseGet(() -> SlotResponse.from(saved, false, null));
    }

    @Transactional
    public void delete(Long id) {
        Slot slot = findSlot(id);
        // Booking rows are removed by ON DELETE CASCADE on bookings.slot_id.
        slotRepository.delete(slot);
    }

    private Slot findSlot(Long id) {
        return slotRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Slot not found: " + id));
    }

    private void validateTimeRange(Instant start, Instant end) {
        if (start == null || end == null) {
            throw new BadRequestException("startTime and endTime are required");
        }
        if (!end.isAfter(start)) {
            throw new BadRequestException("endTime must be after startTime");
        }
        if (!start.isAfter(Instant.now())) {
            throw new BadRequestException("startTime must be in the future");
        }
    }

    private SlotResponse toResponse(Slot slot, Map<Long, String> bookedBy) {
        String username = bookedBy.get(slot.getId());
        return SlotResponse.from(slot, username != null, username);
    }
}
