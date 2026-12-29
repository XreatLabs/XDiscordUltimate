package com.xreatlabs.xdiscordultimate.modules.verification;

import com.xreatlabs.xdiscordultimate.integrations.LuckPermsBridge;
import com.xreatlabs.xdiscordultimate.XDiscordUltimate;
import com.xreatlabs.xdiscordultimate.database.DatabaseManager;
import com.xreatlabs.xdiscordultimate.events.PlayerUnlinkedEvent;
import com.xreatlabs.xdiscordultimate.events.PlayerVerifiedEvent;
import com.xreatlabs.xdiscordultimate.events.XDiscordEventBus;
import com.xreatlabs.xdiscordultimate.modules.Module;
import com.xreatlabs.xdiscordultimate.utils.EmbedUtils;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.Role;
import net.dv8tion.jda.api.entities.User;
import net.dv8tion.jda.api.events.guild.member.update.GuildMemberUpdateNicknameEvent;
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent;
import net.dv8tion.jda.api.events.message.MessageReceivedEvent;
import net.dv8tion.jda.api.hooks.ListenerAdapter;
import net.dv8tion.jda.api.interactions.commands.build.Commands;
import net.dv8tion.jda.api.interactions.commands.build.SlashCommandData;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitRunnable;

import java.sql.Timestamp;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import com.xreatlabs.xdiscordultimate.utils.SchedulerCompat;

public class VerificationModule extends Module {
    
    /** Button in the welcome message for new Discord members */
    public static final String VERIFY_BUTTON_ID = "verify_button";

    private final Map<String, PendingVerification> pendingVerifications;
    private final Map<UUID, Long> verificationCooldowns;
    private final Map<UUID, Integer> failedAttempts;
    private VerificationListener verificationListener;
    private final LoginGate.LoginCodes loginCodes = new LoginGate.LoginCodes(this::randomCode, System::currentTimeMillis);
    private final LoginGate loginGate;
    private final Map<String, long[]> linkFailures = new ConcurrentHashMap<>(); // Discord ID -> count, locked until
    private org.bukkit.scheduler.BukkitTask checkTask;
    private org.bukkit.scheduler.BukkitTask cleanupTask;
    
    // Verification settings
    private int kickAfterMinutes;
    private boolean whitelistMode;
    private String verifiedRole;
    private String verifiedGroup;
    private int codeLength;
    private int codeExpiryMinutes;
    private boolean syncNickname;
    private boolean oneTimeOnly;
    private int verifyCooldownSeconds;
    private int failedAttemptCooldownSeconds;
    private int maxVerifyAttempts;
    private int verifyLockoutSeconds;

    private static final java.security.SecureRandom SECURE_RANDOM = new java.security.SecureRandom();
    
    public VerificationModule(XDiscordUltimate plugin) {
        super(plugin);
        this.pendingVerifications = new ConcurrentHashMap<>();
        this.verificationCooldowns = new ConcurrentHashMap<>();
        this.failedAttempts = new ConcurrentHashMap<>();
        this.loginGate = new LoginGate(plugin, loginCodes);
    }
    
    @Override
    public String getName() {
        return "Verification";
    }
    
    @Override
    public String getDescription() {
        return "Simple code-based Discord account verification system";
    }
    
    @Override
    protected void onEnable() {
        loadConfiguration();
        
        // Start verification check task
        if (kickAfterMinutes > 0) {
            startVerificationCheckTask();
        }
        
        // Start code cleanup task
        startCodeCleanupTask();
        Bukkit.getPluginManager().registerEvents(loginGate, plugin);
        
        info("Verification module enabled - waiting for Discord...");
    }
    
    /**
     * Keeps pending codes and lockouts, which a restart would clear.
     */
    @Override
    public void reloadConfig() {
        loadConfiguration();
        stopCheckTask();
        if (kickAfterMinutes > 0) {
            startVerificationCheckTask();
        }
    }

    private void stopCheckTask() {
        if (checkTask != null) {
            checkTask.cancel();
            checkTask = null;
        }
    }

    @Override
    public void onDiscordReady() {
        if (plugin.getDiscordManager() != null && plugin.getDiscordManager().isReady()) {
            verificationListener = new VerificationListener();
            plugin.getDiscordManager().getJDA().addEventListener(verificationListener);
            info("Verification connected to Discord");
        }
    }

    @Override
    public List<SlashCommandData> getSlashCommands() {
        return java.util.Arrays.asList(
            Commands.slash("verify", "Link your Discord account to Minecraft"),
            Commands.slash("link", "Link with the code from the Minecraft disconnect screen")
                .addOption(net.dv8tion.jda.api.interactions.commands.OptionType.STRING, "code", "The code Minecraft shows you", true));
    }

    @Override
    public boolean handleSlashCommand(SlashCommandInteractionEvent event) {
        if ("link".equals(event.getName())) {
            event.deferReply(true).queue();
            linkWithCode(event.getUser(), event.getOption("code").getAsString(),
                reply -> event.getHook().editOriginalEmbeds(reply.build()).queue());
            return true;
        }
        if (!"verify".equals(event.getName())) {
            return false;
        }

        sendVerificationCode(event);
        return true;
    }

