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

package com.archos.mediacenter.video.leanback.channels;

import android.annotation.SuppressLint;
import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.media.ThumbnailUtils;
import android.util.Size;
import android.net.Uri;
import android.os.Build;

import androidx.core.content.ContextCompat;
import androidx.preference.PreferenceManager;
import androidx.tvprovider.media.tv.Channel;
import androidx.tvprovider.media.tv.ChannelLogoUtils;
import androidx.tvprovider.media.tv.PreviewProgram;
import androidx.tvprovider.media.tv.TvContractCompat;

import com.archos.environment.ArchosFeatures;
import com.archos.filecorelibrary.FileUtils;
import com.archos.filecorelibrary.MetaFile2;
import com.archos.mediacenter.filecoreextension.upnp2.RawListerFactoryWithUpnp;
import com.archos.mediacenter.utils.videodb.PlaybackWatched;
import com.archos.mediacenter.video.R;
import com.archos.mediacenter.video.leanback.favorites.FolderLocation;
import com.archos.mediacenter.video.leanback.favorites.FolderPath;
import com.archos.mediacenter.video.leanback.favorites.LastFolderStore;
import com.archos.mediacenter.video.player.Player;
import com.archos.mediacenter.video.player.PlayerActivity;
import com.archos.mediacenter.video.player.PlayerService;
import com.archos.mediacenter.video.utils.VideoUtils;
import com.archos.mediaprovider.video.VideoStore;
import com.archos.mediaprovider.video.VideoStore.Video.VideoColumns;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * A row of our own on the Android TV / Google TV home screen: the files of the folder the last video
 * was started from (LastFolderStore) that are not watched to their end. First the ones left halfway,
 * then the ones after the last played file, then the ones before it. Only the files of the folder
 * itself, not of the folders in it. Nothing is written to any other row of the home screen.
 */
public final class FolderChannel {

    private static final Logger log = LoggerFactory.getLogger(FolderChannel.class);

    /** The setting; the key is that of the row of the original it replaces. */
    public static final String KEY_ENABLED = "enable_watch_next";

    private static final String KEY_SHOWN = "folder_channel_shown"; // what the row holds now
    private static final int MAX_FILES = 20;
    private static final int LOGO_SIZE = 160;

    // Only used on the thread of sExecutor
    private static String sListedFolder;                             // a network folder is only listed once
    private static List<MetaFile2> sListing;
    private static final Set<Long> sPicturesTried = new HashSet<>(); // some files have no picture to take

    private static final ExecutorService sExecutor = Executors.newSingleThreadExecutor(r -> {
        final Thread thread = new Thread(r, "FolderChannel");
        thread.setDaemon(true);
        return thread;
    });

    private static final class Item {
        long id = -1;   // in the database of the application, -1 for a file that was never played
        File file;      // on this device, null for a file on the network
        long frameId;   // names the frame taken from the file, see TvArtworkProvider.folderPictureFile()
        Uri uri;
        String title;
        int position, duration;
    }

    private FolderChannel() {}

    /** Brings the row up to date, or removes it if it is switched off. */
    public static void refresh(Context context) {
        if (context == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.O || !ArchosFeatures.isAndroidTV(context)) return;
        final Context app = context.getApplicationContext();
        sExecutor.execute(() -> {
            try {
                if (!PreferenceManager.getDefaultSharedPreferences(app).getBoolean(KEY_ENABLED, true)) {
                    remove(app);
                    return;
                }
                final FolderPath folder = LastFolderStore.getFolder(app);
                // Without a last folder, or while its drive is away, the row is empty: nothing in it would play
                final Uri uri = folder == null ? null : FolderLocation.toUri(folder.getLocation());
                final List<Item> files = uri == null ? new ArrayList<>() : findFiles(app, folder, uri);
                show(app, folder, files);
                final boolean playing = Player.sPlayer != null && Player.sPlayer.isPlaying();
                if (uri != null && FileUtils.isLocal(uri) && !playing && takePictures(app, files)) show(app, folder, files);
            } catch (Exception e) { // some TV systems have no home screen channels
                log.warn("refresh: {}", e.toString());
            }
        });
    }

