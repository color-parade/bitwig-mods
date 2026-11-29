# Color Parade's Bitwig mods

Mods for [Bitwig Studio](https://www.bitwig.com/), built for the [Patchbay](https://github.com/shaboogen-dev/Patchbay) mod loader (BML). One folder per mod.

| Mod | What it does | Version | Built for |
| --- | --- | --- | --- |
| [Export: Batch Render](batch-render/) | Reaper-style batch rendering: collect clips, time selections, cue sections and tracks as jobs, name the files with wildcards, normalize, and render them all in one go. | 1.0.0 | Bitwig 6.1.7, macOS |

## Installing

1. Install Patchbay and start Bitwig through it once.
2. Download the mod's ZIP from [Releases](../../releases).
3. In Patchbay, choose **Mods > Add Mod...** and pick the ZIP.
4. Start Bitwig through Patchbay.

Each mod's README lists the Patchbay frameworks it needs (they come with Patchbay) and how to use it.

## Bitwig versions

Mods hook into Bitwig's internal code, which changes with every Bitwig release and differs between platforms. Each mod lists the exact Bitwig version and platform it was built and tested on. On any other version it may not load until it's rebuilt.

## Building from source

Each mod folder has `src/`, `mod.json` and `build.json` in the layout of [shaboogen-dev/Mods](https://github.com/shaboogen-dev/Mods), and builds with the Patchbay mod kit as described in [Patchbay's SDK docs](https://github.com/shaboogen-dev/Patchbay/tree/main/docs/sdk). A mod may also have its own build script; its README says.

## Status and forks

These mods are shared as is. I'm not planning to maintain them, take feature requests or port them to new Bitwig versions, so issues and pull requests may go unanswered. If you want to change something, **fork the repository**: the MIT licence lets you, and everything needed to build is here.

## Licence

MIT ([`LICENSE`](LICENSE)). Not affiliated with Bitwig GmbH.