    /**
     * Reply privately with a new verification code.
     */
    private void sendVerificationCode(net.dv8tion.jda.api.interactions.callbacks.IReplyCallback event) {
        event.deferReply(true).queue();
        String discordId = event.getUser().getId();

        plugin.getDatabaseManager().isDiscordLinked(discordId).thenAccept(isLinked -> {
            if (isLinked && oneTimeOnly) {
                DatabaseManager.LinkedAccountInfo info = getLinkedAccountInfo(discordId);
                EmbedBuilder embed = info != null
                    ? buildAlreadyLinkedEmbed(info, event.getUser())
                    : EmbedUtils.successEmbed("Account Already Linked",
                        "Your Discord account is already linked to a Minecraft account.");
                event.getHook().editOriginalEmbeds(embed.build()).queue();
                return;
            }

            String code = generateVerificationCode(discordId, event.getUser().getName());
            event.getHook().editOriginalEmbeds(EmbedUtils.verificationEmbed(code, codeExpiryMinutes).build()).queue();
        }).exceptionally(throwable -> {
            error("Failed to create a verification code", throwable);
            event.getHook().editOriginal("Could not create a verification code. Please try again later.").queue();
            return null;
        });
    }

    @Override
    public boolean handleTextCommand(MessageReceivedEvent event, String command, String args) {
        if ("link".equals(command)) {
            linkWithCode(event.getAuthor(), args, reply -> event.getMessage().replyEmbeds(reply.build()).queue());
            return true;
        }
        if (!"verify".equals(command)) {
            return false;
        }

        String discordId = event.getAuthor().getId();
        plugin.getDatabaseManager().isDiscordLinked(discordId).thenAccept(isLinked -> {
            if (isLinked && oneTimeOnly) {
                DatabaseManager.LinkedAccountInfo info = getLinkedAccountInfo(discordId);
                EmbedBuilder embed = info != null
                    ? buildAlreadyLinkedEmbed(info, event.getAuthor())
                    : EmbedUtils.successEmbed("Account Already Linked",
                        "Your Discord account is already linked to a Minecraft account.");
                event.getMessage().replyEmbeds(embed.build()).queue();
                return;
            }

            String code = generateVerificationCode(discordId, event.getAuthor().getName());
            event.getMessage().replyEmbeds(EmbedUtils.verificationEmbed(code, codeExpiryMinutes).build()).queue();
        });
        return true;
    }
    
    @Override
    protected void onDisable() {
        if (verificationListener != null && plugin.getDiscordManager() != null && plugin.getDiscordManager().getJDA() != null) {
            plugin.getDiscordManager().getJDA().removeEventListener(verificationListener);
        }

        org.bukkit.event.HandlerList.unregisterAll(loginGate);
        stopCheckTask();
        if (cleanupTask != null) {
            cleanupTask.cancel();
            cleanupTask = null;
        }

        pendingVerifications.clear();
        verificationCooldowns.clear();
        failedAttempts.clear();

        // Clean up orphaned pending verification codes from database
        plugin.getDatabaseManager().cleanExpiredVerificationCodes();
        info("Cleaned up orphaned verification codes on disable");
    }
    
    private void loadConfiguration() {
        // Defaults aligned with the values shipped in config.yml (features.verification)
        kickAfterMinutes = getConfig().getInt("kick-after-minutes", 0);
        whitelistMode = getConfig().getBoolean("whitelist-mode", false);
        verifiedRole = getConfig().getString("verified-role", "Verified");
        verifiedGroup = getConfig().getString("verified-group", "verified");
        codeLength = getConfig().getInt("code-length", 6);
        codeExpiryMinutes = getConfig().getInt("code-expiry-minutes", 5);
        syncNickname = getConfig().getBoolean("sync-nickname", true);
        oneTimeOnly = getConfig().getBoolean("one-time-only", false);

        verifyCooldownSeconds = getConfig().getInt("verify-cooldown-seconds", 30);
        failedAttemptCooldownSeconds = getConfig().getInt("failed-attempt-cooldown-seconds", 5);
        maxVerifyAttempts = getConfig().getInt("max-verify-attempts", 5);
        verifyLockoutSeconds = getConfig().getInt("verify-lockout-seconds", 300);
        loginCodes.setMinutes(codeExpiryMinutes);
        loginGate.configure(getConfig());
    }

    /**
     * Fetch the linked account info (MC name, Discord name, link timestamp) for a Discord user.
     * Returns null when the Discord user is not linked.
     */
    public DatabaseManager.LinkedAccountInfo getLinkedAccountInfo(String discordId) {
        return plugin.getDatabaseManager().getLinkedAccountInfoSync(discordId);
    }

