#!/bin/bash
# Fails when git would publish a PDF (whatever its name), a .env file, or a password from the local .env.
set -euo pipefail
cd "$(dirname "$0")/.."
list=$(mktemp); trap 'rm -f "$list"' EXIT
git ls-files -z --cached --others --exclude-standard > "$list"
found=$(
  tr '\0' '\n' < "$list" | grep -iE '\.pdf$|(^|/)\.env$' | sed 's/^/Must not be in git: /' || true
  xargs -0 grep -laE '^%PDF-[0-9]' -- < "$list" | sed 's/^/This is a PDF: /' || true
  if [ -f .env ]; then
    xargs -0 grep -laFf <(sed -nE 's/\r$//; s/^[A-Z_]+=(.{6,})$/\1/p' .env) -- < "$list" | sed 's/^/Holds a password from .env: /' || true
  fi
)
if [ -n "$found" ]; then echo "$found"; exit 1; fi
echo "Checked $(tr -cd '\0' < "$list" | wc -c) files: no PDFs, .env files or local passwords."
