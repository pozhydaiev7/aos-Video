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
import android.content.SharedPreferences;
import android.net.Uri;

import androidx.preference.PreferenceManager;

/**
 * The folder of the file browser the last video was started from. Forgotten as soon as a video is
 * started from anywhere else, so what is here is always where the user last watched something.
 */
public final class LastFolderStore {

    /** The setting that switches the return to this folder off. */
    public static final String KEY_ENABLED = "return_to_last_folder";

    private static final String KEY_FOLDER = "last_folder_path";
    private static final String KEY_VIDEO = "last_folder_video";
    private static final String KEY_FINISHED = "last_folder_video_finished";

    private LastFolderStore() {}

    /** A video started playing. {@code folderJson}: its FolderPath, null if it was not started from a folder. */
    public static void onVideoStarted(Context context, String folderJson, Uri video) {
        final SharedPreferences.Editor editor = prefs(context).edit().remove(KEY_FINISHED);
        if (folderJson == null || video == null) {
            editor.remove(KEY_FOLDER).remove(KEY_VIDEO);
        } else {
            final FolderPath folder = FolderPath.fromJson(folderJson);
            editor.putString(KEY_FOLDER, folder != null ? folder.forFile(video).toJson() : null)
                    .putString(KEY_VIDEO, video.toString());
        }
        editor.apply();
    }

    /** @param finished watched to its end: the next file is then the one to continue with */
    public static void onVideoStopped(Context context, Uri video, boolean finished) {
        if (video != null && video.toString().equals(prefs(context).getString(KEY_VIDEO, null))) {
            prefs(context).edit().putBoolean(KEY_FINISHED, finished).apply();
        }
    }

    public static boolean isEnabled(Context context) {
        return prefs(context).getBoolean(KEY_ENABLED, true);
    }

    /** Null if the last video was not started from a folder. */
    public static FolderPath getFolder(Context context) {
        return FolderPath.fromJson(prefs(context).getString(KEY_FOLDER, null));
    }

    public static Uri getVideo(Context context) {
        final String video = prefs(context).getString(KEY_VIDEO, null);
        return video == null ? null : Uri.parse(video);
    }

    public static boolean isVideoFinished(Context context) {
        return prefs(context).getBoolean(KEY_FINISHED, false);
    }

    private static SharedPreferences prefs(Context context) {
        return PreferenceManager.getDefaultSharedPreferences(context);
    }
}
