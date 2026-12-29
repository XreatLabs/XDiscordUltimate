package com.xreatlabs.xdiscordultimate.utils;

import javax.imageio.ImageIO;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;

/** Draws the images the bot posts. Everything is drawn here, so no outside service is needed. */
public final class Charts {

    private static final Color SURFACE = new Color(0x191919);
    private static final Color INK = new Color(0xefefef);
    private static final Color SECOND_INK = new Color(0x9c9c9c);
    private static final Color GRID = new Color(0x303030);
    private static final Color AXIS = new Color(0x474747);
    private static final Color SERIES = new Color(0x338ced);
    private static final Color WASH = new Color(0x33, 0x8c, 0xed, 26);

    private Charts() {
    }

    public static final class Sample {
        public final long time;
        public final int value;

        public Sample(long time, int value) {
            this.time = time;
            this.value = value;
        }
    }

    /**
     * Players online over the last 24 hours.
     *
     * @param samples oldest first
     * @param maxGap a longer pause between two samples leaves a gap in the line
     */
    public static byte[] playersOverTime(List<Sample> samples, long now, long maxGap, ZoneId zone) throws IOException {
        int width = 1000, height = 360, left = 64, right = 28, top = 76, bottom = 48;
        long from = now - 24 * 3600_000L;
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = graphics(image);
        try {
            Sample peak = null;
            for (Sample sample : samples) {
                if (sample.time >= from && (peak == null || sample.value > peak.value)) peak = sample;
            }
            int step = step(peak == null ? 0 : peak.value);
            int max = Math.max(step * 2, ((peak == null ? 0 : peak.value) + step - 1) / step * step);
            double plotWidth = width - left - right, plotHeight = height - top - bottom;
            double base = height - bottom;

            g.setColor(INK);
            g.setFont(new Font("SansSerif", Font.BOLD, 24));
            g.drawString("Players online, last 24 hours", left - 40, 40);

            g.setFont(new Font("SansSerif", Font.PLAIN, 17));
            g.setColor(SECOND_INK);
            String zoneName = "Times in " + java.time.format.DateTimeFormatter.ofPattern("zzz", java.util.Locale.ENGLISH)
                .format(Instant.ofEpochMilli(now).atZone(zone));
            g.drawString(zoneName, width - right - g.getFontMetrics().stringWidth(zoneName), 40);
            for (int value = 0; value <= max; value += step) {
                int y = (int) Math.round(base - plotHeight * value / max);
                g.setColor(value == 0 ? AXIS : GRID);
                g.fillRect(left, y, (int) plotWidth, 1);
                g.setColor(SECOND_INK);
                String label = String.valueOf(value);
                g.drawString(label, left - 12 - g.getFontMetrics().stringWidth(label), y + 6);
            }
            ZonedDateTime tick = Instant.ofEpochMilli(from).atZone(zone).truncatedTo(ChronoUnit.HOURS).plusHours(1);
            while (tick.getHour() % 4 != 0) tick = tick.plusHours(1);
            for (; tick.toInstant().toEpochMilli() <= now; tick = tick.plusHours(4)) {
                double x = left + plotWidth * (tick.toInstant().toEpochMilli() - from) / (now - from);
                String label = String.format("%02d:00", tick.getHour());
                int labelWidth = g.getFontMetrics().stringWidth(label);
                if (x - labelWidth / 2.0 < left || x + labelWidth / 2.0 > width - 8) continue;
                g.drawString(label, (float) (x - labelWidth / 2.0), (float) base + 28);
            }

            Path2D line = null;
            double startX = 0, x = 0;
            Sample previous = null;
            for (Sample sample : samples) {
                if (sample.time < from || sample.time > now) continue;
                double y = base - plotHeight * sample.value / max;
                double nextX = left + plotWidth * (sample.time - from) / (now - from);
                if (line == null || sample.time - previous.time > maxGap) {
                    if (line != null) drawLine(g, line, startX, x, base);
                    line = new Path2D.Double();
                    line.moveTo(nextX, y);
                    startX = nextX;
                } else {
                    line.lineTo(nextX, y);
                }
                x = nextX;
                previous = sample;
            }
            if (line != null) drawLine(g, line, startX, x, base);

            if (peak != null && peak.value > 0) {
                double peakX = left + plotWidth * (peak.time - from) / (now - from);
                double peakY = base - plotHeight * peak.value / max;
                g.setColor(SURFACE);
                g.fillOval((int) peakX - 7, (int) peakY - 7, 14, 14);
                g.setColor(SERIES);
                g.fillOval((int) peakX - 5, (int) peakY - 5, 10, 10);
                g.setColor(INK);
                g.setFont(new Font("SansSerif", Font.BOLD, 17));
                String label = "Peak " + peak.value;
                double labelX = Math.max(left, Math.min(width - right - g.getFontMetrics().stringWidth(label),
                    peakX - g.getFontMetrics().stringWidth(label) / 2.0));
                g.drawString(label, (float) labelX, (float) peakY - 13);
            }
        } finally {
            g.dispose();
        }
        return png(image);
    }

