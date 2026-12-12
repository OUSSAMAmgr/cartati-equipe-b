package com.cartati.switching.service;

import org.springframework.stereotype.Service;

import com.cartati.commons.card.PanMasker;
import com.cartati.switching.exception.UnknownBinException;

/** Routage par BIN : les 6 premiers chiffres du PAN désignent l'émetteur. BIN inconnu : 422 {@code BIN_INCONNU}. */
@Service
public class BinRouter {

    private final BinRangeLookup lookup;

    public BinRouter(BinRangeLookup lookup) {
        this.lookup = lookup;
    }

    /** Identifiant de l'émetteur (ex. BANK_C) du PAN donné. Le PAN n'est ni stocké ni journalisé. */
    public String issuerFor(String pan) {
        String bin = PanMasker.bin(pan);
        String issuerId = lookup.issuerIdFor(bin);
        if (issuerId == null) {
            throw new UnknownBinException(bin);
        }
        return issuerId;
    }
}
