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
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.leanback.widget.BaseCardView;
import androidx.leanback.widget.Presenter;

import com.archos.mediacenter.video.R;
import com.archos.mediacenter.video.utils.ThemeManager;

import java.util.function.Consumer;

/** A favorite folder on the main screen: what it is on, its name and where it is. */
public final class FavoritePresenter extends Presenter {

    private static final float UNAVAILABLE_ALPHA = 0.4f;

    private final Consumer<FolderPath> mOnLongClick;

    public FavoritePresenter(Consumer<FolderPath> onLongClick) {
        mOnLongClick = onLongClick;
    }

    @Override
    public ViewHolder onCreateViewHolder(ViewGroup parent) {
        final BaseCardView card = new BaseCardView(parent.getContext());
        card.setFocusable(true);
        card.setFocusableInTouchMode(true);
        final View content = LayoutInflater.from(parent.getContext()).inflate(R.layout.leanback_favorite, card, false);
        card.addView(content);
        return new ViewHolder(card);
    }

    @Override
    public void onBindViewHolder(ViewHolder viewHolder, Object item) {
        final FolderPath folder = (FolderPath) item;
        final View view = viewHolder.view;
        final Context context = view.getContext();
        final boolean available = FolderOpener.isAvailable(folder);
        final ImageView icon = view.findViewById(R.id.image);
        final TextView path = view.findViewById(R.id.path);

        view.findViewById(R.id.image_container).setBackgroundColor(
                ThemeManager.getInstance(context).getLeanbackHeaderColor());
        icon.setImageResource(FolderLocation.iconOf(folder.getLocation()));
        icon.setAlpha(available ? 1f : UNAVAILABLE_ALPHA);
        ((TextView) view.findViewById(R.id.name)).setText(folder.getTitle());
        path.setText(available ? folder.getParentsText() : context.getString(R.string.favorite_unavailable));
        view.setOnLongClickListener(v -> {
            mOnLongClick.accept(folder);
            return true;
        });
    }

    @Override
    public void onUnbindViewHolder(ViewHolder viewHolder) {
        viewHolder.view.setOnLongClickListener(null);
    }
}
