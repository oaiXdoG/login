package com.oaixdog.loginserver.config;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;

@Configuration
@RequiredArgsConstructor
public class DatabaseConfig {

    private final ApplicationProperties properties;

    @Bean(destroyMethod = "close")
    public HikariDataSource dataSource() {
        HikariConfig config = new HikariConfig();
        config.setJdbcUrl(properties.getPostgresqlUrl());
        config.setUsername(properties.getPostgresqlUsername());
        config.setPassword(properties.getPostgresqlPassword());
        config.setDriverClassName("org.postgresql.Driver");
        config.setMaximumPoolSize(properties.getPostgresqlMaximumPoolSize());
        config.setMinimumIdle(properties.getPostgresqlMinimumIdle());
        config.setConnectionTimeout(properties.getPostgresqlConnectionTimeout());
        config.setMaxLifetime(600_000);
        config.setIdleTimeout(300_000);
        config.setKeepaliveTime(30_000);
        config.setValidationTimeout(1_000);
        config.addDataSourceProperty("tcpKeepAlive", "true");
        return new HikariDataSource(config);
    }

    @Bean
    public TransactionTemplate transactionTemplate(DataSource dataSource) {
        return new TransactionTemplate(new DataSourceTransactionManager(dataSource));
    }
}
