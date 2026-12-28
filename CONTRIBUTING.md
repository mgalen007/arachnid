# Contributing

## Build and test

You need JDK 25 or newer. Maven is downloaded for you.

```bash
./mvnw verify
```

This runs the tests and the format check, and treats compiler warnings as errors.
GitHub runs the same command on every pull request. To fix the formatting:

```bash
./mvnw spotless:apply
```

## Where things are

| Module | Contents |
|---|---|
| `arachnid-core` | The crawler: `fetch`, `parse`, `frontier` (the queue and results), `crawl` (the loop, robots.txt and sitemaps) and `export` |
| `arachnid-cli` | The commands and the runnable jar |
| `arachnid-bench` | A generated site and the benchmark |

`ROADMAP.md` explains the main design decisions.

## Changes

- `main` is protected, so open a pull request. The `build` check has to pass.
- Commits must be signed.
- Start commit messages with a type, such as `feat:`, `fix:` or `docs:`.
- If you change the tables in `SqliteFrontier`, raise `SCHEMA_VERSION`.
- If you change the crawl loop, the parser or the frontier, run the benchmark before
  and after:

```bash
./mvnw -pl arachnid-bench -am package exec:exec -DskipTests
```
