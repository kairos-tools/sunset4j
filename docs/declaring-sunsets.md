# Declaring sunsets

There are three ways to say that an endpoint is going away. They can be mixed.

| Way | Use it when |
| --- | --- |
| [`@Sunset`](#with-the-annotation) | You own the controller |
| [`sunset4j.endpoints`](#in-configuration) | You cannot annotate it, or want to move a date without a release |
| [Spring's API versions](#with-spring-framework-7-api-versions) | You are on Boot 4 and deprecate versions there already |

If several apply to one endpoint, the strongest wins: Spring's dates, then configuration, then `@Sunset` on the method,
then `@Sunset` on the class. Apart from Spring's, they are never merged: the winner replaces the others completely.

Only Spring MVC `@RequestMapping` methods (`@GetMapping` and so on) can be retired, not functional routes or static
files.

## With the annotation

```java
@GetMapping("/v1/users/{id}")
@Sunset(
    date = "2027-03-01",
    deprecatedSince = "2026-12-01",
    replacement = "/v2/users/{id}",
    docs = "https://docs.example.com/migrate-users")
public UserV1 getUser(@PathVariable String id) { ... }
```

| Attribute | Required | Meaning |
| --- | --- | --- |
| `date` | Yes | First day the endpoint is gone, `yyyy-MM-dd`. **It goes away at midnight UTC** |
| `deprecatedSince` | No | Day it was deprecated, `yyyy-MM-dd`. Without it, no `Deprecation` header is sent |
| `replacement` | No | What to call instead: a path that starts with `/`, or an absolute URL |
| `docs` | No | Absolute `http` or `https` URL of the migration guide |

On a class, it covers every endpoint of the controller.

**A date in the past takes effect at once**: the endpoint answers [`410 Gone`](after-sunset.md) as soon as you deploy.

### Replacement links

`replacement` can use the path variables of the endpoint. `/v2/users/{id}` becomes `/v2/users/42` in the response, with
the value URL-encoded. `{*path}` is filled from a variable that covers several segments: for a call to `/v1/files/a/b`,
`/v2/files/{*path}` becomes `/v2/files/a/b`.

Write paths without the context path; it is added for you. If the endpoint has no variable of that name, a
warning is logged at startup and responses do not link to the replacement.

## In configuration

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

The last four keys mean the same as in the annotation.

`path` is compared with the path pattern of your mappings, not with request URLs:

| `path` | Covers | Does not cover |
| --- | --- | --- |
| `/users/{id}` | `/users/{id}`, `/users/{userId}` | `/users/me` |
| `/users/*` | `/users/{id}`, `/users/me` | `/users/{id}/orders` |
| `/users/**` | `/users` and everything below it | |

- **The first matching entry wins**, so put specific entries first.
- An entry with a method also applies to a mapping that accepts any method, but only for calls with that method.
- An entry that matches nothing is logged as `sunset4j.endpoints[0] matches no endpoint of this application.` You also
  see this if earlier entries already cover everything it would match.
- **An entry retires every handler of the path**, including newer ones that differ only by API version, media type,
  header or parameter. A warning at startup names them. To retire only some, put `@Sunset` on those methods and make
  sure that no entry matches the path.
- Actuator endpoints and Boot's error page are never matched, not even by `/**`.

## With Spring Framework 7 API versions

On Boot 4, versions you deprecate in Spring's own configuration are picked up, so the dates live in one place:

```java
@Bean
ApiVersionDeprecationHandler deprecations() {
    var handler = new StandardApiVersionDeprecationHandler();
    handler.configureVersion("1.0").setSunsetDate(ZonedDateTime.parse("2027-03-01T00:00:00Z"));
    return handler;
}
```

Spring alone only announces the deprecation. With Sunset4j, each endpoint that serves such a version also gets tracking,
the report, brownouts and, **after the sunset date, `410 Gone`**. To leave Spring's deprecations alone, set
`sunset4j.api-versions.enabled` to `false`.

- **Route name:** the version becomes part of it: `GET /users/{id} (version 1.0.0)`.
- **Headers:** Spring writes its own as before. Sunset4j only adds what Spring has no value for.
- **Replacement:** Spring has no setting for it. Put `@Sunset` on the method as well to add one. If the dates differ,
  Spring's are used and a warning is logged.
- **Time of day:** if the sunset is not at midnight UTC, calls are refused from the next midnight UTC, never before the
  announced time.

What is not covered:

- A version without a sunset date is not tracked. This is logged at startup.
- Versions are found in mappings, in `spring.mvc.apiversion.supported` and as the default version. Those added only with
  `addSupportedVersions` in code are not found.
- If you limit a deprecation with `setRequestPredicate`, it can look at the method and path. Deprecations that depend on
  anything else, such as a header, may not be found.

## Mistakes stop the application from starting

A misspelt date should not be found in production, so these fail at startup, all listed together under `Invalid sunset`:

- a date that is not a valid `yyyy-MM-dd`
- a sunset date before the deprecation date
- a `replacement` that is neither a path starting with `/` nor an absolute URL
- a `docs` value that is not an absolute `http` or `https` URL
- in configuration, an unknown HTTP method or an invalid path pattern
