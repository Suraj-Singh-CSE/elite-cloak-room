package com.elitecloakroom.api.database;

import com.zaxxer.hikari.HikariDataSource;
import java.util.List;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * Checks the address of the connection pool before anything, Flyway included, connects. The pool
 * opens its first connection only when it is first used, which is after this.
 */
@Component
class DatabaseUrlChecker implements BeanPostProcessor {

    private final Environment environment;

    DatabaseUrlChecker(Environment environment) {
        this.environment = environment;
    }

    @Override
    public Object postProcessBeforeInitialization(Object bean, String beanName) {
        if (bean instanceof HikariDataSource dataSource) {
            DatabaseUrlCheck.check(dataSource.getJdbcUrl(), plaintextHosts());
        }
        return bean;
    }

    private List<String> plaintextHosts() {
        return Binder.get(environment)
                .bind(DatabaseUrlCheck.PLAINTEXT_HOSTS, Bindable.listOf(String.class))
                .orElse(List.of());
    }
}
