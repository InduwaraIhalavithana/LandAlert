# Changelog

## Phase 2: accounts, places and admin (2026-12-25)

- 34 Sinhala and Tamil area names corrected from the 2024 census report, each with its reason in `fixtures/divisions/name-corrections.csv`.
- The server works out the area of an exact spot from the detailed map.
- Accounts: sign up with an email code, sign in and out, set a new password with a code, delete the
  account and everything stored about it. Mails in Sinhala, Tamil and English.
- Limits on passwords, codes and mails, per account and per visitor, counted in the database.
- The list of areas is read from the database once and kept, so it is about twice as fast and still works when the database is down.
- My places: up to five named places, each with alerts for 3, 5 or 10 km or its whole area. The area comes
  from the exact spot, and only the spot rounded to about 1 km is stored. Nobody can see or change another person's places.
- One admin account, made at the start from `ADMIN_EMAIL` and `ADMIN_PASSWORD`. A new password in `.env` replaces the old one and ends its sessions.
- An admin page at `/admin`: sign in, see who did what and when, sign out. The log can be added to, never changed or emptied by the site.
- Pages for accounts and places: sign up, sign in, new password, account and deletion, My places, and what the site keeps about people. A place is set
  with a pin on a street map, from where the visitor is now, or from the list of areas. New answers on the help page.
- The street map and the texts of the other languages load only when they are chosen.
- An English page no longer loads the whole Sinhala and Tamil fonts, and the footer no longer jumps while a page loads.
- The header was wider than the screen on phones 360 pixels wide or less, and slipped into a second row on laptops in Sinhala and Tamil. Fixed.
- "Wait this long" after too many tries could say one second more than the limit. Fixed.
- A test inbox on port 8303 that keeps every mail on this computer.
- Checks on the real site: a second person is refused at another person's place, spots near a border and in the Kalmunai overlap get the right
  areas, and the site says so and recovers when mail or the database stops. A test goes through every table after an account is deleted.

## Phase 1: foundations (2026-12-24)

- API: Spring Boot with Flyway on Oracle, the 340 divisions with their other spellings, one error format, request ids,
  health check that tests the database, a database account that cannot change tables.
- Web: home, areas, help and not-found pages in Sinhala, Tamil and English, light and dark, strict security headers.
- Home page: photos of Sri Lanka behind the heading, four per theme, changing at random with a pause button,
  a map of all areas to search and choose from, what people can post, how a warning is confirmed, emergency numbers.
- Direction changed by the owner: community warnings only, no official ones. The phase 0 work on official sources was taken out.
- Name and logo: LandAlert, in deep blue and turquoise. The full logo, the icons and the README logo come from one script.
- One-command start and stop, CI, weekly dependency updates.

## Phase 0: proof (2026-12-24)

- Showed that the area data loads in three languages and that Oracle runs in the memory available. See [FINDINGS.md](FINDINGS.md).
