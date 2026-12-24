# Area Warnings

Official disaster warnings for one area in Sri Lanka, in Sinhala, Tamil and English. A student project that runs on one
computer. **Not an official service. In danger, call 117.**

**State:** phase 1 (foundations) is built. The site opens in three languages with light and dark themes and shows the 340
Divisional Secretariat divisions from its database. **It does not collect any warnings yet**; that is phase 2.

## Run it (Windows)

You need [Docker Desktop](https://www.docker.com/products/docker-desktop/) with about 3 GB of free memory and 8 GB of disk.

1. Double-click `start-services.bat`. The first time takes several minutes. It makes `.env` with random passwords.
2. Open <http://localhost:4200>.
3. Double-click `stop-services.bat` to stop. The data is kept.

On Linux or macOS: copy `.env.example` to `.env`, fill in the three values (letters and digits, starting with a letter),
then `docker compose up -d --build --wait`.

## How it fits together

```
browser -> web (nginx, :4200) -> /api -> api (Spring Boot, :8400) -> oracle (:1521)
```

| Folder | Holds |
|---|---|
| `api/` | Java 17, Spring Boot. One package per feature. Flyway migrations in `src/main/resources/db/migration` |
| `web/` | Angular. Texts in `src/app/i18n`, colours and sizes in `src/styles/tokens.css` |
| `database/` | Runs once on a new database: makes the API's own limited account |
| `fixtures/` | Test data: divisions, simulated weather warnings, the volunteer's landslide data |
| `proof/`, `oracle/` | The phase 0 proof. Not part of the site and not run by CI; its landslide tests need PDFs that are not in git. The readers move to `api/` in phase 2 |
| `scripts/` | Make the division migration and the map; checks used by the launchers and CI |

Rules worth knowing:

- **Two database accounts.** Flyway signs in as the owner of the tables. The API can only do what a migration grants it.
- **Translations are typed.** A text missing in Sinhala or Tamil stops the build.
- **No component styles and no inline styles.** The Content-Security-Policy blocks them, and the linter refuses them.
- **Yellow, amber and red are only for warning levels.**
- **The DMC landslide PDFs are never committed.** We have no permission to publish them. `scripts/check-repo.sh` fails if
  one gets in, under any name.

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

Area names and shapes: [lk_admin_regions](https://github.com/nuuuwan/lk_admin_regions) (MIT). Landslide copy:
[lk_dmc_landslides](https://github.com/nuuuwan/lk_dmc_landslides) (MIT). Fonts: Noto Sans (SIL Open Font License).
What was learned about each source: [FINDINGS.md](FINDINGS.md). Changes: [CHANGELOG.md](CHANGELOG.md).
