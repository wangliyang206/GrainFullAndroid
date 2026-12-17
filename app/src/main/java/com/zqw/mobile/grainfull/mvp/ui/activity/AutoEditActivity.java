package com.zqw.mobile.grainfull.mvp.ui.activity;

import static com.jess.arms.utils.Preconditions.checkNotNull;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.jess.arms.base.BaseActivity;
import com.jess.arms.base.DefaultAdapter;
import com.jess.arms.di.component.AppComponent;
import com.jess.arms.utils.ArmsUtils;
import com.umeng.analytics.MobclickAgent;
import com.zqw.mobile.grainfull.R;
import com.zqw.mobile.grainfull.di.component.DaggerAutoEditComponent;
import com.zqw.mobile.grainfull.mvp.contract.AutoEditContract;
import com.zqw.mobile.grainfull.mvp.model.entity.AutoEditStyle;
import com.zqw.mobile.grainfull.mvp.model.entity.VideoClip;
import com.zqw.mobile.grainfull.mvp.presenter.AutoEditPresenter;
import com.zqw.mobile.grainfull.mvp.ui.adapter.AutoEditClipAdapter;

import java.util.ArrayList;
import java.util.List;

import butterknife.BindView;
import butterknife.OnClick;

/**
 * ================================================
 * Description:影片自动编辑 - 素材选择与风格设置(对应 DJI "影片-自动编辑")
 * <p>
 * 自动识别片段中的精华部分，智能进行编辑，一键生成大片
 * ================================================
 */
