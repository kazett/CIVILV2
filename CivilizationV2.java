package com.kazet.civilization;

import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.java.JavaPlugin;

public class CivilizationV2 extends JavaPlugin {

    private DebugLogger debug;
    private GameStateManager state;
    private TeamManager teams;
    private WorldAndBorderManager worlds;
    private PhaseListener phases;
    private CivilGuiManager gui;
    private QuestManager quests;

    @Override
    public void onEnable() {
        if (!getDataFolder().exists() && !getDataFolder().mkdirs()) {
            getLogger().warning("Gagal membuat folder data plugin.");
        }
        debug = new DebugLogger(this);
        state = new GameStateManager(this);
        state.load();
        state.startAutoSave();

        teams = new TeamManager(this, state);
        getServer().getPluginManager().registerEvents(teams, this);

        worlds = new WorldAndBorderManager(this, state);
        getServer().getPluginManager().registerEvents(worlds, this);
        worlds.startEnforcer();

        phases = new PhaseListener(this, state, teams, worlds);
        getServer().getPluginManager().registerEvents(phases, this);
        phases.hookAuthMe();

        quests = new QuestManager(this, state, worlds);
        getServer().getPluginManager().registerEvents(quests, this);
        quests.startChecker();
        PluginCommand questCmd = getCommand("quest");
        if (questCmd != null) questCmd.setExecutor(quests);

        TeamCommand teamCommand = new TeamCommand(this, state, worlds, quests);
        for (String name : new String[] {"team", "create"}) {
            PluginCommand pc = getCommand(name);
            if (pc != null) {
                pc.setExecutor(teamCommand);
                pc.setTabCompleter(teamCommand);
            }
        }
        getServer().getPluginManager().registerEvents(teamCommand.gui(), this);
        getServer().getPluginManager().registerEvents(new LocalChat(state, worlds), this);
        TeamPrefix prefix = new TeamPrefix(this, state);
        getServer().getPluginManager().registerEvents(prefix, this);
        prefix.start();
        getServer().getPluginManager().registerEvents(new AdvancementLog(this, state), this);

        gui = new CivilGuiManager(this, state, worlds, phases, quests);
        getServer().getPluginManager().registerEvents(gui, this);
        ListTeamGui listTeam = new ListTeamGui(this, state, worlds, phases);
        getServer().getPluginManager().registerEvents(listTeam, this);
        PluginCommand listCmd = getCommand("listteam");
        if (listCmd != null) listCmd.setExecutor(listTeam);
        PluginCommand civil = getCommand("civil");
        if (civil != null) {
            CivilCommand cc = new CivilCommand(gui);
            civil.setExecutor(cc);
            civil.setTabCompleter(cc);
        }

        if (state.isActive()) {
            debug.log("RESUME", "Server restart, game aktif di-resume. phase=" + state.phase
                    + " seed=" + state.seed);
            worlds.loadWorlds();
            if (state.phase == GameStateManager.Phase.FASE_0) {
                getServer().getScheduler().runTask(this, worlds::applyAllBorders);
                getServer().getScheduler().runTask(this, worlds::resumeBoxes);
            }
        } else if (state.phase == GameStateManager.Phase.FINISHED) {
            debug.log("RESUME", "Game sudah selesai sebelum restart, world game dihapus.");
            getServer().getScheduler().runTask(this, phases::cleanupGame);
        } else {
            debug.log("START", "Plugin enabled. phase=" + state.phase);
        }
        getLogger().info("CivilizationV2 enabled. Phase: " + state.phase);
    }

    @Override
    public void onDisable() {
        if (phases != null) phases.saveAllLast();
        if (state != null) {
            state.stopAutoSave();
            state.save();
        }
        if (debug != null) debug.log("STOP", "Plugin disabled.");
    }

    public DebugLogger getDebug() { return debug; }

    public GameStateManager getState() { return state; }

    public TeamManager getTeams() { return teams; }

    public WorldAndBorderManager getWorlds() { return worlds; }

    public PhaseListener getPhases() { return phases; }

    public CivilGuiManager getGui() { return gui; }

    public QuestManager getQuests() { return quests; }
}
