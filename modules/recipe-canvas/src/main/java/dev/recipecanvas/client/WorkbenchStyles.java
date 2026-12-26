package dev.recipecanvas.client;

import com.lowdragmc.lowdraglib2.gui.ui.style.Stylesheet;

public final class WorkbenchStyles {
    private WorkbenchStyles() {}
    public static final Stylesheet SHEET = Stylesheet.parse("""
        .__editor__ { background: #f5292929; }
        .__editor_main-view__ { background: #292929; }
        .__view-container__ { background: #383838; }
        .__view-container_content__, .__tab-view_tab_content_container__, .__dialog_content-container__,
        .__dialog_button-container__, .__scroller_view_view-container__ { background: #00000000; }
        .__editor_top__, .__tab-view_tab_header_container__ { background: #252525; }
        .__dialog_title-bar__ { background: #424242; }
        text, label, .__button_text__, .__configurator_label__ { text-color: #e4e4e4; text-shadow: false; }
        text-field:host, text-area:host, selector:host {
          background: #272727; text-color: #e4e4e4; text-shadow: false;
        }
        .selected .__button_text__ { text-color: #ffffff; }
        button:disabled:host .__button_text__ { text-color: #666666; }
        tab:host { base-background: sdf(#c8cacc, 0, 1, #202020); }
        tab:selected:host, .__tab_selected__ { background: sdf(#426d32, 0, 1, #202020); base-background: sdf(#426d32, 0, 1, #202020); }
        .__scroller__, .__text-area_content__, .__configurator-group__ { background: #00000000; }
        """);
}
