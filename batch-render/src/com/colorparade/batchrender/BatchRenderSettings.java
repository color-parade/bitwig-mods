package com.colorparade.batchrender;

import bml.preferences.Page;
import bml.preferences.PreferenceProvider;
import bml.preferences.Preferences;
import bml.preferences.Section;

/** The mod's options in Bitwig's Settings, on the shared Mods page. */
public final class BatchRenderSettings implements PreferenceProvider {
    @Override
    public void declare(Preferences p) {
        Page mods = p.page("mods", "Mods"); // the shared page: same ID and label in every mod
        Section queue = p.section(mods, "batch_render", "Batch Render");
        Section names = p.section(mods, "batch_render_names", "Batch Render: File Names");
        Section norm = p.section(mods, "batch_render_normalize", "Batch Render: Normalize");

        p.checkbox("bus_fx", "Stems include group, return and master effects (each stem soloed through the master)")
         .in(queue).value(Config::busFx, Config::setBusFx);
        p.checkbox("open_folder_once", "Open the export folder only after the last job")
         .in(queue).value(Config::openFolderOnce, Config::setOpenFolderOnce);

        p.dropdown("panel_range", "Range for track jobs (right-click on tracks)", Config.RANGE_LABELS)
         .in(queue).value(Config::panelRange, Config::setPanelRange);
        p.number("tail_bars", "Tail after clips and time selections (bars)", 0, 16)
         .in(queue).value(() -> (double) Config.tailBars(), v -> Config.setTailBars((int) Math.round(v)));
        p.dropdown("panel_folder", "Folder for right-click jobs", Config.FOLDER_LABELS)
         .in(queue).value(Config::panelFolder, Config::setPanelFolder);
        p.dropdown("pattern", "Default name for new jobs", Config.PATTERN_LABELS)
         .in(names).value(Config::patternChoice, Config::setPatternChoice);
        p.choice("existing", "When a new name is taken", Config.EXISTING_LABELS)
         .in(names).value(Config::existingChoice, Config::setExistingChoice);

        p.dropdown("normalize", "Normalize", Config.MODE_LABELS)
         .in(norm).value(Config::modeChoice, Config::setModeChoice);
        p.number("peak_target", "Peak target", -60, 0).decibels()
         .in(norm).value(Config::peakTarget, Config::setPeakTarget);
        p.number("true_peak_target", "True peak target", -60, 0).decibels()
         .in(norm).value(Config::truePeakTarget, Config::setTruePeakTarget);
        p.number("loudness_target", "Loudness target (LUFS)", -60, 0)
         .in(norm).value(Config::loudnessTarget, Config::setLoudnessTarget);
        p.number("rms_target", "RMS target", -60, 0).decibels()
         .in(norm).value(Config::rmsTarget, Config::setRmsTarget);
        p.checkbox("limit_peaks", "Keep true peaks under the ceiling (lowers the gain; no limiter)")
         .in(norm).value(Config::limitPeaks, Config::setLimitPeaks);
        p.number("ceiling", "Ceiling", -30, 0).decibels()
         .in(norm).value(Config::ceiling, Config::setCeiling);
        p.checkbox("only_down", "Only turn files down, never up")
         .in(norm).value(Config::onlyDown, Config::setOnlyDown);
        p.checkbox("together", "Change all files of one export by the same amount (keeps stems balanced)")
         .in(norm).value(Config::together, Config::setTogether);
    }
}
