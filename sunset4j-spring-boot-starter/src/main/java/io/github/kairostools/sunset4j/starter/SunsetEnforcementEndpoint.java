package io.github.kairostools.sunset4j.starter;

import org.springframework.boot.actuate.endpoint.annotation.DeleteOperation;
import org.springframework.boot.actuate.endpoint.annotation.Endpoint;
import org.springframework.boot.actuate.endpoint.annotation.ReadOperation;
import org.springframework.boot.actuate.endpoint.annotation.WriteOperation;

/**
 * {@code /actuator/sunsetenforcement}: the off switch for this instance. It is separate from the report so that
 * exposing the report does not expose the switch.
 */
@Endpoint(id = "sunsetenforcement")
public class SunsetEnforcementEndpoint {

    private final EnforcementSwitch enforcement;

    SunsetEnforcementEndpoint(EnforcementSwitch enforcement) {
        this.enforcement = enforcement;
    }

    @ReadOperation
    public State state() {
        return new State(enforcement.isEnabled(), enforcement.isOverridden() ? "override" : "property");
    }

    /** Turns refusals on or off until the instance restarts. */
    @WriteOperation
    public State set(boolean enabled) {
        enforcement.override(enabled);
        return state();
    }

    /** Goes back to the configured property. */
    @DeleteOperation
    public State reset() {
        enforcement.override(null);
        return state();
    }

    /**
     * @param enabled whether calls may be refused
     * @param source {@code property} or {@code override}
     */
    public record State(boolean enabled, String source) {
    }
}
