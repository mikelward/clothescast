# Gemini TTS Voice Evaluation

Results from a manual listening session conducted against real app output
(en-AU and en-GB, Gemini 2.5 Flash Preview TTS). All scores are subjective
1–10 ratings by the primary user unless noted.

> **Note (Gemini 3.8 move, 2026-11):** every eval here ran on 2.5 Flash
> Preview TTS, with the directive written into the text. The app now uses
> `gemini-3.8-flash-lite-tts` and sends the same directives as
> `speechMetadata.style`. A first listen preferred nothing over Flash-Lite.
> English has since been re-auditioned and re-worded ("Gemini 3.8 English
> forecaster" below); other languages and the personas are next.

> **Note (post-PR #323):** the newsreader directive this eval was
> conducted under is now opt-in via the new "Style" picker, with `Normal`
> (the v505-equivalent studio-voice preamble) as the default. The default
> voice has moved from Erinome to Leda alongside that change. A
> re-audition under Normal is pending — sections below remain the
> historical record of the newsreader-only eval, not the current
> recommendation.

---

## Gemini 3.8 re-audition (2026-11)

Every clip below is the request the app sends, built from its own source
by `scripts/gemini_tts.py`, so a change there is heard here. A holiday
case also does what the app does on the day: the holiday's persona, the
voice it switches to (a male persona on a female voice takes Charon; the
vampire always speaks in Algenib), and the greeting before the forecast.
The organ and sleigh-bell intros the app adds aren't rendered.

Set up once:

```bash
export GEMINI_API_KEY=your_key_here
```

**1. Everyday voices across the English locales** (Flash-Lite, which the
first listen preferred). 3 locales × 4 voices × 2 rolls = 24 clips, about
3 cents:

```bash
python3 scripts/compare-tts-models.py --models flash-lite --locales en-GB en-AU en-US --voices Despina Leda Vindemiatrix Charon
```

**2. Holiday themes**, as the app would play them on each day.
8 holidays × 2 locales = 16 clips:

```bash
python3 scripts/compare-tts-models.py --models flash-lite --locales en-GB en-US --holidays all --rolls 1
```

**3. Flash against Flash-Lite**, only where step 1 or 2 left a doubt, and
blind so the model doesn't colour the score:

```bash
python3 scripts/compare-tts-models.py --blind --locales en-AU --voices Leda --rolls 2
```

Then listen and score. It plays each clip in turn (aplay on Linux, afplay
on macOS) and prints a summary to paste back:

```bash
python3 scripts/rate-tts-clips.py /tmp/tts-models/
```

`--pattern en-AU` or `--pattern halloween` narrows it. Each case's
directory has a `prompt.txt` with exactly what was sent.

Listen for:

- **Nothing spoken that isn't the forecast.** No "Read the following…", no
  accent line. A transcript check found none, but listen anyway.
- **en-AU.** Its register sentence once rescued Iapetus from 5 to 9 on 2.5.
- **Personas.** In character without turning into caricature; the vampire
  still ends with its laugh.
- **Long style strings.** Google suggests short ones on 3.8 ("warm,
  unhurried"). To try one, add
  `--directive "A calm national-news weather presenter: measured, clear."`
  to step 1.
- **Ukrainian**, which neither 3.8 model lists:
  `--locales uk-UA --text "Сьогодні буде від 10 до 11 градусів. Одягніть светр і куртку."`

Record the scores in a dated section here, like the ones below.

---

## Gemini 3.8 English forecaster (2026-11)

The maintainer listened on `gemini-3.8-flash-lite-tts` (Flash only where
marked), with one sample forecast per locale and one or two rolls per clip.
The English forecaster now ships the winners: **K** for en-US, **L** for every
other English, each with `speechConfig.languageCode` and no accent line.

**The 2.5-era request on 3.8 (A):** directive plus accent line.
- en-AU, overall: "fine enough".
- en-AU Charon: a little inflection at sentence ends, and stress not quite on
  the right words. The directive's "Accentuate the ends of sentences" was
  tuned for 2.5's sentence-final lift.
- en-AU Despina: "a bit Queensland / Chilli from Bluey".
- en-AU Leda: good, but young, and not slow enough for a newsreader.
- en-AU Vindemiatrix: "isn't Australian at all".
- en-GB Charon: a little "jackit" for "jacket". Despina softens the "t" in
  "jacket" towards a stop. Both minor.

**Accent words backfire on 3.8.** With the accent coming only from the
style text, every word pulls somewhere:
- **B:** "an educated General Australian accent, as an ABC News presenter
  would" came out American, rhotic on "wear a jumper". ABC News is also the US
  network, and "General … accent" sits next to "General American", our own
  en-US line. 2.5 already found "General Australian" a weak anchor.
- **C:** B plus "a falling close" came out part British. "Educated, not
  broad" points at Cultivated Australian, the old RP-like ABC register.
- **D and E:** a short "polished ABC News weather presenter" line, on
  Flash-Lite and Flash. They carry the same "ABC" and "educated General
  Australian" cues as B, and got no verdict of their own.
- **The machine judge:** asked to judge these, `gemini-3.8-flash` called B
  British, so it can't tell accents apart. Judge by ear.

**`languageCode` anchors the accent.**
- **F:** A plus `en-AU` drifted Charon towards en-NZ.
- **G:** a short delivery-only line with no accent words, plus the code:
  "A calm national-news weather presenter: unhurried, measured and clear, each
  sentence settling to a falling close."
  - en-AU: Despina "quite good" on one roll and OK on the other; Charon "quite
    ok", acceptable.
  - en-GB: "good newsreader-y, about what I was going for".
  - en-US: "acceptable but not great", "a bit numb, not authentic/human".
    Every word in it turns energy down.

**Warmth, without American cues outside the US.**
- **H and I** (en-US): G plus "Speak with a General American accent.", and
  G as a "network-news weather anchor". I "sucks"; H got no verdict.
- **K:** "A warm, engaged evening-news weather anchor talking to viewers they
  like: natural and conversational, unhurried and clear, with real interest in
  the forecast."
  - en-US: "better, more human. Much more so."
  - en-AU: Despina a bit too bubbly but acceptable; Charon pretty good.
  - en-GB: one of two rolls **went American**. "Anchor" and "viewers" are US
    cues, and they beat the language code.
- **L:** "A warm but composed weather presenter on the national news, speaking
  to people they like: natural and unhurried, clear, with quiet interest in the
  forecast."
  - en-GB: "really quite good. They feel warm. Slightly unnatural but
    acceptably so."
  - en-AU: "really good".

**What shipped.**
- en-US takes K; every other English (en-GB, en-AU, en-CA, en-ZA, and any
  English the phone reports) takes L.
- English forecasts send `languageCode`, built from language and region only.
- The English accent lines and the en-AU register directive are gone.
- Other languages and the personas send exactly what they did on 2.5, with no
  language code. F showed the code alone can shift an accent, so each gets its
  own listen first.

**An en-GB forecast came out American** (reported 2026-12-28): Algenib on
the app's request, `en-GB` code included, with only "Today, it will be cold."
to say. Algenib was never heard on L, and the falling-intonation line was
added after this listen. en-GB now adds "Speak with a Standard British
accent.", the wording en-GB settled on for 2.5 ("Accent clarity-trim eval"
below), and keeps the code. The en-AU trouble with accent words didn't involve this one.
To hear it against the old request:

```bash
gb() { python3 scripts/compare-tts-models.py --models flash-lite --voices Algenib --rolls 8 --text "Today, it will be cold." --out "/tmp/gb/$@"; }
gb code-only --accent ""
gb standard-british
python3 scripts/rate-tts-clips.py /tmp/gb/
```

**Language codes are safe.** Gemini accepted `languageCode` for all 58 voice
locales the app offers. It also took `en-001`, `es-419`, Unicode extensions
(`-u-mu-celsius`) and `en_AU`, and refused only made-up languages (`zz-ZZ`).
The app sends language and region only.

### en-GB accent lines on 3.8 (2026-12-28)

The maintainer scored 36 clips blind: nine requests, four takes each, all
Algenib on `gemini-3.8-flash-lite-tts` with `languageCode: en-GB`, saying
"Today, it will be cold." The score is the accent only, from 1 (American) to
5 (properly British); the number after each note is that clip's score. Except
where the table says otherwise, the falling-intonation line was sent too.

| Accent line | Scores | Avg | Notes |
|---|---|---|---|
| "Speak with a Standard British accent." *(→ prod)* | 5, 5, 4, 5 | 4.75 | not sure (5); not sure (5); too nasal (4); too excited, too much stress on "will" (5) |
| "Speak in Received Pronunciation." | 5, 5, 5, 4 | 4.75 | meh (5); too stuffy (5) |
| "Speak in British English." | 5, 5, 4, 4 | 4.50 | too gravelly (5); unclear which accent, could be regional UK (4) |
| "Speak with a Standard Southern British accent." | 5, 5, 5, 3 | 4.50 | a bit too drive-radio excited (5); sounds good (5); very mixed (3) |
| "Speak in a natural, modern Southern British accent, not posh." | 5, 5, 5, 3 | 4.50 | quite good (5); too much stress on "will" (5) |
| "Speak with the clear accent of a British television news presenter." | 5, 5, 3, 4 | 4.25 | too low and whispery (5); fine but not great (5); fine, but could pass for Australian (4) |
| "Speak with a Standard Southern English accent." | 5, 5, 4, 2 | 4.00 | too much stress on "will" (5); too much stress on "will" (5); too much stress on "will" (4) |
| Code only, no falling-intonation line | 5, 1, 4, 5 | 3.75 | bad stress (5); really bad, not British (1); one of the leaders (5) |
| Code only (shipped then) | 5, 2, 1, 5 | 3.25 | a bit gravelly (5); weird mix of accents (2); US accent (1); not bad, would accept this (5) |

- **The code alone doesn't hold en-GB.** The clips scored 1 were both code-only.
- **Standard British** and **Received Pronunciation** never dropped below 4.
  A Received Pronunciation clip was "stuffy", so Standard British shipped
  (#1449).
- **Stress on "will"** was too strong in five clips, all with the
  falling-intonation line. Only four clips left it out, so that's a hint, not
  proof. The line stays: without it, short sentences can rise like a question.
  The next section tries other wordings.

### en-GB falling-intonation wording on 3.8 (2026-12-28)

A second blind round: 32 clips, all Algenib with the Standard British line and
`languageCode: en-GB`. Half say "Today, it will be cold." and half "Today, it
will be cool to cold. Rain.", four takes of each per wording. The score is
overall, from 1 (wouldn't want it) to 5 (would happily hear it every morning),
with flags for sounding like a question and for too much stress on "will". One
clip was flagged but not scored (–), and is left out of the average.

| Intonation line | "…cold." | "…Rain." | Avg | Question | "Will" |
|---|---|---|---|---|---|
| Current line *(prod)* | 4, –, 5, 4.5 | 4, 4.5, 5, 3 | 4.29 | 2 of 8 | 2 of 8 |
| Current line + "Stress the weather words, never small words such as "will"." | 4, 4, 4, 5 | 2, 5, 4, 3 | 3.88 | 1 of 8 | 2 of 8 |
| "Each sentence settles to a falling close, short ones included." | 3, 4, 5, 2 | 3, 3, 3, 3 | 3.25 | 4 of 8 | 3 of 8 |
| "Read every sentence as a plain statement that ends on a falling tone, even a single word such as "Rain."" | 1, 5, 2, 4 | 2, 2, 5, 3 | 3.00 | 2 of 8 | 1 of 8 |

- **The current line stays:** no rewording beat it. It still isn't reliable,
  and the takes of one request vary more than the wordings do.
- **"Rain." is the weak spot.** All nine question flags were on the 16 clips
  that end in it, whatever the wording, and none on "Today, it will be cold."
- **The accent still slips sometimes.** One take was American and one had "a
  little West Country", both on the plain-statement line.
- Best liked: a settling-close take, "warm and trustworthy", though its other
  takes scored 2 to 4.

### Falling-intonation run-off on 3.8 (2026-12-28)

The top two wordings again, same setup, five fresh takes of each sentence, 20
clips. The maintainer thought this round was marked a little more harshly.

| Intonation line | "…cold." | "…Rain." | Avg | Question | "Will" |
|---|---|---|---|---|---|
| Current line *(prod)* | 3, 5, 3, 4, 5 | 5, 5, 2, 1, 5 | 3.80 | 1 of 10 | 1 of 10 |
| Current line + "Stress the weather words, never small words such as "will"." | 2, 5, 3, 3, 4 | 4, 3, 3, 5, 3 | 3.50 | 3 of 10 | 2 of 10 |

- **The current line stays.** Asking for stress on the weather words didn't
  help: it got more "will" flags, not fewer.
- **Neither is reliable.** Takes of the current line ran from 1 to 5.
- **Question flags again only came with "Rain."**: four of ten clips here, and
  none on "Today, it will be cold."
- **Pace:** a "very good" take would ideally be "a touch slower", and two more
  were "a bit fast" or "a little rushed".

---

## Problem statement

The production directive at the start of the session was:

> "Read the following in a clean, crisp studio voice:"

Two separate issues were observed on different voices:

1. **Theatrical / villain delivery** — mostly on male voices (Orus, some
   Kore clips). The word "studio" likely pushes the model toward a dramatic
   broadcast register.
2. **Vinyl crackle / lo-fi texture** — an audio artifact baked into some
   clips by the model, audible as faint surface noise under the voice.

---

## Directive evaluation

Tests were run via `scripts/compare-tts-directives.py` against neutral
weather copy in en-GB, using Kore and Erinome as reference voices.

| ID | Directive | Erinome | Kore | Notes |
|---|---|---|---|---|
| A1 | `newsreader style — articulate but not theatrical, no audio effects` | 10 | 10 | Best overall; applied to production |
| A2 | `conversational — educated but not formal or posh` | 2 | 10 | Erinome sounds flat/unengaged |
| B1 | Current production (`clean, crisp studio voice`) | 10 | 10 | Identical text to A1 (sanity check) |
| B2 | `with a modern, approachable accent` | 5 | 7 | Loses clarity benefit |
| B3 | No style prefix (accent only) | 1 | — | Defaults to American English |

**Chosen directive:**

```
Read the following in a clear, educated newsreader style — articulate but
not theatrical or exaggerated. No audio effects, background noise, or
vinyl-style texture:
```

Rationale: "Newsreader" is the clearest single-word register signal the
model understands across locales. It suppresses theatrical delivery and
crackle without pushing into stiff/posh territory. It applies globally
before any per-locale accent clause.

---

## Voice evaluation

### en-AU testing

Tested with `scripts/compare-gemini-voices.py` and in the real app with
accent set to "Cultivated Australian — clear and educated, not broad."

| Voice | Score | Notes |
|---|---|---|
| **Erinome** | 10 | Perfect. Zero regional artifacts. |
| Kore | 7 | ABC regional news feel — acceptable |
| Aoede | 7 | Acceptable fallback |
| Iapetus | 6 | Slightly unnatural but clear |
| Orus | 5 | Play School / condescending register; acceptable if nothing better |
| Vindemiatrix | tested pre-newsreader | See en-GB row below |
| Achird | — | Bad; both testers agreed, dropped |
| Remaining ~9 voices | — | Theatrical or vowel issues; not listed |

After the newsreader directive was applied, Iapetus improved and Erinome
became clearly the best choice for en-AU.

### en-GB testing (Kore and Erinome)

`scripts/compare-tts-directives.py` with en-GB locale, newsreader directive.

| Voice | Score | Notes |
|---|---|---|
| **Erinome** | 10 | Crisp, educated, zero crackle |
| Kore | 10 | Clean newsreader; slightly regional on some clips |
| Aoede | — | "Alan Rickman" effect with newsreader + en-GB — dropped |

### en-GB testing (daughter's ratings, conducted on older "studio voice" directive)

The secondary tester evaluated the full picker list before the directive
change. These scores reflect the voice's character rather than directive
interaction.

| Voice | Score | Notes |
|---|---|---|
| **Aoede** | fave | Warm, smooth |
| Despina | 2nd fave | Gentle/smooth; added to picker |
| Vindemiatrix | liked | Gentle; added to picker |
| Achird | liked | Conflicts with primary tester's "bad" — not added |

Note: these ratings were on the old `studio voice` directive. Despina and
Vindemiatrix were added to the picker without re-testing on newsreader;
they may sound different. Aoede was excluded from the picker due to the
Alan Rickman issue under the production directive.

### Male voices

| Voice | Score | Notes |
|---|---|---|
| Charon | ok | Tested briefly in early sweep; Informative label fits weather |
| Sadaltager | untested in-app | Knowledgeable label; added alongside Charon |
| Orus | 4 | Theatrical affectations; dropped |

---

## Final picker list (shipped in PR #291)

```kotlin
val GEMINI_VOICES = listOf(
    TtsVoiceOption("Erinome",       "Erinome — Clear"),       // default
    TtsVoiceOption("Iapetus",       "Iapetus — Clear"),
    TtsVoiceOption("Kore",          "Kore — Firm"),
    TtsVoiceOption("Charon",        "Charon — Informative"),
    TtsVoiceOption("Sadaltager",    "Sadaltager — Knowledgeable"),
    TtsVoiceOption("Vindemiatrix",  "Vindemiatrix — Gentle"),
    TtsVoiceOption("Despina",       "Despina — Smooth"),
)
```

**Default: Erinome.** Scored 10/10 on neutral weather copy in both en-AU and
en-GB with the newsreader directive. Replaced previous default (Kore).

---

## Notes on voice reliability

- The directive suppresses the theatrical delivery register but **cannot
  override a voice's phonetic anchor.** Iapetus and Erinome went
  Queensland-broad on en-AU without the accent clause; the cultivated accent
  directive fixed it for Erinome but only partially for Iapetus.
- TTS responses are **not cached.** Emotionally charged weather copy
  ("dangerous icy conditions", "severe storm warning") may push voices toward
  dramatic delivery regardless of the directive. The newsreader directive
  reduces but doesn't eliminate this.
- **Voice Locale must be set explicitly** (not "System") to get the accent
  clause. With System/System, the locale falls back to `Locale.getDefault()`
  and Aoede or similar voices can sound unexpectedly regional.

---

## Weather-report style eval (2026-05)

Tests whether an explicit weather-broadcast directive improves on the
newsreader baseline. Run via `scripts/eval-weather-report-style.py` against
real InsightFormatter output:

> "Today will be cold to cool. Wear a jumper and jacket."

Seven voices × seven candidates × nine locales. en-GB and en-AU-general ran
all candidates; en-US ran B1/B2 only. The original en-AU (Cultivated) run is
stale — the prod accent was already changed to General Australian before that
eval; use en-AU-general results instead.

### Candidate averages

| Candidate | en-US | en-AU-gen | en-GB | Notes |
|---|---|---|---|---|
| weather-B2-with-emphasis *(→ prod)* | **9.1** | **7.9** | — | B1 + "gentle emphasis on clothing" |
| weather-B1-basic | 9.0 | 7.6 | **8.3** | "national news service, measured speed" |
| tweak-C1-authoritative | — | 7.4 | 7.6 | |
| tweak-C3-with-pauses | — | 7.1 | 7.3 | |
| tweak-C2-cadence *(was prod)* | — | 6.7 | 6.9 | |
| baseline-A2-newsreader | — | 6.3 | 5.9 | |
| baseline-A1-normal | — | 5.1 | 5.0 | |

B1 and B2 beat the old production directive (C2) by ~1 point consistently.
B2 wins en-US and en-AU-gen; B1 wins en-GB under the old accent directive.

### en-GB accent tuning

The original en-GB directive ("Standard Southern British") caused B2 to
underperform vs B1 (7.6 vs 8.3). Three replacements were tested with B2:

| Accent variant | B2 avg | Notes |
|---|---|---|
| en-GB-measured — "Standard British — clear and natural" | **8.3** | Matches B1; no degenerate cases |
| en-GB-presenter — "clear accent of a British television news presenter" | 7.6 | Charon collapses to 3 |
| en-GB-bbc — "Standard Southern British, as spoken by a BBC news presenter" | 6.9 | Flat across the board |

**en-GB-measured fixes B2 in en-GB.** Updated in prod.

### Final scores (B2 + updated accent directives)

| Locale | B2 avg |
|---|---|
| en-US | 9.1 |
| en-AU-general | 7.9 |
| en-GB-measured | 8.3 |

### Top voices

| Rank | Voice | Notes |
|---|---|---|
| 1 | **Aoede** | Consistent; one dip on old en-GB B2 (now fixed) |
| 1 | **Charon** | Rock-solid except en-GB-presenter (avoid that variant) |
| 1 | **Kore** | Consistent |
| 4 | **Despina** | Strong on B2; one degenerate on B1/en-AU-general |
| 5 | Erinome | Solid mid-tier |
| 6 | Leda | Degenerate on old en-AU (Cultivated) + B2; fine under current accents |
| 7 | Iapetus | Weakest overall |

### Shipped

- `GEMINI_TTS_STYLE_DIRECTIVE_WEATHER_FORECASTER` → B2 wording
- en-GB accent directive → "Speak with a Standard British accent — clear and natural."
  *(Superseded by the clarity-trim eval below — now "Speak with a Standard
  British accent.")*

---

## Accent clarity-trim eval (2026-05)

Tests whether the "clear and natural" / "klaren" / "claro" / etc. clarity
adjectives in `ACCENT_DIRECTIVES` add value, given that the WEATHER_FORECASTER
directive already says "Enunciate clearly and use a measured speed."

Run via `scripts/eval-weather-report-style.py --filter en-GB-prod-weather-B2`
and `--filter en-GB-bare-weather-B2`. Same 7 voices, same B2 directive, en-GB
locale only. Two accent variants:

- **prod:** "Speak with a Standard British accent — clear and natural." (was shipped)
- **bare:** "Speak with a Standard British accent." (clarity trimmed)

### Per-voice scores (en-GB, B2 directive)

| Voice | prod | bare | Δ |
|---|---|---|---|
| Aoede | 8 | 8 | 0 |
| Charon | 8 | 9 | +1 |
| Despina | 8 | 9 | +1 |
| Erinome | 2 | 8 | +6 |
| Iapetus | 5 | 8 | +3 |
| Kore | 5 | 9 | +4 |
| Leda | 7 | 9 | +2 |
| **avg** | **6.1** | **8.6** | **+2.5** |

### Findings

- **No voice regressed** under the clarity trim; every voice was same-or-better.
- **Erinome (2/10 → 8/10) was the most striking lift** — degenerate under prod,
  fine under bare. Iapetus (5 → 8) and Kore (5 → 9) — voices most prone to
  RP/villain register — also lifted significantly. The clarity adjectives appear
  to actively destabilise some voices, likely by pushing toward
  over-articulation.
- The prior eval (Weather-report style eval above) recorded prod en-GB at 8.3
  avg vs. 6.1 here — TTS run-to-run variance, mainly Erinome going degenerate
  this run. Bare is uniformly in the 8–9 band so the conclusion holds even on
  the optimistic 8.3 read of prod.

### en-AU spot check (on-device, shipping voices only)

Tested on the Firebase APK against the trimmed
`"Speak with a General Australian accent, not broad."` and the same B2
directive. Single read per voice, no re-rolls.

| Voice | Trim today | Historical (B2 + "— clear and natural, not broad.") | Verdict |
|---|---|---|---|
| Charon | 9 | "Rock-solid" (tied #1 overall) | consistent |
| Iapetus | 8.5–9 | "Weakest overall" (#7) | **improvement** |
| Leda | 8 | "Fine under current accents" (#6) | consistent |
| Despina | flat | "One degenerate on B1/en-AU-general" (#4) | pre-existing |

Average across the three non-flat voices ≈ 8.5 — right in line with the
en-GB trimmed average of 8.6. The trim generalises well from en-GB to
en-AU on three of four voices.

**No new regression.** Despina-on-en-AU was already flagged in the prior
en-AU-general eval as the one degenerate combo for that voice; what
on-device testing surfaced is the same voice-anchor limitation surviving
through the trim, not a new flaw the trim introduced. Iapetus actually
improved (from "weakest overall" to 8.5–9). Charon and Leda are stable.

A `"...General Australian accent — natural, not broad."` partial-trim
(drop "clear" only, keep "natural" as positive shaping) is worth a
follow-up sniff test if we want to specifically rescue Despina-on-en-AU;
otherwise users who want en-AU liveliness pick Charon, Iapetus, or Leda.

Erinome was also tested ad hoc — flagged as flat on en-AU and as
having an over-rhotic "sweater" on en-US under the old prod accent.
Both look like Erinome's phonetic anchor leaking through; the
clarity-trim eval below rescues en-GB (2 → 8) and the B3 eval rescues
en-AU (7 → 9), so Erinome stays in the picker after #353.

A follow-up en-US sniff-test under the current shipping config —
B2 directive + `"Speak with a General American accent."` (post-#351
trim, no "clear and natural") — rated **10/10**. The over-rhotic
"sweater" issue was a casualty of the old "clear and natural" accent
prod string and is fixed by the trim. Erinome on en-US is now a
strong shipping candidate (and a strong contender for default-voice;
see the TODO at the end of this doc).

### Bonus finding: de-CH

Single-voice spot check (Leda, German weather text):

- Original (`klaren deutschschweizerischen Akzent`): weird mishmash of Swiss
  German and Hochdeutsch — neither register, just confused.
- Clarity-trimmed (`deutschschweizerischen Akzent`): clean Schwiizerdütsch
  dialect.

The clarity word was the destabiliser. Trimming it lets the model commit to a
register. Schwiizerdütsch isn't standard broadcast Swiss-German for weather
(Schweizer Hochdeutsch would be), but the dialect is recognisable and pleasant
and the previous mishmash was the actual bug. A separate follow-up could push
de-CH toward Schweizer Hochdeutsch via directive shaping; keeping the cute
Schwiizerdütsch render is also a defensible choice.

### Shipped

- Clarity adjectives ("clear and natural", "klaren", "claro", чёткий, jasnim,
  selkeällä, 清晰, स्पष्ट, واضح, etc.) removed from every entry in
  `ACCENT_DIRECTIVES`. Variety descriptors ("Standard", "General",
  "hochdeutsch", "castellano", "neutro", "标准", "Fuṣḥā", literary/literary
  register markers in Russian / Ukrainian / Swahili) remain — those carry
  per-locale work that the directive doesn't.
- For locales where the only thing left after the trim was a tautology
  (e.g. "Italian with an Italian accent"), the entry simplifies to a bare
  language directive (`"Parla in italiano."`).

---

## B3 register-in-directive eval (2026-05)

Tests whether the per-locale variety descriptors in `ACCENT_DIRECTIVES`
("Standard British", "General Australian", "in einem hochdeutschen Akzent")
can collapse into the directive once the directive itself carries the
register signal. Hypothesis: with the directive instructing "Use the
language's standard variety, not a regional dialect", the per-locale
"Standard / General" qualifiers become redundant.

Run via `scripts/eval-weather-report-style.py`. Two conditions per locale:

- **B2 + with-variety** (control): current shipped, e.g. en-AU =
  `"Speak with a General Australian accent, not broad."`
- **B3 + bare** (treatment): directive gains
  `"Use the language's standard variety, not a regional dialect."`,
  accent drops the variety qualifier (e.g.
  `"Speak with an Australian accent, not broad."`)

Two locales tested formally; a third spot-checked.

### en-AU — clear win

| Voice | B2 + prod | B3 + bare | Δ |
|---|---|---|---|
| Aoede | 9 | 9 | 0 |
| Charon | 9 | 9 | 0 |
| Despina | 9 | 9 (re-rolls 8/8/9) | 0 |
| Erinome | 7 | 9 | +2 |
| Iapetus | **5** | 9 | **+4** |
| Kore | 6 | 8 | +2 |
| Leda | 7 | 5/7.5/8/7 (avg ~6.9) | mixed |
| **avg** | 7.4 | 8.3 | +0.9 |

Iapetus 5 → 9 is the standout — lifts a near-degenerate voice into the
shipping band. Leda showed wide variance (5 to 8) on en-AU under B3; see
"Leda dropped" below.

### en-GB — slight regression, off-brand

| Voice | B2 + prod | B3 + bare | Δ |
|---|---|---|---|
| Aoede | 8 | 7 | −1 |
| Charon | 9 | 9 | 0 |
| Despina | 9 | 9 | 0 |
| Erinome | 8 | 9 | +1 |
| Iapetus | 8 | 8 | 0 |
| Kore | 9 | 8 | −1 |
| Leda | 9 | 8 | −1 |
| **avg** | 8.6 | 8.3 | −0.3 |

Numerically a mild −0.3, but **qualitatively worse than the numbers
suggest** — voices under B3 read as "serviceable but not on-brand" for the
cultivated Weather Forecaster identity. The "Standard British" qualifier
was doing real work on en-GB; the directive sentence couldn't replace it.

### de-CH spot check (one voice each)

The directive change does *not* fix de-CH's broader register question; the
post-#351 clarity trim alone produces clean Schwiizerdütsch dialect. B3 +
bare-er accent (drop the "deutsch-" prefix from `deutschschweizerischen`)
nudged Leda toward Hochdeutsch but isn't shipping in this PR — kept
de-CH on the post-#351 string.

### Asymmetry interpretation

The directive sentence helps when the locale's accent anchor is
comparatively weak (en-AU "General Australian" is a less common phrase
in Gemini training than the en-GB equivalent) and adds noise when the
anchor is already strong (en-GB "Standard British" carries cultivated
broadcast register on its own). One directive change isn't the right
shape for both locales — hence the per-locale routing rather than a
global update.

### Negative findings (kept for posterity)

Single-voice tests on Despina + en-AU + B3 against several "more
newsreader feel" expansions. **All caused regressions on at least one
shipping voice** while only marginally helping Despina:

| Variant added on top of B3 | Despina | Charon | Iapetus |
|---|---|---|---|
| `+ "engaged, articulate, professional, not theatrical"` | 8.5 | **7.5** (British "jackit") | 8.5 (a bit fast) |
| `+ "engaged…" + "unhurried, measured pace"` | 9 (single roll) | **5** (too regional) | 9 (still slightly fast) |
| `+ "pausing briefly between key points"` | **5** | (untested) | (untested) |

Same pattern as the historical en-GB-presenter eval (`voice-evals.md`
above): every additional shaping clause has pulled some voice off-register
or off-accent. The directive prose is at the variance ceiling — single-
word tweaks are at or below the noise floor on the voices that respond
well, and reliably regress voices that were already at 9.

### Despina-as-default decision

After Leda showed wide variance on en-AU under B3 (rolls 5, 7.5, 8, 7 — only
1/4 hits user's ≥8 acceptance bar), Despina was probed as the default-voice
replacement:

| Locale | Despina score |
|---|---|
| en-GB B2 prod | 9 |
| en-GB B3 bare | 9 |
| en-AU B2 prod | 9 / 8.5–9 / 8 / 6–7 (4-roll variance) |
| en-AU B3 bare | 9 / 8 / 8 / 9 (4-roll, all ≥8) |
| en-US B2 prod | 8 |
| de B2 prod | 8.5–9 |

Despina is reliable, not dazzling — distribution clusters at 8–9 with a
single outlier at 6–7 on en-AU B2 prod (the condition we're moving away
from). Under the actual en-AU shipping condition (B3 + bare), all four
rolls were ≥8.

**Leda dropped from picker** (see picker section below): default goes
Leda → Despina. Leda's 5–8 lottery on en-AU under B3 is the immediate
trigger; the broader pattern (Leda below the user's ≥8 bar across
multiple configurations) supports the broader picker decision.

### Shipped

- Per-locale directive routing in `directiveFor(style, locale)`:
  WEATHER_FORECASTER on en-AU gets `GEMINI_TTS_STYLE_DIRECTIVE_WEATHER_FORECASTER_REGISTER`
  (B2 + the explicit "standard variety, not regional dialect" sentence);
  every other locale stays on the existing `GEMINI_TTS_STYLE_DIRECTIVE_WEATHER_FORECASTER`.
- `ACCENT_DIRECTIVES["en-AU"]` drops "General": `"Speak with an Australian accent, not broad."`
- All other locales unchanged from the post-#351 clarity-trimmed strings.

---

## Picker + default (2026-05, post-#353)

After the directive landscape stabilised (clarity-trim in #351, en-AU
register routing in #353), re-evaluated the full 11-voice picker against
the shipping configuration: the user's bar is ≥8/10 on every roll, with
single-roll degeneracies disqualifying.

### Cross-voice German spot check

Three voices were probed across the German locales we ship — driven by
the question of whether the picker needs a "weather forecaster" male
alternative beyond Charon. Single read per cell.

| Voice | de | de-AT | de-CH |
|---|---|---|---|
| Despina | 9 | 9 | 9 |
| Charon | 9 | 8.5 | fine |
| Iapetus | 9 | 8 | fine |

All three clear the bar across all three German locales. Confirms
Despina-as-default extends to German territory and gives the picker two
shipping male alternatives (Charon + Iapetus).

### Picker decision

Trimmed picker from 11 voices to 7, ordered with default first then by
character cluster:

| Voice | Label | Status |
|---|---|---|
| **Despina** | Smooth | Default. Validated en-GB / en-AU B3 (4-roll all ≥8) / en-US / de / de-AT / de-CH |
| Charon | Informative | Solid across locales; user's preferred male voice |
| Iapetus | Clear | Rescued by B3 routing on en-AU (5 → 9); solid elsewhere |
| Kore | Firm | Lifted by clarity-trim on en-GB (5 → 9); solid on B3 en-AU (8) |
| Erinome | Clear | Rescued twice — clarity-trim on en-GB (2 → 8), B3 on en-AU (7 → 9) |
| Aoede | Breezy | Strong consistent voice across locales |
| Leda | Youthful | Loses default slot to Despina but kept on user preference (see note) |

**Note on Leda:** the en-AU B3 4-roll variance (5 / 7.5 / 8 / 7, only
1/4 above the ≥8 bar) put her on the drop list during this eval. She
came back after a real-world listen on an older build where the user
rated her qualitatively strong. The variance data is real; the user's
preference is the spec. She loses the default slot to Despina's tighter
distribution but stays in the picker for users who want her character.

**Dropped:**

- **Sadaltager, Vindemiatrix, Algieba, Sulafat** — untested under the
  post-#351 + post-#353 shipping config. Trim-rather-than-extend approach:
  better to ship a smaller picker of voices the eval has actually
  validated than carry voices forward unchecked. Re-add follows a
  sniff-test if a real use case surfaces.
  *(Vindemiatrix came back in 2026-10; see "Picker additions" below.)*

### Shipped

- `GEMINI_VOICES` trimmed to the seven above, Despina first.
- `DEFAULT_GEMINI_TTS_VOICE` and `UserPreferences.DEFAULT_GEMINI_VOICE`
  → "Despina".
- Existing user picks are persisted by id; users on any of the four
  dropped voices keep their pick (no migration), they just won't see
  those entries in the picker if they reset to default.

### TODO: revisit default — Despina vs. Erinome head-to-head

Erinome was rescued twice in this eval arc — clarity-trim on en-GB
(2 → 8 in #351) and B3 routing on en-AU (7 → 9 in #353) — and a
follow-up en-US sniff-test under the current shipping config rated
**10/10**, fixing the historical over-rhotic "sweater" anchor. She
may now actually be the winner over Despina under the post-#353
shipping configuration. Needs a dedicated head-to-head across the
same six locales we used for Despina (en-GB / en-AU B3 / en-US / de /
de-AT / de-CH), multiple rolls per cell, before any default switch.
Tracked in `GeminiTtsClient.kt` next to `DEFAULT_GEMINI_TTS_VOICE`.

| Locale | Despina | Erinome |
|---|---|---|
| en-GB B2 prod | 9 | 8 (post-#351 bare; was 2 under old "clear and natural") |
| en-AU B3 bare | 9 / 8 / 8 / 9 (4-roll) | 9 (single roll) |
| en-US B2 prod | 8 | **10** (post-#351 trim, single roll) |
| de B2 prod | 8.5–9 | untested |
| de-AT B2 prod | 9 | untested |
| de-CH (post-#351) | 9 | untested |

---

## Algenib: vampire persona and forecaster (2026-10)

Algenib had never been tried before this round. It came up in
`scripts/compare-persona-voices.py` while picking a voice for the
Halloween vampire, then got a forecaster spot check.

### Vampire persona (pinned to Algenib in #1319)

| Voice | en-GB (5 takes) | en-US (3 takes) |
|---|---|---|
| Algenib | 9.2 (9, 10, 9, 8, 10) | 9.3 (9, 9, 10) |
| Schedar | 9.2 (9, 10, 8, 9, 10) | 3.3 (1, 2, 7) |
| Iapetus (previous pin) | 8.8 (9, 9, 9, 9, 8) | 4.0 (4, 3, 5) |
| Enceladus | 8.8 (9, 10, 8, 8, 9) | 6.7 (7, 7, 6) |
| Alnilam | 8.2 (10, 8, 6, 8, 9) | not run |
| Orus, Charon, Rasalgethi | dropped after round 1 | not run |

Schedar tied Algenib on en-GB and collapsed on en-US, which is why the
pin went to Algenib.

### Hungarian-accent prompt (#1374, reverted)

#1374 swapped "Transylvanian accent" for Bela Lugosi's Hungarian accent and
described Hungarian's falling pitch after each accent (Mády, Reichel & Beňuš
2013: Hungarian accent groups fall steadily from the stressed first syllable,
where Slovak's stay flat). It merged before a listening test. Algenib, three
takes each, both prompts rated in one sitting:

| Prompt | en-GB | en-US |
|---|---|---|
| Transylvanian (shipped) | 8.0 (8, 8, 8) | 7.7 (7, 8, 8) |
| Hungarian (#1374) | 8.0 (8, 8, 8) | 7.0 (7, 7, 7) |

The rater called the Hungarian en-GB 8s generous and the takes "not really
super vampirey", so the Transylvanian prompt came back. Low against the 9.2
and 9.3 above because the anchor moved between sittings; compare within a
table, not across.

### Darker and more exaggerated variants (2026-10, none shipped)

The target is the modern cliché count: exaggerated and dark, less smooth
than Lugosi. Rendered with `scripts/say.py` on en-GB, none beat the
Transylvanian prompt:

- **Exaggerated Hungarian, horror menace** (first-syllable stress, rolled Rs,
  W as V, TH as T or D, "rather than smooth or suave"): not dark enough.
- **Sinister** (low, slow, cold, near-whisper, the listener as the next
  victim): not exaggerated or dark enough.
- **Evil caricature** ("hammy", "dripping with evil") in Algenib, Charon,
  Orus and Enceladus on Flash and Pro: too weak and not dark enough. Pro
  laughed more reliably when the prompt only allowed a laugh.
- **Director's notes** (Google's profile / scene / notes / transcript layout,
  a midnight crypt): scored below with and without a language line.

| Model | Voice | "Language: British English." | No language line |
|---|---|---|---|
| Flash | Algenib | 7 | 6 |
| Flash | Charon | 7 | 5 |
| Pro | Algenib | 7 | 5 |
| Pro | Charon | 8 | 7 |

Dropping the language line lost in every pair, so it isn't what weakens
the accent. Pro with Charon was "a bit clearer and nicer, but not very
menacing". Wording alone hasn't reached dark; #1376 added a synthesized
organ intro instead.

### Forecaster (#1320 adds it to the picker)

Shipped accent and directive per locale (Despina not re-rated; it already ships):

| Locale | Pair | Algenib |
|---|---|---|
| en-AU | no-variety + B3 | **8.5–9** (two listens) |
| en-US | General American + B2 | 7 |
| en-GB | bare + B2 | 5 ("pretty average") |

Off the shipped path, en-GB-no-variety + B3 scored **7–7.5**, so Algenib's
en-GB weakness is mostly the B2 directive, not the voice. en-GB still ships
B2 for every voice, because B3 hurt Despina there in May. Before moving en-GB
to B3, re-rate Despina (and the other shipped voices) on both directives.
- Full-grid pass across locales: B3 scored 8–9 throughout; B1 and B2 dipped to
  4 in one block.
- German: sounded good on a quick device listen; unscored.

The scores were quick single listens, not the multi-roll distributions
used for the Despina default decision, so treat Algenib as a strong
male alternative (best on en-AU) rather than a default contender until it
gets that treatment.

---

## Untried voices on the shipped forecaster pairs (2026-10)

Every voice not in the picker and not already ruled out, rendered once on
each locale's shipped pair: en-AU no-variety + B3, en-GB bare + B2, en-US
General American + B2. Single listens, rated as gut scores: "roughly
indicative", not precise. Despina wasn't re-rated.

| Voice | en-AU | en-GB | en-US | avg |
|---|---|---|---|---|
| Vindemiatrix (F) | 8 | 7 | 9 | **8.0** |
| Enceladus (M) | 7 | 8 | 8 | 7.7 |
| Rasalgethi (M) | 7 | 7 | 8 | 7.3 |
| Algenib (M, for comparison) | 8.5–9 | 5 | 7 | ~6.9 |
| Algieba (M) | 6 | 7 | 7 | 6.7 |
| Alnilam (M) | 7 | 6 | 7 | 6.7 |
| Sulafat (F) | 6 | 6 | 8 | 6.7 |
| Schedar (M) | 6 | 5 | 8 | 6.3 |
| Sadaltager (M) | 6 | 5 | 6 | 5.7 |

None clears 8 in every locale, which the May picker voices did apart
from Leda (kept on preference despite a 5–8 en-AU spread). The
maintainer added the top three (Vindemiatrix, Enceladus, Rasalgethi) to the
picker anyway, as options rather than defaults (#1325). A multi-roll pass
would firm up these numbers.

### Picker additions (2026-10)

The picker now lists eleven voices. Algenib (#1320) joined after the vampire
rounds; Enceladus, Rasalgethi and Vindemiatrix (#1325) after this pass, each
after the existing voices of its gender. Defaults are unchanged: Despina
first, Charon the first male voice, the vampire pinned to Algenib.

---

## Holiday personas (2026-11)

Asked politely, the holiday personas came out close to everyday voices: the
leprechaun read as an ordinary Irish speaker. New prompts asked for the
over-the-top film or cartoon character, as the vampire's does. The scored takes
were told to end with a sign-off ("Ho ho ho!", "Happy New Year!", a laugh);
the shipped prompts instead end on the forecast, since a trailing flourish
makes the forecast harder to remember, while an opening greeting is welcome.

Blind A/B on Gemini 3.8 Flash-Lite, one sitting, en-GB with the voice the app
switches to on the day (Charon for the male personas, Despina for the host),
two takes a side, one score a side:

| Persona | Old | New | Shipped |
|---|---|---|---|
| Leprechaun | 7 | 8 | New |
| Pirate | 7 | 8 | New |
| Father Christmas | 7 | 7 | New; still not Santa enough (see round 2) |
| King | 8 | 7 | Old |
| Sci-fi narrator | 9 | 8 | Old |
| New Year's Eve host | lower | higher | New: very excited, but better; held en-GB on both takes, where an old take drifted American |
| President (en-US, Charon and Algenib) | slight lean | | Old prompt, pinned to Charon |

For the president the old prompt (blind A) got a slight lean over a grander
candidate ("soaring … unmistakably a great statesman … carved in stone"), and
Algenib was weaker than Charon with both, so the president is now pinned to
Charon, as the vampire is to Algenib.

### Round 2: Father Christmas prompts and voices

Three prompts (the shipped one; a "grandfatherly" one, very old and chesty,
chuckling throughout; and a one-line "Jolly old Father Christmas: deep,
booming, chuckling, slow and twinkly") in three voices, two takes each, blind:

| Voice | Shipped | Grandfatherly | Short |
|---|---|---|---|
| Algenib | 9 | 9 | 8 |
| Charon | 8 | 7 | 7 |
| Enceladus | 6 | not scored | not scored |

On Algenib the grandfatherly prompt was "distinctive and Christmassy, best of
the lot so far" and the shipped one "a little better still", so Father
Christmas is now pinned to Algenib with the shipped prompt. On Charon the
short prompt "sounds a bit Kelsey Grammer" and the grandfatherly one "a bit
old timey". No take said the "Ho ho ho!" the prompt asked for, which was
fine: a trailing flourish distracts from the forecast.

The rater noted that every take, old and new, has audible natural breaths,
likely new with 3.8, and that they aren't necessarily an improvement.

---

## Scripts

| Script | Purpose |
|---|---|
| `scripts/compare-tts-directives.py` | Generate clips for multiple directives × 2 voices in en-GB |
| `scripts/compare-gemini-voices.py` | Generate one clip per voice for a single directive |
| `scripts/eval-weather-report-style.py` | Generate clips for 7 candidates × 7 voices × 9 locales |
| `scripts/compare-persona-voices.py` | Render one persona's real prompt in several voices, N rolls each |
| `scripts/compare-tts-models.py` | The 3.8 re-audition: locales × voices × styles or holidays × models, optionally blind |
| `scripts/rate-tts-clips.py` | Play each clip (aplay on Linux, afplay on macOS), prompt for a score + notes |
| `scripts/say.py` | One-shot helper for rapid prompt iteration (prints / plays a single clip) |
| `scripts/gemini_tts.py` | Shared: builds the app's 3.8 request from its source; every script above uses it |