    /**
     * Build the "Account Already Linked" success embed shown when a verified user re-runs /verify.
     */
    private EmbedBuilder buildAlreadyLinkedEmbed(DatabaseManager.LinkedAccountInfo info, User user) {
        String minecraftName = info.getMinecraftName() != null ? info.getMinecraftName() : "Unknown";
        String discordDisplay = info.getDiscordName() != null ? info.getDiscordName()
            : (user != null ? user.getName() : "Unknown");

        String avatarUrl = info.getMinecraftUuid() != null
            ? EmbedUtils.getPlayerAvatarUrl(info.getMinecraftUuid())
            : EmbedUtils.getPlayerAvatarUrlByUsername(minecraftName);

        String linkedSince = formatLinkedDate(info.getLinkedAt());

        EmbedBuilder embed = EmbedUtils.successEmbed("Account Already Linked",
                "Your Discord account is already linked to a Minecraft account.");
        embed.setThumbnail(avatarUrl);
        embed.addField("Minecraft Account", minecraftName, true);
        embed.addField("Discord", discordDisplay, true);
        embed.addField("Linked Since", linkedSince, false);
        embed.setFooter("XDiscordUltimate", null);
        return embed;
    }

    private String formatLinkedDate(Timestamp timestamp) {
        if (timestamp == null) return "Unknown";
        try {
            long epochSeconds = timestamp.getTime() / 1000L;
            return "<t:" + epochSeconds + ":F>";
        } catch (Exception ignored) {
            return timestamp.toLocalDateTime().atZone(ZoneId.systemDefault())
                .format(DateTimeFormatter.ISO_LOCAL_DATE);
        }
    }
    
    // Note: /verify slash command is registered in DiscordListener.java to avoid duplication
    
    /**
     * Generate a verification code for Discord user
     */
    public String generateVerificationCode(String discordId, String discordName) {
        // Generate random code
        String code = generateRandomCode();
        
        // Check if user already has a pending verification
        pendingVerifications.values().removeIf(pv -> pv.discordId.equals(discordId));
        
        // Create new pending verification
        PendingVerification pending = new PendingVerification(discordId, discordName, code,
            System.currentTimeMillis() + codeExpiryMinutes * 60_000L);
        pendingVerifications.put(code, pending);
        
        // Store in database
        plugin.getDatabaseManager().storeVerificationCode(discordId, code, discordName, codeExpiryMinutes);
        
        return code;
    }
    
    /**
     * Process verification from Minecraft
     */
    public void processMinecraftVerification(Player player, String code) {
        UUID uuid = player.getUniqueId();
        
        // Check cooldown
        if (verificationCooldowns.containsKey(uuid)) {
            long cooldownEnd = verificationCooldowns.get(uuid);
            if (System.currentTimeMillis() < cooldownEnd) {
                long remainingSeconds = (cooldownEnd - System.currentTimeMillis()) / 1000;
                Map<String, String> placeholders = new HashMap<>();
                placeholders.put("%seconds%", String.valueOf(remainingSeconds));
                plugin.getMessageManager().sendError(player, "errors.cooldown", placeholders);
                return;
            }
        }

        // Check if player is already verified (only when one-time-only mode is on)
        if (oneTimeOnly && plugin.getAdminUtils().isVerified(player)) {
            plugin.getMessageManager().sendMessage(player, "verification.already-verified");
            return;
        }

        // First check in-memory pending verifications
        PendingVerification pending = pendingVerifications.get(code.toUpperCase());

        // If not found in memory, check database
        if (pending == null) {
            DatabaseManager.VerificationCode dbCode = plugin.getDatabaseManager().getVerificationCode(code.toUpperCase());
            if (dbCode != null && !dbCode.isExpired()) {
                // Create pending verification from database data, keeping the original end time
                pending = new PendingVerification(dbCode.getDiscordId(), dbCode.getUsername(), dbCode.getCode(), dbCode.getExpiresAt());
                pendingVerifications.put(code.toUpperCase(), pending);
            }
        }

        if (pending == null) {
            registerFailedAttempt(player);
            plugin.getMessageManager().sendError(player, "verification.code-invalid");
            return;
        }
        
        // Check if code is expired (a reload does not change codes that were already sent)
        if (System.currentTimeMillis() > pending.expiresAt) {
            pendingVerifications.remove(code.toUpperCase());
            plugin.getDatabaseManager().removeVerificationCode(code.toUpperCase());
            registerFailedAttempt(player);
            plugin.getMessageManager().sendError(player, "verification.code-expired");
            return;
        }
        
        // Success: clear failed attempts and apply the normal cooldown
        failedAttempts.remove(uuid);
        verificationCooldowns.put(uuid, System.currentTimeMillis() + verifyCooldownSeconds * 1000L);

        // Complete verification
        completeVerification(player, pending);
    }