    /** Makes the missing thumbnails. @return true if there are new ones */
    private static boolean takePictures(Context context, List<Item> files) {
        boolean taken = false;
        for (Item file : files) {
            if (getPicture(context, file) != null) continue;
            if (file.id != -1 && sPicturesTried.add(file.id)) {
                taken |= VideoStore.Video.Thumbnails.getThumbnail(context.getContentResolver(), file.id,
                        VideoStore.Video.Thumbnails.MINI_KIND, null, true) != null;
            } else if (file.file != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && sPicturesTried.add(-file.frameId)) {
                // Not in the database yet, so its thumbnails cannot be used: a frame of our own
                try (FileOutputStream out = new FileOutputStream(TvArtworkProvider.folderPictureFile(context, file.frameId))) {
                    ThumbnailUtils.createVideoThumbnail(file.file, new Size(480, 270), null)
                            .compress(Bitmap.CompressFormat.JPEG, 85, out);
                    taken = true;
                } catch (Exception e) {
                    log.info("takePictures: {} {}", file.title, e.toString());
                    TvArtworkProvider.folderPictureFile(context, file.frameId).delete();
                }
            }
        }
        // the frames of other folders are not needed any more
        final Set<String> kept = new HashSet<>();
        for (Item file : files) kept.add(file.frameId + ".jpg");
        final File[] frames = TvArtworkProvider.folderPictureFile(context, 0).getParentFile().listFiles();
        if (frames != null) {
            for (File frame : frames) {
                if (!kept.contains(frame.getName())) frame.delete();
            }
        }
        return taken;
    }

    /** The thumbnail of the database, else the frame taken here, else null. */
    private static Uri getPicture(Context context, Item file) {
        final Uri thumbnail = file.id == -1 ? null : findPicture(context, file.id);
        if (thumbnail != null) return thumbnail;
        return file.frameId != 0 && TvArtworkProvider.folderPictureFile(context, file.frameId).length() > 0
                ? TvArtworkProvider.folderPictureUri(context, file.frameId) : null;
    }

    /** The videos of the folder as the file browser lists them, null if it cannot be read now. */
    private static List<MetaFile2> list(FolderPath folder, Uri uri) {
        final boolean local = FileUtils.isLocal(uri);
        if (!local && folder.getLocation().equals(sListedFolder)) return sListing;
        List<MetaFile2> videos = null;
        try {
            videos = new ArrayList<>();
            for (MetaFile2 file : RawListerFactoryWithUpnp.getRawListerForUrl(uri).getFileList()) {
                if (file.isFile() && file.getMimeType() != null && file.getMimeType().startsWith("video/")) videos.add(file);
            }
            Collections.sort(videos, (x, y) -> x.getName().compareToIgnoreCase(y.getName()));
        } catch (Exception e) {
            log.info("list: {}", e.toString());
            videos = null;
        }
        if (!local) {
            sListedFolder = folder.getLocation();
            sListing = videos;
        }
        return videos;
    }

