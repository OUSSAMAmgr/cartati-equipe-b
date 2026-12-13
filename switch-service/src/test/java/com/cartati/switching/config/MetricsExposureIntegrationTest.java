package com.cartati.switching.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;

import com.cartati.switching.PostgresIntegrationTest;

import io.micrometer.core.instrument.MeterRegistry;

/** Les métriques du dashboard Grafana sont bien attachées au registre (JVM, outbox de commons, pool JDBC). */
class MetricsExposureIntegrationTest extends PostgresIntegrationTest {

    @Autowired
    private MeterRegistry meters;
    @Autowired
    private ApplicationContext context;

    @Test
    void meter_binders_are_bound_despite_spring_batch() {
        assertThat(meters.find("jvm.memory.used").gauges()).isNotEmpty();
        assertThat(meters.find("cartati.outbox.pending.events").gauge()).isNotNull();
        assertThat(meters.find("cartati.outbox.oldest.pending.age").gauge()).isNotNull();
        assertThat(context.containsBean(BatchRegistryConfig.JOB_REGISTRY_BPP)).isFalse();
    }
}
