// Copyright 2026 NOVA Subs
//
// Licensed under the Apache License, Version 2.0 (the "License");
// you may not use this file except in compliance with the License.
// You may obtain a copy of the License at
//
//      http://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing, software
// distributed under the License is distributed on an "AS IS" BASIS,
// WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
// See the License for the specific language governing permissions and
// limitations under the License.

package com.archos.mediacenter.video.utils;

import android.content.Context;
import android.net.Uri;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.system.Os;
import android.system.OsConstants;
import android.widget.Toast;

import com.archos.mediacenter.video.R;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.FileDescriptor;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * Writes what the system still holds in memory to the drives, so that a USB drive can be pulled out
 * without unmounting it. Android keeps the changed file table of a drive in memory for up to half a
 * minute; a drive that is pulled out before that is left with a damaged one.
 */
public final class DriveFlush {

    private static final Logger log = LoggerFactory.getLogger(DriveFlush.class);

    /** One deletion removes several files: they are written together. */
    private static final long DELAY_MS = 700;

    private static final ScheduledExecutorService sExecutor = Executors.newSingleThreadScheduledExecutor(r -> {
        final Thread thread = new Thread(r, "DriveFlush");
        thread.setDaemon(true);
        return thread;
    });

    // Guarded by the class
    private static ScheduledFuture<?> sPending;
    private static File sChanged;      // a path on the drive, known only for some of the changes
    private static boolean sTellUser;

    private DriveFlush() {}

    /** Something may have been written to a drive: brings it there shortly. */
    public static void request(Context context) {
        schedule(context, null, false);
    }

    /** A file was deleted, written or renamed; only files on a removable drive matter. */
    public static void request(Context context, Uri file, boolean tellUser) {
        if (file == null || file.getPath() == null) return;
        final String scheme = file.getScheme();
        if (scheme != null && !"file".equals(scheme)) return;
        final File path = new File(file.getPath());
        try {
            if (!Environment.isExternalStorageRemovable(path)) return;
        } catch (IllegalArgumentException e) { // not on a storage device
            return;
        }
        schedule(context, path, tellUser);
    }

    private static synchronized void schedule(Context context, File changed, boolean tellUser) {
        if (context == null) return;
        final Context app = context.getApplicationContext();
        if (changed != null) sChanged = changed;
        sTellUser |= tellUser;
        if (sPending != null) sPending.cancel(false);
        sPending = sExecutor.schedule(() -> flush(app), DELAY_MS, TimeUnit.MILLISECONDS);
    }

    private static void flush(Context context) {
        final File changed;
        final boolean tellUser;
        synchronized (DriveFlush.class) {
            changed = sChanged;
            tellUser = sTellUser;
            sChanged = null;
            sTellUser = false;
        }
        final long start = System.currentTimeMillis();
        boolean written = false;
        try {
            // sync() of the system: all drives, returns when everything is written
            written = new ProcessBuilder("/system/bin/sync").start().waitFor() == 0;
        } catch (Exception e) {
            log.warn("flush: {}", e.toString());
        }
        if (changed != null) flushDriveCache(changed);
        log.info("flush: written {} in {} ms", written, System.currentTimeMillis() - start);
        if (written && tellUser && changed != null && !changed.exists()) {
            new Handler(Looper.getMainLooper()).post(() ->
                    Toast.makeText(context, R.string.deletion_written_to_drive, Toast.LENGTH_SHORT).show());
        }
    }

    /** sync() may leave the data in the memory of the drive itself; fsync() also empties that one. */
    private static void flushDriveCache(File changed) {
        File folder = changed.getParentFile();
        while (folder != null && !folder.isDirectory()) folder = folder.getParentFile();
        if (folder == null) return;
        FileDescriptor fd = null;
        try {
            fd = Os.open(folder.getPath(), OsConstants.O_RDONLY, 0);
            Os.fsync(fd);
        } catch (Exception e) { // not every file system can do it for a folder
            log.info("flushDriveCache: {}", e.toString());
        } finally {
            try {
                if (fd != null) Os.close(fd);
            } catch (Exception ignored) {
                // nothing was written through it
            }
        }
    }
}
