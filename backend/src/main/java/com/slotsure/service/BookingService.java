package com.slotsure.service;

import com.slotsure.dto.BookingResponse;
import com.slotsure.exception.ConflictException;
import com.slotsure.exception.ResourceNotFoundException;
import com.slotsure.model.Booking;
import com.slotsure.model.Slot;
import com.slotsure.model.SlotStatus;
import com.slotsure.model.User;
import com.slotsure.repository.BookingRepository;
import com.slotsure.repository.SlotRepository;
import com.slotsure.repository.UserRepository;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

@Service
public class BookingService {

    private final BookingRepository bookingRepository;
    private final SlotRepository slotRepository;
    private final UserRepository userRepository;
    private final ObjectProvider<RedisRateLimiter> rateLimiter;

    public BookingService(BookingRepository bookingRepository,
                          SlotRepository slotRepository,
                          UserRepository userRepository,
                          ObjectProvider<RedisRateLimiter> rateLimiter) {
        this.bookingRepository = bookingRepository;
        this.slotRepository = slotRepository;
        this.userRepository = userRepository;
        this.rateLimiter = rateLimiter;
    }

    /**
     * Concurrency-safe booking:
     * 1) PESSIMISTIC_WRITE lock on the slot serializes simultaneous requests for that slot.
     * 2) UNIQUE(bookings.slot_id) is the database-level backstop that makes double booking
     *    impossible even if the lock is bypassed (e.g. direct SQL or another service).
     */
    @Transactional
    public BookingResponse book(Long slotId, String username) {
        RedisRateLimiter limiter = rateLimiter.getIfAvailable();
        if (limiter != null) {
            limiter.check(username);
        }
        Slot slot = slotRepository.findByIdForUpdate(slotId)
                .orElseThrow(() -> new ResourceNotFoundException("Slot not found: " + slotId));
        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> new ResourceNotFoundException("User not found: " + username));

        if (slot.getStatus() != SlotStatus.OPEN) {
            throw new ConflictException("Slot is closed and cannot be booked");
        }
        if (!slot.getEndTime().isAfter(Instant.now())) {
            throw new ConflictException("Slot has already ended");
        }
        if (bookingRepository.existsBySlotId(slotId)) {
            throw new ConflictException("Slot is already booked");
        }

        try {
            Booking booking = bookingRepository.saveAndFlush(new Booking(slot, user));
            return BookingResponse.from(booking);
        } catch (DataIntegrityViolationException ex) {
            throw new ConflictException("Slot is already booked");
        }
    }

    @Transactional
    public void cancel(Long bookingId, String username, boolean isAdmin) {
        Booking booking = bookingRepository.findById(bookingId)
                .orElseThrow(() -> new ResourceNotFoundException("Booking not found: " + bookingId));
        if (!isAdmin && !booking.getUser().getUsername().equals(username)) {
            throw new AccessDeniedException("You can only cancel your own bookings");
        }
        bookingRepository.delete(booking);
        bookingRepository.flush();
    }

    @Transactional(readOnly = true)
    public List<BookingResponse> myBookings(String username) {
        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> new ResourceNotFoundException("User not found: " + username));
        return bookingRepository.findByUserIdOrderByCreatedAtDesc(user.getId()).stream()
                .map(BookingResponse::from)
                .toList();
    }
}
