# Kawa Source Repositories

Kawa has no sources or content built in. Everything it shows comes from a **source
repository** that you add yourself.

Think of a source repository as a small recipe folder:

- Kawa already knows how to browse, search, display and play media.
- The repository tells Kawa **where** to find items and **how** to read a website.
- A repository is just JSON files and optionally some images.

You add it in Kawa under **Settings → Sources → Source repositories**. You can paste either:

- a link to a GitHub repository, or
- a direct link to a `manifest.json` file (for example `https://example.com/kawa/manifest.json`).

For a repository link, Kawa looks for `manifest.json` at the root and falls back to
`sources.json`. Repositories are cached on the TV and can be refreshed from the same screen.

## 1. Create the folder

```text
my-sources/
  manifest.json
  assets/
    example.webp
```

`manifest.json` describes the repository and lists its sources:

```json
{
  "schemaVersion": 1,
  "id": "my-sources",
  "name": "My Sources",
  "version": "1.0.0",
  "updatedAt": "2026-12-18",
  "sources": [
    { "id": "example", "name": "Example", "...": "..." }
  ]
}
```

| Field | What it is |
| --- | --- |
| `schemaVersion` | Always `1` for now. |
| `id` | A unique name for this repository. |
| `name`, `version`, `updatedAt` | Shown in Kawa and used to detect updates. |
| `sources` | One or more source definitions (see below). |

To publish an update, change the source data, raise `version`, and upload the file again.
Kawa fetches the newer manifest in the background. A source with the same `id` in a newer
repository replaces the older one.

## 2. Add a source

Each object in `sources` describes one website. The main parts are:

| Part | What it does |
| --- | --- |
| `id`, `name`, `version` | Identity and display name. Keep `id` stable across updates. |
| `minAppVersion` | Optional minimum Kawa version per source, e.g. `"1.7.0"`. Older builds supporting this field show the source in Settings but cannot enable it. Omit for no restriction. |
| `kind` | `anime`, `series` or `movie`. |
| `baseUrl` | Website root, for example `https://example.com/`. |
| `language`, `color`, `icon`, `darkText` | Optional look: language code, hex color, icon path, text contrast. |
| `mediaMap` | How to turn a link on the page into a media card (title, poster, id). |
| `idRules` | How to turn a URL into an item id (needed for links back to details). |
| `home` | The home screen: which sections to show and what items are in them. |
| `search` | Search URL and how to read the result list. |
| `genres`, `genre` | Category list and category pages. |
| `details` | How to read a detail page (title, description, year, seasons, images). |
| `episodes` | How to read the episode list for a season (series only). |
| `servers` | How to find playback entries (provider, language, URL). |
| `resolve` | How Kawa should turn a playback entry into a playable stream. |

### Complete small example

Here is a starting point. Replace the URLs and selectors with the ones from your site.

```json
{
  "id": "example",
  "name": "Example",
  "version": "1.0.0",
  "kind": "series",
  "baseUrl": "https://example.com/",
  "language": "en",
  "color": "#66C2FF",
  "icon": "assets/example.webp",

  "idRules": {
    "media": { "type": "pathSegment", "marker": "show/" },
    "genre": { "type": "lastSegment", "prefix": "genre/" }
  },

  "mediaMap": {
    "anchorSelector": "a.item",
    "idRule": "media",
    "title": [{ "css": ".item-title" }],
    "poster": {
      "sources": [{ "selector": "img" }]
    }
  },

  "home": {
    "request": { "url": "${baseUrl}" },
    "rows": [
      {
        "containerSelector": "section.row",
        "title": { "selectors": "h2" },
        "itemQueries": [{ "selector": "a.item" }]
      }
    ]
  },

  "search": {
    "sources": [
      {
        "type": "html",
        "request": {
          "url": "${baseUrl}search",
          "query": { "q": "${query}" }
        },
        "itemSelector": "a.item"
      }
    ]
  },

  "genres": {
    "request": { "url": "${baseUrl}genres" },
    "itemSelector": "a.genre",
    "id": { "attr": "href" },
    "name": { "attr": "text" }
  },

  "genre": {
    "request": { "url": "${baseUrl}${genreId}" },
    "itemSelector": "a.item"
  },

  "details": {
    "request": { "url": "${baseUrl}${media.id}" },
    "title": [{ "css": "h1" }],
    "overview": [{ "css": ".description" }],
    "year": [{ "css": ".year", "regex": "(\\d{4})", "group": 1 }],
    "seasons": {
      "selector": "a.season",
      "pathRegex": "/season/(\\d+)",
      "numberRegex": "/season/(\\d+)"
    }
  },

  "episodes": {
    "request": { "url": "${baseUrl}${seasonId}" },
    "rowSelector": "a.episode",
    "href": [{ "attr": "href" }],
    "number": [{ "css": ".number", "regex": "(\\d+)", "group": 1 }],
    "title": [{ "css": ".name" }]
  },

  "servers": {
    "request": {
      "url": "${baseUrl}${pageId}",
      "referer": "${baseUrl}${media.id}"
    },
    "itemSelector": "a.server",
    "itemFields": {
      "playUrl": { "attr": "href" },
      "provider": { "css": "span" },
      "language": { "constant": "English" }
    }
  },

  "resolve": {
    "type": "siteGate",
    "gate": {}
  }
}
```

`details.seasons` accepts optional `extrasLabelRegex` and `extrasPathRegex` rules for both HTML and JSON seasons. The former matches a season label; the latter matches its ID without a query string, fragment, or trailing slash. Matching seasons stay selectable but are skipped for automatic progression. Use `(?i)` for case-insensitive patterns.

