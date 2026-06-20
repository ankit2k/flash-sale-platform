package com.flashsale.order.repository;

import com.flashsale.order.entity.IdempotencyRecord;
import com.flashsale.order.enums.IdempotencyRequestType;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface IdempotencyRecordRepository extends JpaRepository<IdempotencyRecord, Long> {

    Optional<IdempotencyRecord> findByIdempotencyKeyAndRequestType(String idempotencyKey, IdempotencyRequestType requestType);
}
