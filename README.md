<img src="docs/icon.svg" width="72" alt="">

# Sigilo

An Android keyboard that corrects, understands swipes and learns how you write, and that has no way to send any of
it: it doesn't ask for the internet permission. Spanish and English at the same time.

[Leer en español](README.es.md) · [**Download the APK**](https://github.com/rskinnear/sigilo/releases/latest)

![The keyboard in light colours, its emojis, and the keyboard in dark colours](docs/screenshots.png)

## What it does

- **Tap or swipe** in Spanish and English at once, without switching: "voy a hacer el deploy de la app".
- **Corrects** by where the finger fell, not only by which key it hit. Erasing right after a correction gives back what
  you typed.
- **Learns only if you say so.** It is off until you turn it on. You can see every word it learned, forget one, or erase
  everything.
- **Knows when to stay quiet.** Nothing is suggested, corrected or learned in passwords. Nothing is learned in private
  windows, addresses and emails.
- Emojis with skin tones, accents and symbols on held keys, number row, three key heights, light and dark.

Slide on the space bar to move the cursor. Hold it to change keyboards. Hold the suggestions bar to open the settings.

## Install

1. Download the `.apk` from [the latest release](https://github.com/rskinnear/sigilo/releases/latest) on your phone and
   open it. It needs Android 8 or newer. Android will ask to allow installing from your browser.
2. Open Sigilo and follow the two steps: turn it on, and choose it as the keyboard.

Android warns that any keyboard could collect what you type. That is true of keyboards in general, and the next section is
how to check this one. Keep another keyboard installed, at least at first.

There are no automatic updates: the app can't look for them. Watch this repository's releases to hear about new ones.

## Privacy, and how to check it

```mermaid
flowchart LR
    you([Your finger]) --> keys
    subgraph phone [Your phone]
        subgraph sigilo [Sigilo, with no permissions]
            keys[Keys] --> engine[Engine]
            dict[(Dictionaries,<br/>read only)] --> engine
            engine <--> learned[(What it learned,<br/>only if you allow it)]
        end
        engine --> app[The app you write in]
    end
    app -.->|whatever that app does| net((Internet))
    sigilo x--x|no permission| net
```

| | |
| --- | --- |
| **Internet** | The app doesn't ask for the permission, so Android blocks any connection it tried to open. It asks for no other permission either. |
| **What it stores** | Its settings, and, if you turn learning on, how many times you used each word, which word came before, and your recent emojis. |
| **Where** | In the app's private storage, which other apps can't read. It is left out of cloud backups and phone transfers. |
| **What it reads** | The letters around the cursor, up to 200, to know the sentence. They are not stored. |

To check it without trusting this page:

- On the phone: *Settings → Apps → Sigilo → Permissions* shows none. The three dots there list all of them, internet included.
- On a computer: `aapt2 dump permissions sigilo-*.apk` prints only the name of the package.
- Or read [the manifest](android/src/main/AndroidManifest.xml) and [build it yourself](#build-it). `./dev apk` fails if the
  app asks for anything.

**What it does not protect from.** The app you write in gets the text, as with any keyboard. Someone with your unlocked phone
can open the settings and see the learned words. They are not encrypted beyond what Android does with the whole phone.
Nobody outside the project has reviewed the code yet.

## How it works

```mermaid
flowchart TD
    touch[Touch: points and times] --> view[KeyboardView<br/>tap, swipe or hold?]
    view -->|tap| taps[TapDecoder<br/>words that explain where the fingers fell]
    view -->|swipe| swipes[SwipeDecoder<br/>words whose path looks like the trace]
    before[The words before] --> context[Context<br/>how likely is each word here,<br/>and in which language?]
    personal[(Personal<br/>your own habits)] --> context
    lexicon[(Lexicon<br/>120,000 words)] --> taps & swipes
    context --> taps & swipes
    taps & swipes --> typist[Typist<br/>capitals, spaces, corrections, undo]
    typist --> field[The app's text field]
    typist -->|if learning is on| personal
```

- **Tapping.** It searches a tree with every word for the ones that best explain where each finger fell, counting letters that
  are missing, extra or swapped.
- **Swiping.** Each word has an ideal path over the keys. The trace is compared with the paths of the words that start and end near
  it, the idea of [SHARK²](https://en.wikipedia.org/wiki/ShapeWriter). How much each difference weighs was fitted on real swipes.
- **Context.** Both are combined with how likely each word is after the one before, in each language, and with what you usually write.

There is no neural network and no model to download: it is counting and geometry, in about 900 lines of Kotlin with no libraries.

| Folder | What is in it |
| --- | --- |
| [engine](engine/src/commonMain/kotlin) | The decoders and the typing logic, in Kotlin Multiplatform. It opens no files and no connections. |
| [android](android/src/main) | The keyboard: keys, emojis, settings and storage |
| [device-test](device-test/src/main/kotlin/Fingers.kt) | Uses the keyboard from outside, as a person would |
| [web](web) | A demo of the same engine in a browser, in Spanish |
| [dictionaries](dictionaries) | Words and pairs of words, built by [tools](tools) from public sources |

## How well it works

`./dev eval swipes swipes-es taps-es taps-en`, on 27 December 2026:

| What | With what | Result |
| --- | --- | --- |
| Swiping in English | 4,157 swipes by real people, not used to fit the weights | 85.8% right at first, 92.1% in the first three |
| Swiping in Spanish | 3,090 **simulated** swipes | 89.3% right at first, 96.9% in the first three |
| Tapping in Spanish | 4,475 words with **simulated** mistakes | fixes 89.8% of the wrong ones, spoils 0.6% of the right ones |
| Tapping in English | 4,738 words with **simulated** mistakes | fixes 91.9%, spoils 0.1% |

Simulated results are good for comparing one version with another, not for knowing how it feels in the hand. The words before are
taken as correct. Having both languages at once costs less than one point against having only the right one. It has not been
compared with Gboard or any other keyboard.

## Build it

You need JDK 21 and, for the app, the Android SDK with `ANDROID_HOME` set.

```sh
./dev test      # the engine's tests
./dev apk       # the keyboard; signed with a debug key unless you set up your own
./dev install   # puts it on a phone connected by USB
./dev device    # uses the keyboard on a running emulator, with simulated fingers, and checks what gets written
./dev build && ./dev web   # the demo, on http://localhost:5180
```

`./dev data` builds the dictionaries again. It downloads about 160 MB of public sources and needs Python 3 and Hunspell with `en_US`.

### Another language

It needs three things: a list of words by frequency, a spelling dictionary, and example sentences. For many languages with an
alphabet they are public. Add the language to `LANGS` in [tools/build_data.py](tools/build_data.py), its sources to
[tools/get_data.sh](tools/get_data.sh) and, if the letters are in other places, its keys to
[Layout.kt](engine/src/commonMain/kotlin/Layout.kt). In a trial with German, simulated swipes came out right at first 90% of the
time, like Spanish. Languages such as Chinese or Japanese need a different engine.

For now this means building the app. Opening a language file from the settings is planned.

## What is missing

- Reading the keys aloud with TalkBack.
- Language files that can be added without building the app.
- Correcting each finger's own drift.
- Portuguese and German.

GIF search won't be added: it would need the internet.

This is a first version. It was tested on an Android 16 emulator: typing, passwords, numbers, addresses, the lock screen after a
restart, and turning the phone sideways. It is built for Android 8 and later, but older versions have not been tried.

## Licence

[GPL 3.0 or later](LICENSE), dictionaries included. Where everything comes from is in [NOTICE.md](NOTICE.md).
