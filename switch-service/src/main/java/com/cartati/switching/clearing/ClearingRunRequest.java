package com.cartati.switching.clearing;

import java.time.LocalDate;

import jakarta.validation.constraints.Size;

/** Déclenchement manuel : journée (absente = en cours) et émetteur (absent = tous). */
public record ClearingRunRequest(LocalDate businessDate, @Size(max = 32) String issuerId) {
}
