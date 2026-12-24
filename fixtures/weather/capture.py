"""Saves every real weather warning on the public Met Department feed, in all three languages. No key needed.

Run: python capture.py      One run makes one check; warnings already saved are not downloaded again.
"""
import re
import sys
import urllib.request
from datetime import datetime
from pathlib import Path

BASE = "https://was.meteo.gov.lk/cap/"
OUT = Path(__file__).parent / "real"


def get(url):
    if not url.startswith(BASE):
        raise ValueError(f"Refused a link outside the feed: {url}")
    with urllib.request.urlopen(urllib.request.Request(url, headers={"User-Agent": "cap-feed-reader/0.1"}), timeout=20) as r:
        return r.read()


failed = saved = 0
listed = {}
for lang in ("en", "si", "ta"):
    try:
        rss = get(f"{BASE}{lang}/rss.xml")
    except Exception as e:
        print(f"{lang}: feed not read: {e}")
        failed += 1
        continue
    links = [x.strip() for x in re.findall(rb"<item>.*?<link>(.*?)</link>", rss, re.S)]
    listed[lang] = len(links)
    for link in (x.decode() for x in links):
        name = re.sub(r"[^A-Za-z0-9-]", "", link.rsplit("/", 1)[-1].removesuffix(".xml"))
        file = OUT / name / f"{lang}.xml"
        if file.exists():
            continue
        try:
            body = get(link)
            file.parent.mkdir(parents=True, exist_ok=True)
            file.write_bytes(body)
            (file.parent / f"rss-{lang}.xml").write_bytes(rss)
            saved += 1
        except Exception as e:
            print(f"{lang}: {link} not saved: {e}")
            failed += 1
print(f"{datetime.now():%Y-%m-%d %H:%M} active warnings {listed}, new files saved {saved}, failures {failed}")
sys.exit(1 if failed else 0)
