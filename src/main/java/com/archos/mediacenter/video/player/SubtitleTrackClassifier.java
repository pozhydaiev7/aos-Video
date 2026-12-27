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

package com.archos.mediacenter.video.player;

import android.content.Context;
import android.net.Uri;

import com.archos.mediacenter.video.R;
import com.archos.mediacenter.video.utils.VideoMetadata;
import com.archos.mediacenter.video.utils.VideoUtils;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Tells full subtitles from "signs only" (forced) ones. In order: the forced flag of the container,
 * the words of the track's title or of the external file's name, and for external text files the
 * number of lines compared with the other files of the same language.
 *
 * The lines of a track inside the video file cannot be counted: that would mean reading the file
 * to its end.
 */
public final class SubtitleTrackClassifier {

    private static final Logger log = LoggerFactory.getLogger(SubtitleTrackClassifier.class);

    public static final int TYPE_UNKNOWN = 0;
    public static final int TYPE_FULL    = 1;
    public static final int TYPE_FORCED  = 2;

    /** Values of the "sub_type_preference" setting. */
    public static final String PREF_KEY = "sub_type_preference";
    public static final String PREF_FULL = "full";
    public static final String PREF_FORCED = "forced";

    // Whole words only: "full" must not be found in "fullmetal" nor "sign" in "designated"
    private static final int FLAGS = Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE;
    private static final Pattern FORCED_WORDS = Pattern.compile(
            "(?<!\\p{L})(?:forced|signs?|songs?|форс\\p{L}*|надпис\\p{L}*)(?!\\p{L})", FLAGS);
    private static final Pattern FULL_WORDS = Pattern.compile(
            "(?<!\\p{L})(?:full|dialogues?|полн\\p{L}*)(?!\\p{L})", FLAGS);
    private static final int MAX_CUES = 5000;

    private SubtitleTrackClassifier() {}

    /**
     * The type of every track, by track index.
     * @param languages a code or name per track, equal for tracks of the same language (may hold nulls)
     */
    public static int[] classify(VideoMetadata metadata, String[] languages, String videoPath) {
        final int n = metadata.getSubtitleTrackNb();
        final int[] types = new int[n];
        // Some releases flag every single track as forced, which then says nothing
        boolean allForced = n > 1;
        for (int i = 0; i < n && allForced; i++) allForced = isFlaggedForced(metadata.getSubtitleTrack(i));
        for (int i = 0; i < n; i++) {
            types[i] = classify(metadata.getSubtitleTrack(i), allForced, videoPath);
        }
        final int[] cues = new int[n];
        for (int i = 0; i < n; i++) {
            cues[i] = types[i] == TYPE_UNKNOWN && hasSibling(metadata, languages, i)
                    ? countCues(metadata.getSubtitleTrack(i)) : -1;
        }
        for (int i = 0; i < n; i++) {
            if (cues[i] < 0) continue;
            int most = 0, least = Integer.MAX_VALUE, counted = 0;
            for (int j = 0; j < n; j++) {
                if (cues[j] < 0 || !sameLanguage(languages, i, j)) continue;
                most = Math.max(most, cues[j]);
                least = Math.min(least, cues[j]);
                counted++;
            }
            // Only a big difference means anything: two translations differ by a few lines too
            if (counted < 2 || most < least * 3 || most < least + 20) continue;
            types[i] = cues[i] * 2 >= most ? TYPE_FULL : TYPE_FORCED;
            if (log.isDebugEnabled()) log.debug("classify: track {} has {} lines of {} -> {}", i, cues[i], most, types[i]);
        }
        // Next to a track known to be signs only, one nothing is known about is the full one
        final int[] known = types.clone();
        for (int i = 0; i < n; i++) {
            if (known[i] != TYPE_UNKNOWN) continue;
            boolean forced = false, full = false;
            for (int j = 0; j < n; j++) {
                if (!sameLanguage(languages, i, j)) continue;
                forced |= known[j] == TYPE_FORCED;
                full |= known[j] == TYPE_FULL;
            }
            if (forced && !full) types[i] = TYPE_FULL;
        }
        return types;
    }

