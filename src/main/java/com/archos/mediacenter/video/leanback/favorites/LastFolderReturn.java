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
import android.content.Intent;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import com.archos.mediacenter.filecoreextension.upnp2.RawListerFactoryWithUpnp;
import com.archos.mediacenter.filecoreextension.upnp2.UpnpServiceManager;
import com.archos.mediacenter.video.leanback.filebrowsing.ListingActivity;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * On entering the app, opens the folder the last video was started from (LastFolderStore).
 *
 * The drive may still be mounting, or the server waking up, so it is waited for a little while the
 * main screen stays usable. Whatever the user presses in the meantime wins: the folder is then not
 * opened. If it does not show up in time, nothing happens and nothing is forgotten.
 */
public final class LastFolderReturn {

    private static final Logger log = LoggerFactory.getLogger(LastFolderReturn.class);

    private static final long DRIVE_TIMEOUT_MS = 20000;
    private static final long DRIVE_POLL_MS = 500;
    private static final long NETWORK_TIMEOUT_MS = 10000;

    private static boolean sEntered; // the app came to the front and no screen has used that yet

    private final Activity mActivity;
    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private int mGeneration; // bumped to drop what is still under way

    public LastFolderReturn(Activity activity) {
        mActivity = activity;
    }

    /** The app came to the front. */
    public static void onAppEntered() {
        sEntered = true;
    }

    /** Another screen of the app than the main one is shown: the user is already somewhere. */
    public static void onOtherScreenShown() {
        sEntered = false;
    }

    /** The main screen is shown. */
    public void onMainScreenShown() {
        if (!sEntered) return;
        sEntered = false;
        cancel();
        if (!LastFolderStore.isEnabled(mActivity)) return;
        final FolderPath folder = LastFolderStore.getFolder(mActivity);
        if (folder == null) return;
        if (FolderLocation.isLocal(folder.getLocation())) {
            waitForDrive(folder, mGeneration, SystemClock.elapsedRealtime() + DRIVE_TIMEOUT_MS);
        } else {
            waitForServer(folder, mGeneration);
        }
    }

    /** The user pressed something, or the main screen is no longer shown. */
    public void cancel() {
        mGeneration++;
        mHandler.removeCallbacksAndMessages(null);
    }

    private void waitForDrive(FolderPath folder, int generation, long deadline) {
        if (generation != mGeneration) return;
        // The folder may have been deleted since: the nearest one above it that still exists
        for (FolderPath f = folder; f != null; f = f.parent()) {
            if (FolderOpener.isAvailable(f)) {
                open(f);
                return;
            }
        }
        if (SystemClock.elapsedRealtime() < deadline) {
            mHandler.postDelayed(() -> waitForDrive(folder, generation, deadline), DRIVE_POLL_MS);
        } else {
            log.info("waitForDrive: not connected, staying on the main screen");
        }
    }

    private void waitForServer(FolderPath folder, int generation) {
        final long deadline = SystemClock.elapsedRealtime() + NETWORK_TIMEOUT_MS;
        final Thread thread = new Thread(() -> {
            final FolderPath found = findOnServer(folder, deadline);
            mHandler.post(() -> {
                if (generation != mGeneration) return;
                if (found == null || SystemClock.elapsedRealtime() > deadline) {
                    log.info("waitForServer: not reachable, staying on the main screen");
                } else {
                    open(found);
                }
            });
        }, "LastFolderReturn");
        thread.setDaemon(true);
        thread.start();
    }

    /** The folder, or the nearest one above it if it is gone; null if the server does not answer in time. */
    private FolderPath findOnServer(FolderPath folder, long deadline) {
        while (SystemClock.elapsedRealtime() < deadline) {
            for (FolderPath f = folder; f != null && SystemClock.elapsedRealtime() < deadline; f = f.parent()) {
                if (!canList(f)) continue;
                // The server may only just have woken up: ask for the folder itself once more
                return f != folder && canList(folder) ? folder : f;
            }
            SystemClock.sleep(DRIVE_POLL_MS);
        }
        return null;
    }

    /** Asks the way the file browser does: some servers answer "no" to a mere "does this folder exist". */
    private boolean canList(FolderPath folder) {
        final Uri uri = FolderLocation.toUri(folder.getLocation());
        if (uri == null) return false;
        try {
            if ("upnp".equals(uri.getScheme())) {
                // A UPnP folder cannot be asked for on its own, only its server
                return UpnpServiceManager.startServiceIfNeeded(mActivity.getApplicationContext())
                        .getDeviceByKey_blocking(Integer.parseInt(uri.getHost()), (int) NETWORK_TIMEOUT_MS) != null;
            }
            return RawListerFactoryWithUpnp.getRawListerForUrl(uri).getFileList() != null;
        } catch (Exception e) {
            log.info("canList: {} {}", folder.getLocation(), e.toString());
            return false;
        }
    }

    private void open(FolderPath folder) {
        final Intent intent = FolderOpener.createIntent(mActivity, folder, true);
        if (intent == null) return;
        intent.putExtra(ListingActivity.EXTRA_FOCUS_LAST_VIDEO, true);
        mActivity.startActivity(intent);
    }
}
