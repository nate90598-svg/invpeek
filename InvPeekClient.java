package invpeek;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import org.lwjgl.glfw.GLFW;

import java.util.*;

public class InvPeekClient implements ClientModInitializer {
    // Items each player has been seen holding, keyed by item + potion type.
    private final Map<UUID, Map<String, ItemStack>> seen = new HashMap<>();
    private boolean enabled;

    private static final Set<Item> WANTED = Set.of(
            Items.BOW, Items.CROSSBOW, Items.TRIDENT, Items.MACE,
            Items.OBSIDIAN, Items.STONE_BRICK_WALL, Items.BEACON, Items.SEA_LANTERN,
            Items.NETHER_STAR, Items.CLOCK, Items.ENDER_PEARL, Items.WIND_CHARGE,
            Items.CHORUS_FRUIT, Items.BLUE_ICE, Items.SPECTRAL_ARROW);

    @Override
    public void onInitializeClient() {
        KeyMapping key = KeyBindingHelper.registerKeyBinding(new KeyMapping(
                "key.invpeek.toggle", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_6, KeyMapping.Category.MISC));

        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            while (key.consumeClick()) {
                enabled = !enabled;
                if (mc.player != null) {
                    mc.player.displayClientMessage(Component.literal("InvPeek " + (enabled ? "ON" : "OFF")), true);
                }
            }
            if (mc.level == null) return;
            for (Player player : mc.level.players()) {
                if (player == mc.player) continue;
                if (!player.isAlive()) {
                    seen.remove(player.getUUID());
                    continue;
                }
                remember(player, player.getMainHandItem());
                remember(player, player.getOffhandItem());
            }
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, mc) -> seen.clear());
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("invpeek", "hud"), this::draw);
    }

    private void remember(Player player, ItemStack stack) {
        if (stack.isEmpty() || !wanted(stack)) return;
        PotionContents potion = stack.get(DataComponents.POTION_CONTENTS);
        String id = stack.getItem().toString()
                + (potion == null ? "" : potion.potion().map(h -> h.getRegisteredName()).orElse("custom"));
        seen.computeIfAbsent(player.getUUID(), u -> new LinkedHashMap<>()).put(id, stack.copy());
    }

    private static boolean wanted(ItemStack stack) {
        Item item = stack.getItem();
        String name = item.toString();
        // "_axe" also matches every pickaxe.
        if (name.endsWith("_sword") || name.endsWith("_axe") || name.endsWith("_spear") || WANTED.contains(item)) {
            return true;
        }
        // Renamed or custom items from a server.
        if (stack.has(DataComponents.CUSTOM_NAME) || stack.has(DataComponents.CUSTOM_DATA)) return true;

        PotionContents potion = stack.get(DataComponents.POTION_CONTENTS);
        if (potion == null) return false;
        if (potion.is(Potions.WEAVING) || potion.is(Potions.INVISIBILITY) || potion.is(Potions.LONG_INVISIBILITY)
                || potion.is(Potions.TURTLE_MASTER) || potion.is(Potions.LONG_TURTLE_MASTER)
                || potion.is(Potions.STRONG_TURTLE_MASTER) || potion.is(Potions.STRONG_SWIFTNESS)) {
            return true;
        }
        return item == Items.SPLASH_POTION
                && (potion.is(Potions.HEALING) || potion.is(Potions.STRONG_HEALING));
    }

    private void draw(GuiGraphics graphics, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        if (!enabled || mc.level == null || mc.player == null) return;
        Camera camera = mc.gameRenderer.getMainCamera();
        Vec3 forward = new Vec3(camera.rotation().transform(new Vector3f(0, 0, -1)));
        float partial = delta.getGameTimeDeltaPartialTick(true);

        for (Player player : mc.level.players()) {
            Map<String, ItemStack> items = seen.get(player.getUUID());
            if (items == null || player == mc.player || player.isInvisible()
                    || !mc.player.hasLineOfSight(player)) continue;
            Vec3 pos = player.getPosition(partial).add(0, player.getBbHeight() + 0.8, 0);
            if (pos.subtract(camera.position()).dot(forward) <= 0) continue; // behind you
            Vec3 screen = mc.gameRenderer.projectPointToScreen(pos);
            int x = (int) ((screen.x * 0.5 + 0.5) * graphics.guiWidth());
            int y = (int) ((0.5 - screen.y * 0.5) * graphics.guiHeight());

            List<ItemStack> list = new ArrayList<>(items.values());
            int perRow = 9;
            int rows = (list.size() + perRow - 1) / perRow;
            for (int i = 0; i < list.size(); i++) {
                int row = i / perRow;
                int inRow = Math.min(perRow, list.size() - row * perRow);
                int ix = x - inRow * 9 + (i % perRow) * 18;
                int iy = y - (rows - row) * 18;
                graphics.fill(ix, iy, ix + 17, iy + 17, 0x80000000);
                graphics.renderItem(list.get(i), ix, iy);
            }
        }
    }
}