    /**
     * The files of the folder itself that are not watched to their end. The list comes from the
     * folder, not from the database: a file gets into the database only when it is first played.
     */
    private static List<Item> findFiles(Context context, FolderPath folder, Uri uri) {
        final List<Item> started = new ArrayList<>(), after = new ArrayList<>(), before = new ArrayList<>();
        final List<MetaFile2> listing = list(folder, uri);
        if (listing == null) return started;
        String prefix = VideoUtils.getMediaLibCompatibleFilepathFromUri(uri);
        if (!prefix.endsWith("/")) prefix += "/";
        final String lastPath = VideoUtils.getMediaLibCompatibleFilepathFromUri(LastFolderStore.getVideo(context));

        // What is known about the files that were played. Not LIKE: a name may hold its wildcards
        final String data = VideoStore.MediaColumns.DATA;
        final Map<String, Item> played = new HashMap<>();
        final Set<String> skipped = new HashSet<>(); // watched or hidden
        try (Cursor cursor = context.getContentResolver().query(VideoStore.Video.Media.EXTERNAL_CONTENT_URI,
                new String[]{VideoColumns._ID, data, VideoColumns.BOOKMARK, VideoColumns.DURATION, VideoColumns.CREDITS_START_MS,
                        VideoColumns.ARCHOS_TRAKT_SEEN, VideoColumns.ARCHOS_HIDDEN_BY_USER},
                "substr(" + data + ", 1, " + prefix.length() + ") = ?", new String[]{prefix}, null)) {
            while (cursor != null && cursor.moveToNext()) {
                final int position = cursor.getInt(2);
                final Item item = new Item();
                item.id = cursor.getLong(0);
                item.duration = cursor.getInt(3);
                item.position = Math.max(0, position);
                if (cursor.getInt(5) == 1 || cursor.getInt(6) != 0 || position == PlayerActivity.LAST_POSITION_END
                        || PlaybackWatched.reached(position, item.duration, cursor.getLong(4), false)) {
                    skipped.add(cursor.getString(1));
                } else {
                    played.put(cursor.getString(1), item);
                }
            }
        }
        for (MetaFile2 file : listing) {
            final String path = VideoUtils.getMediaLibCompatibleFilepathFromUri(file.getUri());
            if (skipped.contains(path)) continue;
            Item item = played.get(path);
            if (item == null) {
                // A UPnP file needs more than an address to be played: only once it was played from the browser
                if ("upnp".equals(uri.getScheme())) continue;
                item = new Item();
            }
            item.uri = file.getUri();
            if (FileUtils.isLocal(item.uri) && item.uri.getPath() != null) {
                item.file = new File(item.uri.getPath());
                item.frameId = 1 + Math.abs((long) (item.uri.getPath() + item.file.length()).hashCode());
            }
            item.title = FileUtils.stripExtensionFromName(file.getName());
            if (path.equals(lastPath)) {
                started.add(0, item);
            } else if (item.position > 0) {
                started.add(item);
            } else {
                (path.compareToIgnoreCase(lastPath) > 0 ? after : before).add(item);
            }
        }
        started.addAll(after);
        started.addAll(before);
        return started.size() > MAX_FILES ? started.subList(0, MAX_FILES) : started;
    }

