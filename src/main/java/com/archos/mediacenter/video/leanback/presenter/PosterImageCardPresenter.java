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

package com.archos.mediacenter.video.leanback.presenter;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.LayerDrawable;
import android.net.Uri;

import androidx.core.content.ContextCompat;
import androidx.preference.PreferenceManager;
import androidx.leanback.widget.BaseCardView;
import androidx.leanback.widget.ImageCardView;
import androidx.leanback.widget.Presenter;

import android.util.Log;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import com.archos.filecorelibrary.MetaFile2;
import com.archos.filecorelibrary.FileUtils;
import com.archos.mediacenter.video.R;
import com.archos.mediacenter.video.browser.adapters.object.Collection;
import com.archos.mediacenter.video.utils.ThemeManager;
import com.archos.mediacenter.video.browser.adapters.object.Episode;
import com.archos.mediacenter.video.browser.adapters.object.Movie;
import com.archos.mediacenter.video.browser.adapters.object.Tvshow;
import com.archos.mediacenter.video.browser.adapters.object.Video;
import com.archos.mediacenter.video.leanback.UnavailablePosterBroadcastReceiver;
import com.archos.mediacenter.video.picasso.ThumbnailRequestHandler;
import com.archos.mediacenter.video.player.PlayerActivity;
import com.archos.mediaprovider.video.VideoProvider;
import com.squareup.picasso.Picasso;
import com.squareup.picasso.Target;

import java.util.ArrayList;

/**
 * Display a video, a movie, an episode (Poster or Thumbnail), a TvShow (Poster), or a Movie Collection (Poster)
 * using a regular ImageCardView
 * Created by vapillon on 10/04/15.
 */
public class PosterImageCardPresenter extends Presenter {

    private static final String TAG = "PosterImageCardPresenter";
    private static final boolean DBG = false;

    public enum EpisodeDisplayMode {
        FOR_GENERAL_LIST,
        FOR_SEASON_LIST
    }

    final EpisodeDisplayMode mEpisodeDisplayMode;
    final Drawable mErrorDrawable;

    protected Context mContext;

    private View.OnLongClickListener mLongClickListener;

    public class VideoViewHolder extends ViewHolder {
        private final View mOccurenciesView;
        private final ImageView mWatchedIcon;
        private CustomImageCardview mCardView;
        private View mProgressBar;
        private PicassoImageCardViewTarget mImageCardViewTarget;

        public VideoViewHolder(Context context) {
            super(new CustomImageCardview(context));
            mOccurenciesView=  LayoutInflater.from(mContext).inflate(R.layout.leanback_video_occurencies, mCardView, false);
            mOccurenciesView.setVisibility(View.INVISIBLE);
            mCardView = (CustomImageCardview)view;

            mCardView.addViewToRoot(mOccurenciesView);
            // A view of its own, not a layer of the poster: files without a poster have the mark too
            mWatchedIcon = new ImageView(context);
            final FrameLayout.LayoutParams iconParams = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
            final int iconMargin = context.getResources().getDimensionPixelSize(R.dimen.watched_mark_margin);
            iconParams.setMargins(iconMargin, iconMargin, iconMargin, iconMargin);
            mWatchedIcon.setLayoutParams(iconParams);
            mCardView.addViewToRoot(mWatchedIcon);
            mCardView.setMainImageDimensions(getFileWidth(context), getFileHeight(context));
            mCardView.setMainImage(new ColorDrawable(ContextCompat.getColor(context, R.color.lb_basic_card_bg_color)));
            mCardView.getMainImageView().setBackgroundColor(ThemeManager.getInstance(context).getGridItemBackgroundColor());
            mCardView.setFocusable(true);
            mCardView.setFocusableInTouchMode(true);

            View progressGroup = LayoutInflater.from(mContext).inflate(R.layout.leanback_resume, mCardView, false);
            mProgressBar = progressGroup.findViewById(R.id.resume_bar);
            // Set progressbar to 0 by default
            mProgressBar.getLayoutParams().width = 0;
            BaseCardView.LayoutParams lp = new BaseCardView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.viewType = BaseCardView.LayoutParams.VIEW_TYPE_INFO;
            mCardView.addView(progressGroup, mCardView.getChildCount(), lp);

            mImageCardViewTarget = new PicassoImageCardViewTarget(mCardView);
        }

        public void setOccurencies(int occurencies){
            if(occurencies>1)
                mOccurenciesView.setVisibility(View.VISIBLE);
            else
                mOccurenciesView.setVisibility(View.INVISIBLE);
            ((TextView)mOccurenciesView.findViewById(R.id.occurencies_text_view)).setText(String.valueOf(occurencies));
        }

        /** The mark in the corner: a check when watched, a half filled circle when only started. */
        public void setWatchState(boolean watched, boolean started) {
            mWatchedIcon.setImageResource(PresenterUtils.getWatchMark(watched, started));
        }

