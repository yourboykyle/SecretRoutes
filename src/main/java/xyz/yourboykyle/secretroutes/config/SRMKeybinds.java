package xyz.yourboykyle.secretroutes.config;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.resources.Identifier;
import xyz.yourboykyle.secretroutes.Main;
//? if >=26.3 {
/*import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import xyz.yourboykyle.secretroutes.recorder.recording.RouteRecorder;
import xyz.yourboykyle.secretroutes.recorder.ui.RecordingScreen;

import java.util.UUID;
import java.util.function.Consumer;
*///? }

//? if <=26.2
import org.lwjgl.glfw.GLFW;

public class SRMKeybinds {

    public static final KeyMapping.Category CATEGORY = KeyMapping.Category.register(
            Identifier.fromNamespaceAndPath(Main.MODID, "general")
    );

    //? if >=26.3 {
    /*public static final KeyMapping.Category RECORDER_CATEGORY = KeyMapping.Category.register(
            Identifier.fromNamespaceAndPath(Main.MODID, "recorder")
    );
    *///? }

    public static final KeyMapping NEXT_SECRET = KeyMappingHelper.registerKeyMapping(
            new KeyMapping(
                    "key.secretroutes.next_secret",
                    //? if<=26.2 {
                    InputConstants.Type.KEYSYM,
                    GLFW.GLFW_KEY_N,
                    //? } elif >= 26.3 {
                    /*InputConstants.Type.KEYBOARD,
                    InputConstants.KEY_N,
                    *///?}
                    CATEGORY
            )
    );

    public static final KeyMapping LAST_SECRET = KeyMappingHelper.registerKeyMapping(
            new KeyMapping(
                    "key.secretroutes.last_secret",
                    //? if<=26.2 {
                    InputConstants.Type.KEYSYM,
                    GLFW.GLFW_KEY_B,
                    //? } elif >= 26.3 {
                    /*InputConstants.Type.KEYBOARD,
                    InputConstants.KEY_B,
                    *///?}
                    CATEGORY
            )
    );

    public static final KeyMapping CYCLE_ROUTE = registerUnbound("key.secretroutes.cycle_route", CATEGORY);
    public static final KeyMapping TOGGLE_MOD = registerUnbound("key.secretroutes.toggle_mod", CATEGORY);

    //? if >=26.3 {
    /*public static final KeyMapping REC_START = registerUnbound("key.secretroutes.rec_start", RECORDER_CATEGORY);
    public static final KeyMapping REC_START_CHAIN = registerUnbound("key.secretroutes.rec_startchain", RECORDER_CATEGORY);
    public static final KeyMapping REC_STOP = registerUnbound("key.secretroutes.rec_stop", RECORDER_CATEGORY);
    public static final KeyMapping REC_PAUSE = registerUnbound("key.secretroutes.rec_pause", RECORDER_CATEGORY);
    public static final KeyMapping REC_NEXT_STEP = registerUnbound("key.secretroutes.rec_next", RECORDER_CATEGORY);
    public static final KeyMapping REC_PREV_STEP = registerUnbound("key.secretroutes.rec_prev", RECORDER_CATEGORY);
    public static final KeyMapping REC_OPEN_GUI = registerUnbound("key.secretroutes.rec_gui", RECORDER_CATEGORY);
    *///? }

    public static void init() {
        //? if >=26.3 {
        /*ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            if (mc.player == null) return;
            while (REC_START.consumeClick()) runOnServer(mc, RouteRecorder::start);
            while (REC_START_CHAIN.consumeClick()) runOnServer(mc, RouteRecorder::startFromChain);
            while (REC_STOP.consumeClick()) runOnServer(mc, RouteRecorder::stop);
            while (REC_PAUSE.consumeClick()) runOnServer(mc, RouteRecorder::togglePause);
            while (REC_NEXT_STEP.consumeClick()) runOnServer(mc, RouteRecorder::nextStep);
            while (REC_PREV_STEP.consumeClick()) runOnServer(mc, RouteRecorder::prevStep);
            while (REC_OPEN_GUI.consumeClick()) mc.gui.setScreen(new RecordingScreen(mc.gui.screen()));
        });
        *///? }
    }

    private static KeyMapping registerUnbound(String key, KeyMapping.Category category) {
        return KeyMappingHelper.registerKeyMapping(new KeyMapping(
                key,
                //? if<=26.2 {
                InputConstants.Type.KEYSYM,
                GLFW.GLFW_KEY_UNKNOWN,
                //? } elif >= 26.3 {
                /*InputConstants.Type.KEYBOARD,
                InputConstants.UNKNOWN.getValue(),
                *///?}
                category
        ));
    }

    //? if >=26.3 {
    /*private static void runOnServer(Minecraft mc, Consumer<ServerPlayer> action) {
        MinecraftServer server = mc.getSingleplayerServer();
        if (server == null || mc.player == null) return;
        UUID id = mc.player.getUUID();
        server.execute(() -> {
            ServerPlayer sp = server.getPlayerList().getPlayer(id);
            if (sp != null) action.accept(sp);
        });
    }
    *///? }
}
