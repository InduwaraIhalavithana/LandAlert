# Changelog

## Phase 7: small fixes (2026-12-30)

- When many people post or vote in the same moment, one new reading of the list serves all of them. Before, each of them had the whole list read again. Everybody still
  sees the own change at once.
- The list of warnings is also made once for all visitors who wait for it, and no longer once for each. With thousands of warnings it now opens much faster while
  others post and vote.
- "To check": a warning or a comment whose reporters deleted their accounts no longer says "Reports 0". It stays in the list.
- Oracle gets up to 60 seconds to close when the site stops. Docker cut it off after 10.
- README and [FINDINGS](FINDINGS.md) say what was measured, what missed its target and what was not checked. The README has pictures of the site.

## Simpler version, step 5: texts and the whole journey (2026-12-29)

- Help, Privacy and the sign-in pages now name everything an account is for, "Notify me" too, and say what is deleted with it and what the email address is used for.
- The site no longer says that warnings come from people "in the area": anyone with an account can post and vote from anywhere.
- One word each in Sinhala ("minutes") and Tamil ("ambulance") is now the same everywhere.
- New tests on the real server: the whole journey in Sinhala and in Tamil, and the emails "confirmed", "power is back" and "disputed" in the journey of everyone.
- All browser tests also run in Edge, with nothing to change.

## Simpler version, step 4: "Notify me" (2026-12-29)

- A button on each warning: an email when that warning is confirmed, disputed, cleared or hidden. Press it again to stop. It is off until it is pressed, also on one's
  own warning. No email for comments, when a warning ends by itself, or when its poster deletes it.
- The email names the type, the area, the state and the time, in the language of the page on which the button was pressed. It says that the warning is not official.
- At least 10 minutes between two emails about one warning, always with the newest state.
- Emails go out in the background once a minute, so voting is as fast as before. When mail is down they wait. An address that refuses is tried five times.
- The mark is deleted with the account, with the warning, or about a day after the warning ends.
- New setting `SITE_ADDRESS`, for the links in emails. Without it they start with `http://localhost:8300`.
- Home on a wide screen: no empty strip above the heading any more. It was largest in Sinhala and Tamil.

## Simpler version, step 3: comments (2026-12-29)

- People with an account can write short comments under a warning, up to 300 characters and 30 an hour. Everyone can read them, newest first.
- Nobody sees a name: others see "Member 1", "Member 2", or "Posted this warning". The number is the same for one person on one warning only, and it is never given
  to somebody else. Each comment has its clock time and how long ago that was.
- The writer can delete a comment at any time. Nobody can edit one. A comment is not a vote and does not make a warning last longer.
- No comments on a warning that is over. Those of an ended or hidden warning cannot be read.
- Anyone with an account can report a comment. "To check" has a second list with the reported ones, where the admin can delete a comment, block its writer, or both.
  The mail to the admin counts them. No text of a comment is ever in a mail or a log.
- A blocked person cannot comment, but can still read, report and delete their own.
- Deleting an account deletes its comments at once. A warning with a reported comment is kept for 7 days after it ends.
- Help, Privacy and the sample data have comments too.

## Simpler version, step 2: no location, every vote counts (2026-12-29)

- The site never asks where a person is. "Where I am now" and the 2 km rule are gone, for posting, voting and finding an area.
- To post, choose the type, open the street map and set the pin. The map opens on the area chosen before, or on the whole island. Without its pictures nothing can be
  posted: the page says so and has "Try again".
- "Not sent" now helps only when the internet stops after the pin was set.
- Every vote counts at once, also from a new account. Old votes that did not count are deleted, and those people can vote again.
- Strikes are gone. The admin has two separate buttons: "Hide" takes a warning away, "Block" stops a person from posting and voting. Hiding needs no reason any more.
- People who were blocked stay blocked, until the admin unblocks them. One or two strikes are forgotten. Old lines in the admin log stay as they were.
- The reason stays on the page when "Yes, it is this one" is refused, and the pin stays where it was after the question.

## Simpler version, step 1: no saved places, no browser alerts (2026-12-29)

- LandAlert becomes a simple community site. My places and browser alerts are gone: the pages, the server's part, the service worker and the admin's "Not sent" view.
- Saved places, devices and alerts are deleted from the database for good at the first start. Accounts, warnings, votes and the admin log stay.
- `PUSH_KEY` in `.env` is no longer used. The line can be deleted.
- After signing in or signing up, Warnings opens. The old address of My places leads there too.
- Home, Help and Privacy no longer speak of alerts or saved places.
- The sample data has no saved places any more and now makes 563 warnings.

## Phase 4: alerts (2026-12-28, taken out again in step 1 of the simpler version)

- The server can keep a browser that wants alerts, in one of three languages. Signing out stops them in that browser, a new password in all of them. A session that
  only runs out stops nothing. A browser belongs to one account at a time, so the next person never gets the alerts of the one before.
- Each type of warning can be turned off for each saved place. All are on at first.
- Only the push services of Chrome, Firefox, Edge and Safari are accepted.
- When 3 people nearby confirm a warning, everyone with a saved place that it reaches gets one alert on each device, in the language of that device. Not whoever
  posted it or said "I see it too". Nobody is ever told about a sample.