    /**
     * Track a failed verification attempt. Applies a short cooldown per failed
     * attempt and a longer lockout once the configured max is reached.
     */
    private void registerFailedAttempt(Player player) {
        UUID uuid = player.getUniqueId();
        int attempts = failedAttempts.merge(uuid, 1, Integer::sum);
        if (attempts >= maxVerifyAttempts) {
            failedAttempts.remove(uuid);
            verificationCooldowns.put(uuid, System.currentTimeMillis() + verifyLockoutSeconds * 1000L);
            Map<String, String> lockoutPlaceholders = new HashMap<>();
            lockoutPlaceholders.put("%seconds%", String.valueOf(verifyLockoutSeconds));
            plugin.getMessageManager().sendError(player, "verification.locked-out", lockoutPlaceholders);
        } else {
            verificationCooldowns.put(uuid, System.currentTimeMillis() + failedAttemptCooldownSeconds * 1000L);
        }
    }
    
    /**
     * Complete the verification process
     */
    private void completeVerification(Player player, PendingVerification pending) {
        pendingVerifications.remove(pending.code);
        
        plugin.getDatabaseManager().removeVerificationCode(pending.code);
        link(player.getUniqueId(), player.getName(), pending.discordId, pending.discordName).whenComplete((linked, failure) ->
            SchedulerCompat.runTask(plugin, () -> {
                if (failure != null || !linked) {
                    plugin.getMessageManager().sendError(player, "verification.verification-failed");
                    return;
                }
                plugin.getMessageManager().sendMessage(player, "verification.success");
                player.sendMessage(plugin.getMessageManager().colorize("<gradient:#55FF55:#00AA00>Your account has been linked to Discord user</gradient> &e" + pending.discordName + "&a!"));
            }));
    }

    /**
     * Link with a code from the disconnect screen, for players who cannot join yet.
     */
    private void linkWithCode(User user, String code, java.util.function.Consumer<EmbedBuilder> reply) {
        String discordId = user.getId();
        long now = System.currentTimeMillis();
        long[] failures = linkFailures.computeIfAbsent(discordId, id -> new long[2]);
        if (failures[1] > now) {
            reply.accept(EmbedUtils.errorEmbed("Too Many Attempts",
                "Try again in " + Math.max(1, (failures[1] - now) / 1000) + " seconds."));
            return;
        }
        if (oneTimeOnly && plugin.getDatabaseManager().links().player(discordId) != null) {
            DatabaseManager.LinkedAccountInfo info = getLinkedAccountInfo(discordId);
            reply.accept(info != null ? buildAlreadyLinkedEmbed(info, user)
                : EmbedUtils.errorEmbed("Account Already Linked", "Your Discord account is already linked."));
            return;
        }

        LoginGate.LoginCodes.Entry entry = loginCodes.take(code);
        if (entry == null) {
            synchronized (failures) {
                if (++failures[0] >= maxVerifyAttempts) {
                    failures[0] = 0;
                    failures[1] = now + verifyLockoutSeconds * 1000L;
                }
            }
            reply.accept(EmbedUtils.errorEmbed("Unknown Code",
                "This code is wrong or has expired. Join the Minecraft server again to get a new one."));
            return;
        }
        linkFailures.remove(discordId);
        link(entry.player, entry.name, discordId, user.getName()).whenComplete((linked, failure) -> {
            if (failure != null || !linked) {
                reply.accept(EmbedUtils.errorEmbed("Linking Failed", "Something went wrong. Please try again later."));
            } else {
                reply.accept(EmbedUtils.successEmbed("Account Linked",
                    "You are linked to **" + entry.name + "**. You can join the Minecraft server now."));
            }
        });
    }

    /**
     * Save a link and give everything that comes with it. The player does not have to be online.
     */
    private java.util.concurrent.CompletableFuture<Boolean> link(UUID uuid, String minecraftName, String discordId, String discordName) {
        return plugin.getDatabaseManager().linkAccount(uuid, discordId, minecraftName, discordName, (oldPlayer, oldDiscordId) ->
            SchedulerCompat.runTask(plugin, () -> {
                info("The link between " + oldPlayer + " and Discord user " + oldDiscordId + " was replaced");
                linkEnded(oldPlayer, oldDiscordId);
            })).thenApply(success -> {
            if (success) {
                // Run on main thread
                SchedulerCompat.runTask(plugin, () -> {
                    Player player = Bukkit.getPlayer(uuid);

                    // Add to verified group if LuckPerms is available
                    if (plugin.getLuckPerms() != null && !verifiedGroup.isEmpty()) {
                        addToLuckPermsGroup(uuid, minecraftName, verifiedGroup);
                    }
                    
                    // Add Discord role
                    addDiscordRole(discordId);

                    // Vault reward
                    if (plugin.getConfig().getBoolean("integrations.vault-reward.enabled", false)) {
                        double amount = plugin.getConfig().getDouble("integrations.vault-reward.amount", 100.0);
                        // Unlinking and linking again must not pay twice
                        if (com.xreatlabs.xdiscordultimate.integrations.VaultRewards.isAvailable()
                            && rewardOnce(uuid, discordId)
                            && com.xreatlabs.xdiscordultimate.integrations.VaultRewards.deposit(Bukkit.getOfflinePlayer(uuid), amount)
                            && player != null) {
                            player.sendMessage(plugin.getMessageManager().colorize(
                                "&7Verification reward: &a+" + amount + " &7(" 
                                    + com.xreatlabs.xdiscordultimate.integrations.VaultRewards.providerName() + ")"));
                        }
                    }

                    // Sync Discord nickname to Minecraft name (also updates DB)
                    syncDiscordNickname(discordId, minecraftName, uuid);

                    // Notify in Discord
                    notifyDiscordVerification(discordId, minecraftName);

                    // Emit PlayerVerifiedEvent for other modules to listen to
                    XDiscordEventBus.publish(new PlayerVerifiedEvent(
                        uuid, minecraftName, discordId, discordName));
                });

                info("Player " + minecraftName + " verified with Discord user " + discordName);
            } else {
                error("Failed to save verification to database");
            }
            return success;
        });
    }

