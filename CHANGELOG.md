# Changelog

Versions follow [Semantic Versioning](https://semver.org). **While the version is 0.x, settings, classes, log fields and
metric names may change in a minor version.** Such changes are listed here.

## 0.3.0 - 2026-12-03

The first release on Maven Central, so it contains everything built so far. The library code is the same as in the
release candidate `0.3.0-RC1`.

It needs Java 17+ and Spring Boot 3.2+ or 4, with Spring MVC on the provider side.

### Provider: `sunset4j-spring-boot-starter`

- [Declare sunsets](docs/declaring-sunsets.md) with `@Sunset`, in configuration, or from the API versions of Spring
  Framework 7. Mistakes stop the application from starting.
- Standard [`Deprecation`, `Sunset` and `Link` headers](docs/response-headers.md) on responses of deprecated endpoints.
- [Caller names](docs/callers.md) from an OAuth client, header, client certificate or `User-Agent`.
- [Usage](docs/usage.md) per endpoint and caller, as JSON log lines, in `/actuator/deprecations`, and through your own
  `UsageSink` beans.
- A [daily summary](docs/daily-summary.md) of dates that come close and who still calls.
- [Brownouts](docs/brownouts.md), which fail some calls on purpose before the date. Off by default, and a dry run first.
- [`410 Gone`](docs/after-sunset.md) from the sunset date on, with an off switch that works without a restart.
- [Micrometer metrics and OpenTelemetry span attributes](docs/metrics-and-traces.md), if the application has those
  libraries.

### Consumer: `sunset4j-client`

- [Log warnings and a metric](docs/client.md) for calls to deprecated endpoints with `RestClient`, `RestTemplate` or
  `WebClient`. They work with any server that sends the standard headers.

### In the repository

- A [Grafana dashboard, Prometheus alerts, and log searches](observability/README.md) for Splunk and Elasticsearch.
- Sample provider and consumer applications.
