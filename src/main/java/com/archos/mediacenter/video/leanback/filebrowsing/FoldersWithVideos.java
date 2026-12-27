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

package com.archos.mediacenter.video.leanback.filebrowsing;

import android.os.SystemClock;

import com.archos.filecorelibrary.MetaFile2;
import com.archos.filecorelibrary.MimeUtils;
import com.archos.mediacenter.video.utils.VideoUtils;

import java.io.File;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Leaves out of a listing the folders on this device or on a drive connected to it that have no video,
 * neither in themselves nor in the folders in them. Reads the drive: not for the UI thread.
 */
final class FoldersWithVideos {

    /** A folder that is not looked through by then is shown: better one too many than a missing one. */
    private static final long TIME_LIMIT_MS = 1500;

    // Holds deleted files, videos too
    private static final String RECYCLE_BIN = "$RECYCLE.BIN";

    /** Folders found to have videos, not to read them again on every return. */
    private static final Set<String> sKnown = ConcurrentHashMap.newKeySet();

    private FoldersWithVideos() {}

    static List<MetaFile2> filter(List<? extends MetaFile2> files) {
        final long deadline = SystemClock.elapsedRealtime() + TIME_LIMIT_MS;
        final List<MetaFile2> kept = new ArrayList<>(files.size());
        for (MetaFile2 file : files) {
            if (!file.isDirectory() || hasVideo(new File(file.getUri().getPath()), deadline)) kept.add(file);
        }
        return kept;
    }

    private static boolean hasVideo(File folder, long deadline) {
        if (RECYCLE_BIN.equalsIgnoreCase(folder.getName())) return false;
        if (sKnown.contains(folder.getPath())) return true;
        // The nearest folders first: that is where the videos usually are
        final ArrayDeque<File> queue = new ArrayDeque<>();
        queue.add(folder);
        while (!queue.isEmpty()) {
            if (SystemClock.elapsedRealtime() > deadline) return true;
            final File[] files = queue.remove().listFiles();
            if (files == null) continue; // not readable
            final List<File> others = new ArrayList<>();
            for (File file : files) {
                final String name = file.getName();
                if (name.startsWith(".")) continue;
                final String type = MimeUtils.guessMimeTypeFromExtension(
                        name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.US));
                if (isVideo(type) && file.isFile()) {
                    sKnown.add(folder.getPath());
                    return true;
                }
                others.add(file);
            }
            for (File file : others) {
                if (SystemClock.elapsedRealtime() > deadline) return true;
                if (file.isDirectory()) queue.add(file);
            }
        }
        return false;
    }

    /** The types the file browser shows. */
    private static boolean isVideo(String type) {
        if (type == null) return false;
        for (String prefix : VideoUtils.getVideoFilterMimeTypes()) {
            if (type.startsWith(prefix)) return true;
        }
        return false;
    }
}
