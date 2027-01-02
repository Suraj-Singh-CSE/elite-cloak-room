package com.elitecloakroom.api.environment;

import com.elitecloakroom.api.otp.OtpTestNumbers;
import com.elitecloakroom.api.settings.BusinessSettings;
import com.elitecloakroom.api.settings.BusinessSettings.Features;
import com.elitecloakroom.api.user.PhoneNumber;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;

/**
 * Where the API runs ({@code app.environment}), and the rules that depend on it. Checked once, when
 * the API starts, by {@link DeploymentCheck} before any other bean is made (the database, Redis and
 * the business settings included); the API does not start when a rule is broken ({@link
 * DeploymentEnvironmentException}):
 *
 * <ul>
 *   <li>{@code app.environment} is required, unless the {@code dev} profile is active (which sets
 *       {@code development}). A server sets {@code staging} or {@code production}.
 *   <li>The {@code dev} profile is refused on {@code staging} and {@code production}: it makes a
 *       random signing key, opens the API documentation and writes OTP codes to the log.
 *   <li>{@code app.staging-feature-overrides} ({@code APP_STAGING_FEATURE_OVERRIDES}) switches
 *       features of settings.json on for one staging server, so that a real Razorpay test payment
 *       can be made while settings.json keeps {@code onlinePayment} off. It is refused everywhere
 *       else, and only {@link #OVERRIDABLE} features may be named.
 *   <li>The log OTP sender ({@code app.otp.sender=log}) is refused on {@code production}.
 *   <li>Test phone numbers ({@code app.otp.test-numbers}, {@code APP_OTP_TEST_NUMBERS}), whose OTP
 *       code is always {@value OtpTestNumbers#FIXED_CODE}, are refused on {@code production}.
 *       Elsewhere each must be an Indian mobile number, and there may be at most {@value
 *       OtpTestNumbers#MAX}.
 *   <li>Live Razorpay keys ({@code app.payments.allow-live-keys=true}) are refused everywhere
 *       except {@code production}: a test server never takes real money.
 * </ul>
 */
public final class Deployment {

    private static final Logger log = LoggerFactory.getLogger(Deployment.class);

    static final String ENVIRONMENT = "app.environment";
    static final String OVERRIDES = "app.staging-feature-overrides";
    static final String OTP_SENDER = "app.otp.sender";
    static final String ALLOW_LIVE_KEYS = "app.payments.allow-live-keys";
    static final String OTP_TEST_NUMBERS = "app.otp.test-numbers";

    /**
     * Features that a staging server may switch on. Only those that the website does not read when
     * it is built: a feature that changes a page (packing, same day, early bird, referral, the
     * plans) must be changed in settings.json, or the website and the API would disagree.
     */
    static final Map<String, UnaryOperator<Features>> OVERRIDABLE =
            Map.of(
                    "onlinePayment",
                    features ->
                            new Features(
                                    features.groupBooking(),
                                    features.customPlan(),
                                    features.packing(),
                                    features.sameDay(),
                                    features.earlyBird(),
                                    features.referral(),
                                    true,
                                    features.googleLogin()));

    /** The names of all features of settings.json, for a clearer message. */
    private static final Set<String> FEATURES =
            Arrays.stream(Features.class.getRecordComponents())
                    .map(component -> component.getName())
                    .collect(Collectors.toUnmodifiableSet());

    /** A name that may be repeated in a message: letters and digits only, not too long. */
    private static final Pattern PRINTABLE_NAME = Pattern.compile("[A-Za-z][A-Za-z0-9]{0,39}");

    private final AppEnvironment environment;
    private final Set<String> overrides;
    private final Set<PhoneNumber> otpTestNumbers;

