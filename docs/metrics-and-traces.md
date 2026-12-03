# Metrics and traces

Sunset4j uses Micrometer and OpenTelemetry if your application has them. It adds neither.

## Metrics

Needs a Micrometer `MeterRegistry` bean, which Spring Boot Actuator provides. If there are several, one must be primary.

| Micrometer name | Type | Tags |
| --- | --- | --- |
| `sunset4j.deprecated.calls` | Counter | `method`, `http.route`, `caller`, `outcome`, `sunset` |
| `sunset4j.endpoint.sunset.time` | Gauge, seconds since 1970 | `method`, `http.route` |

In Prometheus:

```
sunset4j_deprecated_calls_total{caller="billing-svc",http_route="/v1/users/{id}",method="GET",outcome="served",sunset="2027-03-01"} 1.0
sunset4j_endpoint_sunset_time_seconds{http_route="/v1/users/{id}",method="GET"} 1.8038592E9
```

- The gauge exists even if nobody calls, so "no calls" and "not monitored" can be told apart. If handlers of one route
  have different dates, it shows the earliest.
- `outcome` is explained in [Usage tracking](usage.md). `method` is `*` for a mapping that accepts any.
- The counter is updated every 10 seconds (`sunset4j.sinks.metrics.interval`), not on the request path.
- The number of `caller` values is [limited](usage.md#limits). Where callers can choose their own name, such as with
  `X-Client-Id`, consider lowering `sunset4j.max-callers-per-endpoint`.

To turn both off, set `sunset4j.sinks.metrics.enabled` to `false`.

[Dashboard, alerts and queries](../observability/README.md) has a Grafana dashboard, Prometheus alerts and a tested
"safe to remove" query. The [client module](client.md#metrics) has a counter of its own.

## Traces

If the OpenTelemetry API is present, the current span of each deprecated call gets these attributes:

| Attribute | Example |
| --- | --- |
| `sunset4j.route` | `GET /v1/users/{id}` |
| `sunset4j.caller` | `billing-svc` |
| `sunset4j.outcome` | `served` |
| `sunset4j.sunset` | `2027-03-01` |

Search for spans that have `sunset4j.route` to find the request behind a call. To turn this off, set
`sunset4j.sinks.otel.enabled` to `false`.