    /** True the first time a player and a Discord account ask for the reward. */
    private synchronized boolean rewardOnce(UUID uuid, String discordId) {
        java.io.File file = new java.io.File(plugin.getDataFolder(), "vault-rewards.yml");
        org.bukkit.configuration.file.YamlConfiguration data =
            org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(file);
        List<String> rewarded = data.getStringList("rewarded");
        if (rewarded.contains(uuid.toString()) || rewarded.contains(discordId)) return false;
        rewarded.add(uuid.toString());
        rewarded.add(discordId);
        data.set("rewarded", rewarded);
        try {
            data.save(file);
            return true;
        } catch (java.io.IOException e) {
            error("Could not save vault-rewards.yml, so no reward was paid", e);
            return false;
        }
    }
    
    /**
     * Handle player join event
     */
    public void handlePlayerJoin(Player player) {
        if (whitelistMode && !plugin.getAdminUtils().isVerified(player) && 
            !plugin.getAdminUtils().canBypassVerification(player)) {
            
            // Schedule kick if not verified
            if (kickAfterMinutes > 0) {
                new BukkitRunnable() {
                    @Override
                    public void run() {
                        if (player.isOnline() && !plugin.getAdminUtils().isVerified(player)) {
                            player.kickPlayer(plugin.getMessageManager().getMessage(
                                "verification.kick-message", "%minutes%", String.valueOf(kickAfterMinutes)));
                        }
                    }
                }.runTaskLater(plugin, 20L * 60 * kickAfterMinutes);
            }
            
            // Send verification reminder
            new BukkitRunnable() {
                @Override
                public void run() {
                    if (player.isOnline() && !plugin.getAdminUtils().isVerified(player)) {
                        plugin.getMessageManager().sendMessage(player, "verification.required");
                        player.sendMessage(plugin.getMessageManager().colorize("&e1. &7Use &b/verify &7in Discord to get a verification code"));
                        player.sendMessage(plugin.getMessageManager().colorize("&e2. &7Use &b/verify <code> &7in Minecraft to complete verification"));
                    }
                }
            }.runTaskLater(plugin, 60L); // 3 second delay
        }
    }
    
    /**
     * Check if a player is verified
     */
    public boolean isPlayerVerified(Player player) {
        return plugin.getAdminUtils().isVerified(player);
    }
    
    /**
     * Check if a Discord user is verified
     */
    public boolean isDiscordUserVerified(String discordId) {
        // This is called from JDA callbacks (already async), so a sync DB lookup is safe.
        return plugin.getDatabaseManager().isDiscordLinkedSync(discordId);
    }
    
    /**
     * Generate a verification code that is not in use
     */
    private String generateRandomCode() {
        String code;
        do {
            code = randomCode();
        } while (pendingVerifications.containsKey(code));
        return code;
    }

    private String randomCode() {
        String chars = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789";
        StringBuilder code = new StringBuilder();
        
        for (int i = 0; i < codeLength; i++) {
            code.append(chars.charAt(SECURE_RANDOM.nextInt(chars.length())));
        }
        
        return code.toString();
    }
    
    /**
     * Add player to LuckPerms group using the API directly
     */
    private void addToLuckPermsGroup(UUID uuid, String name, String group) {
        if (!plugin.isLuckPermsEnabled() || plugin.getLuckPerms() == null) {
            debug("LuckPerms not available, skipping group change");
            return;
        }
        LuckPermsBridge.addToGroup(plugin.getLuckPerms(), uuid, group).whenComplete((done, failure) -> {
            if (failure != null) {
                error("Failed to add player to LuckPerms group: " + failure.getMessage(), failure);
            } else {
                debug("Added player " + name + " to LuckPerms group: " + group);
            }
        });
    }
    
