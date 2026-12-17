package com.zqw.mobile.grainfull.mvp.ui.adapter;

import android.view.View;

import com.jess.arms.base.BaseHolder;
import com.jess.arms.base.DefaultAdapter;
import com.zqw.mobile.grainfull.R;
import com.zqw.mobile.grainfull.mvp.model.entity.VideoClip;
import com.zqw.mobile.grainfull.mvp.ui.holder.AutoEditClipHolder;

import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * ================================================
 * Description:自动编辑 - 素材选择适配器
 * ================================================
 */
public class AutoEditClipAdapter extends DefaultAdapter<VideoClip> {

    public interface Listener {
        /** 选择发生变化 */
        void onSelectionChanged();

        /** 已达到选择上限 */
        void onLimitReached();
    }

    private static final int MAX_SELECT = 20;
    private final LinkedHashMap<String, VideoClip> mSelected = new LinkedHashMap<>();
    private Listener mListener;

    public AutoEditClipAdapter(List<VideoClip> infos) {
        super(infos);
    }

    @NotNull
    @Override
    public BaseHolder<VideoClip> getHolder(@NotNull View v, int viewType) {
        return new AutoEditClipHolder(v, this);
    }

    @Override
    public int getLayoutId(int viewType) {
        return R.layout.item_auto_edit_clip;
    }

    public void setListener(Listener listener) {
        this.mListener = listener;
    }

    /** 列表数据更新 */
    public void setData(List<VideoClip> clips) {
        mInfos.clear();
        if (clips != null) {
            mInfos.addAll(clips);
        }
        notifyDataSetChanged();
    }

    /** 选中序号, 未选中返回 -1 */
    public int getSelectedIndex(String uri) {
        int index = 0;
        for (Map.Entry<String, VideoClip> entry : mSelected.entrySet()) {
            if (entry.getKey().equals(uri)) {
                return index;
            }
            index++;
        }
        return -1;
    }

    /** 切换选中状态 */
    public void toggle(VideoClip clip) {
        if (mSelected.containsKey(clip.uri)) {
            mSelected.remove(clip.uri);
        } else {
            if (mSelected.size() >= MAX_SELECT) {
                if (mListener != null) {
                    mListener.onLimitReached();
                }
                return;
            }
            mSelected.put(clip.uri, clip);
        }
        notifyDataSetChanged();
        if (mListener != null) {
            mListener.onSelectionChanged();
        }
    }

    public List<VideoClip> getSelectedClips() {
        return new ArrayList<>(mSelected.values());
    }

    public int getSelectedCount() {
        return mSelected.size();
    }

    public long getSelectedDuration() {
        long total = 0;
        for (VideoClip clip : mSelected.values()) {
            total += clip.durationMs;
        }
        return total;
    }
}
