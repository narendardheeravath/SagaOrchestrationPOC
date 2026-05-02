package com.saga.repository;

import com.saga.entity.ShippingSchedule;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface ShippingScheduleRepository extends JpaRepository<ShippingSchedule, String> {
    Optional<ShippingSchedule> findBySagaId(String sagaId);
}