    /**
     * Sync Discord nickname to Minecraft name
     */
    private void syncDiscordNickname(String discordId, String minecraftName, UUID uuid) {
        if (!syncNickname) {
            debug("Nickname sync disabled in config");
            return;
        }
        if (plugin.getDiscordManager() == null || !plugin.getDiscordManager().isReady()) {
            info("Skipping nickname sync - Discord bot not ready");
            return;
        }

        try {
            Guild guild = plugin.getDiscordManager().getMainGuild();
            if (guild == null) {
                warning("Cannot sync nickname - main guild not found");
                return;
            }

            Member member = guild.getMemberById(discordId);
            if (member == null) {
                info("Cannot sync nickname - member not in guild: " + discordId);
                return;
            }

            if (member.isOwner()) {
                info("Skipping nickname sync for server owner (cannot change owner nickname)");
                return;
            }

            // Check bot permission before attempting
            if (!guild.getSelfMember().hasPermission(net.dv8tion.jda.api.Permission.NICKNAME_MANAGE)) {
                warning("Cannot sync nickname for " + minecraftName
                    + " - bot lacks Manage Nicknames permission");
                return;
            }

            // Skip if nickname is already correct
            if (minecraftName.equals(member.getNickname())) {
                debug("Nickname already matches for " + minecraftName);
                return;
            }

            guild.modifyNickname(member, minecraftName).queue(
                success -> {
                    info("Updated Discord nickname for " + discordId + " to '" + minecraftName + "'");
                    SchedulerCompat.runTask(plugin, () -> {
                        Player player = Bukkit.getPlayer(uuid);
                        if (player != null) player.sendMessage(plugin.getMessageManager().colorize(
                            "<gradient:#55FF55:#00AA00>✓</gradient> &7Your Discord nickname has been updated to match your Minecraft name"));
                    });
                    plugin.getDatabaseManager().updateDiscordName(discordId, minecraftName)
                        .thenAccept(updated -> {
                            if (updated) {
                                debug("Persisted updated Discord name to database for " + discordId);
                            } else {
                                warning("Database row not found when updating Discord name for " + discordId);
                            }
                        });
                },
                error -> {
                    String msg = error.getMessage();
                    warning("Failed to sync Discord nickname for " + minecraftName
                        + " (" + discordId + "): " + msg);
                    if (msg != null && msg.toLowerCase().contains("permission")) {
                        warning("Bot does not have permission to manage this member's nickname"
                            + " (member may outrank the bot)");
                    }
                }
            );
        } catch (Exception e) {
            warning("Failed to sync Discord nickname for " + minecraftName + ": " + e.getMessage());
        }
    }
    
    /**
     * Add Discord verified role
     */
    private void addDiscordRole(String discordId) {
        if (plugin.getDiscordManager() == null || !plugin.getDiscordManager().isReady()) {
            return;
        }
        
        try {
            Guild guild = plugin.getDiscordManager().getMainGuild();
            if (guild == null) {
                error("Main guild not found");
                return;
            }
            
            Member member = guild.getMemberById(discordId);
            
            if (member != null) {
                // First try to get role by ID if it looks like an ID
                Role role = null;
                if (verifiedRole.matches("\\d+")) {
                    role = guild.getRoleById(verifiedRole);
                }
                
                // Fall back to name lookup
                if (role == null) {
                    role = guild.getRolesByName(verifiedRole, true).stream().findFirst().orElse(null);
                }
                
                if (role != null) {
                    guild.addRoleToMember(member, role).queue(
                        success -> debug("Added verified role to Discord user " + discordId),
                        error -> error("Failed to add verified role: " + error.getMessage())
                    );
                } else {
                    error("Verified role not found: " + verifiedRole);
                }
            }
        } catch (Exception e) {
            error("Failed to add Discord role", e);
        }
    }
    
    /**
     * Notify Discord user of successful verification
     */
    private void notifyDiscordVerification(String discordId, String minecraftName) {
        if (plugin.getDiscordManager() == null || !plugin.getDiscordManager().isReady()) {
            return;
        }

        try {
            User user = plugin.getDiscordManager().getJDA().getUserById(discordId);
            if (user != null) {
                EmbedBuilder embed = EmbedUtils.successEmbed("Verification Successful",
                    "Your Discord account has been linked to Minecraft account **" + minecraftName + "**");

                user.openPrivateChannel().queue(channel ->
                    channel.sendMessageEmbeds(embed.build()).queue(
                        success -> debug("Sent verification success DM to " + user.getName()),
                        error -> debug("Failed to send DM: " + error.getMessage())
                    )
                );
            } else {
                warning("Could not find user with ID " + discordId + " to send verification DM.");
            }
        } catch (Exception e) {
            debug("Failed to notify Discord user: " + e.getMessage());
        }
    }
    
