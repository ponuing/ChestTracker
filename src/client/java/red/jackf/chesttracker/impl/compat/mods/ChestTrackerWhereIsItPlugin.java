package red.jackf.chesttracker.impl.compat.mods;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.level.block.Blocks;
import org.jetbrains.annotations.Nullable;
import red.jackf.chesttracker.api.memory.CommonKeys;
import red.jackf.chesttracker.api.providers.ProviderUtils;
import red.jackf.chesttracker.impl.gui.util.CTTitleOverrideDuck;
import red.jackf.chesttracker.impl.memory.MemoryBankAccessImpl;
import red.jackf.whereisit.api.SearchRequest;
import red.jackf.whereisit.client.api.WhereIsItClientPlugin;
import red.jackf.whereisit.client.api.events.OnResultsCleared;
import red.jackf.whereisit.client.api.events.SearchInvoker;
import red.jackf.whereisit.client.render.CurrentGradientHolder;
import red.jackf.whereisit.client.render.Rendering;

public class ChestTrackerWhereIsItPlugin implements WhereIsItClientPlugin {
    public static void findItem(Identifier key, @Nullable Screen parent, SearchRequest request) {
        var client = Minecraft.getInstance();
        var player = client.player;
        if (player == null) return;

        if (CommonKeys.QUICK_SHULKERS.equals(key)) {
            if (player.containerMenu != player.inventoryMenu) player.closeContainer();
            client.gui.setScreen(new InventoryScreen(player));
            if (client.gui.screen() instanceof CreativeModeInventoryScreen creative && !creative.isInventoryOpen()) {
                CreativeModeTabs.allTabs().stream()
                        .filter(tab -> tab.getType() == CreativeModeTab.Type.INVENTORY)
                        .findFirst().ifPresent(creative::selectTab);
            }
        } else if (CommonKeys.ENDER_CHEST_KEY.equals(key)) {
            // Reuse a still-open chest: requesting its slot again can toggle it closed.
            if (parent instanceof AbstractContainerScreen<?> container && container.getMenu() == player.containerMenu
                    && QuickShulkerIntegration.matchesMenu(Blocks.ENDER_CHEST, container.getMenu(),
                            ((CTTitleOverrideDuck) container).chesttracker$getOriginalTitle())) {
                client.gui.setScreen(parent);
            } else if (!QuickShulkerIntegration.openEnderChest(player)) {
                SearchInvoker.doSearch(request);
                return;
            }
        } else {
            SearchInvoker.doSearch(request);
            return;
        }

        // A world search can auto-close the destination GUI when results arrive.
        Rendering.clearResults();
        OnResultsCleared.EVENT.invoker().onResultsCleared();
        Rendering.setLastRequest(request);
        Rendering.resetSearchTime();
        CurrentGradientHolder.refreshColourScheme();
    }

    @Override
    public void load() {
        // add our memories as a handler for where is it
        SearchInvoker.EVENT.register((request, resultConsumer) -> {
            var currentKey = ProviderUtils.getPlayersCurrentKey();
            if (currentKey.isEmpty())
                return false;

            var bank = MemoryBankAccessImpl.INSTANCE.getLoadedInternal();
            if (bank.isEmpty())
                return false;

            var results = bank.get().doSearch(currentKey.get(), request);
            if (!results.isEmpty())
                resultConsumer.accept(results);
            return true;
        });
    }
}
