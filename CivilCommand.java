package com.kazet.civilization;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class CivilCommand implements CommandExecutor, TabCompleter {

    private static final List<String> SUBS = List.of("start", "fase1", "fase2", "reset");

    private final CivilGuiManager gui;

    public CivilCommand(CivilGuiManager gui) {
        this.gui = gui;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String sub = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "start" -> gui.start(sender);
            case "fase1" -> gui.toFase1(sender);
            case "fase2" -> gui.toFase2(sender);
            case "reset" -> gui.reset(sender);
            case "" -> {
                if (sender instanceof Player p) {
                    gui.open(p);
                } else {
                    sender.sendMessage(Component.text("Perintah ini hanya untuk pemain.", NamedTextColor.RED));
                }
            }
            default -> {
                return false;
            }
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> out = new ArrayList<>();
        if (args.length != 1) return out;
        String prefix = args[0].toLowerCase(Locale.ROOT);
        for (String s : SUBS) {
            if (s.startsWith(prefix)) out.add(s);
        }
        return out;
    }
}
