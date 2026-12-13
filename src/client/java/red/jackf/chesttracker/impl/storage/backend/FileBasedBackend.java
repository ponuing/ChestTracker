package red.jackf.chesttracker.impl.storage.backend;

import com.google.gson.JsonElement;
import com.mojang.serialization.JsonOps;
import net.minecraft.util.Util;
import net.minecraft.network.chat.Component;
import org.apache.commons.io.FileUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import red.jackf.chesttracker.impl.ChestTracker;
import red.jackf.chesttracker.impl.memory.metadata.Metadata;
import red.jackf.chesttracker.impl.storage.GlobalMemoryBankDefaults;
import red.jackf.chesttracker.impl.util.Constants;
import red.jackf.chesttracker.impl.util.FileUtil;
import red.jackf.chesttracker.impl.util.SafeFiles;
import red.jackf.chesttracker.impl.util.Strings;
import red.jackf.jackfredlib.client.api.toasts.*;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Stream;

import static net.minecraft.network.chat.Component.translatable;

public abstract class FileBasedBackend implements Backend {
    public static final Logger LOGGER = LogManager.getLogger(ChestTracker.class.getCanonicalName() + "/File Storage");

    @Override
    public Collection<String> getAllIds() {
        if (!Files.isDirectory(Constants.STORAGE_DIR)) return Collections.emptyList();
        try (var stream = Files.walk(Constants.STORAGE_DIR)) {
            return stream.filter(path -> path.getFileName().toString().endsWith(metadataExtension()))
                    .map(path -> Strings.formatPath(Constants.STORAGE_DIR.relativize(path)))
                    .map(s -> s.substring(0, s.length() - metadataExtension().length()))
                    .toList();
        } catch (IOException e) {
            LOGGER.error(e);
            return Collections.emptyList();
        }
    }

    @Override
    public void delete(String id) {
        // backups go too, or they would be restored into a new bank with the same ID
        getRelevantPaths(id).stream().flatMap(path -> Stream.of(path, SafeFiles.backupOf(path))).forEach(path -> {
            if (Files.isRegularFile(path)) {
                try {
                    Files.delete(path);
                    LOGGER.info("Deleted {}", path);
                } catch (IOException e) {
                    LOGGER.error(e);
                }
            }
        });
    }

    public boolean saveMetadata(String id, Metadata metadata) {
        Path path = Constants.STORAGE_DIR.resolve(id + metadataExtension());
        try {
            Optional<JsonElement> metaJson = Metadata.CODEC.encodeStart(JsonOps.INSTANCE, metadata)
                    .resultOrPartial(Util.prefix("Error encoding metadata", LOGGER::error));
            if (metaJson.isPresent()) {
                SafeFiles.write(path, temp -> Files.writeString(temp, FileUtil.gson().toJson(metaJson.get())));
                return true;
            } else {
                LOGGER.error("Unknown error encoding metadata");
            }
        } catch (IOException e) {
            LOGGER.error("Error saving memories", e);
        }
        return false;
    }

    @Override
    public Optional<Metadata> loadMetadata(String id) {
        return readOrRestore(Constants.STORAGE_DIR.resolve(id + metadataExtension()), path -> readMetadata(id, path));
    }

    private Optional<Metadata> readMetadata(String id, Path path) {
        if (!Files.isRegularFile(path)) return Optional.empty();
        try {
            var str = FileUtils.readFileToString(path.toFile(), StandardCharsets.UTF_8);
            var json = FileUtil.gson().fromJson(str, JsonElement.class);
            var decoded = Metadata.CODEC.decode(JsonOps.INSTANCE, json)
                    .resultOrPartial(Util.prefix("Invalid metadata JSON: " + id, LOGGER::error));
            if (decoded.isPresent()) return Optional.of(decoded.get().getFirst());
        } catch (IOException | RuntimeException ex) {
            LOGGER.error("Error decoding metadata", ex);
        }
        FileUtil.tryMove(path, path.resolveSibling(path.getFileName() + ".corrupt"), StandardCopyOption.REPLACE_EXISTING);
        return Optional.empty();
    }

    /**
     * Metadata to use for memories whose own metadata is gone, so that they aren't replaced by an empty bank.
     */
    protected static Metadata rebuildMetadata(String id) {
        LOGGER.warn("No readable metadata for {}, using defaults", id);
        return Metadata.fromDefaults(id, GlobalMemoryBankDefaults.get(), true);
    }

    /**
     * Read a file, falling back to its backup if it is missing or unreadable.
     *
     * @param path   File to read
     * @param reader Reads a file, returning empty (and moving it aside) if it can't
     */
    protected static <T> Optional<T> readOrRestore(Path path, Function<Path, Optional<T>> reader) {
        Optional<T> result = reader.apply(path);
        if (result.isPresent()) return result;

        Path backup = SafeFiles.backupOf(path);
        result = reader.apply(backup);
        if (result.isPresent()) {
            LOGGER.warn("Restored {} from backup", path);
            try {
                Files.copy(backup, path, StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException ex) {
                LOGGER.error("Error restoring {}", path, ex);
            }
            Toasts.INSTANCE.send(ToastBuilder.builder(ToastFormat.DARK, translatable("chesttracker.title"))
                    .addMessage(translatable("chesttracker.storage.restoredFromBackup"))
                    .withIcon(ToastIcon.modIcon(ChestTracker.ID))
                    .progressShowsVisibleTime()
                    .build());
        }
        return result;
    }

    @Override
    public Component getDescriptionLabel(String memoryBankId) {
        long size = getRelevantPaths(memoryBankId).stream().mapToLong(FileBasedBackend::getSizeIfPresent).sum();
        return translatable("chesttracker.storage.json.fileSize", Strings.magnitudeSpace(size, 2) + "B");
    }

    public abstract String extension();

    protected String metadataExtension() {
        return extension() + ".meta";
    }

    protected List<Path> getRelevantPaths(String id) {
        return List.of(
                Constants.STORAGE_DIR.resolve(id + extension()),
                Constants.STORAGE_DIR.resolve(id + metadataExtension())
        );
    }

    private static long getSizeIfPresent(Path path) {
        return Files.isRegularFile(path) ? FileUtils.sizeOf(path.toFile()) : 0L;
    }
}
