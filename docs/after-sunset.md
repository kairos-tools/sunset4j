# After the sunset date

**From midnight UTC on the sunset date, calls get `410 Gone`** and your controller is no longer called:

```
HTTP/1.1 410
Deprecation: @1767225600
Sunset: Mon, 01 Jun 2026 00:00:00 GMT
Link: </v2/users/42>; rel="successor-version"
Sunset4j-Route: GET /v0/users/{id}
Cache-Control: no-store
Content-Type: application/problem+json
```

```json
{
  "type": "about:blank",
  "title": "Endpoint retired",
  "status": 410,
  "detail": "GET /v0/users/{id} was retired on 2026-06-01. Use /v2/users/{id}.",
  "replacement": "/v2/users/42"
}
```

The body follows [RFC 9457](https://www.rfc-editor.org/rfc/rfc9457). `type` is the `docs` URL, if there is one. Calls
are still counted, as `gone`, so you can see who has not moved before you
[delete the code](../observability/README.md#is-it-safe-to-remove).

## Keep serving instead

```yaml
sunset4j:
  after-sunset: warn-only
```

Calls are served after the date, and at most once an hour per endpoint this is logged:

```
WARN sunset4j : GET /v0/users/{id} passed its sunset date 2026-06-01 but is still being called and served.
```

This does not affect [brownouts](brownouts.md), which happen before the date and are off by default.

## Stop refusing calls in a hurry

One switch stops both `410` after the sunset date and brownouts. Calls are still announced and counted.

**For all instances**, set `sunset4j.enforcement.enabled` to `false`. It is read on every affected call, so a
configuration source that is refreshed at runtime takes effect without a restart. If the value cannot be read, calls are
served.

**For one running instance**, expose the `sunsetenforcement` actuator endpoint:

```bash
curl -X POST localhost:8080/actuator/sunsetenforcement -H 'Content-Type: application/json' -d '{"enabled":false}'
```

```json
{"enabled":false,"source":"override"}
```

| Request | Effect |
| --- | --- |
| `GET` | Shows the current state. `source` is `property` or `override` |
| `POST` with `{"enabled":false}` or `{"enabled":true}` | Overrides the property on this instance |
| `DELETE` | Goes back to the property |

The override is lost on restart. **Protect this endpoint**: whoever can reach it can bring retired endpoints back. It is
separate from the report, so that you can expose one without the other.
