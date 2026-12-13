package com.cartati.switching.fraud;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.Base64;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

import com.cartati.switching.config.SwitchProperties;
import com.cartati.switching.support.SwitchFixtures;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

class FraudCheckTest {

    private static final String KEY = Base64.getEncoder().encodeToString(new byte[32]);

    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();

    private FraudCheck check(boolean enabled) {
        SwitchProperties.Fraud fraud = new SwitchProperties.Fraud(enabled, KEY, 20, Duration.ofMinutes(1), 1_000_000,
                Duration.ofHours(1));
        SwitchProperties properties = new SwitchProperties(Duration.ofMinutes(10), Duration.ofSeconds(5),
                Duration.ofSeconds(1), Map.of(), new SwitchProperties.Reversal(false, Duration.ofMinutes(1),
                Duration.ofSeconds(30), 50), Duration.ofSeconds(1), fraud,
                new SwitchProperties.Clearing(false, java.time.LocalTime.of(23, 0), 500),
                new SwitchProperties.TokenService("http://localhost:8084", Duration.ofSeconds(1), Duration.ofMillis(500)));
        return new FraudCheck(redis, properties, meters);
    }

    @Test
    @SuppressWarnings("unchecked")
    void an_unusual_amount_is_refused_without_touching_redis_and_counted() {
        assertThat(check(true).evaluate(SwitchFixtures.request(UUID.randomUUID(), 1_000_001)))
                .contains(FraudRule.UNUSUAL_AMOUNT);
        verify(redis, never()).execute(any(RedisScript.class), anyList(), any(Object[].class));
        assertThat(meters.counter("cartati.switch.fraud.refusals", "rule", "UNUSUAL_AMOUNT").count()).isEqualTo(1);
    }

    @Test
    void the_threshold_itself_is_still_allowed() {
        when(redis.execute(any(RedisScript.class), anyList(), anyString())).thenThrow(
                new RedisConnectionFailureException("pas de Redis"));
        assertThat(check(true).evaluate(SwitchFixtures.request(UUID.randomUUID(), 1_000_000))).isEmpty();
    }

    @Test
    void redis_down_skips_velocity_and_country_fail_open() {
        when(redis.execute(any(RedisScript.class), anyList(), anyString())).thenThrow(
                new RedisConnectionFailureException("pas de Redis"));

        assertThat(check(true).evaluate(SwitchFixtures.request(UUID.randomUUID(), 1250))).isEmpty();
    }

    @Test
    void disabled_checks_nothing() {
        assertThat(check(false).evaluate(SwitchFixtures.request(UUID.randomUUID(), 99_000_000))).isEmpty();
    }
}
