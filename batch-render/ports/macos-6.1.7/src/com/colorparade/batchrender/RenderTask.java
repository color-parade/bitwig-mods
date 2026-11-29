package com.colorparade.batchrender;

import bitwig.obf.lKW; // the Export Audio task (one render target per exported track)
import com.bitwig.flt.document.core.master.CmH; // the project document

import java.util.List;

/**
 * One render: Bitwig's own Export Audio task, writing the given tracks to the given files.
 * Formats, dither, real-time, the progress window, cancelling and error messages are Bitwig's.
 */
public final class RenderTask extends lKW {
    /** Told what happens to the render. */
    interface Listener {
        /** The progress window's text, or null for Bitwig's own. */
        String progressText();

        /** The user cancelled in Bitwig's progress window. */
        void cancelled();

        /** The render ended, after Bitwig's own completion. */
        void done(boolean success, String message);
    }

    private final Listener listener;
    private final boolean warnPlugins;
    private boolean completed;

    /**
     * @param warnPlugins show Bitwig's missing-plug-in warning (only before the first render of a run)
     * @param openFolder  open the export folder when done (Bitwig's own option still decides)
     */
    RenderTask(Listener listener, CmH document, List<?> tracks, String[] paths, boolean wave, double from, double to,
               boolean warnPlugins, boolean openFolder) {
        super(document, tracks, paths, wave, from, to);
        this.listener = listener;
        this.warnPlugins = warnPlugins;
        if (!openFolder) {
            ((lKW) this).beI = null; // the folder Bitwig's task opens when it's done
        }
    }

    /** The progress window's text. */
    @Override
    public String beI() {
        String text = null;
        try {
            text = listener.progressText();
        } catch (Throwable ignored) {
            // Bitwig's own text
        }
        return text != null ? text : super.beI();
    }

    /** Bitwig's warning about missing or deactivated plug-ins. */
    @Override
    public boolean wGt() {
        return warnPlugins && super.wGt();
    }

    /** The user cancelled in Bitwig's progress window. */
    @Override
    public void iMb() {
        try {
            listener.cancelled();
        } catch (Throwable t) {
            Config.MOD.log("cancel handling failed", t);
        }
        super.iMb();
    }

    /** The render ended (success or not): Bitwig's completion, then the listener. */
    @Override
    public void beI(boolean success, String message) {
        if (completed) {
            return;
        }
        completed = true;
        try {
            super.beI(success, message);
        } catch (Throwable t) {
            Config.MOD.log("Bitwig's export completion failed", t);
        }
        listener.done(success, message);
    }
}
