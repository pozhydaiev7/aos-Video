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

package com.archos.mediacenter.video.leanback.favorites;

import android.net.Uri;
import android.os.Environment;

import com.archos.filecorelibrary.ExtStorageManager;
import com.archos.mediacenter.video.R;

import java.util.ArrayList;
import java.util.List;

/**
 * The address of a folder that survives a reboot and a drive plugged into another port.
 *
 * On a removable drive it is the UUID of the volume plus the path inside it
 * ("volume:1234-ABCD/Series/Show"), in the internal storage the path inside it ("internal:/Movies").
 * Everything else is on the network, and its Uri already is such an address.
 */
public final class FolderLocation {

    private static final String VOLUME = "volume:";
    private static final String INTERNAL = "internal:";

    private FolderLocation() {}

    public static String fromUri(Uri uri) {
        final String scheme = uri.getScheme();
        if (scheme != null && !"file".equals(scheme)) return stripEndSlash(uri.toString());
        final String path = stripEndSlash(uri.getPath());
        final ExtStorageManager storage = ExtStorageManager.getExtStorageManager();
        for (String mountPoint : mountPoints(storage)) {
            final String uuid = storage.getUuid(mountPoint);
            if (uuid != null && isInside(path, mountPoint)) return VOLUME + uuid + path.substring(mountPoint.length());
        }
        final String internal = internalPath();
        if (isInside(path, internal)) return INTERNAL + path.substring(internal.length());
        return "file://" + path;
    }

    /** Where the folder is now; null while its drive is not connected. */
    public static Uri toUri(String location) {
        String path = null;
        if (location.startsWith(INTERNAL)) {
            path = internalPath() + location.substring(INTERNAL.length());
        } else if (location.startsWith(VOLUME)) {
            final ExtStorageManager storage = ExtStorageManager.getExtStorageManager();
            for (String mountPoint : mountPoints(storage)) {
                final String prefix = VOLUME + storage.getUuid(mountPoint);
                if (location.equals(prefix) || location.startsWith(prefix + "/")) {
                    path = mountPoint + location.substring(prefix.length());
                }
            }
            if (path == null) return null;
        } else {
            return Uri.parse(location);
        }
        return new Uri.Builder().scheme("file").authority("").path(path).build();
    }

    public static boolean isOnDrive(String location) {
        return location.startsWith(VOLUME);
    }

    public static boolean isLocal(String location) {
        return location.startsWith(VOLUME) || location.startsWith(INTERNAL) || location.startsWith("file:");
    }

    /** The mount point of the drive the folder is on, null if it is not connected or not on a drive. */
    static String mountPointOf(String location) {
        if (!isOnDrive(location)) return null;
        final ExtStorageManager storage = ExtStorageManager.getExtStorageManager();
        for (String mountPoint : mountPoints(storage)) {
            final String prefix = VOLUME + storage.getUuid(mountPoint);
            if (location.equals(prefix) || location.startsWith(prefix + "/")) return mountPoint;
        }
        return null;
    }

    static int iconOf(String location) {
        if (location.startsWith(VOLUME)) {
            final String mountPoint = mountPointOf(location);
            return mountPoint != null && ExtStorageManager.getExtStorageManager().getExtSdcards().contains(mountPoint)
                    ? R.drawable.filetype_new_sdcard : R.drawable.filetype_new_usb;
        }
        if (isLocal(location)) return R.drawable.filetype_new_folder;
        final String scheme = location.substring(0, Math.max(0, location.indexOf(':')));
        switch (scheme) {
            case "smb": return R.drawable.filetype_new_folder_smb;
            case "smbj": return R.drawable.filetype_new_folder_smbj;
            case "upnp": return R.drawable.filetype_new_folder_upnp;
            case "ftp": return R.drawable.filetype_new_folder_ftp;
            case "ftps": return R.drawable.filetype_new_folder_ftps;
            case "sftp": return R.drawable.filetype_new_folder_sftp;
            case "sshj": return R.drawable.filetype_new_folder_sshj;
            case "webdav":
            case "webdavs": return R.drawable.filetype_new_folder_webdav;
            default: return R.drawable.filetype_new_server;
        }
    }

    private static List<String> mountPoints(ExtStorageManager storage) {
        final List<String> all = new ArrayList<>(storage.getExtUsbStorages());
        all.addAll(storage.getExtSdcards());
        all.addAll(storage.getExtOtherStorages());
        return all;
    }

    private static String internalPath() {
        return Environment.getExternalStorageDirectory().getPath();
    }

    private static boolean isInside(String path, String folder) {
        return path.equals(folder) || path.startsWith(folder + "/");
    }

    private static String stripEndSlash(String s) {
        if (s == null) return "";
        int end = s.length();
        while (end > 1 && s.charAt(end - 1) == '/' && s.charAt(end - 2) != '/') end--;
        return s.substring(0, end);
    }
}
