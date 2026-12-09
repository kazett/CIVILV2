package com.kazet.civilization;

import java.io.File;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.logging.Level;

/** Penulis log terstruktur ke plugins/CivilizationV2/debug.yml (format list YAML). */
public class DebugLogger {

    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final CivilizationV2 plugin;
    private final File file;

    public DebugLogger(CivilizationV2 plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "debug.yml");
    }

    public synchronized void log(String category, String message) {
        String line = "- \"" + LocalDateTime.now().format(FMT) + " [" + category + "] " + escape(message) + "\"\n";
        try {
            File dir = file.getParentFile();
            if (!dir.exists() && !dir.mkdirs()) {
                plugin.getLogger().warning("Gagal membuat folder " + dir);
                return;
            }
            Files.writeString(file.toPath(), line, StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            plugin.getLogger().log(Level.WARNING, "Gagal menulis debug.yml", e);
        }
    }

    public void error(String context, Throwable t) {
        StringWriter sw = new StringWriter();
        t.printStackTrace(new PrintWriter(sw));
        log("ERROR", context + " | " + sw);
        plugin.getLogger().log(Level.SEVERE, context, t);
    }

    private static String escape(String s) {
        return s.replace("\\", "\\\\").replace("\"", "\\\"")
                .replace("\r", "").replace("\n", "\\n").replace("\t", "  ");
    }
}
