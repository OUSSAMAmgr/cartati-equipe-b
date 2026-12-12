package com.cartati.switching.fraud;

import java.util.List;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

import com.cartati.commons.money.Money;
import com.cartati.switching.config.SwitchProperties;
import com.cartati.switching.dto.AuthorizationRequest;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;

/**
 * Anti-fraude simple du switch, évaluée sur chaque NOUVELLE demande (un doublon rejoué n'est pas recompté),
 * avant l'appel à l'émetteur :
 * <ol>
 *   <li>montant inhabituel : au-delà du seuil (sans Redis) ;</li>
 *   <li>vélocité : compteur Redis par carte ({@code INCR} + expiration, atomique par script Lua, partagé par les
 *       répliques) ; chaque tentative compte, même refusée ;</li>
 *   <li>pays incohérent : dernier pays où la carte a payé, gardé {@code country-window} ; un autre pays dans ce
 *       délai = déplacement impossible. Seule une demande qui passe toutes les règles met ce pays à jour (un
 *       fraudeur refusé ne bloque pas le vrai porteur).</li>
 * </ol>
 * Redis indisponible : les règles 2 et 3 sont sautées (fail-open, journalisé) ; la règle 1 s'applique toujours.
 * Un paiement n'échoue jamais à cause du cache.
 */
@Component
public class FraudCheck {

    static final String VELOCITY_KEY = "cartati:switch:fraud:velocity:";
    static final String COUNTRY_KEY = "cartati:switch:fraud:country:";

    /** INCR et première expiration en une seule opération : jamais de compteur sans fin si le switch tombe entre les deux. */
    private static final RedisScript<Long> INCREMENT = new DefaultRedisScript<>(
            "local n = redis.call('INCR', KEYS[1]) "
                    + "if n == 1 then redis.call('PEXPIRE', KEYS[1], ARGV[1]) end "
                    + "return n", Long.class);

    private static final Logger log = LoggerFactory.getLogger(FraudCheck.class);

    private final StringRedisTemplate redis;
    private final SwitchProperties.Fraud rules;
    private final CardFingerprint fingerprint;
    private final Money unusualAmount;
    private final MeterRegistry meters;

    public FraudCheck(StringRedisTemplate redis, SwitchProperties properties, MeterRegistry meters) {
        this.redis = redis;
        this.rules = properties.fraud();
        this.fingerprint = rules.enabled() ? new CardFingerprint(rules.cardHashKey()) : null;
        this.unusualAmount = Money.ofCents(rules.unusualAmount());
        this.meters = meters;
    }

    /** @return la règle déclenchée, ou vide si la demande peut partir vers l'émetteur */
    public Optional<FraudRule> evaluate(AuthorizationRequest request) {
        if (!rules.enabled()) {
            return Optional.empty();
        }
        Optional<FraudRule> hit = firstHit(request);
        hit.ifPresent(rule -> {
            Counter.builder("cartati.switch.fraud.refusals").tag("rule", rule.name())
                    .description("Demandes refusées par l'anti-fraude du switch").register(meters).increment();
            log.warn("Anti-fraude : règle {} déclenchée (marchand {}, pays {})", rule, request.merchantId(),
                    request.merchantCountry());
        });
        return hit;
    }

    private Optional<FraudRule> firstHit(AuthorizationRequest request) {
        if (Money.ofCents(request.amount()).isGreaterThan(unusualAmount)) {
            return Optional.of(FraudRule.UNUSUAL_AMOUNT);
        }
        String card = fingerprint.of(request.card().pan());
        try {
            Long count = redis.execute(INCREMENT, List.of(VELOCITY_KEY + card),
                    String.valueOf(rules.velocityWindow().toMillis()));
            if (count != null && count > rules.velocityMax()) {
                return Optional.of(FraudRule.VELOCITY);
            }
            String country = request.merchantCountry();
            if (country != null) {
                String last = redis.opsForValue().get(COUNTRY_KEY + card);
                if (last != null && !last.equals(country)) {
                    return Optional.of(FraudRule.COUNTRY_MISMATCH);
                }
                redis.opsForValue().set(COUNTRY_KEY + card, country, rules.countryWindow());
            }
        } catch (RuntimeException e) {
            log.warn("Anti-fraude : Redis indisponible, vélocité et pays non contrôlés ({})", e.getMessage());
        }
        return Optional.empty();
    }
}
