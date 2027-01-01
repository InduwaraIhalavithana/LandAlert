<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/logo-dark.svg">
  <img src="docs/logo-light.svg" alt="" width="180">
</picture>

# LandAlert

Disaster warnings from the community in Sri Lanka, in Sinhala, Tamil and English: one person posts, others
confirm, everyone can read it. A student project that runs on one computer. **The warnings are not official.
In danger, call 117.**

**Demo video:** [watch the walkthrough on LinkedIn](https://lnkd.in/p/gw75mq8S)

<p align="center">
  <img src="docs/screenshots/warnings.jpg" alt="Warnings: all active ones on a map of Sri Lanka and as a list, in dark mode" width="49%">
  <img src="docs/screenshots/warning.jpg" alt="One warning: a confirmed flood, when it ends, what to do and who to call" width="49%">
</p>

**State:** a simple community site, built and tested on one computer. It has no saved places, no browser alerts and never uses a person's location.
The site opens in three languages with light and dark themes and shows the 340 Divisional Secretariat divisions
from its database. A person can make an account, set a new password and delete everything again. Everyone can see the warnings on a map and as a list, for the whole
country or one area, and people with an account can post with a pin on the street map, vote, write comments and get an email when a warning changes ("Notify me"). The admin checks reported and disputed warnings and reported comments, hides or deletes bad
ones, and blocks and unblocks people.

## Pictures

Everything in them is made up. The wide ones show the site in Chrome, the last one at the width of a phone.

<p align="center">
  <img src="docs/screenshots/home.jpg" alt="Home page with the search for an area" width="49%">
  <img src="docs/screenshots/post.jpg" alt="Post a warning: choose the type and set the pin on the street map" width="49%">
  <img src="docs/screenshots/votes-and-comments.jpg" alt="Votes, Notify me, and comments that show Member 1 and Member 2, no names" width="49%">
  <img src="docs/screenshots/sinhala.jpg" alt="The warnings page in Sinhala" width="49%">
  <img src="docs/screenshots/help.jpg" alt="Help page with emergency numbers and questions" width="49%">
  <img src="docs/screenshots/phone.jpg" alt="One warning at phone width" width="17%">
</p>

## Run it (Windows)

You need [Docker Desktop](https://www.docker.com/products/docker-desktop/) with about 3 GB of free memory and 8 GB of disk.

1. Double-click `start-services.bat`. The first time takes several minutes. It makes `.env` with random passwords.
2. Open <http://localhost:8300>.
3. Double-click `stop-services.bat` to stop. The data is kept.

**Admin:** open <http://localhost:8300/admin> and sign in with `admin@landalert.example` and the `ADMIN_PASSWORD` in your `.env`. It is not in
the menu. To choose your own password (10 characters or more, letters and digits only), change it in `.env` and start again: that also signs the admin out everywhere.
There is no reset by mail. To use another address, add `ADMIN_EMAIL=` with it to `.env`.

Every mail the site sends, such as the code for a new account, stays on this computer, in the test inbox at <http://localhost:8303>. None reaches
a real address. The street map needs the internet, and nobody can post without that map. The rest works without.

**Sample data:** double-click `load-sample-data.bat` while the site runs. It loads 300 made-up people and about 560 warnings from all 25 districts, about 300 of them
active, with times counted back from now. They end after 3 to 6 hours like real ones, so load again shortly before a demo. Loading replaces the older samples and
is refused when the database has any account besides the admin and the samples. The same file removes them. Each is marked "Sample" on every page.
Sign in with the `SAMPLE_PASSWORD` in your `.env` as `nimal@example.com` (one own warning in Kandy, and a damaged building near it that needs one more confirmation),
`newcomer@example.com` (joined three hours ago, votes count like any other) or `blocked@example.com` (blocked by the admin).

On Linux or macOS: copy `.env.example` to `.env`, fill in the five values (letters and digits, starting with a letter),
then `docker compose up -d --build --wait`. For the samples: `docker compose run --rm --build sample-data load` (or `remove`).

## How it fits together

```
browser -> web (nginx, :8300) -> /api -> api (Spring Boot, :8301) -> oracle (:8302)
                                                                       -> mail (test inbox, :8303)
```

| Folder | Holds |
|---|---|
| `api/` | Java 17, Spring Boot. One package per feature. Flyway migrations in `src/main/resources/db/migration` |
| `web/` | Angular. Texts in `src/app/i18n`, colours and sizes in `src/styles/tokens.css` |
| `database/` | Runs once on a new database: makes the API's own limited account |
| `fixtures/` | The divisions: names, shapes, other spellings |
| `docs/` | The logo and the pictures for this page |
| `scripts/` | Make the division migration, the map, the logo and the small fonts of the language buttons; checks used by the launchers and CI |

Rules worth knowing:

- **Two database accounts.** Flyway signs in as the owner of the tables. The API can only do what a migration grants it.
- **Accounts.** The session cookie is `HttpOnly`, sessions and limits are kept in the database, and every write needs the
  `XSRF-TOKEN` cookie sent back as the `X-XSRF-TOKEN` header, which Angular does by itself. Everything under `/api/v1/me` needs an
  account; `AccessTest` fails when another address is open to guests without being on its list.
- **No answer tells who has an account**, and no email address or password is ever logged.
- **One admin**, the account with the address in `ADMIN_EMAIL`. The server makes it at the start, and nobody can sign up with that address,
  reset it or delete it. Everything under `/api/v1/admin` is for the admin only, checked on every request.
- **Every admin change is logged** in `admin_log`, in the same transaction as the change (`AdminLog.add`). The API's database account can add
  a line and read the log. It cannot change or delete one, or choose its time.
- **The site never asks where someone is.** The only spot it knows is the pin that a person sets, and everyone can see that. nginx also turns the browser's location off
  (`geolocation=()`), and a browser test fails if a page asks for it.
- **Every vote counts at once, one for each person and warning.** Three confirm a warning. The admin blocks and unblocks by hand; nothing blocks by itself.
- **"Notify me" never slows a vote.** Voting and hiding know nothing about emails. Once a minute the API compares each warning with what every person who
  pressed the button was told last, and mails the newest state, at least 10 minutes after the last one. Each email is claimed in the database first, so two copies of the
  API do not send it twice. The links start with `SITE_ADDRESS` (`http://localhost:8300` unless `.env` says otherwise).
- **Comments show a number, not a person.** "Member 2" is the same person on one warning and means nothing on another. The database package gives the number, from a
  counter that only goes up. The account behind it never leaves the server, except to the admin for a reported comment. Comments go with their account, unlike votes.
- **Warnings are called reports in the code.** The API's database account can only read them. Every change goes through the PL/SQL package `report_rules`
  (`R__report_rules.sql`, which Flyway runs again when it changes), because that is where two people acting at the same moment meet.
- **Reading is for everyone and never waits for the database.** `ReportBoard` keeps the active reports in memory and reads them again every 5 seconds. When it cannot,
  the answer has `live: false` and the time of the last reading. `PublicReading` hides the session cookie on these addresses, so signed-in people are treated the same.
- **The pages share one list** (`web/src/app/api/reports.ts`), read again every 30 seconds while someone looks. It stays when the server fails, and goes by the server's clock,
  because the one of a phone can be wrong.
- **The public list is written and zipped once** for each reading and sent to everyone as it is. Doing it for each visitor was the first thing to become slow.
  When many people post or vote at the same moment, they share one new reading, which starts after their changes were saved.
- **Sample data** is a program of its own in the API's image (`SampleData`), which signs in as the owner of the tables. The site has no address for it. It plays
  made-up posts, votes and comments through `report_rules` and then moves their times back. What a sample person posts by hand is marked as a sample too.
- **The street map** ([Leaflet](https://leafletjs.com) with pictures from OpenStreetMap) loads only when it is chosen, because OpenStreetMap then sees the
  visitor's address. It is the only other site the Content-Security-Policy allows.
  It opens on the area chosen before, or on the whole island, and gives no spot before one picture was loaded. Its free server is not for heavy use or for robots, so the browser tests use a fake one.
- **With HTTPS**, set `COOKIE_SECURE=true` in `.env`.
- **Translations are typed.** A text missing in Sinhala or Tamil stops the build. A visitor loads only the chosen language.
- **No component styles and no inline styles.** The Content-Security-Policy blocks them, and the linter refuses them.
- **Yellow, amber and red are only for the warnings themselves.**
- **No PDFs, `.env` files or passwords in git.** `scripts/check-repo.sh` fails if one gets in, under any name.

## Work on it

Needs Java 17 and Node 22. The tests start their own throwaway Oracle, so **stop the site first** if Docker has less than
6 GB of memory.

| Do | In | Run |
|---|---|---|
| API tests | `api/` | `./mvnw verify` |
| After changing the API | `api/`, then `web/` | `./mvnw test -Dopenapi.write=true`, then `npm run types` |
| Web checks | `web/` | `npm ci`, then `npm run lint`, `npm run typecheck`, `npm test`, `npm run build` |
| Live reload | `web/` | `docker compose stop web`, then `npm start` |
| Whole-site tests (site running) | `web/` | `npm run e2e` |
| Everyone in one journey: guest, new and sample accounts, someone blocked, the admin (load the sample data before each run) | `web/` | `npm run e2e:samples` |
| Mail and database stopped and back (site running, about a minute) | `web/` | `npm run e2e:stop`, alone: it stops the site's own containers for a moment |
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
