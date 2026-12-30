package dev.multiclone.cache;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.*;
import java.util.zip.*;

/** The app author opts in. Only the two cache trees participate in a restore. */
public final class CacheFiles {
    public interface Progress { void bytes(long n); }
    private static final String[] ROOTS = {"cache", "code_cache"};
    private static final int LIMIT = 100000;
    private static final int BLOCK = 131072;
    private final Path data;
    private final Path txn;

    public CacheFiles(File data, File scratch) throws IOException {
        this.data = data.toPath().toRealPath();
        this.txn = scratch.toPath().toRealPath().resolve("mc-transaction");
        for (String root : ROOTS) {
            Path dir = this.data.resolve(root);
            if (!Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS)) throw new IOException();
        }
        if (Files.exists(txn, LinkOption.NOFOLLOW_LINKS)) recover();
    }

    private interface Visit { void accept(Path p, BasicFileAttributes a) throws IOException; }
    private static void visit(Path dir, Visit visit) throws IOException {
        Files.walkFileTree(dir, new SimpleFileVisitor<Path>() {
            @Override public FileVisitResult visitFile(Path p, BasicFileAttributes a) throws IOException {
                if (a.isRegularFile()) visit.accept(p, a);
                return FileVisitResult.CONTINUE;
            }
        });
    }

    public long[] sizes() throws IOException {
        long[] result = {0, 0};
        visit(data, (p, a) -> {
            String name = data.relativize(p).getName(0).toString();
            result[name.equals(ROOTS[0]) || name.equals(ROOTS[1]) ? 0 : 1] += a.size();
        });
        return result;
    }

    private static void safe(String name) throws IOException {
        if (name.length() > 4096 || name.indexOf('\\') >= 0 || name.indexOf('\0') >= 0 ||
            !(name.startsWith("cache/") || name.startsWith("code_cache/"))) throw new IOException();
        for (String part : name.split("/", -1))
            if (part.isEmpty() || part.equals(".") || part.equals("..")) throw new IOException();
    }

    public void pack(OutputStream out, String metadata, long expected, Progress notify) throws IOException {
        long[] sent = {0};
        int[] count = {0};
        byte[] buffer = new byte[BLOCK];
        try (ZipOutputStream zip = new ZipOutputStream(new BufferedOutputStream(out, BLOCK))) {
            zip.setLevel(3);
            zip.putNextEntry(new ZipEntry("manifest.json"));
            zip.write(metadata.getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
            for (String root : ROOTS) visit(data.resolve(root), (p, a) -> {
                String name = data.relativize(p).toString();
                safe(name);
                if (++count[0] > LIMIT || !p.toRealPath().equals(p)) throw new IOException();
                zip.putNextEntry(new ZipEntry(name));
                try (InputStream input = Files.newInputStream(p, LinkOption.NOFOLLOW_LINKS)) {
                    int n;
                    while ((n = input.read(buffer)) != -1) {
                        sent[0] += n;
                        if (sent[0] > expected) throw new IOException();
                        zip.write(buffer, 0, n);
                        notify.bytes(sent[0]);
                    }
                }
                zip.closeEntry();
                BasicFileAttributes after = Files.readAttributes(p, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                if (after.size() != a.size() || !after.lastModifiedTime().equals(a.lastModifiedTime()))
                    throw new IOException();
            });
            if (sent[0] != expected) throw new IOException();
        }
    }

    public void restore(InputStream input, String manifest, long expected, Progress progress) throws IOException {
        if (expected < 0 || expected > txn.getParent().toFile().getUsableSpace()) throw new IOException();
        prepare();
        try {
            byte[] buffer = new byte[BLOCK];
            long total = 0;
            int entries = 0;
            try (ZipInputStream zip = new ZipInputStream(new BufferedInputStream(input, BLOCK))) {
                ZipEntry first = zip.getNextEntry();
                if (first == null || !"manifest.json".equals(first.getName())) throw new IOException();
                byte[] info = manifest.getBytes(StandardCharsets.UTF_8);
                byte[] actual = new byte[info.length];
                new DataInputStream(zip).readFully(actual);
                if (zip.read() != -1 || !Arrays.equals(info, actual)) throw new IOException();
                for (ZipEntry e; (e = zip.getNextEntry()) != null;) {
                    safe(e.getName());
                    if (++entries > LIMIT || e.isDirectory()) throw new IOException();
                    Path dst = txn.resolve("new").resolve(e.getName());
                    Files.createDirectories(dst.getParent());
                    try (OutputStream out = Files.newOutputStream(dst, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
                        int n;
                        while ((n = zip.read(buffer)) != -1) {
                            total += n;
                            if (total > expected) throw new IOException();
                            out.write(buffer, 0, n);
                            progress.bytes(total);
                        }
                    }
                }
            }
            if (total != expected) throw new IOException();
            commit();
        } finally { recover(); }
    }

    public void clear() throws IOException {
        prepare();
        try { commit(); } finally { recover(); }
    }

    private void prepare() throws IOException {
        Files.createDirectory(txn);
        for (String root : ROOTS) {
            Files.createDirectories(txn.resolve("new").resolve(root));
            Files.createDirectories(txn.resolve("old").resolve(root));
        }
    }

    // Preserve Android's cache directory inodes, ownership and per-directory quotas.
    private void commit() throws IOException {
        for (String root : ROOTS) move(data.resolve(root), txn.resolve("old").resolve(root));
        Files.createFile(txn.resolve("installing"));
        for (String root : ROOTS) move(txn.resolve("new").resolve(root), data.resolve(root));
        Files.createFile(txn.resolve("complete"));
    }

    private static void move(Path from, Path to) throws IOException {
        if (!Files.isDirectory(from, LinkOption.NOFOLLOW_LINKS)) return;
        try (DirectoryStream<Path> files = Files.newDirectoryStream(from)) {
            for (Path child : files) {
                Path target = to.resolve(child.getFileName());
                if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) throw new IOException();
                Files.move(child, target, StandardCopyOption.ATOMIC_MOVE);
            }
        }
    }

    private void recover() throws IOException {
        if (!Files.isDirectory(txn, LinkOption.NOFOLLOW_LINKS)) throw new IOException();
        if (!Files.exists(txn.resolve("complete"))) {
            if (Files.exists(txn.resolve("installing"))) {
                for (String root : ROOTS) move(data.resolve(root), txn.resolve("new").resolve(root));
                Files.delete(txn.resolve("installing"));
            }
            for (String root : ROOTS) move(txn.resolve("old").resolve(root), data.resolve(root));
        }
        // Rename before cleanup so an interrupted cleanup cannot roll back a successful commit.
        Path trash = txn.resolveSibling("mc-garbage");
        if (Files.exists(trash, LinkOption.NOFOLLOW_LINKS)) erase(trash);
        Files.move(txn, trash, StandardCopyOption.ATOMIC_MOVE);
        erase(trash);
    }
    private static void erase(Path dir) throws IOException {
        Files.walkFileTree(dir, new SimpleFileVisitor<Path>() {
            @Override public FileVisitResult visitFile(Path p, BasicFileAttributes a) throws IOException {
                Files.delete(p);
                return FileVisitResult.CONTINUE;
            }
            @Override public FileVisitResult postVisitDirectory(Path p, IOException e) throws IOException {
                if (e != null) throw e;
                Files.delete(p);
                return FileVisitResult.CONTINUE;
            }
        });
    }
}
