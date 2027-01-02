package com.elitecloakroom.api.pricing;

import com.elitecloakroom.api.settings.BusinessSettings;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;

@Configuration(proxyBeanMethods = false)
class PricingConfiguration {

    /**
     * The engine with the settings the API started with, and the SHA-256 of the same file (the one
     * BusinessSettingsConfiguration reads).
     */
    @Bean
    PricingEngine pricingEngine(BusinessSettings settings) {
        return new PricingEngine(
                settings, SettingsVersion.of(new ClassPathResource("settings.json")));
    }
}
