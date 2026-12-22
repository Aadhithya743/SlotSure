package com.slotsure.controller;

import com.slotsure.dto.BookingResponse;
import com.slotsure.dto.SlotResponse;
import com.slotsure.service.BookingService;
import com.slotsure.service.SlotService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/slots")
public class SlotController {

    private final SlotService slotService;
    private final BookingService bookingService;

    public SlotController(SlotService slotService, BookingService bookingService) {
        this.slotService = slotService;
        this.bookingService = bookingService;
    }

    @GetMapping
    public List<SlotResponse> list() {
        return slotService.list();
    }

    @GetMapping("/{id}")
    public SlotResponse get(@PathVariable Long id) {
        return slotService.getById(id);
    }

    @PostMapping("/{id}/book")
    public ResponseEntity<BookingResponse> book(@PathVariable Long id, Authentication authentication) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(bookingService.book(id, authentication.getName()));
    }
}
