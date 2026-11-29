# Export: Batch Render

Author: Color Parade. A mod for [Patchbay](https://github.com/shaboogen-dev/Patchbay) (the BML mod loader) that brings Reaper-style batch rendering to Bitwig Studio. Not affiliated with Bitwig.

Collect clips, time selections, cue sections and tracks as **jobs**, give each its own range, output, format, file name and normalizing, then render them all in one go.

**Built and tested for Bitwig Studio 6.1.7 on macOS.** Mods hook into Bitwig's internal code, which changes with every Bitwig release and differs between platforms: on any other version or platform it may not load until it's rebuilt (see [Building](#building)).

## Installing

1. Install [Patchbay](https://github.com/shaboogen-dev/Patchbay) and start Bitwig through it once.
2. Download `batch-render-<version>.zip` from this repository's **Releases** page.
3. In Patchbay, choose **Mods > Add Mod...** and pick the ZIP. It needs four of Patchbay's frameworks, which come with Patchbay: *Actions and Menus*, *Settings*, *Notifications* and *Panels*.
4. Start Bitwig through Patchbay. The **Batch Render** button is in the bottom panel bar.

## Adding jobs

| From | Becomes |
|---|---|
| Right-click **clips** > **Add to Batch Render** | one job per clip, over the clip (plus the tail), as a stem of its track |
| Right-click a **time selection** > **Add to Batch Render** | one job: a mix of the tracks it spans, over the selection (plus the tail) |
| Right-click a **cue marker** > **Add to Batch Render** | one job per selected cue section (marker to the next marker); **Add All Cue Sections to Batch Render** adds every one |
| Right-click **track headers** > **Add to Batch Render** | one job: those tracks as stems, over the range set in Settings |
| **Add Selection to Batch Render** (a shortcut you bind) | whatever is selected, as the right-click item does |
| **Export Audio** with **Add to Batch Render** ticked | the export as a job instead of rendering at once |

Each item has an **as Stems via Master** version.

## The Batch Render panel

Open it from the **Batch Render** button in Bitwig's bottom panel bar. **Render (n)** renders every ticked job in order; **Clear** empties the list; **Clear all names** puts every job back to its default file names; **Folder** chooses where new jobs (and the jobs still waiting) render to.

| Column | |
|---|---|
| tick | ticked jobs render; the header ticks all |
| Type | Clip, Time selection, Cue section, Tracks, Export Audio. Click it to select in Bitwig what the job was made from |
| Job | the project and what plays |
| File name | the job's file-name pattern, with wildcards. Click to type; the header sets every ticked job |
| Range | bars or cue names (`Intro-Chorus`) and the file's length (m:ss, tail included, from the tempo map). Click to type bars or cue names, or tick cue sections below |
| Output | **Mix** (one file: the master), **Stems via master** (a file per track, soloed through its groups, returns and the master), **Stems** (from each track's output), **Dry stems** (before each track's effects) |
| Format | WAV 16 (new jobs) / 24 / 32-bit float, FLAC 16 / 24, MP3, WAV 24 + MP3. The header sets every ticked job, and new jobs from then on |
| Normalize | Off, Peak, True peak, Loudness (LUFS), RMS, with the targets from Settings. WAV only |
| Solo/Mute | a summary of the job's solos and mutes |
| Status | Queued, Rendering, Done, Failed (the reason behind its (i)) |

Drag a row by its grip (the dots on the left) to reorder it; the × on the row under the mouse removes it. Column edges in the header drag to resize.

### The job's pane

Below the table, the clicked job's pane shows:

- **Files**: every file the job will write, with every wildcard filled in, and where.
- **Output** and **Include master FX** (the master's own devices and fader, for what goes through the master).
- **Solo / Mute**: every track as in the arranger (indented in its groups, effect tracks tagged FX). For a mix, **S** is what plays (none soloed: everything) and **M** what's silent; for stems, **S** is which tracks get a file. **All tracks / Returns / None**, **All off** and **Current mixer** set them at once. The solos and mutes start as the mixer was when the job was added, and are applied only while it renders; your own are put back after.
- Warnings when stems would count something twice (returns with Stems via master; a track inside a soloed group).
- **Duplicate** (a copy right after it, every setting included, to render in another format, say), **Show in arranger** (selects its time selection, clip, cue marker or tracks again) and **Update from selection** (takes the arranger's selection now as its range and tracks, keeping its other settings).

Clicking **Range** shows the project's cue sections with tick boxes: the range runs from the start of the first ticked section to the end of the last, everything between included.

Clicking **File name** (or **Wildcards**) shows the name builder: a **Separator** (None, Space, ` - `, `_`, `-`, `.`, `/` for a sub-folder, or Custom), **Undo last**, **Clear name**, **Apply to all jobs**, the files it gives, and every wildcard with its value for this job; click one to add it after the separator. Text typed in a field is kept when you click elsewhere in the panel.

## Wildcards

| Wildcard | Becomes |
|---|---|
| `$project` | the project's name |
| `$track` | the track's name (`Master` for the mix) |
| `$tracknumber` | the track's position: `01`, `02` ... (`00` for the master) |
| `$index` / `$count` | the file's position in the job / how many files it writes |
| `$orig` | the job's default name for the file |
| `$folder` | the name of the folder it renders to |
| `$range` | the job's bars, `bars 9-17` |
| `$type` | Clip, Time selection, Cue section, Tracks |
| `$clip` | the clip's name (the track's name when it has none, or for other jobs) |
| `$region` | the cue names of the job's range (`Intro-Chorus`) |
| `$group` / `$topgroup` | the group the track is in / the outermost one |
| `$custom1` … `$custom4` | your own texts, typed in the wildcard list (kept between sessions) |
| `$job` | the job's number |
| `$date` `$time` | `2026-11-22`, `14-05-09`: when the job rendered |
| `$year` `$month` `$day` `$hour` `$minute` `$second` | the parts |
| `$$` | a literal `$` |

Wildcards ignore case. Empty ones leave no stray separators. A `/` makes sub-folders inside the render folder; a name can't climb out of it. Characters a file system refuses become `_`. **When a new name is taken** (Settings): *Add a number* (`Bass 2.wav`, default) or *Overwrite it*.

## Normalize

Per job (the Normalize column), with the targets in **Settings > Mods > Batch Render: Normalize**: Peak (dBFS), True peak (dBTP, 4x oversampled), Loudness (LUFS-I, BS.1770-4), RMS. Options: keep true peaks under a ceiling (a gain cap, not a limiter), only turn files down, and change all files of one job by the same amount (stems stay balanced). WAV files only (16/24/32-bit PCM, 32/64-bit float, RF64); integer files get TPDF dither. Each file is processed in a copy that then replaces it.

## Shortcuts

Under **Batch Render** in Settings > Shortcuts: **Render Batch**, **Add Selection to Batch Render** (and as Stems via Master), **Show Batch Render**, **Remove Selected Batch Render Job**, **Tick All Batch Render Jobs**, **Remove Last Batch Render Job**, **Clear Batch Render**, **Edit File Name Patterns**, **Show File Name Wildcards**.

## Limits

- **The jobs aren't saved with the project.** They last until Bitwig quits.
- **Not together with** *Export: Stems with Bus Effects* or *Export: Cue Sections*: they take over the same Export Audio call, and Patchbay refuses to load both. This mod covers both (Stems via master, cue sections).
- Stems via master solo each track in turn, so level-dependent effects on groups, returns and the master hear one track at a time; the stems summed can differ from the mix where those work harder on the full mix. If Bitwig quits mid-render, a track can stay soloed.
- Lengths assume a tempo over 60 BPM.
- Normalizing works on WAV files only: with **WAV 24 + MP3**, the MP3 is left as rendered (the Normalize column then says "(WAV)"). Files that are silent (peaks below -70 dBFS) are left alone.
- A job added from Export Audio takes the format chosen there when one of the presets matches it (Opus and Vorbis aren't presets).
- Clicking a wildcard while a name is being typed keeps the text but doesn't add the wildcard: click it again.
- Built and tested on macOS with Bitwig 6.1.7.

The stems-through-the-master approach is that of *Export: Stems with Bus Effects* by kalifrn (MIT licence).

## Building

The source is written against Bitwig 6.1.4's names (Windows) in `src/`, like BML's own mods; `ports/` holds the same source in macOS 6.1.4 and 6.1.7 names, made with BML's source porter. Only the macOS 6.1.7 build has been tested in Bitwig; the others compile, but nobody has run them. On a Mac with Bitwig and a JDK 25+ (`brew install openjdk`):

```sh
sh build-mac.sh ~/path/to/BML-<version>-macos macos-6.1.7     # or macos-6.1.4: match your Bitwig
```

It compiles against your own Bitwig's jar, writes `build/batch-render-<version>.zip` and runs BML's offline check (`PREPARE_OK`). Add the ZIP in Patchbay with **Mods > Add Mod...**.

`test/EngineTest.java` tests the file names, the WAV code and the meters, without Bitwig:

```sh
mkdir -p /tmp/br && javac -d /tmp/br src/com/colorparade/batchrender/{FileNames,Wav,Meter,Normalizer}.java test/EngineTest.java && java -cp /tmp/br com.colorparade.batchrender.EngineTest
```

## Status and forks

This mod is shared as is. I'm not planning to maintain it, take feature requests or port it to new Bitwig versions, so issues may go unanswered. If you want to fix something, add a feature or rebuild it for another Bitwig version or platform, **fork it**: the licence lets you, and the source, the build script and the tests are all here.

## Licence

MIT: see `LICENSE` in the repository (it also ships in the release ZIP). Not affiliated with Bitwig GmbH.
