package com.cartati.switching.config;

import java.time.Duration;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.cache.RedisCacheManagerBuilderCustomizer;
import org.springframework.cache.Cache;
import org.springframework.cache.annotation.CachingConfigurer;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.interceptor.CacheErrorHandler;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.cache.RedisCacheConfiguration;
import org.springframework.data.redis.serializer.RedisSerializationContext.SerializationPair;
import org.springframework.data.redis.serializer.StringRedisSerializer;

import com.cartati.switching.service.BinRangeLookup;

/**
 * Cache Redis de la table BIN, partagé par les répliques. Valeur = identifiant de l'émetteur en texte (lisible
 * par {@code redis-cli}). Redis indisponible : l'erreur est journalisée et ignorée, la base répond (fail-open),
 * le paiement n'échoue jamais à cause du cache.
 */
@Configuration
@EnableCaching
public class CacheConfig implements CachingConfigurer {

    @Bean
    public RedisCacheManagerBuilderCustomizer binRoutesCache(@Value("${cartati.switch.bin-cache-ttl:PT10M}") Duration ttl) {
        return builder -> builder.withCacheConfiguration(BinRangeLookup.CACHE,
                RedisCacheConfiguration.defaultCacheConfig()
                        .entryTtl(ttl)
                        .prefixCacheNameWith("cartati:switch:")
                        .disableCachingNullValues()
                        .serializeKeysWith(SerializationPair.fromSerializer(StringRedisSerializer.UTF_8))
                        .serializeValuesWith(SerializationPair.fromSerializer(StringRedisSerializer.UTF_8)));
    }

    @Override
    public CacheErrorHandler errorHandler() {
        return new FailOpenCacheErrorHandler();
    }

    /** Une erreur de cache devient un défaut de cache : la méthode est appelée, la base répond. */
    static class FailOpenCacheErrorHandler implements CacheErrorHandler {

        private static final Logger log = LoggerFactory.getLogger(FailOpenCacheErrorHandler.class);

        @Override
        public void handleCacheGetError(RuntimeException e, Cache cache, Object key) {
            log.warn("Cache {} indisponible en lecture, lecture en base : {}", cache.getName(), e.getMessage());
        }

        @Override
        public void handleCachePutError(RuntimeException e, Cache cache, Object key, Object value) {
            log.warn("Cache {} indisponible en écriture : {}", cache.getName(), e.getMessage());
        }

        @Override
        public void handleCacheEvictError(RuntimeException e, Cache cache, Object key) {
            log.warn("Cache {} indisponible (éviction) : {}", cache.getName(), e.getMessage());
        }

        @Override
        public void handleCacheClearError(RuntimeException e, Cache cache) {
            log.warn("Cache {} indisponible (vidage) : {}", cache.getName(), e.getMessage());
        }
    }
}
