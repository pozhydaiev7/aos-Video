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

import android.content.Context;
import android.content.Intent;
import android.net.Uri;

import com.archos.mediacenter.video.leanback.filebrowsing.ExtStorageListingActivity;
import com.archos.mediacenter.video.leanback.filebrowsing.ListingActivity;

import java.io.File;

/** Opens a saved folder in the same file browser it is normally reached through. */
public final class FolderOpener {

    private FolderOpener() {}

    /** False only when it is known for sure: the drive is not connected or the folder is gone. */
    public static boolean isAvailable(FolderPath folder) {
        if (!FolderLocation.isLocal(folder.getLocation())) return true;
        final Uri uri = FolderLocation.toUri(folder.getLocation());
        return uri != null && uri.getPath() != null && new File(uri.getPath()).isDirectory();
    }

    /**
     * @param climb Back goes up through the parent folders instead of closing the browser at once
     * @return null if the drive is not connected
     */
    public static Intent createIntent(Context context, FolderPath folder, boolean climb) {
        final Uri uri = FolderLocation.toUri(folder.getLocation());
        if (uri == null) return null;
        final Uri root = FolderLocation.toUri(folder.getRoot().location);
        final Class<?> activity = FolderLocation.isOnDrive(folder.getLocation())
                ? ExtStorageListingActivity.class : ListingActivity.getActivityForUri(uri);
        final Intent intent = new Intent(context, activity);
        intent.putExtra(ExtStorageListingActivity.MOUNT_POINT, FolderLocation.mountPointOf(folder.getLocation()));
        intent.putExtra(ExtStorageListingActivity.STORAGE_NAME, folder.getRoot().title);
        intent.putExtra(ListingActivity.EXTRA_ROOT_URI, root != null ? root : uri);
        intent.putExtra(ListingActivity.EXTRA_ROOT_NAME, folder.getRoot().title);
        intent.putExtra(ListingActivity.EXTRA_STARTING_URI, uri);
        intent.putExtra(ListingActivity.EXTRA_STARTING_NAME, folder.getTitle());
        intent.putExtra(ListingActivity.EXTRA_FOLDER_PATH, folder.toJson());
        intent.putExtra(ListingActivity.EXTRA_CLIMB, climb);
        return intent;
    }
}
