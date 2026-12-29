package cz.inovatika.dochub;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.locks.ReentrantLock;

/** Coordinates permanent-space generation and cleanup across threads and JVMs. */
public final class PermanentContentSpaceLock implements AutoCloseable {
    public static final String LOCK_FILE_NAME = ".permanent-content.lock";

    private static final ConcurrentMap<Path, ReentrantLock> JVM_LOCKS = new ConcurrentHashMap<Path, ReentrantLock>();

    private final ReentrantLock jvmLock;
    private final FileChannel channel;
    private final FileLock fileLock;

    private PermanentContentSpaceLock(ReentrantLock jvmLock, FileChannel channel, FileLock fileLock) {
        this.jvmLock = jvmLock;
        this.channel = channel;
        this.fileLock = fileLock;
    }

    public static PermanentContentSpaceLock acquire(Path rootPath) throws IOException {
        Path lockPath = rootPath.toAbsolutePath().normalize().resolve(LOCK_FILE_NAME);
        ReentrantLock jvmLock = JVM_LOCKS.computeIfAbsent(lockPath, path -> new ReentrantLock());
        jvmLock.lock();

        FileChannel channel = null;
        try {
            channel = FileChannel.open(lockPath, StandardOpenOption.CREATE, StandardOpenOption.WRITE);
            FileLock fileLock = channel.lock();
            return new PermanentContentSpaceLock(jvmLock, channel, fileLock);
        } catch (IOException | RuntimeException e) {
            if (channel != null) {
                try {
                    channel.close();
                } catch (IOException closeException) {
                    e.addSuppressed(closeException);
                }
            }
            jvmLock.unlock();
            throw e;
        }
    }

    @Override
    public void close() throws IOException {
        try {
            fileLock.release();
        } finally {
            try {
                channel.close();
            } finally {
                jvmLock.unlock();
            }
        }
    }
}