        /** A file name gets two lines: episodes often differ only at the end of it. */
        public void setFileName(String name) {
            mCardView.setTitleText(name);
            mCardView.setContentText("");
            setTitleLines(2);
        }

        void setTitleLines(int lines) {
            final TextView title = mCardView.findViewById(R.id.title_text);
            final View content = mCardView.findViewById(R.id.content_text);
            if (title != null) title.setLines(lines); // always as high, or the rows of the grid do not line up
            if (content != null) content.setVisibility(lines > 1 ? View.GONE : View.VISIBLE);
        }

        public ImageCardView getImageCardView() {
            return mCardView;
        }

        /**
         * non blocking (using Picasso to load the Uri)
         *
         * @param imageUri
         */
        protected void updateCardView(Uri imageUri, long videoId) {
            if(!(mImageCardViewTarget.getLastUri()!=null&&mImageCardViewTarget.getLastUri().equals(imageUri) && mImageCardViewTarget.isLastStateError())) {

                mImageCardViewTarget.setLastUri(imageUri);
                int width = getFileWidth(mContext);
                int height = getFileHeight(mContext);
                mCardView.setMainImageDimensions(width, height);
                mImageCardViewTarget.setVideoId(videoId);

                // Safe Fidelity Target: request 1.6x resize during decode.
                // This ensures Picasso doesn't use inSampleSize=2 for w780 sources (780/416 = 1.87 ratio),
                // preserving full detail for our high-quality software filter.
                int decodeWidth = (int) (width * 1.6f);
                int decodeHeight = (int) (height * 1.6f);

                Picasso.get()
                        // must use an Uri here, does not work with path only
                        .load(imageUri)
                        .config(Bitmap.Config.ARGB_8888)
                        .resize(decodeWidth, decodeHeight)
                        .centerCrop()
                        .onlyScaleDown()
                        .transform(new com.archos.mediacenter.video.picasso.FidelityTransformation(width, height))
                        .noFade()
                        .error(mErrorDrawable)
                        .into(mImageCardViewTarget);
            }
            //if last update of vh failed with the same uri
            else
                updateCardView(mErrorDrawable);

        }

        /**
         * empty is 0, full is 100, one third is 33.333333f
         * @param resumePointInPercent
         */
        public void setResumeInPercent(float resumePointInPercent) {
            // the use of getWidth() below is not very generic, but I tried getMeasuredWidth() and it is sometimes not set yet (race...)
            mProgressBar.getLayoutParams().width = (int)(getFileWidth(mContext) * resumePointInPercent / 100f);
            mProgressBar.requestLayout();
        }

        public void updateCardView(Drawable drawable) {
            if(mCardView.getMainImage()!=drawable){
                mCardView.setMainImageScaleType(ImageView.ScaleType.CENTER);
                mCardView.setMainImage(drawable, false);
            }
        }
    }

    /** Files have the shape of the frame shown on them. */
    private static int getFileWidth(Context context) {
        return context.getResources().getDimensionPixelSize(R.dimen.file_card_width);
    }

    private static int getFileHeight(Context context) {
        return context.getResources().getDimensionPixelSize(R.dimen.file_card_height);
    }

    /** Whether folders are shown among files: their cards are as high then. */
    protected boolean isAmongFiles() {
        return false;
    }

    public PosterImageCardPresenter(Context context) {
        super();
        mEpisodeDisplayMode = EpisodeDisplayMode.FOR_GENERAL_LIST; // default
        mErrorDrawable = ContextCompat.getDrawable(context, R.drawable.filetype_new_video);
    }

    public PosterImageCardPresenter(Context context, EpisodeDisplayMode displayMode) {
        super();
        mEpisodeDisplayMode = displayMode;
        mErrorDrawable = ContextCompat.getDrawable(context, R.drawable.filetype_new_video);
    }

    public PosterImageCardPresenter(Context context, View.OnLongClickListener longClickListener) {
        this(context);
        mLongClickListener = longClickListener;
    }

    @Override
    public ViewHolder onCreateViewHolder(ViewGroup parent) {
        mContext = parent.getContext();
        VideoViewHolder vh = getVideoViewHolder(parent.getContext());
        return vh;
    }

    private VideoViewHolder getVideoViewHolder(Context context) {
        return new VideoViewHolder(context);
    }

    @Override
    public void onBindViewHolder(ViewHolder viewHolder, Object item) {
        VideoViewHolder vh = (VideoViewHolder)viewHolder;

        if (item instanceof Video) {
            bindVideo(vh, (Video) item);
        }
        else if (item instanceof Tvshow) {
            bindTvshow(vh, (Tvshow) item);
        }
        else if (item instanceof Collection) {
            bindCollection(vh, (Collection) item);
        }
        else if (item instanceof MetaFile2) {
            bindMetaFile(vh, (MetaFile2)item);
        }
        else {
            throw new IllegalArgumentException("PosterPresenter do not handle this object: "+item);
        }
    }