HTML episode rows support optional metadata under `episodes`:

- `labels`: a value spec (use `"all": true` for multiple labels). The returned text appears below the episode title.
- `upcomingSelector`: a CSS selector matching the row or a descendant. Matching rows get an accent tint. Put the status badge first in the existing `title` selector list to use its text as the title.
- `languages`: a list of rules such as `{"selector": ".language-de", "flag": "de", "label": "Deutsch", "kind": "audio"}`. Matching rules display circular flags for `de`, `us`, and `jp`. If the flag is missing or unsupported, the app displays the label instead. `flag` and `kind` are optional; use `"audio"` or `"subtitles"` when the source identifies the track type.

## 3. How the pieces work

### Placeholders

URLs and values can use `${...}` variables:

- `${baseUrl}` — the source base URL.
- `${query}` — the search text.
- `${genreId}` — the selected category id.
- `${seasonId}`, `${media.id}`, `${episodeId}`, `${pageId}` — ids for the current screen.
- `${server.provider}`, `${server.playUrl}`, `${server.refererPath}` — the selected server.
- `${origin}` — scheme and host of the base URL.

### Reading values from a page

Most fields accept one rule or a list of rules. Rules are tried in order until one works.

A rule can use:

- `css` — a CSS selector (or several, comma separated).
- `attr` — `text` (default), `ownText`, or an HTML attribute name like `href`, `src`, `alt`.
- `context` — where to search: `self`, `anchor`, `parent`, `scope`, `doc`, `closest:.selector` or `html`.
- `regex` + `group` — extract part of the value. Add `ignoreCase: true` if needed.
- `jsonPath` — read a value from a JSON response.
- `rule` — use a named rule from `idRules`.
- `transforms` — clean up the value: `trim`, `lower`, `upper`, `int`, `afterLastSlash`,
  `slugToSpaces`, `capitalizeFirst`, `replaceCommaDot`, `urlDecode`.
- `fallback` — another rule or list of rules to try if this one gives nothing.
- `default` — a fixed value to use if everything fails.
- `constant` — always use this value.
- `stripHidden: true` — remove hidden text first (selectors listed in `hiddenTextSelectors`).

For lists, add `"all": true`; optionally use `distinct: true` and `take: 10`.

Example:

```json
"title": [
  { "css": "h1.title", "stripHidden": true },
  { "css": "h1" },
  { "context": "anchor", "attr": "title" }
]
```

### Requests

Every `request` object describes one page fetch:

```json
{
  "method": "GET",
  "url": "${baseUrl}search",
  "query": { "q": "${query}", "page": "${pageId}" },
  "headers": { "Accept-Language": "en-US,en;q=0.9" },
  "referer": "${baseUrl}",
  "client": "source"
}
```

Most sections have a natural default URL, so `request` can often be omitted or only set
`url`, `query` or `headers`. `client` can be `source` (normal), `host`, `hostNoRedirect` or
`noRedirect`. Use `host` for media/hoster URLs and `noRedirect` when you need to read a
redirect response yourself.

### Pagination and year filters

Add `pagination` and/or `yearFilter` to `search` or `genre` when the site supports them:

```json
"search": {
  "pagination": { "param": "page", "start": 1, "nextSelector": "a[rel=next]" },
  "yearFilter": { "params": ["year"] }
}
```

- `pagination.param` gets the page number when the page is past `start` (default `1`).
- `pagination.nextSelector` decides whether a "load more" control appears.
- `yearFilter.params` receives the selected year. Use multiple parameters if the site has a
  "from year" and "to year" field.
- `yearFilter.clientSide: true` filters in Kawa instead; provide `detailRegex` with one
  capture group for the four-digit year (checked on each detail page).

## 4. Finding the playback URL

`servers` gives Kawa a list of playback entries. Each entry has a `playUrl` (usually a link
to an embed page), plus optional `provider`, `language` and `quality`.

`resolve` tells Kawa how to turn that entry into a stream:

- **`siteGate`** — for pages with a normal link or a small gate form. Kawa follows the page,
  handles Cloudflare/verification markers, and runs the shared hoster resolver. Most sources
  can start with:
  ```json
  "resolve": { "type": "siteGate", "gate": {} }
  ```
- **`tokenExchange`** — for pages that need a cookie/token handshake before opening the
  stream. Set `cookieName`, and override `tokenUrl`, `openUrl` or the header fields if the
  defaults don't match the site.

You usually do not need to describe the video hoster itself. Kawa has shared handling for
common hosters and generic iframe/HLS/MP4 pages.

`resolve.scrollToSelector` is an optional CSS selector (up to 512 characters).
When the original page finishes loading, the browser attempts to scroll the first
matching element into view once. It does not click the element.

An HTML entry in `home.rows` accepts an optional `request` object with the same
shape as other requests (for example `{"url": "${baseUrl}list/"}`). When present,
that row is read from its own fetched page instead of the home document. Omit it
to read the row from the home page.

## 5. Test your repository

1. Serve the folder over HTTP or push it to GitHub.
2. In Kawa open **Settings → Sources → Source repositories**.
3. Paste the repository URL or the direct `manifest.json` URL.
4. If there is an error, it appears on the repository card. Fix the JSON and press **Refresh**.
5. Enable the source under **Settings → Sources** and try Home, Search, Details and playback.

Tips:

- Keep `id`s lowercase and stable.
- Start with one section at a time: `home`, then `search`, then `details`, then `servers`.
- Selectors are CSS selectors (the same kind used by browsers and Jsoup).
- A source icon can be an absolute URL, a path relative to the manifest (like
  `assets/example.webp`), or `asset://...` for a file bundled in Kawa.
