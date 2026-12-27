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

import android.app.Activity;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;

import com.archos.mediacenter.video.R;

/** The menu of a long press on a folder: add it to the favorites, or remove it from them. */
public final class FavoriteMenu {

    private FavoriteMenu() {}

    /** @param onChanged called after the favorites changed, may be null */
    public static void show(Activity activity, FolderPath folder, Runnable onChanged) {
        final boolean isFavorite = FavoritesStore.contains(activity, folder);
        final CharSequence[] items = {
                activity.getString(isFavorite ? R.string.favorite_remove : R.string.favorite_add)};
        new AlertDialog.Builder(activity)
                .setTitle(folder.getTitle())
                .setItems(items, (dialog, which) -> {
                    if (isFavorite) {
                        FavoritesStore.remove(activity, folder);
                    } else {
                        FavoritesStore.add(activity, folder);
                    }
                    Toast.makeText(activity, isFavorite ? R.string.favorite_removed : R.string.favorite_added,
                            Toast.LENGTH_SHORT).show();
                    if (onChanged != null) onChanged.run();
                })
                .show();
    }
}
