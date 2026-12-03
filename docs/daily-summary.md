# Daily summary

Each instance logs the endpoints that are close to their sunset date, so that nobody has to remember to look. The
logger is `sunset4j`.

**At startup**, with dates only:

```
INFO sunset4j : GET /v1/users/{id} sunsets on 2027-03-01 (60 days). Brownouts (on) start on 2027-01-30.
```

**Every 24 hours after that**, with up to 10 callers of the last 24 hours, so that you know whom to contact:

```
WARN sunset4j : GET /v1/users/{id} sunsets on 2027-03-01 (60 days). Brownouts (on) start on 2027-01-30. Called on this instance in the last 24 hours by billing-svc, mobile-ios/4.2.
```

If nobody called, the line is logged at `INFO` and says so. That is only true of this instance: others may
have had calls.

## When an endpoint appears

30 days before its first [brownout](brownouts.md) step. With the default schedule, that is **60 days before the sunset
date**, even if brownouts are off. Endpoints past their date stay in the summary until you delete them.

To be reminded earlier, raise `sunset4j.summary.nudge-before-brownout`. To turn the summary off, set
`sunset4j.summary.enabled` to `false`.

An instance that never runs for 24 hours only logs the startup lines. Use the [log lines or metrics](usage.md) there.