    Deployment(Environment settings) {
        this(
                settings.getProperty(ENVIRONMENT, ""),
                settings.getProperty(OVERRIDES, ""),
                settings.acceptsProfiles(Profiles.of("dev")),
                settings.getProperty(OTP_SENDER, ""),
                settings.getProperty(ALLOW_LIVE_KEYS, Boolean.class, false),
                // A list in YAML or a comma-separated APP_OTP_TEST_NUMBERS, as OtpProperties reads
                // it.
                Binder.get(settings)
                        .bind(OTP_TEST_NUMBERS, Bindable.listOf(String.class))
                        .orElse(List.of()));
        log.info("Running as {} ({}).", environment.id(), ENVIRONMENT);
        if (!otpTestNumbers.isEmpty()) {
            log.warn(
                    "{} OTP test number(s) are set ({}): their code is always {} and nothing is"
                            + " sent to them. For staging and development only, with test data.",
                    otpTestNumbers.size(),
                    OTP_TEST_NUMBERS,
                    OtpTestNumbers.FIXED_CODE);
        }
        if (!overrides.isEmpty()) {
            log.warn(
                    "Staging feature overrides are on: {}. They apply to this staging server only;"
                            + " settings.json is unchanged.",
                    String.join(", ", overrides));
        }
    }

    /**
     * @param environmentName the value of {@code app.environment}
     * @param overrideList the value of {@code app.staging-feature-overrides}, names separated by
     *     commas
     * @param devProfile whether the {@code dev} profile is active
     * @param otpSender the value of {@code app.otp.sender}
     * @param allowLiveKeys the value of {@code app.payments.allow-live-keys}
     * @throws DeploymentEnvironmentException if a rule is broken
     */
    Deployment(
            String environmentName,
            String overrideList,
            boolean devProfile,
            String otpSender,
            boolean allowLiveKeys) {
        this(environmentName, overrideList, devProfile, otpSender, allowLiveKeys, List.of());
    }

    /**
     * @param otpTestNumbers the entries of {@code app.otp.test-numbers}
     * @throws DeploymentEnvironmentException if a rule is broken
     */
    Deployment(
            String environmentName,
            String overrideList,
            boolean devProfile,
            String otpSender,
            boolean allowLiveKeys,
            List<String> otpTestNumbers) {
        this.environment = environment(environmentName, devProfile);
        if (devProfile && environment != AppEnvironment.DEVELOPMENT) {
            throw new DeploymentEnvironmentException(
                    "The dev profile is active, but "
                            + ENVIRONMENT
                            + " is "
                            + environment.id()
                            + ".",
                    "Remove dev from SPRING_PROFILES_ACTIVE: it is for your own computer only.");
        }
        this.overrides = overrides(overrideList, environment);
        if (environment == AppEnvironment.PRODUCTION
                && "log"
                        .equals(
                                otpSender == null
                                        ? ""
                                        : otpSender.strip().toLowerCase(Locale.ROOT))) {
            throw new DeploymentEnvironmentException(
                    OTP_SENDER
                            + " is log, but "
                            + ENVIRONMENT
                            + " is production. The log sender writes OTP codes to the log, so"
                            + " anyone who can read the log could log in as anyone.",
                    "Set up an SMS provider, or leave " + OTP_SENDER + " at disabled.");
        }
        if (allowLiveKeys && environment != AppEnvironment.PRODUCTION) {
            throw new DeploymentEnvironmentException(
                    ALLOW_LIVE_KEYS
                            + " is true, but "
                            + ENVIRONMENT
                            + " is "
                            + environment.id()
                            + ". Only production may take real money.",
                    "Use the Razorpay test keys (rzp_test_...) and leave "
                            + ALLOW_LIVE_KEYS
                            + " at false.");
        }
        this.otpTestNumbers = otpTestNumbers(otpTestNumbers, environment);
    }

