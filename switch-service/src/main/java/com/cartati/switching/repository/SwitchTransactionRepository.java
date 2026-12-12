package com.cartati.switching.repository;

import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import com.cartati.switching.domain.SwitchTransaction;

public interface SwitchTransactionRepository extends JpaRepository<SwitchTransaction, UUID> {
}
