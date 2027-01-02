package com.elitecloakroom.api.settings;

import com.elitecloakroom.api.environment.Deployment;
import jakarta.validation.Validator;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;

@Configuration(proxyBeanMethods = false)
class BusinessSettingsConfiguration {

    /**
     * The API does not start when the file has a mistake. On the staging server, the features of
     * APP_STAGING_FEATURE_OVERRIDES are switched on (see Deployment); the file itself never
     * changes.
     */
    @Bean
    BusinessSettings businessSettings(Validator validator, Deployment deployment) {
        return deployment.apply(
                BusinessSettingsReader.read(new ClassPathResource("settings.json"), validator));
    }
}
