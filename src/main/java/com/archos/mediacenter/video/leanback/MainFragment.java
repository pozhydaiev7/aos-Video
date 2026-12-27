// Copyright 2017 Archos SA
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

package com.archos.mediacenter.video.leanback;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.leanback.app.BackgroundManager;
import androidx.leanback.app.BrowseSupportFragment;
import androidx.leanback.widget.ArrayObjectAdapter;
import androidx.leanback.widget.ClassPresenterSelector;
import androidx.leanback.widget.HeaderItem;
import androidx.leanback.widget.IconItemRowPresenter;
import androidx.leanback.widget.ListRow;
import androidx.leanback.widget.ListRowPresenter;
import androidx.leanback.widget.RowHeaderPresenter;

import com.archos.filecorelibrary.ExtStorageManager;
import com.archos.filecorelibrary.ExtStorageReceiver;
import com.archos.mediacenter.video.CustomApplication;
import com.archos.mediacenter.video.DensityTweak;
import com.archos.mediacenter.video.R;
import com.archos.mediacenter.video.browser.MainActivity;
import com.archos.mediacenter.video.leanback.adapter.object.Box;
import com.archos.mediacenter.video.leanback.adapter.object.Icon;
import com.archos.mediacenter.video.leanback.channels.FolderChannel;
import com.archos.mediacenter.video.leanback.favorites.FavoriteMenu;
import com.archos.mediacenter.video.leanback.favorites.FavoritePresenter;
import com.archos.mediacenter.video.leanback.favorites.FavoritesStore;
import com.archos.mediacenter.video.leanback.favorites.FolderOpener;
import com.archos.mediacenter.video.leanback.favorites.FolderPath;
import com.archos.mediacenter.video.leanback.filebrowsing.ExtStorageListingActivity;
import com.archos.mediacenter.video.leanback.filebrowsing.LocalListingActivity;
import com.archos.mediacenter.video.leanback.network.NetworkRootActivity;
import com.archos.mediacenter.video.leanback.overlay.Overlay;
import com.archos.mediacenter.video.leanback.presenter.BoxItemPresenter;
import com.archos.mediacenter.video.leanback.presenter.IconItemPresenter;
import com.archos.mediacenter.video.player.PrivateMode;
import com.archos.mediacenter.video.utils.PrivateModeUIHelper;
import com.archos.mediacenter.video.utils.ThemeManager;
import com.archos.mediacenter.video.utils.VideoPreferencesCommon;
import com.archos.mediacenter.video.utils.WebUtils;
import com.archos.mediaprovider.video.NetworkAutoRefresh;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * The main screen: the favorite folders, the storages and the settings. NOVA Subs is a player for
 * files, so the library of the original (movies, shows, recently added and played) is not here.
 */
public class MainFragment extends BrowseSupportFragment {

    private static final int ROW_ID_FAVORITES = 1;
    private static final int ROW_ID_FILES = 2;
    private static final int ROW_ID_PREFERENCES = 3;

    private ArrayObjectAdapter mRowsAdapter;
    private ArrayObjectAdapter mFavoritesAdapter;
    private ArrayObjectAdapter mFilesAdapter;
    private ArrayObjectAdapter mPreferencesAdapter;
    private ListRow mFavoritesRow;
    private String mFavoritesShown = ""; // what the row holds now, to leave it alone while nothing changes

    private Overlay mOverlay;
    private String mLocale;
    private SharedPreferences.OnSharedPreferenceChangeListener mThemeChangeListener;

