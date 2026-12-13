package red.jackf.chesttracker.impl.util;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * File writes that can't leave a half-written file behind, and keep the previous version as a backup.
 */
public class SafeFiles {
    @FunctionalInterface
    public interface Writer {
        void write(Path path) throws IOException;
    }

    public static Path backupOf(Path path) {
        return path.resolveSibling(path.getFileName() + ".old");
    }

    /**
     * Write to a temporary file first, then move it over the target.
     *
     * @param path   File to write
     * @param writer Writes the new contents to the path it is given
     */
    public static void write(Path path, Writer writer) throws IOException {
        Files.createDirectories(path.getParent());
        Path temp = path.resolveSibling(path.getFileName() + ".tmp." + System.nanoTime());
        try {
            writer.write(temp);
            if (Files.isRegularFile(path)) Files.copy(path, backupOf(path), StandardCopyOption.REPLACE_EXISTING);
            try {
                Files.move(temp, path, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temp, path, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temp);
        }
    }
}
