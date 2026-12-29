package com.xreatlabs.xdiscordultimate.utils;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MessagePlaceholderTest {

    private static String strip(String message) {
        return message.replaceAll("(?i)§[0-9a-fk-orx]", "");
    }

    @Test
    void fillsPlaceholdersInsideGradients() {
        String template = "<gradient:#FFAA00:#FF5555>%player%'s Stats</gradient>";
        assertEquals("Steve's Stats", strip(MessageManager.fill(template, Map.of("%player%", "Steve"), ColorUtils::parse)));
    }

    @Test
    void doesNotColorPlayerInput() {
        assertEquals("§7Reason: &cred", MessageManager.fill("&7Reason: %reason%", Map.of("%reason%", "&cred"), ColorUtils::parse));
    }

    @Test
    void fillsSpecialValuesInsideGradients() {
        String filled = MessageManager.fill("<gradient:#FFAA00:#FF5555>Hi %player%!</gradient>", Map.of("%player%", "<A&B>"), ColorUtils::parse);
        assertEquals("Hi <A&B>!", strip(filled));
    }

    @Test
    void removesColorCodesFromValues() {
        assertEquals("§7Reason: red", MessageManager.fill("&7Reason: %reason%", Map.of("%reason%", "§cred§"), ColorUtils::parse));
    }
}