- Whoever got an alert also hears when it is over, or a correction when the admin hides it.
- An alert that a push service does not take is tried again until the warning ends. Each is encrypted for one browser, so the push service cannot read it.
- The admin can send the alert before three people have confirmed a warning. On the map it stays "not confirmed yet", the alert says that the admin checked it, and
  the poster can no longer delete the warning.
- The admin sees which alerts never arrived, and why, but not whose they were.
- "My places" has a card to turn alerts on or off in this browser and to choose their language. It says what to do when the browser blocks them, cannot do them, or is
  on an iPhone, where the site must be on the home screen first. Each place shows and changes the types it sends no alerts about.
- Help and Privacy explain alerts: how to get them, why one may not come, and what is kept.

## Phase 3: community warnings (2026-12-27)

- Home, Warnings and the page of one warning open faster on a slow phone: the page asks for its files at once and no longer one after the other, the files are
  smaller, and a map loads when the reader comes near it.
- Nothing jumps any more while Warnings and the page of one warning load. The map's room is there from the start.
- On a slow connection, saving a place from the list of areas waits for the area's spot. Before, it said that no area was chosen, and "try again" did not help
  when the spot had not arrived.
- One test on the real site takes everyone through the same warnings: posted, confirmed by three people, reported, hidden, corrected, cleared and disputed.
  It runs in CI with the sample data.
- The admin's page has four views. "To check" lists what people reported or disputed, with its votes, reports and the strikes of the person, who is only a number.
  "Hidden" lists what the admin hid, "Blocked" the people who may not post, and "Log" everything the admin did. Each step is asked about first, with what it does.
- A warning hidden as fake can be changed to a mistake: it stays hidden, and its strike is taken away. This is in the admin log too. The other way is not possible.
- "AM" and "PM" stay on the same line as their time, on every page.
- People can post: what, where they are or a spot nearby on the street map, and "Is it this one?" when the same is already marked. For a vehicle accident, 1990 and
  119 come first. The page says that it is not a rescue service and that everyone sees the spot.
- On the page of a warning, people nearby vote and can change their vote, take back their own warning, or report a bad one. Someone who is blocked is told why.
- A post that does not reach the server is kept on the device, without where the person stood, and is only sent after they say that it is still there. One whose
  answer was lost is not posted twice. The page must have been open before the internet went.
- On small phones, long Tamil words are no longer cut in the middle on the page of a warning and in Help.
- The page "Warnings" replaces "Areas": all active warnings on a map and as a list, for the whole country or one area, which the device remembers. "Where I am now"
  sends the spot once to find the area. It is not stored.
- Each warning has its own page: how sure it is, when it was posted and ends, what to do, who to call, and where it is. The street map there loads only when asked for.
- My places shows the warnings near each place or in its area, with a rough distance.
- Made-up warnings carry the word "Sample" everywhere. An empty list always says that this does not mean there is no danger.
- The list is read again every 30 seconds. When the server stops, it stays and says how old it is. Without a first list the page says the server is not answering.
- Home, Help and Privacy say what the site does now. On a tablet, the long Tamil word for "Warnings" is no longer cut in the menu.
- The server can take a warning: one of seven types and a pin within 2 km of the person, no text and no photo. Where the person stands is compared once and never stored.
- When the same type is already marked close by, the server asks "Is it this one?" before it makes a second one, also when two people post at the same moment.
- One post every 10 minutes and three a day. A person can delete their own post until someone confirms it.
- People within 2 km vote "I see it too", "Not true" or "It's cleared". One vote each, which can be changed. The poster can only say it is cleared.
- Three confirmations make a warning confirmed, and it stays confirmed. Each person can move the end time once.
- Three "not true", and more than the confirmations, make it disputed: it ends within an hour unless the confirmations catch up. Three "cleared" end it within
  an hour for good, or the poster alone while nobody has confirmed it. The same thing can then be posted again there.
- Votes from an account's first 24 hours are kept but never count. Votes of a deleted account still count, without the person.
- Anyone signed in can flag a bad warning, up to 20 times a day. Only the admin sees it. The admin gets a mail about flagged and disputed warnings, at most
  every 10 minutes and once for each warning. It is tried again when mail was down.
- The admin can hide any warning at once, as a fake or as a mistake. Each fake gives the poster a strike. Three strikes stop posting and voting until the admin
  unblocks the person, who can see why. Each of these is in the admin log.
- A flagged or disputed post that its poster deletes leaves the map, and the admin can still give the strike. Such posts are kept for 7 days, hidden ones for 30.
- When an account is deleted, its confirmed posts stay without the person and the others are deleted.
- Sample data for a demo, with `load-sample-data.bat`: 300 made-up people, their places, and 565 warnings of every type and state, always with fresh times. Each is
  marked as a sample. It is refused on a database with real accounts, and can be removed again.
- With 30,000 warnings in the database: the public list is written and zipped once for all visitors instead of for each, and the admin's lists, the check for
  the admin's mail, and a person's own votes and flags no longer read a whole table or all active warnings.
  Old warnings are deleted at most 5,000 at a time, so a long pause cannot make that fail.
- Everyone can read the warnings, and nobody sees who posted. They are kept in memory, so reading goes on when the database is down, for signed-in people too.
  The answer says how old the list is.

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
