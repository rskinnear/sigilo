# Credits and licences

Sigilo is free software: you can redistribute it and modify it under the terms of the GNU General Public License,
version 3 or later. See [LICENSE](LICENSE). It comes with no warranty.

## Dictionaries

The files in [dictionaries](dictionaries) and [languages](languages) are built by [tools/build_data.py](tools/build_data.py) from the works below.
They hold words with their frequency and counts of which word follows which; no sentence is copied into them.
They are distributed under GPL 3 or later, which their sources allow.

| Source | Used for | Licence |
| --- | --- | --- |
| [FrequencyWords](https://github.com/hermitdave/FrequencyWords), by Hermit Dave, from [OpenSubtitles 2018](https://opus.nlpl.eu/OpenSubtitles-v2018.php) | How often each word is used | [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/), which [can be adapted under GPL 3](https://creativecommons.org/share-your-work/licensing-considerations/compatible-licenses/) |
| [Tatoeba](https://tatoeba.org), by its contributors | Which word follows which | [CC BY 2.0 FR](https://creativecommons.org/licenses/by/2.0/fr/) |
| [RLA-ES](https://github.com/sbosio/rla-es), by Santiago Bosio and contributors: Colombia and Argentina | Spanish spelling | GPL 3 or later, LGPL 3 or later, or MPL 1.1 or later; used here under GPL 3 |
| [igerman98](https://www.j3e.de/ispell/igerman98/), by Bjoern Jacke, with frami, by Franz Michael Baumann | German spelling | GPL 2 or GPL 3; used here under GPL 3 |
| [VERO](https://github.com/LibreOffice/dictionaries/tree/master/pt_BR), by Raimundo Santos Moura and contributors | Portuguese spelling | LGPL 3 or MPL; used here under LGPL 3, which GPL 3 includes |
| [SCOWL](http://wordlist.aspell.net), Copyright 2000-2011 by Kevin Atkinson, through Hunspell's `en_US` | English spelling | Permissive, notice below |

> Permission to use, copy, modify, distribute and sell these word lists, the associated scripts, the output created
> from the scripts, and its documentation for any purpose is hereby granted without fee, provided that the above
> copyright notice appears in all copies and that both that copyright notice and this permission notice appear in
> supporting documentation. Kevin Atkinson makes no representations about the suitability of this array for any
> purpose. It is provided "as is" without express or implied warranty.

## Other parts

- **Emoji list**, built by [tools/build_emoji.py](tools/build_emoji.py) from
  [Unicode's emoji-test.txt](https://www.unicode.org/Public/emoji/latest/emoji-test.txt).
  Copyright © 1991-2026 Unicode, Inc., under the [Unicode License v3](licenses/UNICODE.txt).
- **Swipe weights**, fitted with the real swipes of [swipe.futo.org](https://huggingface.co/datasets/futo-org/swipe.futo.org),
  under the MIT licence. The swipes themselves are not included.
- **The idea of the swipe decoder** comes from SHARK², by Per Ola Kristensson and Shumin Zhai (2004).
- The app includes the [Kotlin standard library](https://github.com/JetBrains/kotlin), under Apache 2.0.
