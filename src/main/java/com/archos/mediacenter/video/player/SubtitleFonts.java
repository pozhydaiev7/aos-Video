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
import android.graphics.Typeface;

import com.archos.mediacenter.video.utils.FontNameParser;
import com.archos.mediacenter.video.utils.SubtitleFontsFolderSync;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * The fonts a user can pick for text subtitles: the ones shipped in the assets plus the ones from
 * the custom fonts folder of the settings (SubtitleFontsFolderSync).
 *
 * The native renderer reads its fonts from ONE plain directory, so both sets are copied into a
 * directory of our own, and that directory is what the renderer gets.
 */
public final class SubtitleFonts {

    private static final Logger log = LoggerFactory.getLogger(SubtitleFonts.class);

    private static final String ASSETS_DIR = "subtitle_fonts";
    private static final String MERGED_DIR = "subtitle_fonts_all";

    /** Family name, then the asset files: regular, bold, italic, bold italic. */
    private static final String[][] BUNDLED = {
            {"Fira Sans", "FiraSans-Regular.ttf", "FiraSans-Bold.ttf", "FiraSans-Italic.ttf", "FiraSans-BoldItalic.ttf"},
            {"Liberation Sans", "LiberationSans-Regular.ttf", "LiberationSans-Bold.ttf", "LiberationSans-Italic.ttf", "LiberationSans-BoldItalic.ttf"},
            {"PT Sans", "PT_Sans-Web-Regular.ttf", "PT_Sans-Web-Bold.ttf", "PT_Sans-Web-Italic.ttf", "PT_Sans-Web-BoldItalic.ttf"},
            {"PT Serif", "PT_Serif-Web-Regular.ttf", "PT_Serif-Web-Bold.ttf", "PT_Serif-Web-Italic.ttf", "PT_Serif-Web-BoldItalic.ttf"},
            {"Ubuntu", "Ubuntu-Regular.ttf", "Ubuntu-Bold.ttf", "Ubuntu-Italic.ttf", "Ubuntu-BoldItalic.ttf"},
    };

    private static final Map<String, Typeface> sTypefaces = new HashMap<>();   // for the sample, UI thread only
    private static final Map<String, String> sUserFontFiles = new HashMap<>(); // family -> a file of the user's folder

    private SubtitleFonts() {}

    /** The directory to give to the native renderer. Copies what is missing, so the first call is slow. */
    public static synchronized String getFontsPath(Context context) {
        final File dir = new File(context.getFilesDir(), MERGED_DIR);
        if (!dir.isDirectory() && !dir.mkdirs()) {
            log.warn("getFontsPath: cannot create {}", dir);
            return SubtitleFontsFolderSync.getFontsStorePath(context);
        }
        final Set<String> wanted = new HashSet<>();
        final String userPath = SubtitleFontsFolderSync.getFontsStorePath(context);
        final File[] userFiles = userPath != null ? new File(userPath).listFiles() : null;
        if (userFiles != null) {
            for (File f : userFiles) {
                wanted.add(f.getName()); // before the bundled ones: on the same name the user's file wins
                final File copy = new File(dir, f.getName());
                if (copy.length() == f.length() && copy.lastModified() >= f.lastModified()) continue;
                try (InputStream in = new FileInputStream(f)) {
                    copy(in, copy);
                } catch (IOException e) {
                    log.warn("getFontsPath: cannot copy {}", f, e);
                }
            }
        }
        for (String[] font : BUNDLED) {
            for (int i = 1; i < font.length; i++) {
                if (!wanted.add(font[i])) continue;
                final File copy = new File(dir, font[i]);
                if (copy.length() > 0) continue;
                try (InputStream in = context.getAssets().open(ASSETS_DIR + "/" + font[i])) {
                    copy(in, copy);
                } catch (IOException e) {
                    log.warn("getFontsPath: cannot extract {}", font[i], e);
                }
            }
        }
        final File[] present = dir.listFiles();
        if (present != null) {
            for (File f : present) {
                if (!wanted.contains(f.getName()) && !f.delete()) log.warn("getFontsPath: cannot delete {}", f);
            }
        }
        return dir.getAbsolutePath();
    }

    /** Copies through a temporary name, so that an interrupted copy never looks like a complete font. */
    private static void copy(InputStream in, File target) throws IOException {
        final File tmp = new File(target.getPath() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            final byte[] buffer = new byte[64 * 1024];
            int n;
            while ((n = in.read(buffer)) > 0) out.write(buffer, 0, n);
        }
        if (!tmp.renameTo(target)) throw new IOException("cannot rename " + tmp);
    }

    /** Family names to choose from, sorted; the default font is not one of them. */
    public static List<String> getFamilies(Context context) {
        final TreeSet<String> families = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (String[] font : BUNDLED) families.add(font[0]);
        sUserFontFiles.clear();
        final String userPath = SubtitleFontsFolderSync.getFontsStorePath(context);
        final File[] userFiles = userPath != null ? new File(userPath).listFiles() : null;
        if (userFiles != null) {
            for (File f : userFiles) {
                for (FontNameParser.Entry entry : FontNameParser.parse(f.getAbsolutePath())) {
                    if (entry.family == null || entry.family.isEmpty()) continue;
                    families.add(entry.family);
                    if (!sUserFontFiles.containsKey(entry.family) || "Regular".equalsIgnoreCase(entry.style)) {
                        sUserFontFiles.put(entry.family, f.getAbsolutePath());
                    }
                }
            }
        }
        return new ArrayList<>(families);
    }

    /** The face the settings' sample is drawn with. */
    public static Typeface getTypeface(Context context, String family, boolean bold, boolean italic) {
        final int style = bold && italic ? Typeface.BOLD_ITALIC
                : bold ? Typeface.BOLD : italic ? Typeface.ITALIC : Typeface.NORMAL;
        final String key = family + '/' + style;
        Typeface face = sTypefaces.get(key);
        if (face != null) return face;
        try {
            for (String[] font : BUNDLED) {
                if (font[0].equals(family)) {
                    face = Typeface.createFromAsset(context.getAssets(), ASSETS_DIR + "/" + font[1 + style]);
                }
            }
            if (face == null && sUserFontFiles.containsKey(family)) {
                face = Typeface.create(Typeface.createFromFile(sUserFontFiles.get(family)), style);
            }
        } catch (RuntimeException e) {
            log.warn("getTypeface: cannot load {}", family, e);
        }
        if (face == null) face = Typeface.create(Typeface.DEFAULT, style);
        sTypefaces.put(key, face);
        return face;
    }
}
