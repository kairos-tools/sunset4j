# Sunset4j

Retire APIs without breaking anyone.

Sunset4j is a Spring Boot library for retiring an endpoint. The provider announces the date, sees who still calls, can
fail a few calls on purpose as the date comes closer, and answers `410 Gone` once it has passed. Callers get a warning in
their own logs.

It needs Java 17+ and Spring Boot 3.2+ or 4, with Spring MVC on the provider side. No database or metrics system is
required.

> **Status: 0.3.0-SNAPSHOT.** Not on Maven Central yet. Run `./gradlew publishToMavenLocal` and add `mavenLocal()` to
> your repositories to try it.

## Quick start

### Provider: mark the endpoint

```groovy
implementation 'io.github.kairos-tools:sunset4j-spring-boot-starter:0.3.0-SNAPSHOT'
```

```java
@GetMapping("/v1/users/{id}")
@Sunset(
    date = "2027-03-01",
    deprecatedSince = "2026-12-01",
    replacement = "/v2/users/{id}",
    docs = "https://docs.example.com/migrate-users")
public UserV1 getUser(@PathVariable String id) { ... }
```

Responses now carry:

```
Deprecation: @1796083200
Sunset: Mon, 01 Mar 2027 00:00:00 GMT
Link: </v2/users/42>; rel="successor-version"
Link: <https://docs.example.com/migrate-users>; rel="deprecation"
Sunset4j-Route: GET /v1/users/{id}
```

**From midnight UTC on the sunset date, calls get `410 Gone`.** That includes a date already in the past when you add
the annotation. To keep serving and only log a warning, set `sunset4j.after-sunset: warn-only`.

### Consumer: add the client module

```groovy
implementation 'io.github.kairos-tools:sunset4j-client:0.3.0-SNAPSHOT'
```

```
WARN sunset4j : GET https://users.internal/v1/users/42 is deprecated and sunsets on 2027-03-01 (90 days). Use /v2/users/42. Guide: https://docs.example.com/migrate-users
```

The warning appears once per endpoint per hour, for any server that sends `Deprecation` or `Sunset`. If Micrometer is
present, every such call is also counted in `sunset4j.client.deprecated.calls` by host, method, path and sunset date.

### Try the samples

```bash
./gradlew :samples:provider:bootRun
```

```bash
./gradlew :samples:consumer:bootRun
```

```bash
curl localhost:8081/invoices/42
```

```bash
curl localhost:8080/actuator/deprecations
```

`curl -i localhost:8080/v0/users/42` shows a retired endpoint. To see brownouts fail calls, start the provider with:

```bash
./gradlew :samples:provider:bootRun --args='--sunset4j.brownout.dry-run=false'
```

## Other ways to declare a sunset

### In configuration

For endpoints you cannot annotate, or to move a date without a release:

```yaml
sunset4j:
  endpoints:
    - method: GET                  # all methods if left out
      path: /v1/orders/{id}
      date: 2027-03-01
      deprecated-since: 2026-12-01
      replacement: /v2/orders/{id}
      docs: https://docs.example.com/migrate-orders
    - path: /legacy/**
      date: 2027-06-01
```

- `path` is compared with the path patterns of your `@RequestMapping` methods. Variable names do not matter, but `{id}`
  only matches a variable, so `/users/{id}` leaves `/users/me` alone. `*` and `**` match anything.
- The first matching entry wins, and it replaces `@Sunset` completely.
- An invalid entry stops the application from starting. One that matches nothing is logged as a warning.
- Actuator endpoints and Boot's error page are never matched.

### With Spring Framework 7 API versions

On Boot 4, versions you deprecate in Spring's own configuration are picked up, so the dates live in one place:

```java
@Bean
ApiVersionDeprecationHandler deprecations() {
    var handler = new StandardApiVersionDeprecationHandler();
    handler.configureVersion("1.0").setSunsetDate(ZonedDateTime.parse("2027-03-01T00:00:00Z"));
    return handler;
}
```

Each endpoint that serves such a version gets tracking, the report, brownouts and, **after the sunset date, `410 Gone`**,
which Spring alone does not do. To leave Spring's deprecations alone, set `sunset4j.api-versions.enabled` to `false`.

- Spring writes its headers as before. Sunset4j only adds what Spring has no value for. Put `@Sunset` on the method as
  well to add a `replacement`. If the dates differ, Spring's are used and a warning is logged.