    private void bindVideo(VideoViewHolder vh, Video video) {
        final ImageCardView card = vh.getImageCardView();

        int resumeMs = video.getResumeMs();
        int durationMs = video.getDurationMs();
        int progress = 0;
        if (durationMs != 0)
            progress = (int) ((double) resumeMs / (double) durationMs * 100);
        if (DBG) Log.d(TAG, "bindVideo: resumeMs " + resumeMs + ", durationMs " +
                durationMs + ", progess " + progress + "%");
        vh.setWatchState(PresenterUtils.isWatched(video), PresenterUtils.isStarted(video));
        vh.setTitleLines(1);

        Uri posterUri = video.getPosterUri();
        boolean isStill = false;
        if (video instanceof Episode) {
            // Special TvShow episode binding
            Episode episode = (Episode)video;
            Resources r = card.getResources();
            String episodeName = episode.getName();
            if (episodeName==null) episodeName="";
            switch (mEpisodeDisplayMode) {
                case FOR_GENERAL_LIST:
                    card.setTitleText(episode.getShowName());
                    card.setContentText(r.getString(R.string.leanback_episode_details_for_general_list, episode.getSeasonNumber(), episode.getEpisodeNumber(), episodeName));
                    break;
                case FOR_SEASON_LIST:
                    if(episode.getPictureUri()!=null) {
                        posterUri = episode.getPictureUri();
                        isStill = true;
                    }
                    card.setTitleText(r.getString(R.string.leanback_episode_name_for_season_list, episode.getEpisodeNumber(), episodeName));
                    card.setContentText("");
                    break;
            }
        }
        else {
            if (video instanceof Movie) {
                // Special Movie binding
                card.setTitleText(video.getName());
                card.setContentText("");
                if (mLongClickListener != null) {
                    vh.view.setOnLongClickListener(mLongClickListener);
                    vh.mImageCardViewTarget.setPinnedFlag(((Movie)video).isPinned());
                }
            } else {
                // Non indexed case
                vh.setFileName(video.getFilenameNonCryptic());
            }
        }
         if (posterUri!=null) {
            if (!isStill)
                vh.updateCardView(posterUri, video.getId());
            else
                vh.updateCardView(posterUri, -1);
        } else {
            //The old logic was wrong. If we can get a thumb, get it! Even if we no lomger generate them
            //This will fall back to error if thumb dont exist, thats perfect!
            //And the ifIndexed() If its indexed we have a poster, if its NOT indexed if anything.
            vh.updateCardView(ThumbnailRequestHandler.buildUri(video.getId()), -1);
        }
        if (resumeMs == 0 || resumeMs == PlayerActivity.LAST_POSITION_UNKNOWN || resumeMs == PlayerActivity.LAST_POSITION_END) {
            vh.setResumeInPercent(0);
        /*} else if (resumeMs == PlayerActivity.LAST_POSITION_END) {
            vh.setResumeInPercent(100f);*/
        } else {
            vh.setResumeInPercent(100*resumeMs/(float)video.getDurationMs());
        }
        vh.setOccurencies(video.getOccurencies());
    }

    /**
     * Use to bind a Tv Show (i.e. not an actual video file!)
     * CAUTION: this is not about an episode, but about a whole show item
     * @param vh
     * @param tvshow
     */
    private void bindTvshow(VideoViewHolder vh, Tvshow tvshow) {
        final ImageCardView card = vh.getImageCardView();

        vh.setWatchState(tvshow.isWatched(), false);

        card.setTitleText(tvshow.getName());

        card.setContentText(tvshow.getCountString(card.getContext()));

        if (mLongClickListener != null) {
            vh.view.setOnLongClickListener(mLongClickListener);
            vh.mImageCardViewTarget.setPinnedFlag(tvshow.isPinned());
        }

        if (tvshow.getPosterUri() != null)
            vh.updateCardView(tvshow.getPosterUri(), -1);
        else
            vh.updateCardView(mErrorDrawable);
        
        vh.setOccurencies(0);
    }

    /**
     * Use to bind a Movie Collection (i.e. not an actual video file!)
     * CAUTION: this is not about an movie, but about a whole movie collection item
     * @param vh
     * @param collection
     */
    private void bindCollection(VideoViewHolder vh, Collection collection) {
        final ImageCardView card = vh.getImageCardView();

        vh.setWatchState(collection.isWatched(), false);

        card.setTitleText(collection.getName());

        card.setContentText(collection.getCountString(card.getContext()));

        if (mLongClickListener != null) {
            vh.view.setOnLongClickListener(mLongClickListener);
            vh.mImageCardViewTarget.setPinnedFlag(collection.isPinned());
        }

        if (collection.getPosterUri() != null)
            vh.updateCardView(collection.getPosterUri(), -1);
        else
            vh.updateCardView(mErrorDrawable);

        vh.setOccurencies(0);
    }

