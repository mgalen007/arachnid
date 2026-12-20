# Arachnid roadmap

A fast, agent-ready web crawler. The main use is indexing whole sites, so
throughput and resumable crawls come first.

## v0.1: command-line crawler

Give it a seed URL. It crawls that domain within set limits and writes one JSON
line per page (URL, status, title, links).

| Phase | Work |
|---|---|
| 0 | Fix the fetcher, add tests, split into `core` and `cli` modules |
| 1 | SQLite frontier with URL normalization, depth and page limits, and resume |
| 2 | Link, title and metadata extraction (jsoup), same-domain filtering |
| 3 | Crawl loop with per-host scheduling, redirects and retries (`429`, `Retry-After`) |
| 4 | robots.txt, sitemaps, per-host delay, body size and content-type limits |
| 5 | Benchmark (pages per second, peak memory), profile and tune |
| 6 | `crawl`, `resume`, `status` and `export` commands, runnable jar, Maven wrapper, README, license, CI, `v0.1.0` tag |

**Release test:** kill a crawl of a 10,000-page local site halfway, resume it,
and get every page exactly once in the export.

### Resume design (Phase 1)

- The queue and visited set live on disk, in SQLite, behind a `Frontier` interface.
- Each URL is `pending`, `in_progress`, `done` or `failed`. On restart,
  `in_progress` goes back to `pending`.
- One writer thread commits in batches.
- A crash may refetch a few pages. Results are keyed by URL, so the export has
  no duplicates.

## Later releases

| Version | What ships |
|---|---|
| v0.2 | Spring Boot API (`arachnid-server`): start, check, stream and cancel crawls. Block private addresses, including after redirects (SSRF), and require authentication |
| v0.3 | MCP server |
| v0.4 | Markdown extraction |

Not planned for now: JavaScript rendering and distributed crawling.

## Repository readiness

To follow as its own pull request, before Phase 1:

- A GitHub Actions workflow that runs `mvn verify` and linting on every pull request.
- Protect `main`: require a pull request and passing checks.
- Contributor basics: README, license and contributing guide.
