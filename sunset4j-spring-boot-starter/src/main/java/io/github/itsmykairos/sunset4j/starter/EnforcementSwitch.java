package io.github.itsmykairos.sunset4j.starter;

import org.springframework.core.env.Environment;

/**
 * Decides whether calls may be refused right now. The property is read live, so a refreshed configuration source takes
 * effect at once. An override set on this instance wins over the property.
 */
public class EnforcementSwitch {

    static final String PROPERTY = "sunset4j.enforcement.enabled";

    private final Environment environment;
    private volatile Boolean override;

    EnforcementSwitch(Environment environment) {
        this.environment = environment;
    }

    public boolean isEnabled() {
        Boolean current = override;
        return current != null ? current : environment.getProperty(PROPERTY, Boolean.class, true);
    }

    /** Turns refusals on or off on this instance until it restarts; null goes back to the property. */
    public void override(Boolean enabled) {
        override = enabled;
    }

    public boolean isOverridden() {
        return override != null;
    }
}
