# Usage tracking

Each instance counts calls to deprecated endpoints in memory, per endpoint, [caller](callers.md) and outcome. No
database is needed.

| Outcome | Meaning |
| --- | --- |
| `served` | The call was answered as usual |
| `brownout_dry_run` | Served, but a [brownout](brownouts.md) would have refused it |
| `brownout` | Refused by a brownout |
| `gone` | Refused because the [sunset date has passed](after-sunset.md) |

A refused call still counts as a call: that caller is still there.

## Log lines

Every hour, and once more on shutdown, each instance logs one line per endpoint, caller and outcome that had calls. The
logger is `sunset4j.usage`, at `INFO`:

```json
{"event":"sunset4j.usage","route":"GET /v1/users/{id}","caller":"billing-svc","calls":1284,"outcome":"served","sunset":"2027-03-01","daysLeft":90,"instance":"users-7f9c-2"}
```

`calls` is the number since the previous line, so you can add lines up across instances and time. Ready-made
[Splunk and Elasticsearch searches](../observability/README.md#log-search) do that.

`instance` is the host name. Set `sunset4j.instance-id` to use something else.

## The report

`/actuator/deprecations` shows what **this instance has seen since it started**. Like most actuator endpoints, it is
not available over the web until you expose it:

```yaml
management:
  endpoints:
    web:
      exposure:
        include: health, deprecations
```

```json
{
  "scope": "instance",
  "trackingSince": "2026-12-03T01:26:53.674238Z",
  "internalErrors": 0,
  "brownouts": "on",
  "endpoints": [
    {
      "endpoint": "GET /v1/users/{id}",
      "deprecatedSince": "2026-12-01",
      "sunset": "2027-03-01",
      "daysLeft": 88,
      "replacement": "/v2/users/{id}",
      "docs": "https://docs.example.com/migrate-users",
      "brownoutShare": 0.0,
      "callers": [
        {
          "id": "billing-svc",
          "calls": 1284,
          "refused": 0,
          "firstSeen": "2026-12-03T01:26:54.388Z",
          "lastSeen": "2026-12-03T09:12:07.120Z"
        }
      ],
      "unknownShare": 0.0,
      "safeToRemove": null
    }
  ]
}
```

| Field | Meaning |
| --- | --- |
| `endpoint` | HTTP method and path, and the API version if there is one. Handlers that differ only by media type, header or parameter are listed as one, unless their dates or links differ |
| `internalErrors` | Failures inside Sunset4j. They never fail a request |
| `brownouts` | `off`, `dry-run`, `on`, or `paused` by the [off switch](after-sunset.md#stop-refusing-calls-in-a-hurry) |
| `brownoutShare` | Share of time each caller is scheduled to be refused right now, from 0 to 1 |
| `unknownShare` | Share of calls without a usable caller name, from 0 to 1 |
| `safeToRemove` | Always `null`. One instance cannot know; [central logs or metrics](../observability/README.md#is-it-safe-to-remove) can |

## Your own sink

Define a `UsageSink` bean to send usage anywhere else:

```java
@Bean
UsageSink auditSink(AuditClient audit) {
    return event -> audit.send(event.endpoint(), event.caller(), event.sunsetDate(), event.count());
}
```

The event also has `outcome()` and `lastSeen()`. `count()` is the number of calls since the previous event.

- Sinks are called every hour (`sunset4j.sinks.custom.interval`) and on shutdown, each on its own background
  thread. They may be slow without affecting requests or each other.
- If a sink throws, the same calls are sent again next time, so **a call can be delivered twice, for example when the
  sink stored the event before it failed**.

## Limits

- **An instance killed without a normal shutdown loses what it has not sent yet**, up to one interval. On a normal
  shutdown, sinks get up to 5 seconds.
- At most 1,000 callers per endpoint and 10,000 in total are counted by name. Further ones are added up as `other`.
  See `sunset4j.max-callers-per-endpoint` and `sunset4j.max-callers`.
- An interval below one millisecond stops the application from starting.
