package com.fiap.mekano.os.infrastructure.observability;

import java.time.Duration;
import java.util.stream.Stream;

import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.config.MeterFilter;
import io.micrometer.core.instrument.distribution.DistributionStatisticConfig;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Singleton;

/** Publica os buckets de latencia HTTP usados pelos paineis e alertas de p95 (RN-056). */
@ApplicationScoped
public class HistogramaHttp {

    private static final String METRICA = "http.server.requests";

    @Produces
    @Singleton
    MeterFilter histogramaDeLatencia() {
        double[] limites = Stream.of(50, 100, 250, 500, 1000, 2500, 5000)
                .mapToDouble(ms -> Duration.ofMillis(ms).toNanos())
                .toArray();
        return new MeterFilter() {
            @Override
            public DistributionStatisticConfig configure(Meter.Id id, DistributionStatisticConfig config) {
                if (!id.getName().startsWith(METRICA)) {
                    return config;
                }
                return DistributionStatisticConfig.builder()
                        .serviceLevelObjectives(limites)
                        .build()
                        .merge(config);
            }
        };
    }
}