- The version becomes part of the route: `GET /users/{id} (version 1.0.0)`.
- If the sunset is not at midnight UTC, calls are refused from the next midnight UTC, never before the announced time.
- A version without a sunset date is not tracked.
- Found are versions used in mappings, in `spring.mvc.apiversion.supported` and the default version. Versions added only
  with `addSupportedVersions` in code are not.
- If you limit a deprecation with `setRequestPredicate`, it can look at the method and path. Deprecations that depend on
  anything else, such as a header, may not be found.

## Who still calls?

Each instance counts calls in memory and writes one log line per endpoint, caller and outcome every hour, and once more
on shutdown. `outcome` is `served`, `brownout_dry_run`, `brownout` or `gone`.

```json
{"event":"sunset4j.usage","route":"GET /v1/users/{id}","caller":"billing-svc","calls":1284,"outcome":"served","sunset":"2027-03-01","daysLeft":90,"instance":"users-7f9c-2"}
```

`/actuator/deprecations` shows the same for **this instance since it started**. Like most actuator endpoints it is not
exposed over the web until you list it in `management.endpoints.web.exposure.include`. `safeToRemove` is always `null`:
one instance cannot know that. Use your central logs or metrics instead: [observability](observability/README.md) has a
Grafana dashboard, Prometheus rules with a tested "safe to remove" query, and Splunk and Elasticsearch searches. Calls
refused with `410` still count as calls.

### Daily summary

At startup and once a day, each instance logs the endpoints that are close to their date. The daily one names who called
in the last 24 hours, so that you know whom to contact:

```
WARN sunset4j : GET /v1/users/{id} sunsets on 2027-03-01 (60 days). Brownouts (on) start on 2027-01-30. Called on this instance in the last 24 hours by billing-svc, mobile-ios/4.2.
```

An endpoint appears 30 days before its first brownout step, which is 60 days before the sunset date with the default
schedule, even if brownouts are off.

### Metrics and traces

| If this is present | You get |
| --- | --- |
| A Micrometer `MeterRegistry` (Spring Boot Actuator) | Counter `sunset4j.deprecated.calls` and gauge `sunset4j.endpoint.sunset.time` |
| The OpenTelemetry API | `sunset4j.*` attributes on the current server span |

Sunset4j adds neither library to your application.

### How callers are identified

The first source with a usable value wins:

| Source | Value |
| --- | --- |
| `oauth-client-id` | `client_id`, `azp` or `cid` claim of a token verified by Spring Security's resource server |
| `header:X-Client-Id` | The header; any name works. Callers can put anything in it |
| `mtls` | Common name of the client certificate |
| `user-agent` | `product/version`, unless it only names an HTTP library, tool or browser |

Anything else is `unknown`. Values that look like a token, email or IP address are skipped, never shortened. To identify
callers your own way, define a `CallerResolver` bean.

### Send usage elsewhere

```java
@Bean
UsageSink auditSink(AuditClient audit) {
    return event -> audit.send(event.endpoint(), event.caller(), event.sunsetDate(), event.count());
}
```

Sinks run on their own background thread. If one throws, the same calls are sent again next time.

## Brownouts

A brownout fails some calls on purpose before the sunset date, so that callers who missed every warning notice while
the endpoint can still come back. Start with a dry run:

```yaml
sunset4j:
  brownout:
    enabled: true
    dry-run: true           # the default: serve every call, but log and count what would be refused
    schedule:               # the default: from 30 days before the date 1%, and so on
      30d: 0.01
      14d: 0.05
      7d: 0.25
    allowlist: [payments-core, /v1/status/**]
```

Set `dry-run: false` when the dry run looks right. Refused calls get `410` with a body that says it was on purpose:

```json
{"type":"https://docs.example.com/migrate-users","title":"Endpoint sunsetting","status":410,"detail":"GET /v1/users/{id} will be retired on 2027-03-01. This call was failed on purpose (brownout). Use /v2/users/{id}.","replacement":"/v2/users/42"}
```

- **The share is a share of time, not of requests.** Time is cut into 5-minute windows. In each one, a caller is refused
  on every call to an endpoint or on none, so retries do not hide it. At 1%, a caller is refused for about 14 minutes a
  day, spread over separate windows.
- **Every instance decides the same**, without talking to the others, from the endpoint, the caller and the time.
- **All callers without an identity are `unknown`** and are refused together. Check their share in the report first.
- **The allowlist** takes caller names as they appear in the report, and path patterns that start with `/`. `mobile-ios`
  also covers `mobile-ios/4.2`. It does not apply after the sunset date.
