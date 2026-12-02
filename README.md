# Sunset4j

Retire APIs without breaking anyone.

Sunset4j is a Spring Boot library for retiring an endpoint. The provider announces the date, sees who still calls, and
answers `410 Gone` once the date has passed. Callers get a warning in their own logs.

It needs Java 17+ and Spring Boot 3.2+ or 4, with Spring MVC on the provider side. No database or metrics system is
required.

> **Status: 0.1.0-SNAPSHOT.** Not on Maven Central yet. Run `./gradlew publishToMavenLocal` and add `mavenLocal()` to
> your repositories to try it.

## Quick start

### Provider: mark the endpoint

```groovy
implementation 'io.github.kairos-tools:sunset4j-spring-boot-starter:0.1.0-SNAPSHOT'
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
implementation 'io.github.kairos-tools:sunset4j-client:0.1.0-SNAPSHOT'
```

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

`curl -i localhost:8080/v0/users/42` shows a retired endpoint.

## Who still calls?

Each instance counts calls in memory and writes one log line per endpoint, caller and outcome every hour, and once more
on shutdown. `outcome` is `served` or `gone`.

```json
{"event":"sunset4j.usage","route":"GET /v1/users/{id}","caller":"billing-svc","calls":1284,"outcome":"served","sunset":"2027-03-01","daysLeft":90,"instance":"users-7f9c-2"}
```

`/actuator/deprecations` shows the same for **this instance since it started**. Like most actuator endpoints it is not
exposed over the web until you list it in `management.endpoints.web.exposure.include`. `safeToRemove` is always `null`:
one instance cannot know that. Search your central logs instead. Calls refused with `410` still count as calls.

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

## Stop refusing calls in a hurry

Set `sunset4j.enforcement.enabled` to `false`. The property is read on every affected call, so a refreshed config source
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
| `sunset4j.enforcement.enabled` | `true` | Off switch for `410`, read live |
| `sunset4j.route-header` | `true` | Send `Sunset4j-Route`, which lets clients warn per endpoint instead of per URL |
| `sunset4j.caller-id.sources` | `oauth-client-id, header:X-Client-Id, mtls, user-agent` | Where to look for the caller |
| `sunset4j.caller-id.oauth-claims` | `client_id, azp, cid` | Claims holding the client ID |
| `sunset4j.max-callers-per-endpoint` | `1000` | Further callers are counted as `other` |
| `sunset4j.max-callers` | `10000` | The same, across all endpoints |
| `sunset4j.instance-id` | host name | `instance` in log lines |
| `sunset4j.sinks.logging.enabled`, `.interval` | `true`, `1h` | The log sink |
| `sunset4j.sinks.custom.enabled`, `.interval` | `true`, `1h` | `UsageSink` beans |
| `sunset4j.client.enabled` | `true` | Turns the client side off |
| `sunset4j.client.warn-interval` | `1h` | How often to repeat a warning |

## Good to know

- An invalid `@Sunset`, such as a sunset date before the deprecation date, stops the application from starting.
- A failure inside Sunset4j never fails a request. It is logged and counted as `internalErrors` in the report.
- `@Sunset` on a method replaces the one on its class completely.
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
