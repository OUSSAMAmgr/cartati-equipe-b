package com.cartati.switching.repository;

import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import com.cartati.switching.domain.SwitchRefund;

public interface SwitchRefundRepository extends JpaRepository<SwitchRefund, UUID> {
}