- Brownouts never start before `deprecatedSince`. If you add `@Sunset` with a date only a week away, they start at once.
- A caller that only calls once a day may never hit a window. The daily summary still names it.

## Stop refusing calls in a hurry

Set `sunset4j.enforcement.enabled` to `false`. It stops brownouts and `410` after the sunset date. The property is read on every affected call, so a refreshed config source
works without a restart. To switch a single running instance, expose the `sunsetenforcement` actuator endpoint and
protect it, since it changes behaviour:

```bash
curl -X POST localhost:8080/actuator/sunsetenforcement -H 'Content-Type: application/json' -d '{"enabled":false}'
```

`DELETE` returns to the property. The override is per instance and is lost on restart.

## Settings

| Property | Default | Meaning |
| --- | --- | --- |
| `sunset4j.enabled` | `true` | Turns the provider side off |
| `sunset4j.after-sunset` | `gone` | `gone` or `warn-only` |
| `sunset4j.enforcement.enabled` | `true` | Off switch for brownouts and `410`, read live |
| `sunset4j.brownout.enabled` | `false` | Plan brownouts |
| `sunset4j.brownout.dry-run` | `true` | Only log and count what would be refused |
| `sunset4j.brownout.schedule` | `30d: 0.01, 14d: 0.05, 7d: 0.25` | Time before the date, and share of time refused from then on. Shares may not fall |
| `sunset4j.brownout.window` | `5m` | How long a caller is refused at a time. Must be the same on all instances |
| `sunset4j.brownout.allowlist` | empty | Callers and path patterns that are never browned out |
| `sunset4j.summary.enabled` | `true` | Log the summary at startup and once a day |
| `sunset4j.summary.nudge-before-brownout` | `30d` | How long before the first brownout step an endpoint appears in it |
| `sunset4j.endpoints` | empty | Sunsets of endpoints without the annotation |
| `sunset4j.api-versions.enabled` | `true` | Track and retire API versions that Spring Framework 7 deprecates |
| `sunset4j.route-header` | `true` | Send `Sunset4j-Route`, which lets clients warn per endpoint instead of per URL |
| `sunset4j.caller-id.sources` | `oauth-client-id, header:X-Client-Id, mtls, user-agent` | Where to look for the caller |
| `sunset4j.caller-id.oauth-claims` | `client_id, azp, cid` | Claims holding the client ID |
| `sunset4j.max-callers-per-endpoint` | `1000` | Further callers are counted as `other` |
| `sunset4j.max-callers` | `10000` | The same, across all endpoints |
| `sunset4j.instance-id` | host name | `instance` in log lines |
| `sunset4j.sinks.logging.enabled`, `.interval` | `true`, `1h` | The log sink |
| `sunset4j.sinks.custom.enabled`, `.interval` | `true`, `1h` | `UsageSink` beans |
| `sunset4j.sinks.metrics.enabled`, `.interval` | `true`, `10s` | The Micrometer counter and gauge |
| `sunset4j.sinks.otel.enabled` | `true` | The span attributes |
| `sunset4j.client.enabled` | `true` | Turns the client side off |
| `sunset4j.client.warn-interval` | `1h` | How often to repeat a warning |
| `sunset4j.client.metrics.enabled` | `true` | Count deprecated calls in Micrometer |

## Good to know

- An invalid `@Sunset`, such as a sunset date before the deprecation date, stops the application from starting.
- A failure inside Sunset4j never fails a request. It is logged and counted as `internalErrors` in the report.
- `@Sunset` on a method replaces the one on its class completely. An entry in `sunset4j.endpoints` replaces both.
- Calls rejected by Spring Security never reach Sunset4j, so they are neither announced nor counted.
- The client module sees `RestClient`, `RestTemplate` and `WebClient` beans and whatever is built from Boot's builder
  beans. For clients you create by hand, add `DeprecationInterceptor` or `DeprecationExchangeFilter`.
- Any interceptor on `RestClient` or `RestTemplate`, including this one, makes Spring buffer request bodies in memory.
  If you stream large uploads, use a client that is not a bean.

## Building

```bash
./gradlew build
```

Main code is compiled against Boot 3.2. Tests run on Boot 3.5 unless told otherwise:

```bash
./gradlew build -PbootVersion=4.2.0 -PtestJavaVersion=21
```

```bash
./gradlew :sunset4j-spring-boot-starter:jmh
```

## Licence

[Apache 2.0](LICENSE)
