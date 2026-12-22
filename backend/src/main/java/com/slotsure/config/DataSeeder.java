package com.slotsure.config;

import com.slotsure.model.Role;
import com.slotsure.model.Slot;
import com.slotsure.model.SlotStatus;
import com.slotsure.model.User;
import com.slotsure.repository.SlotRepository;
import com.slotsure.repository.UserRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

/** Seeds a private admin account (and a few demo users/slots) for local development. */
@Component
public class DataSeeder implements ApplicationRunner {

    private final UserRepository userRepository;
    private final SlotRepository slotRepository;
    private final PasswordEncoder passwordEncoder;
    private final boolean enabled;

    public DataSeeder(UserRepository userRepository,
                      SlotRepository slotRepository,
                      PasswordEncoder passwordEncoder,
                      @Value("${slotsure.seed.enabled:true}") boolean enabled) {
        this.userRepository = userRepository;
        this.slotRepository = slotRepository;
        this.passwordEncoder = passwordEncoder;
        this.enabled = enabled;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (!enabled) {
            return;
        }
        seedUser("admin", "admin123", Role.ADMIN);
        seedUser("alice", "alice123", Role.USER);
        seedUser("bob", "bob123", Role.USER);

        if (slotRepository.count() == 0) {
            Instant base = Instant.now().plus(1, ChronoUnit.HOURS).truncatedTo(ChronoUnit.MINUTES);
            slotRepository.save(new Slot("Doctor consultation", "General check-up slot",
                    base, base.plus(30, ChronoUnit.MINUTES), SlotStatus.OPEN));
            slotRepository.save(new Slot("Dentist appointment", "Routine dental cleaning",
                    base.plus(1, ChronoUnit.HOURS), base.plus(1, ChronoUnit.HOURS).plus(30, ChronoUnit.MINUTES),
                    SlotStatus.OPEN));
            slotRepository.save(new Slot("Career mentoring", "30-minute 1:1 mentoring session",
                    base.plus(2, ChronoUnit.HOURS), base.plus(2, ChronoUnit.HOURS).plus(30, ChronoUnit.MINUTES),
                    SlotStatus.OPEN));
        }
    }

    private void seedUser(String username, String rawPassword, Role role) {
        if (!userRepository.existsByUsername(username)) {
            userRepository.save(new User(username, passwordEncoder.encode(rawPassword), role));
        }
    }
}
