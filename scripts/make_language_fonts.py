"""Makes two tiny fonts with only the letters of the words on the language buttons, so that a visitor who reads one language
does not load the whole fonts of the other two (180 kB). Run in the project folder, after `npm ci` in web/:
uv run --with fonttools==4.60.1 --with brotli==1.1.0 scripts/make_language_fonts.py"""

from fontTools.subset import main

for script, word in [("sinhala", "සිංහල"), ("tamil", "தமிழ்")]:
    main(
        [
            f"web/node_modules/@fontsource-variable/noto-sans-{script}/files/noto-sans-{script}-{script}-wght-normal.woff2",
            f"--text={word}",
            "--layout-features=*",
            "--flavor=woff2",
            f"--output-file=web/src/styles/fonts/name-{script}.woff2",
        ]
    )
