package com.slotsure.repository;

import com.slotsure.model.Slot;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface SlotRepository extends JpaRepository<Slot, Long> {

    List<Slot> findAllByOrderByStartTimeAsc();

    /**
     * Acquires a database row-level write lock on the slot so that concurrent
     * bookings for the same slot are serialized. Backed up by the UNIQUE
     * constraint on bookings.slot_id.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from Slot s where s.id = :id")
    Optional<Slot> findByIdForUpdate(@Param("id") Long id);
}
