package com.elitecloakroom.api.database;

import com.zaxxer.hikari.HikariDataSource;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.stereotype.Component;

/**
 * Checks the address of the connection pool before anything, Flyway included, connects. The pool
 * opens its first connection only when it is first used, which is after this.
 */
@Component
class DatabaseUrlChecker implements BeanPostProcessor {

    @Override
    public Object postProcessBeforeInitialization(Object bean, String beanName) {
        if (bean instanceof HikariDataSource dataSource) {
            DatabaseUrlCheck.check(dataSource.getJdbcUrl());
        }
        return bean;
    }
}
