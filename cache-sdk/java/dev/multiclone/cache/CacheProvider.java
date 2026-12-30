package dev.multiclone.cache;

import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.os.*;
import java.io.*;
import java.util.Objects;

/** Explicit cooperation from the source app. No file paths or data-directory handles leave this process. */
public final class CacheProvider extends ContentProvider {
    @Override public boolean onCreate() { return true; }
    @Override public synchronized Bundle call(String command, String arg, Bundle options) {
        Context ctx = Objects.requireNonNull(getContext());
        ctx.enforceCallingPermission("com.multiclone.app.permission.CACHE", "CACHE");
        if (!"com.multiclone.app".equals(getCallingPackage()) ||
            !ctx.getPackageName().matches("com[.]multiclone[.]inst_[0-9a-f]{32}"))
            throw new SecurityException();
        Bundle reply = new Bundle();
        try {
            ctx.getCacheDir();
            ctx.getCodeCacheDir();
            CacheFiles files = new CacheFiles(ctx.getDataDir(), ctx.getNoBackupFilesDir());
            if ("stats".equals(command)) {
                long[] sizes = files.sizes();
                reply.putLong("cache", sizes[0]);
                reply.putLong("data", sizes[1]);
            } else if ("clear".equals(command)) {
                files.clear();
            } else if ("pack".equals(command) || "restore".equals(command)) {
                long size = options.getLong("size", -1L);
                String manifest = Objects.requireNonNull(options.getString("manifest"));
                ResultReceiver progress = options.getParcelable("progress");
                int[] last = {-1};
                CacheFiles.Progress notify = n -> {
                    int percent = (int) (100.0 * n / Math.max(1, size));
                    if (percent > last[0] && progress != null) progress.send(last[0] = percent, null);
                };
                try (ParcelFileDescriptor fd = options.getParcelable("stream")) {
                    if ("pack".equals(command)) {
                        files.pack(new ParcelFileDescriptor.AutoCloseOutputStream(fd), manifest, size, notify);
                    } else {
                        files.restore(new ParcelFileDescriptor.AutoCloseInputStream(fd), manifest, size, notify);
                    }
                }
            } else throw new IllegalArgumentException();
            reply.putBoolean("ok", true);
        } catch (IOException failed) { reply.putBoolean("ok", false); }
        return reply;
    }
    @Override public Cursor query(Uri u, String[] p, String s, String[] a, String o) { throw new UnsupportedOperationException(); }
    @Override public String getType(Uri u) { return null; }
    @Override public Uri insert(Uri u, ContentValues v) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri u, String s, String[] a) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri u, ContentValues v, String s, String[] a) { throw new UnsupportedOperationException(); }
}
