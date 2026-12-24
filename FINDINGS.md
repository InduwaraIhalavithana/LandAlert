# Findings: disaster warnings

2026-12-24. **Phase 0 is complete.** This is a proof, not the product: no website yet. Plan:
`disaster-warnings.md` (kept outside this repository).

## Result

| Must be true | Result |
|---|---|
| All divisions load with 3 names, a code and a shape | **Yes**, 340 of 340. Two shapes (Kalmunai, Kalmunai North) are wrong at the source |
| Real landslide days parse | **Yes**, all 621 days. But the copy leaves areas out, see below |
| A weather warning parses in three languages | **Yes, simulated only.** The real feed works but was empty |
| Oracle runs in the memory available | **Yes, but tight.** See section 4 |

17 tests pass. Seven parts were broken on purpose and the tests caught each one.

## 1. The volunteer's landslide copy is not safe as the main source

I compared it with 75 official PDF files (70 different reports, 47 days). Many are busy days, picked on purpose, so this is
not a fair sample of all days. Two separate faults:

- **It skips names it does not know, without an error.** Against the very same report, some area was missing on 16 of 34
  days, and a red (level 3, evacuate) area on 10 of 34. From 27 to 30 Nov 2025 it left out Norwood, Mathurata, Nildandahinna,
  Thalawakele and Kothmale West, all red. It still happens: Ambagamuwa (red) on 25 Sep 2026, Kuruwita (yellow) on 15 Dec 2026.
- **It keeps one report per day.** The government sent more than one on 126 of 624 days. On 26 Oct 2026 the copy has no red
  area; the 18:00 report has 10 (also checked by eye on the page).
- It drops the validity time and the message number.

**Decided (owner, 2026-12-24):** read the official PDFs from the DMC page ourselves and use the copy only as a cross-check.
The proof already does it: all 75 PDFs were read, and every name it could not place was reported.

## 2. Answers to the open questions

- **When is a landslide report old?** After 24 hours. All 75 PDFs give a validity period of exactly 24 hours.
- **What do LK-2304 and LK-2316 mean?** Kothmale West (now LK-2302) and Norwood (now LK-2314), from the 2019 split of
  Nuwara Eliya. An older list of 339 divisions has six more old codes; all eight are in `old-codes.csv`. No code was reused
  for a different place.
- **Who issues landslide warnings?** The National Building Research Institute (NBRI, before: Organisation, NBRO). DMC only
  publishes them. The PDF has official wording for each level in three languages: use it for FR-19.
- **How do the weather feeds join languages and mark updates?** Not confirmed; needs a real warning. Another public project
  that reads the feed describes the same file id in all three languages, a new id when the text changes, and standard CAP
  `Cancel` and `references`. The simulated files follow that.

## 3. Rules for phase 2

1. An unknown or shared name is never dropped or guessed. Real landslide reports have typing
   mistakes ("Bibila in"), and another project notes them in weather warnings too ("PADAW IYA").
2. **Kalmunai and Kalmunai North:** always warn both. Same Sinhala and Tamil name, and their shapes overlap.
   Do the same for "Kotmale" (now East and West).
3. Match on the English file and join Sinhala and Tamil by file id.
4. The feed's own date is just the time of the request, so show "last checked", never "last updated", for weather.
5. A weather warning may vanish from the feed with no cancel message. Decide what to show then.
6. Repair the shapes when loading (138 of 340 cross themselves slightly). The small map gives a different division from the
   medium one for about 0.5% of points, so use `e4_medium` (15 MB) on the server and the small one on the web map.
7. A day can hold several reports. The newest wins, even if less severe. Order them by the time **inside the PDF**, never by
   the website: it lists the 27 Nov 2025 23:00 report under 28 Nov, which would hide a later one with 90 red areas.
8. `tabula` (PDF tables) has had no release since 2021. It works; check for security notices in phase 1.

## 4. Oracle

Tested with `gvenzl/oracle-free:23.26.4-slim-faststart`, beside another running project.

- Ready in 22 seconds the first time. Uses about 1.8 GB of a 2 GB limit, was not killed, and the other project kept answering.
- The 340 divisions loaded, Sinhala and Tamil came back correctly, and a small PL/SQL package found names in all three
  languages and refused unknown and shared ones. The data survived a stop and start.
- **Watch out:** Docker has 3.8 GB in total, so stop other projects before running Oracle, the API and Kubernetes together.
  This was one light test, not a load test.
- The image takes 6.5 GB of disk. It has no RMAN (Oracle's backup tool), so plan backups with Data Pump and test a restore.
- `docker compose up -d --wait` starts it, `docker compose stop` stops it. Passwords are in `.env`, which git ignores.

## 5. Found in phase 1 (2026-12-24)

- **The volunteer source cuts translated names at 18 characters.** About 30 of the 680 Sinhala and Tamil names lose their end,
  mostly in Jaffna, Batticaloa, Kurunegala and Anuradhapura. "Sri Jayawardanapura Kotte" in Sinhala ends after one letter
  of "Kotte". Kalutara in Sinhala is also spelled with a wrong letter (කඵතර, should be කළුතර). The English names are complete.
  **Fix before real people read them (phase 3)**, from an official list, with a new migration. A cut name also cannot match a
  full name in a Sinhala or Tamil warning, so phase 2 must keep matching on the English file.
- **`tabula` itself has no security notice, but it brings three old packages** (phase 2 needs it for the PDFs): `gson` 2.8.7
  (use 2.8.9 or newer), and `bcprov-jdk15on` / `bcmail-jdk15on` 1.69 with a critical notice and no fix. Leave those two out and use
  `bcprov-jdk18on` 1.85 or newer if PDFBox needs it. PDFBox 2.0.37 has no open notice.
- The scanner skips Java packages whose version comes from Spring's parent file, and still says "No issues". CI scans the full
  resolved list instead.
- Spring Boot 4 uses Jackson 3 (`tools.jackson`). The proof uses Jackson 2, so its imports change when it moves.

## Not checked

- A real weather warning, in any language.
- The Sinhala and Tamil division names against an official list.
- PDFs before 21 Nov 2025: older layouts may differ.
- Permission to publish the DMC PDFs. Do not put them in a public repository before that is settled.

## What is here

| Folder | Holds |
|---|---|
| `proof/` | Java 17 code and tests |
| `compose.yaml`, `oracle/` | Oracle, and the two test scripts |
| `fixtures/divisions/` | 340 divisions, shapes, other spellings (`aliases.csv`), old codes |
| `fixtures/landslides/` | The copy (`all.json`), the list of reports, 75 official PDFs |
| `fixtures/weather/simulated/` | 7 simulated warnings in 3 languages, marked SIMULATED |
| `fixtures/weather/real/` | Real feed files: only the empty feed so far |

Save real weather warnings (safe to run any time; run it on a stormy day):

    python fixtures/weather/capture.py

Sources, fetched 2026-12-24: `nuuuwan/lk_admin_regions` at ea5c426 and `nuuuwan/lk_dmc_landslides` at 0154ed3 (both MIT),
DMC report PDFs from dmc.gov.lk, Met Department CAP feed (public domain).
