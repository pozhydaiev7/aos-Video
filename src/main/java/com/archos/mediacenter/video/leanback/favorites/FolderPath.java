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

import org.json.JSONArray;
import org.json.JSONException;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * A folder together with the folders the user went through to get to it, the storage or server first.
 * Immutable. The way back up is kept because it cannot be derived from the address on every kind of
 * server (a UPnP folder is just a number), nor can the names to show.
 */
public final class FolderPath {

    public static final class Step {
        /** See FolderLocation. */
        public final String location;
        public final String title;

        Step(String location, String title) {
            this.location = location;
            this.title = title == null ? "" : title;
        }
    }

    private final List<Step> mSteps;

    private FolderPath(List<Step> steps) {
        mSteps = Collections.unmodifiableList(steps);
    }

    /** A folder with nothing above it. */
    public static FolderPath root(Uri uri, String title) {
        final ArrayList<Step> steps = new ArrayList<>();
        steps.add(new Step(FolderLocation.fromUri(uri), title));
        return new FolderPath(steps);
    }

    public FolderPath child(Uri uri, String title) {
        final ArrayList<Step> steps = new ArrayList<>(mSteps);
        steps.add(new Step(FolderLocation.fromUri(uri), title));
        return new FolderPath(steps);
    }

    /**
     * The path of the folder a file is in, when the player went on from this folder to a file of
     * another one (the next season). This path itself if it cannot be told.
     */
    public FolderPath forFile(Uri file) {
        if (file == null || "upnp".equals(file.getScheme()) || "content".equals(file.getScheme())) return this;
        final String location = FolderLocation.fromUri(file);
        final int slash = location.lastIndexOf('/');
        if (slash <= 0) return this;
        final String folder = location.substring(0, slash);
        for (FolderPath above = this; above != null; above = above.parent()) {
            if (folder.equals(above.getLocation())) return above;
            if (!folder.startsWith(above.getLocation() + "/")) continue;
            final ArrayList<Step> steps = new ArrayList<>(above.mSteps);
            String at = above.getLocation();
            for (String name : folder.substring(at.length() + 1).split("/")) {
                at += "/" + name;
                steps.add(new Step(at, FolderLocation.isLocal(at) ? name : Uri.decode(name)));
            }
            return new FolderPath(steps);
        }
        return this;
    }

    /** The folder above, null at the top. */
    public FolderPath parent() {
        return mSteps.size() < 2 ? null : new FolderPath(new ArrayList<>(mSteps.subList(0, mSteps.size() - 1)));
    }

    public String getLocation() {
        return last().location;
    }

    public String getTitle() {
        return last().title;
    }

    public Step getRoot() {
        return mSteps.get(0);
    }

    private Step last() {
        return mSteps.get(mSteps.size() - 1);
    }

    /** "Drive / Series / Show" for a season folder: tells apart folders with the same name. */
    public String getParentsText() {
        final StringBuilder text = new StringBuilder();
        for (Step step : mSteps.subList(0, mSteps.size() - 1)) {
            if (text.length() > 0) text.append(" / ");
            text.append(step.title);
        }
        return text.toString();
    }

    public String toJson() {
        final JSONArray array = new JSONArray();
        for (Step step : mSteps) array.put(step.location).put(step.title);
        return array.toString();
    }

    /** Null if the text is not a saved path. */
    public static FolderPath fromJson(String json) {
        if (json == null) return null;
        try {
            final JSONArray array = new JSONArray(json);
            final ArrayList<Step> steps = new ArrayList<>();
            for (int i = 0; i + 1 < array.length(); i += 2) {
                steps.add(new Step(array.getString(i), array.getString(i + 1)));
            }
            return steps.isEmpty() ? null : new FolderPath(steps);
        } catch (JSONException e) {
            return null;
        }
    }
}