    private static void drawLine(Graphics2D g, Path2D line, double startX, double endX, double base) {
        Path2D area = new Path2D.Double(line);
        area.lineTo(endX, base);
        area.lineTo(startX, base);
        area.closePath();
        g.setColor(WASH);
        g.fill(area);
        g.setColor(SERIES);
        g.setStroke(new BasicStroke(2.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        if (startX == endX) g.fillOval((int) startX - 3, (int) line.getCurrentPoint().getY() - 3, 6, 6);
        else g.draw(line);
    }

    /** Distance between two grid lines: 1, 2 or 5 times a power of ten, for at most five lines. */
    static int step(int max) {
        for (int power = 1; ; power *= 10) {
            for (int factor : new int[]{1, 2, 5}) {
                if (factor * power * 5 >= max) return factor * power;
            }
        }
    }

    public static final class Tile {
        final String label;
        final String value;
        final String rank;

        public Tile(String label, String value, String rank) {
            this.label = label;
            this.value = value;
            this.rank = rank;
        }
    }

    /** The statistics of a player as tiles, four in a row. */
    public static byte[] statsCard(String name, BufferedImage face, List<Tile> tiles) throws IOException {
        int columns = 4, tileWidth = 232, tileHeight = 104, gap = 12, side = 24, top = 128;
        int rows = Math.max(1, (tiles.size() + columns - 1) / columns);
        int width = side * 2 + columns * tileWidth + (columns - 1) * gap;
        int height = top + rows * tileHeight + (rows - 1) * gap + side;
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = graphics(image);
        try {
            int textX = side;
            if (face != null) {
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
                g.drawImage(face, side, 24, 80, 80, null);
                textX = side + 100;
            }
            g.setColor(INK);
            fitted(g, name, Font.BOLD, 40, width - textX - side);
            g.drawString(name, textX, 78);

            for (int i = 0; i < tiles.size(); i++) {
                Tile tile = tiles.get(i);
                int x = side + i % columns * (tileWidth + gap);
                int y = top + i / columns * (tileHeight + gap);
                g.setColor(new Color(0x242424));
                g.fill(new RoundRectangle2D.Double(x, y, tileWidth, tileHeight, 12, 12));
                g.setColor(SECOND_INK);
                int rankWidth = 0;
                g.setFont(new Font("SansSerif", Font.PLAIN, 18));
                if (tile.rank != null) {
                    rankWidth = g.getFontMetrics().stringWidth(tile.rank) + 10;
                    g.drawString(tile.rank, x + tileWidth - 6 - rankWidth, y + 34);
                }
                fitted(g, tile.label, Font.PLAIN, 18, tileWidth - 32 - rankWidth);
                g.drawString(tile.label, x + 16, y + 34);
                g.setColor(INK);
                fitted(g, tile.value, Font.BOLD, 32, tileWidth - 32);
                g.drawString(tile.value, x + 16, y + 80);
            }
        } finally {
            g.dispose();
        }
        return png(image);
    }

    /** Use the largest font up to this size with which the text fits. */
    private static void fitted(Graphics2D g, String text, int style, int size, int maxWidth) {
        g.setFont(new Font("SansSerif", style, size));
        while (size > 10 && g.getFontMetrics().stringWidth(text) > maxWidth) {
            g.setFont(new Font("SansSerif", style, --size));
        }
    }

    private static Graphics2D graphics(BufferedImage image) {
        Graphics2D g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setColor(SURFACE);
        g.fillRect(0, 0, image.getWidth(), image.getHeight());
        return g;
    }

    private static byte[] png(BufferedImage image) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }
}
