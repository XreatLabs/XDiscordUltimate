package com.xreatlabs.xdiscordultimate.modules.tickets;

import com.xreatlabs.xdiscordultimate.utils.EmbedTemplate;
import java.util.ArrayList;
import java.util.List;

/** One ticket panel message. */
class PanelConfig {
    final String id;
    String channelSpec = "";
    String mode = "buttons";
    EmbedTemplate embed;
    String selectPlaceholder = "";
    int buttonsPerRow = 5;
    final List<String> typeIds = new ArrayList<>();

    PanelConfig(String id) {
        this.id = id;
    }
}
