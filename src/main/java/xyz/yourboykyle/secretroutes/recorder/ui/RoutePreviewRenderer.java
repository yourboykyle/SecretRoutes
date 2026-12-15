package xyz.yourboykyle.secretroutes.recorder.ui;

import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;
import xyz.yourboykyle.secretroutes.config.SRMConfig;
import xyz.yourboykyle.secretroutes.dungeons.detection.Rotations;
import xyz.yourboykyle.secretroutes.dungeons.rendering.RenderTypes;
import xyz.yourboykyle.secretroutes.dungeons.rendering.RenderingBackend;
import xyz.yourboykyle.secretroutes.recorder.data.RoomRoutes;
import xyz.yourboykyle.secretroutes.recorder.data.RouteData;
import xyz.yourboykyle.secretroutes.recorder.data.RouteData.Recording;
import xyz.yourboykyle.secretroutes.recorder.data.RouteData.RouteEvent;
import xyz.yourboykyle.secretroutes.recorder.recording.RouteRecorder;
import xyz.yourboykyle.secretroutes.recorder.world.RecorderSecrets;

import java.awt.*;
import java.util.ArrayList;
import java.util.List;

public final class RoutePreviewRenderer {
    private RoutePreviewRenderer() {
    }

    public static boolean enabled() {
        return SRMConfig.get().recorderPreviewEnabled;
    }

    public static void toggle() {
        SRMConfig.get().recorderPreviewEnabled = !SRMConfig.get().recorderPreviewEnabled;
    }

    public static Scope scope() {
        return SRMConfig.get().recorderPreviewWholeRoute ? Scope.ALL : Scope.STEP;
    }

    public static void setScope(Scope s) {
        SRMConfig.get().recorderPreviewWholeRoute = (s == Scope.ALL);
    }

    public static void render() {
        SRMConfig cfg = SRMConfig.get();
        if (!cfg.recorderPreviewEnabled || RouteRecorder.activeRoom() == null) return;

        RecorderSecrets.render();

        RoomRoutes routes = RouteRecorder.routes();
        if (routes == null) return;

        Vec3 anchor = RouteRecorder.activeAnchor();
        Rotations rot = RouteRecorder.appliedRotation();
        int currentStep = RouteRecorder.currentStep();

        boolean renderAll = cfg.recorderPreviewWholeRoute || cfg.wholeRoute;
        if (renderAll) {
            for (int step : routes.stepNumbers()) {
                boolean isCurrent = (step == currentStep);
                routes.selectedOrDefault(step).ifPresent(rec ->
                        renderRecording(rec, anchor, rot, cfg, isCurrent, step == 0));
            }
        } else {
            routes.selectedOrDefault(currentStep).ifPresent(rec ->
                    renderRecording(rec, anchor, rot, cfg, true, true));
        }
    }

