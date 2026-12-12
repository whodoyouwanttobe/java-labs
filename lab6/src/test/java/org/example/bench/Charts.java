package org.example.bench;

import javax.imageio.ImageIO;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Рисует столбчатые диаграммы по результатам замеров без внешних библиотек: чистый Java2D.
 *
 * <p>Шкала логарифмическая: разница между вставкой 100k записей и поиском одной записи —
 * два порядка, на линейной шкале маленькие столбцы были бы не видны.
 */
final class Charts {

    private static final int WIDTH = 1040;
    private static final int HEIGHT = 560;
    private static final Color[] PALETTE = {
            new Color(0x2F, 0x6F, 0xEB), new Color(0xE0, 0x7B, 0x39),
            new Color(0x2E, 0x9E, 0x5B), new Color(0xC0, 0x39, 0x2B),
            new Color(0x7D, 0x3C, 0x98)
    };

    private Charts() {
    }

    static void render(Path dir, List<BenchmarkSuite.Row> rows) throws IOException {
        Set<Integer> sizes = new LinkedHashSet<>();
        for (BenchmarkSuite.Row row : rows) {
            sizes.add(row.n());
        }
        for (int n : sizes) {
            write(dir.resolve("structures-" + n + ".png"), "N = " + n + ": структуры данных",
                    rows.stream().filter(row -> row.n() == n && row.group().equals("structure")).toList());
            write(dir.resolve("formats-" + n + ".png"), "N = " + n + ": форматы сериализации",
                    rows.stream().filter(row -> row.n() == n && row.group().equals("format")).toList());
        }
    }

    private static void write(Path file, String title, List<BenchmarkSuite.Row> rows) throws IOException {
        BufferedImage image = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, WIDTH, HEIGHT);

            g.setColor(new Color(0x22, 0x22, 0x22));
            g.setFont(new Font("SansSerif", Font.BOLD, 18));
            g.drawString(title, 30, 34);

            if (rows.isEmpty()) {
                g.drawString("нет данных", 30, 80);
                return;
            }

            double max = rows.stream().mapToDouble(BenchmarkSuite.Row::p50Ms).max().orElse(1);
            double logMax = Math.log10(1 + Math.max(max, 1e-6));

            int left = 70;
            int top = 70;
            int bottom = HEIGHT - 130;
            int chartHeight = bottom - top;
            int usableWidth = WIDTH - left - 30;
            int gap = 10;
            int barWidth = Math.max(12, usableWidth / rows.size() - gap);

            Map<String, Color> colors = new LinkedHashMap<>();
            for (BenchmarkSuite.Row row : rows) {
                colors.computeIfAbsent(row.implementation(), key -> PALETTE[colors.size() % PALETTE.length]);
            }

            // Оси и сетка по логарифмической шкале
            g.setFont(new Font("SansSerif", Font.PLAIN, 11));
            for (int step = 0; step <= 4; step++) {
                double fraction = step / 4.0;
                int y = bottom - (int) (fraction * chartHeight);
                g.setColor(new Color(0xE0, 0xE0, 0xE0));
                g.setStroke(new BasicStroke(1f));
                g.drawLine(left, y, WIDTH - 30, y);
                double value = Math.pow(10, fraction * logMax) - 1;
                g.setColor(new Color(0x66, 0x66, 0x66));
                g.drawString(format(value), left - 60, y + 4);
            }
            g.setColor(new Color(0x33, 0x33, 0x33));
            g.setStroke(new BasicStroke(1.5f));
            g.drawLine(left, top, left, bottom);
            g.drawLine(left, bottom, WIDTH - 30, bottom);

            int x = left + gap;
            List<String> labels = new ArrayList<>();
            for (BenchmarkSuite.Row row : rows) {
                double fraction = logMax == 0 ? 0 : Math.log10(1 + row.p50Ms()) / logMax;
                int barHeight = (int) Math.max(2, fraction * chartHeight);
                int y = bottom - barHeight;
                g.setColor(colors.get(row.implementation()));
                g.fillRoundRect(x, y, barWidth, barHeight, 6, 6);
                g.setColor(new Color(0x33, 0x33, 0x33));
                g.setFont(new Font("SansSerif", Font.PLAIN, 10));
                g.drawString(format(row.p50Ms()), x, Math.max(top + 10, y - 5));
                labels.add(row.implementation() + ": " + row.operation());
                x += barWidth + gap;
            }

            // Подписи под столбцами, повёрнутые на -30°
            Graphics2D labelsGraphics = (Graphics2D) g.create();
            labelsGraphics.setFont(new Font("SansSerif", Font.PLAIN, 10));
            labelsGraphics.setColor(new Color(0x33, 0x33, 0x33));
            x = left + gap;
            for (String label : labels) {
                labelsGraphics.rotate(Math.toRadians(-30), x, bottom + 10);
                labelsGraphics.drawString(label, x, bottom + 10);
                labelsGraphics.rotate(Math.toRadians(30), x, bottom + 10);
                x += barWidth + gap;
            }
            labelsGraphics.dispose();

            g.setFont(new Font("SansSerif", Font.PLAIN, 11));
            g.setColor(new Color(0x66, 0x66, 0x66));
            g.drawString("p50, мс (логарифмическая шкала)", left, HEIGHT - 10);
        } finally {
            g.dispose();
        }
        ImageIO.write(image, "png", file.toFile());
    }

    private static String format(double value) {
        if (value >= 100) {
            return String.format("%.0f", value);
        }
        if (value >= 1) {
            return String.format("%.1f", value);
        }
        return String.format("%.3f", value);
    }
}
