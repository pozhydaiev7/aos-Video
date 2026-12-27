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

import androidx.preference.PreferenceManager;

import org.json.JSONArray;
import org.json.JSONException;

import java.util.ArrayList;
import java.util.List;

/** The user's favorite folders, in the order they were added. */
public final class FavoritesStore {

    private static final String KEY = "favorite_folders";

    private FavoritesStore() {}

    public static List<FolderPath> load(Context context) {
        final List<FolderPath> favorites = new ArrayList<>();
        final String json = prefs(context).getString(KEY, null);
        if (json == null) return favorites;
        try {
            final JSONArray array = new JSONArray(json);
            for (int i = 0; i < array.length(); i++) {
                final FolderPath path = FolderPath.fromJson(array.getString(i));
                if (path != null) favorites.add(path);
            }
        } catch (JSONException ignored) {
            // nothing readable was saved
        }
        return favorites;
    }

    public static boolean contains(Context context, FolderPath folder) {
        for (FolderPath favorite : load(context)) {
            if (favorite.getLocation().equals(folder.getLocation())) return true;
        }
        return false;
    }

    public static void add(Context context, FolderPath folder) {
        if (contains(context, folder)) return;
        final List<FolderPath> favorites = load(context);
        favorites.add(folder);
        save(context, favorites);
    }

    public static void remove(Context context, FolderPath folder) {
        final List<FolderPath> favorites = load(context);
        favorites.removeIf(favorite -> favorite.getLocation().equals(folder.getLocation()));
        save(context, favorites);
    }

    private static void save(Context context, List<FolderPath> favorites) {
        final JSONArray array = new JSONArray();
        for (FolderPath favorite : favorites) array.put(favorite.toJson());
        prefs(context).edit().putString(KEY, array.toString()).apply();
    }

    private static SharedPreferences prefs(Context context) {
        return PreferenceManager.getDefaultSharedPreferences(context);
    }
}
