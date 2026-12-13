package red.jackf.chesttracker.impl.storage;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.minecraft.SharedConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.core.HolderLookup;
import net.minecraft.network.chat.Component;
import org.apache.logging.log4j.Logger;
import red.jackf.chesttracker.impl.ChestTracker;
import red.jackf.chesttracker.impl.config.ChestTrackerConfig;
import red.jackf.chesttracker.impl.memory.MemoryBankAccessImpl;
import red.jackf.chesttracker.impl.memory.MemoryBankImpl;
import red.jackf.chesttracker.impl.memory.metadata.Metadata;
import red.jackf.chesttracker.impl.storage.backend.Backend;

import java.util.Collection;
import java.util.Optional;

public class Storage {

    //////////////
    // INTERNAL //
    //////////////

    private static final Logger LOGGER = ChestTracker.getLogger("Storage");
    public static Backend backend;

    private static final int AUTOSAVE_INTERVAL_TICKS = 5 * 60 * SharedConstants.TICKS_PER_SECOND;
    private static int ticksSinceSave = 0;

    public static void setBackend(Backend backend) {
        Storage.backend = backend;
    }

    public static void setup() {
        ChestTrackerConfig.INSTANCE.instance().storage.storageBackend.load();

        // storage saving hooks

        // on pause
        ScreenEvents.AFTER_INIT.register((client, screen, scaledWidth, scaledHeight) -> {
            if (screen instanceof PauseScreen) MemoryBankAccessImpl.INSTANCE.save();
        });

        // periodically, so a crash doesn't lose everything since the last pause. Saving a large bank takes long enough
        // to be felt, so only when there's something new
        ClientTickEvents.END_LEVEL_TICK.register(level -> {
            if (++ticksSinceSave < AUTOSAVE_INTERVAL_TICKS) return;
            if (MemoryBankAccessImpl.INSTANCE.getLoadedInternal().map(MemoryBankImpl::hasUnsavedChanges).orElse(false))
                MemoryBankAccessImpl.INSTANCE.save();
        });
    }

    /////////
    // API //
    /////////

    public static Optional<Metadata> loadMetadata(String id) {
        Optional<MemoryBankImpl> existing = MemoryBankAccessImpl.INSTANCE.getLoadedInternal();
        if (existing.isPresent() && id.equals(existing.get().getId()))
            return Optional.of(existing.get().getMetadata().deepCopy());
        LOGGER.debug("Loading {} metadata using {}", id, backend.getClass().getSimpleName());
        return backend.loadMetadata(id);
    }

    public static Collection<String> getAllIds() {
        return backend.getAllIds();
    }

    public static boolean exists(String id) {
        return backend.exists(id);
    }

    public static void delete(String id) {
        backend.delete(id);
    }

    public static Component getBackendLabel(String memoryBankId) {
        return backend.getDescriptionLabel(memoryBankId);
    }

    public static Optional<MemoryBankImpl> load(String id) {
        Optional<MemoryBankImpl> existing = MemoryBankAccessImpl.INSTANCE.getLoadedInternal();
        if (existing.isPresent() && id.equals(existing.get().getId()))
            return existing;

        var level = Minecraft.getInstance().level;
        var connection = Minecraft.getInstance().getConnection();
        HolderLookup.Provider registries = null;

        if (connection != null) {
            registries = connection.registryAccess();
        } else if (level != null) {
            registries = level.registryAccess();
        }

        LOGGER.debug("Loading {} using {}", id, backend.getClass().getSimpleName());
        var loaded = backend.load(id, registries);
        if (loaded == null) return Optional.empty();
        loaded.setId(id);
        return Optional.of(loaded);
    }

    public static void save(MemoryBankImpl bank) {
        if (bank == null) {
            LOGGER.warn("Tried to save null Memory Bank");
            return;
        }

        var level = Minecraft.getInstance().level;
        var connection = Minecraft.getInstance().getConnection();
        HolderLookup.Provider registries = null;

        if (connection != null) {
            registries = connection.registryAccess();
        } else if (level != null) {
            registries = level.registryAccess();
        }

        ticksSinceSave = 0;
        bank.markSaved();
        bank.getMetadata().updateModified();
        backend.save(bank, registries);
    }

    public static boolean saveMetadata(String id, Metadata metadata) {
        Optional<MemoryBankImpl> existing = MemoryBankAccessImpl.INSTANCE.getLoadedInternal();
        if (existing.isPresent() && id.equals(existing.get().getId())) {
            existing.get().setMetadata(metadata);
            save(existing.get());
            return true;
        }

        metadata.updateModified();
        return backend.saveMetadata(id, metadata);
    }
}
