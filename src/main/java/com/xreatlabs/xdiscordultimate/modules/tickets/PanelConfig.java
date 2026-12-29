package com.xreatlabs.xdiscordultimate.modules.tickets;

import java.util.ArrayList;
import java.util.List;

/** One ticket panel message. */
class PanelConfig {
    final String id;
    String channelSpec = "";
    String mode = "buttons";
    String title = "";
    String description = "";
    String color = "";
    String image = "";
    String thumbnail = "";
    String footer = "";
    String selectPlaceholder = "";
    final List<String> typeIds = new ArrayList<>();

    PanelConfig(String id) {
        this.id = id;
    }
}
