package com.elitecloakroom.api.redis;

import java.util.ArrayList;
import java.util.List;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.data.redis.autoconfigure.DataRedisProperties;
import org.springframework.data.redis.connection.RedisNode;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.stereotype.Component;

/**
 * Checks the Redis connection factory before it is started, so nothing is sent to Redis before the
 * check. The factory connects only when it is first used, which is later.
 */
@Component
class RedisConnectionChecker implements BeanPostProcessor {

    private final ObjectProvider<DataRedisProperties> properties;

    RedisConnectionChecker(ObjectProvider<DataRedisProperties> properties) {
        this.properties = properties;
    }

    @Override
    public Object postProcessBeforeInitialization(Object bean, String beanName) {
        if (bean instanceof LettuceConnectionFactory factory) {
            DataRedisProperties settings = properties.getIfAvailable();
            String url = settings == null ? null : settings.getUrl();
            RedisConnectionCheck.check(
                    url, hosts(factory), factory.isUseSsl(), hasPassword(factory));
        }
        return bean;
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
