<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/logo-dark.svg">
  <img src="docs/logo-light.svg" alt="" width="180">
</picture>

# LandAlert

Disaster warnings from people in your area of Sri Lanka, in Sinhala, Tamil and English: one person posts, others nearby
confirm, everyone near the place is alerted. A student project that runs on one computer. **The warnings are not official.
In danger, call 117.**

**State:** phase 1 (foundations) is built, phase 2 (accounts and places) is being built. The site opens in three languages with
light and dark themes and shows the 340 Divisional Secretariat divisions from its database. The server can already make accounts
and save places, but the only page for them so far is the admin's. **Nobody can post a warning yet.**

## Run it (Windows)

You need [Docker Desktop](https://www.docker.com/products/docker-desktop/) with about 3 GB of free memory and 8 GB of disk.

1. Double-click `start-services.bat`. The first time takes several minutes. It makes `.env` with random passwords.
2. Open <http://localhost:8300>.
3. Double-click `stop-services.bat` to stop. The data is kept.

**Admin:** open <http://localhost:8300/admin> and sign in with `admin@landalert.example` and the `ADMIN_PASSWORD` in your `.env`. It is not in
the menu. To choose your own password (10 characters or more, letters and digits only), change it in `.env` and start again: that also signs the admin out everywhere.
There is no reset by mail. To use another address, add `ADMIN_EMAIL=` with it to `.env`.

Every mail the site sends stays on this computer, in the test inbox at <http://localhost:8303>. None reaches a real address.

On Linux or macOS: copy `.env.example` to `.env`, fill in the four values (letters and digits, starting with a letter),
then `docker compose up -d --build --wait`.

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
| `scripts/` | Make the division migration, the map and the logo; checks used by the launchers and CI |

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
- **Places.** Every query about a place also asks whose it is, and another person's place gives the same 404 as none. The exact spot is
  used once, to find the area, and is never stored or logged. The API's database account cannot change a spot or an area afterwards,
  so moving a place means deleting it and adding it again.
- **With HTTPS**, set `COOKIE_SECURE=true` in `.env`.
- **Translations are typed.** A text missing in Sinhala or Tamil stops the build.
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
| Before a commit | project folder | `bash scripts/check-repo.sh` |

## Sources and licences

The code is under the [MIT licence](LICENSE). The photos, fonts and area data are not: they keep their own licences, below.

Area names and shapes: [lk_admin_regions](https://github.com/nuuuwan/lk_admin_regions) (MIT). Fonts: Noto Sans (SIL Open Font License).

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
