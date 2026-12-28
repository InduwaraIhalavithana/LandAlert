<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/logo-dark.svg">
  <img src="docs/logo-light.svg" alt="" width="180">
</picture>

# LandAlert

Disaster warnings from people in your area of Sri Lanka, in Sinhala, Tamil and English: one person posts, others nearby
confirm, everyone near the place is alerted. A student project that runs on one computer. **The warnings are not official.
In danger, call 117.**

**State:** phases 1 (foundations), 2 (accounts, places and admin), 3 (warnings) and 4 (alerts) are built. The site opens in three languages with
light and dark themes and shows the 340 Divisional Secretariat divisions from its database. A person can make an account, save up to
five places, set a new password and delete everything again. Everyone can see the warnings on a map, as a list and for each saved
place, and people with an account can post what is within 2 km of them and vote on it. The admin checks reported and disputed
warnings, hides bad ones and unblocks people. When three people confirm a warning, everyone with a saved place near it who turned alerts on
gets one in the browser, also when the site is closed. **Alerts are not yet tried with a real phone.**

## Run it (Windows)

You need [Docker Desktop](https://www.docker.com/products/docker-desktop/) with about 3 GB of free memory and 8 GB of disk.

1. Double-click `start-services.bat`. The first time takes several minutes. It makes `.env` with random passwords.
2. Open <http://localhost:8300>.
3. Double-click `stop-services.bat` to stop. The data is kept.

**Admin:** open <http://localhost:8300/admin> and sign in with `admin@landalert.example` and the `ADMIN_PASSWORD` in your `.env`. It is not in
the menu. To choose your own password (10 characters or more, letters and digits only), change it in `.env` and start again: that also signs the admin out everywhere.
There is no reset by mail. To use another address, add `ADMIN_EMAIL=` with it to `.env`.

Every mail the site sends, such as the code for a new account, stays on this computer, in the test inbox at <http://localhost:8303>. None reaches
a real address. The street map needs the internet, the rest does not.

**Alerts** work in Chrome, Edge and Firefox on this computer, at <http://localhost:8300>. They go through the push service of the browser's maker, so both this computer
and the browser need the internet. A phone gets them only when it opens the site over HTTPS. Nobody is ever alerted about sample data.

**Sample data:** double-click `load-sample-data.bat` while the site runs. It loads 300 made-up people and 565 warnings from all 25 districts, about 300 of them
active, with times counted back from now. They end after 3 to 6 hours like real ones, so load again shortly before a demo. Loading replaces the older samples and
is refused when the database has any account besides the admin and the samples. The same file removes them. Each is marked "Sample" on every page.
Sign in with the `SAMPLE_PASSWORD` in your `.env` as `nimal@example.com` (three places, one own warning, and one nearby that needs one more confirmation),
`newcomer@example.com` (votes do not count yet) or `blocked@example.com` (three strikes).

On Linux or macOS: copy `.env.example` to `.env`, fill in the six values (letters and digits, starting with a letter),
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
| `docs/` | The logo for this page |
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
- **Alerts.** `report_rules` writes down that people must be told, in the same transaction as the vote that confirmed the warning. `AlertSender` looks every 5 seconds,
  works out who gets it and sends it on threads of its own. Before each try it looks again whether the warning is still up. What fails is tried again, later each time, until the
  warning ends. A lost answer can mean that it arrived, so such a person also gets the correction, and `tag` makes a second copy replace the first.
- **The keys for alerts** are worked out from the random text `PUSH_KEY` in `.env`. After a change of it, everyone must turn alerts on again. The encryption (RFC 8291 and
  8292) is our own small code on Java's, tested with the examples in the standards.
- **Only four push services are accepted** (`PushServices`), because the server sends requests to an address that a browser gave it. Redirects are not followed.
- **`web/public/sw.js` only shows alerts.** It keeps no pages, so it can never show an old warning as a new one.
- **Places.** Every query about a place also asks whose it is, and another person's place gives the same 404 as none. The exact spot is
  used once, to find the area, and is never stored or logged. The API's database account cannot change a spot or an area afterwards,
  so moving a place means deleting it and adding it again.
- **Warnings are called reports in the code.** The API's database account can only read them. Every change goes through the PL/SQL package `report_rules`
  (`R__report_rules.sql`, which Flyway runs again when it changes), because that is where two people acting at the same moment meet.
- **Reading is for everyone and never waits for the database.** `ReportBoard` keeps the active reports in memory and reads them again every 5 seconds. When it cannot,
  the answer has `live: false` and the time of the last reading. `PublicReading` hides the session cookie on these addresses, so signed-in people are treated the same.
- **The pages share one list** (`web/src/app/api/reports.ts`), read again every 30 seconds while someone looks. It stays when the server fails, and goes by the server's clock,
  because the one of a phone can be wrong. The browser measures distances from the saved, rounded spot with the same sum as the server.
- **The public list is written and zipped once** for each reading and sent to everyone as it is. Doing it for each visitor was the first thing to become slow.
- **Sample data** is a program of its own in the API's image (`SampleData`), which signs in as the owner of the tables. The site has no address for it. It plays
  made-up posts and votes through `report_rules` and then moves their times back. What a sample person posts by hand is marked as a sample too.
- **Three ways to set a place:** a pin on the street map, where the visitor is now, or an area from the list. For the list, `web/public/spots.json` holds one
  spot in each area. After the shapes change, write it again in `api/` with `./mvnw test -Dtest=SpotsTest -Dspots.write=true`.
- **The street map** ([Leaflet](https://leafletjs.com) with pictures from OpenStreetMap) loads only when it is chosen, because OpenStreetMap then sees the
  visitor's address. It is the only other site the Content-Security-Policy allows. Its free server is not for heavy use or for robots, so the browser tests use a fake one.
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
| Everyone in one journey: guest, new and older accounts, someone blocked, the admin (load the sample data before each run) | `web/` | `npm run e2e:samples` |
| Mail and database stopped and back (site running, about a minute) | `web/` | `npm run e2e:stop`, alone: it stops the site's own containers for a moment |
| Before a commit | project folder | `bash scripts/check-repo.sh` |

## Sources and licences

The code is under the [MIT licence](LICENSE). The photos, fonts and area data are not: they keep their own licences, below.

Area names and shapes: [lk_admin_regions](https://github.com/nuuuwan/lk_admin_regions) (MIT). Fonts: Noto Sans (SIL Open Font License);
`web/src/styles/fonts/name-*.woff2` are cut-down copies of it, with only a few letters, under the same licence.
Street map: © [OpenStreetMap contributors](https://www.openstreetmap.org/copyright) (data under ODbL), shown with [Leaflet](https://leafletjs.com) (BSD 2-Clause).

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

What was learned about the area data and Oracle: [FINDINGS.md](FINDINGS.md). Changes: [CHANGELOG.md](CHANGELOG.md).
