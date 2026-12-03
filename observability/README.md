# Dashboard, alerts and queries

Use these to answer "who still calls this endpoint, across all instances?" and "can I delete it?".

| File | What it is |
| --- | --- |
| [`prometheus-rules.yml`](prometheus-rules.yml) | Recording rules and two alerts. Add it to `rule_files` in Prometheus |
| [`prometheus-rules.test.yml`](prometheus-rules.test.yml) | Unit tests for the rules, run with `promtool test rules` |
| [`grafana-dashboard.json`](grafana-dashboard.json) | Dashboard. Import it in Grafana; it does not need the rules |

To see them with the sample apps running, start the local stack and open <http://localhost:3001/d/sunset4j>:

```bash
docker compose -f samples/observability/docker-compose.yml up
```

## Is it safe to remove?

With the rules loaded, this lists the endpoints that nobody called for 14 days:

```
sunset4j:safe_to_remove:14d
```

And this lists who still calls one:

```
sunset4j:active_callers:14d{http_route="/v1/users/{id}"}
```

Do not shorten this to `increase(sunset4j_deprecated_calls_total[14d]) > 0` and take "no result" as a yes:

- `increase()` does not see the first call counted by a new series, so a caller that calls once a week can be missed.
- No result is also what you get when the service was not monitored, or the route is misspelt. The rule only reports
  endpoints that published metrics in at least 95% of the hours.

Prometheus must keep at least 14 days of data. It keeps 15 by default.

Calls refused with `410` count as calls: that caller is still there. Dry-run brownouts count too.

## Metrics

| Prometheus name | Labels | From |
| --- | --- | --- |
| `sunset4j_deprecated_calls_total` | `method`, `http_route`, `caller`, `outcome`, `sunset` | Provider |
| `sunset4j_endpoint_sunset_time_seconds` | `method`, `http_route` | Provider; exists even if nobody calls |
| `sunset4j_client_deprecated_calls_total` | `host`, `method`, `path`, `sunset` | Client module |

`outcome` is `served`, `brownout_dry_run`, `brownout` or `gone`. `method` is `*` for a mapping that accepts any.

## Log search

Every instance writes `sunset4j.usage` lines, so a log search works without any metrics system. The line is the log
message; if your logs are not JSON already, the examples below cut it out first.

### Splunk

Who called in the last 14 days:

```
index=* "sunset4j.usage" earliest=-14d
| rex field=_raw "(?<usage>\{\"event\":\"sunset4j.usage\".*\})"
| spath input=usage
| stats sum(calls) AS calls, max(_time) AS last_seen BY route, caller
| convert ctime(last_seen)
| sort route, -calls
```

### Elasticsearch and Kibana

The same in ES|QL, assuming the line is in `message`:

```
FROM logs-*
| WHERE @timestamp > NOW() - 14 days AND message LIKE "*sunset4j.usage*"
| GROK message """"route":"%{DATA:route}","caller":"%{DATA:caller}","calls":%{NUMBER:calls:long}"""
| STATS calls = SUM(calls), last_seen = MAX(@timestamp) BY route, caller
| SORT route, calls DESC
```

An empty result is only good news if the service was running and its logs arrived. Check that first. An instance that
is killed without a normal shutdown loses up to one interval of counts (an hour by default).

## Traces

If the OpenTelemetry API is present, the server span of each deprecated call carries `sunset4j.route`,
`sunset4j.caller`, `sunset4j.outcome` and `sunset4j.sunset`. Search for spans that have `sunset4j.route` to find the
upstream request behind a call.