    private static boolean isFlaggedForced(VideoMetadata.SubtitleTrack track) {
        return track != null && (track.disposition & VideoUtils.AV_DISPOSITION_FORCED) != 0;
    }

    private static int classify(VideoMetadata.SubtitleTrack track, boolean ignoreFlag, String videoPath) {
        if (track == null) return TYPE_UNKNOWN;
        if (!ignoreFlag && isFlaggedForced(track)) return TYPE_FORCED;
        final String words = (track.name == null ? "" : track.name)
                + (track.isExternal ? " " + ownPartOfName(track.path, videoPath) : "");
        // "Full + signs" is a full track, so the words for full are looked at first
        if (FULL_WORDS.matcher(words).find()) return TYPE_FULL;
        if (FORCED_WORDS.matcher(words).find()) return TYPE_FORCED;
        return TYPE_UNKNOWN;
    }

    /**
     * What the name of an external file adds to the name of the video ("Signs.2002.rus.forced.srt" for
     * "Signs.2002.mkv" gives ".rus.forced"), so that a word of the film's title does not count.
     */
    private static String ownPartOfName(String path, String videoPath) {
        String name = baseName(path);
        final String video = baseName(videoPath);
        if (!video.isEmpty() && name.regionMatches(true, 0, video, 0, video.length())) {
            name = name.substring(video.length());
        }
        return name.replace('_', ' ');
    }

    private static String baseName(String path) {
        if (path == null) return "";
        String name = path.substring(path.lastIndexOf('/') + 1);
        final int dot = name.lastIndexOf('.');
        if (dot > 0) name = name.substring(0, dot);
        return name;
    }

    private static boolean sameLanguage(String[] languages, int i, int j) {
        return languages[i] != null && languages[i].equalsIgnoreCase(languages[j]);
    }

    private static boolean hasSibling(VideoMetadata metadata, String[] languages, int i) {
        for (int j = 0; j < languages.length; j++) {
            if (j != i && sameLanguage(languages, i, j) && metadata.getSubtitleTrack(j).isExternal) return true;
        }
        return false;
    }

    /** Lines of an external SRT / VTT / ASS file on this device, -1 if they cannot be counted. */
    private static int countCues(VideoMetadata.SubtitleTrack track) {
        if (track == null || !track.isExternal || track.path == null) return -1;
        final String path = track.path.startsWith("file://") ? Uri.parse(track.path).getPath() : track.path;
        if (path == null || path.contains("://")) return -1; // the player copies remote files to the cache first
        final String lower = path.toLowerCase(Locale.ROOT);
        final boolean ass = lower.endsWith(".ass") || lower.endsWith(".ssa");
        if (!ass && !lower.endsWith(".srt") && !lower.endsWith(".vtt")) return -1;
        final File file = new File(path);
        if (!file.isFile()) return -1;
        int cues = 0;
        // The markers are ASCII and so is every encoding of these files, except UTF-16: dropping the
        // zero bytes is enough to read that one as well
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(new FileInputStream(file), StandardCharsets.ISO_8859_1))) {
            String line;
            while (cues < MAX_CUES && (line = reader.readLine()) != null) {
                if (line.indexOf('\0') >= 0) line = line.replace("\0", "");
                if (ass ? line.startsWith("Dialogue:") : line.contains("-->")) cues++;
            }
        } catch (IOException e) {
            log.warn("countCues: cannot read {}", file, e);
            return -1;
        }
        return cues > 0 ? cues : -1;
    }

    /** The name of a track for the menu, with the type after it unless the name already says it. */
    public static String formatLabel(Context context, CharSequence name, int type) {
        final String label = name == null ? "" : name.toString();
        if (type == TYPE_UNKNOWN) return label;
        final String tag = context.getString(type == TYPE_FORCED ? R.string.sub_track_tag_forced : R.string.sub_track_tag_full);
        if (label.toLowerCase(Locale.ROOT).contains(tag.toLowerCase(Locale.ROOT))) return label;
        return label + " (" + tag + ")";
    }
}
