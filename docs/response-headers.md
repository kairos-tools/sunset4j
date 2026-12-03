# Response headers

Every response of a deprecated endpoint announces the retirement:

```
Deprecation: @1796083200
Sunset: Mon, 01 Mar 2027 00:00:00 GMT
Link: </v2/users/42>; rel="successor-version"
Link: <https://docs.example.com/migrate-users>; rel="deprecation"
Sunset4j-Route: GET /v1/users/{id}
```

| Header | Sent if | Defined by |
| --- | --- | --- |
| `Deprecation` | `deprecatedSince` is set. The number is seconds since 1970 | [RFC 9745](https://www.rfc-editor.org/rfc/rfc9745) |
| `Sunset` | Always | [RFC 8594](https://www.rfc-editor.org/rfc/rfc8594) |
| `Link` with `successor-version` | `replacement` is set and could be filled in | [RFC 5829](https://www.rfc-editor.org/rfc/rfc5829) |
| `Link` with `deprecation` | `docs` is set | RFC 9745 |
| `Sunset4j-Route` | Always, unless `sunset4j.route-header` is `false` | Sunset4j |

`Sunset4j-Route` lets the [client module](client.md) warn once per endpoint instead of once per URL. It shows the path
pattern of your mapping to callers. If you do not want that, turn it off.

## Which responses carry them

- Successful responses, errors such as `500`, and the `410` of a [brownout](brownouts.md) or a
  [retired endpoint](after-sunset.md).
- **Not** calls rejected before they reach Spring MVC, for example by Spring Security. Those are not counted either.

For API versions deprecated in Spring's own configuration, Spring writes the headers and Sunset4j fills the gaps. See
[Declaring sunsets](declaring-sunsets.md#with-spring-framework-7-api-versions).