    private static void renderRecording(
            Recording rec, Vec3 anchor, Rotations rot, SRMConfig cfg, boolean isCurrent, boolean showStart
    ) {
        boolean throughWalls = cfg.renderLinesThroughWalls;

        List<Vector3d> pathPoints = new ArrayList<>();
        Vec3 last = null;
        for (RouteData.Frame f : rec.frames()) {
            Vec3 world = RoomRoutes.toWorld(anchor, rot, f.x(), f.y(), f.z());
            if (last == null || world.distanceTo(last) >= 1.5) {
                last = world;
                pathPoints.add(new Vector3d(world.x, world.y + 0.25, world.z));
            }
        }
        if (pathPoints.size() > 1) {
            RenderingBackend.addLinesFromPoints(pathPoints.toArray(new Vector3d[0]), cfg.lineColor, cfg.width, throughWalls);
        }
        if (showStart && !pathPoints.isEmpty()) {
            Vector3d start = pathPoints.getFirst();
            RenderingBackend.addWorldText(new RenderTypes.WorldText(
                    xyz.yourboykyle.secretroutes.recorder.data.RecordingUtil.text("Start", net.minecraft.ChatFormatting.GREEN),
                    new Vector3d(start.x, start.y + 0.6, start.z), true, cfg.startTextSize));
        }

        int pearlIdx = 0;
        for (RouteEvent ev : rec.events()) {
            Vec3 w = RoomRoutes.toWorld(anchor, rot, ev.pos().x, ev.pos().y, ev.pos().z);
            Vector3d pos = new Vector3d(Math.floor(w.x), Math.floor(w.y), Math.floor(w.z));
            switch (ev.type()) {
                case ETHERWARP -> drawBox(pos, isCurrent ? cfg.etherWarp : cfg.secondStepEtherWarp,
                        cfg.etherwarpBoxLineWidth, cfg.filledBoxAlpha, throughWalls);
                case MINE -> drawBox(pos, isCurrent ? cfg.mine : cfg.secondStepMine,
                        cfg.mineBoxLineWidth, cfg.filledBoxAlpha, throughWalls);
                case TNT -> drawBox(pos, isCurrent ? cfg.superbooms : cfg.secondStepSuperbooms,
                        cfg.superboomBoxLineWidth, cfg.filledBoxAlpha, throughWalls);
                case BONZO -> drawBox(pos, isCurrent ? cfg.bonzoStaff : cfg.secondStepBonzoStaff,
                        cfg.bonzoStaffBoxLineWidth, cfg.filledBoxAlpha, throughWalls);
                case SECRET -> {
                    Color c = switch (ev.data().toLowerCase()) {
                        case "item" -> isCurrent ? cfg.secretsItem : cfg.secondStepSecretsItem;
                        case "bat" -> isCurrent ? cfg.secretsBat : cfg.secondStepSecretsBat;
                        default -> isCurrent ? cfg.secretsInteract : cfg.secondStepSecretsInteract;
                    };
                    drawBox(pos, c, cfg.secretBoxLineWidth, cfg.filledBoxAlpha, throughWalls);
                    RenderingBackend.addWorldText(new RenderTypes.WorldText(
                            xyz.yourboykyle.secretroutes.recorder.data.RecordingUtil.text(ev.data(), net.minecraft.ChatFormatting.GREEN),
                            new Vector3d(pos.x + 0.5, pos.y + 1.2, pos.z + 0.5), true, 1.0f));
                }
                case PEARL -> {
                    pearlIdx++;
                    Color pColor = isCurrent ? cfg.enderpearls : cfg.secondStepEnderpearls;
                    Vector3d pBox = new Vector3d(w.x - 0.25, w.y, w.z - 0.25);
                    RenderingBackend.addFilledBox(new RenderTypes.FilledBox(pBox, withAlpha(pColor, cfg.filledBoxAlpha), 0.5f, 0.5f, throughWalls));
                    RenderingBackend.addOutlinedBox(new RenderTypes.OutlinedBox(pBox, pColor, 0.5f, 0.5f, cfg.enderpearlBoxLineWidth, throughWalls));
                    RenderingBackend.addWorldText(new RenderTypes.WorldText(
                            xyz.yourboykyle.secretroutes.recorder.data.RecordingUtil.text("Pearl " + pearlIdx, net.minecraft.ChatFormatting.AQUA),
                            new Vector3d(w.x, w.y + 0.8, w.z), true, 1.0f));
                }
                case HELD, PLACE -> {
                }
            }
        }
    }

    private static void drawBox(Vector3d pos, Color color, float lineWidth, float alpha, boolean throughWalls) {
        RenderingBackend.addFilledBox(new RenderTypes.FilledBox(pos, withAlpha(color, alpha), 1, 1, throughWalls));
        RenderingBackend.addOutlinedBox(new RenderTypes.OutlinedBox(pos, color, 1, 1, lineWidth, throughWalls));
    }

    private static Color withAlpha(Color c, float alpha) {
        int a = Math.clamp(Math.round(alpha * 255f), 0, 255);
        return new Color(c.getRed(), c.getGreen(), c.getBlue(), a);
    }

    public enum Scope {STEP, ALL}
}
