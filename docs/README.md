# Sunset4j reference

New here? Start with the [quick start](../README.md#quick-start). These pages describe each feature in full.

**On the provider**

| Page | Answers |
| --- | --- |
| [Declaring sunsets](declaring-sunsets.md) | How do I mark an endpoint: by annotation, in configuration, or with Spring 7 API versions? |
| [Response headers](response-headers.md) | What do callers see, and when? |
| [Caller identification](callers.md) | Where do the caller names come from, and what is never recorded? |
| [Usage tracking](usage.md) | Who still calls? Log lines, the `/actuator/deprecations` report and your own sinks |
| [Daily summary](daily-summary.md) | What is logged at startup and once a day? |
| [Brownouts](brownouts.md) | How do I fail some calls on purpose before the date? |
| [After the sunset date](after-sunset.md) | What does `410 Gone` look like, and how do I stop it in a hurry? |
| [Metrics and traces](metrics-and-traces.md) | What do Micrometer and OpenTelemetry get? |

**On the consumer**

| Page | Answers |
| --- | --- |
| [Client module](client.md) | How do I find out that I call something deprecated? |

**Everything else**

| Page | Answers |
| --- | --- |
| [Settings](settings.md) | Every property and its default |
| [Dashboard, alerts and queries](../observability/README.md) | Who calls across all instances, and is it safe to remove? |
| [Changelog](../CHANGELOG.md) | What is in each version? |
| [Releasing](releasing.md) | For maintainers: how does a version get to Maven Central? |
