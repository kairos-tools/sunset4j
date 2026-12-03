# Caller identification

Every call is counted under a caller name. The sources are tried in order, and the first usable value wins:

| Source | Value | Can the caller fake it? |
| --- | --- | --- |
| `oauth-client-id` | `client_id`, `azp` or `cid` claim of a token verified by Spring Security's resource server | No |
| `header:X-Client-Id` | The header. Any header name works | Yes |
| `mtls` | Common name (`CN`) of the client certificate, the most specific one if there are several, if your application terminates TLS itself | No, if the server verifies certificates |
| `user-agent` | `product/version`, for example `mobile-ios/4.2` | Yes |

If nothing is usable, the caller is `unknown`. To change the order, or to use another header or claim:

```yaml
sunset4j:
  caller-id:
    sources: [oauth-client-id, "header:X-Service-Name"]
    oauth-claims: [azp]
```

An unknown source stops the application from starting. `oauth-client-id` is ignored if Spring Security's resource server
is not on the classpath.

## What is never recorded

Names end up in logs, metrics and reports, so values that look sensitive are **skipped, never shortened**, and the next
source is tried:

- tokens: anything starting with `eyJ`, `Bearer`, `Basic` and similar, or with 40 or more letters and digits in a row
- anything containing `@`, such as an email address
- IP addresses
- anything longer than 128 characters

Other unusual characters become `_`. This is a safety net, not a guarantee: a short secret in `X-Client-Id` looks like
any other name.

A `User-Agent` that only names an HTTP library, tool or browser, such as `okhttp`, `curl` or `Mozilla`, is skipped too,
because it does not say who is calling.

## Reducing `unknown`

[The report](usage.md#the-report) shows the share of unidentified calls per endpoint as `unknownShare`. Keep an eye on
it before you turn on [brownouts](brownouts.md): all unidentified callers count as one and are refused together.

The quickest fix is usually to have your own services send `X-Client-Id` or a `User-Agent` of their own.

## Your own rule

Define a `CallerResolver` bean. It replaces all configured sources:

```java
@Bean
CallerResolver callerResolver() {
    return request -> CallerId.clean(request.getHeader("X-Tenant")).orElse(CallerId.UNKNOWN);
}
```

Pass anything that comes from the request through `CallerId.clean`, which applies the rules above. If the bean
throws, the call is counted as `unknown` and not browned out.
