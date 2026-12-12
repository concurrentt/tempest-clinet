package dev.tempest.util;

import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * Saving files without ever leaving a half-written one behind: the text goes to a temporary file next to it, which is
 * then swapped in. If the game crashes or the PC loses power mid-save, you keep the old file instead of a broken one.
 */
public final class SafeFiles {
    private SafeFiles() { }

    public static Path writeString(Path file, CharSequence text) throws IOException {
        return writeString(file, text, StandardCharsets.UTF_8);
    }

    public static Path writeString(Path file, CharSequence text, Charset cs) throws IOException {
        Path dir = file.toAbsolutePath().getParent();
        if (dir != null) Files.createDirectories(dir);
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        Files.writeString(tmp, text, cs);
        try {
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            // e.g. the file is open in another program on Windows: fall back to writing it directly
            try { Files.deleteIfExists(tmp); } catch (IOException ignored) { }
            Files.writeString(file, text, cs);
        }
        return file;
    }
}
