#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
rm -rf web/dist && mkdir -p web/dist/{engine,data}
cp web/*.{html,css,js,webmanifest,svg} web/dist/ 2>/dev/null || true
cp engine/build/dist/js/productionLibrary/*.mjs web/dist/engine/
cp dictionaries/*.txt web/dist/data/
{ head -400 data/eval/es.txt; } > web/dist/data/practice.es.txt
{ head -400 data/eval/en.txt; } > web/dist/data/practice.en.txt
du -sh web/dist
