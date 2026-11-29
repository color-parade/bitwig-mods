package com.colorparade.batchrender;

import bml.panels.PanelProvider;
import bml.panels.Panels;

/** The Render Queue panel: a view with its own button in Bitwig's bottom bar and a Show action. */
public final class QueuePanels implements PanelProvider {
    @Override
    public void declare(Panels panels) {
        panels.view("batch_render", "Batch Render")
              .icon("batch_render_icon")      // the mod's own SVG (mod.json resources)
              .content(QueueWidget::create);  // built for each window and each place
    }
}
