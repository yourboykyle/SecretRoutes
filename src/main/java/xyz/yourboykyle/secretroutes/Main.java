package xyz.yourboykyle.secretroutes;
/*
 * Secret Routes Mod - Secret Route Waypoints for Hypixel Skyblock Dungeons
 * Copyright 2025 yourboykyle & R-aMcC & christechs
 *
 * <DO NOT REMOVE THIS COPYRIGHT NOTICE>
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License along
 * with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import xyz.yourboykyle.secretroutes.commands.*;
import xyz.yourboykyle.secretroutes.config.SRMConfig;
import xyz.yourboykyle.secretroutes.config.SRMKeybinds;
import xyz.yourboykyle.secretroutes.config.huds.CurrentRoomHUD;
import xyz.yourboykyle.secretroutes.dungeons.Room;
import xyz.yourboykyle.secretroutes.dungeons.detection.DungeonScanner;
import xyz.yourboykyle.secretroutes.dungeons.rendering.RenderingBackend;
import xyz.yourboykyle.secretroutes.events.*;
//? if >=26.3 {
/*import xyz.yourboykyle.secretroutes.recorder.data.RouteStorage;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import xyz.yourboykyle.secretroutes.recorder.recording.DungeonRouteTools;
import xyz.yourboykyle.secretroutes.recorder.recording.RouteRecorder;
import xyz.yourboykyle.secretroutes.recorder.relpay.ReplayManager;
import xyz.yourboykyle.secretroutes.recorder.ui.RecordingHud;
import xyz.yourboykyle.secretroutes.recorder.world.DungeonWorldLoader;
import xyz.yourboykyle.secretroutes.recorder.world.RecorderSecrets;
import xyz.yourboykyle.secretroutes.recorder.world.RoomNameMapper;
*///? }
import xyz.yourboykyle.secretroutes.utils.*;
import xyz.yourboykyle.secretroutes.utils.autoupdate.UpdateManager;

import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.text.SimpleDateFormat;

import static xyz.yourboykyle.secretroutes.utils.ChatUtils.sendChatMessage;

public class Main implements ClientModInitializer {
    public static final String MODID = "secretroutesmod";
    public static final String NAME = "SecretRoutes";
    public static final String VERSION = "1.1.0";

    public static String CONFIG_FOLDER_PATH;
    public static String ROUTES_PATH;
    public static String COLOR_PROFILE_PATH;
    public static String tmpDir;
    public static File logDir;
    public static File outputLogs;

    private static final SimpleDateFormat LOG_DATE_FORMAT = new SimpleDateFormat("yyyy-MM-dd");

    public static Room currentRoom = new Room(null);
    public static RouteRecording routeRecording = new RouteRecording();
    public static UpdateManager updateManager = new UpdateManager();
    public static CurrentRoomHUD currentRoomHUD;
    public static Main instance;

    @Override
    public void onInitializeClient() {
        instance = this;

        SecretSounds.register();
        initPaths();
        initLogging();
        cleanupOldUpdaterScripts();

        SRMConfig.HANDLER.load();
        if (SRMConfig.get().routeType == null) {
            SRMConfig.get().routeType = SRMConfig.RouteType.ROUTE_FOW;
            SRMConfig.HANDLER.save();
        }

        currentRoomHUD = new CurrentRoomHUD();

        checkRoutesData();
        checkProfilesData();
        checkPBData();
        PBUtils.loadPBData();

        LocationUtils.init();
        DungeonUtil.init();
        DungeonScanner.init();

        //? if >=26.3 {
        /*initRecorder();
        *///? }
        initKeybinds();
        initEvents();
        initCommands();

        if (SRMConfig.get().autoUpdateRoutes) {
            LogUtils.info("Checking for route updates...");
            Thread.startVirtualThread(() -> {
                try {
                    RouteUtils.checkRoutesFiles();
                } catch (Exception e) {
                    LogUtils.error(e);
                }
            });
        }
    }

    private static void initPaths() {
        String gameDir = Minecraft.getInstance().gameDirectory.getAbsolutePath();
        CONFIG_FOLDER_PATH = gameDir + File.separator + "config" + File.separator + "SecretRoutes";
        ROUTES_PATH = CONFIG_FOLDER_PATH + File.separator + "routes";
        COLOR_PROFILE_PATH = CONFIG_FOLDER_PATH + File.separator + "colorprofiles";
        tmpDir = gameDir + File.separator + "SecretRoutes" + File.separator + "tmp";
        logDir = new File(gameDir + File.separator + "logs" + File.separator + "SecretRoutes");
    }

    private static void initLogging() {
        String date = LOG_DATE_FORMAT.format(System.currentTimeMillis());
        outputLogs = new File(logDir, "LATEST-" + date + ".log");
        if (!logDir.exists()) {
            logDir.mkdirs();
        } else {
            File[] latestFiles = logDir.listFiles((dir, name) -> name.startsWith("LATEST"));
            if (latestFiles != null) {
                for (File file : latestFiles) {
                    File[] dated = logDir.listFiles((dir, name) -> name.contains(date));
                    int count = dated == null ? 1 : dated.length;
                    String newName = file.getName().replaceFirst("LATEST-", "").split("\\.")[0] + "-" + count + ".log";
                    file.renameTo(new File(logDir, newName));
                }
            }
        }
        try {
            outputLogs.createNewFile();
        } catch (IOException e) {
            e.printStackTrace();
        }
        String jarpath = Main.class.getProtectionDomain().getCodeSource().getLocation().getPath();
        LogUtils.info("Jarpath: " + jarpath);
    }

