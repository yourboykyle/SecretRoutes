package xyz.yourboykyle.secretroutes.recorder.ui;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import xyz.yourboykyle.secretroutes.recorder.data.RecordingUtil;
import xyz.yourboykyle.secretroutes.recorder.data.RoomRoutes;
import xyz.yourboykyle.secretroutes.recorder.data.RouteData;
import xyz.yourboykyle.secretroutes.recorder.data.RouteData.Recording;
import xyz.yourboykyle.secretroutes.recorder.data.RouteStorage;
import xyz.yourboykyle.secretroutes.recorder.recording.DungeonRouteTools;
import xyz.yourboykyle.secretroutes.recorder.recording.RouteRecorder;
import xyz.yourboykyle.secretroutes.recorder.relpay.ReplayController;
import xyz.yourboykyle.secretroutes.recorder.relpay.ReplayManager;

import java.util.List;

public class RecordingScreen extends Screen {
    private static final int STEP_ROW_H = 20, REC_ROW_H = 28;
    private static final long DOUBLE_CLICK_MS = 500L;

    private final Screen parent;
    private EditBox profileInput, tagInput;
    private int selectedStep, stepScroll, recScroll;
    private Recording selectedRecording;
    private long lastClickedRecId = -1L;
    private long lastClickedRecMs;
    private ReplayController.Mode replayMode = ReplayController.Mode.MAIN;
    private int leftX, rightX, colWidth, listTop, listHeight;

    public RecordingScreen(Screen parent) {
        super(Component.literal("SRM Route Recorder"));
        this.parent = parent;
        this.selectedStep = Math.max(0, RouteRecorder.currentStep());
    }

    @Override
    protected void init() {
        leftX = 12;
        colWidth = Math.max(130, (width - 36) / 2);
        rightX = leftX + colWidth + 12;
        listTop = 52;
        listHeight = Math.max(64, height - listTop - 94);

        RoomRoutes m = RouteRecorder.routes();
        String curProfile = m != null ? m.activeProfile() : RouteData.DEFAULT_PROFILE;

        int profBtnW = Math.min(96, colWidth / 2), addBtnW = 54;
        int inputW = Math.max(36, colWidth - profBtnW - addBtnW - 6);

        addRenderableWidget(Button.builder(Component.literal("Prof: " + curProfile), b -> {
            if (m == null || m.profiles().isEmpty()) return;
            List<String> profs = m.profiles();
            m.setActiveProfile(profs.get((profs.indexOf(m.activeProfile()) + 1) % profs.size()));
            selectedRecording = null;
            recScroll = 0;
            rebuildWidgets();
        }).bounds(leftX, 28, profBtnW, 18).build());

        profileInput = new EditBox(font, leftX + profBtnW + 3, 28, inputW, 18, Component.literal("Profile"));
        profileInput.setHint(Component.literal("profile..."));
        profileInput.setMaxLength(20);
        addRenderableWidget(profileInput);

        addRenderableWidget(Button.builder(Component.literal("+ Prof"), b -> {
            if (m == null || profileInput == null || profileInput.getValue().isBlank()) return;
            String created = RouteStorage.normalizeProfile(profileInput.getValue());
            m.ensureProfile(created);
            m.setActiveProfile(created);
            profileInput.setValue("");
            selectedRecording = null;
            recScroll = 0;
            rebuildWidgets();
        }).bounds(leftX + profBtnW + inputW + 6, 28, addBtnW, 18).build());

        addRenderableWidget(Button.builder(Component.literal("-"), b -> changeStep(selectedStep - 1))
                .bounds(rightX, 28, 18, 18).build());
        addRenderableWidget(Button.builder(Component.literal("+"), b -> changeStep(selectedStep + 1))
                .bounds(rightX + 74, 28, 18, 18).build());

        int modeBtnW = Math.max(66, colWidth - 98);
        addRenderableWidget(Button.builder(Component.literal(replayMode.label), b -> {
            replayMode = replayMode.toggle();
            b.setMessage(Component.literal(replayMode.label));
        }).bounds(rightX + 96, 28, modeBtnW, 18).build());

        syncSelectedRecording();

        int tagY = height - 82, clearW = 46, saveW = 56;
        int tagW = Math.max(50, colWidth - clearW - saveW - 6);
        tagInput = new EditBox(font, rightX, tagY, tagW, 18, Component.literal("Tags"));
        tagInput.setHint(Component.literal("tags a, b..."));
        tagInput.setMaxLength(80);
        if (selectedRecording != null) tagInput.setValue(String.join(", ", selectedRecording.tags()));
        addRenderableWidget(tagInput);

        addRenderableWidget(Button.builder(Component.literal("Save Tag"), b -> {
            if (m == null || selectedRecording == null || tagInput == null) return;
            m.setTags(selectedStep, selectedRecording.id(), List.of(tagInput.getValue().split(",")));
            syncSelectedRecording();
        }).bounds(rightX + tagW + 3, tagY, saveW, 18).build());

        addRenderableWidget(Button.builder(Component.literal("Clear"), b -> {
            if (m == null || selectedRecording == null) return;
            m.setTags(selectedStep, selectedRecording.id(), List.of());
            if (tagInput != null) tagInput.setValue("");
            syncSelectedRecording();
        }).bounds(rightX + tagW + saveW + 6, tagY, clearW, 18).build());

        int actY = height - 58, actW = Math.max(40, (colWidth - 6) / 3);
        addRenderableWidget(Button.builder(Component.literal("Set Def"), b -> {
            if (m == null || selectedRecording == null) return;
            m.setSelected(selectedStep, selectedRecording.id());
            if (minecraft != null && minecraft.player != null) {
                RecordingUtil.ok(minecraft.player, "default step " + selectedStep + " #" + selectedRecording.id());
            }
        }).bounds(rightX, actY, actW, 20).build());

        addRenderableWidget(Button.builder(Component.literal("Delete"), b -> {
            if (m == null || selectedRecording == null) return;
            long delId = selectedRecording.id();
            m.remove(selectedStep, delId);
            selectedRecording = null;
            syncSelectedRecording();
            if (minecraft != null && minecraft.player != null) RecordingUtil.err(minecraft.player, "deleted #" + delId);
        }).bounds(rightX + actW + 3, actY, actW, 20).build());

        addRenderableWidget(Button.builder(Component.literal("Replay"), b -> {
            if (m == null) return;
            launchReplay(m, selectedStep, selectedRecording, replayMode, true);
            onClose();
        }).bounds(rightX + (actW + 3) * 2, actY, Math.max(40, colWidth - (actW + 3) * 2), 20).build());

        addRenderableWidget(Button.builder(Component.literal("Close"), b -> onClose())
                .bounds(width / 2 - 40, height - 28, 80, 20).build());
    }