public class AutoEditActivity extends BaseActivity<AutoEditPresenter>
        implements AutoEditContract.View, AutoEditClipAdapter.Listener,
        DefaultAdapter.OnRecyclerViewItemClickListener {
    private static final int REQUEST_STORAGE = 1024;

    /*------------------------------------------控件信息------------------------------------------*/
    @BindView(R.id.recycler_autoedit_clips)
    RecyclerView mRecyclerClips;
    @BindView(R.id.txvi_autoedit_summary)
    TextView mTxviSummary;
    @BindView(R.id.lila_autoedit_styles)
    LinearLayout mLilaStyles;
    @BindView(R.id.btn_autoedit_start)
    Button mBtnStart;
    @BindView(R.id.lila_autoedit_loading)
    View mLilaLoading;
    @BindView(R.id.txvi_autoedit_loading)
    TextView mTxviLoading;
    @BindView(R.id.lila_autoedit_empty)
    View mLilaEmpty;

    /*------------------------------------------业务信息------------------------------------------*/
    private AutoEditClipAdapter mAdapter;
    private AutoEditStyle mStyle = AutoEditStyle.RECOMMEND;

    @Override
    public void setupActivityComponent(@NonNull AppComponent appComponent) {
        DaggerAutoEditComponent
                .builder()
                .appComponent(appComponent)
                .view(this)
                .build()
                .inject(this);
    }

    @Override
    public int initView(@Nullable Bundle savedInstanceState) {
        return R.layout.activity_auto_edit;
    }

    @Override
    public void initData(@Nullable Bundle savedInstanceState) {
        setTitle("影片自动编辑");

        // 友盟统计 - 自定义事件
        MobclickAgent.onEvent(getApplicationContext(), "auto_edit_open");

        mAdapter = new AutoEditClipAdapter(new ArrayList<>());
        mAdapter.setListener(this);
        mAdapter.setOnItemClickListener(this);
        mRecyclerClips.setLayoutManager(new GridLayoutManager(this, 3));
        mRecyclerClips.setAdapter(mAdapter);

        initStyleViews();
        updateSummary();

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE)
                != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this,
                    new String[]{Manifest.permission.READ_EXTERNAL_STORAGE}, REQUEST_STORAGE);
        } else {
            loadVideos();
        }
    }

    private void loadVideos() {
        mLilaLoading.setVisibility(View.VISIBLE);
        mLilaEmpty.setVisibility(View.GONE);
        mTxviLoading.setText("正在读取本机视频素材…");
        mPresenter.loadVideos();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions,
                                           @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_STORAGE) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                loadVideos();
            } else {
                mLilaLoading.setVisibility(View.GONE);
                mLilaEmpty.setVisibility(View.VISIBLE);
                showMessage("未授予存储权限，无法读取视频素材");
            }
        }
    }

    /** 生成 7 种风格(音乐分类)标签 */
    private void initStyleViews() {
        mLilaStyles.removeAllViews();
        for (final AutoEditStyle item : AutoEditStyle.values()) {
            TextView chip = new TextView(this);
            chip.setText(item.label);
            chip.setTextSize(13);
            chip.setGravity(Gravity.CENTER);
            chip.setBackgroundResource(item == mStyle
                    ? R.drawable.shape_autoedit_chip_selected : R.drawable.shape_autoedit_chip);
            chip.setTextColor(item == mStyle ? Color.WHITE : Color.parseColor("#4A4A4A"));
            chip.setTag(item);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = 8;
            chip.setLayoutParams(lp);
            chip.setOnClickListener(v -> {
                mStyle = (AutoEditStyle) v.getTag();
                refreshStyleViews();
            });
            mLilaStyles.addView(chip);
        }
    }

    private void refreshStyleViews() {
        for (int i = 0; i < mLilaStyles.getChildCount(); i++) {
            TextView chip = (TextView) mLilaStyles.getChildAt(i);
            boolean selected = chip.getTag() == mStyle;
            chip.setBackgroundResource(selected
                    ? R.drawable.shape_autoedit_chip_selected : R.drawable.shape_autoedit_chip);
            chip.setTextColor(selected ? Color.WHITE : Color.parseColor("#4A4A4A"));
        }
    }

    @Override
    public void onVideoLoaded(List<VideoClip> clips) {
        mLilaLoading.setVisibility(View.GONE);
        mAdapter.setData(clips);
        mLilaEmpty.setVisibility(clips == null || clips.isEmpty() ? View.VISIBLE : View.GONE);
    }

    @Override
    public void onSelectionChanged() {
        updateSummary();
    }

    private void updateSummary() {
        int count = mAdapter.getSelectedCount();
        long total = mAdapter.getSelectedDuration();
        long seconds = total / 1000;
        String text = String.format("已选 %d 段 · 总时长 %d:%02d", count, seconds / 60, seconds % 60);
        if (count > 0 && total < 60000) {
            text += "（总时长需不少于 60 秒）";
        }
        mTxviSummary.setText(text);
        mBtnStart.setEnabled(count > 0 && total >= 60000);
        mBtnStart.setAlpha(mBtnStart.isEnabled() ? 1f : 0.5f);
    }

    @Override
    public void onLimitReached() {
        showMessage("最多同时选择 20 个片段");
    }

    @Override
    public void onItemClick(@NonNull View view, int viewType, @NonNull Object data, int position) {
        if (data instanceof VideoClip) {
            mAdapter.toggle((VideoClip) data);
        }
    }

    @OnClick({
            R.id.btn_autoedit_start,                                                               // 开始编辑
    })
    @Override
    public void onClick(View v) {
        super.onClick(v);
        switch (v.getId()) {
            case R.id.btn_autoedit_start:                                                          // 开始编辑
                onStartEdit();
                break;
        }
    }

    private void onStartEdit() {
        List<VideoClip> selected = mAdapter.getSelectedClips();
        if (selected.isEmpty()) {
            showMessage("请先选择视频片段");
            return;
        }
        ArrayList<String> uris = new ArrayList<>();
        for (VideoClip clip : selected) {
            uris.add(clip.uri);
        }
        // 友盟统计 - 自定义事件
        MobclickAgent.onEvent(getApplicationContext(), "auto_edit_start");

        Intent intent = new Intent(this, AutoEditPreviewActivity.class);
        intent.putStringArrayListExtra(AutoEditPreviewActivity.EXTRA_URIS, uris);
        intent.putExtra(AutoEditPreviewActivity.EXTRA_STYLE, mStyle.name());
        intent.putExtra(AutoEditPreviewActivity.EXTRA_SEED, System.currentTimeMillis());
        ArmsUtils.startActivity(intent);
    }

    @Override
    public void showMessage(@NonNull String message) {
        checkNotNull(message);
        ArmsUtils.snackbarText(message);
    }

    @Override
    public android.app.Activity getActivity() {
        return this;
    }
}
