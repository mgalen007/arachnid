# Arachnid roadmap

A fast, agent-ready web crawler. The main use is indexing whole sites, so
throughput and resumable crawls come first.

## v0.1: command-line crawler

Give it a seed URL. It crawls that domain within set limits and writes one JSON
line per page (URL, status, title, links).

| Phase | Work |
|---|---|
| 0 | Fix the fetcher, add tests, split into `core` and `cli` modules |
| 1 | SQLite frontier with URL normalization, depth and page limits, and resume (done) |
| 2 | Link, title and metadata extraction (jsoup), same-host filtering (done) |
| 3 | Crawl loop with per-host scheduling, redirects and retries (`429`, `Retry-After`) |
| 4 | robots.txt, sitemaps, per-host delay, body size and content-type limits |
| 5 | Benchmark (pages per second, peak memory), profile and tune |
| 6 | `crawl`, `resume`, `status` and `export` commands, runnable jar, README, `v0.1.0` tag |

**Release test:** kill a crawl of a 10,000-page local site halfway, resume it,
and get every page exactly once in the export.

### Resume design (Phase 1)

- The queue and visited set live on disk, in SQLite, behind a `Frontier` interface.
- Each URL is `pending`, `in_progress`, `done` or `failed`. On restart,
  `in_progress` goes back to `pending`.
- One connection is shared behind a lock, and links are written in batches. A
  dedicated writer thread waits until the Phase 5 benchmark shows a need.
- A lock file stops two processes from running the same crawl.
- A crash may refetch a few pages. Results are keyed by URL, so the export has
  no duplicates.

### Notes for later phases

- Phase 3: `FetchSuccess` needs the content type, so only HTML is parsed. After a
  redirect, parse against the redirect target.
- Phase 4: fetched bodies ignore a charset declared only in `<meta charset>`. Read
  bytes and let jsoup detect the charset when size limits are added.
- Crawling subdomains is not supported. Adding the option needs a new column in
  the `crawl` table and a schema version bump.

## Later releases

| Version | What ships |
|---|---|
| v0.2 | Spring Boot API (`arachnid-server`): start, check, stream and cancel crawls. Block private addresses, including after redirects (SSRF), and require authentication |
| v0.3 | MCP server |
| v0.4 | Markdown extraction |

Not planned for now: JavaScript rendering and distributed crawling.

## Repository readiness

Done: Apache 2.0 license, Maven wrapper, and a GitHub Actions workflow that runs
`./mvnw verify` (tests, format check, compiler warnings as errors).

Still to do:

- Protect `main`: require a pull request and a passing `build` check.
- README and contributing guide.
