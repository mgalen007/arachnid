# Arachnid

A command-line crawler that visits every page of a website and lists them as JSON,
one page per line. You can stop a crawl at any time and continue it later, even
after a crash.

![A crawl running in a terminal, with a progress bar, the page count, the speed and the time](.github/images/crawl.png)

## Get started

You need JDK 25 or newer.

```bash
./mvnw package
```

```bash
alias arachnid="java -jar $PWD/arachnid-cli/target/arachnid.jar"
```

```bash
arachnid crawl https://example.com
```

This saves the crawl in `example.com.db`. Then write out the results:

```bash
arachnid export example.com.db -o pages.jsonl
```

## Commands

| Command | What it does |
|---|---|
| `crawl URL` | Starts a new crawl |
| `resume FILE` | Continues a crawl that was stopped. `--retry-failed` tries failed pages again |
| `status FILE` | Shows how far a crawl is, even while it runs |
| `export FILE` | Writes the pages crawled so far, to a file with `-o` or to standard output |

![The help, listing the four commands](.github/images/help.png)

`status` sums up a crawl:

![The status of a finished crawl: 300 pages done, none failed](.github/images/status.png)

Colors are left out when the output goes to a file, or if `NO_COLOR` is set.

Add `--help` to any command to see all its options. These matter most:

| Option | Default | Meaning |
|---|---|---|
| `--max-pages` | 10000 | Most URLs to visit, including redirects and missing pages |
| `--max-depth` | 10 | Most links to follow in a row from the start page |
| `--delay` | 100 | Least time between requests, in milliseconds |
| `--concurrency` | 8 | Most pages to fetch at once |
| `--contact` | none | A URL or address sent with each request, so site owners can reach you |

The default delay allows at most 10 pages per second. Use `--delay 0` only on sites
you run yourself.

## Output

Each line has the same fields. This one is spread out to make it readable:

```json
{
  "url": "https://example.com/",
  "status": 200,
  "depth": 0,
  "contentType": "text/html; charset=utf-8",
  "redirect": null,
  "title": "Example Domain",
  "description": null,
  "canonical": null,
  "noIndex": false,
  "truncated": false,
  "links": ["https://iana.org/domains/example"],
  "error": null
}
```

- `status` is null and `error` says why if a page could not be fetched.
- A redirect gets a line of its own. Its target is another line if it is on the same site.
- `noIndex` means the page asks search engines not to list it.
- `truncated` means the page was longer than `--max-page-kb`, so links may be missing.
- `links` includes links to other sites, which are not visited.

## What it visits

- Only the site you name. `www.example.com` and `example.com` count as the same site,
  but other subdomains do not.
- Pages found through links and the site's sitemaps.
- Only what `robots.txt` allows for `Arachnid`. If `robots.txt` cannot be loaded
  because of a server error, nothing is crawled.
- Pages as the server sends them. JavaScript is not run, so pages built in the
  browser look empty.

If a server answers `429` or `503`, the whole crawl waits as long as it asks, up to
five minutes, and tries again.

## More

- [ROADMAP.md](ROADMAP.md): what is planned, how it works and how fast it is
- [CONTRIBUTING.md](CONTRIBUTING.md): how to build and test

Licensed under the [Apache License 2.0](LICENSE).
