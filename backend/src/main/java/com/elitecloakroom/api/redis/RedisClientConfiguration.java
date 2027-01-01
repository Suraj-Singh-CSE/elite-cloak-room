package com.elitecloakroom.api.redis;

import io.lettuce.core.ClientOptions;
import org.springframework.boot.data.redis.autoconfigure.LettuceClientOptionsBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Settings of the Lettuce client that Spring Boot does not have as properties. */
@Configuration(proxyBeanMethods = false)
class RedisClientConfiguration {

    /**
     * While the connection is down, commands fail at once instead of waiting in a queue for the
     * reconnect. A request then gets its 503 without delay. The client still reconnects by itself.
     */
    @Bean
    LettuceClientOptionsBuilderCustomizer rejectCommandsWhileDisconnected() {
        return options ->
                options.autoReconnect(true)
                        .disconnectedBehavior(ClientOptions.DisconnectedBehavior.REJECT_COMMANDS);
    }
}
