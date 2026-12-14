package com.cartati.switching.config;

import static org.assertj.core.api.Assertions.assertThatCode;

import org.junit.jupiter.api.Test;
import org.springframework.cache.concurrent.ConcurrentMapCache;
import org.springframework.data.redis.RedisConnectionFailureException;

class FailOpenCacheErrorHandlerTest {

    private final CacheConfig.FailOpenCacheErrorHandler handler = new CacheConfig.FailOpenCacheErrorHandler();
    private final ConcurrentMapCache cache = new ConcurrentMapCache("bin-routes");

    @Test
    void a_redis_failure_never_breaks_the_routing() {
        RedisConnectionFailureException down = new RedisConnectionFailureException("Redis en panne");
        // L'erreur est absorbée : Spring traite alors la lecture comme un défaut de cache et interroge la base
        assertThatCode(() -> handler.handleCacheGetError(down, cache, "453210")).doesNotThrowAnyException();
        assertThatCode(() -> handler.handleCachePutError(down, cache, "453210", "BANK_C")).doesNotThrowAnyException();
        assertThatCode(() -> handler.handleCacheEvictError(down, cache, "453210")).doesNotThrowAnyException();
        assertThatCode(() -> handler.handleCacheClearError(down, cache)).doesNotThrowAnyException();
    }
}