    private static Set<PhoneNumber> otpTestNumbers(
            List<String> entries, AppEnvironment environment) {
        boolean given =
                entries != null
                        && entries.stream().anyMatch(entry -> entry != null && !entry.isBlank());
        if (!given) {
            return Set.of();
        }
        if (environment == AppEnvironment.PRODUCTION) {
            // The numbers are not repeated: the message says only which setting to remove.
            throw new DeploymentEnvironmentException(
                    "APP_OTP_TEST_NUMBERS ("
                            + OTP_TEST_NUMBERS
                            + ") is set, but "
                            + ENVIRONMENT
                            + " is production. Their OTP code is always "
                            + OtpTestNumbers.FIXED_CODE
                            + ", so anyone who knows a test number could log in to its account.",
                    "Remove APP_OTP_TEST_NUMBERS: test numbers are for staging and development"
                            + " only.");
        }
        try {
            return OtpTestNumbers.parse(entries);
        } catch (IllegalArgumentException invalid) {
            throw new DeploymentEnvironmentException(
                    "APP_OTP_TEST_NUMBERS ("
                            + OTP_TEST_NUMBERS
                            + ") is not valid. "
                            + invalid.getMessage(),
                    "Give at most "
                            + OtpTestNumbers.MAX
                            + " Indian mobile numbers, separated by commas, such as"
                            + " +919000000001,+919000000002.");
        }
    }

    private static AppEnvironment environment(String name, boolean devProfile) {
        if (name == null || name.isBlank()) {
            if (devProfile) {
                return AppEnvironment.DEVELOPMENT;
            }
            throw new DeploymentEnvironmentException(
                    "APP_ENVIRONMENT (" + ENVIRONMENT + ") is not set.",
                    "Set APP_ENVIRONMENT to "
                            + AppEnvironment.names()
                            + ": staging on the test server, production on the live one. On your"
                            + " own computer, use the dev profile.");
        }
        return AppEnvironment.parse(name)
                .orElseThrow(
                        () ->
                                new DeploymentEnvironmentException(
                                        "APP_ENVIRONMENT (" + ENVIRONMENT + ") is not valid.",
                                        "Set it to "
                                                + AppEnvironment.names()
                                                + ", in lower case."));
    }

    private static Set<String> overrides(String list, AppEnvironment environment) {
        Set<String> names = new LinkedHashSet<>();
        for (String part : (list == null ? "" : list).split(",", -1)) {
            String name = part.strip();
            if (!name.isEmpty()) {
                names.add(name);
            }
        }
        if (names.isEmpty()) {
            return Set.of();
        }
        if (environment != AppEnvironment.STAGING) {
            throw new DeploymentEnvironmentException(
                    "APP_STAGING_FEATURE_OVERRIDES ("
                            + OVERRIDES
                            + ") is set, but "
                            + ENVIRONMENT
                            + " is "
                            + environment.id()
                            + ". Feature overrides are for the staging server only.",
                    "Remove APP_STAGING_FEATURE_OVERRIDES, and change the feature in"
                            + " packages/config/settings.json instead.");
        }
        for (String name : names) {
            if (!OVERRIDABLE.containsKey(name)) {
                String shown = PRINTABLE_NAME.matcher(name).matches() ? name : "(a name)";
                String why =
                        FEATURES.contains(name)
                                ? " cannot be switched on by an override: the website reads it"
                                        + " when it is built, so it must change in settings.json."
                                : " is not a feature of settings.json.";
                throw new DeploymentEnvironmentException(
                        "APP_STAGING_FEATURE_OVERRIDES names " + shown + ", which" + why,
                        "Name only "
                                + String.join(", ", OVERRIDABLE.keySet().stream().sorted().toList())
                                + ", separated by commas.");
            }
        }
        return Collections.unmodifiableSet(names);
    }

    /** Where the API runs. */
    public AppEnvironment environment() {
        return environment;
    }

    /** The features switched on by {@code APP_STAGING_FEATURE_OVERRIDES}; empty off staging. */
    public Set<String> stagingFeatureOverrides() {
        return overrides;
    }

    /**
     * The test numbers of {@code app.otp.test-numbers}, whose code is fixed; empty in production.
     */
    public Set<PhoneNumber> otpTestNumbers() {
        return otpTestNumbers;
    }

    /** The settings of settings.json with the staging overrides switched on. */
    public BusinessSettings apply(BusinessSettings settings) {
        if (overrides.isEmpty()) {
            return settings;
        }
        Features features = settings.features();
        for (String name : overrides) {
            features = OVERRIDABLE.get(name).apply(features);
        }
        return settings.withFeatures(features);
    }
}
