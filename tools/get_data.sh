#!/usr/bin/env bash
# Downloads the public sources into data/raw. Around 220 MB; nothing is sent, only fetched.
set -euo pipefail
cd "$(dirname "$0")/.." && mkdir -p data/raw/{freq,tatoeba,rla,lo,futo} && cd data/raw
get() { [ -s "$2" ] || curl -fsSL ${3:+-r "$3"} "$1" -o "$2"; }

freq=https://raw.githubusercontent.com/hermitdave/FrequencyWords/master/content/2018
get $freq/es/es_full.txt freq/es.txt
get $freq/en/en_full.txt freq/en.txt
get $freq/de/de_full.txt freq/de.txt
get $freq/pt_br/pt_br_full.txt freq/pt.txt
for l in spa eng deu por; do
  get https://downloads.tatoeba.org/exports/per_language/$l/${l}_sentences.tsv.bz2 tatoeba/$l.tsv.bz2
done
for v in es_CO es_AR; do
  get https://github.com/sbosio/rla-es/releases/download/v2.9/$v.oxt rla/$v.oxt
  mkdir -p rla/$v && unzip -qo rla/$v.oxt -d rla/$v
done
lo=https://raw.githubusercontent.com/LibreOffice/dictionaries/79195b017e6d70151337856c59e7d13d311d6630
for f in de/de_DE_frami pt_BR/pt_BR; do
  for e in aff dic; do get $lo/$f.$e lo/$(basename $f).$e; done
done
# Slices spread over the files: each one covers other people than the rest.
futo=https://huggingface.co/datasets/futo-org/swipe.futo.org/resolve/main
get $futo/LICENSE futo/LICENSE
for i in 0 1 2 3 4 5; do
  get $futo/dev.jsonl  futo/dev.$i.part  $((i * 50000000))-$((i * 50000000 + 7999999))
  get $futo/test.jsonl futo/test.$i.part $((i * 44000000))-$((i * 44000000 + 7999999))
done