    private static void cleanupOldUpdaterScripts() {
        File tmp = new File(tmpDir);
        if (!tmp.exists()) tmp.mkdirs();
        new File(tmp, "update.bat").delete();
        new File(tmp, "update.sh").delete();
    }

    //? if >=26.3 {
    /*private static void initRecorder() {
        RouteStorage.init();
        RoomNameMapper.load();
        DungeonWorldLoader.init();
        DungeonRouteTools.init();
        RouteRecorder.init();
        ReplayManager.init();
        RecordingHud.init();
        RecorderSecrets.load();

        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            ReplayManager.stopAll();
            DungeonWorldLoader.clear();
            RouteRecorder.reset();
        });
    }
    *///? }

    private static void initKeybinds() {
        SRMKeybinds.init();

        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            while (SRMKeybinds.NEXT_SECRET.consumeClick()) {
                if (Main.currentRoom != null && DungeonScanner.isPlayerInCurrentRoom()) {
                    Main.currentRoom.nextSecretKeybind();
                }
            }
            while (SRMKeybinds.LAST_SECRET.consumeClick()) {
                if (Main.currentRoom != null && DungeonScanner.isPlayerInCurrentRoom()) {
                    Main.currentRoom.lastSecretKeybind();
                }
            }
            while (SRMKeybinds.CYCLE_ROUTE.consumeClick()) {
                if (Main.currentRoom != null && DungeonScanner.isPlayerInCurrentRoom()) {
                    if (Main.currentRoom.cycleRoute(1)) {
                        sendChatMessage(ChatFormatting.GREEN + "Secret Routes: " + Main.currentRoom.getSelectedRouteStatus());
                    } else {
                        sendChatMessage(ChatFormatting.YELLOW + "No alternative routes are available for this room.");
                    }
                }
            }
            while (SRMKeybinds.TOGGLE_MOD.consumeClick()) {
                SRMConfig.get().modEnabled = !SRMConfig.get().modEnabled;
                if (SRMConfig.get().modEnabled) {
                    sendChatMessage(ChatFormatting.GREEN + "Secret Routes Mod secret rendering has been enabled.");
                } else {
                    sendChatMessage(ChatFormatting.RED + "Secret Routes Mod secret rendering has been disabled.");
                }
            }
        });
    }

    private static void initEvents() {
        GuildEvents.register();
        OnBlockBreak.register();
        OnChatReceive.register();
        OnItemPickedUp.register();
        OnMouseInput.register();
        OnPlayerInteract.register();
        OnPlayerTick.register();
        RenderingBackend.register();

        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> onServerConnect());
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> APIUtils.offline());
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> APIUtils.offline());
    }

    private static void initCommands() {
        //? if >=26.3 {
        /*ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) ->
                DungeonRouteCommand.register(dispatcher));
        *///? }
        ChangeColorProfile.register();
        ChangeRoute.register();
        Debug.register();
        LoadRoute.register();
        SRM.register();
    }

    public static void checkProfilesData() {
        try {
            File colorProfileDir = new File(COLOR_PROFILE_PATH);
            if (!colorProfileDir.exists()) colorProfileDir.mkdirs();
            if (FileUtils.getFileNames(COLOR_PROFILE_PATH).isEmpty()) {
                ConfigUtils.writeColorConfig("default.json");
            }
        } catch (Exception e) {
            LogUtils.error(e);
        }
    }

    public static void checkRoutesData() {
        try {
            File configDir = new File(ROUTES_PATH);
            if (!configDir.exists()) configDir.mkdirs();

            File popka = new File(ROUTES_PATH, "3ppopkaroutes.json");
            File fow = new File(ROUTES_PATH, "fowroutes.json");
            if (!popka.exists() || !fow.exists()) {
                RouteUtils.checkRoutesFiles();
            }
        } catch (Exception e) {
            LogUtils.error(e);
        }
    }

    public static void checkPBData() {
        try {
            File configDir = new File(CONFIG_FOLDER_PATH);
            if (!configDir.exists()) configDir.mkdirs();

            File pbFile = new File(CONFIG_FOLDER_PATH, "personal_bests.json");
            if (!pbFile.exists()) {
                pbFile.createNewFile();
                try (FileWriter pbWriter = new FileWriter(pbFile)) {
                    pbWriter.write("{}");
                }
            }
        } catch (Exception e) {
            LogUtils.error(e);
        }
    }

    private static void onServerConnect() {
        Thread.startVirtualThread(() -> {
            try {
                Thread.sleep(3000);
            } catch (InterruptedException ignored) {
                return;
            }

            Minecraft mc = Minecraft.getInstance();
            if (mc.getCurrentServer() == null) return;
            String serverName = mc.getCurrentServer().ip.toLowerCase();
            if (serverName.contains("hypixel.") || serverName.contains("fakepixel.") || SRMConfig.get().disableServerChecking) {
                if (SRMConfig.get().autoCheckUpdates) {
                    Thread.startVirtualThread(() -> {
                        try {
                            Main.updateManager.checkUpdate(false);
                        } catch (Exception e) {
                            LogUtils.error(e);
                        }
                    });
                }

                Thread.startVirtualThread(() -> {
                    try {
                        Thread.sleep(3000);
                    } catch (InterruptedException ignored) {
                        return;
                    }
                    byte res = APIUtils.addMember();
                    if (res == 1) {
                        sendChatMessage("First logon detected... things work", ChatFormatting.GREEN);
                    } else if (res == 0) {
                        sendChatMessage("Welcome back!", ChatFormatting.GREEN);
                    }
                });

                APIUtils.apiQueued = true;
            }
        });
    }
}