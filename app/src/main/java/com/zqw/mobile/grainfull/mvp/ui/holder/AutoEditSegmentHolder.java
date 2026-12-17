package com.zqw.mobile.grainfull.mvp.ui.holder;

import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;

import com.jess.arms.base.BaseHolder;
import com.jess.arms.di.component.AppComponent;
import com.jess.arms.http.imageloader.ImageLoader;
import com.jess.arms.http.imageloader.glide.ImageConfigImpl;
import com.jess.arms.utils.ArmsUtils;
import com.zqw.mobile.grainfull.R;
import com.zqw.mobile.grainfull.mvp.model.entity.EditSegment;
import com.zqw.mobile.grainfull.mvp.ui.adapter.AutoEditTimelineAdapter;

import butterknife.BindView;

/**
 * ================================================
 * Description:自动编辑 - 时间轴 Item
 * ================================================
 */
public class AutoEditSegmentHolder extends BaseHolder<EditSegment> {
    @BindView(R.id.imvi_autoeditseg_thumb)
    ImageView imviThumb;
    @BindView(R.id.txvi_autoeditseg_index)
    TextView txviIndex;
    @BindView(R.id.view_autoeditseg_border)
    View viewBorder;

    private final AutoEditTimelineAdapter mAdapter;
    private ImageLoader mImageLoader;

    public AutoEditSegmentHolder(View itemView, AutoEditTimelineAdapter adapter) {
        super(itemView);
        this.mAdapter = adapter;
        AppComponent appComponent = ArmsUtils.obtainAppComponentFromContext(itemView.getContext());
        mImageLoader = appComponent.imageLoader();
    }

    @Override
    public void setData(@NonNull EditSegment data, int position) {
        txviIndex.setText(String.valueOf(position + 1));
        viewBorder.setVisibility(mAdapter.getSelectedIndex() == position ? View.VISIBLE : View.GONE);

        String url = data.clip.thumbPath != null ? data.clip.thumbPath : data.clip.uri;
        mImageLoader.loadImage(itemView.getContext(),
                ImageConfigImpl.builder()
                        .url(url)
                        .placeholder(R.mipmap.mis_default_error)
                        .errorPic(R.mipmap.mis_default_error)
                        .imageView(imviThumb)
                        .build());
    }

    @Override
    protected void onRelease() {
        this.imviThumb = null;
        this.txviIndex = null;
        this.viewBorder = null;
        this.mImageLoader = null;
    }
}
