# Sunset4j

Retire APIs without breaking anyone.

Sunset4j is a Spring Boot library for retiring an endpoint. The provider announces the date, sees who still calls, can
fail a few calls on purpose as the date comes closer, and answers `410 Gone` once it has passed. Callers get a warning
in their own logs.

It needs Java 17+ and Spring Boot 3.2+ or 4, with Spring MVC on the provider side. No database or metrics system is
required.

> **Status: 0.3.0-RC1**, a release candidate on Maven Central. Until 1.0, settings and classes may change between minor
> versions. The [changelog](CHANGELOG.md) lists such changes.

## Quick start

### Provider: mark the endpoint

```groovy
implementation 'io.github.kairos-tools:sunset4j-spring-boot-starter:0.3.0-RC1'
```

```xml
<dependency>
  <groupId>io.github.kairos-tools</groupId>
  <artifactId>sunset4j-spring-boot-starter</artifactId>
  <version>0.3.0-RC1</version>
</dependency>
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
implementation 'io.github.kairos-tools:sunset4j-client:0.3.0-RC1'
```

With Maven, use the artifact `sunset4j-client`.

```
WARN sunset4j : GET https://users.internal/v1/users/42 is deprecated and sunsets on 2027-03-01 (90 days). Use /v2/users/42. Guide: https://docs.example.com/migrate-users
```

The warning appears once per endpoint per hour, for any server that sends `Deprecation` or `Sunset`.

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

## Features

| Feature | In short |
| --- | --- |
| [Declaring sunsets](docs/declaring-sunsets.md) | With `@Sunset`, in configuration, or from Spring Framework 7's API versions |
| [Response headers](docs/response-headers.md) | Standard `Deprecation`, `Sunset` and `Link` headers on every response |
| [Caller identification](docs/callers.md) | From an OAuth client, header, client certificate or `User-Agent`. Never tokens, emails or IP addresses |
| [Usage tracking](docs/usage.md) | Hourly JSON log lines, the `/actuator/deprecations` report, and your own sinks |
| [Daily summary](docs/daily-summary.md) | Logs which dates come close and who still calls |
| [Brownouts](docs/brownouts.md) | Fail a growing share of calls on purpose before the date. Off by default, and a dry run first |
| [After the sunset date](docs/after-sunset.md) | `410 Gone` with a pointer to the replacement |
| [Metrics and traces](docs/metrics-and-traces.md) | Micrometer and OpenTelemetry, if present |
| [Dashboard, alerts and queries](observability/README.md) | Grafana, Prometheus, Splunk and Elasticsearch, including "is it safe to remove?" |
| [Client module](docs/client.md) | Warns consumers about any server that announces a deprecation |

[Settings](docs/settings.md) lists every property. The [reference index](docs/README.md) has everything else.

## Know before you deploy

- **Refusing too much?** Set `sunset4j.enforcement.enabled` to `false`. It stops brownouts and `410` after the sunset
  date. [How to do it without a restart](docs/after-sunset.md#stop-refusing-calls-in-a-hurry).
- An invalid `@Sunset`, such as a sunset date before the deprecation date, stops the application from starting.
- A failure inside Sunset4j never fails a request. It is logged and counted as `internalErrors` in the report.
- Calls rejected by Spring Security never reach Sunset4j, so they are neither announced nor counted.
- Counts are kept in memory per instance. To see all instances together, use your central logs or metrics.
- The client module makes `RestClient` and `RestTemplate` beans
  [buffer request bodies in memory](docs/client.md#which-clients-are-watched), which matters for large uploads.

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

[Releasing](docs/releasing.md) describes how a version gets to Maven Central.

## Licence

[Apache 2.0](LICENSE)