    /**
     * Unlink a Minecraft account from Discord: removes the LuckPerms group,
     * the Discord verified role, the database row, and notifies the Discord user.
     * Works for both online players and offline (admin) unlinks.
     * Returns true if a link existed and was removed. Waits for the database, so do not call it on the main thread.
     */
    public boolean unlink(UUID minecraftUuid) {
        if (minecraftUuid == null) return false;

        // Look up the linked Discord id (best-effort)
        String discordId = null;
        try {
            discordId = plugin.getDatabaseManager().getDiscordId(minecraftUuid).get();
        } catch (Exception e) {
            error("Failed to look up Discord id for unlink: " + e.getMessage());
        }

        // Clear any in-memory state for this account
        final String finalDiscordId = discordId;
        if (finalDiscordId != null) {
            pendingVerifications.entrySet().removeIf(e -> e.getValue().discordId.equals(finalDiscordId));
        }
        failedAttempts.remove(minecraftUuid);
        verificationCooldowns.remove(minecraftUuid);

        // Delete the link from the database
        boolean removed = false;
        try {
            removed = plugin.getDatabaseManager().unlinkAccount(minecraftUuid).get();
        } catch (Exception e) {
            error("Failed to unlink account from database: " + e.getMessage());
        }

        if (discordId != null) {
            notifyDiscordUnlink(discordId);
            if (removed) linkEnded(minecraftUuid, discordId);
        }

        info("Unlinked Minecraft UUID " + minecraftUuid + " (discordId=" + discordId + ", removed=" + removed + ")");
        return removed;
    }

    /**
     * Take back what came with a link. Call it after the link is gone from the database: an account
     * that is already linked to another one keeps its group or role.
     */
    private void linkEnded(UUID minecraftUuid, String discordId) {
        boolean playerIsLinked = plugin.getAdminUtils().getDiscordId(minecraftUuid) != null;
        if (!playerIsLinked && plugin.getLuckPerms() != null && !verifiedGroup.isEmpty()) {
            removeFromLuckPermsGroup(minecraftUuid, verifiedGroup);
        }
        if (plugin.getAdminUtils().getMinecraftUUID(discordId) == null) removeDiscordRole(discordId);

        // Let other modules react
        XDiscordEventBus.publish(new PlayerUnlinkedEvent(minecraftUuid, discordId));

        // They could not join again without a link either
        if (!playerIsLinked && loginGate.isActive()) {
            SchedulerCompat.runTask(plugin, () -> {
                Player online = Bukkit.getPlayer(minecraftUuid);
                if (online != null && !online.isOp() && !plugin.getAdminUtils().canBypassVerification(online)) {
                    online.kickPlayer(plugin.getMessageManager().getMessage("verification.login-unlinked"));
                }
            });
        }
    }

    /**
     * Remove a player from a LuckPerms group (offline-safe via UUID).
     */
    private void removeFromLuckPermsGroup(UUID playerUuid, String group) {
        if (!plugin.isLuckPermsEnabled() || plugin.getLuckPerms() == null) {
            debug("LuckPerms not available, skipping group change");
            return;
        }
        LuckPermsBridge.removeFromGroup(plugin.getLuckPerms(), playerUuid, group).whenComplete((done, failure) -> {
            if (failure != null) {
                error("Failed to remove player from LuckPerms group: " + failure.getMessage(), failure);
            } else {
                debug("Removed player " + playerUuid + " from LuckPerms group: " + group);
            }
        });
    }

    /**
     * Remove the Discord verified role from a user.
     */
    private void removeDiscordRole(String discordId) {
        if (plugin.getDiscordManager() == null || !plugin.getDiscordManager().isReady()) {
            return;
        }
        try {
            Guild guild = plugin.getDiscordManager().getMainGuild();
            if (guild == null) {
                error("Main guild not found");
                return;
            }

            Member member = guild.getMemberById(discordId);
            if (member == null) {
                return;
            }

            Role role = null;
            if (verifiedRole.matches("\\d+")) {
                role = guild.getRoleById(verifiedRole);
            }
            if (role == null) {
                role = guild.getRolesByName(verifiedRole, true).stream().findFirst().orElse(null);
            }

            if (role != null) {
                guild.removeRoleFromMember(member, role).queue(
                    success -> debug("Removed verified role from Discord user " + discordId),
                    error -> error("Failed to remove verified role: " + error.getMessage())
                );
            }
        } catch (Exception e) {
            error("Failed to remove Discord role", e);
        }
    }

    /**
     * Notify a Discord user that their account was unlinked.
     */
    private void notifyDiscordUnlink(String discordId) {
        if (plugin.getDiscordManager() == null || !plugin.getDiscordManager().isReady()) {
            return;
        }
        try {
            User user = plugin.getDiscordManager().getJDA().getUserById(discordId);
            if (user != null) {
                EmbedBuilder embed = EmbedUtils.errorEmbed("Account Unlinked",
                    "Your Discord account has been unlinked from your Minecraft account. " +
                    "Run `/verify` again to link a new account.");
                user.openPrivateChannel().queue(channel ->
                    channel.sendMessageEmbeds(embed.build()).queue(
                        success -> debug("Sent unlink DM to " + user.getName()),
                        error -> debug("Failed to send unlink DM: " + error.getMessage())
                    )
                );
            }
        } catch (Exception e) {
            debug("Failed to notify Discord user of unlink: " + e.getMessage());
        }
    }

