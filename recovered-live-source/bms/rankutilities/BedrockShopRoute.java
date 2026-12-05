/*
 * Decompiled with CFR 0.152.
 */
package bms.rankutilities;

import bms.rankutilities.ShopPreviews;
import java.util.UUID;
import org.bukkit.entity.Player;

public final class BedrockShopRoute {
    public static String route(boolean bl, String string, Player player) {
        if ("owned".equals(string)) {
            try {
                Class<?> clazz = Class.forName("org.geysermc.floodgate.api.FloodgateApi");
                Object object = clazz.getMethod("getInstance", new Class[0]).invoke(null, new Object[0]);
                if (Boolean.TRUE.equals(clazz.getMethod("isFloodgatePlayer", UUID.class).invoke(object, player.getUniqueId()))) {
                    return "equip";
                }
            }
            catch (ReflectiveOperationException reflectiveOperationException) {
                // empty catch block
            }
        }
        return ShopPreviews.route(bl, string);
    }
}