    private final BroadcastReceiver mStorageReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            updateStorages();
            FolderChannel.refresh(context);
        }
    };

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        mLocale = CustomApplication.getUiLocale(getContext());
    }

    @Override
    public void onViewCreated(@NonNull View view, Bundle savedInstanceState) {
        CustomApplication.loadLocale(getResources());
        super.onViewCreated(view, savedInstanceState);
        PrivateModeUIHelper.addPrivateModeIndicator(requireActivity(), view);
        mOverlay = new Overlay(this);

        setBadgeDrawable(ContextCompat.getDrawable(requireActivity(), R.drawable.leanback_title));
        setHeadersState(HEADERS_ENABLED);
        setHeadersTransitionOnBackEnabled(true);
        refreshTheme();
        mThemeChangeListener = (preferences, key) -> {
            if (VideoPreferencesCommon.KEY_APP_THEME.equals(key)) refreshTheme();
        };
        ThemeManager.getInstance(requireActivity()).registerThemeChangeListener(mThemeChangeListener);

        loadRows();
        setOnItemViewClickedListener((itemViewHolder, item, rowViewHolder, row) -> {
            if (item instanceof FolderPath) {
                openFavorite((FolderPath) item);
            } else if (item instanceof Box) {
                openStorage((Box) item);
            } else if (item instanceof Icon) {
                onIconClicked((Icon) item);
            }
        });
    }

    @Override
    public void onDestroyView() {
        mOverlay.destroy();
        ThemeManager.getInstance(requireActivity()).unregisterThemeChangeListener(mThemeChangeListener);
        super.onDestroyView();
    }

    @Override
    public void onResume() {
        super.onResume();
        CustomApplication.loadLocale(getResources());
        if (!Objects.equals(mLocale, CustomApplication.getUiLocale(getContext()))) requireActivity().recreate();
        mOverlay.resume();
        updateBackground();
        updatePrivateModeIcon();
        updateStorages(); // a drive may have come or gone meanwhile

        final IntentFilter filter = new IntentFilter(ExtStorageReceiver.ACTION_MEDIA_MOUNTED);
        filter.addAction(ExtStorageReceiver.ACTION_MEDIA_UNMOUNTED);
        filter.addAction(ExtStorageReceiver.ACTION_MEDIA_CHANGED);
        filter.addDataScheme("file");
        filter.addDataScheme(ExtStorageReceiver.ARCHOS_FILE_SCHEME);
        ContextCompat.registerReceiver(requireActivity(), mStorageReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED);
    }

    @Override
    public void onPause() {
        requireActivity().unregisterReceiver(mStorageReceiver);
        mOverlay.pause();
        super.onPause();
    }

    // ---- look ---------------------------------------------------------------------------------

    /** Called when the theme changes. */
    public void refreshTheme() {
        setBrandColor(ThemeManager.getInstance(requireActivity()).getLeanbackHeaderColor());
        updateBackground();
    }

    private void updateBackground() {
        final Activity activity = requireActivity();
        final ThemeManager theme = ThemeManager.getInstance(activity);
        final int color = PrivateMode.isActive() ? theme.getPrivateModeColor() : theme.getLeanbackBackgroundColor();
        final BackgroundManager background = BackgroundManager.getInstance(activity);
        if (!background.isAttached()) background.attach(activity.getWindow());
        background.setColor(color);
        background.setDrawable(new ColorDrawable(color));
        final View root = getView();
        PrivateModeUIHelper.updatePrivateModeIndicator(root);
        // Leanback's right panel is backed by browse_frame
        final View frame = root != null ? root.findViewById(androidx.leanback.R.id.browse_frame) : null;
        if (frame != null) frame.setBackgroundColor(color);
    }

    // ---- rows ---------------------------------------------------------------------------------

    private void loadRows() {
        final ListRowPresenter rowPresenter = new ListRowPresenter();
        rowPresenter.setHeaderPresenter(new RowHeaderPresenter());
        final IconItemRowPresenter iconRowPresenter = new IconItemRowPresenter();
        iconRowPresenter.setHeaderPresenter(new RowHeaderPresenter());
        final ClassPresenterSelector rowPresenters = new ClassPresenterSelector();
        rowPresenters.addClassPresenter(ListRow.class, rowPresenter);
        rowPresenters.addClassPresenter(IconListRow.class, iconRowPresenter);
        mRowsAdapter = new ArrayObjectAdapter(rowPresenters);

        mFavoritesShown = "";
        mFavoritesAdapter = new ArrayObjectAdapter(new FavoritePresenter(this::showFavoriteMenu));
        mFavoritesRow = new ListRow(ROW_ID_FAVORITES, new HeaderItem(getString(R.string.favorites_title)), mFavoritesAdapter);

        mFilesAdapter = new ArrayObjectAdapter(new BoxItemPresenter() {
            @Override
            public void onBindViewHolder(ViewHolder viewHolder, Object item) {
                super.onBindViewHolder(viewHolder, item);
                final Box box = (Box) item;
                // Only a drive itself: the other boxes are not folders
                viewHolder.view.setOnLongClickListener(box.getPath() == null ? null : v -> {
                    showFavoriteMenu(FolderPath.root(Uri.fromFile(new File(box.getPath())), box.getName()));
                    return true;
                });
                viewHolder.view.setLongClickable(box.getPath() != null);
            }
        });
        mRowsAdapter.add(new ListRow(ROW_ID_FILES, new HeaderItem(getString(R.string.leanback_browsing)), mFilesAdapter));

        mPreferencesAdapter = new ArrayObjectAdapter(new IconItemPresenter());
        mPreferencesAdapter.add(new Icon(Icon.ID.PREFERENCES, getString(R.string.preferences), R.drawable.ic_cog_outline));
        mPreferencesAdapter.add(new Icon(Icon.ID.RESCAN, getString(R.string.rescan), R.drawable.filetype_new_rescan));
        mPreferencesAdapter.add(new Icon(Icon.ID.PRIVATE_MODE, getString(R.string.private_mode_is_on),
                getString(R.string.private_mode_is_off), R.drawable.ic_incognito, R.drawable.ic_incognito_off, PrivateMode.isActive()));
        mPreferencesAdapter.add(new Icon(Icon.ID.LEGACY_UI, getString(R.string.leanback_legacy_ui), R.drawable.ic_tablet_cellphone));
        mPreferencesAdapter.add(new Icon(Icon.ID.HELP_FAQ, getString(R.string.help_faq), R.drawable.ic_help_circle));
        // An IconListRow, for its own presenter (see above)
        mRowsAdapter.add(new IconListRow(ROW_ID_PREFERENCES, new HeaderItem(getString(R.string.preferences)), mPreferencesAdapter));

        updateStorages(); // before the adapter is attached: the first row gets the focus
        setAdapter(mRowsAdapter);
    }

    private void updateStorages() {
        final ExtStorageManager storage = ExtStorageManager.getExtStorageManager();
        final List<Box> boxes = new ArrayList<>();
        boxes.add(new Box(Box.ID.NETWORK, getString(R.string.network_storage), R.drawable.filetype_new_server));
        boxes.add(new Box(Box.ID.FOLDERS, getString(R.string.internal_storage), R.drawable.filetype_new_folder));
        for (String path : storage.getExtSdcards()) {
            boxes.add(new Box(Box.ID.SDCARD, getString(R.string.sd_card_storage) + describe(storage, path), R.drawable.filetype_new_sdcard, path));
        }
        for (String path : storage.getExtUsbStorages()) {
            boxes.add(new Box(Box.ID.USB, getString(R.string.usb_host_storage) + describe(storage, path), R.drawable.filetype_new_usb, path));
        }
        for (String path : storage.getExtOtherStorages()) {
            boxes.add(new Box(Box.ID.OTHER, getString(R.string.other_storage) + describe(storage, path), R.drawable.filetype_new_folder, path));
        }
        if (!isShowing(boxes)) { // else the focus would jump back to the first box for nothing
            mFilesAdapter.clear();
            mFilesAdapter.addAll(0, boxes);
        }
        updateFavorites();
    }

    /** ": label (description)" of a drive, as much of it as is known. */
    private static String describe(ExtStorageManager storage, String path) {
        final String label = storage.getVolumeLabel(path);
        final String description = storage.getVolumeDesc(path);
        final boolean hasLabel = label != null && !label.isEmpty();
        final boolean hasDescription = description != null && !description.isEmpty();
        if (hasLabel) return ": " + label + (hasDescription ? " (" + description + ")" : "");
        return hasDescription ? ": " + description : "";
    }

    private boolean isShowing(List<Box> boxes) {
        if (mFilesAdapter.size() != boxes.size()) return false;
        for (int i = 0; i < boxes.size(); i++) {
            final Box shown = (Box) mFilesAdapter.get(i);
            final Box box = boxes.get(i);
            if (shown.getBoxId() != box.getBoxId() || !Objects.equals(shown.getName(), box.getName())
                    || !Objects.equals(shown.getPath(), box.getPath())) return false;
        }
        return true;
    }

    /** Shows the favorite folders and which of them can be opened now; there is no row without favorites. */
    private void updateFavorites() {
        final List<FolderPath> favorites = FavoritesStore.load(requireContext());
        final StringBuilder shown = new StringBuilder();
        for (FolderPath favorite : favorites) {
            shown.append(favorite.getLocation()).append(FolderOpener.isAvailable(favorite)).append('\n');
        }
        if (!shown.toString().equals(mFavoritesShown)) { // else the focus would be lost for nothing
            mFavoritesShown = shown.toString();
            mFavoritesAdapter.clear();
            mFavoritesAdapter.addAll(0, favorites);
        }
        final boolean isThere = mRowsAdapter.indexOf(mFavoritesRow) >= 0;
        if (isThere == !favorites.isEmpty()) return;
        final int selected = getSelectedPosition();
        if (isThere) {
            mRowsAdapter.remove(mFavoritesRow);
            if (getAdapter() != null) setSelectedPosition(Math.max(0, selected - 1), false);
        } else {
            mRowsAdapter.add(0, mFavoritesRow);
            if (getAdapter() != null) setSelectedPosition(selected + 1, false); // the row the user is on
        }
    }

    // ---- clicks -------------------------------------------------------------------------------

    private void showFavoriteMenu(FolderPath folder) {
        FavoriteMenu.show(requireActivity(), folder, this::updateFavorites);
    }

    private void openFavorite(FolderPath favorite) {
        final Intent intent = FolderOpener.isAvailable(favorite)
                ? FolderOpener.createIntent(requireActivity(), favorite, false) : null;
        if (intent != null) {
            startActivity(intent);
        } else {
            Toast.makeText(requireActivity(), R.string.favorite_unavailable, Toast.LENGTH_SHORT).show();
        }
    }

    private void openStorage(Box box) {
        switch (box.getBoxId()) {
            case NETWORK -> startActivity(new Intent(requireActivity(), NetworkRootActivity.class));
            case FOLDERS -> startActivity(new Intent(requireActivity(), LocalListingActivity.class));
            default -> {
                final Intent intent = new Intent(requireActivity(), ExtStorageListingActivity.class);
                intent.putExtra(ExtStorageListingActivity.MOUNT_POINT, box.getPath());
                intent.putExtra(ExtStorageListingActivity.STORAGE_NAME, box.getName());
                startActivity(intent);
            }
        }
    }

    private void onIconClicked(Icon icon) {
        final Activity activity = requireActivity();
        switch (icon.getId()) {
            case PREFERENCES -> ((MainActivityLeanback) activity).startPreferencesActivity();
            case RESCAN -> NetworkAutoRefresh.forceRescan(activity);
            case PRIVATE_MODE -> {
                if (!PrivateMode.isActive() && PrivateMode.canShowDialog(activity)) PrivateMode.showDialog(activity);
                PrivateMode.toggle(activity);
                updatePrivateModeIcon();
                updateBackground();
            }
            case LEGACY_UI -> {
                new DensityTweak(activity).temporaryRestoreDefaultDensity();
                startActivity(new Intent(activity, MainActivity.class));
            }
            case HELP_FAQ -> WebUtils.openWebLink(activity, getString(R.string.faq_url));
            default -> { }
        }
    }

    private void updatePrivateModeIcon() {
        for (int i = 0; i < mPreferencesAdapter.size(); i++) {
            final Icon icon = (Icon) mPreferencesAdapter.get(i);
            if (icon.getId() == Icon.ID.PRIVATE_MODE && icon.isActive() != PrivateMode.isActive()) {
                icon.setActive(PrivateMode.isActive());
                mPreferencesAdapter.replace(i, icon);
            }
        }
    }
}
