package com.xreatlabs.xdiscordultimate.discord;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The few Discord requests the setup needs before the bot is connected. Not for the server thread.
 */
public final class DiscordRest {

    private static final String API = "https://discord.com/api/v10";

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final String token;

    public DiscordRest(String token) {
        this.token = token;
    }

    /** The bot behind the token. */
    public Bot bot() throws IOException, InterruptedException {
        JsonObject app = get("/applications/@me").getAsJsonObject();
        JsonObject user = get("/users/@me").getAsJsonObject();
        long flags = app.has("flags") && !app.get("flags").isJsonNull() ? app.get("flags").getAsLong() : 0;
        return new Bot(app.get("id").getAsString(), user.get("username").getAsString(), flags);
    }

    /** Servers the bot is in, by ID. */
    public Map<String, String> guilds() throws IOException, InterruptedException {
        Map<String, String> guilds = new LinkedHashMap<>();
        for (JsonElement guild : get("/users/@me/guilds").getAsJsonArray()) {
            guilds.put(guild.getAsJsonObject().get("id").getAsString(), guild.getAsJsonObject().get("name").getAsString());
        }
        return guilds;
    }

    /** Text channels of a server in the order Discord shows them, by ID. */
    public Map<String, String> textChannels(String guildId) throws IOException, InterruptedException {
        return textChannels(get("/guilds/" + guildId + "/channels").getAsJsonArray());
    }

    static Map<String, String> textChannels(JsonArray all) {
        Map<String, Integer> categories = new java.util.HashMap<>();
        List<JsonObject> channels = new ArrayList<>();
        for (JsonElement element : all) {
            JsonObject channel = element.getAsJsonObject();
            int type = channel.get("type").getAsInt();
            if (type == 4) categories.put(channel.get("id").getAsString(), channel.get("position").getAsInt());
            if (type == 0) channels.add(channel);
        }
        channels.sort(java.util.Comparator
            .comparingInt((JsonObject c) -> c.has("parent_id") && !c.get("parent_id").isJsonNull()
                ? categories.getOrDefault(c.get("parent_id").getAsString(), 0) : -1)
            .thenComparingInt(c -> c.get("position").getAsInt()));
        Map<String, String> result = new LinkedHashMap<>();
        for (JsonObject channel : channels) result.put(channel.get("id").getAsString(), channel.get("name").getAsString());
        return result;
    }

    private JsonElement get(String path) throws IOException, InterruptedException {
        // Java would refuse other characters with a message that shows the token
        if (token == null || !token.matches("[\\w.\\-]+")) throw new InvalidTokenException();
        HttpRequest request = HttpRequest.newBuilder(URI.create(API + path))
            .timeout(Duration.ofSeconds(15))
            .header("Authorization", "Bot " + token)
            .header("User-Agent", "DiscordBot (https://github.com/xreatlabs/xdiscordultimate, 1.0)")
            .build();
        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() == 401) throw new InvalidTokenException();
        if (response.statusCode() != 200) {
            throw new IOException("Discord answered with status " + response.statusCode());
        }
        return new JsonParser().parse(response.body());
    }

    public static final class InvalidTokenException extends IOException {
        InvalidTokenException() {
            super("Discord does not accept this bot token");
        }
    }

    public static final class Bot {
        private static final int PRESENCE = 1 << 12;
        private static final int MEMBERS = 1 << 14;
        private static final int MESSAGE_CONTENT = 1 << 18;

        public final String id;
        public final String name;
        private final long flags;

        Bot(String id, String name, long flags) {
            this.id = id;
            this.name = name;
            this.flags = flags;
        }

        /**
         * Whether an intent is turned on in the Developer Portal.
         *
         * @param option key under discord.intents in config.yml
         */
        public boolean allows(String option) {
            int flag = option.equals("presences") ? PRESENCE : option.equals("members") ? MEMBERS : MESSAGE_CONTENT;
            return (flags & flag) != 0 || (flags & ((long) flag << 1)) != 0; // small bots use the second flag
        }

        public String portalUrl() {
            return "https://discord.com/developers/applications/" + id + "/bot";
        }

        /** Invite with the permissions the modules need, and nothing more. */
        public String inviteUrl() {
            return "https://discord.com/oauth2/authorize?client_id=" + id
                + "&scope=bot+applications.commands&permissions=" + PERMISSIONS;
        }

        static final long PERMISSIONS = net.dv8tion.jda.api.Permission.getRaw(
            net.dv8tion.jda.api.Permission.VIEW_CHANNEL,
            net.dv8tion.jda.api.Permission.MESSAGE_SEND,
            net.dv8tion.jda.api.Permission.MESSAGE_EMBED_LINKS,
            net.dv8tion.jda.api.Permission.MESSAGE_ATTACH_FILES,
            net.dv8tion.jda.api.Permission.MESSAGE_HISTORY,
            net.dv8tion.jda.api.Permission.MESSAGE_ADD_REACTION,
            net.dv8tion.jda.api.Permission.MESSAGE_MANAGE,
            net.dv8tion.jda.api.Permission.MANAGE_WEBHOOKS,
            net.dv8tion.jda.api.Permission.MANAGE_CHANNEL,
            net.dv8tion.jda.api.Permission.MANAGE_PERMISSIONS,
            net.dv8tion.jda.api.Permission.MANAGE_ROLES,
            net.dv8tion.jda.api.Permission.NICKNAME_MANAGE,
            net.dv8tion.jda.api.Permission.VOICE_CONNECT,
            net.dv8tion.jda.api.Permission.VOICE_MOVE_OTHERS,
            net.dv8tion.jda.api.Permission.KICK_MEMBERS,
            net.dv8tion.jda.api.Permission.BAN_MEMBERS,
            net.dv8tion.jda.api.Permission.MODERATE_MEMBERS);
    }
}