    @SuppressLint("RestrictedApi") // the setters come from the library's restricted base classes
    private static void show(Context context, FolderPath folder, List<Item> files) {
        final String folderPath = folder == null ? "" : folder.toJson();
        final List<Uri> pictures = new ArrayList<>();
        final StringBuilder state = new StringBuilder(folderPath);
        for (Item file : files) {
            pictures.add(getPicture(context, file));
            state.append('\n').append(file.uri).append(' ').append(file.id).append(' ').append(file.position).append(' ').append(pictures.get(pictures.size() - 1));
        }
        final SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        final ContentResolver resolver = context.getContentResolver();
        long channelId = findChannel(resolver);
        if (channelId != -1 && state.toString().equals(prefs.getString(KEY_SHOWN, null))) return;
        if (channelId == -1) {
            if (files.isEmpty()) return;
            channelId = createChannel(context);
        }
        resolver.delete(TvContractCompat.buildPreviewProgramsUriForChannel(channelId), null, null);
        for (int i = 0; i < files.size(); i++) {
            final Item file = files.get(i);
            final Uri picture = pictures.get(i);
            final Intent intent = new Intent(Intent.ACTION_VIEW)
                    .setClass(context, PlayerActivity.class)
                    .setData(file.id != -1
                            ? ContentUris.withAppendedId(VideoStore.Video.Media.EXTERNAL_CONTENT_URI, file.id) : file.uri)
                    .putExtra(PlayerActivity.RESUME, PlayerActivity.RESUME_FROM_LAST_POS)
                    .putExtra(PlayerService.EXTRA_FOLDER_PATH, folderPath)
                    .setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP);
            final PreviewProgram.Builder program = new PreviewProgram.Builder()
                    .setChannelId(channelId)
                    .setType(TvContractCompat.PreviewPrograms.TYPE_CLIP)
                    .setTitle(file.title)
                    .setDescription(folder.getTitle())
                    .setPosterArtUri(picture != null ? picture : TvArtworkProvider.posterUri(context, false, 0))
                    .setPosterArtAspectRatio(TvContractCompat.PreviewPrograms.ASPECT_RATIO_16_9)
                    .setIntentUri(Uri.parse(intent.toUri(Intent.URI_INTENT_SCHEME)))
                    .setWeight(files.size() - i);
            if (file.duration > 0) program.setDurationMillis(file.duration);
            if (file.position > 0) program.setLastPlaybackPositionMillis(file.position);
            resolver.insert(TvContractCompat.PreviewPrograms.CONTENT_URI, program.build().toContentValues());
        }
        prefs.edit().putString(KEY_SHOWN, state.toString()).apply();
        log.info("show: {} files", files.size());
    }

    private static void remove(Context context) {
        context.getContentResolver().delete(TvContractCompat.Channels.CONTENT_URI, null, null);
        PreferenceManager.getDefaultSharedPreferences(context).edit().remove(KEY_SHOWN).apply();
    }

    /** The thumbnail of a video, null if there is none yet. */
    private static Uri findPicture(Context context, long videoId) {
        final Uri uri = VideoStore.Video.Thumbnails.EXTERNAL_CONTENT_URI.buildUpon()
                .appendQueryParameter("orig_id", Long.toString(videoId)).build();
        try (Cursor cursor = context.getContentResolver().query(uri,
                new String[]{VideoStore.Video.Thumbnails._ID}, null, null, null)) {
            return cursor != null && cursor.moveToFirst() ? TvArtworkProvider.thumbnailUri(context, cursor.getLong(0)) : null;
        }
    }

    private static long findChannel(ContentResolver resolver) {
        // the provider only returns the channels of the application itself
        try (Cursor cursor = resolver.query(TvContractCompat.Channels.CONTENT_URI,
                new String[]{TvContractCompat.Channels._ID}, null, null, null)) {
            return cursor != null && cursor.moveToFirst() ? cursor.getLong(0) : -1;
        }
    }

    private static long createChannel(Context context) {
        final ContentResolver resolver = context.getContentResolver();
        // Drop what the original application had put into the system's "Continue watching" row
        resolver.delete(TvContractCompat.WatchNextPrograms.CONTENT_URI, null, null);
        final Intent launch = context.getPackageManager().getLeanbackLaunchIntentForPackage(context.getPackageName());
        final Channel channel = new Channel.Builder()
                .setType(TvContractCompat.Channels.TYPE_PREVIEW)
                .setDisplayName(context.getString(R.string.nova))
                .setAppLinkIntentUri(Uri.parse(launch.toUri(Intent.URI_INTENT_SCHEME)))
                .build();
        final long id = ContentUris.parseId(resolver.insert(TvContractCompat.Channels.CONTENT_URI, channel.toContentValues()));
        final Drawable icon = ContextCompat.getDrawable(context, R.mipmap.nova);
        final Bitmap logo = Bitmap.createBitmap(LOGO_SIZE, LOGO_SIZE, Bitmap.Config.ARGB_8888);
        icon.setBounds(0, 0, LOGO_SIZE, LOGO_SIZE);
        icon.draw(new Canvas(logo));
        ChannelLogoUtils.storeChannelLogo(context, id, logo);
        // The first channel of an application is shown without asking, if the launcher allows it at all
        TvContractCompat.requestChannelBrowsable(context, id);
        log.info("createChannel: {}", id);
        return id;
    }
}
