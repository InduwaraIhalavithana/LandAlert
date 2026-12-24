"""Writes the SIMULATED weather warnings. None of them is real. Run from any folder: python make_simulated.py

The shape follows the CAP standard and second-hand descriptions of the Met Department feed. No real warning
could be saved in phase 0, so check these against the first real one (see capture.py).
"""
import hashlib
from pathlib import Path
from xml.sax.saxutils import escape

OUT = Path(__file__).parent / "simulated"
SENDER = "simulated@example.invalid"
MARK = {"en": "SIMULATED", "si": "ආදර්ශන", "ta": "மாதிரி"}
LIGHTNING = {
    "en": ("Lightning", "Severe lightning is likely this afternoon.", "Stay indoors. Do not stand under trees."),
    "si": ("අකුණු", "අද සවස් වරුවේ දැඩි අකුණු ඇති විය හැක.", "ගෙතුළ රැඳී සිටින්න. ගස් යට නොසිටින්න."),
    "ta": ("மின்னல்", "இன்று பிற்பகல் கடும் மின்னல் ஏற்படலாம்.", "வீட்டிற்குள் இருங்கள். மரங்களின் கீழ் நிற்க வேண்டாம்."),
}
RAIN = {
    "en": ("Heavy Rain", "Heavy rain above 100 mm is likely.", "Keep away from rivers and streams."),
    "si": ("තද වැසි", "මි.මී. 100 ඉක්මවන තද වැසි ඇති විය හැක.", "ගංගා සහ ඇළ දොළවලින් ඈත්ව සිටින්න."),
    "ta": ("கனமழை", "100 மி.மீ.க்கு மேல் கனமழை பெய்யலாம்.", "ஆறுகள் மற்றும் ஓடைகளிலிருந்து விலகி இருங்கள்."),
}
D = "2026-12-24T"
RATNAPURA = "Districts: Ratnapura, Colombo Divisional Secretariats: "
# key: text, time sent, starts, ends, status, message type, severity, area, replaces, CAP version
CASES = {
    "new": (LIGHTNING, D + "10:00:00", D + "12:00:00", D + "23:00:00", "Actual", "Alert", "Severe",
            RATNAPURA + "Kuruwita, Nivitigala, Avissawella, Ratnapura", None, "1.1"),
    "updated": (LIGHTNING, D + "13:00:00", D + "13:00:00", D + "23:30:00", "Actual", "Update", "Extreme",
                RATNAPURA + "Kuruwita, Nivitigala, Avissawella, Ratnapura, Eheliyagoda", "new", "1.1"),
    "cancelled": (LIGHTNING, D + "16:00:00", None, D + "23:30:00", "Actual", "Cancel", "Minor",
                  RATNAPURA + "Kuruwita, Nivitigala, Avissawella, Ratnapura, Eheliyagoda", "updated", "1.1"),
    "expired": (RAIN, "2026-12-22T08:00:00", "2026-12-22T09:00:00", "2026-12-22T20:00:00", "Actual", "Alert", "Moderate",
                "Districts: Galle Divisional Secretariats: Neluwa, Thawalama", None, "1.1"),
    "test-message": (RAIN, D + "09:00:00", D + "09:00:00", D + "23:00:00", "Test", "Alert", "Extreme",
                     "Districts: Kandy Divisional Secretariats: Doluwa", None, "1.1"),
    "unknown-name": (RAIN, D + "09:30:00", D + "10:00:00", D + "23:00:00", "Actual", "Alert", "Severe",
                     "Districts: Ampara Divisional Secretariats: DEHIATTAKANDIYD, PADAW IYA, Uhana", None, "1.1"),
    "starts-tomorrow": (RAIN, D + "11:00:00", "2026-12-25T06:00:00", "2026-12-25T18:00:00", "Actual", "Alert", "Severe",
                        "Districts: Matara Divisional Secretariats: Kotapola", None, "1.2"),
}


def file_id(key):
    return hashlib.md5(("simulated-" + key).encode()).hexdigest()


def alert(key, lang):
    text, sent, onset, expires, status, kind, severity, area, replaces, version = CASES[key]
    event, description, instruction = text[lang]
    tz = "+05:30"
    ref = f"<references>{SENDER},SIMULATED-{replaces},{CASES[replaces][1]}{tz}</references>" if replaces else ""
    start = f"<onset>{onset}{tz}</onset>" if onset else ""
    return f"""<?xml version="1.0" encoding="UTF-8"?>
<!-- SIMULATED for testing. This is not a real warning. -->
<alert xmlns="urn:oasis:names:tc:emergency:cap:{version}">
  <identifier>SIMULATED-{key}</identifier><sender>{SENDER}</sender><sent>{sent}{tz}</sent>
  <status>{status}</status><msgType>{kind}</msgType><scope>Public</scope><note>SIMULATED, not a real warning</note>{ref}
  <info>
    <language>{lang}</language><category>Met</category><event>{event}</event>
    <urgency>Expected</urgency><severity>{severity}</severity><certainty>Likely</certainty>
    {start}<expires>{expires}{tz}</expires>
    <headline>[{MARK[lang]}] {event}</headline><description>{description}</description><instruction>{instruction}</instruction>
    <area><areaDesc>{escape(area)}</areaDesc></area>
  </info>
</alert>
"""


for lang in ("en", "si", "ta"):
    (OUT / lang).mkdir(parents=True, exist_ok=True)
    items = ""
    for key in CASES:
        (OUT / lang / f"{key}.xml").write_text(alert(key, lang), encoding="utf-8", newline="\n")
        items += f"""<item><title>[SIMULATED] {key}</title><link>https://was.meteo.gov.lk/cap/{lang}/{file_id(key)}.xml</link>
<guid isPermaLink="false">cap:{lang}:{file_id(key)}</guid></item>\n"""
    (OUT / lang / "rss.xml").write_text(f"""<?xml version="1.0" encoding="UTF-8"?>
<!-- SIMULATED for testing -->
<rss version="2.0"><channel><title>SIMULATED CAP feed</title><language>{lang}</language>
{items}</channel></rss>
""", encoding="utf-8", newline="\n")
