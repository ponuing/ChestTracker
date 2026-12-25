package red.jackf.chesttracker.impl.compat.mods;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ShulkerBoxMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import org.jetbrains.annotations.Nullable;
import red.jackf.chesttracker.api.memory.CommonKeys;
import red.jackf.chesttracker.api.providers.MemoryBuilder;
import red.jackf.chesttracker.api.providers.MemoryLocation;
import red.jackf.chesttracker.api.providers.context.ScreenCloseContext;
import red.jackf.chesttracker.api.providers.context.ScreenOpenContext;
import red.jackf.chesttracker.impl.memory.MemoryBankAccessImpl;
import red.jackf.chesttracker.impl.memory.MemoryBankImpl;
import red.jackf.chesttracker.mixins.compat.quickshulker.ClientUtilInvoker;

import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.TimeUnit;

public final class QuickShulkerIntegration {
    private static final Identifier OPEN_PACKET = Identifier.fromNamespaceAndPath("quickshulker", "open_shulker_packet");
    private record Request(MemoryBankImpl bank, Block block, long sentAt) {}

    // Screens can be initialized again after resizing or returning from Chest Tracker.
    private static final Map<AbstractContainerScreen<?>, Request> opened = new WeakHashMap<>();
    private static @Nullable Request pending;

    private QuickShulkerIntegration() {}

    public static void setup() {
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            pending = null;
            opened.clear();
        });
        if (FabricLoader.getInstance().isModLoaded("quickshulker")) {
            UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
                if (level instanceof ClientLevel) pending = null;
                return InteractionResult.PASS;
            });
        }
    }

    public static boolean openEnderChest(LocalPlayer player) {
        if (player.isSpectator() || !FabricLoader.getInstance().isModLoaded("quickshulker")
                || !ClientPlayNetworking.canSend(OPEN_PACKET)) return false;

        var menu = serverMenu(player);
        Slot slot = findEnderChest(menu, player.getInventory());
        if (slot == null && menu != player.inventoryMenu) {
            // Container menus usually omit the offhand. Switch to the matching server menu first.
            slot = findEnderChest(player.inventoryMenu, player.getInventory());
            if (slot != null) player.closeContainer();
        }
        return slot != null && ClientUtilInvoker.chesttracker$checkAndSend(slot.getItem(), slot.index);
    }

    static @Nullable Slot findEnderChest(AbstractContainerMenu menu, Inventory inventory) {
        for (Slot slot : menu.slots) {
            if (slot.container == inventory && slot.getItem().is(Items.ENDER_CHEST)) return slot;
        }
        return null;
    }

    private static AbstractContainerMenu serverMenu(LocalPlayer player) {
        // Creative uses a client-only item picker, but the server sees the inventory menu.
        return player.containerMenu instanceof CreativeModeInventoryScreen.ItemPickerMenu
                ? player.inventoryMenu : player.containerMenu;
    }

    public static void onRequest(int menuSlot) {
        pending = null;
        var player = Minecraft.getInstance().player;
        if (player == null) return;
        var menu = serverMenu(player);
        if (menuSlot < 0 || menuSlot >= menu.slots.size()) return;
        var slot = menu.slots.get(menuSlot);
        if (slot.container != player.getInventory()) return;
        request(slot.getItem());
    }

    public static void onHandUse(ItemStack stack) {
        var client = Minecraft.getInstance();
        if (!client.isSameThread() || client.player == null) return;
        if (stack == client.player.getMainHandItem() || stack == client.player.getOffhandItem()) request(stack);
    }

    private static void request(ItemStack stack) {
        pending = null;
        Block block = Block.byItem(stack.getItem());
        if (block != Blocks.ENDER_CHEST && !(block instanceof ShulkerBoxBlock)) return;
        MemoryBankAccessImpl.INSTANCE.getLoadedInternal().ifPresent(bank ->
                pending = new Request(bank, block, System.nanoTime()));
    }

    public static boolean onOpen(ScreenOpenContext context) {
        var screen = context.getScreen();
        Request source = opened.get(screen);
        if (source == null) {
            Request request = pending;
            pending = null;
            if (request == null || System.nanoTime() - request.sentAt > TimeUnit.SECONDS.toNanos(5)) return false;
            if (request.bank != MemoryBankAccessImpl.INSTANCE.getLoadedInternal().orElse(null)) return false;
            if (!matchesMenu(request.block, screen.getMenu(), screen.getTitle())) return false;
            source = request;
            opened.put(screen, source);
        }
        if (source.block == Blocks.ENDER_CHEST)
            context.setMemoryLocation(MemoryLocation.override(CommonKeys.ENDER_CHEST_KEY, BlockPos.ZERO));
        return true;
    }

    static boolean matchesMenu(Block block, AbstractContainerMenu menu, Component title) {
        if (block == Blocks.ENDER_CHEST)
            return menu instanceof ChestMenu chest && chest.getRowCount() == 3
                    && title.equals(Component.translatable("container.enderchest"));
        return block instanceof ShulkerBoxBlock && menu instanceof ShulkerBoxMenu;
    }

    public static boolean onClose(ScreenCloseContext context) {
        Request source = opened.get(context.getScreen());
        if (source == null) return false;
        // A portable box is already counted by the inventory, never as a world container.
        if (source.block != Blocks.ENDER_CHEST) return true;
        if (source.bank != MemoryBankAccessImpl.INSTANCE.getLoadedInternal().orElse(null)) return true;
        if (!source.bank.getMetadata().getFilteringSettings().rememberEnderChests) return true;
        var memory = MemoryBuilder.create(context.getItemsWithEmpty())
                .inContainer(Blocks.ENDER_CHEST)
                .build();
        source.bank.addMemory(CommonKeys.ENDER_CHEST_KEY, BlockPos.ZERO, memory);
        return true;
    }
}
