# Languages

[En español](languages.es.md)

Sigilo comes with Spanish and English. More can be added from a file, with no need of a new version of the app.

## Add one

1. Download the file on your phone.
2. In Sigilo's settings, under *Languages*, press *Add a language from a file* and choose it.

The app has no internet permission, so it can't download the file for you: your browser does. Android's own window opens to
choose it, and gives Sigilo that one file and nothing else.

| Language | File | Tapping: wrong words fixed | Swiping: right at first |
| --- | --- | --- | --- |
| German | [de.sigilo](https://github.com/rskinnear/sigilo/raw/main/languages/de.sigilo) (1.3 MB) | 92.4% | 91.6% |
| Portuguese (Brazil) | [pt.sigilo](https://github.com/rskinnear/sigilo/raw/main/languages/pt.sigilo) (0.9 MB) | 90.5% | 91.3% |

Measured on **simulated** typing, with Spanish and English on at the same time. Nobody has used them for daily writing yet.

It understands up to three languages at once. The main one decides the keys and wins a tie. The marked letters of the others come up
when a key is held; an ñ, ç or ß without a key of its own is shown in the corner of the one that has it. A third language costs
Spanish little: it fixes 89.4% of the wrong words with German on, 88.7% with Portuguese, and 89.8% with neither.

## Any other language

A plain list of words works too: a `.txt` with a word per line, the most common first, and how many times it was seen if that is
known. [FrequencyWords](https://github.com/hermitdave/FrequencyWords/tree/master/content/2018) has them for some sixty languages:
for French, download `fr/fr_50k.txt`. The name of the file has to start with the code of the language.

It will be worse than the files above. A list has names and misspellings in it, and doesn't say which word follows which. With
one, German fixed 89.0% of the wrong words instead of 92.8%, and got 85.8% of the swipes instead of 92.2%.

The language needs an alphabet that these keys can write, with or without marks. Greek, Russian or Arabic are refused for now:
the engine could read them, but the app has no keys for them. Chinese or Japanese would need a different engine.

## Make a good one

It takes a list of words by frequency, a Hunspell spelling dictionary, and example sentences. For many languages they are public.

1. Add the language to `LANGS` in [tools/build_data.py](../tools/build_data.py), next to German and Portuguese, and its sources to
   [tools/get_data.sh](../tools/get_data.sh).
2. `python3 -I tools/build_data.py fr` writes `languages/fr.sigilo` and keeps some sentences apart to measure it.
3. `./dev eval taps:fr:fr swipes:fr:fr+es+en` measures it, alone or with others.

Add its credits and licences too: they go inside the file and in [NOTICE.md](../NOTICE.md).

A `.sigilo` file is a ZIP with three text files. The app checks them before keeping them.

| File | Each line |
| --- | --- |
| `language.txt` | `format=1`, `code=de`, `name=Deutsch`, `rows=qwertzuiopü asdfghjklöä yxcvbnm`, `credits=…` |
| `words.txt` | A word and its cost, −100·ln of how often it appears, the most common first |
| `pairs.txt` | A word, how many times it was seen, and what followed it with how many times: `12 340 5:60 81:22`. Words are numbers of line in `words.txt`, from 0, and −1 is the start of a sentence |
