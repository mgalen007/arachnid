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
| 3 | Crawl loop with per-host scheduling, redirects and retries (`429`, `Retry-After`) (done) |
| 4 | robots.txt, sitemaps, per-host delay, body size and content-type limits (done) |
| 5 | Benchmark (pages per second, peak memory), profile and tune (done) |
| 6 | `crawl`, `resume`, `status` and `export` commands, runnable jar, README (done), `v0.1.0` tag |

**Release test:** kill a crawl of a 10,000-page local site halfway, resume it,
and get every page exactly once in the export. `ReleaseTest` checks this on every build.

### Resume design (Phase 1)

- The queue and visited set live on disk, in SQLite, behind a `Frontier` interface.
- Each URL is `pending`, `in_progress`, `done` or `failed`. On restart,
  `in_progress` goes back to `pending`.
- One connection is shared behind a lock, and links are written in batches. The
  Phase 5 benchmark showed no need for a dedicated writer thread.
- A lock file stops two processes from running the same crawl.
- A crash may refetch a few pages. Results are keyed by URL, so the export has
  no duplicates.

### Crawl loop design (Phase 3)

- One thread hands out pages, and each page runs on its own virtual thread.
- A page, its result and the links found on it are saved in one transaction.
- A crawl covers one site, so there is one schedule. A `429` or `503` pauses the
  whole crawl, not only the page that got it.
- A redirect is saved as a page of its own, and its target is queued at the same
  depth. Redirects count towards the page limit.

### Politeness design (Phase 4)

- robots.txt follows RFC 9309: a missing file allows everything, and a server
  error blocks everything. `Crawl-delay` is obeyed too.
- Blocked links are not queued, so they do not use up the page limit.
- Sitemap pages count as one link away from the seed. Only sitemaps on the
  crawled site are read.
- Long pages are cut off at the size limit and marked as truncated.

### Benchmark (Phase 5)

`arachnid-bench` crawls a generated site of 10,000 pages of about 17 KB, served by
a second process on the same machine. Run it with
`./mvnw -pl arachnid-bench -am package exec:exec -DskipTests`.

On 4 cores, 32 pages at once, after warm-up:

| Version | Pages per second |
|---|---|
| Before tuning | about 2,340 |
| HTML read in one pass, URLs normalized less often | about 2,760 |
| Compiled SQL statements reused | about 3,100 |

A first run in a new process reaches about 1,400, because Java is still
warming up. Peak memory is about 300 MB with `-Xmx512m`, and no higher for 60,000
pages. Most of the time left goes into parsing HTML. On real sites the network and
the delay between requests are the limit, not the crawler.

### Notes for later phases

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

Done: Apache 2.0 license, Maven wrapper, a GitHub Actions workflow that runs
`./mvnw verify` (tests, format check, compiler warnings as errors), and a
protected `main` that needs a pull request and a passing `build` check.

The README and `CONTRIBUTING.md` are written. Left for v0.1: tag the release.
