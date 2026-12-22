package com.fiap.mekano.os.infrastructure.migration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import java.io.IOException;

import javax.sql.DataSource;

import org.flywaydb.core.Flyway;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.registry.StandardServiceRegistry;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.junit.jupiter.api.Test;

import com.fiap.mekano.os.infrastructure.entity.ItemOsEntity;
import com.fiap.mekano.os.infrastructure.entity.OrdemDeServicoEntity;
import com.fiap.mekano.os.infrastructure.entity.OutboxEventEntity;
import com.fiap.mekano.os.infrastructure.entity.ProcessedEventEntity;
import com.fiap.mekano.os.infrastructure.entity.OsStatusHistoricoEntity;

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;

/**
 * Aplica as migrations num PostgreSQL real (embarcado) e valida o mapeamento JPA contra o schema, como em
 * produção ({@code schema-management.strategy=validate}). Os demais testes usam H2 gerado pelo Hibernate.
 */
class PostgresMigrationsTest {

    @Test
    void migrationsAplicamEEntidadesConferemComOSchema() throws IOException {
        try (EmbeddedPostgres postgres = EmbeddedPostgres.start()) {
            DataSource dataSource = postgres.getPostgresDatabase();

            var resultado = Flyway.configure().dataSource(dataSource).load().migrate();

            assertThat(resultado.migrationsExecuted).isEqualTo(5);
            assertThatCode(() -> validarMapeamento(dataSource)).doesNotThrowAnyException();
        }
    }

    private void validarMapeamento(DataSource dataSource) {
        StandardServiceRegistry registry = new StandardServiceRegistryBuilder()
                .applySetting("hibernate.connection.datasource", dataSource)
                .applySetting("hibernate.hbm2ddl.auto", "validate")
                .build();
        try {
            new MetadataSources(registry)
                    .addAnnotatedClasses(OrdemDeServicoEntity.class, ItemOsEntity.class, OutboxEventEntity.class,
                            ProcessedEventEntity.class, OsStatusHistoricoEntity.class)
                    .buildMetadata()
                    .buildSessionFactory()
                    .close();
        } finally {
            StandardServiceRegistryBuilder.destroy(registry);
        }
    }
}
