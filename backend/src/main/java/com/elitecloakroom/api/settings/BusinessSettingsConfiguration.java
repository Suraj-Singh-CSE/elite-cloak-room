package com.elitecloakroom.api.settings;

import jakarta.validation.Validator;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;

@Configuration(proxyBeanMethods = false)
class BusinessSettingsConfiguration {

    /** The API does not start when the file has a mistake. */
    @Bean
    BusinessSettings businessSettings(Validator validator) {
        return BusinessSettingsReader.read(new ClassPathResource("settings.json"), validator);
    }
}
