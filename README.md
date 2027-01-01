<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/logo-dark.svg">
  <img src="docs/logo-light.svg" alt="" width="180">
</picture>

# LandAlert

Community disaster warnings for Sri Lanka in Sinhala, Tamil and English: one person posts, others confirm, everyone can read. A student project that runs on one computer. **The warnings are not official. In danger, call 117.**

**[Demo video](https://lnkd.in/p/gw75mq8S)** · **[What was measured](#measured-and-not-checked)** · **[Findings](FINDINGS.md)** · **[Changes](CHANGELOG.md)**

<p align="center">
  <img src="docs/screenshots/warnings.jpg" alt="Warnings: all active ones on a map of Sri Lanka and as a list, in dark mode" width="49%">
  <img src="docs/screenshots/warning.jpg" alt="One warning: a confirmed flood, when it ends, what to do and who to call" width="49%">
  <img src="docs/screenshots/post.jpg" alt="Post a warning: choose the type and set the pin on the street map" width="49%">
  <img src="docs/screenshots/sinhala.jpg" alt="The warnings page in Sinhala" width="49%">
</p>

Everything in the pictures is made up. The street map in the posting picture is © OpenStreetMap contributors.

## Features

- Warnings on a map and as a list, for the whole country or one of 340 Divisional Secretariat divisions
- Post with a pin, vote (three confirm a warning), comment, and get an email when it changes ("Notify me")
- **Private:** comments show "Member 2", not a name, and the site never asks where you are
- **Reading never waits for the database:** if it is down, the last list stays and says how old it is
- One admin reviews reported and disputed warnings and comments, and blocks people; every admin change is logged
- Light and dark themes. No saved places and no browser alerts

## Tech

| Part | Technologies |
|---|---|
| `web/` | Angular 22, TypeScript, Leaflet with OpenStreetMap, served by nginx |
| `api/` | Java 17, Spring Boot 4, Flyway |
| Database | Oracle Database Free, with the posting and voting rules in PL/SQL |
| Running and testing | Docker Compose, Mailpit, JUnit, Testcontainers, Vitest, Playwright, axe, GitHub Actions |

## How it fits together

```
browser -> web (nginx, :8300) -> /api -> api (Spring Boot, :8301) -> oracle (:8302)
                                                                       -> mail (test inbox, :8303)
```

`database/` makes the API's limited account, `fixtures/` holds the divisions, `scripts/` builds generated files and checks the repo.

**Design rules**

- The API's database account only does what a migration grants; warnings change only through the PL/SQL package `report_rules`, where simultaneous actions meet.
- Sessions use an `HttpOnly` cookie, every write needs a CSRF token, and no answer reveals who has an account.
- A strict Content-Security-Policy: no inline styles, and OpenStreetMap is the only outside site. The street map loads only when chosen.
- A text missing in Sinhala or Tamil stops the build.

## Run it (Windows)

Needs [Docker Desktop](https://www.docker.com/products/docker-desktop/) with about 3 GB of free memory and 8 GB of disk.

1. Double-click `start-services.bat`. It makes `.env` with random passwords; the first start takes several minutes.
2. Open <http://localhost:8300>.
3. Stop with `stop-services.bat`. The data is kept.

- **Admin:** <http://localhost:8300/admin>, `admin@landalert.example` and the `ADMIN_PASSWORD` in `.env`. To change it (10+ letters and digits), edit `.env` and start again. `ADMIN_EMAIL=` sets another address.
- **Mail** never leaves the computer; read it at <http://localhost:8303>.
- **Internet** is needed for the street map, and so for posting.
- **Sample data:** `load-sample-data.bat` (while the site runs) loads 300 made-up people and about 560 warnings, marked "Sample"; the same file removes them. It is refused if other accounts exist. The warnings expire in hours, so load shortly before a demo. Sign in with `SAMPLE_PASSWORD` as `nimal@example.com`, `newcomer@example.com` or `blocked@example.com`.
- **Linux or macOS:** copy `.env.example` to `.env`, fill in the five values (letters and digits, starting with a letter), then `docker compose up -d --build --wait`. Samples: `docker compose run --rm --build sample-data load` (or `remove`).
- **With HTTPS,** set `COOKIE_SECURE=true`.

## Work on it

Needs Java 17 and Node 22. Tests start their own Oracle, so stop the site first if Docker has under 6 GB of memory.

| Do | In | Run |
|---|---|---|
| API tests | `api/` | `./mvnw verify` |
| After changing the API | `api/`, then `web/` | `./mvnw test -Dopenapi.write=true`, then `npm run types` |
| Web checks | `web/` | `npm ci`, `npm run lint`, `npm run typecheck`, `npm test`, `npm run build` |
| Live reload | `web/` | `docker compose stop web`, then `npm start` |
| Browser tests (site running) | `web/` | `npm run e2e` |
| Full journey (load sample data first) | `web/` | `npm run e2e:samples` |
| Mail and database outage (run alone, about a minute) | `web/` | `npm run e2e:stop` |
| Before a commit | project folder | `bash scripts/check-repo.sh` |

## Measured, and not checked

All on one computer, with made-up people and warnings (2026-12-30). There is no live site.

| What | Result |
|---|---|
| Speed of the API: 50 people post and vote while 50 others read, about 4,000 active warnings | 95 of 100 requests under 145 ms. The target was 300 |
| The same without any pause between requests | Target missed: posts 2 to 2.5 s, votes about 0.6 s, the list about 0.4 s. Nothing failed |
| Main content on a simulated slow phone (Lighthouse), about 300 active warnings | Home 2.1 to 2.2 s. Most other pages 2.6 to 3.1 s, over the target of 2.5 |
| Backup put back into an empty database (301 people, 625 warnings) | About 3.5 minutes, with the same contents |
| Tests | 196 for the API, 828 for the web code, 232 in the browser, all green |
| Accessibility | Lighthouse 100 on all pages measured; axe finds nothing in the browser tests, in three languages |
| Browsers | Chrome and Edge |

**Not checked:** a screen reader, a real phone, real 200% zoom, Firefox, Safari, the speed of pages while signed in, and a run of many hours.
**Nothing makes a backup by itself.** Before the site ever goes live it needs a daily one.

## Sources and licences

Copyright (c) 2026 Induwara Ihalavithana. All rights reserved.
The photos, fonts and area data belong to others: they keep their own licences, below.

Area names and shapes: [lk_admin_regions](https://github.com/nuuuwan/lk_admin_regions) (MIT). Fonts: Noto Sans (SIL Open Font License);
`web/src/styles/fonts/name-*.woff2` are cut-down copies of it, with only a few letters, under the same licence.
Street map: © [OpenStreetMap contributors](https://www.openstreetmap.org/copyright) (data under ODbL), shown with [Leaflet](https://leafletjs.com) (BSD 2-Clause).

The street map in `docs/screenshots/post.jpg` is © OpenStreetMap contributors too. The home page picture there shows one of the photos below.

Photos, cropped and with changed colours. They keep their own licence; the two CC BY-SA ones stay CC BY-SA 4.0 in our copies too.

| File in `web/src/styles/photos/` | Photo | By | Licence |
|---|---|---|---|
| `galle` | [Galle Lighthouse](https://commons.wikimedia.org/wiki/File:Galle_Lighthouse_1.jpg) | Philip Nalangan | [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/) |
| `ella` | [Ella Valley](https://commons.wikimedia.org/wiki/File:Ella_Valley,_Sri_Lanka,_Slopes.jpg) | Vyacheslav Argenberg | [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/) |
| `storm` | [Rain clouds over the sea](https://commons.wikimedia.org/wiki/File:Dark_clouds_gathering_before_a_storm.jpg) | Nethmi Gunasekera | [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/) |
| `dawn` | [Knuckles before sunrise](https://commons.wikimedia.org/wiki/File:Just_before_morning.jpg) | MalinduEhala | [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/) |
| `clouds` | [Ella hills](https://commons.wikimedia.org/wiki/File:Sri_Lanka_Ella_%2816520384968%29.jpg) | Peyman Zehtab Fard | [CC BY 2.0](https://creativecommons.org/licenses/by/2.0/) |
| `mirissa` | [Mirissa](https://commons.wikimedia.org/wiki/File:Mirissa_beach_aerial_%2829448581263%29.jpg) | dronepicr | [CC BY 2.0](https://creativecommons.org/licenses/by/2.0/) |
| `ella-rock` | [Ella Rock](https://commons.wikimedia.org/wiki/File:Ella,_Sri_Lanka,_Ella_rock.jpg) | Vyacheslav Argenberg | [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/) |
| `knuckles` | [Knuckles mountains](https://commons.wikimedia.org/wiki/File:Knuckles_5.jpg) | Javith Dulnita | [CC0](https://creativecommons.org/publicdomain/zero/1.0/) |

What was learned about the area data, Oracle, speed and backups: [FINDINGS.md](FINDINGS.md). Changes: [CHANGELOG.md](CHANGELOG.md).