    /**
     * Start task to check for unverified players
     */
    private void startVerificationCheckTask() {
        checkTask = new BukkitRunnable() {
            @Override
            public void run() {
                if (!whitelistMode) return;
                
                for (Player player : Bukkit.getOnlinePlayers()) {
                    if (!plugin.getAdminUtils().isVerified(player) && 
                        !plugin.getAdminUtils().canBypassVerification(player)) {
                        
                        plugin.getMessageManager().sendRawMessage(player,
                            "&eYou must verify your Discord account to continue playing!");
                        player.sendMessage(plugin.getMessageManager().colorize("&e1. &7Use &b/verify &7in Discord to get a code"));
                        player.sendMessage(plugin.getMessageManager().colorize("&e2. &7Use &b/verify <code> &7in Minecraft to complete"));
                    }
                }
            }
        }.runTaskTimer(plugin, 20L * 60 * 5, 20L * 60 * 5); // Every 5 minutes
    }
    
    /**
     * Start task to clean up expired codes
     */
    private void startCodeCleanupTask() {
        cleanupTask = new BukkitRunnable() {
            @Override
            public void run() {
                long now = System.currentTimeMillis();
                
                pendingVerifications.entrySet().removeIf(entry ->
                    now > entry.getValue().expiresAt
                );
                
                verificationCooldowns.entrySet().removeIf(entry ->
                    now > entry.getValue()
                );
                
                // Also clean database
                plugin.getDatabaseManager().cleanExpiredVerificationCodes();
            }
        }.runTaskTimerAsynchronously(plugin, 20L * 60, 20L * 60); // Every minute
    }
    
    /**
     * Discord listener for verification commands (message-based only)
     * Note: Slash command /verify is handled centrally by DiscordListener
     */
    private class VerificationListener extends ListenerAdapter {
        // Slash command handling removed - DiscordListener handles /verify centrally
        // This prevents duplicate responses to the same slash command
        
        @Override
        public void onMessageReceived(MessageReceivedEvent event) {
            if (event.getAuthor().isBot()) return;

            String message = event.getMessage().getContentRaw();
            // In a server, prefixed commands go through handleTextCommand. Answering here as well
            // would create a second code and make the first one invalid.
            if (event.isFromGuild()
                && message.startsWith(plugin.getConfig().getString("discord.text-command-prefix", "!"))) {
                return;
            }
            if (message.equalsIgnoreCase("!verify") || message.equalsIgnoreCase("/verify")) {
                String userId = event.getAuthor().getId();
                String userName = event.getAuthor().getName();

                // Check if already verified
                if (isDiscordUserVerified(userId)) {
                    if (oneTimeOnly) {
                        DatabaseManager.LinkedAccountInfo info = getLinkedAccountInfo(userId);
                        EmbedBuilder embed = info != null
                            ? buildAlreadyLinkedEmbed(info, event.getAuthor())
                            : EmbedUtils.successEmbed("Account Already Linked",
                                "Your Discord account is already linked to a Minecraft account.");
                        event.getMessage().replyEmbeds(embed.build()).queue();
                    } else {
                        event.getMessage().replyEmbeds(EmbedUtils.successEmbed("Account Already Linked",
                            "Your Discord account is already linked to a Minecraft account.").build()).queue();
                    }
                    return;
                }

                // Generate verification code
                String code = generateVerificationCode(userId, userName);

                EmbedBuilder embed = EmbedUtils.verificationEmbed(code, codeExpiryMinutes);

                event.getMessage().replyEmbeds(embed.build()).queue();

                info("Generated verification code for Discord user " + userName + " (" + userId + ")");
            }
        }

        @Override
        public void onButtonInteraction(net.dv8tion.jda.api.events.interaction.component.ButtonInteractionEvent event) {
            if (VERIFY_BUTTON_ID.equals(event.getComponentId())) {
                sendVerificationCode(event);
            }
        }

        /**
         * Keep the stored Discord name fresh when a linked member changes their nickname.
         */
        @Override
        public void onGuildMemberUpdateNickname(GuildMemberUpdateNicknameEvent event) {
            handleMemberNameChange(event.getMember());
        }

        private void handleMemberNameChange(Member member) {
            if (member == null || member.getUser().isBot()) return;
            String discordId = member.getId();
            if (!isDiscordUserVerified(discordId)) return; // only linked members

            String newName = member.getNickname() != null
                ? member.getNickname()
                : member.getUser().getName();

            plugin.getDatabaseManager().updateDiscordName(discordId, newName).thenAccept(updated -> {
                if (updated) {
                    debug("Re-synced stored Discord name for " + discordId + " -> " + newName);
                }
            });
        }
    }
    
    /**
     * Pending verification data
     */
    private static class PendingVerification {
        final String discordId;
        final String discordName;
        final String code;
        final long expiresAt;
        
        PendingVerification(String discordId, String discordName, String code, long expiresAt) {
            this.discordId = discordId;
            this.discordName = discordName;
            this.code = code;
            this.expiresAt = expiresAt;
        }
    }
}