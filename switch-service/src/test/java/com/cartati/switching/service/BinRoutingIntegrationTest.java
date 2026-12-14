package com.cartati.switching.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;

import com.cartati.switching.PostgresIntegrationTest;
import com.cartati.switching.domain.BinRange;
import com.cartati.switching.exception.UnknownBinException;
import com.cartati.switching.repository.BinRangeRepository;
import com.cartati.switching.support.SwitchFixtures;

class BinRoutingIntegrationTest extends PostgresIntegrationTest {

    private static final String KEY_PREFIX = "cartati:switch:bin-routes::";

    @Autowired
    private BinRouter router;

    @Autowired
    private BinRangeRepository ranges;

    @Autowired
    private StringRedisTemplate redis;

    @BeforeEach
    @AfterEach
    void clean() {
        ranges.findAll().stream().filter(r -> !r.getIssuerId().equals("BANK_C")).forEach(ranges::delete);
        redis.delete(redis.keys(KEY_PREFIX + "*"));
    }

    @Test
    void the_bank_c_bin_is_routed_to_bank_c() {
        assertThat(router.issuerFor(SwitchFixtures.BANK_C_PAN)).isEqualTo("BANK_C");
    }

    @Test
    void an_unknown_bin_is_a_422_bin_inconnu_and_is_not_cached() {
        assertThatThrownBy(() -> router.issuerFor(SwitchFixtures.UNKNOWN_BIN_PAN))
                .isInstanceOf(UnknownBinException.class)
                .hasFieldOrPropertyWithValue("code", "BIN_INCONNU");
        assertThat(redis.hasKey(KEY_PREFIX + "999999")).isFalse();
    }

    @Test
    void the_route_is_cached_in_redis_and_served_from_the_cache() {
        BinRange range = ranges.save(BinRange.create(510000, 519999, "BANK_X", Instant.now()));
        assertThat(router.issuerFor("5100000000000000")).isEqualTo("BANK_X");
        assertThat(redis.opsForValue().get(KEY_PREFIX + "510000")).isEqualTo("BANK_X");

        // La plage disparaît de la base : la réponse vient du cache partagé (jusqu'à son expiration)
        ranges.delete(range);
        assertThat(router.issuerFor("5100000000000000")).isEqualTo("BANK_X");
    }

    @Test
    void the_narrowest_range_wins() {
        ranges.save(BinRange.create(400000, 499999, "BANK_LARGE", Instant.now()));
        ranges.save(BinRange.create(450000, 459999, "BANK_MEDIUM", Instant.now()));
        assertThat(router.issuerFor("4500000000000000")).isEqualTo("BANK_MEDIUM");
        assertThat(router.issuerFor("4100000000000000")).isEqualTo("BANK_LARGE");
        // 453210 est servi par la plage d'un seul BIN de BANK_C, plus étroite que les deux autres
        assertThat(router.issuerFor(SwitchFixtures.BANK_C_PAN)).isEqualTo("BANK_C");
    }
}