    private void launchReplay(RoomRoutes m, int step, Recording directRec, ReplayController.Mode mode, boolean notify) {
        if (minecraft == null || minecraft.player == null) return;
        var server = minecraft.getSingleplayerServer();
        var uuid = minecraft.player.getUUID();
        if (server != null) {
            server.execute(() -> {
                var sp = server.getPlayerList().getPlayer(uuid);
                if (sp == null) return;
                switch (mode) {
                    case GHOST_ROUTE -> ReplayManager.startFullRoute(
                            sp, m, RouteRecorder.activeAnchor(), RouteRecorder.appliedRotation(), mode, step, directRec);
                    case GHOST -> {
                        Recording rec = directRec != null ? directRec : m.selectedOrDefault(step).orElse(null);
                        if (rec != null) {
                            ReplayManager.startGhost(sp, rec, RouteRecorder.activeAnchor(), RouteRecorder.appliedRotation());
                        }
                    }
                    case MAIN -> {
                        ReplayManager.startStepChain(
                                sp, m, step, directRec, RouteRecorder.activeAnchor(), RouteRecorder.appliedRotation(), mode);
                        DungeonRouteTools.giveReplayInventory(sp);
                    }
                }
            });
        }
        if (notify) {
            RecordingUtil.accent(minecraft.player,
                    mode == ReplayController.Mode.GHOST_ROUTE ? "ghost replay full route" : "replay step " + step);
        }
    }

    private void changeStep(int newStep) {
        selectedStep = Math.max(0, newStep);
        selectedRecording = null;
        lastClickedRecId = -1L;
        lastClickedRecMs = 0L;
        recScroll = 0;
        if (minecraft != null && minecraft.player != null) RouteRecorder.setStep(minecraft.player, selectedStep);
        syncSelectedRecording();
        if (tagInput != null)
            tagInput.setValue(selectedRecording != null ? String.join(", ", selectedRecording.tags()) : "");
    }

