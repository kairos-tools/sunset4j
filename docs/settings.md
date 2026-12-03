# Settings

All of them are optional. Durations are written like `30d`, `1h` or `10s`.

## General

| Property | Default | Meaning |
| --- | --- | --- |
| `sunset4j.enabled` | `true` | Turns the provider side off |
| `sunset4j.instance-id` | host name | `instance` in log lines |

## [Declaring sunsets](declaring-sunsets.md)

| Property | Default | Meaning |
| --- | --- | --- |
| `sunset4j.endpoints` | empty | Sunsets of endpoints without the annotation |
| `sunset4j.api-versions.enabled` | `true` | Track and retire API versions that Spring Framework 7 deprecates |

## [Response headers](response-headers.md)

| Property | Default | Meaning |
| --- | --- | --- |
| `sunset4j.route-header` | `true` | Send `Sunset4j-Route`, which lets clients warn per endpoint instead of per URL |

## [Caller identification](callers.md)

| Property | Default | Meaning |
| --- | --- | --- |
| `sunset4j.caller-id.sources` | `oauth-client-id, header:X-Client-Id, mtls, user-agent` | Where to look for the caller |
| `sunset4j.caller-id.oauth-claims` | `client_id, azp, cid` | Claims holding the client ID |

## [Usage tracking](usage.md)

| Property | Default | Meaning |
| --- | --- | --- |
| `sunset4j.max-callers-per-endpoint` | `1000` | Further callers are counted as `other` |
| `sunset4j.max-callers` | `10000` | The same, across all endpoints |
| `sunset4j.sinks.logging.enabled`, `.interval` | `true`, `1h` | The log sink |
| `sunset4j.sinks.custom.enabled`, `.interval` | `true`, `1h` | `UsageSink` beans |

## [Daily summary](daily-summary.md)

| Property | Default | Meaning |
| --- | --- | --- |
| `sunset4j.summary.enabled` | `true` | Log the summary at startup and once a day |
| `sunset4j.summary.nudge-before-brownout` | `30d` | How long before the first brownout step an endpoint appears in it |

## [Brownouts](brownouts.md)

| Property | Default | Meaning |
| --- | --- | --- |
| `sunset4j.brownout.enabled` | `false` | Plan brownouts |
| `sunset4j.brownout.dry-run` | `true` | Only log and count what would be refused |
| `sunset4j.brownout.schedule` | `30d: 0.01, 14d: 0.05, 7d: 0.25` | Time before the date, and share of time refused from then on. Shares must be between 0 and 1 and may not fall |
| `sunset4j.brownout.window` | `5m` | How long a caller is refused at a time. Must be the same on all instances |
| `sunset4j.brownout.allowlist` | empty | Callers and path patterns that are never browned out |

## [After the sunset date](after-sunset.md)

| Property | Default | Meaning |
| --- | --- | --- |
| `sunset4j.after-sunset` | `gone` | `gone` or `warn-only` |
| `sunset4j.enforcement.enabled` | `true` | Off switch for brownouts and `410`, read live |

## [Metrics and traces](metrics-and-traces.md)

| Property | Default | Meaning |
| --- | --- | --- |
| `sunset4j.sinks.metrics.enabled`, `.interval` | `true`, `10s` | The Micrometer counter and gauge |
| `sunset4j.sinks.otel.enabled` | `true` | The span attributes |

## [Client module](client.md)

| Property | Default | Meaning |
| --- | --- | --- |
| `sunset4j.client.enabled` | `true` | Turns the client side off |
| `sunset4j.client.warn-interval` | `1h` | How often to repeat a warning |
| `sunset4j.client.metrics.enabled` | `true` | Count deprecated calls in Micrometer |

## Time

Dates are compared with the system clock. If your application has exactly one `java.time.Clock` bean, that is used
instead, which is handy in tests.
