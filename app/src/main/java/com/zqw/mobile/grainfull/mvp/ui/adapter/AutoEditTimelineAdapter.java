package com.zqw.mobile.grainfull.mvp.ui.adapter;

import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;

import com.jess.arms.base.BaseHolder;
import com.jess.arms.base.DefaultAdapter;
import com.zqw.mobile.grainfull.R;
import com.zqw.mobile.grainfull.mvp.model.entity.EditSegment;
import com.zqw.mobile.grainfull.mvp.ui.holder.AutoEditSegmentHolder;

import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * ================================================
 * Description:自动编辑 - 时间轴适配器
 * ================================================
 */
public class AutoEditTimelineAdapter extends DefaultAdapter<EditSegment> {
    private int mSelectedIndex = -1;
    private OnItemLongClickListener mLongClickListener;

    public interface OnItemLongClickListener {
        void onItemLongClick(EditSegment segment, int position);
    }

    public AutoEditTimelineAdapter(List<EditSegment> infos) {
        super(infos);
    }

    @NotNull
    @Override
    public BaseHolder<EditSegment> getHolder(@NotNull View v, int viewType) {
        return new AutoEditSegmentHolder(v, this);
    }

    @NonNull
    @Override
    public BaseHolder<EditSegment> onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        BaseHolder<EditSegment> holder = super.onCreateViewHolder(parent, viewType);
        holder.itemView.setOnLongClickListener(view -> {
            int position = holder.getAdapterPosition();
            if (mLongClickListener != null && position >= 0 && position < mInfos.size()) {
                mLongClickListener.onItemLongClick(mInfos.get(position), position);
                return true;
            }
            return false;
        });
        return holder;
    }

    public void setOnItemLongClickListener(OnItemLongClickListener listener) {
        mLongClickListener = listener;
    }

    @Override
    public int getLayoutId(int viewType) {
        return R.layout.item_auto_edit_segment;
    }

    public void setData(List<EditSegment> segments) {
        mInfos.clear();
        if (segments != null) {
            mInfos.addAll(segments);
        }
        if (mSelectedIndex >= mInfos.size()) {
            mSelectedIndex = mInfos.size() - 1;
        }
        notifyDataSetChanged();
    }

    public int getSelectedIndex() {
        return mSelectedIndex;
    }

    public void setSelectedIndex(int index) {
        int old = mSelectedIndex;
        this.mSelectedIndex = index;
        // 只刷新受影响的两个 Item，避免每个镜头切换都整表重绑造成的卡顿
        if (old >= 0 && old < mInfos.size()) {
            notifyItemChanged(old);
        }
        if (index >= 0 && index < mInfos.size()) {
            notifyItemChanged(index);
        }
    }
}
