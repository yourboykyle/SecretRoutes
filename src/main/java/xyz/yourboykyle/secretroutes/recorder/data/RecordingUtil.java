package xyz.yourboykyle.secretroutes.recorder.data;

import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.entity.player.Player;

public final class RecordingUtil {
    private static final String PREFIX = "[SRM] ";

    private RecordingUtil() {
    }

    public static MutableComponent text(String text, ChatFormatting color) {
        return Component.literal(text).withStyle(color);
    }

    public static MutableComponent bold(String text, ChatFormatting color) {
        return Component.literal(text).withStyle(s -> s.withColor(color).withBold(true));
    }

    public static MutableComponent labeled(String label, String value) {
        return labeled(label, value, ChatFormatting.GRAY, ChatFormatting.WHITE);
    }

    public static MutableComponent labeled(String label, String value, ChatFormatting labelColor, ChatFormatting valueColor) {
        return Component.literal(label).withStyle(labelColor)
                .append(Component.literal(value).withStyle(valueColor));
    }

    public static MutableComponent format(String text, ChatFormatting color) {
        return Component.literal(PREFIX).withStyle(ChatFormatting.GOLD)
                .append(Component.literal(text).withStyle(color));
    }

    public static void info(Player p, String text) {
        send(p, text, ChatFormatting.GRAY);
    }

    public static void ok(Player p, String text) {
        send(p, text, ChatFormatting.GREEN);
    }

    public static void warn(Player p, String text) {
        send(p, text, ChatFormatting.YELLOW);
    }

    public static void err(Player p, String text) {
        send(p, text, ChatFormatting.RED);
    }

    public static void accent(Player p, String text) {
        send(p, text, ChatFormatting.AQUA);
    }

    public static void send(Player p, String text, ChatFormatting color) {
        if (p != null) {
            p.sendSystemMessage(format(text, color));
        }
    }

    public static void feedback(FabricClientCommandSource src, String text, ChatFormatting color) {
        if (src != null) {
            src.sendFeedback(format(text, color));
        }
    }

    public static void error(FabricClientCommandSource src, String text) {
        if (src != null) {
            src.sendError(format(text, ChatFormatting.RED));
        }
    }
}
