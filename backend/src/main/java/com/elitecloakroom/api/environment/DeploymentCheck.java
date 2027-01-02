package com.elitecloakroom.api.environment;

import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.context.EnvironmentAware;
import org.springframework.core.Ordered;
import org.springframework.core.PriorityOrdered;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * Checks {@link Deployment} before any bean of the API is made, so a server with a missing or wrong
 * {@code APP_ENVIRONMENT} stops with that reason first, before it connects to anything. Lazy
 * initialisation cannot skip it. The checked {@link Deployment} becomes the bean {@code
 * deployment}.
 */
@Component
public class DeploymentCheck
        implements BeanFactoryPostProcessor, EnvironmentAware, PriorityOrdered {

    private Environment environment;

    @Override
    public void setEnvironment(Environment environment) {
        this.environment = environment;
    }

    @Override
    public void postProcessBeanFactory(ConfigurableListableBeanFactory beanFactory) {
        beanFactory.registerSingleton("deployment", new Deployment(environment));
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE;
    }
}
