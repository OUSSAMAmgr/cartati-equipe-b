package com.cartati.switching.service;

import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.cartati.switching.repository.BinRangeRepository;

/**
 * Lecture de la table de routage, mise en cache dans Redis (cache {@value #CACHE}, clé = BIN, valeur = émetteur).
 * Partagé par toutes les répliques du switch. Un BIN inconnu n'est pas mis en cache (une plage ajoutée prend
 * effet tout de suite). Redis en panne : {@code CacheConfig} ignore l'erreur et la base répond (fail-open).
 * Classe séparée de BinRouter : un appel interne à la même classe ne passerait pas par le proxy du cache.
 */
@Component
public class BinRangeLookup {

    public static final String CACHE = "bin-routes";

    private final BinRangeRepository repository;

    public BinRangeLookup(BinRangeRepository repository) {
        this.repository = repository;
    }

    /** Émetteur du BIN (6 chiffres), ou null si aucune plage active ne le contient. */
    @Cacheable(cacheNames = CACHE, key = "#bin", unless = "#result == null")
    @Transactional(readOnly = true)
    public String issuerIdFor(String bin) {
        return repository.findIssuerIdForBin(Integer.parseInt(bin)).orElse(null);
    }
}
