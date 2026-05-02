package com.saga.repository;

import com.saga.entity.SagaInstance;
import com.saga.model.SagaStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface SagaInstanceRepository extends JpaRepository<SagaInstance, String> {
    List<SagaInstance> findByCustomerId(String customerId);
    List<SagaInstance> findByStatus(SagaStatus status);
    List<SagaInstance> findAllByOrderByStartedAtDesc();
}
