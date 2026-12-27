package xyz.yourboykyle.secretroutes.recorder.ui;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import xyz.yourboykyle.secretroutes.Main;
import xyz.yourboykyle.secretroutes.config.SRMConfig;
import xyz.yourboykyle.secretroutes.recorder.data.RecordingUtil;
import xyz.yourboykyle.secretroutes.recorder.recording.RouteRecorder;
import xyz.yourboykyle.secretroutes.recorder.relpay.ReplayManager;

import java.util.ArrayList;
import java.util.List;

public final class RecordingHud {
    private RecordingHud() {
    }

    public static void init() {
        HudElementRegistry.attachElementAfter(
                VanillaHudElements.CROSSHAIR,
                Identifier.fromNamespaceAndPath(Main.MODID, "recording_hud"),
                (gui, tickCounter) -> render(gui)
        );
    }

    public static boolean visible() {
        return SRMConfig.get().recordingHudEnabled;
    }

    public static void setVisible(boolean v) {
        SRMConfig.get().recordingHudEnabled = v;
    }

    public static void toggle() {
        setVisible(!visible());
    }

    private static void render(GuiGraphicsExtractor gui) {
        SRMConfig cfg = SRMConfig.get();
        if (!cfg.recordingHudEnabled) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;

        List<Component> lines = buildLines();
        int x = cfg.recordingHudX, y = cfg.recordingHudY, lh = 10;
        gui.fill(x - 3, y - 3, x + 168, y + lines.size() * lh + 4, 0xAA000000);

        for (Component line : lines) {
            gui.text(mc.font, line, x, y, 0xFFFFFFFF);
            y += lh;
        }
    }

    private static List<Component> buildLines() {
        List<Component> lines = new ArrayList<>();
        lines.add(switch (RouteRecorder.mode()) {
            case RECORDING -> RecordingUtil.text("REC", ChatFormatting.GREEN);
            case PAUSED -> RecordingUtil.text("PAUSED", ChatFormatting.YELLOW);
            case IDLE -> RecordingUtil.text("IDLE", ChatFormatting.GRAY);
        });
        String room = RouteRecorder.activeRoom();
        lines.add(RecordingUtil.labeled("Room: ", room != null ? room : "None"));
        lines.add(RecordingUtil.labeled("Step: ", String.valueOf(RouteRecorder.currentStep())));

        if (RouteRecorder.session() != null) {
            lines.add(RecordingUtil.labeled("Ticks: ", String.valueOf(RouteRecorder.session().tick())));
        } else if (RouteRecorder.routes() != null) {
            lines.add(RecordingUtil.labeled("Takes: ", String.valueOf(RouteRecorder.routes().recordingsFor(RouteRecorder.currentStep()).size())));
        }

        var active = ReplayManager.active();
        if (!active.isEmpty()) {
            lines.add(RecordingUtil.labeled("Replays: ", String.valueOf(active.size()), ChatFormatting.AQUA, ChatFormatting.WHITE));
            active.stream()
                    .map(r -> {
                        String prefix = r.paused() ? "PAUSED " : (r.mode().isGhost() ? "GHOST " : "PLAY ");
                        String stepInfo = r.sequenceSize() > 1
                                ? " S" + r.currentStepNumber() + " (" + (r.sequenceIndex() + 1) + "/" + r.sequenceSize() + ")"
                                : "";
                        ChatFormatting color = r.paused()
                                ? ChatFormatting.YELLOW
                                : (r.mode().isGhost() ? ChatFormatting.AQUA : ChatFormatting.GREEN);
                        return RecordingUtil.labeled(prefix, "x" + r.speed() + stepInfo, color, ChatFormatting.GRAY);
                    })
                    .forEach(lines::add);
        }
        return lines;
    }
}
