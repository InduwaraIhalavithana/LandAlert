# Findings: area data and Oracle

What the early test work (2026-12-24) taught us that LandAlert still uses. That work also tried official warning sources. The project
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
  survived a stop and start. This was one light test, not a load test.
- Docker on the test computer has 3.8 GB in total: two Oracles do not fit, so stop the site before the API tests.
- `DBMS_RANDOM` in an inner query is drawn again for every use of the column, unless `ROWNUM` keeps that query a step of its own.
- `FETCH FIRST` alone does not make Oracle use an index. Pick the page's ids from the index first, then join the table to them.
- The plan that counts is the one Oracle used (`v$sql_plan`, as `system`), also for queries inside a package. `FullTablesTest` reads it with 30,000 warnings.
- The image takes 6.5 GB of disk. It has no RMAN (Oracle's backup tool), so plan backups with Data Pump and test a restore.

## Tools

- The vulnerability scanner skips Java packages whose version comes from Spring's parent file, and still says "No issues". CI
  scans the full resolved list instead.
- Spring Boot 4 uses Jackson 3 (`tools.jackson`), not Jackson 2.

## Not checked

- The other 646 Sinhala and Tamil names, and the English ones, against an official list.
