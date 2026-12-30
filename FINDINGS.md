# Findings: area data, Oracle, speed and backups

What the early test work (2026-12-24) and the last tests (2026-12-30) taught us. The early work also tried official warning sources. The project
now shows community warnings only, so that part was taken out.

## Area data

Source: [lk_admin_regions](https://github.com/nuuuwan/lk_admin_regions) (MIT) at ea5c426, fetched 2026-12-24. A volunteer project, not an official list.

- All 340 Divisional Secretariat divisions load with a code, a shape and a name in English, Sinhala and Tamil.
- **31 Sinhala and Tamil names were cut off**, most of them at 17 or 18 characters. Kalutara was misspelled in Sinhala, and Kalmunai North had the
  same names as Kalmunai. Corrected on 2026-12-24 by migration V3, from table A5 of the
  [2024 census preliminary report](https://www.statistics.gov.lk/Resource/en/Population/CPH_2024/Population_Preliminary_Report.pdf),
  read from the pages by eye because the text in the PDF comes out damaged. Each name and its reason:
  `fixtures/divisions/name-corrections.csv`. The report has mistakes too (its Tamil name for Kalutara), so names that were complete were left alone.
- **Kalmunai and Kalmunai North** overlap. A pin in the overlap belongs to both. The source also lists separate pieces of these two
  as holes; the server's repair turns them back into land.
- For six divisions the size in the source is not the size of its own shape (Kalmunai: 12.7 and 6.5 square kilometres).
- 138 of the 340 shapes cross themselves slightly. Repair them when loading.
- The small map gives a different division from the medium one for about 0.5% of points. Use `e4_medium` (15 MB) on the
  server and the small one on the web map.
- `fixtures/divisions/old-codes.csv` holds eight codes from before the 2019 split of some divisions. No code was used again for a different place.

## Oracle

Tested with `gvenzl/oracle-free:23.26.4-slim-faststart`.

- Ready in 22 seconds the first time. Uses about 1.8 GB of a 2 GB limit. Sinhala and Tamil text came back correctly, and the data
  survived a stop and start. That was one light test; for load see "Speed".
- Docker on the test computer has 3.8 GB in total: two Oracles do not fit, so stop the site before the API tests.
- `DBMS_RANDOM` in an inner query is drawn again for every use of the column, unless `ROWNUM` keeps that query a step of its own.
- `FETCH FIRST` alone does not make Oracle use an index. Pick the page's ids from the index first, then join the table to them.
- The plan that counts is the one Oracle used (`v$sql_plan`, as `system`), also for queries inside a package. `FullTablesTest` reads it with 30,000 warnings.
- The image takes 6.5 GB of disk. It has no RMAN (Oracle's backup tool), so backups use Data Pump, see "Backup and going back".
- Docker's 10 seconds are too short for Oracle to close: it was cut off (exit code 137). With `stop_grace_period: 60s` it closes properly.

## Speed

Tested on one computer with up to about 4,200 active warnings and 41,614 in the table. 50 people post and vote while 50 others read. The times are p95:
95 of 100 requests were faster.

- **What was slow:** after each post and vote the whole list was read again, one person after the other. Now everyone who waits shares one reading, which starts
  after their changes were saved. With this alone the list got slower, because each waiting visitor then made the list again. So they share that too.
- **With pauses, as in normal use** (three runs before and after; 3,400 to 3,850 active warnings before, 3,900 to 4,200 after):

  | | Before | After |
  |---|---|---|
  | Post | 133 to 499 ms | 71 to 143 ms |
  | Vote | 152 to 552 ms | 68 to 133 ms |
  | List | 408 to 875 ms | 65 to 132 ms |

- **All at once, without a pause:** posts still take 2 to 2.5 s. Posts of one type wait for each other, so that two people cannot mark the same thing twice. This is
  left on purpose.
- **Memory is the next limit:** the API used 504 of its 512 MB, but did not run out.
- **700 "Notify me" emails** left in 215 seconds, 200 a minute, and codes for new accounts asked for meanwhile still arrived in less than 0.2 seconds.
- After a speed fix, measure the old version on the same data too. Otherwise it is easy to miss that the queue only moved.

## Backup and going back

- A Data Pump export (`expdp`) of the tables' owner, with the API stopped, took 164 seconds. Putting it into a new, empty database and starting the site on it took
  about 3.5 minutes. All 17 tables had the same rows, and people could sign in, post, vote and comment. The database was small (301 people, 625 warnings).
- A release that broke posting was replaced by the old one in 25 seconds. The old rules in the database came back by themselves.
- **The health check stayed green on the broken release**, because it only asks whether the database answers. After each release, post once by hand.
- A column that the new release added stays after going back. So a migration may only add things. One that removes or renames something can only be undone from a backup.

## Tools

- The vulnerability scanner skips Java packages whose version comes from Spring's parent file, and still says "No issues". CI
  scans the full resolved list instead.
- Spring Boot 4 uses Jackson 3 (`tools.jackson`), not Jackson 2.

## Not checked

- The other 646 Sinhala and Tamil names, and the English ones, against an official list.