    private void syncSelectedRecording() {
        RoomRoutes m = RouteRecorder.routes();
        if (m == null) {
            selectedRecording = null;
        } else {
            var list = m.recordingsFor(selectedStep);
            if (list.isEmpty()) {
                selectedRecording = null;
            } else if (selectedRecording == null) {
                selectedRecording = m.selectedOrDefault(selectedStep).orElse(null);
            } else {
                long id = selectedRecording.id();
                selectedRecording = list.stream().filter(r -> r.id() == id).findFirst()
                        .orElseGet(() -> m.selectedOrDefault(selectedStep).orElse(null));
            }
        }
        if (tagInput != null) {
            tagInput.setValue(selectedRecording != null ? String.join(", ", selectedRecording.tags()) : "");
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        int delta = scrollY > 0 ? -1 : (scrollY < 0 ? 1 : 0);
        if (delta != 0 && mouseY >= listTop && mouseY <= listTop + listHeight) {
            if (mouseX >= leftX && mouseX <= leftX + colWidth) {
                stepScroll = Math.max(0, stepScroll + delta);
                return true;
            }
            if (mouseX >= rightX && mouseX <= rightX + colWidth) {
                recScroll = Math.max(0, recScroll + delta);
                return true;
            }
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        double mx = event.x(), my = event.y();
        RoomRoutes m = RouteRecorder.routes();
        if (m != null && my >= listTop && my <= listTop + listHeight) {
            if (mx >= leftX && mx <= leftX + colWidth) {
                List<Integer> steps = m.stepNumbers();
                int idx = stepScroll + (int) ((my - listTop) / STEP_ROW_H);
                if (idx >= 0 && idx < steps.size()) {
                    changeStep(steps.get(idx));
                    return true;
                }
            }
            if (mx >= rightX && mx <= rightX + colWidth) {
                List<Recording> recs = m.recordingsFor(selectedStep);
                int idx = recScroll + (int) ((my - listTop) / REC_ROW_H);
                if (idx >= 0 && idx < recs.size()) {
                    Recording clicked = recs.get(idx);
                    selectedRecording = clicked;
                    if (tagInput != null) tagInput.setValue(String.join(", ", clicked.tags()));

                    if (event.button() == InputConstants.MOUSE_BUTTON_RIGHT) {
                        lastClickedRecId = -1L;
                        m.setSelected(selectedStep, clicked.id());
                        if (minecraft != null && minecraft.player != null) {
                            RecordingUtil.ok(minecraft.player, "default step " + selectedStep + " #" + clicked.id());
                        }
                    } else if (event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
                        long now = System.currentTimeMillis();
                        boolean isDouble = clicked.id() == lastClickedRecId
                                && (doubleClick || now - lastClickedRecMs <= DOUBLE_CLICK_MS);
                        if (isDouble) {
                            lastClickedRecId = -1L;
                            launchReplay(m, selectedStep, clicked, replayMode, false);
                            onClose();
                        } else {
                            lastClickedRecId = clicked.id();
                            lastClickedRecMs = now;
                        }
                    }
                    return true;
                }
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        g.fill(0, 0, width, height, 0xCC0D1017);

        String roomName = RouteRecorder.activeRoom();
        g.centeredText(font, RecordingUtil.bold("SRM Route Recorder", net.minecraft.ChatFormatting.WHITE), width / 2, 6, 0xFFFFFFFF);
        g.centeredText(font, RecordingUtil.labeled("Room: ", roomName != null ? roomName : "None"), width / 2, 17, 0xFFFFFFFF);
        g.text(font, RecordingUtil.text("Step " + selectedStep, net.minecraft.ChatFormatting.AQUA), rightX + 23, 33, 0xFFFFFFFF);

        g.fill(leftX, listTop, leftX + colWidth, listTop + listHeight, 0x88141923);
        g.outline(leftX, listTop, colWidth, listHeight, 0xFF334155);
        g.fill(rightX, listTop, rightX + colWidth, listTop + listHeight, 0x88141923);
        g.outline(rightX, listTop, colWidth, listHeight, 0xFF334155);

        RoomRoutes m = RouteRecorder.routes();
        if (roomName == null || m == null) {
            g.centeredText(font, RecordingUtil.text("Load a room first (/srr load <room>)", net.minecraft.ChatFormatting.RED),
                    width / 2, listTop + listHeight / 2, 0xFFFFFFFF);
        } else {
            renderStepList(g, m, mouseX, mouseY);
            renderRecordingList(g, m, mouseX, mouseY);
            Component summary = selectedRecording != null
                    ? RecordingUtil.labeled("#" + selectedRecording.id() + " ", "(" + selectedRecording.durationSeconds() + "s)",
                    net.minecraft.ChatFormatting.GREEN, net.minecraft.ChatFormatting.GRAY)
                    : RecordingUtil.text("Step " + selectedStep + " empty", net.minecraft.ChatFormatting.GRAY);
            g.text(font, summary, leftX, height - 54, 0xFFFFFFFF);
        }

        super.extractRenderState(g, mouseX, mouseY, partialTick);
    }

    private void renderStepList(GuiGraphicsExtractor g, RoomRoutes m, int mouseX, int mouseY) {
        List<Integer> steps = m.stepNumbers();
        stepScroll = Math.min(stepScroll, Math.max(0, steps.size() - (listHeight / STEP_ROW_H)));

        g.enableScissor(leftX + 1, listTop + 1, leftX + colWidth - 1, listTop + listHeight - 1);
        for (int i = stepScroll; i < steps.size(); i++) {
            int s = steps.get(i);
            int y0 = listTop + 2 + (i - stepScroll) * STEP_ROW_H;
            if (y0 > listTop + listHeight) break;
            boolean hov = mouseX >= leftX && mouseX <= leftX + colWidth && mouseY >= y0 && mouseY < y0 + STEP_ROW_H - 1;
            if (s == selectedStep) g.fill(leftX + 2, y0, leftX + colWidth - 2, y0 + STEP_ROW_H - 2, 0x664A90E2);
            else if (hov) g.fill(leftX + 2, y0, leftX + colWidth - 2, y0 + STEP_ROW_H - 2, 0x33FFFFFF);
            g.text(font, RecordingUtil.labeled("Step " + s + " ", "(" + m.recordingsFor(s).size() + ")",
                    net.minecraft.ChatFormatting.WHITE, net.minecraft.ChatFormatting.GRAY), leftX + 6, y0 + 5, 0xFFFFFFFF);
        }
        g.disableScissor();
    }

    private void renderRecordingList(GuiGraphicsExtractor g, RoomRoutes m, int mouseX, int mouseY) {
        List<Recording> recs = m.recordingsFor(selectedStep);
        recScroll = Math.min(recScroll, Math.max(0, recs.size() - (listHeight / REC_ROW_H)));
        long effectiveId = m.selectedOrDefault(selectedStep).map(Recording::id).orElse(-1L);

        g.enableScissor(rightX + 1, listTop + 1, rightX + colWidth - 1, listTop + listHeight - 1);
        if (recs.isEmpty()) {
            g.centeredText(font, RecordingUtil.text("No recordings on step " + selectedStep, net.minecraft.ChatFormatting.GRAY),
                    rightX + colWidth / 2, listTop + 14, 0xFFAAAAAA);
        } else {
            for (int i = recScroll; i < recs.size(); i++) {
                Recording r = recs.get(i);
                int y0 = listTop + 2 + (i - recScroll) * REC_ROW_H;
                if (y0 > listTop + listHeight) break;
                boolean picked = selectedRecording != null && selectedRecording.id() == r.id();
                boolean hov = mouseX >= rightX && mouseX <= rightX + colWidth && mouseY >= y0 && mouseY < y0 + REC_ROW_H - 1;
                if (picked) g.fill(rightX + 2, y0, rightX + colWidth - 2, y0 + REC_ROW_H - 2, 0x6634C759);
                else if (hov) g.fill(rightX + 2, y0, rightX + colWidth - 2, y0 + REC_ROW_H - 2, 0x33FFFFFF);

                var line = m.isExplicitlySelected(selectedStep, r.id())
                        ? RecordingUtil.text("[CHOSEN] ", net.minecraft.ChatFormatting.GREEN)
                        : (r.id() == effectiveId ? RecordingUtil.text("[LATEST] ", net.minecraft.ChatFormatting.YELLOW) : Component.empty());
                line.append(RecordingUtil.text("#" + r.id() + " ", net.minecraft.ChatFormatting.WHITE))
                        .append(RecordingUtil.text("(" + r.durationSeconds() + "s)", net.minecraft.ChatFormatting.GRAY));
                if (!r.tags().isEmpty()) {
                    line.append(RecordingUtil.text(" [" + String.join(", ", r.tags()) + "]", net.minecraft.ChatFormatting.LIGHT_PURPLE));
                }
                g.text(font, line, rightX + 6, y0 + 3, 0xFFFFFFFF);
                g.text(font, RecordingUtil.text("ev=" + r.events().size() + "  blk=" + r.blockDeltas().size(),
                        net.minecraft.ChatFormatting.GRAY), rightX + 6, y0 + 14, 0xFFCCCCCC);
            }
        }
        g.disableScissor();
    }

    @Override
    public void onClose() {
        if (minecraft != null) minecraft.gui.setScreen(parent);
    }
}
