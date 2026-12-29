package com.xreatlabs.xdiscordultimate.modules.tickets;

import com.xreatlabs.xdiscordultimate.XDiscordUltimate;
import com.xreatlabs.xdiscordultimate.utils.ColorUtils;
import com.xreatlabs.xdiscordultimate.utils.SchedulerCompat;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.conversations.ConversationContext;
import org.bukkit.conversations.ConversationFactory;
import org.bukkit.conversations.Prompt;
import org.bukkit.conversations.StringPrompt;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** The in-game menu to open a ticket, followed by the questions of the chosen type. */
class TicketMenu implements Listener {

    private static final int MAX_TYPES = 45;

    private final XDiscordUltimate plugin;
    private final TicketModule module;
    private final Map<UUID, List<TicketType>> open = new ConcurrentHashMap<>();

    TicketMenu(XDiscordUltimate plugin, TicketModule module) {
        this.plugin = plugin;
        this.module = module;
    }

    void open(Player player) {
        List<TicketType> types = new ArrayList<>(module.ticketTypes.values());
        types = types.subList(0, Math.min(types.size(), MAX_TYPES));

        int size = (types.size() + 8) / 9 * 9;
        Inventory inventory = Bukkit.createInventory(null, size, ColorUtils.parse(module.setting("menu.title", "&8Create a ticket")));
        for (int i = 0; i < types.size(); i++) {
            TicketType type = types.get(i);
            Material material = Material.matchMaterial(type.guiMaterial);
            if (material == null || !material.isItem()) material = Material.PAPER;
            ItemStack item = new ItemStack(material);
            ItemMeta meta = item.getItemMeta();
            if (meta != null) {
                meta.setDisplayName(ColorUtils.parse(module.setting("menu.item-name", "&f%emoji% %type%").replace("%emoji%", type.emoji).replace("%type%", type.label)));
                String description = type.optionDescription == null || type.optionDescription.isEmpty()
                    ? module.setting("menu.item-text", "Click to create this ticket") : type.optionDescription;
                meta.setLore(Collections.singletonList(ColorUtils.parse("&7" + description)));
                item.setItemMeta(meta);
            }
            inventory.setItem(i, item);
        }

        // Opening it closes any other inventory first, so register the menu afterwards
        player.openInventory(inventory);
        open.put(player.getUniqueId(), types);
    }

    void closeAll() {
        for (UUID viewer : new ArrayList<>(open.keySet())) {
            Player player = Bukkit.getPlayer(viewer);
            if (player != null) player.closeInventory();
        }
        open.clear();
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player)) return;
        Player player = (Player) event.getWhoClicked();
        List<TicketType> types = open.get(player.getUniqueId());
        if (types == null) return;
        // Cancel everything while the menu is open: shift-clicks move items out of the player's own inventory
        event.setCancelled(true);

        int index = event.getRawSlot();
        if (index < 0 || index >= types.size()) return;
        TicketType type = types.get(index);
        open.remove(player.getUniqueId());
        player.closeInventory();
        askQuestions(player, type);
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        if (open.containsKey(event.getWhoClicked().getUniqueId())) event.setCancelled(true);
    }

    @EventHandler
    public void onClose(InventoryCloseEvent event) {
        open.remove(event.getPlayer().getUniqueId());
    }

    private void askQuestions(Player player, TicketType type) {
        String refusal = module.whyNoTicket(player, type);
        if (refusal != null) {
            plugin.getMessageManager().sendRawMessage(player, "&c" + refusal);
            return;
        }
        if (type.questions.isEmpty()) {
            module.createTicket(player, type.subject, type.priority, type, null);
            return;
        }
        if (player.isConversing()) return;
        plugin.getMessageManager().sendMessage(player, "tickets.questions-start", "%type%", type.label);
        List<String> answers = new ArrayList<>();
        new ConversationFactory(plugin)
            .withModality(true)
            .withLocalEcho(false)
            .withEscapeSequence("cancel")
            .withTimeout(300)
            .withFirstPrompt(new QuestionPrompt(player, type, answers))
            .addConversationAbandonedListener(event -> {
                if (answers.size() < type.questions.size()) {
                    if (player.isOnline()) plugin.getMessageManager().sendMessage(player, "tickets.questions-cancelled");
                } else {
                    SchedulerCompat.runTask(plugin, () ->
                        module.createTicket(player, type.subject, type.priority, type, answers));
                }
            })
            .buildConversation(player)
            .begin();
    }

    private static final class QuestionPrompt extends StringPrompt {
        private final Player player;
        private final TicketType type;
        private final List<String> answers;

        QuestionPrompt(Player player, TicketType type, List<String> answers) {
            this.player = player;
            this.type = type;
            this.answers = answers;
        }

        @Override
        public String getPromptText(ConversationContext context) {
            return ColorUtils.parse("&e" + (answers.size() + 1) + "/" + type.questions.size() + " &f"
                + type.questions.get(answers.size()).question);
        }

        @Override
        public Prompt acceptInput(ConversationContext context, String input) {
            if (input == null || input.trim().isEmpty()) return this;
            player.sendMessage(ColorUtils.parse("&8> &7") + input);
            TicketQuestion question = type.questions.get(answers.size());
            if (question.tooShort(input)) {
                player.sendMessage(ColorUtils.parse("&cMin. " + question.minLength()));
                return this;
            }
            answers.add(question.shorten(input));
            return answers.size() < type.questions.size() ? this : END_OF_CONVERSATION;
        }
    }
}
