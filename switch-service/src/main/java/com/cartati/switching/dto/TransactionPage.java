package com.cartati.switching.dto;

import java.util.List;

import org.springframework.data.domain.Page;

/** Page du journal (contrat : TransactionPage). */
public record TransactionPage(List<TransactionView> content, int page, int size, long totalElements, int totalPages) {

    public static TransactionPage of(Page<TransactionView> page) {
        return new TransactionPage(page.getContent(), page.getNumber(), page.getSize(), page.getTotalElements(),
                page.getTotalPages());
    }
}
