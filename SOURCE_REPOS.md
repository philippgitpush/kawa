# Kawa source repositories

Create a standalone `manifest.json` outside the app. Kawa reads HTML or JSON; it doesn’t run page scripts to populate listings. No browser tools or MCP needed.

## Inspect first

Use HTTP GET or pasted responses. Trace one course from Home → Details → module → lesson → playback. Check that Search and category listings return the same course ID. For standalone videos, go straight from Details to playback.

If a fetch returns Markdown, a challenge or an empty shell, ask for a small sanitized HTML/JSON sample or a documented API. Don’t guess selectors or endpoints. Never include credentials, cookies or temporary playback URLs.

**Assistant output:** Return one complete `manifest.json` (no comments or placeholders for missing sections), one ID trace and any untested steps. Use only supported keys. If essential evidence is missing, ask for that response instead of claiming the file works.

## Example manifest

Replace the fictional URL, paths and selectors with observed values. Keep IDs stable and bump the repository and changed source versions on updates.

```json
{
  "schemaVersion": 1,
  "id": "example-repo",
  "name": "Example Repository",
  "version": "1.0.0",
  "sources": [{
    "id": "example-courses",
    "name": "Example Courses",
    "version": "1.0.0",
    "kind": "series",
    "baseUrl": "https://example.com/",
    "idRules": {"media": {"type": "pathSegment", "marker": "course/"}},
    "mediaMap": {
      "anchorSelector": "a.item",
      "title": [{"css": ".title"}],
      "poster": {"sources": [{"selector": "img"}]}
    },
    "home": {"rows": [{
      "containerSelector": "section.row",
      "title": {"selectors": "h2"},
      "itemQueries": [{"selector": "a.item"}]
    }]},
    "search": {"sources": [{
      "type": "html",
      "request": {"url": "${baseUrl}search", "query": {"q": "${query}"}},
      "itemSelector": "a.item"
    }]},
    "genres": {"items": [{"id": "topic/science", "name": "Science"}]},
    "genre": {"itemSelector": "a.item"},
    "details": {
      "title": [{"css": "h1"}],
      "overview": [{"css": ".description"}],
      "seasons": {"selector": "a.module", "pathRegex": "/module/", "numberRegex": "/module/(\\d+)"}
    },
    "episodes": {
      "rowSelector": "a.lesson",
      "href": [{"attr": "href"}],
      "numberFromPathRegex": "/lesson/(\\d+)"
    },
    "servers": {
      "itemSelector": "a.server",
      "itemFields": {"playUrl": {"attr": "href"}, "provider": {"attr": "text"}, "language": {"constant": "English"}}
    },
    "resolve": {"type": "hoster"}
  }]
}
```

## Mapping rules

Choose an `idRules.media` rule based on which part of the link identifies the course:

| `type` | Use when | Example path → ID |
| --- | --- | --- |
| `pathSegment` | Keep `marker` and the next segment | `marker: "course/"` · `/course/astronomy/module/2` → `course/astronomy` |
| `lastSegment` | Keep the final segment with an optional `prefix` | `prefix: "course/"` · `/topics/astronomy` → `course/astronomy` |
| `fullPath` | Keep the whole path, optionally filtering by `requirePrefix` | `/library/course/42` → `library/course/42` |
| `regex` | Rewrite the path using `regex` and `replace` | `^learn/(.+)$` → `course/$1` maps `/learn/42` → `course/42` |

- Default requests append `media.id`, `genreId`, `seasonId` or `pageId` to `baseUrl`. `pageId` is the lesson path or standalone video ID.
- `genres` lists topics; `genre` lists courses in one topic. Map modules to `details.seasons` and lessons to `episodes`. For standalone videos, omit both and set `kind: "movie"` and `details.isMovie: true`.

### Extracting values

A value spec reads one field. Where the example uses an array of specs, put alternatives in priority order. Select relative to one card or row, not the entire page.

