package com.colorparade.batchrender;

import bml.actions.ActionProvider;
import bml.actions.Actions;
import bml.actions.Menu;
import bml.notifications.Notifications;
import bml.notifications.Severity;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

/** The mod's actions: shortcuts and Commander entries, in a category of their own. */
public final class BatchRenderActions implements ActionProvider {
    @Override
    public void declare(Actions actions) {
        actions.category("batch_render", "Batch Render");
        actions.action("batch_render_render", "Render Batch")
               .category("batch_render")
               .onRun(c -> RenderQueue.renderAll());
        actions.action("batch_render_remove_selected", "Remove Selected Batch Render Job")
               .category("batch_render")
               .onRun(c -> {
                   Job job = QueueWidget.lastSelected;
                   if (job != null) RenderQueue.remove(job);
               });
        actions.action("batch_render_tick_all", "Tick All Batch Render Jobs")
               .category("batch_render")
               .onRun(c -> RenderQueue.tickAll());
        actions.action("batch_render_show", "Show Batch Render")
               .category("batch_render")
               .onRun(c -> RenderQueue.show());
        actions.action("batch_render_add_current", "Add Selection to Batch Render")
               .category("batch_render")
               .onRun(c -> addCurrent(c.selection(), c.widget(), false));
        actions.action("batch_render_add_current_stems", "Add Selection to Batch Render as Stems via Master")
               .category("batch_render")
               .onRun(c -> addCurrent(c.selection(), c.widget(), true));
        actions.action("batch_render_remove_last_job", "Remove Last Batch Render Job")
               .category("batch_render")
               .onRun(c -> RenderQueue.removeLast());
        actions.action("batch_render_clear", "Clear Batch Render")
               .category("batch_render")
               .onRun(c -> RenderQueue.clear());
        Menu[] selections = {Menu.selection("arranger_clip"), Menu.selection("arranger_clip_time_selection"),
                Menu.selection("arranger_track_time_selection"), Menu.selection("track"), Menu.selection("cue_marker")};
        actions.action("batch_render_add_selection", "Add to Batch Render")
               .category("batch_render")
               .in(selections)
               .menuOnly()
               .onRun(c -> addSelection(c.selection(), false));
        actions.action("batch_render_add_selection_stems", "Add to Batch Render as Stems via Master")
               .category("batch_render")
               .in(selections)
               .menuOnly()
               .onRun(c -> addSelection(c.selection(), true));
        actions.action("batch_render_add_all_sections", "Add All Cue Sections to Batch Render")
               .category("batch_render")
               .in(Menu.selection("cue_marker"))
               .menuOnly()
               .onRun(c -> addAllSections(c.selection(), false));
        actions.action("batch_render_add_all_sections_stems", "Add All Cue Sections to Batch Render as Stems via Master")
               .category("batch_render")
               .in(Menu.selection("cue_marker"))
               .menuOnly()
               .onRun(c -> addAllSections(c.selection(), true));
        actions.action("batch_render_edit_patterns", "Edit File Name Patterns")
               .category("batch_render")
               .onRun(c -> editPatterns());
        actions.action("batch_render_show_wildcards", "Show File Name Wildcards")
               .category("batch_render")
               .onRun(c -> showWildcards());
    }

    /** A right-click on clips or a time selection: each clip, or the time selection, becomes a job. */
    private static void addSelection(Object selection, boolean busFx) {
        String result;
        try {
            result = SelectionAdd.fromMenu(selection, busFx);
        } catch (Throwable t) {
            Config.MOD.log("could not add the selection", t);
            result = "could not add the selection: " + t;
        }
        Notifications.toast("Batch Render: " + (result == null ? "nothing in this selection to add" : result));
    }

    private static void addAllSections(Object selection, boolean busFx) {
        String result;
        try {
            result = SelectionAdd.allSections(selection, busFx);
        } catch (Throwable t) {
            Config.MOD.log("could not add the cue sections", t);
            result = "could not add the cue sections: " + t;
        }
        Notifications.toast("Batch Render: " + result);
    }

    /**
     * A shortcut: adds what's selected in the window (clips, a time selection, cue markers or
     * tracks), as the right-click item does. The window comes from the shortcut, or the panel's.
     */
    private static void addCurrent(Object selection, Object widget, boolean stems) {
        String result;
        try {
            if (selection != null) {
                result = SelectionAdd.fromMenu(selection, stems);
            } else {
                Object window = widget instanceof bitwig.obf.aCZ ? widget : QueueWidget.lastWindow;
                if (window == null && widget instanceof bitwig.obf.dwF w) window = w.jg_();
                result = window == null ? null : SelectionAdd.fromWindow(window, stems);
                if (result == null) result = "select clips, a time selection, cue markers or tracks first";
            }
        } catch (Throwable t) {
            Config.MOD.log("could not add the selection", t);
            result = "could not add the selection: " + t;
        }
        Config.MOD.log("shortcut add: " + result);
        Notifications.toast("Batch Render: " + result);
    }

    /** Opens the patterns file in the system's text editor. */
    static void editPatterns() {
        Path file = Config.patternsFile();
        try {
            if (!Files.exists(file)) {
                Files.createDirectories(file.getParent());
                Files.writeString(file, "# The first line that isn't blank or a # comment is the Custom pattern.\n$project - $track\n");
            }
            String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
            List<String> command = os.contains("mac") ? List.of("open", "-t", file.toString())
                    : os.contains("win") ? List.of("notepad.exe", file.toString())
                    : List.of("xdg-open", file.toString());
            new ProcessBuilder(command).start();
            Notifications.toast("Batch Render: opened " + file.getFileName()
                    + ". Choose \"Custom\" under Settings > Mods > Batch Render > File names");
        } catch (IOException | RuntimeException e) {
            Config.MOD.log("could not open the patterns file", e);
            Notifications.post(Severity.WARNING, "Could not open the patterns file", file.toString());
        }
    }

    private static void showWildcards() {
        StringBuilder b = new StringBuilder();
        for (String[] w : FileNames.WILDCARDS) {
            b.append(w[0]).append("  ").append(w[1]).append('\n');
        }
        b.append("A / makes a folder inside the export folder. Wildcards also work typed into Bitwig's own file name.");
        Notifications.message(Severity.INFORMATION, "File name wildcards", b.toString()).quiet(false).post();
    }
}
