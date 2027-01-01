package com.elitecloakroom.api.redis;

import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.data.redis.autoconfigure.DataRedisProperties;
import org.springframework.core.env.Environment;
import org.springframework.data.redis.connection.RedisNode;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.stereotype.Component;

/**
 * Checks the Redis connection factory before it is started, so nothing is sent to Redis before the
 * check. The factory connects only when it is first used, which is later.
 */
@Component
class RedisConnectionChecker implements BeanPostProcessor {

    private static final Logger log = LoggerFactory.getLogger(RedisConnectionChecker.class);

    static final String PLAINTEXT_HOSTS = "app.redis.plaintext-hosts";

    private final ObjectProvider<DataRedisProperties> properties;
    private final Environment environment;

    RedisConnectionChecker(
            ObjectProvider<DataRedisProperties> properties, Environment environment) {
        this.properties = properties;
        this.environment = environment;
    }

    @Override
    public Object postProcessBeforeInitialization(Object bean, String beanName) {
        if (bean instanceof LettuceConnectionFactory factory) {
            DataRedisProperties settings = properties.getIfAvailable();
            String url = settings == null ? null : settings.getUrl();
            List<String> hosts = hosts(factory);
            boolean plaintext =
                    RedisConnectionCheck.check(
                            url, hosts, factory.isUseSsl(), hasPassword(factory), plaintextHosts());
            if (plaintext) {
                log.warn(
                        "Redis at {} is reached without TLS, because {} names it. Only for a Redis"
                                + " on a private Docker network of this server.",
                        String.join(", ", hosts),
                        PLAINTEXT_HOSTS);
            }
        }
        return bean;
    }

    private List<String> plaintextHosts() {
        return Binder.get(environment)
                .bind(PLAINTEXT_HOSTS, Bindable.listOf(String.class))
                .orElse(List.of());
    }

    private static List<String> hosts(LettuceConnectionFactory factory) {
        List<String> hosts = new ArrayList<>();
        if (factory.getClusterConfiguration() != null) {
            factory.getClusterConfiguration().getClusterNodes().forEach(node -> add(hosts, node));
        } else if (factory.getSentinelConfiguration() != null) {
            factory.getSentinelConfiguration().getSentinels().forEach(node -> add(hosts, node));
        } else if (factory.getSocketConfiguration() == null) {
            hosts.add(factory.getHostName());
        }
        return hosts;
    }

    private static void add(List<String> hosts, RedisNode node) {
        hosts.add(node.getHost());
    }

    private static boolean hasPassword(LettuceConnectionFactory factory) {
        if (factory.getClusterConfiguration() != null) {
            return factory.getClusterConfiguration().getPassword().isPresent();
        }
        if (factory.getSentinelConfiguration() != null) {
            return factory.getSentinelConfiguration().getPassword().isPresent();
        }
        if (factory.getSocketConfiguration() != null) {
            return factory.getSocketConfiguration().getPassword().isPresent();
        }
        return factory.getStandaloneConfiguration().getPassword().isPresent();
    }
}