| Key | Use |
| --- | --- |
| `css`, `attr` | `{"css":"a.watch","attr":"href"}`; omit `css` for the current element. Default attribute: `text`. |
| `context` | Start at `self`, `anchor`, `parent`, `scope`, `doc` or `closest:.card`. |
| `jsonPath` | Read a dotted path relative to the current object, e.g. `info.name`. |
| `regex`, `group` | `{"attr":"href","regex":"lesson/(\\d+)","group":1}`. Escape backslashes in JSON. |
| `transforms`, `rule` | Clean values with `"transforms":["trim","lower"]` or apply a named ID rule with `"rule":"media"`. |
| `constant`, `fallback`, `default` | Fixed value, alternative spec(s), or final literal if extraction fails. |
| `all`, `distinct`, `take` | For list fields, collect matches, remove duplicates and limit the count. |

### Requests and placeholders

Override a section’s `request.url` when defaults don’t fit. Use `query` for parameters. Variables exist only at the relevant stage.

| Stage | Available examples |
| --- | --- |
| All requests | `${baseUrl}` ends in `/`; `${origin}` is scheme and host. |
| Search / topic | `${query}` in `query` parameters, `${queryEncoded}` in a URL path; `${genreId}` for one topic. |
| Details / lesson list | `${media.id}` for Details; `${seasonId}` for a module’s lessons. |
| Provider list / resolution | `${pageId}`, `${episodeId}` for lesson requests; `${server.playUrl}`, `${server.provider}` after selection. |

For different HTML cards, override `mediaMap` on a Home row or Search entry, but use `map` on `genre`. For a fixed HTML row heading use `"title":{"fallback":"Latest"}`. For HTML Search or `genre`, add `"pagination":{"param":"page","start":1,"nextSelector":"a[rel=next]"}` to the section. The first request omits the page parameter. JSON Search does not report a next page.

### JSON alternative

For `{"data":{"items":[{"path":"course/astronomy","name":"Astronomy"}]}}`, replace only `home` with this object. The path matches the HTML ID, so Details still requests `/course/astronomy`.

```json
{
  "request": {"url":"${baseUrl}api/latest"},
  "jsonRows": [{
    "title": {"constant":"Latest"}, "itemsPath":"data.items",
    "map": {"id":{"jsonPath":"path"}, "title":[{"jsonPath":"name"}]}
  }]
}
```

For a root array, replace `itemsPath` with `"arrayPath":"$"`. For JSON Search, use `type: "json"`, a `request`, `arrayPath: "data.items"` and the same mapping under `jsonMap`. For `genre.json`, use `arrayPath` and `map`.

### Playback choices

- `servers` lists choices; `resolve` handles one selection. Start with `hoster` for a supported player link. Never assume a page URL is playable media.
- For an authorized JSON provider list, use `servers.json` with `steps`, `arrayPath` and `fields.playUrl`. If the selected link itself returns JSON, `resolve` uses `type: "json"`, `steps`, `arrayPaths` and a top-level `playUrl` spec. Example step: `{"request":{"url":"${server.playUrl}"}}` during resolution.
- `siteGate` and `tokenExchange` are specialized integrations, not general fallbacks. If a required protocol isn’t supported, report what’s missing rather than inventing fields. A failed fetch alone doesn’t prove the app needs changes.

## Verify in Kawa

If you can’t host the file over HTTPS, give the user the complete JSON and ask them to:

1. Create a **public GitHub repository** and commit `manifest.json` at its root. Check for secrets before publishing.
2. In Kawa, open **Settings → Sources → Source repositories** and paste the repository URL (`https://github.com/owner/repo`). No raw file link is needed.

A direct HTTPS link to `manifest.json` also works. Enable the source and test listings, details, lesson order and playback.

`servers` lists choices; Kawa tries to play the selected `playUrl`. If verification appears, the user solves it in the in-app browser or follows the TV’s QR instructions, then confirms if prompted. The manifest doesn’t implement the browser.

Return the JSON and note what passed, failed or remains untested. HTTP success alone does not confirm video, audio or subtitles.
