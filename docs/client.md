# Client module

Tells a consumer, in its own logs, that it calls something deprecated. It works with **any server that sends
`Deprecation` or `Sunset`**, not only Sunset4j.

```groovy
implementation 'io.github.kairos-tools:sunset4j-client:0.3.0-RC1'
```

```
WARN sunset4j : GET https://users.internal/v1/users/42 is deprecated and sunsets on 2027-03-01 (90 days). Use /v2/users/42. Guide: https://docs.example.com/migrate-users
```

The module only reads response headers. It never changes or fails a call.

## Which clients are watched

`RestClient`, `RestTemplate` and `WebClient`, if they are beans or built from one of Spring Boot's builder beans:

```java
@Bean
RestClient usersClient(RestClient.Builder builder) {
    return builder.baseUrl("https://users.internal").build();
}
```

**On Spring Boot 4,** the builder beans come from their own starters: add `spring-boot-starter-restclient` for
`RestClient` and `RestTemplate`, or `spring-boot-starter-webclient` for `WebClient`. Without them, the example above
fails at startup because there is no `RestClient.Builder` bean.

For clients you create by hand, add the interceptor or filter yourself. Both are beans:

```java
RestClient.builder().requestInterceptor(deprecationInterceptor).build();
WebClient.builder().filter(deprecationExchangeFilter).build();
```

**If you stream large uploads:** any interceptor on `RestClient` or `RestTemplate`, including this one, makes Spring
buffer request bodies in memory. Use a client that is not a bean for those.

## How often it warns

Once per endpoint per hour (`sunset4j.client.warn-interval`). Servers with Sunset4j name the endpoint in
`Sunset4j-Route`. For others, path segments that look like an ID or an email address are treated as variable, so
`/users/42` and `/users/43` are one endpoint.

URLs are logged without query string and credentials. The path is logged as it was called.

## Metrics

If Micrometer is present, **every** deprecated call is counted, not only those that are logged:

| Name | Tags |
| --- | --- |
| `sunset4j.client.deprecated.calls` | `host`, `method`, `path`, `sunset` |

`path` is the route or the path with variable segments as `{}`. After 1,000 different endpoints, further ones are
counted as `other`. `sunset` is `unknown` if the server sent no date, or one that cannot be read.

## Turning it off

Set `sunset4j.client.enabled` to `false`, or `sunset4j.client.metrics.enabled` to `false` for the counter only.
