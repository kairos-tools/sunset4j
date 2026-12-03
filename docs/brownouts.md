# Brownouts

A brownout fails some calls on purpose before the sunset date. Callers who missed every warning notice while the
endpoint can still come back. Brownouts are **off by default**.

## Turning them on

1. **Look at `unknownShare`** in [the report](usage.md#the-report). Callers without a name are refused together.
2. **Start with a dry run.** Every call is still served, but what would have been refused is logged and counted as
   `brownout_dry_run`:

   ```yaml
   sunset4j:
     brownout:
       enabled: true
       dry-run: true           # the default
       schedule:               # the default
         30d: 0.01
         14d: 0.05
         7d: 0.25
       allowlist: [payments-core, /v1/status/**]
   ```

3. **Set `dry-run: false`** when the result looks right.

## How the schedule works

`30d: 0.01` means: from 30 days before the sunset date, refuse each caller 1% of the time.

| Step | Share | Each caller is refused for about |
| --- | --- | --- |
| 30 days before | 1% | 14 minutes a day |
| 14 days before | 5% | 1 hour 12 minutes a day |
| 7 days before | 25% | 6 hours a day |

**It is a share of time, not of requests.** Time is cut into 5-minute windows. In each window, a caller is refused on
every call to an endpoint or on none, so retries do not hide it. Callers have their turn in different windows.

Every instance decides the same, without talking to the others, from the endpoint, the caller and the time. This is why
`sunset4j.brownout.window` and `schedule` must be the same on all instances.

A schedule of your own replaces the default one completely. Shares are between 0 and 1 and may not fall as the date
comes closer; otherwise the application does not start.

## What the caller sees

`410 Gone` with the usual [headers](response-headers.md), `Cache-Control: no-store`, and a body that says it was on
purpose:

```json
{
  "type": "https://docs.example.com/migrate-users",
  "title": "Endpoint sunsetting",
  "status": 410,
  "detail": "GET /v1/users/{id} will be retired on 2027-03-01. This call was failed on purpose (brownout). Use /v2/users/{id}.",
  "replacement": "/v2/users/42"
}
```

## What you see

At most once an hour per endpoint:

```
INFO sunset4j : Brownout: calls from mobile-ios to GET /v1/users/{id} are refused until 2027-02-03T01:25:00Z. Other callers have their turn at other times.
```

In a dry run it starts with `Brownout (dry run)` and says `would be refused`. The report and the
[metrics](metrics-and-traces.md) count refused calls per caller.

## Who is never refused

- **Callers on the allowlist**, by the name in the report. `mobile-ios` also covers `mobile-ios/4.2`.
- **Paths on the allowlist.** Entries that start with `/` are path patterns, without the context path.
- **Anyone, before `deprecatedSince`.**

The allowlist ends with the sunset date: after it, everyone gets [`410`](after-sunset.md).

## Good to know

- If you add `@Sunset` with a date only a week away, brownouts start at once, at that step's share.
- A caller that calls once a day may never hit a window. The [daily summary](daily-summary.md) still names it.
- To stop brownouts at once, use the [off switch](after-sunset.md#stop-refusing-calls-in-a-hurry).