    private void bindMetaFile(VideoViewHolder vh, MetaFile2 file) {
        final ImageCardView card = vh.getImageCardView();
        if (file.isDirectory()) {
            final Resources r = mContext.getResources();
            card.setMainImageDimensions(
                    r.getDimensionPixelSize(isAmongFiles() ? R.dimen.folder_card_width_among_files : R.dimen.folder_card_width),
                    r.getDimensionPixelSize(isAmongFiles() ? R.dimen.file_card_height : R.dimen.folder_card_height));
        } else {
            card.setMainImageDimensions(getFileWidth(mContext), getFileHeight(mContext));
        }
        // Apply theme background color behind the icon to override blue background in drawable
        card.getMainImageView().setBackgroundColor(ThemeManager.getInstance(mContext).getLeanbackHeaderColor());
        card.setMainImage(ContextCompat.getDrawable(mContext, PresenterUtils.getIconResIdFor(file)), false);
        card.setMainImageScaleType(ImageView.ScaleType.CENTER);
        vh.setFileName(file.getName());
        vh.setOccurencies(0);
        vh.setWatchState(false, false);
    }

    @Override
    public void onUnbindViewHolder(ViewHolder viewHolder) {
       ((VideoViewHolder)viewHolder).getImageCardView().setMainImage(null);
    }

    public class PicassoImageCardViewTarget implements Target {
        final private ImageCardView mImageCardView;
        private boolean mPinnedFlag;
        private long mVideoId;
        private Uri mLastImageUri;
        private boolean mIsLastStateError;

        // Picasso documentation: Objects implementing this class must have a working implementation of Object.equals(Object) and Object.hashCode() for proper storage internally.
        @Override
        public boolean equals(Object other) {
            if (other==null || !(other instanceof PicassoImageCardViewTarget)) {
                return false;
            }
            // mImageCardView must never be null, no need to check it!
            return mImageCardView.equals( ((PicassoImageCardViewTarget)other).mImageCardView );
        }

        public PicassoImageCardViewTarget(ImageCardView imageCardView) {
            mImageCardView = imageCardView;
        }

        public void setPinnedFlag(boolean pinned) {
            mPinnedFlag = pinned;
        }

        @Override
        public void onBitmapLoaded(Bitmap bitmap, Picasso.LoadedFrom loadedFrom) {
            mIsLastStateError = false;
            Drawable posterDrawable = new BitmapDrawable(mContext.getResources(), bitmap);
            Drawable finalDrawable;
            if (mPinnedFlag) {
                ArrayList<Drawable> layer = new ArrayList<>();
                layer.add(posterDrawable);
                if (mPinnedFlag) {
                    BitmapDrawable icon = (BitmapDrawable) ContextCompat.getDrawable(mContext, R.drawable.pinned_icon_corner);
                    icon.setGravity(Gravity.TOP | Gravity.START);
                    layer.add(icon);
                }
                finalDrawable = new LayerDrawable(layer.toArray(new Drawable[layer.size()]));
            } else {
                finalDrawable = posterDrawable; // simple
            }

            // Do not fade-in when loading from cache memory (because it is most likely instantaneous in that case)
            boolean fade = (loadedFrom!= Picasso.LoadedFrom.MEMORY);
            mImageCardView.setMainImage(finalDrawable, false);
            mImageCardView.setMainImageScaleType(ImageView.ScaleType.CENTER_CROP);
        }

        @Override
        public void onBitmapFailed(Exception e, Drawable drawable){
            mIsLastStateError = true;
            if( mVideoId!=-1){
                UnavailablePosterBroadcastReceiver.sendBroadcast(mContext, mVideoId);
                mVideoId = -1;
            }else {
                if (mImageCardView.getMainImage() != drawable) {
                        mImageCardView.setMainImageScaleType(ImageView.ScaleType.CENTER);
                    mImageCardView.setMainImage(drawable, true);
                } else {
                    // Already the error drawable, do not load it again to avoid blinking
                }
            }
        }

        @Override
        public void onPrepareLoad(Drawable drawable) {
            // Do nothing
        }

        public void setVideoId(Long videoId) {
            this.mVideoId = videoId;
        }


        public void setLastUri(Uri lastImageUri) {
            mLastImageUri = lastImageUri;
            mIsLastStateError = false;
        }

        public Uri getLastUri() {
            return mLastImageUri;
        }

        public boolean isLastStateError() {
            return mIsLastStateError;
        }
    }
}
