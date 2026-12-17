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
import com.zqw.mobile.grainfull.mvp.model.entity.VideoClip;
import com.zqw.mobile.grainfull.mvp.ui.adapter.AutoEditClipAdapter;

import butterknife.BindView;

/**
 * ================================================
 * Description:自动编辑 - 素材 Item
 * ================================================
 */
public class AutoEditClipHolder extends BaseHolder<VideoClip> {
    @BindView(R.id.imvi_autoeditclip_thumb)
    ImageView imviThumb;
    @BindView(R.id.txvi_autoeditclip_duration)
    TextView txviDuration;
    @BindView(R.id.txvi_autoeditclip_index)
    TextView txviIndex;
    @BindView(R.id.view_autoeditclip_mask)
    View viewMask;
    @BindView(R.id.view_autoeditclip_border)
    View viewBorder;

    private final AutoEditClipAdapter mAdapter;
    private ImageLoader mImageLoader;

    public AutoEditClipHolder(View itemView, AutoEditClipAdapter adapter) {
        super(itemView);
        this.mAdapter = adapter;
        AppComponent appComponent = ArmsUtils.obtainAppComponentFromContext(itemView.getContext());
        mImageLoader = appComponent.imageLoader();
    }

    @Override
    public void setData(@NonNull VideoClip data, int position) {
        txviDuration.setText(data.durationText());

        mImageLoader.loadImage(itemView.getContext(),
                ImageConfigImpl.builder()
                        .url(data.uri)
                        .placeholder(R.mipmap.mis_default_error)
                        .errorPic(R.mipmap.mis_default_error)
                        .imageView(imviThumb)
                        .build());

        int index = mAdapter.getSelectedIndex(data.uri);
        boolean selected = index >= 0;
        viewMask.setVisibility(selected ? View.VISIBLE : View.GONE);
        viewBorder.setVisibility(selected ? View.VISIBLE : View.GONE);
        txviIndex.setVisibility(selected ? View.VISIBLE : View.GONE);
        if (selected) {
            txviIndex.setText(String.valueOf(index + 1));
        }
    }

    @Override
    protected void onRelease() {
        this.imviThumb = null;
        this.txviDuration = null;
        this.txviIndex = null;
        this.mImageLoader = null;
    }
}
