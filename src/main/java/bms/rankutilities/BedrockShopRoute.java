package bms.rankutilities;

import org.bukkit.entity.Player;

/** Bedrock container clicks may arrive as primary clicks regardless of mouse button. */
public final class BedrockShopRoute {
    public static String route(boolean previews, String action, Player player) {
        if ("owned".equals(action)) {
            try {
                Class<?> api = Class.forName("org.geysermc.floodgate.api.FloodgateApi");
                Object instance = api.getMethod("getInstance").invoke(null);
                if (Boolean.TRUE.equals(api.getMethod("isFloodgatePlayer", java.util.UUID.class)
                        .invoke(instance, player.getUniqueId()))) return "equip";
            } catch (ReflectiveOperationException ignored) {
                // Preserve the original route if Floodgate is unavailable.
            }
        }
        return ShopPreviews.route(previews, action);
    }
}
